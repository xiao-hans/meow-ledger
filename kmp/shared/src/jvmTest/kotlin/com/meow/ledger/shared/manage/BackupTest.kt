package com.meow.ledger.shared.manage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.db.MeowDatabase
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BackupTest {
    private fun open(): Pair<MeowDatabase, JdbcSqliteDriver> {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        return MeowDatabase(driver) to driver
    }

    @Test
    fun exportAndRestoreRoundTripAllTables() {
        val (sourceDb, sourceDriver) = open()
        val source = BackupRepository(sourceDb, sourceDriver)
        val clientId = UUID.randomUUID().toString()
        sourceDriver.execute(null, "INSERT INTO bill (member_id, client_id, money, day, desc) VALUES (0, '$clientId', 1234, 20261115, '午餐')", 0) {}
        sourceDriver.execute(null, "INSERT INTO bill_book (id, name) VALUES (7, '测试账本')", 0) {}
        sourceDriver.execute(null, "INSERT INTO category (id, title) VALUES (9, '餐饮')", 0) {}
        sourceDriver.execute(null, "INSERT INTO fixed_bill (id, desc, money, to_assets_id, interest) VALUES ('f1', '还款', 10000, 4, 250)", 0) {}
        val exported = source.export()
        val preview = source.summary(exported)
        assertEquals(1, preview.bills)
        assertEquals(1, preview.books)
        assertEquals(1, preview.categories)
        val fixedBillJson = Json.parseToJsonElement(exported)
            .jsonObject["tables"]!!.jsonObject["fixed_bill"]!!.jsonArray
            .single() as JsonArray
        val toAssetsColumn = fixedBillJson.indexOf(JsonPrimitive(4L))
        val interestColumn = fixedBillJson.indexOf(JsonPrimitive(250L))
        assertTrue(toAssetsColumn in 0..fixedBillJson.lastIndex)
        assertTrue(interestColumn in 0..fixedBillJson.lastIndex)
        // 真机出现过索引 -1：必须在导出阶段真的移动游标，并把已存在的行带出来。
        val exportedRow = exported.substringAfter("\"bill\":").substringAfter("1234")
        assertTrue(exportedRow.contains("午餐"))

        val (targetDb, targetDriver) = open()
        val target = BackupRepository(targetDb, targetDriver)
        val restored = target.restore(exported)
        assertEquals(preview, restored.preview)
        assertEquals("meow-ledger-backup", restored.previousBackup.substringAfter("\"format\":\"").substringBefore("\""))
        val names = mutableListOf<String>()
        targetDriver.executeQuery(null, "SELECT name FROM bill_book", { cursor ->
            while (cursor.next().value) names += cursor.getString(0)!!
            app.cash.sqldelight.db.QueryResult.Value(Unit)
        }, 0) {}
        assertEquals(listOf("测试账本"), names)
    }

    @Test
    fun rejectsBadBackupWithoutChangingData() {
        val (db, driver) = open()
        val backup = BackupRepository(db, driver)
        val clientId = UUID.randomUUID().toString()
        driver.execute(null, "INSERT INTO bill (member_id, client_id, money, day, desc) VALUES (0, '$clientId', 999, 20261115, '保留')", 0) {}
        assertFailsWith<IllegalArgumentException> { backup.restore("not json") }
        assertFailsWith<IllegalArgumentException> { backup.restore("""{"format":"wrong","version":1,"tables":{}}""") }
        val count = driver.executeQuery(null, "SELECT COUNT(*) FROM bill", { cursor ->
            cursor.next()
            app.cash.sqldelight.db.QueryResult.Value(cursor.getLong(0)!!)
        }, 0) {}
        assertEquals(1L, count.value)
    }

    @Test
    fun restoresLegacyFifteenColumnFixedBillBackup() {
        val (sourceDb, sourceDriver) = open()
        val source = BackupRepository(sourceDb, sourceDriver)
        sourceDriver.execute(null, "INSERT INTO fixed_bill (id, desc, money, type, fixed_type, fixed_day, not_in_budget, next_execute_date, create_time, update_time) VALUES ('f1', '房租', 10000, 1, 2, 5, 0, 20261105, 0, 0)", 0) {}
        val root = Json.parseToJsonElement(source.export()).jsonObject
        val tables = root["tables"]!!.jsonObject.toMutableMap()
        val rows = tables["fixed_bill"]!!.jsonArray
        val legacyRow = JsonArray(rows.single().jsonArray.take(12) + rows.single().jsonArray.takeLast(3))
        tables["fixed_bill"] = JsonArray(listOf(legacyRow))
        val legacy = Json.encodeToString(kotlinx.serialization.json.JsonObject(root.toMap() + ("tables" to kotlinx.serialization.json.JsonObject(tables))))

        val (targetDb, targetDriver) = open()
        BackupRepository(targetDb, targetDriver).restore(legacy)
        val restored = targetDb.fixedQueries.selectById("f1").executeAsOne()
        assertEquals("房租", restored.desc)
        assertEquals(0L, restored.to_assets_id)
        assertEquals("CNY", restored.currency)
        assertEquals(0L, restored.start_date)
        assertEquals(20261105L, restored.next_execute_date)
    }
}
