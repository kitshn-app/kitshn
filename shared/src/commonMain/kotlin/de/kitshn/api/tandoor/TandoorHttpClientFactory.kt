package de.kitshn.api.tandoor

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig

/**
 * Creates the platform engine with TLS / mTLS set up; [configure] adds the shared
 * plugins (see [installTandoor]).
 */
expect fun createTandoorHttpClient(
    credentials: TandoorCredentials,
    onCertificateRequested: () -> Unit,
    configure: HttpClientConfig<*>.() -> Unit,
): HttpClient
