package de.kitshn.db

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/** Upgrade the released database and import its pending writes into the mutation queue. */
internal object MutationMigration : Migration(1, 2) {
    override fun migrate(connection: SQLiteConnection) {
        upgradeLegacyLayout(connection)
        connection.execSQL("ALTER TABLE ShoppingItemEntity ADD COLUMN inCollection INTEGER NOT NULL DEFAULT 1")
        for (table in listOf("food", "unit", "supermarket_category")) {
            val columns = connection.prepare("PRAGMA table_info(`$table`)").use { cursor ->
                buildSet {
                    while (cursor.step()) add(cursor.getText(1))
                }
            }
            connection.execSQL("DROP INDEX IF EXISTS `index_${table}_name`")
            if ("norm_name" in columns) continue
            connection.execSQL("ALTER TABLE `$table` ADD COLUMN norm_name TEXT NOT NULL DEFAULT ''")
            connection.prepare("SELECT id, name FROM `$table`").use { rows ->
                connection.prepare("UPDATE `$table` SET norm_name = ? WHERE id = ?").use { update ->
                    while (rows.step()) {
                        update.bindText(1, rows.getText(1).toNormString())
                        update.bindLong(2, rows.getLong(0))
                        update.step()
                        update.reset()
                    }
                }
            }
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_${table}_norm_name` ON `$table` (`norm_name`)")
        }
        for (table in listOf("food", "unit", "supermarket_category", "ShoppingItemEntity", "supermarket")) {
            connection.execSQL("DROP INDEX IF EXISTS `index_${table}_remoteId`")
            connection.execSQL("CREATE INDEX `index_${table}_remoteId` ON `$table` (`remoteId`)")
        }
        connection.execSQL("""
            CREATE TABLE IF NOT EXISTS local_mutation (
                type TEXT NOT NULL, localId INTEGER NOT NULL, remoteId INTEGER,
                operation TEXT NOT NULL, baseline TEXT NOT NULL, desired TEXT NOT NULL,
                revision INTEGER NOT NULL, state TEXT NOT NULL, retryAt INTEGER NOT NULL,
                failures INTEGER NOT NULL, error TEXT, remote TEXT, flight TEXT,
                PRIMARY KEY(type, localId)
            )
        """.trimIndent())
        connection.execSQL("""
            CREATE TABLE IF NOT EXISTS mutation_gate (
                id INTEGER NOT NULL PRIMARY KEY, enabled INTEGER NOT NULL, owner TEXT
            )
        """.trimIndent())
        connection.execSQL("INSERT INTO mutation_gate (id, enabled, owner) VALUES (1, 1, NULL)")
        importLegacyWriter(connection)
    }
}

/** Development builds used version 3 for this same schema. Room validates it on reopen. */
internal object DraftMutationDowngrade : Migration(3, 2) {
    override fun migrate(connection: SQLiteConnection) = Unit
}

private fun importLegacyWriter(db: SQLiteConnection) {
    val columns = "type, localId, remoteId, operation, baseline, desired, revision, state, retryAt, failures"
    val definitions = mapOf("food" to "FOOD", "unit" to "UNIT", "supermarket_category" to "CATEGORY")
    for ((table, type) in definitions) {
        db.execSQL("""
            INSERT INTO local_mutation ($columns)
            SELECT '$type', id, NULL, 'CREATE', '{}', '{}', 1, 'READY', 0, 0
            FROM $table WHERE remoteId IS NULL
        """.trimIndent())
        // Reconstitute deleted rows so tombstones have stable local identities.
        val extraColumn = if (type == "FOOD") ", ignore_shopping" else ""
        val extraValue = if (type == "FOOD") ", 0" else ""
        db.execSQL("""
            INSERT INTO $table (remoteId, name, norm_name$extraColumn)
            SELECT d.remoteId, d.name, ''$extraValue FROM ${table}_pending_delete d
            WHERE NOT EXISTS (SELECT 1 FROM $table e WHERE e.remoteId = d.remoteId)
        """.trimIndent())
        db.execSQL("""
            INSERT INTO local_mutation ($columns)
            SELECT '$type', e.id, e.remoteId, 'DELETE', json_object('name', d.name), '{}', 1,
                CASE WHEN (SELECT count(*) FROM $table WHERE remoteId = e.remoteId) = 1
                    THEN 'READY' ELSE 'CONFLICT' END, 0, 0
            FROM ${table}_pending_delete d JOIN $table e ON e.remoteId = d.remoteId
        """.trimIndent())
        db.execSQL("DELETE FROM ${table}_pending_delete")
    }
    db.execSQL("""
        INSERT INTO local_mutation ($columns)
        SELECT 'SHOPPING', id, NULL, 'CREATE', '{}', '{}', 1, 'READY', 0, 0
        FROM ShoppingItemEntity WHERE remoteId IS NULL AND NOT EXISTS
            (SELECT 1 FROM ShoppingTransactionEntity t WHERE t.entryId = ShoppingItemEntity.id AND t.action = 'DELETE')
    """.trimIndent())
    db.execSQL("""
        DELETE FROM ShoppingItemEntity WHERE remoteId IS NULL AND id IN
            (SELECT entryId FROM ShoppingTransactionEntity WHERE action = 'DELETE')
    """.trimIndent())
    // Legacy updates contain the desired value but no original server baseline.
    // Replay's detail read can confirm convergence or present a three-way conflict.
    db.execSQL("""
        INSERT INTO local_mutation ($columns)
        SELECT 'SHOPPING', i.id, i.remoteId,
            CASE WHEN max(t.action = 'DELETE') THEN 'DELETE' ELSE 'UPDATE' END,
            '{}', '{}', 1, 'READY', 0, 0
        FROM ShoppingItemEntity i JOIN ShoppingTransactionEntity t ON t.entryId = i.id
        WHERE i.remoteId IS NOT NULL GROUP BY i.id
    """.trimIndent())
    val assignments = listOf(
        Triple("t.action = 'UPDATE_AMOUNT'", "amount", "i.amount"),
        Triple("t.action IN ('CHECK','UNCHECK')", "checked", "json(CASE WHEN i.checked THEN 'true' ELSE 'false' END)"),
        Triple("t.action = 'UPDATE_UNIT'", "unit", "i.unit_id"),
    )
    for ((condition, field, value) in assignments) {
        db.execSQL("""
            UPDATE local_mutation AS m SET desired = json_set(m.desired, '$.$field', $value)
            FROM ShoppingItemEntity AS i
            WHERE m.type = 'SHOPPING' AND m.operation = 'UPDATE' AND m.localId = i.id AND EXISTS
                (SELECT 1 FROM ShoppingTransactionEntity t WHERE t.entryId = i.id AND $condition)
        """.trimIndent())
    }
    db.execSQL("DELETE FROM ShoppingTransactionEntity")
}
