package com.meow.ledger.shared.manage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.network.EndpointRequest
import com.meow.ledger.shared.network.Envelope
import com.meow.ledger.shared.network.JsonEnvelope
import com.meow.ledger.shared.network.MeowApi
import com.meow.ledger.shared.network.SyncEngine
import kotlinx.serialization.json.JsonNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 双轨同步：定时记账 CRUD 与到期生成的账单都先落本地、再入 sync_queue。 */
class FixedBillsSyncTest {

    private fun setup(): Triple<FixedBillRepository, MeowDatabase, SyncEngine> {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        val sync = SyncEngine(db, api = object : MeowApi {
            override suspend fun call(request: EndpointRequest): JsonEnvelope = Envelope(data = JsonNull)
        })
        return Triple(FixedBillRepository(db, sync), db, sync)
    }

    private fun pending(db: MeowDatabase) = db.s2Queries
        .selectPendingSync(System.currentTimeMillis(), 100L).executeAsList()

    @Test
    fun createEnqueuesCreateFixedBillWithSampleEncoding() {
        val (repo, db, _) = setup()
        val row = repo.save("房租", 350000L, fixedType = FIXED_MONTHLY.toLong(), fixedDay = 5)!!
        val item = pending(db).single()
        assertEquals("Bills/CreateFixedBill", item.path)
        assertEquals("POST", item.method)
        assertEquals("fixed-${row.id}", item.client_id)
        // 新编码：月=2；金额是元字符串 "3500"；Create 报文不带 id。
        assertTrue(item.payload.contains("\"fixedType\":\"2\""))
        assertTrue(item.payload.contains("\"fixedDay\":\"5\""))
        assertTrue(item.payload.contains("\"money\":\"3500\""))
        assertTrue("id" !in item.payload)
    }

    @Test
    fun editEnqueuesUpdateFixedBill() {
        val (repo, db, _) = setup()
        val created = repo.save("房租", 350000L, fixedType = FIXED_WEEKLY.toLong(), fixedDay = 3)!!
        repo.save("房租", 360000L, fixedType = FIXED_WEEKLY.toLong(), fixedDay = 4, id = created.id)
        val paths = pending(db).map { it.path }
        assertEquals(listOf("Bills/CreateFixedBill", "Bills/UpdateFixedBill"), paths)
        val update = pending(db).last()
        assertTrue(update.payload.contains("\"fixedType\":\"1\""))
        assertTrue(update.payload.contains("\"fixedDay\":\"4\""))
        // 本地 id 原样发送（真实后端期待 long，见批次报告未决点）。
        assertTrue(update.payload.contains("\"id\":\"${created.id}\""))
    }

    @Test
    fun dualAccountPayloadUsesSampleNamesYuanAndOptionalEndDate() {
        val (repo, db, _) = setup()
        repo.save(
            "还款", 100000, billType = BILL_TYPE_CREDIT_REPAYMENT,
            assetsId = 3L, toAssetsId = 4L, interest = 250L, interestReckonType = 2L,
            notInBudget = true,
            startDate = 20261105L, endDate = 20261205L,
        )
        val payload = pending(db).single().payload
        assertTrue(payload.contains("\"billType\":\"9\""))
        assertTrue(payload.contains("\"fromFundAccountId\":\"3\""))
        assertTrue(payload.contains("\"toFundAccountId\":\"4\""))
        assertTrue(payload.contains("\"money\":\"1000\""))
        assertTrue(payload.contains("\"interest\":\"2.5\""))
        assertTrue(payload.contains("\"interestReckonType\":\"2\""))
        assertTrue(payload.contains("\"currency\":\"CNY\""))
        assertTrue(payload.contains("\"startDate\":\"2026-11-05\""))
        assertTrue(payload.contains("\"endDate\":\"2026-12-05\""))
        assertTrue(payload.contains("\"notInBudget\":\"true\""))
    }

    @Test
    fun deleteEnqueuesDeleteFixedBill() {
        val (repo, db, _) = setup()
        val created = repo.save("房租", 350000L)!!
        repo.delete(created.id)
        val paths = pending(db).map { it.path }
        assertEquals(listOf("Bills/CreateFixedBill", "Bills/DeleteFixedBill"), paths)
        val del = pending(db).last()
        assertTrue(del.payload.contains("\"id\":\"${created.id}\""))
    }

    @Test
    fun generatedBillEnqueuesBillsCreateWithSourceFixed() {
        val (repo, db, _) = setup()
        repo.save("房租", 150000L, fixedType = FIXED_MONTHLY.toLong(), fixedDay = 1)
        val fb = repo.all().first()
        db.fixedQueries.upsert(fb.copy(next_execute_date = ymdToMillis(2026, 11, 1)))
        assertEquals(1, repo.generateDueBills(ymdToMillis(2026, 11, 15)))
        val billRows = pending(db).filter { it.path == "Bills/Create" }
        assertEquals(1, billRows.size)
        assertEquals("Bills/Create", billRows.single().path)
        val bill = com.meow.ledger.shared.bills.BillsRepository(db).get(0, "fixed-${fb.id}-20261101")!!
        assertEquals(3L, bill.source)
    }

    @Test
    fun nullSyncStaysLocalOnly() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        val repo = FixedBillRepository(db)
        val created = repo.save("房租", 350000L)
        repo.delete(created!!.id)
        assertEquals(0L, db.s2Queries.countPending().executeAsOne())
    }
}
