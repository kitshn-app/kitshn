package de.kitshn.api.tandoor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TandoorClientTest {

    @Test
    fun testConfigureTimeouts() {
        val client = TandoorClient(TandoorCredentials("https://example.com"))
        assertEquals(10000L, client.timeoutSettings.shortTimeout)
        assertEquals(60000L, client.timeoutSettings.longTimeout)

        val newSettings = TandoorTimeoutSettings(shortTimeout = 5000L, longTimeout = 120000L)
        client.configureTimeouts(newSettings)

        assertEquals(newSettings, client.timeoutSettings)
    }

    @Test
    fun instanceRequestsMatchHostAndPort() {
        val client = TandoorClient(TandoorCredentials("https://tandoor.example:8443/sub"))

        assertTrue(client.isInstanceRequest(io.ktor.http.Url("https://TANDOOR.example:8443/api/recipe/")))
        assertFalse(client.isInstanceRequest(io.ktor.http.Url("https://tandoor.example/api/recipe/")))
        assertFalse(client.isInstanceRequest(io.ktor.http.Url("https://images.example:8443/a.jpg")))
    }
}
