@file:OptIn(ExperimentalTime::class)

package de.kitshn.repo

import androidx.room.Room
import de.kitshn.AppDatabase
import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.TandoorCredentials
import de.kitshn.api.tandoor.installTandoor
import de.kitshn.getRoomDatabase
import de.kitshn.session.NetworkObserver
import de.kitshn.session.TandoorSession
import de.kitshn.settings.SettingsRepo
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

private class FakeClock(var millis: Long = 1_000_000L) : Clock {
    override fun now() = Instant.fromEpochMilliseconds(millis)
}

class KeywordRepoTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val db: AppDatabase = getRoomDatabase(Room.inMemoryDatabaseBuilder<AppDatabase>())
    private val clock = FakeClock()

    // keywords on the fake server, served 2 per page so refreshes walk several pages
    private val serverKeywords = mutableMapOf(1 to "Vegan", 2 to "Vegan Desserts", 3 to "Breakfast")
    private var requests = 0
    private var failOnPage: Int? = null

    @AfterTest
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    private fun keywordJson(id: Int, name: String) =
        """{"id":$id,"name":"$name","created_at":"","updated_at":""}"""

    private fun client() = TandoorClient(TandoorCredentials("https://tandoor.example")).apply {
        httpClient = HttpClient(MockEngine { request ->
            requests++
            val page = request.url.parameters["page"]?.toInt() ?: 1
            if(page == failOnPage) throw IOException("offline")

            val all = serverKeywords.entries.toList()
            val results = all.drop((page - 1) * 2).take(2).joinToString(",") { keywordJson(it.key, it.value) }
            val next = if(page * 2 < all.size) "\"https://tandoor.example/api/keyword/?page=${page + 1}\"" else "null"
            respond(
                """{"count":${all.size},"next":$next,"previous":null,"results":[$results]}""",
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            )
        }) { installTandoor(this@apply) }
    }

    private fun repo(): KeywordRepo {
        val session = TandoorSession(SettingsRepo(), NetworkObserver(), scope).apply { client = client() }
        return KeywordRepo(db, session, maxAge = 3.days, retryAfterFailure = 1.minutes, clock = clock)
    }

    @Test
    fun resolvesNamesCaseInsensitivelyAndSkipsUnknownOnes() = runTest {
        assertEquals(listOf(1, 3), repo().idsByNames(listOf("vegan", "BREAKFAST", "burger")))
        assertEquals(2, requests, "should have walked both pages")
    }

    @Test
    fun downloadsOnlyOnceWhileFresh() = runTest {
        val repo = repo()
        repo.idsByNames(listOf("vegan"))
        requests = 0

        assertEquals(listOf(3), repo.idsByNames(listOf("breakfast", "burger")))
        assertEquals(0, requests)
    }

    @Test
    fun refreshesOnceOlderThanMaxAge() = runTest {
        val repo = repo()
        repo.idsByNames(listOf("vegan"))

        serverKeywords.remove(1)
        serverKeywords[4] = "Burger"
        clock.millis += 3.days.inWholeMilliseconds

        // new keywords are found and deleted ones are gone
        assertEquals(listOf(4), repo.idsByNames(listOf("vegan", "burger")))
    }

    @Test
    fun failedRefreshKeepsThePreviousIds() = runTest {
        val repo = repo()
        repo.idsByNames(listOf("vegan"))

        serverKeywords[4] = "Burger"
        clock.millis += 3.days.inWholeMilliseconds
        failOnPage = 2

        // the first page alone must not replace the ids
        assertEquals(listOf(1, 3), repo.idsByNames(listOf("vegan", "breakfast", "burger")))
    }

    @Test
    fun doesntRetryAFailedRefreshRightAway() = runTest {
        val repo = repo()
        failOnPage = 1
        assertEquals(emptyList(), repo.idsByNames(listOf("vegan")))

        failOnPage = null
        requests = 0
        assertEquals(emptyList(), repo.idsByNames(listOf("vegan")))
        assertEquals(0, requests)

        clock.millis += 1.minutes.inWholeMilliseconds
        assertEquals(listOf(1), repo.idsByNames(listOf("vegan")))
    }

    @Test
    fun localDatabaseResetForgetsTheIds() = runTest {
        repo().idsByNames(listOf("vegan"))
        db.deleteAllData()
        requests = 0

        assertEquals(listOf(1), repo().idsByNames(listOf("vegan")))
        assertEquals(2, requests)
    }
}
