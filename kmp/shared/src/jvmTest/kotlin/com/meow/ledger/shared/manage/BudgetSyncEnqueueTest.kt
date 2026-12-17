package com.meow.ledger.shared.manage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.network.EndpointRequest
import com.meow.ledger.shared.network.Envelope
import com.meow.ledger.shared.network.JsonEnvelope
import com.meow.ledger.shared.network.MeowApi
import com.meow.ledger.shared.network.SyncEngine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.math.abs

class BudgetSyncEnqueueTest {

    private fun setup(withSync: Boolean): Triple<BudgetRepository, MeowDatabase, SyncEngine?> {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        val engine = if (withSync) SyncEngine(db, api = object : MeowApi {
            override suspend fun call(request: EndpointRequest): JsonEnvelope = Envelope(data = JsonNull)
        }) else null
        return Triple(BudgetRepository(db, engine), db, engine)
    }

    private fun MeowDatabase.pending(): List<com.meow.ledger.shared.db.Sync_queue> =
        s2Queries.selectPendingSync(System.currentTimeMillis(), 100L).executeAsList()

    private fun String.payload(): JsonObject = Json.parseToJsonElement(this).jsonObject

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    @Test
    fun createEnqueuesCreateBudgetInYuan() {
        val (repo, db) = setup(withSync = true)
        repo.save(202611, 100000, remind = true, remindRate = 50, carryDown = true, isCopy = false)
        val rows = db.pending()
        assertEquals(1, rows.size)
        val row = rows.single()
        assertEquals("Budget/CreateBudget", row.path)
        assertEquals("POST", row.method)
        val payload = row.payload.payload()
        assertEquals("1000", payload.text("money"))
        assertEquals("0.5", payload.text("remindRate"))
        assertEquals("true", payload.text("isRemind"))
        assertEquals("true", payload.text("carryDown"))
        assertEquals("false", payload.text("isCopy"))
        assertEquals("1", payload.text("billsBookId"))
        assertEquals("202611", payload.text("day"))
        assertFalse("acfMoney" in payload)
    }

    @Test
    fun updateEnqueuesUpdateBudgetWithoutAcfMoney() {
        val (repo, db) = setup(withSync = true)
        repo.save(202611, 100000, remind = false, remindRate = 50)
        repo.save(202611, 200000, remind = false, remindRate = 50)
        val row = db.pending().last()
        assertEquals("Budget/UpdateBudget", row.path)
        val payload = row.payload.payload()
        assertEquals("2000", payload.text("money"))
        assertFalse("acfMoney" in payload)
    }

    @Test
    fun remindRateRoundTripsAtHundredTimes() {
        val (repo, db) = setup(withSync = true)
        repo.save(202611, 1000, remind = false, remindRate = 100)
        repo.save(202612, 1000, remind = false, remindRate = 1)
        val rates = db.pending().map { it.payload.payload().text("remindRate") }
        assertEquals(listOf("1.0", "0.01"), rates)
        assertTrue(abs(rates[0].toDouble() * 100 - 100) < 0.000001)
        assertTrue(abs(rates[1].toDouble() * 100 - 1) < 0.000001)
    }

    @Test
    fun remindRateClamped() {
        val (repo, db) = setup(withSync = true)
        repo.save(202611, 1000, remind = false, remindRate = 0)
        repo.save(202612, 1000, remind = false, remindRate = 150)
        assertEquals(
            listOf("0.01", "1.0"),
            db.pending().map { it.payload.payload().text("remindRate") },
        )
    }

    @Test
    fun oneCentAndNullCarryDownRoundTrips() {
        val (repo, db) = setup(withSync = true)
        repo.save(202611, 1, remind = false, remindRate = 50, carryDown = true)
        repo.save(202611, 2, remind = false, remindRate = 50)
        val rows = db.pending()
        assertEquals(2, rows.size)
        assertEquals("0.01", rows[0].payload.payload().text("money"))
        assertEquals("0.02", rows[1].payload.payload().text("money"))
        assertEquals("true", rows[0].payload.payload().text("carryDown"))
        assertEquals("true", rows[1].payload.payload().text("carryDown"))
    }

    @Test
    fun zeroMoneyClearsAndEnqueuesDeletes() {
        val (repo, db) = setup(withSync = true)
        repo.save(202611, 100000, remind = false, remindRate = 50)
        repo.saveCategory(202611, 9, 30000)
        repo.saveCategory(202611, 10, 20000)
        val start = db.pending().size
        assertNull(repo.save(202611, 0, remind = false, remindRate = 50))
        val rows = db.pending().drop(start)
        assertEquals(3, rows.size)
        assertEquals(1, rows.count { it.path == "Budget/DeleteBudget" })
        assertEquals(2, rows.count { it.path == "Budget/DeleteBudgetCate" })
        assertFalse(rows.any { it.path == "Budget/CreateBudget" || it.path == "Budget/UpdateBudget" })
    }

    @Test
    fun clearWithNoRowsEnqueuesNothing() {
        val (repo, db) = setup(withSync = true)
        repo.clear(202611)
        assertEquals(0, db.pending().size)
    }

    @Test
    fun saveCategoryEnqueuesCreateThenUpdate() {
        val (repo, db) = setup(withSync = true)
        repo.saveCategory(202611, 9, 30000)
        val negativeBefore = db.pending().size
        repo.saveCategory(202611, 9, -1)
        assertEquals("0", db.pending().last().payload.payload().text("money"))
        repo.saveCategory(202612, 9, 0)
        assertEquals("0", db.pending().last().payload.payload().text("money"))
        repo.saveCategory(202611, 9, 40000)
        val rows = db.pending()
        assertEquals(4, rows.size)
        assertEquals("Budget/CreateBudgetCate", rows[0].path)
        assertEquals("Budget/UpdateBudgetCate", rows[1].path)
        assertEquals("Budget/CreateBudgetCate", rows[2].path)
        assertEquals("Budget/UpdateBudgetCate", rows[3].path)
        assertEquals(negativeBefore + 3, rows.size)
        val payload = rows[0].payload.payload()
        assertEquals("300", payload.text("money"))
        assertEquals("9", payload.text("cateId"))
        assertFalse("acfMoney" in payload)
    }

    @Test
    fun removeCategoryEnqueuesDeleteCate() {
        val (repo, db) = setup(withSync = true)
        repo.removeCategory(202611, 9)
        val rows = db.pending()
        assertEquals(1, rows.size)
        assertEquals("Budget/DeleteBudgetCate", rows.single().path)
        val payload = rows.single().payload.payload()
        assertEquals("1", payload.text("billsBookId"))
        assertEquals("202611", payload.text("day"))
        assertEquals("9", payload.text("cateId"))
    }

    @Test
    fun copyPreviousEnqueuesCreateWithIsCopy() {
        val (repo, db) = setup(withSync = true)
        repo.save(202611, 100000, remind = false, remindRate = 50)
        repo.saveCategory(202611, 9, 30000)
        repo.saveCategory(202611, 10, 20000)
        val start = db.pending().size
        val copied = repo.copyPrevious(202612)
        assertNotNull(copied)
        assertEquals(0L, copied.acf_money)
        val rows = db.pending().drop(start)
        assertEquals(3, rows.size)
        assertEquals(1, rows.count { it.path == "Budget/CreateBudget" })
        assertEquals("true", rows.first { it.path == "Budget/CreateBudget" }.payload.payload().text("isCopy"))
        assertEquals("202612", rows.first { it.path == "Budget/CreateBudget" }.payload.payload().text("day"))
        assertEquals(2, rows.count { it.path == "Budget/CreateBudgetCate" })
    }

    @Test
    fun copyPreviousWithoutSourceEnqueuesNothing() {
        val (repo, db) = setup(withSync = true)
        assertNull(repo.copyPrevious(202612))
        assertEquals(0, db.pending().size)
    }

    @Test
    fun copyYearEnqueuesPerCopiedMonth() {
        val (repo, db) = setup(withSync = true)
        listOf(202601L, 202602L, 202603L).forEach { month ->
            repo.save(month, 100000, remind = false, remindRate = 50)
            repo.saveCategory(month, 9L, 30000)
        }
        repo.save(202703L, 999999, remind = false, remindRate = 50)
        val start = db.pending().size
        assertEquals(2, repo.copyYear(2026, 2027))
        val rows = db.pending().drop(start)
        assertEquals(2, rows.count { it.path == "Budget/CreateBudget" })
        assertEquals(2, rows.count { it.path == "Budget/CreateBudgetCate" })
        assertEquals(999999L, db.budgetQueries.selectOne(1, 202703).executeAsOne().money)
        rows.filter { it.path == "Budget/CreateBudget" }.forEach { row ->
            assertTrue(row.payload.payload().text("day").startsWith("2027"))
        }
    }

    @Test
    fun rolloverNeverEnqueues() {
        val (repo, db) = setup(withSync = true)
        repo.save(202611, 100000, remind = false, remindRate = 50, carryDown = true)
        val start = db.pending().size
        val next = repo.rolloverInto(202611)
        assertNotNull(next)
        assertTrue(next.acf_money > 0)
        assertEquals(start, db.pending().size)
    }

    @Test
    fun crossBookIsolation() {
        val (repo, db) = setup(withSync = true)
        repo.save(202611, 100000, remind = false, remindRate = 50, bookId = 1)
        repo.save(202611, 200000, remind = false, remindRate = 50, bookId = 2)
        val payloads = db.pending().map { it.payload.payload().text("billsBookId") }
        assertEquals(listOf("1", "2"), payloads)
        assertEquals(100000L, db.budgetQueries.selectOne(1, 202611).executeAsOne().money)
        assertEquals(200000L, db.budgetQueries.selectOne(2, 202611).executeAsOne().money)
    }

    @Test
    fun nullSyncWritesLocalOnly() {
        val (repo, db) = setup(withSync = false)
        assertNotNull(repo.save(202611, 100000, remind = false, remindRate = 50))
        repo.saveCategory(202611, 9, 30000)
        repo.clear(202612)
        assertNotNull(repo.copyPrevious(202612))
        assertNotNull(db.budgetQueries.selectOne(1, 202611).executeAsOneOrNull())
        assertEquals(0, db.pending().size)
    }
}
