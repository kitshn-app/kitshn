package de.kitshn.session

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.annotation.ExperimentalCoilApi
import coil3.network.ktor3.KtorNetworkFetcherFactory
import de.kitshn.SettingsViewModel
import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.TandoorCredentials
import io.ktor.http.Url
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * Owns the currently-active Tandoor session: the [TandoorClient] and its
 * persisted credentials.
 * [client] is a state to provide recomposition on change
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TandoorSession(
    private val settings: SettingsViewModel,
    networkObserver: NetworkObserver,
    scope: CoroutineScope,
) {
    var client: TandoorClient? by mutableStateOf(null)

    private var authenticated: TandoorClient? = null
    private var verified: TandoorClient? = null
    private val verification = Mutex()
    val connected = networkObserver.isConnected
    var foreground = true

    val mutationOwner: String?
        get() {
            val active = authenticated?.takeIf { it === client } ?: return null
            val credentials = active.credentials
            val user = credentials.syncUserId ?: return null
            val space = credentials.syncSpaceId ?: return null
            val url = Url(credentials.instanceUrl)
            return "${url.protocol.name}://${url.host}:${url.port}${url.encodedPath.trimEnd('/')}|$user|$space"
        }

    /** Only a signed-in client may bind local work. Preview and onboarding clients also use [client]. */
    suspend fun verifiedClient(force: Boolean = false): TandoorClient? = verification.withLock {
        val active = authenticated?.takeIf { it === client } ?: return@withLock null
        if (!connected.value || !foreground) return@withLock null
        if (!force && verified === active) return@withLock active
        val user = active.userPreference.fetch().user.id
        val space = active.space.current().id
        if (active !== client || active !== authenticated) return@withLock null
        val credentials = active.credentials
        if ((credentials.syncUserId != null && credentials.syncUserId != user) ||
            (credentials.syncSpaceId != null && credentials.syncSpaceId != space)) {
            verified = null
            return@withLock null
        }
        if (credentials.syncUserId == null || credentials.syncSpaceId == null) {
            credentials.syncUserId = user
            credentials.syncSpaceId = space
            settings.saveTandoorCredentials(credentials)
        }
        verified = active
        active
    }

    fun invalidateVerification() { verified = null }

    fun switchedSpace(active: TandoorClient, spaceId: Int) {
        check(client === active && authenticated === active)
        active.credentials.syncSpaceId = spaceId
        verified = null
        settings.saveTandoorCredentials(active.credentials)
    }

    val isSignedIn: Boolean get() = client != null

    /**
     * `true` iff the device has connectivity AND the last Tandoor call wasn't a
     * transport failure. HTTP 4xx/5xx don't flip this — the server is reachable,
     * it just refused. Used to gate destructive operations like delete().
     */
    val isOnline: StateFlow<Boolean> =
        combine(
            networkObserver.isConnected,
            snapshotFlow { client }.flatMapLatest { it?.lastCallSucceeded ?: flowOf(true) },
        ) { connected, callOk -> connected && callOk }
            .stateIn(scope, SharingStarted.Eagerly, true)

    suspend fun loadPersistedCredentials(): TandoorCredentials? =
        settings.getTandoorCredentials.first()

    /** Get client from prior saved credentials */
    fun hydrate(credentials: TandoorCredentials) {
        if (client == null) {
            val newClient = TandoorClient(credentials)
            authenticated = newClient
            client = newClient
            updateCoilImageLoader(newClient)
        }
    }

    /** Completed sign-in new client and persist credentials */
    fun signIn(client: TandoorClient, credentials: TandoorCredentials) {
        authenticated = client
        this.client = client
        settings.saveTandoorCredentials(credentials)
        updateCoilImageLoader(client)
    }

    fun updateCredentials(credentials: TandoorCredentials) {
        val newClient = TandoorClient(credentials)
        authenticated = newClient
        client = newClient
        settings.saveTandoorCredentials(credentials)
        updateCoilImageLoader(newClient)
    }

    /** Drop client and wipe persisted credentials */
    @OptIn(DelicateCoilApi::class)
    fun signOut() {
        authenticated = null
        verified = null
        client = null
        settings.saveTandoorCredentials(null)
        // setSafe can only be used once and we *need* to clear / replace it here
        SingletonImageLoader.setUnsafe { context -> ImageLoader(context) }
    }

    @OptIn(DelicateCoilApi::class, ExperimentalCoilApi::class)
    private fun updateCoilImageLoader(client: TandoorClient) {
        val httpClient = client.httpClient
        // setSafe can only be used once, but we can update mtls later on. Disk Cache should persist
        SingletonImageLoader.setUnsafe { context ->
            ImageLoader.Builder(context)
                .components { add(KtorNetworkFetcherFactory(httpClient = httpClient)) }
                .build()
        }
    }
}
