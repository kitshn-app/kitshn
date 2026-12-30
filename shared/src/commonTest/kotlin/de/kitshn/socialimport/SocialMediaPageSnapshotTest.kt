package de.kitshn.socialimport

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SocialMediaPageSnapshotTest {

    private val snapshotJson =
        """{"url":"https://www.tiktok.com/@a/video/1","title":"TikTok","meta":{"og:description":"Pasta"},"jsonLd":[],"dataScripts":["{}"],"globals":{},"text":null,"unknown":1}"""

    @Test
    fun readsObjectResult() {
        // Android / desktop: the object, serialized as JSON
        val snapshot = parseSocialMediaPageSnapshot(snapshotJson)

        assertEquals("https://www.tiktok.com/@a/video/1", snapshot?.url)
        assertEquals("Pasta", snapshot?.meta?.get("og:description"))
        assertEquals(listOf("{}"), snapshot?.dataScripts)
    }

    @Test
    fun readsStringResult() {
        // a JSON string containing the object (WKWebView, or WebViews that quote string results)
        val quoted = "\"" + snapshotJson.replace("\"", "\\\"") + "\""

        assertEquals("https://www.tiktok.com/@a/video/1", parseSocialMediaPageSnapshot(quoted)?.url)
    }

    @Test
    fun unusableResultsAreNull() {
        assertNull(parseSocialMediaPageSnapshot(null))
        assertNull(parseSocialMediaPageSnapshot("null"))
        assertNull(parseSocialMediaPageSnapshot(""))
        assertNull(parseSocialMediaPageSnapshot("{broken"))
        assertNull(parseSocialMediaPageSnapshot("\"not an object\""))
    }
}
