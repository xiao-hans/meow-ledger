package com.meow.ledger.shared.manage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.auto.billDayOf
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.network.Envelope
import com.meow.ledger.shared.network.EndpointRequest
import com.meow.ledger.shared.network.JsonEnvelope
import com.meow.ledger.shared.network.MeowApi
import com.meow.ledger.shared.network.SyncEngine
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssetsSyncEnqueueTest {

    private fun setup(withSync: Boolean = true): Triple<AssetRepository, MeowDatabase, SyncEngine?> {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        val engine = if (withSync) SyncEngine(db, api = object : MeowApi {
            override suspend fun call(request: EndpointRequest): JsonEnvelope = Envelope(data = JsonNull)
        }) else null
        return Triple(AssetRepository(db, engine), db, engine)
    }

    private fun pending(db: MeowDatabase) = db.s2Queries
        .selectPendingSync(System.currentTimeMillis(), 100L)
        .executeAsList()

    private fun payload(row: com.meow.ledger.shared.db.Sync_queue) =
        kotlinx.serialization.json.Json.parseToJsonElement(row.payload).jsonObject

    private fun stringField(row: com.meow.ledger.shared.db.Sync_queue, key: String): String =
        payload(row).getValue(key).jsonPrimitive.content

    @Test
    fun createEnqueuesFundAccountCreateWithYuanBalance() {
        val (repo, db, _) = setup()
        val asset = repo.save("工资卡", 2, 12500)!!
        val rows = pending(db)
        assertEquals(1, rows.size)
        val row = rows.single()
        assertEquals("FundAccount/Create", row.path)
        assertEquals("POST", row.method)
        assertEquals("125", stringField(row, "balance"))
        assertEquals("0", stringField(row, "creditLine"))
        assertEquals("CNY", stringField(row, "currency"))
        assertEquals("false", stringField(row, "isRemind"))
        assertEquals("true", stringField(row, "isTotalAssets"))
        assertEquals("false", stringField(row, "isNextBills"))
        assertEquals("2", stringField(row, "typeId"))
        assertEquals("1", stringField(row, "type"))
        assertEquals("0", stringField(row, "fundAccountId"))
        assertTrue(stringField(row, "clientId").isNotBlank())
        assertEquals(14, stringField(row, "day").length)
        assertEquals(asset.id.toString(), row.client_id.removePrefix("asset-"))
    }

    @Test
    fun updateEnqueuesFundAccountUpdateWithoutTypeId() {
        val (repo, db, _) = setup()
        val asset = repo.save("工资卡", 2, 12500)!!
        repo.save("工资卡改名", 4, 20000, id = asset.id)
        val rows = pending(db)
        assertEquals(2, rows.size)
        val row = rows[1]
        assertEquals("FundAccount/Update", row.path)
        val body = payload(row)
        assertFalse("typeId" in body)
        assertFalse("type" in body)
        assertEquals("false", stringField(row, "isCreateBill"))
        assertEquals(asset.id.toString(), stringField(row, "fundAccountId"))
    }

    @Test
    fun updateWithUnknownIdDoesNotEnqueue() {
        val (repo, db, _) = setup()
        assertNull(repo.save("不存在", 2, 100, id = 999))
        assertEquals(0, pending(db).size)
    }

    @Test
    fun setVisibleEnqueuesStatusTwoForHidden() {
        val (repo, db, _) = setup()
        val asset = repo.save("工资卡", 2, 12500)!!
        repo.setVisible(asset.id, false)
        val row = pending(db).last()
        assertEquals("FundAccount/UpdateStatus", row.path)
        assertEquals("2", stringField(row, "status"))
        assertEquals(asset.id.toString(), stringField(row, "id"))
    }

    @Test
    fun setVisibleEnqueuesStatusOneForVisible() {
        val (repo, db, _) = setup()
        val asset = repo.save("工资卡", 2, 12500)!!
        repo.setVisible(asset.id, true)
        val row = pending(db).last()
        assertEquals("FundAccount/UpdateStatus", row.path)
        assertEquals("1", stringField(row, "status"))
    }

    @Test
    fun updateStatusNeverSendsZero() {
        val (repo, db, _) = setup()
        val asset = repo.save("工资卡", 2, 12500)!!
        repo.setVisible(asset.id, false)
        repo.setVisible(asset.id, true)
        repo.setVisible(asset.id, false)
        val statusRows = pending(db).filter { it.path == "FundAccount/UpdateStatus" }
        assertEquals(3, statusRows.size)
        assertTrue(statusRows.all { stringField(it, "status") != "0" })
    }

    @Test
    fun deleteEnqueuesIsSaveBillTrue() {
        val (repo, db, _) = setup()
        repo.ensureDefault()
        val asset = repo.save("工资卡", 2, 12500)!!
        assertTrue(repo.delete(asset.id))
        val row = pending(db).single { it.path == "FundAccount/Delete" }
        assertEquals("FundAccount/Delete", row.path)
        assertEquals("true", stringField(row, "isSaveBill"))
        assertEquals(asset.id.toString(), stringField(row, "id"))
    }

    @Test
    fun deleteDefaultAssetDoesNotEnqueue() {
        val (repo, db, _) = setup()
        assertFalse(repo.delete(DEFAULT_ASSET_ID))
        assertEquals(0, pending(db).size)
    }

    @Test
    fun creditAccountKeepsNegativeBalanceAndPositiveCreditLine() {
        val (repo, db, _) = setup()
        repo.save("信用卡", 3, -20000, creditLine = 500000)
        val row = pending(db).single()
        assertEquals("-200", stringField(row, "balance"))
        assertEquals("5000", stringField(row, "creditLine"))
    }

    @Test
    fun zeroRepaymentAndStatementOmitted() {
        val (repo, db, _) = setup()
        repo.save("工资卡", 2, 12500)
        val body = payload(pending(db).single())
        assertFalse("repaymentDate" in body)
        assertFalse("statementDate" in body)
    }

    @Test
    fun repaymentAndStatementSentAsDayNumbers() {
        val (repo, db, _) = setup()
        repo.save("信用卡", 3, -20000, creditLine = 500000, repaymentDate = 15, statementDate = 20)
        val row = pending(db).single()
        assertEquals("15", stringField(row, "repaymentDate"))
        assertEquals("20", stringField(row, "statementDate"))
    }

    @Test
    fun dayTimeTextFormatsFixedMillis() {
        val millis = 1_700_000_000_000L
        val text = dayTimeText(millis)
        assertEquals(14, text.length)
        assertEquals(billDayOf(millis).toString(), text.take(8))
    }

    @Test
    fun nullSyncWritesLocalOnly() {
        val (repo, db, _) = setup(withSync = false)
        repo.ensureDefault()
        val asset = repo.save("工资卡", 2, 12500)!!
        repo.setVisible(asset.id, false)
        assertTrue(repo.delete(asset.id))
        assertNull(repo.one(asset.id))
        assertEquals(0L, db.s2Queries.countPending().executeAsOne())
    }

    @Test
    fun ensureDefaultNeverEnqueues() {
        val (repo, db, _) = setup()
        repo.ensureDefault()
        repo.ensureDefault()
        assertNotNull(repo.one(DEFAULT_ASSET_ID))
        assertEquals(0, pending(db).size)
    }

    @Test
    fun loanCreateEnqueuesFundAccountCreateOnce() {
        val (_, db, engine) = setup()
        AssetRepository(db).ensureDefault()
        val loans = LoanRepository(db, engine)
        val loan = loans.borrowIn("借呗", 1000, 20261101L, 20261201L, cashAssetId = DEFAULT_ASSET_ID)
        assertNotNull(loan)
        assertEquals("loan", stringField(pending(db).single { it.path == "FundAccount/Create" }, "icon"))
        assertEquals(1, pending(db).count { it.path == "FundAccount/Create" })
        assertEquals(1, db.billQueries.selectAll().executeAsList().size)
    }
}
