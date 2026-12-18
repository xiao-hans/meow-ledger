package com.meow.ledger.shared.manage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.bills.BillsRepository
import com.meow.ledger.shared.db.MeowDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** S8 后续：到期周期账自动入账（source=3 周期账），幂等可重入。 */
class FixedGenerateTest {

    private fun repo(): Triple<FixedBillRepository, BillsRepository, MeowDatabase> {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        return Triple(FixedBillRepository(db), BillsRepository(db), db)
    }

    @Test
    fun monthlyGeneratesOncePerPeriodAndIsIdempotent() {
        val (fixed, bills, db) = repo()
        fixed.save(desc = "房租", money = 150000L, billType = 1, fixedType = FIXED_MONTHLY.toLong(), fixedDay = 1)
        val fb = fixed.all().first()
        db.fixedQueries.upsert(fb.copy(next_execute_date = ymdToMillis(2026, 11, 1)))
        val now = ymdToMillis(2026, 11, 15)
        assertEquals(1, fixed.generateDueBills(now))
        val row = bills.get(0, "fixed-${fb.id}-20261101")!!
        assertEquals(150000L, row.money)
        assertEquals(3L, row.source)
        assertEquals(20261101L, row.day)
        // 重入：不重复生成
        assertEquals(0, fixed.generateDueBills(now))
        // next 推进到下月 1 日
        assertEquals(ymdToMillis(2026, 12, 1), fixed.all().first().next_execute_date)
    }

    @Test
    fun catchUpGeneratesEveryMissedPeriod() {
        val (fixed, bills, db) = repo()
        fixed.save(desc = "会员", money = 1500L, billType = 1, fixedType = FIXED_MONTHLY.toLong(), fixedDay = 1)
        val fb = fixed.all().first()
        db.fixedQueries.upsert(fb.copy(next_execute_date = ymdToMillis(2026, 10, 1)))
        assertEquals(2, fixed.generateDueBills(ymdToMillis(2026, 11, 15)))
        assertTrue(bills.get(0, "fixed-${fb.id}-20261001") != null)
        assertTrue(bills.get(0, "fixed-${fb.id}-20261101") != null)
        assertEquals(ymdToMillis(2026, 12, 1), fixed.all().first().next_execute_date)
    }

    @Test
    fun notDueYetGeneratesNothing() {
        val (fixed, bills, db) = repo()
        fixed.save(desc = "房租", money = 150000L, billType = 1, fixedType = FIXED_MONTHLY.toLong(), fixedDay = 1)
        val fb = fixed.all().first()
        db.fixedQueries.upsert(fb.copy(next_execute_date = ymdToMillis(2026, 12, 1)))
        assertEquals(0, fixed.generateDueBills(ymdToMillis(2026, 11, 15)))
        assertEquals(0, bills.page(1, 50).size)
    }

    @Test
    fun weeklyAdvancesSevenDays() {
        val (fixed, bills, db) = repo()
        fixed.save(desc = "健身", money = 3000L, billType = 1, fixedType = FIXED_WEEKLY.toLong(), fixedDay = 1)
        val fb = fixed.all().first()
        db.fixedQueries.upsert(fb.copy(next_execute_date = ymdToMillis(2026, 11, 2)))
        assertEquals(2, fixed.generateDueBills(ymdToMillis(2026, 11, 15))) // 11-02 与 11-09 两期
        assertTrue(bills.get(0, "fixed-${fb.id}-20261102") != null)
        assertTrue(bills.get(0, "fixed-${fb.id}-20261109") != null)
        assertEquals(ymdToMillis(2026, 11, 16), fixed.all().first().next_execute_date)
    }

    @Test
    fun expenseDeductsAssetBalance() {
        val (fixed, _, db) = repo()
        db.assetQueries.upsert(
            com.meow.ledger.shared.db.Assets(
                id = 1, type_id = 1, type = 1, type_name = "bank", type_title = "储蓄卡",
                name = "卡1", desc = "", icon = "", currency = "CNY",
                create_date = 0, update_date = 0, credit_line = 0, repayment_date = 0,
                statement_date = 0, is_remind = 0, is_total_assets = 1, is_next_bills = 0,
                status = 1, balance_cents = 1000000,
            ),
        )
        val before = 1000000L
        fixed.save(desc = "房租", money = 150000L, billType = 1, fixedType = FIXED_MONTHLY.toLong(), fixedDay = 1)
        val fb = fixed.all().first()
        db.fixedQueries.upsert(fb.copy(next_execute_date = ymdToMillis(2026, 11, 1)))
        fixed.generateDueBills(ymdToMillis(2026, 11, 15))
        val after = db.assetQueries.selectAll().executeAsList().first().balance_cents
        assertEquals(before - 150000L, after)
        // 埋点跟随 saveWithBalance 落库
        assertTrue(AccountRepository(db).events("ac_add_bill").isNotEmpty())
    }

    @Test
    fun incomeBillCreditsTheSelectedAccount() {
        val (fixed, _, db) = repo()
        db.assetQueries.upsert(
            com.meow.ledger.shared.db.Assets(
                id = 7, type_id = 1, type = 1, type_name = "bank", type_title = "储蓄卡",
                name = "卡7", desc = "", icon = "", currency = "CNY",
                create_date = 0, update_date = 0, credit_line = 0, repayment_date = 0,
                statement_date = 0, is_remind = 0, is_total_assets = 1, is_next_bills = 0,
                status = 1, balance_cents = 100000,
            ),
        )
        fixed.save(desc = "工资", money = 50000, billType = 2L, fixedDay = 1, assetsId = 7L)
        val fb = fixed.all().first()
        db.fixedQueries.upsert(fb.copy(next_execute_date = ymdToMillis(2026, 11, 1)))
        assertEquals(1, fixed.generateDueBills(ymdToMillis(2026, 11, 15)))
        assertEquals(150000L, db.assetQueries.selectOne(7).executeAsOne().balance_cents)
    }

    @Test
    fun categoryFlowsIntoTheGeneratedBill() {
        val (fixed, bills, db) = repo()
        fixed.save(desc = "房租", money = 150000, memberCateId = 12L, bookId = 2L, tagIds = "3,4")
        val fb = fixed.all().first()
        db.fixedQueries.upsert(fb.copy(next_execute_date = ymdToMillis(2026, 11, 1)))
        fixed.generateDueBills(ymdToMillis(2026, 11, 15))
        val bill = bills.get(0, "fixed-${fb.id}-20261101")!!
        assertEquals(12L, bill.member_cate_id)
        assertEquals(2L, bill.book_id)
        assertEquals("3,4", bill.tag_ids)
    }

    @Test
    fun dailyGeneratesEveryDayAndIsIdempotent() {
        val (fixed, bills, db) = repo()
        fixed.save(desc = "日报", money = 100L, billType = 1, fixedType = FIXED_DAILY.toLong(), fixedDay = 0L)
        val fb = fixed.all().first()
        db.fixedQueries.upsert(fb.copy(next_execute_date = ymdToMillis(2026, 11, 13)))
        assertEquals(3, fixed.generateDueBills(ymdToMillis(2026, 11, 15)))
        assertTrue(bills.get(0, "fixed-${fb.id}-20261113") != null)
        assertTrue(bills.get(0, "fixed-${fb.id}-20261114") != null)
        assertTrue(bills.get(0, "fixed-${fb.id}-20261115") != null)
        assertEquals(0, fixed.generateDueBills(ymdToMillis(2026, 11, 15)))
        assertEquals(ymdToMillis(2026, 11, 16), fixed.all().first().next_execute_date)
    }

    @Test
    fun workdayGenerationSkipsWeekend() {
        val (fixed, bills, db) = repo()
        fixed.save(desc = "通勤", money = 800L, billType = 1, fixedType = FIXED_DAILY.toLong(), fixedDay = 1L)
        val fb = fixed.all().first()
        // 2024-01-05 周五起，到 01-08 周一应生成 05、08 两期，跳过周末。
        db.fixedQueries.upsert(fb.copy(next_execute_date = ymdToMillis(2024, 1, 5)))
        assertEquals(2, fixed.generateDueBills(ymdToMillis(2024, 1, 8)))
        assertTrue(bills.get(0, "fixed-${fb.id}-20240105") != null)
        assertTrue(bills.get(0, "fixed-${fb.id}-20240108") != null)
        assertTrue(bills.get(0, "fixed-${fb.id}-20240106") == null)
        assertTrue(bills.get(0, "fixed-${fb.id}-20240107") == null)
    }

    @Test
    fun dualAccountInterestAndWindowReachGeneratedBills() {
        val (fixed, bills, db) = repo()
        db.assetQueries.upsert(asset(1, 300000))
        db.assetQueries.upsert(asset(2, 0))
        fixed.save(
            desc = "还款", money = 100000, billType = BILL_TYPE_CREDIT_REPAYMENT,
            fixedType = FIXED_MONTHLY.toLong(), fixedDay = 5,
            assetsId = 1L, toAssetsId = 2L, interest = 300L, interestReckonType = INTEREST_FROM,
            startDate = 20261105L, endDate = 20261205L,
        )
        val fb = fixed.all().first()
        assertEquals(ymdToMillis(2026, 11, 5), fb.next_execute_date)
        assertEquals(300000L, db.assetQueries.selectOne(1).executeAsOne().balance_cents)
        assertEquals(2, fixed.generateDueBills(ymdToMillis(2027, 2, 1)))
        val first = bills.get(0, "fixed-${fb.id}-20261105")!!
        assertEquals(1L, first.from_assets_id)
        assertEquals(2L, first.to_assets_id)
        assertEquals(300L, first.interest)
        assertEquals(1L, first.interest_reckon_type)
        assertEquals(101L, first.member_cate_id)
        assertEquals("CNY", first.currency)
        assertEquals(99400L, db.assetQueries.selectOne(1).executeAsOne().balance_cents)
        assertEquals(200000L, db.assetQueries.selectOne(2).executeAsOne().balance_cents)
        assertTrue(bills.get(0, "fixed-${fb.id}-20270105") == null)
        assertEquals(0, fixed.generateDueBills(ymdToMillis(2027, 2, 1)))
    }

    private fun asset(id: Long, balance: Long) = com.meow.ledger.shared.db.Assets(
        id = id, type_id = 1, type = 1, type_name = "bank", type_title = "储蓄卡",
        name = "账户$id", desc = "", icon = "", currency = "CNY",
        create_date = 0, update_date = 0, credit_line = 0, repayment_date = 0,
        statement_date = 0, is_remind = 0, is_total_assets = 1, is_next_bills = 0,
        status = 1, balance_cents = balance,
    )
}
