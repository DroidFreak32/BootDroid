package win.droidfreak32.bootdroid.core.usb

import java.util.Locale

object PathNormalizer {

    private val EMULATED_REGEX = Regex("^/storage/emulated/(\\d+)(/.*)?$")
    private val DATA_MEDIA_REGEX = Regex("^/data/media/(\\d+)(/.*)?$")

    fun toKernelPath(rawPath: String): String {
        val trimmed = rawPath.trim().trimEnd('/').ifEmpty { "/" }
        return when {
            trimmed == "/sdcard" -> "/data/media/0"
            trimmed.startsWith("/sdcard/") -> "/data/media/0/${trimmed.removePrefix("/sdcard/")}"
            else -> {
                val match = EMULATED_REGEX.matchEntire(trimmed)
                if (match != null) {
                    val userId = match.groupValues[1]
                    val rest = match.groupValues[2]
                    "/data/media/$userId$rest"
                } else {
                    trimmed
                }
            }
        }
    }

    fun toDisplayPath(rawPath: String): String {
        val trimmed = rawPath.trim().trimEnd('/').ifEmpty { "/" }
        val match = DATA_MEDIA_REGEX.matchEntire(trimmed)
        return if (match != null) {
            val userId = match.groupValues[1]
            val rest = match.groupValues[2]
            "/storage/emulated/$userId$rest"
        } else {
            trimmed
        }
    }

    fun shellQuote(value: String): String {
        return "'${value.replace("'", "'\\''")}'"
    }

    fun sanitizeImageFileName(rawName: String): String {
        val cleaned = rawName.trim()
            .replace('/', '_')
            .replace('\\', '_')
            .replace('\u0000', '_')
        val base = cleaned.ifBlank { "blank-drive" }
        val lower = base.lowercase(Locale.US)
        return if (lower.endsWith(".img") || lower.endsWith(".iso") || lower.endsWith(".raw") || lower.endsWith(".bin")) {
            base
        } else {
            "$base.img"
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes < 0) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.1f KB", bytes / kb)
            else -> "$bytes B"
        }
    }
}
