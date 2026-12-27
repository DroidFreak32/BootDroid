package win.droidfreak32.bootdroid.core.sdcard

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

object RaspberryPiOsCatalog {

    const val MANIFEST_URL = "https://downloads.raspberrypi.com/os_list_imagingutility_v4.json"
    private val SHA256_REGEX = Regex("^[0-9a-f]{64}$")

    suspend fun fetchImages(manifestUrl: String = MANIFEST_URL): Result<List<FlashOsImage>> =
        withContext(Dispatchers.IO) {
            try {
                val json = fetchText(manifestUrl)
                val parsed = parseManifest(json, subitemsFetcher = { subUrl -> fetchText(subUrl) })
                if (parsed.isEmpty()) {
                    Result.failure(IllegalStateException("No Raspberry Pi OS images found in catalog"))
                } else {
                    Result.success(parsed)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * Parses a Raspberry Pi Imager v4 JSON manifest using a strict RFC-8259 recursive-descent
     * JSON parser (zero Android/external dependencies, identical behavior on Android & JVM tests).
     */
    internal fun parseManifest(
        jsonText: String,
        subitemsFetcher: ((String) -> String)? = null,
    ): List<FlashOsImage> {
        val root = runCatching { JsonReader(jsonText).parseValue() }.getOrNull() as? Map<*, *>
            ?: return emptyList()
        val osList = root["os_list"] as? List<*> ?: return emptyList()

        val results = mutableListOf<FlashOsImage>()
        collectImagesFromArray(
            items = osList,
            category = "Raspberry Pi OS",
            subitemsFetcher = subitemsFetcher,
            depth = 0,
            out = results,
        )

        return results
            .filter { item ->
                val lower = item.fileName.lowercase(Locale.US)
                lower.endsWith(".img.xz") || lower.endsWith(".img.gz") || lower.endsWith(".img") || lower.endsWith(".zip")
            }
            .distinctBy { it.url }
            .sortedBy { imageSortKey(it.name) }
    }

    private fun collectImagesFromArray(
        items: List<*>,
        category: String,
        subitemsFetcher: ((String) -> String)?,
        depth: Int,
        out: MutableList<FlashOsImage>,
    ) {
        if (depth > 4) return
        for (rawItem in items) {
            val obj = rawItem as? Map<*, *> ?: continue
            val name = obj["name"] as? String ?: continue
            val isRpiOsGroup = name.startsWith("Raspberry Pi OS", ignoreCase = true)
            if (!isRpiOsGroup) continue

            val subitems = obj["subitems"] as? List<*>
            if (subitems != null) {
                collectImagesFromArray(
                    items = subitems,
                    category = category,
                    subitemsFetcher = subitemsFetcher,
                    depth = depth + 1,
                    out = out,
                )
                continue
            }

            val subitemsUrl = obj["subitems_url"] as? String
            if (!subitemsUrl.isNullOrBlank() && subitemsFetcher != null) {
                val fetched = runCatching { subitemsFetcher(subitemsUrl) }.getOrNull()
                val subRoot = fetched?.let { runCatching { JsonReader(it).parseValue() }.getOrNull() as? Map<*, *> }
                val remoteList = subRoot?.get("os_list") as? List<*>
                if (remoteList != null) {
                    collectImagesFromArray(
                        items = remoteList,
                        category = category,
                        subitemsFetcher = subitemsFetcher,
                        depth = depth + 1,
                        out = out,
                    )
                }
                continue
            }

            val url = (obj["url"] as? String)?.trim()?.takeIf {
                it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
            } ?: continue
            val description = (obj["description"] as? String).orEmpty()
            val downloadSize = (obj["image_download_size"] as? Number)?.toLong() ?: -1L
            val downloadSha256 = (obj["image_download_sha256"] as? String)
                ?.trim()
                ?.lowercase(Locale.US)
                ?.takeIf { SHA256_REGEX.matches(it) }
            val extractSize = (obj["extract_size"] as? Number)?.toLong()?.takeIf { it > 0L }
            val extractSha256 = (obj["extract_sha256"] as? String)
                ?.trim()
                ?.lowercase(Locale.US)
                ?.takeIf { SHA256_REGEX.matches(it) }
            val releaseDate = (obj["release_date"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            val cleanPath = url.substringBefore('?').substringBefore('#')
            val fileName = cleanPath.substringAfterLast('/')
            if (fileName.isBlank()) continue

            out += FlashOsImage(
                id = url,
                name = name,
                description = description,
                url = url,
                fileName = fileName,
                downloadSizeBytes = downloadSize,
                downloadSha256 = downloadSha256,
                extractSizeBytes = extractSize,
                extractSha256 = extractSha256,
                releaseDate = releaseDate,
                category = category,
            )
        }
    }

    private fun imageSortKey(name: String): Int = when {
        name == "Raspberry Pi OS (64-bit)" -> 0
        name == "Raspberry Pi OS Lite (64-bit)" -> 1
        name == "Raspberry Pi OS (32-bit)" -> 2
        name == "Raspberry Pi OS Lite (32-bit)" -> 3
        name == "Raspberry Pi OS Full (64-bit)" -> 4
        name == "Raspberry Pi OS Full (32-bit)" -> 5
        name.contains("Legacy, 64-bit", ignoreCase = true) && name.contains("Lite", ignoreCase = true) -> 7
        name.contains("Legacy, 64-bit", ignoreCase = true) && name.contains("Full", ignoreCase = true) -> 8
        name.contains("Legacy, 64-bit", ignoreCase = true) -> 6
        name.contains("Legacy, 32-bit", ignoreCase = true) && name.contains("Lite", ignoreCase = true) -> 10
        name.contains("Legacy, 32-bit", ignoreCase = true) && name.contains("Full", ignoreCase = true) -> 11
        name.contains("Legacy, 32-bit", ignoreCase = true) -> 9
        else -> 20
    }

    private fun fetchText(urlString: String): String {
        var currentUrl = urlString
        repeat(8) {
            val parsedUrl = URL(currentUrl)
            if (parsedUrl.protocol != "https" && parsedUrl.protocol != "http") {
                throw IllegalStateException("Unsupported URL scheme: ${parsedUrl.protocol}")
            }
            val conn = (parsedUrl.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "curl/8.10.0")
                setRequestProperty("Accept", "application/json")
            }
            var keepOpen = false
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                    if (location.isNullOrBlank()) {
                        throw IllegalStateException("Redirect missing Location header")
                    }
                    val resolved = URL(parsedUrl, location)
                    if (resolved.protocol != "https" && resolved.protocol != "http") {
                        throw IllegalStateException("Disallowed redirect scheme: ${resolved.protocol}")
                    }
                    currentUrl = resolved.toString()
                } else {
                    if (code !in 200..299) {
                        throw IllegalStateException("Could not reach Raspberry Pi OS catalog (HTTP $code)")
                    }
                    keepOpen = false
                    return conn.inputStream.bufferedReader().use { it.readText() }
                }
            } finally {
                if (!keepOpen) conn.disconnect()
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    /**
     * Minimal RFC-8259 recursive-descent JSON reader.
     */
    private class JsonReader(private val input: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= input.length) throw IllegalArgumentException("Unexpected end of JSON")
            return when (input[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected character '${input[pos]}' at $pos")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            expect('{')
            skipWhitespace()
            val map = LinkedHashMap<String, Any?>()
            if (peek('}')) {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expect(':')
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                when {
                    peek(',') -> pos++
                    peek('}') -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at $pos")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            skipWhitespace()
            val list = ArrayList<Any?>()
            if (peek(']')) {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWhitespace()
                when {
                    peek(',') -> pos++
                    peek(']') -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at $pos")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < input.length) {
                val c = input[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= input.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = input[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > input.length) throw IllegalArgumentException("Invalid \\u escape")
                                val hex = input.substring(pos, pos + 4)
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> throw IllegalArgumentException("Invalid escape \\$esc")
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (peek('-')) pos++
            while (pos < input.length && input[pos] in '0'..'9') pos++
            var isFloat = false
            if (peek('.')) {
                isFloat = true
                pos++
                while (pos < input.length && input[pos] in '0'..'9') pos++
            }
            if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
                while (pos < input.length && input[pos] in '0'..'9') pos++
            }
            val raw = input.substring(start, pos)
            return if (isFloat) raw.toDouble() else raw.toLong()
        }

        private fun parseLiteral(expected: String, value: Any?): Any? {
            if (!input.startsWith(expected, pos)) {
                throw IllegalArgumentException("Expected '$expected' at $pos")
            }
            pos += expected.length
            return value
        }

        private fun skipWhitespace() {
            while (pos < input.length && input[pos] in " \t\r\n") pos++
        }

        private fun peek(c: Char): Boolean = pos < input.length && input[pos] == c

        private fun expect(c: Char) {
            if (pos >= input.length || input[pos] != c) {
                throw IllegalArgumentException("Expected '$c' at $pos")
            }
            pos++
        }
    }
}
