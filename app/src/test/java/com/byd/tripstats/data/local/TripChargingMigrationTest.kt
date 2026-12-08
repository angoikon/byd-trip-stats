package com.byd.tripstats.data.local

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * MIGRATION_15_16 adds `trips.chargingDurationMs` the way Room declares it for TripEntity, and
 * changes nothing else. Room's identity check compares the migrated table with schemas/16.json,
 * and a mismatch crash-loops the app on update. Read from the committed schema exports, so it
 * runs on the JVM.
 */
class TripChargingMigrationTest {

    private fun schema(version: Int): JSONObject {
        val path = "schemas/com.byd.tripstats.data.local.BydStatsDatabase/$version.json"
        val file = listOf(File(path), File("app/$path")).first { it.exists() }
        return JSONObject(file.readText()).getJSONObject("database")
    }

    private fun entities(version: Int): Map<String, JSONObject> {
        val list = schema(version).getJSONArray("entities")
        return (0 until list.length()).map { list.getJSONObject(it) }.associateBy { it.getString("tableName") }
    }

    private fun columns(entity: JSONObject): Map<String, JSONObject> {
        val fields = entity.getJSONArray("fields")
        return (0 until fields.length()).map { fields.getJSONObject(it) }.associateBy { it.getString("columnName") }
    }

    @Test fun `version 16 adds trips chargingDurationMs as an INTEGER NOT NULL column`() {
        val before = columns(entities(15).getValue("trips"))
        val after = columns(entities(16).getValue("trips"))
        assertEquals(before.keys + "chargingDurationMs", after.keys)
        val column = after.getValue("chargingDurationMs")
        assertEquals("INTEGER", column.getString("affinity"))
        assertEquals(true, column.getBoolean("notNull"))
        // Room compares a column's default only where the entity declares one; TripEntity doesn't,
        // so the migration's DEFAULT 0 (needed to add a NOT NULL column to existing rows) passes.
        assertEquals(false, column.has("defaultValue"))
        assertEquals(16, schema(16).getInt("version"))
    }

    @Test fun `version 16 changes no other table`() {
        val before = entities(15)
        val after = entities(16)
        assertEquals(before.keys, after.keys)
        before.filterKeys { it != "trips" }.forEach { (table, entity) ->
            assertEquals("$table changed", entity.getString("createSql"), after.getValue(table).getString("createSql"))
        }
    }
}
