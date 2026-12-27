package de.kitshn.util

import kotlin.test.Test
import kotlin.test.assertEquals

class PunycodeUtilsTest {

    @Test
    fun encodesRfc3492Samples() {
        // (B) Chinese (simplified)
        assertEquals("ihqwcrb4cv8a8dqg056pqjye", punycodeEncode("他们为什么不说中文"))
        // (L) mixed basic and non-basic code points, case of basic ones is kept
        assertEquals("3B-ww4c5e180e575a65lsy2b", punycodeEncode("3年B組金八先生"))
    }

    @Test
    fun encodesUmlautsAndSupplementaryCodePoints() {
        assertEquals("mnchen-3ya", punycodeEncode("münchen"))
        assertEquals("kche-0ra", punycodeEncode("küche"))
        assertEquals("4ca", punycodeEncode("ä"))
        assertEquals("e28h", punycodeEncode("😀"))
    }

    @Test
    fun convertsHostLabels() {
        assertEquals("xn--mnchen-3ya.de", "münchen.de".idnHostToAscii())
        assertEquals("rezepte.xn--kche-0ra.example", "rezepte.küche.example".idnHostToAscii())
        // IDNA2008 keeps ß instead of mapping it to ss
        assertEquals("xn--strae-oqa.de", "straße.de".idnHostToAscii())
        // lowercased before encoding
        assertEquals("xn--mnchen-3ya.de", "MÜNCHEN.de".idnHostToAscii())
        // decomposed input (u + combining diaeresis) gives the same result
        assertEquals("xn--mnchen-3ya.de", "münchen.de".idnHostToAscii())
        // ideographic full stop as label separator
        assertEquals("xn--mnchen-3ya.de", "münchen。de".idnHostToAscii())
    }

    @Test
    fun convertsOnlyTheHostOfUrls() {
        assertEquals(
            "https://xn--kche-0ra.example",
            "https://küche.example".idnUrlToAscii()
        )
        assertEquals(
            "https://user:pä@xn--kche-0ra.example:8080/rezepte/ä?q=ü#ö",
            "https://user:pä@küche.example:8080/rezepte/ä?q=ü#ö".idnUrlToAscii()
        )
        assertEquals("xn--kche-0ra.example/recipe", "küche.example/recipe".idnUrlToAscii())
    }

    @Test
    fun leavesAsciiUrlsUnchanged() {
        listOf(
            "https://app.tandoor.dev",
            "https://Tandoor.Example.com:8443/path/ä",
            "http://[::1]:8080",
            "http://192.168.0.10:8080",
            "",
            "https://"
        ).forEach { assertEquals(it, it.idnUrlToAscii()) }
    }
}
