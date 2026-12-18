package com.meow.ledger.shared.manage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.bills.clearLocalData
import com.meow.ledger.shared.bills.ensureLedgerDefaults
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.network.SyncEngine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RemindsTest {
    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { MeowDatabase.Schema.create(it) }
    private val db = MeowDatabase(driver)
    private val repo = Reminds(db, SyncEngine(db))

    @AfterTest
    fun close() = driver.close()

    private fun pending() = db.s2Queries.selectPendingSync(Long.MAX_VALUE, 100L).executeAsList()

    private fun updates() = pending().filter { it.path == "Member/UpdateReminder" }
        .map { Json.parseToJsonElement(it.payload).jsonObject }

    @Test
    fun seedAndClearKeepOneDisabledDefaultWithoutEnqueuing() {
        ensureLedgerDefaults(db)
        val row = repo.list().single()
        ensureLedgerDefaults(db)
        assertEquals(row, repo.list().single())
        assertEquals("19:00", row.remindTime)
        assertEquals("记账提醒", row.title)
        assertEquals("今天记账了吗？打开账本记一笔", row.content)
        assertEquals(0, row.status)
        assertNull(db.memberRemindQueries.selectById(row.id).executeAsOne().reminder_id)
        assertTrue(pending().isEmpty())
        repo.setStatus(row.id, true)
        repo.create("其他", "")
        clearLocalData(db)
        assertEquals(0, repo.list().single().status)
        assertEquals(1, db.memberRemindQueries.selectAllIncludingDeleted().executeAsList().size)
        assertTrue(pending().isEmpty())
    }

    @Test
    fun createTrimsFieldsAndEnqueuesOnlyCreateFields() {
        val id = repo.create(" 晚间 ", " 记支出 ", " 20:30 ")
        val row = repo.list().single()
        assertEquals(id, row.id)
        assertEquals(0, row.status)
        assertEquals(row.createTime, row.updateTime)
        val item = pending().single()
        assertEquals("Member/CreateReminder", item.path)
        assertEquals("POST", item.method)
        assertEquals(
            Json.parseToJsonElement("""{"title":"晚间","contents":"记支出","reminderTime":"20:30","status":0}"""),
            Json.parseToJsonElement(item.payload),
        )
    }

    @Test
    fun validateLengthsAndTimesOnCreateAndEdit() {
        val id = repo.create("题".repeat(20), "字".repeat(40), "00:00")
        repo.create("午夜", "", "23:30")
        for ((title, content, time) in listOf(
            Triple("  ", "", "19:00"), Triple("题".repeat(21), "", "19:00"),
            Triple("题", "字".repeat(41), "19:00"), Triple("题", "", "19:15"),
            Triple("题", "", "24:00"), Triple("题", "", "19:00:00"), Triple("题", "", "8:30"),
        )) {
            assertFailsWith<IllegalArgumentException> { repo.create(title, content, time) }
            assertFailsWith<IllegalArgumentException> { repo.update(id, title, content, time) }
        }
        assertEquals(listOf("00:00", "23:30"), repo.list().map { it.remindTime })
        assertEquals(2, pending().size)
    }

    @Test
    fun limitCountsOnlyVisibleRowsAndListSortsByTimeThenId() {
        val ids = listOf("19:00", "08:30", "08:00", "08:30", "00:00").map { repo.create(it, "", it) }
        assertEquals(listOf(4, 2, 1, 3, 0).map { ids[it] }, repo.list().map { it.id })
        assertFailsWith<IllegalArgumentException> { repo.create("第六条", "") }
        repo.delete(ids.first())
        repo.create("补充", "")
        assertEquals(5, repo.list().size)
    }

    @Test
    fun activeTimesMustBeUniqueOnToggleAndEdit() {
        val a = repo.create("早餐", "", "08:00")
        val b = repo.create("通勤", "", "08:00")
        repo.setStatus(a, true)
        assertFailsWith<IllegalArgumentException> { repo.setStatus(b, true) }
        assertEquals(0, repo.list().last().status)
        repo.update(b, "通勤", "地铁", "08:30")
        repo.setStatus(b, true)
        assertFailsWith<IllegalArgumentException> { repo.update(a, "冲突", "", "08:30") }
        assertEquals("早餐", repo.list().first().title)
        assertEquals(listOf("08:00", "08:30"), db.memberRemindQueries.selectActive().executeAsList().map { it.remind_time })
        val changes = updates()
        assertEquals(3, changes.size)
        val edit = changes.single { it["changeContent"] == JsonPrimitive(true) }
        assertEquals(JsonPrimitive(b), edit["reminderId"])
        assertEquals(JsonPrimitive("地铁"), edit["contents"])
        assertEquals(JsonPrimitive("08:30"), edit["reminderTime"])
        assertEquals(2, changes.count { it["changeContent"] == JsonPrimitive(false) && it["status"] == JsonPrimitive(1) })
        repo.setStatus(b, false)
        repo.update(a, "早餐", "", "08:30")
        repo.update(a, "早餐", "新内容", "08:30")
    }

    @Test
    fun softDeleteUsesServerIdAndCannotReviveOrDeleteLastRow() {
        db.memberRemindQueries.insert(123L, "提醒", "", "19:00", 1, "", "")
        val id = repo.list().single().id
        val other = repo.create("第二条", "")
        repo.delete(id)
        assertEquals(other, repo.list().single().id)
        assertEquals(-1L, db.memberRemindQueries.selectById(id).executeAsOne().status)
        assertFailsWith<IllegalArgumentException> { repo.delete(other) }
        assertFailsWith<IllegalArgumentException> { repo.setStatus(id, true) }
        assertFailsWith<IllegalArgumentException> { repo.update(id, "复活", "", "20:00") }
        val deletion = updates().single()
        assertEquals(JsonPrimitive(123), deletion["reminderId"])
        assertEquals(JsonPrimitive(-1), deletion["status"])
        assertEquals(JsonPrimitive(false), deletion["changeContent"])
    }

    @Test
    fun backupPreservesNullableServerIdAndAcceptsOlderBackups() {
        val id = repo.create("提醒", "晚间")
        repo.setStatus(id, true)
        val backup = BackupRepository(db, driver)
        val saved = backup.export()
        val original = repo.list()
        clearLocalData(db)
        backup.restore(saved)
        assertEquals(original, repo.list())
        assertNull(db.memberRemindQueries.selectById(id).executeAsOne().reminder_id)
        val root = Json.parseToJsonElement(saved).jsonObject
        val older = JsonObject(root + ("tables" to JsonObject(root.getValue("tables").jsonObject - "member_remind")))
        backup.restore(older.toString())
        assertEquals(0, repo.list().single().status)
        assertEquals("19:00", repo.list().single().remindTime)
    }

    @Test
    fun nextTriggerIsStrictlyInTheFuture() {
        assertEquals(1140, minutesUntilNextTrigger(0, 19, 0))
        assertEquals(1, minutesUntilNextTrigger(1139, 19, 0))
        assertEquals(1440, minutesUntilNextTrigger(1140, 19, 0))
        assertEquals(1, minutesUntilNextTrigger(1439, 0, 0))
        assertEquals(30, minutesUntilNextTrigger(1380, 23, 30))
    }
}
