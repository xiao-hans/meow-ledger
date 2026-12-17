package com.meow.ledger.shared.manage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.bills.BillsRepository
import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.bills.TYPE_INCOME
import com.meow.ledger.shared.db.Assets
import com.meow.ledger.shared.db.Bill
import com.meow.ledger.shared.db.MeowDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 净资产统计：正负拆分、大类占比、按账单反推趋势。 */
class AssetStatsTest {

    private fun db(): MeowDatabase {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        return MeowDatabase(driver)
    }

    private fun asset(
        id: Long,
        balance: Long,
        typeId: Long = 1,
        classId: Long = ASSET_CLASS_FUND,
        total: Long = 1,
        status: Long = 1,
    ) = Assets(
        id = id, type_id = typeId, type = classId, type_name = "t", type_title = "T",
        name = "A$id", desc = "", icon = "", currency = "CNY",
        create_date = 0, update_date = 0, credit_line = 0, repayment_date = 0,
        statement_date = 0, is_remind = 0, is_total_assets = total, is_next_bills = 0,
        status = status, balance_cents = balance,
    )

    private fun bill(clientId: String, type: Long, money: Long, from: Long, to: Long, day: Long) = Bill(
        member_id = 0, client_id = clientId, money = money, refund_money = 0, type = type,
        exchange = 0, book_id = 1, member_cate_id = 1, currency = "CNY", day = day, desc = "",
        not_in_budget = 0, images = "", update_date = 0, create_date = 0, status = 0,
        to_assets_id = to, from_assets_id = from, interest = 0, interest_reckon_type = 0,
        tag_ids = "", source = 0, import_id = 0L, repayment_day = 0, local_create_time = 0,
        local_update_time = 0, installment_plan_id = "", installment_num = 0,
        installment_money = 0, installment_interest = 0,
    )

    @Test
    fun netWorthSplitsPositiveAndDebt() {
        val d = db()
        d.assetQueries.upsert(asset(1, 5000))
        d.assetQueries.upsert(asset(2, -2000, typeId = 3, classId = ASSET_CLASS_CREDIT))
        val worth = AssetStatsRepository(d).netWorth()
        assertEquals(3000, worth.netCents)
        assertEquals(5000, worth.positiveCents)
        assertEquals(2000, worth.debtCents)
    }

    @Test
    fun classTotalsGroupFourClasses() {
        val d = db()
        d.assetQueries.upsert(asset(1, 4000))
        d.assetQueries.upsert(asset(2, -1000, typeId = 3, classId = ASSET_CLASS_CREDIT))
        d.assetQueries.upsert(asset(3, 2000, typeId = 0, classId = ASSET_CLASS_RECHARGE))
        d.assetQueries.upsert(asset(4, -3000, typeId = 19, classId = ASSET_CLASS_LOAN))
        val worth = AssetStatsRepository(d).netWorth()
        assertEquals(listOf(ASSET_CLASS_FUND, ASSET_CLASS_CREDIT, ASSET_CLASS_RECHARGE, ASSET_CLASS_LOAN), worth.byClass.map { it.classId })
        assertEquals(4000, worth.byClass.first { it.classId == ASSET_CLASS_FUND }.cents)
        assertEquals(1, worth.byClass.first { it.classId == ASSET_CLASS_LOAN }.count)
        assertTrue(worth.byClass.sumOf { it.pct } in 99..101)
    }

    @Test
    fun trendBackComputesFromBills() {
        val d = db()
        d.assetQueries.upsert(asset(1, 8000))
        val bills = BillsRepository(d)
        bills.saveWithBalance(bill("e1", TYPE_EXPENSE, 3000, from = 1, to = 0, day = 20261210L))
        bills.saveWithBalance(bill("i1", TYPE_INCOME, 2000, from = 0, to = 1, day = 20261215L))
        val points = AssetStatsRepository(d).trend(days = 30, today = 20261216L)
        assertEquals(30, points.size)
        assertEquals(20261216L, points.last().day)
        assertEquals(AssetStatsRepository(d).netWorth().netCents, points.last().netCents)
        assertEquals(7000, points.last().netCents)
        assertEquals(7000, points.first { it.day == 20261215L }.netCents)
        assertEquals(5000, points.first { it.day == 20261214L }.netCents)
        assertEquals(5000, points.first { it.day == 20261210L }.netCents)
        assertEquals(8000, points.first { it.day == 20261209L }.netCents)
    }

    @Test
    fun hiddenAssetsAreExcluded() {
        val d = db()
        d.assetQueries.upsert(asset(1, 5000))
        d.assetQueries.upsert(asset(2, 9000, status = 0))
        d.assetQueries.upsert(asset(3, 8000, total = 0))
        val worth = AssetStatsRepository(d).netWorth()
        assertEquals(5000, worth.netCents)
        assertEquals(1, worth.byClass.sumOf { it.count })
    }
}
