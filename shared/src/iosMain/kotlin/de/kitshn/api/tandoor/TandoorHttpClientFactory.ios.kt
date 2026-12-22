package de.kitshn.api.tandoor

import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.darwin.ChallengeHandler
import io.ktor.client.engine.darwin.Darwin
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.CoreFoundation.CFArrayAppendValue
import platform.CoreFoundation.CFArrayCreateMutable
import platform.CoreFoundation.CFArrayGetCount
import platform.CoreFoundation.CFArrayGetValueAtIndex
import platform.CoreFoundation.CFArrayRef
import platform.CoreFoundation.CFArrayRefVar
import platform.CoreFoundation.CFDataCreate
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionaryGetValue
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFRetain
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.CoreFoundation.kCFTypeArrayCallBacks
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.NSURLAuthenticationChallenge
import platform.Foundation.NSURLAuthenticationMethodClientCertificate
import platform.Foundation.NSURLAuthenticationMethodServerTrust
import platform.Foundation.NSURLCredential
import platform.Foundation.NSURLCredentialPersistence
import platform.Foundation.NSURLSessionAuthChallengeCancelAuthenticationChallenge
import platform.Foundation.NSURLSessionAuthChallengeDisposition
import platform.Foundation.NSURLSessionAuthChallengePerformDefaultHandling
import platform.Foundation.NSURLSessionAuthChallengeUseCredential
import platform.Foundation.credentialForTrust
import platform.Foundation.credentialWithIdentity
import platform.Foundation.serverTrust
import platform.Security.SecCertificateRef
import platform.Security.SecIdentityRef
import platform.Security.SecPKCS12Import
import platform.Security.SecTrustEvaluateWithError
import platform.Security.SecTrustSetAnchorCertificates
import platform.Security.SecTrustSetAnchorCertificatesOnly
import platform.Security.errSecSuccess
import platform.Security.kSecImportExportPassphrase
import platform.Security.kSecImportItemCertChain
import platform.Security.kSecImportItemIdentity
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

private const val TAG = "TandoorHttpClientFactory"

/**
 * Identity + extra trusted ca's the app will use as well
 */
@OptIn(ExperimentalForeignApi::class)
internal class IosCertificateBundle(
    val identity: SecIdentityRef,
    val extraCAs: List<SecCertificateRef>,
)

@OptIn(ExperimentalEncodingApi::class, ExperimentalForeignApi::class, BetaInteropApi::class)
actual fun createTandoorHttpClient(
    credentials: TandoorCredentials,
    onCertificateRequested: () -> Unit,
    configure: HttpClientConfig<*>.() -> Unit,
): HttpClient {
    val bundle = loadIosClientCertBundle(credentials)

    return HttpClient(Darwin) {
        followRedirects = true
        engine {
            handleChallenge(buildChallengeHandler(bundle, onCertificateRequested))
        }

        configure()
    }
}

private typealias ChallengeCompletion =
        (NSURLSessionAuthChallengeDisposition, NSURLCredential?) -> Unit
private fun ChallengeCompletion.cancel() =
    invoke(NSURLSessionAuthChallengeCancelAuthenticationChallenge, null)
private fun ChallengeCompletion.default() =
    invoke(NSURLSessionAuthChallengePerformDefaultHandling, null)
private fun ChallengeCompletion.useCredential(credential: NSURLCredential?) =
    invoke(NSURLSessionAuthChallengeUseCredential, credential)

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun buildChallengeHandler(
    bundle: IosCertificateBundle?,
    onCertificateRequested: () -> Unit,
): ChallengeHandler =
    handler@{ _, _, challenge, completionHandler ->
        when (challenge.protectionSpace.authenticationMethod) {
            NSURLAuthenticationMethodClientCertificate -> {
                handleClientCertificateChallenge(bundle, onCertificateRequested, challenge, completionHandler)
            }
            NSURLAuthenticationMethodServerTrust -> {
                handleServerTrustChallenge(bundle, onCertificateRequested, challenge,
                    completionHandler
                )
            }
            else -> {
                completionHandler.default()
            }
        }
    }

@OptIn(ExperimentalForeignApi::class)
private fun handleClientCertificateChallenge(
    bundle: IosCertificateBundle?,
    onCertificateRequested: () -> Unit,
    challenge: NSURLAuthenticationChallenge,
    completionHandler: ChallengeCompletion
) {
    // notify ui layer
    onCertificateRequested()

    if (bundle == null) {
        Logger.w(TAG){"Client certificate bundle requested but none provided"}
        completionHandler.cancel()
        return
    }

    val credential = NSURLCredential.credentialWithIdentity(
        identity = bundle.identity,
        certificates = null,
        persistence = NSURLCredentialPersistence.NSURLCredentialPersistenceNone,
    )
    completionHandler.useCredential(credential)
}

@OptIn(ExperimentalForeignApi::class)
private fun handleServerTrustChallenge(
    bundle: IosCertificateBundle?,
    onCertificateRequested: () -> Unit,
    challenge: NSURLAuthenticationChallenge,
    completionHandler: ChallengeCompletion
){
    val serverTrust = challenge.protectionSpace.serverTrust
    if (serverTrust == null) {
        completionHandler.default()
        return
    }

    if(bundle != null && bundle.extraCAs.isNotEmpty()){
        val anchors = CFArrayCreateMutable(null, bundle.extraCAs.size.convert(), kCFTypeArrayCallBacks.ptr)
        bundle.extraCAs.forEach { CFArrayAppendValue(anchors, it) }
        SecTrustSetAnchorCertificates(serverTrust, anchors)
        SecTrustSetAnchorCertificatesOnly(serverTrust, false)
        CFRelease(anchors)
    }

    if (SecTrustEvaluateWithError(serverTrust, null)){
        completionHandler.useCredential(
            NSURLCredential.credentialForTrust(serverTrust)
        )
    } else {
        // Let URLSession reject it: it fails with NSURLErrorServerCertificateUntrusted, which
        // counts as a TLS error (offers the mTLS dialog), while cancel() would look like "unreachable".
        Logger.e(TAG){ "Server trust evaluation failed"}
        completionHandler.default()
    }
}


/**
 * Imports the PKCS#12 bundle with plain CoreFoundation calls: the items are CF objects,
 * which Kotlin can't cast to `SecIdentityRef`/`SecCertificateRef` (those are `CPointer`s).
 * Identity and certificates are retained so they outlive the imported items array.
 */
@OptIn(ExperimentalEncodingApi::class, ExperimentalForeignApi::class)
internal fun loadIosClientCertBundle(credentials: TandoorCredentials): IosCertificateBundle? {
    val pkcs12DataBase64 = credentials.mtlsCertificateData ?: return null
    val password = credentials.mtlsCertificatePassword ?: return null

    val pkcs12Bytes = try {
        Base64.decode(pkcs12DataBase64)
    } catch (e: IllegalArgumentException) {
        Logger.e(TAG, e) { "PKCS#12 data is not valid base64" }
        return null
    }
    if (pkcs12Bytes.isEmpty()) return null

    val pkcs12Data = pkcs12Bytes.usePinned { pinned ->
        CFDataCreate(null, pinned.addressOf(0).reinterpret(), pkcs12Bytes.size.convert())
    }
    val passphrase = CFStringCreateWithCString(null, password, kCFStringEncodingUTF8)
    val options = CFDictionaryCreateMutable(
        null, 1, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr
    )
    CFDictionaryAddValue(options, kSecImportExportPassphrase, passphrase)

    try {
        return memScoped {
            val itemsOut = alloc<CFArrayRefVar>()
            val status = SecPKCS12Import(pkcs12Data, options, itemsOut.ptr)
            if (status != errSecSuccess) {
                Logger.e(TAG) { "SecPKCS12Import failed (OSStatus=$status)" }
                return@memScoped null
            }

            val items = itemsOut.value ?: run {
                Logger.e(TAG) { "SecPKCS12Import returned a null items array" }
                return@memScoped null
            }

            try {
                if (CFArrayGetCount(items) == 0L) {
                    Logger.e(TAG) { "SecPKCS12Import returned 0 items" }
                    return@memScoped null
                }

                val identityItem: CFDictionaryRef =
                    CFArrayGetValueAtIndex(items, 0)?.reinterpret() ?: run {
                        Logger.e(TAG) { "PKCS#12 identity item is missing" }
                        return@memScoped null
                    }

                val identity: SecIdentityRef =
                    CFDictionaryGetValue(identityItem, kSecImportItemIdentity)?.reinterpret() ?: run {
                        Logger.e(TAG) { "PKCS#12 contained no identity" }
                        return@memScoped null
                    }
                CFRetain(identity)

                val chain: CFArrayRef? =
                    CFDictionaryGetValue(identityItem, kSecImportItemCertChain)?.reinterpret()
                val extraCAs = buildList<SecCertificateRef> {
                    if (chain == null) return@buildList
                    for (i in 0L until CFArrayGetCount(chain)) {
                        val certificate: SecCertificateRef =
                            CFArrayGetValueAtIndex(chain, i)?.reinterpret() ?: continue
                        CFRetain(certificate)
                        add(certificate)
                    }
                }

                IosCertificateBundle(identity, extraCAs)
            } finally {
                CFRelease(items)
            }
        }
    } finally {
        CFRelease(options)
        CFRelease(passphrase)
        CFRelease(pkcs12Data)
    }
}
