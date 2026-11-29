package com.byd.tripstats.data.local

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * MIGRATION_14_15 builds `journeys` exactly as Room does for JourneyEntity, and changes nothing
 * else: Room's identity check compares the two, and a mismatch crash-loops the app on update.
 * Read from the committed schema exports (app/schemas/), so it runs on the JVM.
 */
class JourneyMigrationTest {

    private fun schema(version: Int): JSONObject {
        val path = "schemas/com.byd.tripstats.data.local.BydStatsDatabase/$version.json"
        val file = listOf(File(path), File("app/$path")).first { it.exists() }
        return JSONObject(file.readText()).getJSONObject("database")
    }

    private fun entities(version: Int): Map<String, JSONObject> {
        val list = schema(version).getJSONArray("entities")
        return (0 until list.length()).map { list.getJSONObject(it) }.associateBy { it.getString("tableName") }
    }

    @Test fun `the migration's journeys table is Room's`() {
        val journeys = entities(15).getValue("journeys")
        assertEquals(
            journeys.getString("createSql").replace("\${TABLE_NAME}", "journeys"),
            BydStatsDatabase.JOURNEYS_CREATE_SQL,
        )
        val index = journeys.getJSONArray("indices").getJSONObject(0)
        assertEquals(
            index.getString("createSql").replace("\${TABLE_NAME}", "journeys"),
            BydStatsDatabase.JOURNEYS_INDEX_SQL,
        )
    }

    @Test fun `version 15 only adds journeys`() {
        val before = entities(14)
        val after = entities(15)
        assertEquals(before.keys + "journeys", after.keys)
        before.forEach { (table, entity) ->
            assertEquals("$table changed", entity.getString("createSql"), after.getValue(table).getString("createSql"))
        }
        assertEquals(15, schema(15).getInt("version"))
    }
}
