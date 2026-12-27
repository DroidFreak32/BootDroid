package win.droidfreak32.bootdroid.core.sdcard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RaspberryPiOsCatalogTest {

    @Test
    fun parseManifest_extractsTopLevelAndOtherSubitemsSorted() {
        val sampleJson = """
            {
              "imager": {
                "latest_version": "2.0.12"
              },
              "os_list": [
                {
                  "name": "Raspberry Pi OS (32-bit)",
                  "description": "Debian Trixie 32-bit",
                  "url": "https://downloads.raspberrypi.com/raspios_armhf/images/raspios_armhf-2026-12-25/2026-12-25-raspios-trixie-armhf.img.xz",
                  "extract_size": 5167382528,
                  "extract_sha256": "035c54e78ce45a203146007f99056fc0385f0395ba7499dcc1e7701296368e9a",
                  "image_download_size": 1159276132,
                  "release_date": "2026-12-25"
                },
                {
                  "name": "Raspberry Pi OS (64-bit)",
                  "description": "Debian Trixie 64-bit (Recommended)",
                  "url": "https://downloads.raspberrypi.com/raspios_arm64/images/raspios_arm64-2026-12-24/2026-12-24-raspios-trixie-arm64.img.xz",
                  "extract_size": 5821693952,
                  "extract_sha256": "fd98e948713b5484e6a2d42bdffd994af2ddffabff0c0af6178d0792328f9278",
                  "image_download_size": 1186986032,
                  "image_download_sha256": "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                  "release_date": "2026-12-24"
                },
                {
                  "subitems": [
                    {
                      "name": "Raspberry Pi OS Lite (64-bit)",
                      "description": "No desktop \"quoted\" \\path\u0020end",
                      "url": "https://downloads.raspberrypi.com/raspios_lite_arm64/images/raspios_lite_arm64-2026-12-24/2026-12-24-raspios-trixie-arm64-lite.img.xz",
                      "extract_size": 2500000000,
                      "extract_sha256": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                      "image_download_size": 555000000,
                      "release_date": "2026-12-24"
                    }
                  ],
                  "name": "Raspberry Pi OS (other)"
                },
                {
                  "name": "Other general-purpose OS",
                  "subitems": [
                    {
                      "name": "Ubuntu Desktop",
                      "url": "https://example.org/ubuntu.img.xz"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val images = RaspberryPiOsCatalog.parseManifest(sampleJson)
        assertEquals(3, images.size)
        assertEquals("Raspberry Pi OS (64-bit)", images[0].name)
        assertEquals("Raspberry Pi OS Lite (64-bit)", images[1].name)
        assertEquals("Raspberry Pi OS (32-bit)", images[2].name)

        val primary = images[0]
        assertEquals(primary.url, primary.id)
        assertEquals("2026-12-24-raspios-trixie-arm64.img.xz", primary.fileName)
        assertEquals(1186986032L, primary.downloadSizeBytes)
        assertEquals("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", primary.downloadSha256)
        assertEquals(5821693952L, primary.extractSizeBytes)
        assertNotNull(primary.extractSha256)
        assertEquals("2026-12-24", primary.releaseDate)
        assertTrue(primary.url.endsWith(".img.xz"))

        // Verify proper JSON escape decoding including \" \\ and \u0020, even when subitems precedes name
        assertEquals("No desktop \"quoted\" \\path end", images[1].description)
    }

    @Test
    fun parseManifest_supportsSubitemsUrlAndUniqueIdsForSameFilename() {
        val mainJson = """
            {
              "os_list": [
                {
                  "name": "Raspberry Pi OS (other)",
                  "subitems_url": "https://downloads.raspberrypi.com/other.json"
                }
              ]
            }
        """.trimIndent()
        val remoteJson = """
            {
              "os_list": [
                {
                  "name": "Raspberry Pi OS Lite (64-bit)",
                  "url": "https://mirror1.example.com/raspios.img.xz",
                  "extract_sha256": "not-a-valid-hex-hash-at-all-even-if-64-chars-long-zzzzzzzzzzzzzz"
                },
                {
                  "name": "Raspberry Pi OS (Legacy, 64-bit) Lite",
                  "url": "https://mirror2.example.com/raspios.img.xz?token=abc",
                  "extract_sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
                }
              ]
            }
        """.trimIndent()

        val images = RaspberryPiOsCatalog.parseManifest(
            jsonText = mainJson,
            subitemsFetcher = { url ->
                assertEquals("https://downloads.raspberrypi.com/other.json", url)
                remoteJson
            },
        )
        assertEquals(2, images.size)
        // Same basename "raspios.img.xz" must still get distinct IDs so Compose LazyColumn never crashes
        assertTrue(images[0].id != images[1].id)
        assertEquals("raspios.img.xz", images[0].fileName)
        assertEquals("raspios.img.xz", images[1].fileName)
        assertNull(images[0].extractSha256)
        assertNotNull(images[1].extractSha256)
    }

    @Test
    fun parseManifest_handlesMalformedOrEmptyJsonSafely() {
        assertTrue(RaspberryPiOsCatalog.parseManifest("").isEmpty())
        assertTrue(RaspberryPiOsCatalog.parseManifest("not json").isEmpty())
        assertTrue(RaspberryPiOsCatalog.parseManifest("{}").isEmpty())
    }
}
