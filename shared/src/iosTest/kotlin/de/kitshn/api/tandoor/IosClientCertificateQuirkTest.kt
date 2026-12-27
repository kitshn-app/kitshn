package de.kitshn.api.tandoor

import io.ktor.client.engine.darwin.DarwinHttpRequestException
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import platform.Foundation.NSError
import platform.Foundation.NSURLErrorClientCertificateRejected
import platform.Foundation.NSURLErrorClientCertificateRequired
import platform.Foundation.NSURLErrorDomain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class IosClientCertificateQuirkTest {

    private fun darwinError(code: Long, domain: String? = NSURLErrorDomain) =
        DarwinHttpRequestException(NSError(domain = domain, code = code, userInfo = null))

    @Test
    fun clientCertificateRequiredBecomesForbidden() {
        val http = assertNotNull(
            darwinError(NSURLErrorClientCertificateRequired)
                .forbiddenFromClientCertificateQuirk(HttpMethod.Get, "/api/")
        )
        assertEquals(HttpStatusCode.Forbidden, http.status)
        assertEquals("/api/", http.path)
        // testConnection() counts a 403 as "Tandoor is reachable"
        assertEquals(403, http.statusCode)
    }

    @Test
    fun otherErrorsStayUntouched() {
        assertNull(darwinError(NSURLErrorClientCertificateRejected).forbiddenFromClientCertificateQuirk(HttpMethod.Get, "/api/"))
        assertNull(darwinError(NSURLErrorClientCertificateRequired, domain = "OtherDomain").forbiddenFromClientCertificateQuirk(HttpMethod.Get, "/api/"))
        assertNull(RuntimeException().forbiddenFromClientCertificateQuirk(HttpMethod.Get, "/api/"))
    }
}
