@file:OptIn(ExperimentalTime::class)

package de.kitshn

import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import co.touchlab.kermit.Logger
import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.TandoorCredentials
import de.kitshn.api.tandoor.TandoorRequestsError
import de.kitshn.repo.FoodRepo
import de.kitshn.repo.ShoppingListRepo
import de.kitshn.repo.ShoppingRepo
import de.kitshn.repo.SupermarketCategoryRepo
import de.kitshn.repo.SupermarketRepo
import de.kitshn.repo.SyncableRepo
import de.kitshn.repo.UnitRepo
import de.kitshn.sync.MutationQueue
import de.kitshn.session.TandoorSession
import de.kitshn.ui.route.RouteParameters
import de.kitshn.ui.route.main.clearRememberAlternateNavController
import de.kitshn.ui.state.clearForeverRememberMutableStateList
import de.kitshn.ui.state.clearForeverRememberNotSavable
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * Runtime-only parameters for [KitshnViewModel] (callbacks supplied by the UI
 * layer). Passed via `parametersOf(...)` when resolving the VM.
 */
data class KitshnViewModelArgs(
    /** Called before potential onboarding. Aborts onboarding if `true` is returned. */
    val onBeforeCredentialsCheck: (credentials: TandoorCredentials?) -> Boolean = { false },

    /** Called after onboarding checks and completed onboarding. */
    val onLaunched: () -> Unit = { }
)

class KitshnViewModel(
    val db: AppDatabase,
    val settings: SettingsViewModel,
    private val session: TandoorSession,
    private val mutations: MutationQueue,
    val unitRepo: UnitRepo,
    val supermarketCategoryRepo: SupermarketCategoryRepo,
    val foodRepo: FoodRepo,
    val shoppingRepo: ShoppingRepo,
    val shoppingListRepo: ShoppingListRepo,
    val supermarketRepo: SupermarketRepo,
    private val applicationScope: CoroutineScope,

    val onBeforeCredentialsCheck: (credentials: TandoorCredentials?) -> Boolean = { false },
    val onLaunched: () -> Unit = { }
) : ViewModel() {

    var isTest: Boolean = false

    var navHostController: NavHostController? = null
    var mainSubNavHostController: NavHostController? = null

    var tandoorClient: TandoorClient?
        get() = session.client
        set(value) { session.client = value }

    val isOnline: StateFlow<Boolean> = session.isOnline

    val favorites = FavoritesViewModel()

    val uiState = UiStateModel()

    lateinit var manageIosSubscriptionView: @Composable (p: RouteParameters) -> Unit

    fun searchKeyword(id: Int) {
        viewModelScope.launch {
            navigateTo("main", "home")
            uiState.searchKeyword.set(id)
        }
    }

    fun searchCreatedBy(id: Int) {
        viewModelScope.launch {
            navigateTo("main", "home")
            uiState.searchCreatedBy.set(id)
        }
    }

    fun viewRecipe(id: Int) {
        viewModelScope.launch {
            navigateTo("main", "home")
            uiState.viewRecipe.set(id)
        }
    }

    private var initTime = 0L
    private var initComplete = false

    fun init() {
        if(initComplete) return
        initComplete = true

        initTime = Clock.System.now()
            .toEpochMilliseconds()

        startPeriodicSync()
        observeColdStartOffline()

        viewModelScope.launch {
            if(settings.getFirstRunTime.first() == -1L)
                settings.setFirstRunTime()

            settings.migrateCredentialsIfNeeded()

            val credentials = session.loadPersistedCredentials()
            if(onBeforeCredentialsCheck(credentials)) return@launch

            if(credentials == null) {
                navHostController!!.navigate("onboarding") {
                    popUpTo("main") {
                        inclusive = true
                    }
                }
                return@launch
            }

            session.hydrate(credentials)
            favorites.init(session.client!!)

            viewModelScope.launch {
                snapshotFlow { session.client }
                    .combine(settings.getTandoorTimeoutSettings) { client, timeout -> client to timeout }
                    .collect { (client, timeout) ->
                        client?.configureTimeouts(timeout)
                    }
            }

            try {
                session.client!!.serverSettings.current()
            } catch(e: TandoorRequestsError) {
                if(e.response?.status == HttpStatusCode.NotFound) {
                    navHostController?.navigate("alert/outdatedV1Instance") {
                        popUpTo("main") {
                            inclusive = true
                        }
                    }

                    return@launch
                }

                Logger.e("KitshnViewModel.kt", e)
            } catch(e: Exception) {
                Logger.e("KitshnViewModel.kt", e)
            }

            if(settings.getOnboardingCompleted.first()) {
                onLaunched()
                return@launch
            }

            navHostController?.navigate("onboarding/welcome") {
                popUpTo("main") {
                    inclusive = true
                }
            }
        }
    }

    fun navigateTo(mainRoute: String, subRoute: String? = null) {
        if(!navHostController?.currentDestination?.route.equals(mainRoute))
            navHostController?.navigate(mainRoute)

        if(subRoute == null) return

        if(!mainSubNavHostController?.currentDestination?.route.equals(subRoute))
            mainSubNavHostController?.navigate(subRoute)
    }

    // reset app and cached/saved objects — used for example for changing spaces
    fun refreshApp() {
        viewModelScope.launch {
            uiState.blockUI = true
            delay(250)

            clearForeverRememberNotSavable()
            clearForeverRememberMutableStateList()
            clearRememberAlternateNavController()

            delay(250)
            uiState.blockUI = false
        }
    }

    private fun observeColdStartOffline() {
        viewModelScope.launch {
            isOnline.drop(1).collect { online ->
                if (online) return@collect
                if ((Clock.System.now().toEpochMilliseconds() - initTime) >= 8000) return@collect
                if (navHostController?.currentDestination?.route != "main") return@collect
                if (mainSubNavHostController?.currentDestination?.route != "home") return@collect
                mainSubNavHostController?.navigate("shopping")
            }
        }
    }

    fun sync() {
        if (tandoorClient == null) return
        viewModelScope.launch(Dispatchers.IO) {
            coroutineScope {
                launch { shoppingRepo.sync() }
                launch { shoppingListRepo.sync() }
                launch { unitRepo.sync() }
                launch { supermarketCategoryRepo.sync() }
                launch { supermarketRepo.sync() }
                launch { foodRepo.sync() }
            }
        }
    }

    private val syncableRepos: List<SyncableRepo>
        get() = listOf(
            shoppingRepo,
            shoppingListRepo,
            unitRepo,
            supermarketCategoryRepo,
            supermarketRepo,
            foodRepo,
        )

    private suspend fun <T> pauseRepositorySync(
        repos: List<SyncableRepo> = syncableRepos,
        action: suspend () -> T,
    ): T {
        val next = repos.firstOrNull() ?: return action()
        return next.pauseSync { pauseRepositorySync(repos.drop(1), action) }
    }

    fun resetLocalDatabase() {
        applicationScope.launch {
            pauseRepositorySync {
                mutations.transition(requireEmpty = false) {
                    db.wipeAllData()
                    syncableRepos.forEach { it.resetLocalState() }
                }
            }
            sync()
            reconcile()
        }
    }

    suspend fun switchSpace(spaceId: Int): Boolean = pauseRepositorySync {
        mutations.transition {
            val client = session.client ?: return@transition false
            session.invalidateVerification()
            client.space.switch(spaceId)
            db.wipeAllData()
            syncableRepos.forEach { it.resetLocalState() }
            session.switchedSpace(client, spaceId)
            true
        } ?: false
    }

    fun deleteLocalDatabase(afterDelete: () -> Unit) {
        applicationScope.launch {
            pauseRepositorySync {
                mutations.transition(requireEmpty = false) {
                    mutations.stop()
                    db.wipeAllData()
                    db.closeAndDelete()
                }
            }
            withContext(Dispatchers.Main) { afterDelete() }
        }
    }

    private var periodicSyncStarted = false

    // TODO: this should be refactored to somewhere else
    fun startPeriodicSync() {
        if (periodicSyncStarted) return
        periodicSyncStarted = true

        viewModelScope.launch {
            snapshotFlow { uiState.isInForeground to session.client }
                .combine(session.connected) { (active, client), online ->
                    session.foreground = active
                    Triple(active, client, online)
                }.collect { (active, client, online) ->
                    session.invalidateVerification()
                    if (active && online && client != null) {
                        try {
                            if (session.verifiedClient() != null) {
                                mutations.wake()
                                sync()
                            }
                        } catch (e: TandoorRequestsError) {
                            Logger.w { "Mutation sync is waiting for the active account" }
                        }
                    }
                }
        }

        syncableRepos.forEach { repo ->
            val interval = repo.periodicInterval ?: return@forEach
            viewModelScope.launch(Dispatchers.IO) {
                while (true) {
                    delay(interval)
                    if (uiState.isInForeground && tandoorClient != null) repo.sync()
                }
            }
        }

        viewModelScope.launch {
            snapshotFlow { uiState.isInForeground }
                .drop(1)
                .filter { it }
                .collect { sync() }
        }
    }

    // Fuller pull on top of frequent deltas — refreshes stale data and catches remote
    // deletions (which deltas can't surface, since the API has no tombstones).
    fun reconcile() {
        if (tandoorClient == null) return
        viewModelScope.launch(Dispatchers.IO) {
            coroutineScope {
                launch { unitRepo.reconcile() }
                launch { supermarketCategoryRepo.reconcile() }
                launch { foodRepo.reconcile() }
                launch { shoppingListRepo.reconcile() }
                launch { supermarketRepo.reconcile() }
            }
        }
    }

    fun signIn(client: TandoorClient, credentials: TandoorCredentials) {
        session.signIn(client, credentials)

        navHostController?.navigate("onboarding/welcome")

        favorites.init(client)
    }

    /** Replace the active session credentials without re-running onboarding. */
    fun updateCredentials(credentials: TandoorCredentials) {
        applicationScope.launch {
            pauseRepositorySync {
                mutations.transition(requireEmpty = false) {
                    session.updateCredentials(credentials)
                }
            }
        }
    }

    fun signOut(onSignedOut: () -> Unit) {
        applicationScope.launch {
            val signedOut = pauseRepositorySync {
                mutations.transition {
                    db.wipeAllData()
                    settings.setOnboardingCompleted(false)
                    session.signOut()
                    true
                }
            }
            if (signedOut == true) withContext(Dispatchers.Main) { onSignedOut() }
            else uiState.pendingChangesPreventSignOut = true
        }
    }
}
