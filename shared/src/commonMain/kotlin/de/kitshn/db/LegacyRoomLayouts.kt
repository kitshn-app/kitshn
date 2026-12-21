package de.kitshn.db

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import de.kitshn.api.tandoor.model.shopping.TandoorShoppingList
import de.kitshn.api.tandoor.model.shopping.TandoorShoppingListEntryCreatedBy
import de.kitshn.api.tandoor.model.shopping.TandoorShoppingListEntryListRecipeData
import de.kitshn.json
import kotlinx.serialization.SerializationException

private fun SQLiteConnection.columns(table: String): Set<String> =
    prepare("PRAGMA table_info(`$table`)").use { rows ->
        buildSet { while (rows.step()) add(rows.getText(1)) }
    }

// The same v1 filename was used by the embedded-JSON and relational builds.
internal fun upgradeLegacyLayout(db: SQLiteConnection) {
    if ("food" in db.columns("ShoppingItemEntity")) {
        db.execSQL("ALTER TABLE ShoppingTransactionEntity RENAME TO legacy_shopping_transaction")
        db.execSQL("ALTER TABLE ShoppingItemEntity RENAME TO legacy_shopping_item")
        createRelationalTables(db)
        importEmbeddedShopping(db)
    } else if ("remoteId" !in db.columns("supermarket")) {
        db.execSQL("ALTER TABLE supermarket ADD COLUMN remoteId INTEGER")
        db.execSQL("UPDATE supermarket SET remoteId = id")
        db.execSQL("ALTER TABLE supermarket_category_to_supermarket RENAME COLUMN supermarketId TO supermarketLocalId")
        db.execSQL("DROP INDEX IF EXISTS index_supermarket_category_to_supermarket_supermarketId")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_supermarket_category_to_supermarket_supermarketLocalId ON supermarket_category_to_supermarket(supermarketLocalId)")
    }
}

// Frozen DDL from the exported relational schema. This runs only for the two-table layout.
private fun createRelationalTables(db: SQLiteConnection) {
    db.execSQL("CREATE TABLE IF NOT EXISTS `unit` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remoteId` INTEGER, `name` TEXT NOT NULL, `norm_name` TEXT NOT NULL, `plural_name` TEXT, `description` TEXT, `base_unit` TEXT, `open_data_slug` TEXT)")
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_unit_remoteId` ON `unit` (`remoteId`)")
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_unit_norm_name` ON `unit` (`norm_name`)")
    db.execSQL("CREATE TABLE IF NOT EXISTS `unit_pending_delete` (`remoteId` INTEGER NOT NULL, `name` TEXT NOT NULL, PRIMARY KEY(`remoteId`))")
    db.execSQL("CREATE TABLE IF NOT EXISTS `supermarket_category` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remoteId` INTEGER, `name` TEXT NOT NULL, `norm_name` TEXT NOT NULL, `description` TEXT)")
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_supermarket_category_remoteId` ON `supermarket_category` (`remoteId`)")
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_supermarket_category_norm_name` ON `supermarket_category` (`norm_name`)")
    db.execSQL("CREATE TABLE IF NOT EXISTS `supermarket_category_pending_delete` (`remoteId` INTEGER NOT NULL, `name` TEXT NOT NULL, PRIMARY KEY(`remoteId`))")
    db.execSQL("CREATE TABLE IF NOT EXISTS `food` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remoteId` INTEGER, `name` TEXT NOT NULL, `norm_name` TEXT NOT NULL, `plural_name` TEXT, `description` TEXT, `url` TEXT, `recipe_id` INTEGER, `recipe_name` TEXT, `recipe_url` TEXT, `properties_food_amount` REAL, `properties_food_unit_id` INTEGER, `fdc_id` INTEGER, `full_name` TEXT, `supermarket_category_id` INTEGER, `ignore_shopping` INTEGER NOT NULL, `open_data_slug` TEXT, FOREIGN KEY(`properties_food_unit_id`) REFERENCES `unit`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , FOREIGN KEY(`supermarket_category_id`) REFERENCES `supermarket_category`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )")
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_food_remoteId` ON `food` (`remoteId`)")
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_food_norm_name` ON `food` (`norm_name`)")
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_food_properties_food_unit_id` ON `food` (`properties_food_unit_id`)")
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_food_supermarket_category_id` ON `food` (`supermarket_category_id`)")
    db.execSQL("CREATE TABLE IF NOT EXISTS `food_pending_delete` (`remoteId` INTEGER NOT NULL, `name` TEXT NOT NULL, PRIMARY KEY(`remoteId`))")
    db.execSQL("CREATE TABLE IF NOT EXISTS `ShoppingItemEntity` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remoteId` INTEGER, `list_recipe` INTEGER, `shopping_lists` TEXT NOT NULL, `food_id` INTEGER NOT NULL, `unit_id` INTEGER, `amount` REAL NOT NULL, `order` INTEGER NOT NULL, `checked` INTEGER NOT NULL, `created_by` TEXT NOT NULL, `created_at` TEXT, `list_recipe_data` TEXT, `meal_plan_id` INTEGER, `lastSyncError` TEXT, FOREIGN KEY(`unit_id`) REFERENCES `unit`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL , FOREIGN KEY(`food_id`) REFERENCES `food`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_ShoppingItemEntity_remoteId` ON `ShoppingItemEntity` (`remoteId`)")
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_ShoppingItemEntity_unit_id` ON `ShoppingItemEntity` (`unit_id`)")
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_ShoppingItemEntity_food_id` ON `ShoppingItemEntity` (`food_id`)")
    db.execSQL("CREATE TABLE IF NOT EXISTS `ShoppingTransactionEntity` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `entryId` INTEGER NOT NULL, `action` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, FOREIGN KEY(`entryId`) REFERENCES `ShoppingItemEntity`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_ShoppingTransactionEntity_entryId` ON `ShoppingTransactionEntity` (`entryId`)")
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_ShoppingTransactionEntity_entryId_action` ON `ShoppingTransactionEntity` (`entryId`, `action`)")
    db.execSQL("CREATE TABLE IF NOT EXISTS `shopping_list` (`id` INTEGER NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `color` TEXT, PRIMARY KEY(`id`))")
    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_shopping_list_id` ON `shopping_list` (`id`)")
    db.execSQL("CREATE TABLE IF NOT EXISTS `supermarket` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remoteId` INTEGER, `name` TEXT NOT NULL, `description` TEXT)")
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_supermarket_remoteId` ON `supermarket` (`remoteId`)")
    db.execSQL("CREATE TABLE IF NOT EXISTS `supermarket_category_to_supermarket` (`id` INTEGER NOT NULL, `supermarketLocalId` INTEGER NOT NULL, `categoryLocalId` INTEGER NOT NULL, `order` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`supermarketLocalId`) REFERENCES `supermarket`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`categoryLocalId`) REFERENCES `supermarket_category`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_supermarket_category_to_supermarket_supermarketLocalId` ON `supermarket_category_to_supermarket` (`supermarketLocalId`)")
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_supermarket_category_to_supermarket_categoryLocalId` ON `supermarket_category_to_supermarket` (`categoryLocalId`)")
    db.execSQL("CREATE TABLE IF NOT EXISTS `repo_meta` (`repoName` TEXT NOT NULL, `updatedAtWatermark` TEXT, `lastSyncedAt` INTEGER NOT NULL, `recentDeltaItemCount` INTEGER NOT NULL, `cursorPage` INTEGER NOT NULL, `cursorPageSize` INTEGER, `lastReconciledAt` INTEGER NOT NULL, PRIMARY KEY(`repoName`))")
}

private fun importEmbeddedShopping(db: SQLiteConnection) {
    // A negative embedded definition ID was a placeholder shared by many different names.
    // Leave malformed records in the original tables for recovery.
    for (table in listOf("supermarket_category", "food", "unit")) {
        val column = if (table == "supermarket_category") "food" else table
        val path = if (table == "supermarket_category") "$.supermarket_category" else "$"
        db.execSQL("""
            WITH refs AS (
                SELECT json_extract($column, '$path.id') AS remote,
                       json_extract($column, '$path.name') AS name
                FROM legacy_shopping_item WHERE json_valid($column)
            )
            INSERT INTO $table (remoteId, name, norm_name${if (table == "food") ", ignore_shopping" else ""})
            SELECT CASE WHEN remote > 0 THEN remote END, name, ''${if (table == "food") ", 0" else ""}
            FROM refs WHERE length(trim(name)) > 0
            GROUP BY CASE WHEN remote > 0 THEN remote END, CASE WHEN remote > 0 THEN '' ELSE name END
        """.trimIndent())
        db.prepare("SELECT id, name FROM $table").use { rows ->
            db.prepare("UPDATE $table SET norm_name = ? WHERE id = ?").use { update ->
                while (rows.step()) {
                    update.bindText(1, rows.getText(1).toNormString())
                    update.bindLong(2, rows.getLong(0))
                    update.step()
                    update.reset()
                }
            }
        }
    }
    db.execSQL("""
        UPDATE food SET supermarket_category_id = (
            SELECT c.id FROM legacy_shopping_item i JOIN supermarket_category c
                ON c.remoteId = json_extract(CASE WHEN json_valid(i.food) THEN i.food ELSE '{}' END, '$.supermarket_category.id')
            WHERE json_valid(i.food) AND json_extract(CASE WHEN json_valid(i.food) THEN i.food ELSE '{}' END, '$.id') = food.remoteId LIMIT 1
        )
    """.trimIndent())
    db.execSQL("""
        INSERT INTO ShoppingItemEntity
            (id, remoteId, list_recipe, shopping_lists, food_id, unit_id, amount, `order`,
             checked, created_by, created_at, list_recipe_data, meal_plan_id)
        SELECT i.id, CASE WHEN i.id > 0 THEN i.id END, i.list_recipe, i.shopping_lists,
               f.id, u.id, i.amount, i.`order`, i.checked, i.created_by, i.created_at, i.list_recipe_data,
               (SELECT json_extract(t.payload, '$.mealPlanId') FROM legacy_shopping_transaction t
                WHERE t.entryId = i.id AND t.action = 'CREATE' AND json_valid(t.payload) LIMIT 1)
        FROM legacy_shopping_item i
        JOIN food f ON f.remoteId = json_extract(CASE WHEN json_valid(i.food) THEN i.food ELSE '{}' END, '$.id')
            OR (f.remoteId IS NULL AND json_extract(CASE WHEN json_valid(i.food) THEN i.food ELSE '{}' END, '$.id') <= 0 AND f.name = json_extract(CASE WHEN json_valid(i.food) THEN i.food ELSE '{}' END, '$.name'))
        LEFT JOIN unit u ON u.remoteId = json_extract(CASE WHEN json_valid(i.unit) THEN i.unit ELSE '{}' END, '$.id')
            OR (u.remoteId IS NULL AND json_extract(CASE WHEN json_valid(i.unit) THEN i.unit ELSE '{}' END, '$.id') <= 0 AND u.name = json_extract(CASE WHEN json_valid(i.unit) THEN i.unit ELSE '{}' END, '$.name'))
        WHERE json_valid(i.food) AND (i.unit IS NULL OR json_valid(i.unit))
            AND json_valid(i.shopping_lists) AND json_valid(i.created_by)
            AND (i.list_recipe_data IS NULL OR json_valid(i.list_recipe_data))
    """.trimIndent())
    // Syntax-valid JSON can still lack fields required by the Room converters.
    // The unmodified source is retained when a row cannot be loaded.
    db.prepare("SELECT id, shopping_lists, created_by, list_recipe_data FROM ShoppingItemEntity").use { rows ->
        db.prepare("DELETE FROM ShoppingItemEntity WHERE id = ?").use { delete ->
            while (rows.step()) {
                try {
                    json.decodeFromString<List<TandoorShoppingList>>(rows.getText(1))
                    json.decodeFromString<TandoorShoppingListEntryCreatedBy>(rows.getText(2))
                    if (!rows.isNull(3)) json.decodeFromString<TandoorShoppingListEntryListRecipeData>(rows.getText(3))
                } catch (_: SerializationException) {
                    delete.bindLong(1, rows.getLong(0))
                    delete.step()
                    delete.reset()
                }
            }
        }
    }
    db.execSQL("""
        INSERT INTO ShoppingTransactionEntity (entryId, action, timestamp)
        SELECT t.entryId, t.action, t.timestamp FROM legacy_shopping_transaction t
        JOIN ShoppingItemEntity i ON i.id = t.entryId
        WHERE t.action IN ('CHECK', 'UNCHECK', 'DELETE')
        ORDER BY t.id
    """.trimIndent())
    // Legacy CREATE is represented by an unbound row. UPDATE included a payload
    // and the old writer didn't always copy its unit onto the visible row.
    db.execSQL("""
        UPDATE ShoppingItemEntity AS item SET amount = (
            SELECT json_extract(t.payload, '$.amount') FROM legacy_shopping_transaction t
            WHERE t.entryId = item.id AND t.action = 'UPDATE' AND json_valid(t.payload)
                AND json_type(t.payload, '$.amount') IN ('integer', 'real')
            ORDER BY t.id DESC LIMIT 1
        )
        WHERE EXISTS (
            SELECT 1 FROM legacy_shopping_transaction t
            WHERE t.entryId = item.id AND t.action = 'UPDATE' AND json_valid(t.payload)
                AND json_type(t.payload, '$.amount') IN ('integer', 'real')
        )
    """.trimIndent())
    db.execSQL("""
        INSERT INTO ShoppingTransactionEntity (entryId, action, timestamp)
        SELECT t.entryId, 'UPDATE_AMOUNT', t.timestamp FROM legacy_shopping_transaction t
        JOIN ShoppingItemEntity i ON i.id = t.entryId
        WHERE t.action = 'UPDATE' AND json_valid(t.payload) AND json_extract(t.payload, '$.amount') IS NOT NULL
        ORDER BY t.id
    """.trimIndent())
    db.prepare("""
        SELECT t.entryId, json_extract(t.payload, '$.unitName'), json_extract(t.payload, '$.clearUnit'), t.timestamp
        FROM legacy_shopping_transaction t JOIN ShoppingItemEntity i ON i.id = t.entryId
        WHERE t.action = 'UPDATE' AND json_valid(t.payload) ORDER BY t.id
    """.trimIndent()).use { actions ->
        while (actions.step()) {
            val name = if (actions.isNull(1)) null else actions.getText(1).trim().takeIf(String::isNotEmpty)
            val cleared = !actions.isNull(2) && actions.getLong(2) != 0L
            if (!cleared && name == null) continue
            val unitId = if (cleared) null else legacyUnitId(db, requireNotNull(name))
            db.prepare("UPDATE ShoppingItemEntity SET unit_id = ? WHERE id = ?").use { update ->
                if (unitId == null) update.bindNull(1) else update.bindLong(1, unitId)
                update.bindLong(2, actions.getLong(0))
                update.step()
            }
            db.prepare("INSERT INTO ShoppingTransactionEntity(entryId, action, timestamp) VALUES (?, 'UPDATE_UNIT', ?)").use {
                it.bindLong(1, actions.getLong(0))
                it.bindLong(2, actions.getLong(3))
                it.step()
            }
        }
    }
}

private fun legacyUnitId(db: SQLiteConnection, name: String): Long {
    db.prepare("SELECT id FROM unit WHERE name = ? ORDER BY remoteId IS NULL, id LIMIT 1").use {
        it.bindText(1, name)
        if (it.step()) return it.getLong(0)
    }
    db.prepare("INSERT INTO unit(name, norm_name) VALUES (?, ?) RETURNING id").use {
        it.bindText(1, name)
        it.bindText(2, name.toNormString())
        check(it.step())
        return it.getLong(0)
    }
}
