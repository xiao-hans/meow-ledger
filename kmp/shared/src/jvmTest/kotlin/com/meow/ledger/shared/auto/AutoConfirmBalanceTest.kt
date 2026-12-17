package com.meow.ledger.shared.auto

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.bills.TYPE_INCOME
import com.meow.ledger.shared.bills.TYPE_TRANSFER
import com.meow.ledger.shared.db.Assets
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.network.EndpointRequest
import com.meow.ledger.shared.network.Envelope
import com.meow.ledger.shared.network.JsonEnvelope
import com.meow.ledger.shared.network.MeowApi
import com.meow.ledger.shared.network.SyncEngine
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 确认入账的核心回归：余额走唯一口径、收支转方向正确、
 * OCR 专属上报 `Bills/ImportBills` 只发一次且字段齐全。
 */
class AutoConfirmBalanceTest {

    private fun setup(withSync: Boolean): Triple<MeowDatabase, AutoRepository, SyncEngine?> {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        val engine = if (withSync) SyncEngine(db, api = object : MeowApi {
            override suspend fun call(request: EndpointRequest): JsonEnvelope = Envelope(data = JsonNull)
        }) else null
        return Triple(db, AutoRepository(db, engine), engine)
    }

    private fun MeowDatabase.asset(id: Long, balance: Long) = assetQueries.upsert(
        Assets(
            id = id, type_id = 1, type = 1, type_name = "cash", type_title = "现金",
            name = "账户$id", desc = "", icon = "wallet", currency = "CNY",
            create_date = 0, update_date = 0, credit_line = 0, repayment_date = 0,
            statement_date = 0, is_remind = 0, is_total_assets = 1, is_next_bills = 0,
            status = 1, balance_cents = balance,
        ),
    )

    private fun MeowDatabase.balance(id: Long): Long =
        assetQueries.selectOne(id).executeAsOne().balance_cents

    private fun capture(repo: AutoRepository, text: String) = repo.captureTicket(text, SOURCE_OCR, occurredAt = 1_794_700_800_000L)

    @Test
    fun expenseConfirmDebitsFromAsset() {
        val (db, repo, _) = setup(withSync = false)
        db.asset(7, 10_000)
        capture(repo, "微信支付 ¥30.00 瑞幸咖啡")
        val event = repo.pending().single().copy(type = TYPE_EXPENSE, assets_id = 7)
        db.autoQueries.upsert(event)

        val bill = repo.confirm(event)

        assertEquals(7_000L, db.balance(7), "支出扣转出账户")
        assertEquals(7L, bill.from_assets_id)
        assertEquals(0L, bill.to_assets_id)
    }

    @Test
    fun incomeConfirmCreditsToAsset() {
        val (db, repo, _) = setup(withSync = false)
        db.asset(8, 0)
        capture(repo, "收款 ¥88.00 闲鱼买家")
        val event = repo.pending().single().copy(type = TYPE_INCOME, assets_id = 8)
        db.autoQueries.upsert(event)

        val bill = repo.confirm(event)

        assertEquals(8_800L, db.balance(8), "收入加到转入账户")
        assertEquals(0L, bill.from_assets_id)
        assertEquals(8L, bill.to_assets_id)
    }

    @Test
    fun transferConfirmMovesBothEnds() {
        val (db, repo, _) = setup(withSync = false)
        db.asset(7, 10_000)
        db.asset(8, 1_000)
        capture(repo, "转账 ¥30.00 招商银行")
        val event = repo.pending().single()

        val bill = repo.confirm(
            event,
            edit = PendingEdit(event.money, "转账", 1L, type = TYPE_TRANSFER, assetsId = 7, toAssetsId = 8),
        )

        assertEquals(7_000L, db.balance(7), "转出账户减")
        assertEquals(4_000L, db.balance(8), "转入账户加")
        assertEquals(7L, bill.from_assets_id)
        assertEquals(8L, bill.to_assets_id)
    }

    @Test
    fun confirmAppliesTypeCategoryBookDayTagBudgetOverrides() {
        val (db, repo, _) = setup(withSync = false)
        capture(repo, "微信支付 ¥30.00 瑞幸咖啡")
        val event = repo.pending().single()

        val bill = repo.confirm(
            event,
            edit = PendingEdit(
                money = 9_900L, desc = "请同事喝咖啡", memberCateId = 8L,
                type = TYPE_EXPENSE, assetsId = 3L, bookId = 5L,
                day = 20261201L, tagIds = "11,12", notInBudget = true,
            ),
        )

        assertEquals(9_900L, bill.money)
        assertEquals("请同事喝咖啡", bill.desc)
        assertEquals(8L, bill.member_cate_id)
        assertEquals(TYPE_EXPENSE, bill.type)
        assertEquals(3L, bill.from_assets_id)
        assertEquals(5L, bill.book_id)
        assertEquals(20261201L, bill.day)
        assertEquals("11,12", bill.tag_ids)
        assertEquals(1L, bill.not_in_budget)
    }

    @Test
    fun confirmEnqueuesImportBillsOnce() {
        val (db, repo, engine) = setup(withSync = true)
        capture(repo, "微信支付 ¥12.00 星巴克")
        val event = repo.pending().single()

        repo.confirm(event)

        val rows = db.s2Queries.selectPendingSync(System.currentTimeMillis(), 100L)
            .executeAsList().filter { it.path == "Bills/ImportBills" }
        assertEquals(1, rows.size, "OCR 确认只上报一条 ImportBills")
        val item = kotlinx.serialization.json.Json
            .decodeFromString(kotlinx.serialization.json.JsonObject.serializer(), rows.single().payload)["items"]!!
            .jsonArray.single().jsonObject
        assertEquals(
            setOf(
                "billsBookId", "clientId", "currency", "day", "desc", "exchange",
                "fromFundAccountId", "interest", "interestReckonType", "memberCateTitle",
                "money", "notInBudget", "source", "tagIds", "tags", "toFundAccountId", "type",
            ),
            item.keys,
        )
        assertEquals("12", item["money"].toString().trim('"'))
        assertTrue(db.s2Queries.selectPendingSync(System.currentTimeMillis(), 100L)
            .executeAsList().none { it.path == "Bills/Create" }, "不能同时产生 Bills/Create")
        // 队列是 ImportBills + 采集时的 Behavior/Add + 确认时的 Behavior/Add，没有 Bills/Create。
        assertEquals(3, engine!!.pendingCount())
    }

    @Test
    fun secondConfirmDoesNotEnqueueImportAgain() {
        val (db, repo, _) = setup(withSync = true)
        capture(repo, "微信支付 ¥12.00 星巴克")
        val event = repo.pending().single()

        repo.confirm(event)
        // 已入账事件不允许再次通过；直接调用 confirm 也要幂等，不重复上报。
        repo.confirm(event)

        val imports = db.s2Queries.selectPendingSync(System.currentTimeMillis(), 100L)
            .executeAsList().count { it.path == "Bills/ImportBills" }
        assertEquals(1, imports)
    }

    @Test
    fun confirmWithoutSyncWritesOnlyLocally() {
        val (db, repo, engine) = setup(withSync = false)
        db.asset(7, 5_000)
        capture(repo, "微信支付 ¥20.00 瑞幸咖啡")
        val event = repo.pending().single().copy(assets_id = 7)
        db.autoQueries.upsert(event)

        val bill = repo.confirm(event)

        assertEquals(3_000L, db.balance(7))
        assertEquals(bill.client_id, db.billQueries.selectOne(0, bill.client_id).executeAsOne().client_id)
        assertEquals(null, engine)
        assertEquals(0, db.s2Queries.selectPendingSync(System.currentTimeMillis(), 100L).executeAsList().size)
    }
}
