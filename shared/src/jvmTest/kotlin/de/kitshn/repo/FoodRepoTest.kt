package de.kitshn.repo

import androidx.room.Room
import de.kitshn.AppDatabase
import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.TandoorCredentials
import de.kitshn.api.tandoor.installTandoor
import de.kitshn.db.entity.FoodEntity
import de.kitshn.getRoomDatabase
import de.kitshn.session.NetworkObserver
import de.kitshn.session.TandoorSession
import de.kitshn.settings.SettingsRepo
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

class FoodRepoTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val db: AppDatabase = getRoomDatabase(Room.inMemoryDatabaseBuilder<AppDatabase>())

    @AfterTest
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    private fun client() = TandoorClient(TandoorCredentials("https://tandoor.example")).apply {
        httpClient = HttpClient(MockEngine { request ->
            when(request.method) {
                HttpMethod.Post -> respond("""{"id":42,"name":"Tofu"}""", headers = jsonHeaders)
                else -> respond(
                    """{"count":1,"next":null,"previous":null,"results":[{"id":42,"name":"Tofu"}]}""",
                    headers = jsonHeaders
                )
            }
        }) { installTandoor(this@apply) }
    }

    private fun foodRepo(): FoodRepo {
        val session = TandoorSession(SettingsRepo(), NetworkObserver(), scope).apply { client = client() }
        val unitRepo = UnitRepo(db, session, scope)
        val categoryRepo = SupermarketCategoryRepo(db, session, scope)
        return FoodRepo(db, categoryRepo, unitRepo, session, scope)
    }

    // sync() holds the mutex while pushing offline-created foods; taking it again there deadlocked
    @Test
    fun syncPushesOfflineCreatedFoodWithoutDeadlock() = runBlocking {
        val repo = foodRepo()
        val localId = db.foodDao().insert(FoodEntity(name = "Tofu")).toInt()

        withTimeout(10.seconds) { repo.sync() }

        assertEquals(42, db.foodDao().findByLocalId(localId)?.remoteId)
    }
}
