package de.kitshn.sync

import androidx.room.Room
import de.kitshn.AppDatabase
import de.kitshn.SettingsViewModel
import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.TandoorCredentials
import de.kitshn.api.tandoor.route.TandoorServerSettings
import de.kitshn.api.tandoor.model.TandoorUnit
import de.kitshn.db.entity.UnitEntity
import de.kitshn.db.entity.MutationEntity
import de.kitshn.db.entity.MutationOperation
import de.kitshn.db.entity.MutationState
import de.kitshn.getRoomDatabase
import de.kitshn.json
import de.kitshn.repo.FoodRepo
import de.kitshn.repo.ShoppingRepo
import de.kitshn.repo.TandoorShoppingListEntryCreationRequest
import de.kitshn.repo.UnitRepo
import de.kitshn.session.NetworkObserver
import de.kitshn.session.TandoorSession
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngineBase
import io.ktor.client.engine.HttpClientEngineConfig
import io.ktor.client.engine.callContext
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.Headers
import io.ktor.http.HttpMethod
import io.ktor.http.HttpProtocolVersion
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.encodedPath
import io.ktor.util.date.GMTDate
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.InternalAPI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShoppingMutationTest {
    @Test
    fun repositoryEditsAreImmediatelyVisibleOfflineAndOnlyUseTheNewWriter() = withShoppingItem {
        val repositoryJob = Job()
        val scope = CoroutineScope(repositoryJob + Dispatchers.Default)
        try {
            val session = TandoorSession(SettingsViewModel(), NetworkObserver(), scope)
            val units = UnitRepo(db, session, queue, scope)
            val foods = FoodRepo(db, session, queue, scope)
            val shopping = ShoppingRepo(db, units, foods, session, queue)

            assertFailsWith<IllegalArgumentException> {
                shopping.createBulk(listOf(
                    TandoorShoppingListEntryCreationRequest("Flour", amount = 2.0, unitName = "cup"),
                    TandoorShoppingListEntryCreationRequest("Salt", amount = Double.NaN),
                ))
            }
            assertTrue(db.foodDao().matchingNames("flour", "Flour").isEmpty())
            assertTrue(db.unitDao().matchingNames("cup", "cup").isEmpty())
            assertFalse(db.mutationDao().hasPending())

            assertEquals(4.0, shopping.updateAmount(itemId, 4.0)?.amount)
            val saved = json.parseToJsonElement(assertNotNull(pending()).desired).jsonObject
            assertEquals(mapOf("amount" to JsonPrimitive(4.0)), saved.toMap())
            assertTrue(db.shoppingDao().getPendingTransactions().isEmpty())
            assertTrue(server.patches.isEmpty())

            val newItem = assertNotNull(shopping.create(
                TandoorShoppingListEntryCreationRequest("Bread", amount = 2.0, unitName = "loaf")
            ))
            val foodCreate = assertNotNull(db.mutationDao().get(MutationType.FOOD, newItem.food.id))
            val unitId = assertNotNull(newItem.unit).id
            assertNotNull(db.mutationDao().get(MutationType.UNIT, unitId))
            assertNotNull(db.mutationDao().get(MutationType.SHOPPING, newItem.id))
            assertEquals(newItem.food.id, foods.findOrCreate(" bread ").id)
            assertEquals(unitId, units.findOrCreate("Loaf").id)
            assertEquals(foodCreate, db.mutationDao().get(MutationType.FOOD, newItem.food.id))

            shopping.delete(newItem.id)
            assertNull(db.shoppingDao().findByLocalId(newItem.id))
            assertNull(db.mutationDao().get(MutationType.SHOPPING, newItem.id))

            assertNull(shopping.updateAmount(999, 1.0))
            assertNull(db.mutationDao().get(MutationType.SHOPPING, 999))
        } finally {
            repositoryJob.cancelAndJoin()
        }
    }

    @Test
    fun pendingMutationPreventsSwitchingTheDatabase() = withShoppingItem {
        editAmount(2.0)
        assertNull(queue.transition<Unit> { error("Must preserve pending work") })
        queue.sync()
        assertEquals("safe to switch", queue.transition { "safe to switch" })
    }

    @Test
    fun anAcknowledgedShoppingChangeSurvivesAnOlderCollectionObservation() = withShoppingItem {
        val oldPage = server.row
        val pull = assertNotNull(queue.captureScope())
        editAmount(5.0)
        queue.sync()
        assertNull(pending())

        queue.ingest(MutationType.SHOPPING, oldPage, pull)

        assertEquals(5.0, localAmount())
        assertNull(pending())
        assertEquals(listOf(5.0), server.patchedAmounts())
    }

    @Test
    fun recoveryAcceptsTheServerRoundedAmountAfterALostPatchResponse() {
        for ((version, rounded) in listOf("2.5.3" to 1.23, "2.6.9" to 1.2346)) {
            withShoppingItem {
                client.container.serverSettings = TandoorServerSettings(version)
                editAmount(1.234567)
                server.afterUpdate = {
                    server.setField("amount", JsonPrimitive(rounded))
                    throw CancellationException("server committed and rounded before replying")
                }

                assertFailsWith<CancellationException> { queue.sync() }
                client.container.serverSettings = null
                reopen()
                queue.sync()

                assertEquals(listOf(1.234567), server.patchedAmounts(), version)
                assertNull(pending(), version)
                assertEquals(rounded, localAmount(), version)
            }
        }
    }

    @Test
    fun failedLocalTransactionRollsBackBothAmountAndIntent() = withShoppingItem {
        assertFailsWith<IllegalStateException> {
            queue.localWrite {
                queue.edit(queue.shopping, itemId) { it.copy(amount = 8.0) }
                error("simulated failure before commit")
            }
        }

        assertEquals(1.0, localAmount())
        assertNull(pending())
        queue.sync()
        assertTrue(server.patches.isEmpty())
    }

    @Test
    fun offlineEditsFoldAndSurviveReopenWithOneRemoteWrite() = withShoppingItem {
        editAmount(2.0)
        editAmount(3.0)
        reopen()

        assertEquals(3.0, localAmount())
        assertNotNull(pending())
        queue.sync()
        val readsAfterReplay = server.fetches
        queue.sync()

        assertEquals(readsAfterReplay, server.fetches, "A drained queue should not even fetch details")
        assertEquals(listOf(3.0), server.patchedAmounts())
        assertNull(pending())
    }

    @Test
    fun revertBeforeDispatchLeavesNothingToSend() = withShoppingItem {
        editAmount(2.0)
        editAmount(1.0)
        queue.sync()

        assertEquals(1.0, localAmount())
        assertNull(pending())
        assertTrue(server.patches.isEmpty())
    }

    @Test
    fun aLegacyQueuedUnitAssignmentStillReplaysAfterReopen() = withShoppingItem {
        val unit = json.parseToJsonElement("""{"id":42,"name":"kg"}""").jsonObject
        val localUnitId = assertNotNull(queue.ingest(MutationType.UNIT, unit))
        queue.localWrite {
            val item = assertNotNull(db.shoppingDao().findByLocalId(itemId))
            db.shoppingDao().update(item.copy(unit_id = localUnitId))
            db.mutationDao().put(MutationEntity(
                MutationType.SHOPPING, itemId, 501, MutationOperation.UPDATE,
                baseline = """{"amount":1,"unit":null,"checked":false}""",
                desired = """{"unit":$localUnitId}""",
            ))
        }
        reopen()
        queue.sync()

        assertEquals(JsonPrimitive(42), server.patches.single().getValue("unit").jsonObject["id"])
        assertEquals(localUnitId, db.shoppingDao().findByLocalId(itemId)?.unit_id)
        assertNull(pending())
    }

    @Test
    fun anExplicitUnitClearSurvivesReopenAndSendsNull() = withShoppingItem {
        server.setField("unit", json.parseToJsonElement("""{"id":42,"name":"kg"}"""))
        queue.ingest(MutationType.SHOPPING, server.row)
        assertNotNull(db.shoppingDao().findByLocalId(itemId)?.unit_id)
        queue.edit(queue.shopping, itemId) { it.copy(unit = null) }

        reopen()
        queue.sync()

        assertEquals(JsonNull, server.patches.single()["unit"])
        assertNull(db.shoppingDao().findByLocalId(itemId)?.unit_id)
        assertNull(pending())
    }

    @Test
    fun conflictingAmountPreservesLocalAndServerValuesAcrossRestart() = withShoppingItem {
        editAmount(2.0)
        server.setField("amount", JsonPrimitive(3.0))

        queue.sync()
        reopen()
        queue.sync()

        assertEquals(2.0, localAmount())
        assertEquals(3.0, server.amount())
        assertNotNull(pending())
        assertTrue(server.patches.isEmpty())
    }

    @Test
    fun serverCheckAndLocalAmountConvergeWithoutEditingFood() = withShoppingItem {
        val food = json.parseToJsonElement("""{"id":301,"name":"Rice","description":"Long grain"}""").jsonObject
        val foodId = assertNotNull(queue.ingest(MutationType.FOOD, food))
        editAmount(2.0)
        server.setField("checked", JsonPrimitive(true))
        queue.sync()

        val row = assertNotNull(db.shoppingDao().findByLocalId(itemId))
        assertTrue(row.checked)
        assertEquals(2.0, row.amount)
        assertEquals(JsonPrimitive(true), server.patches.single()["checked"])
        assertTrue(server.patches.single().keys.all { it == "amount" || it == "checked" })
        assertEquals("Long grain", db.foodDao().findByLocalId(foodId)?.description)
        assertNull(pending())
    }

    @Test
    fun anEditCommitsWhileAnEarlierRevisionIsInFlight() = withShoppingItem {
        editAmount(2.0)
        val requestStarted = CompletableDeferred<Unit>()
        val returnResponse = CompletableDeferred<Unit>()
        server.afterUpdate = {
            requestStarted.complete(Unit)
            returnResponse.await()
        }

        coroutineScope {
            val replay = async { queue.sync() }
            requestStarted.await()
            editAmount(3.0)
            assertEquals(3.0, localAmount())
            returnResponse.complete(Unit)
            replay.await()
        }
        queue.sync()
        assertEquals(listOf(2.0, 3.0), server.patchedAmounts())
        assertEquals(3.0, localAmount())
        assertNull(pending())
    }

    @Test
    fun recoveryPreservesANewerEditStoredByTheEarlierQueue() = withShoppingItem {
        editAmount(2.0)
        server.afterUpdate = { throw CancellationException("response lost") }
        assertFailsWith<CancellationException> { queue.sync() }

        val frozen = assertNotNull(pending())
        val item = assertNotNull(db.shoppingDao().findByLocalId(itemId))
        db.shoppingDao().update(item.copy(amount = 3.0))
        db.mutationDao().put(frozen.copy(
            desired = """{"model":{"amount":3.0},"changes":["amount"]}""",
            revision = frozen.revision + 1,
        ))
        reopen()
        queue.sync()

        assertEquals(listOf(2.0, 3.0), server.patchedAmounts())
        assertEquals(3.0, localAmount())
        assertNull(pending())
    }

    @Test
    fun aLostPartialUpdateReplaysOnlyTheAssignmentsStillMissing() = withShoppingItem {
        queue.edit(queue.shopping, itemId) { it.copy(amount = 2.0, _checked = true) }
        server.afterUpdate = {
            server.setField("checked", JsonPrimitive(false))
            throw CancellationException("response lost after the amount changed")
        }

        assertFailsWith<CancellationException> { queue.sync() }
        reopen()
        queue.sync()

        assertEquals(2, server.patches.size)
        assertEquals(mapOf("checked" to JsonPrimitive(true)), server.patches.last().toMap())
        assertEquals(2.0, localAmount())
        assertTrue(assertNotNull(db.shoppingDao().findByLocalId(itemId)).checked)
        assertNull(pending())
    }

    @Test
    fun aChangedUnitNeedsReviewBeforeSendingAnOfflineAmountInTheOldUnit() = withShoppingItem {
        editAmount(30.0)
        server.setField("unit", json.parseToJsonElement("""{"id":42,"name":"kg"}"""))

        queue.sync()

        assertEquals(MutationState.CONFLICT, pending()?.state)
        assertTrue(server.patches.isEmpty())
        assertEquals(30.0, localAmount())
    }

    @Test
    fun anUncertainCreateStaysPendingAndIsNeverRepostedAfterRestart() = withShoppingItem {
        val template = assertNotNull(db.shoppingDao().findByLocalId(itemId))
        val newId = queue.create(queue.shopping) {
            db.shoppingDao().insertReturningId(template.copy(id = 0, remoteId = null))
        }.id
        server.onCreate = { payload ->
            assertEquals(JsonPrimitive(301), payload.getValue("food").jsonObject["id"])
            assertEquals(JsonPrimitive("Rice"), payload.getValue("food").jsonObject["name"])
            throw CancellationException("connection lost after POST")
        }

        assertFailsWith<CancellationException> { queue.sync() }
        reopen()
        queue.sync()
        queue.sync()

        assertEquals(1, server.creates)
        assertNull(db.shoppingDao().findByLocalId(newId)?.remoteId)
        assertEquals(MutationState.UNCERTAIN_CREATE, db.mutationDao().get(MutationType.SHOPPING, newId)?.state)
    }

    @Test
    fun aPartialResponseKeepsTheDispatchUntilDetailConfirmsTheAmount() = withShoppingItem {
        editAmount(2.0)
        server.patchResponse = { JsonObject(it - "amount") }
        queue.sync()

        val waiting = assertNotNull(pending())
        assertEquals(MutationState.RETRY, waiting.state)
        assertNotNull(waiting.flight)
        assertEquals(2.0, localAmount())
        timestamp = waiting.retryAt
        queue.sync()
        assertEquals(listOf(2.0), server.patchedAmounts())
        assertNull(pending())
    }

    @Test
    fun linkingAnUncertainCreatePreservesEditsMadeAfterDispatch() = withShoppingItem {
        val original = assertNotNull(db.shoppingDao().findByLocalId(itemId))
        val alias = queue.create(queue.shopping) {
            db.shoppingDao().insertReturningId(original.copy(id = 0, remoteId = null))
        }.id
        server.onCreate = { throw CancellationException("response lost") }
        assertFailsWith<CancellationException> { queue.sync() }
        reopen()
        queue.sync()
        queue.edit(queue.shopping, alias) { it.copy(amount = 2.0) }
        val issue = assertNotNull(db.mutationDao().get(MutationType.SHOPPING, alias))
        assertTrue(queue.link(issue, 501))
        queue.sync()

        assertEquals(1, server.creates)
        assertEquals(2.0, localAmount())
        assertNull(db.shoppingDao().findByLocalId(alias))
        assertNull(pending())
    }

    @Test
    fun unitCreateReturningAnExistingIdentityReassignsShoppingAndFood() = withShoppingItem {
        val units = db.unitDao()
        val foodId = assertNotNull(db.shoppingDao().findByLocalId(itemId)).food_id
        val mapped = units.insert(UnitEntity(remoteId = 42, name = "gram")).toInt()
        val alias = queue.localWrite {
            val id = create(unit) { units.insert(UnitEntity(name = "g")) }.id
            val food = requireNotNull(db.foodDao().findByLocalId(foodId))
            db.foodDao().update(food.copy(properties_food_unit_id = id))
            id
        }
        queue.edit(queue.shopping, itemId) { it.copy(unit = TandoorUnit(id = alias, name = "g")) }
        server.onUnitCreate = { json.parseToJsonElement("""{"id":42,"name":"gram"}""").jsonObject }
        queue.sync()

        assertNull(units.findByLocalId(alias))
        assertEquals(mapped, db.foodDao().findByLocalId(foodId)?.properties_food_unit_id)
        assertEquals(mapped, db.shoppingDao().findByLocalId(itemId)?.unit_id)
        assertEquals(42, server.patches.single().getValue("unit").jsonObject.getValue("id").jsonPrimitive.content.toInt())
        assertNull(pending())
    }

    @Test
    fun revertingWhileTheEarlierAmountIsInFlightReplaysTheReversion() = withShoppingItem {
        editAmount(2.0)
        server.afterUpdate = {
            editAmount(1.0)
            assertEquals(1.0, localAmount())
        }
        queue.sync()
        assertEquals(listOf(2.0, 1.0), server.patchedAmounts())
        assertNull(pending())
    }

    @Test
    fun staleConflictResolutionPreservesTheNewerEdit() = withShoppingItem {
        editAmount(2.0)
        server.setField("amount", JsonPrimitive(3.0))
        queue.sync()
        val issue = assertNotNull(pending())
        assertEquals(MutationState.CONFLICT, issue.state)
        editAmount(4.0)
        queue.resolve(issue, false)
        assertEquals(4.0, localAmount())
        queue.sync()
        queue.resolve(assertNotNull(pending()), true)
        queue.sync()
        assertEquals(4.0, server.amount())
        assertNull(pending())
    }

    @Test
    fun aDeleteThatReturnsNotFoundClearsTheTombstone() = withShoppingItem {
        queue.delete(MutationType.SHOPPING, itemId)
        queue.sync()

        assertEquals(1, server.deletes)
        assertNull(db.shoppingDao().findByLocalId(itemId))
        assertNull(pending())
    }

    @Test
    fun switchingAccountBetweenFetchAndPatchPreservesPendingWork() = withShoppingItem {
        editAmount(2.0)
        server.afterFetch = { owner = "another space" }
        queue.sync()
        queue.sync()

        assertTrue(server.patches.isEmpty())
        assertNotNull(pending())
        assertEquals(2.0, localAmount())
    }

    private fun withShoppingItem(test: suspend Fixture.() -> Unit) = runBlocking {
        val directory = Files.createTempDirectory("kitshn-shopping-test").toFile()
        val fixture = Fixture(directory.resolve("test.db").absolutePath)
        try {
            fixture.seed()
            fixture.test()
        } finally {
            fixture.close()
            directory.deleteRecursively()
        }
    }

    private class Fixture(private val path: String) {
        val server = ShoppingServer()
        val client = TandoorClient(TandoorCredentials("http://tandoor.test")).apply {
            httpClient.close()
            httpClient = HttpClient(server)
        }
        var db = open()
        var owner = "shopping household"
        var timestamp = 0L
        var queue = MutationQueue(db, client = { client }, identity = { owner }, now = { timestamp })
        var itemId = 0

        private fun open() = getRoomDatabase(Room.databaseBuilder<AppDatabase>(name = path))

        suspend fun seed() {
            queue.ingest(MutationType.SHOPPING, server.row)
            itemId = assertNotNull(db.shoppingDao().localIdByRemoteId(501))
        }

        suspend fun reopen() {
            db.close()
            db = open()
            queue = MutationQueue(db, client = { client }, identity = { owner }, now = { timestamp })
        }

        fun close() {
            db.close()
            client.httpClient.close()
            client.longHttpClient.close()
            server.close()
        }

        suspend fun editAmount(amount: Double) {
            queue.edit(queue.shopping, itemId) { it.copy(amount = amount) }
        }

        suspend fun localAmount() = assertNotNull(db.shoppingDao().findByLocalId(itemId)).amount
        suspend fun pending() = db.mutationDao().get(MutationType.SHOPPING, itemId)
    }

    private class ShoppingServer : HttpClientEngineBase("ShoppingTest") {
        override val config = HttpClientEngineConfig()

        var row = json.parseToJsonElement(
            """{"id":501,"amount":1,"food":{"id":301,"name":"Rice"},"unit":null,"order":0,"checked":false,"created_by":{"id":21,"username":"sam","display_name":"Sam"}}"""
        ).jsonObject
        val patches = mutableListOf<JsonObject>()
        var afterUpdate: suspend () -> Unit = {}
        var patchResponse: (JsonObject) -> JsonObject = { it }
        var afterFetch: () -> Unit = {}
        var onUnitCreate: () -> JsonObject = { error("Unexpected unit create") }
        var creates = 0
        var deletes = 0
        var fetches = 0
        var onCreate: (JsonObject) -> JsonObject = { error("An amount edit cannot create a server row") }

        fun amount() = row.getValue("amount").jsonPrimitive.double
        fun patchedAmounts() = patches.map { it.getValue("amount").jsonPrimitive.double }

        fun setField(key: String, value: JsonElement) {
            row = JsonObject(row + (key to value))
        }

        @OptIn(InternalAPI::class)
        override suspend fun execute(data: HttpRequestData): HttpResponseData {
            val path = data.url.encodedPath
            val response = when (data.method) {
                HttpMethod.Get -> {
                    assertEquals("/api/shopping-list-entry/501/", path)
                    fetches++
                    afterFetch()
                    row
                }
                HttpMethod.Patch -> {
                    assertEquals("/api/shopping-list-entry/501/", path)
                    val payload = data.jsonBody()
                    row = JsonObject(row + payload)
                    patches += payload
                    val callback = afterUpdate
                    afterUpdate = {}
                    callback()
                    patchResponse(row)
                }
                HttpMethod.Post -> {
                    if (path == "/api/unit/") return reply(HttpStatusCode.OK, onUnitCreate())
                    assertEquals("/api/shopping-list-entry/", path)
                    creates++
                    onCreate(data.jsonBody())
                }
                HttpMethod.Delete -> {
                    assertEquals("/api/shopping-list-entry/501/", path)
                    deletes++
                    return reply(HttpStatusCode.NotFound, JsonObject(emptyMap()))
                }
                else -> error("Unexpected ${data.method} $path")
            }
            return reply(HttpStatusCode.OK, response)
        }

        @OptIn(InternalAPI::class)
        private suspend fun reply(status: HttpStatusCode, body: JsonObject) = HttpResponseData(
            status, GMTDate(), Headers.Empty, HttpProtocolVersion.HTTP_1_1,
            ByteReadChannel(body.toString().encodeToByteArray()), callContext(),
        )

        private fun HttpRequestData.jsonBody(): JsonObject =
            json.decodeFromString((body as OutgoingContent.ByteArrayContent).bytes().decodeToString())
    }
}
