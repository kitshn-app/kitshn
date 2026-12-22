package de.kitshn.util

import io.ktor.client.engine.darwin.DarwinHttpRequestException
import platform.Foundation.NSError
import platform.Foundation.NSURLErrorClientCertificateRequired
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURLErrorNotConnectedToInternet
import platform.Foundation.NSURLErrorServerCertificateUntrusted
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IosTlsExceptionTest {

    private fun darwinError(code: Long) =
        DarwinHttpRequestException(NSError(domain = NSURLErrorDomain, code = code, userInfo = null))

    @Test
    fun certificateErrorsAreTls() {
        assertTrue(darwinError(NSURLErrorClientCertificateRequired).isTlsException)
        assertTrue(darwinError(NSURLErrorServerCertificateUntrusted).isTlsException)
        assertTrue(RuntimeException(darwinError(NSURLErrorServerCertificateUntrusted)).isTlsException)
    }

    @Test
    fun offlineIsNotTls() {
        assertFalse(darwinError(NSURLErrorNotConnectedToInternet).isTlsException)
    }
}
