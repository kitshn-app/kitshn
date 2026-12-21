package de.kitshn.db

import androidx.room.Room
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteException
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import de.kitshn.AppDatabase
import de.kitshn.db.entity.MutationOperation
import de.kitshn.getRoomDatabase
import de.kitshn.json
import de.kitshn.sync.MutationQueue
import de.kitshn.sync.MutationType
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MutationMigrationTest {
    @Test
    fun releasedDatabaseRecoversFromUnitNameAndRemoteIdCollisions() = migrate(
        prepare = {
            createExportedSchema()
            execSQL("INSERT INTO unit (id, remoteId, name) VALUES (3, 101, 'gram'), (7, NULL, 'Gramm')")
            execSQL("INSERT INTO food (id, name, ignore_shopping, properties_food_unit_id) VALUES (5, 'Reis', 0, 7)")
            val renameCrash = assertFailsWith<SQLiteException> {
                execSQL("UPDATE unit SET name = 'Gramm' WHERE id = 3")
            }
            assertTrue(renameCrash.message.orEmpty().contains("unit.name"))
            val createCrash = assertFailsWith<SQLiteException> {
                execSQL("UPDATE unit SET remoteId = 101 WHERE id = 7")
            }
            assertTrue(createCrash.message.orEmpty().contains("unit.remoteId"))
        },
        verify = { db ->
            val queue = MutationQueue(db, client = { null })
            val observation = json.parseToJsonElement("""{"id":101,"name":"Gramm"}""").jsonObject
            assertEquals(3, queue.ingest(MutationType.UNIT, observation))
            assertEquals("Gramm", db.unitDao().findByLocalId(3)?.name)
            val local = assertNotNull(db.unitDao().findByLocalId(7))
            assertEquals("Gramm", local.name)
            assertNull(local.remoteId)
            assertEquals(7, db.foodDao().findByLocalId(5)?.properties_food_unit_id)
            assertEquals(MutationOperation.CREATE, db.mutationDao().get(MutationType.UNIT, 7)?.operation)
        },
    )

    @Test
    fun supermarketOrderingSurvivesUpgradeFromRemoteKeyedJoins() = migrate(
        prepare = {
            createExportedSchema(skip = setOf("supermarket", "supermarket_category_to_supermarket"))
            createHistoricalTables("remote-keyed-supermarket")
            execSQL("INSERT INTO supermarket (id, name) VALUES (11, 'Market')")
            execSQL("INSERT INTO supermarket_category (id, remoteId, name) VALUES (23, 71, 'Bakery')")
            execSQL("INSERT INTO supermarket_category_to_supermarket VALUES (27, 11, 23, 4)")
        },
        verify = { db ->
            assertNotNull(db.supermarketDao().localIdByRemoteId(11))
        },
        verifySql = {
            prepare("""SELECT j.categoryLocalId, j.`order` FROM supermarket_category_to_supermarket j
                JOIN supermarket s ON s.id = j.supermarketLocalId WHERE s.remoteId = 11""").use {
                check(it.step()) { "The supermarket lost its category ordering" }
                assertEquals(23L, it.getLong(0))
                assertEquals(4L, it.getLong(1))
            }
        },
    )

    @Test
    fun embeddedShoppingGraphsPreserveOfflineCreationAndAmount() = migrate(
        prepare = {
            createHistoricalTables("embedded-shopping")
            execSQL("""INSERT INTO ShoppingItemEntity
                (id, shopping_lists, food, unit, amount, `order`, checked, created_by)
                VALUES (-3, '[]', '{"id":21,"name":"Rice"}', '{"id":10,"name":"kg"}',
                    2.5, 0, 0, '{"id":2,"username":"sam","display_name":"Sam"}')""")
            execSQL("""INSERT INTO ShoppingTransactionEntity (entryId, action, payload, timestamp)
                VALUES (-3, 'CREATE', '{"amount":2.5}', 111)""")
        },
        verifySql = {
            prepare("""SELECT f.name, u.name, s.remoteId, s.amount, s.id FROM ShoppingItemEntity s
                JOIN food f ON f.id = s.food_id JOIN unit u ON u.id = s.unit_id""").use {
                check(it.step()) { "The offline shopping row was lost during migration" }
                assertEquals("Rice", it.getText(0))
                assertEquals("kg", it.getText(1))
                assertEquals(true, it.isNull(2))
                assertEquals(2.5, it.getDouble(3))
                assertEquals(-3L, it.getLong(4))
            }
            prepare("SELECT action, payload, timestamp FROM legacy_shopping_transaction WHERE entryId = -3").use {
                check(it.step())
                assertEquals("CREATE", it.getText(0))
                assertEquals("""{"amount":2.5}""", it.getText(1))
                assertEquals(111L, it.getLong(2))
            }
        },
    )

    @Test
    fun embeddedUpdateImportsTheLastPayloadAndKeepsUnknownBaselineForReview() = migrate(
        prepare = {
            createHistoricalTables("embedded-shopping")
            execSQL("""INSERT INTO ShoppingItemEntity
                (id, shopping_lists, food, amount, `order`, checked, created_by)
                VALUES (17, '[]', '{"id":21,"name":"Rice"}', 1, 0, 0,
                    '{"id":2,"username":"sam","display_name":"Sam"}')""")
            execSQL("""INSERT INTO ShoppingTransactionEntity (entryId, action, payload, timestamp)
                VALUES (17, 'UPDATE', '{"amount":2}', 100), (17, 'UPDATE', '{"amount":3}', 101)""")
        },
        verify = { db ->
            val pending = assertNotNull(db.mutationDao().get(de.kitshn.sync.MutationType.SHOPPING, 17))
            assertEquals("{}", pending.baseline)
            assertEquals(3.0, db.shoppingDao().findByLocalId(17)?.amount)
            assertEquals(3.0, json.parseToJsonElement(pending.desired).jsonObject.getValue("amount").jsonPrimitive.content.toDouble())
        },
    )

    @Test
    fun malformedEmbeddedRowsAreKeptInTheArchiveWithoutBreakingRoomReads() = migrate(
        prepare = {
            createHistoricalTables("embedded-shopping")
            execSQL("""INSERT INTO ShoppingItemEntity
                (id, shopping_lists, food, amount, `order`, checked, created_by) VALUES
                (-3, '[]', '{"id":21,"name":"Rice"}', 2, 0, 0, '[]'),
                (-4, '[]', 'broken JSON', 1, 0, 0, '{}')""")
        },
        verify = { db ->
            assertNull(db.shoppingDao().findByLocalId(-3))
            assertNull(db.shoppingDao().findByLocalId(-4))
        },
        verifySql = {
            prepare("SELECT COUNT(*) FROM legacy_shopping_item WHERE id IN (-3, -4)").use {
                check(it.step())
                assertEquals(2L, it.getLong(0))
            }
        },
    )

    @Test
    fun draftVersionThreeKeepsPendingEditsAndTheirBaselines() = migrate(
        version = 3,
        prepare = {
            createExportedSchema(version = 2)
            execSQL("INSERT INTO mutation_gate VALUES (1,1,'owner')")
            execSQL("INSERT INTO unit (id,remoteId,name,norm_name) VALUES (3,101,'grams','grams')")
            execSQL("""INSERT INTO local_mutation(type,localId,remoteId,operation,baseline,desired,revision,state,retryAt,failures)
                VALUES ('UNIT',3,101,'UPDATE','{"name":"g"}','{"name":"grams"}',2,'READY',0,0)""")
        },
        verify = { db ->
            val pending = assertNotNull(db.mutationDao().get(de.kitshn.sync.MutationType.UNIT, 3))
            assertEquals("""{"name":"g"}""", pending.baseline)
            assertEquals("grams", db.unitDao().findByLocalId(3)?.name)
        },
        verifySql = {
            prepare("SELECT 1 FROM sqlite_master WHERE name = 'remote_snapshot'").use { assertFalse(it.step()) }
        },
    )

    private fun migrate(
        version: Int = 1,
        prepare: SQLiteConnection.() -> Unit,
        verify: suspend (AppDatabase) -> Unit = {},
        verifySql: SQLiteConnection.() -> Unit = {},
    ) = runBlocking {
        val dir = Files.createTempDirectory("kitshn-upgrade").toFile()
        val path = dir.resolve("old.db").absolutePath
        try {
            BundledSQLiteDriver().open(path).use {
                it.prepare()
                it.execSQL("PRAGMA user_version = $version")
            }
            repeat(2) {
                val db = getRoomDatabase(Room.databaseBuilder<AppDatabase>(name = path))
                try {
                    val gate = assertNotNull(db.mutationDao().gate())
                    assertEquals(true, gate.enabled)
                    verify(db)
                } finally {
                    db.close()
                }
            }
            BundledSQLiteDriver().open(path).use {
                it.verifySql()
                it.prepare("PRAGMA foreign_key_check").use { cursor -> assertFalse(cursor.step()) }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun SQLiteConnection.createHistoricalTables(name: String) {
        val resource = checkNotNull(MutationMigrationTest::class.java.getResource("/mutation-migration/$name.sql"))
        resource.openStream().bufferedReader().useLines { lines ->
            lines.filterNot { it.startsWith("--") }.forEach { execSQL(it) }
        }
    }

    private fun SQLiteConnection.createExportedSchema(skip: Set<String> = emptySet(), version: Int = 1) {
        val file = File("schemas/de.kitshn.AppDatabase/$version.json")
        val export = if (file.isFile) file else File("shared", file.path)
        val schema = json.parseToJsonElement(export.readText()).jsonObject.getValue("database").jsonObject
        for (element in schema.getValue("entities").jsonArray) {
            val entity = element.jsonObject
            val table = entity.getValue("tableName").jsonPrimitive.content
            if (table in skip) continue
            val statements = listOf(entity) + entity["indices"]?.jsonArray.orEmpty().map { it.jsonObject }
            for (statement in statements) {
                execSQL(statement.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            }
        }
        if (skip.isEmpty()) {
            for (statement in schema["setupQueries"]?.jsonArray.orEmpty()) {
                execSQL(statement.jsonPrimitive.content)
            }
        }
    }
}
