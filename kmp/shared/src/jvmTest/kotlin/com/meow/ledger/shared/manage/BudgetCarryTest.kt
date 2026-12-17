package com.meow.ledger.shared.manage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.bills.BillsRepository
import com.meow.ledger.shared.bills.CategoryRepository
import com.meow.ledger.shared.bills.RefundRepository
import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.bills.newClientId
import com.meow.ledger.shared.db.Bill
import com.meow.ledger.shared.db.MeowDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** T2：预算结转到下月（acf_money）与负结余截断。 */
class BudgetCarryTest {

    private fun repo(): Pair<BudgetRepository, MeowDatabase> {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        return BudgetRepository(db) to db
    }

    private fun bill(day: Long, money: Long, cateId: Long = 1L, notInBudget: Long = 0) = Bill(
        member_id = 0, client_id = newClientId(), money = money, refund_money = 0, type = TYPE_EXPENSE,
        exchange = 0, book_id = 1, member_cate_id = cateId, currency = "CNY", day = day, desc = "x",
        not_in_budget = notInBudget, images = "", update_date = 0, create_date = 0, status = 0,
        to_assets_id = 0, from_assets_id = 0, interest = 0, interest_reckon_type = 0, tag_ids = "",
        source = 0, import_id = 0L, repayment_day = 0, local_create_time = 0, local_update_time = 0,
        installment_plan_id = "", installment_num = 0, installment_money = 0, installment_interest = 0,
    )

    private fun MeowDatabase.spend(money: Long, cateId: Long = 1L, day: Long = 20261101, notInBudget: Long = 0) {
        BillsRepository(this).save(bill(day, money, cateId, notInBudget))
    }

    @Test
    fun carryDownRollsRemainingIntoNextMonth() {
        val (repo, db) = repo()
        repo.save(202611, 10000, remind = false, remindRate = 50, carryDown = true)
        db.spend(6000)
        val next = repo.rolloverInto(202611)!!
        assertEquals(202612, next.day)
        assertEquals(4000, next.acf_money)
        assertEquals(10000, next.money)
    }

    @Test
    fun carryDownClampsOverspendToZero() {
        val (repo, db) = repo()
        repo.save(202611, 10000, remind = false, remindRate = 50, carryDown = true)
        db.spend(12000)
        assertEquals(0, repo.rolloverInto(202611)!!.acf_money)
    }

    @Test
    fun carryDownSkipsExistingTargetMonth() {
        val (repo, db) = repo()
        repo.save(202611, 10000, remind = false, remindRate = 50, carryDown = true)
        repo.save(202612, 88888, remind = false, remindRate = 50)
        assertNull(repo.rolloverInto(202611))
        assertEquals(88888, db.budgetQueries.selectOne(1, 202612).executeAsOneOrNull()!!.money)
        assertEquals(0, db.budgetQueries.selectOne(1, 202612).executeAsOneOrNull()!!.acf_money)
    }

    @Test
    fun carryDownOffDoesNotRoll() {
        val (repo, db) = repo()
        repo.save(202611, 10000, remind = false, remindRate = 50, carryDown = false)
        db.spend(1000)
        assertNull(repo.rolloverInto(202611))
        assertNull(db.budgetQueries.selectOne(1, 202612).executeAsOneOrNull())
    }

    @Test
    fun isCopyOnlyRollsMoneyWithoutCarry() {
        val (repo, db) = repo()
        repo.save(202611, 10000, remind = false, remindRate = 50, carryDown = false, isCopy = true)
        db.spend(1000)
        val next = repo.rolloverInto(202611)!!
        assertEquals(10000, next.money)
        assertEquals(0, next.acf_money)
    }

    @Test
    fun carryDownTotalCoversCategorySum() {
        val (repo, db) = repo()
        repo.save(202611, 10000, remind = false, remindRate = 50, carryDown = true)
        repo.saveCategory(202611, 1, 30000)
        db.spend(6000)
        // 分类结转 24000 大于总预算剩余 4000，总预算 acf 抬到 24000 - 10000。
        val next = repo.rolloverInto(202611)!!
        assertEquals(14000, next.acf_money)
        assertEquals(24000, repo.view(202612).effectiveTotal)
    }

    @Test
    fun carryDownCopiesCategoryRows() {
        val (repo, db) = repo()
        repo.save(202611, 50000, remind = false, remindRate = 50, carryDown = true)
        repo.saveCategory(202611, 1, 30000)
        db.spend(1000)
        repo.rolloverInto(202611)
        val cate = db.budgetQueries.selectByMonth(1, 202612).executeAsList().single()
        assertEquals(1, cate.member_cate_id)
        assertEquals(30000, cate.money)
        assertEquals(29000, cate.acf_money)
    }

    @Test
    fun manualSaveClearsCarryIn() {
        val (repo, db) = repo()
        repo.save(202611, 10000, remind = false, remindRate = 50, carryDown = true)
        db.spend(6000)
        repo.rolloverInto(202611)
        assertEquals(4000, db.budgetQueries.selectOne(1, 202612).executeAsOneOrNull()!!.acf_money)
        repo.save(202612, 20000, remind = false, remindRate = 50)
        assertEquals(0, db.budgetQueries.selectOne(1, 202612).executeAsOneOrNull()!!.acf_money)
    }

    @Test
    fun copyPreviousZerosCarryIn() {
        val (repo, db) = repo()
        repo.save(202611, 10000, remind = false, remindRate = 50, carryDown = true)
        db.spend(6000)
        repo.rolloverInto(202611)
        assertEquals(4000, db.budgetQueries.selectOne(1, 202612).executeAsOneOrNull()!!.acf_money)
        repo.copyPrevious(202612)
        assertEquals(0, db.budgetQueries.selectOne(1, 202612).executeAsOneOrNull()!!.acf_money)
    }

    @Test
    fun copyYearZerosCarryIn() {
        val (repo, db) = repo()
        repo.save(202611, 10000, remind = false, remindRate = 50, carryDown = true)
        db.spend(6000)
        repo.rolloverInto(202611)
        assertEquals(4000, db.budgetQueries.selectOne(1, 202612).executeAsOneOrNull()!!.acf_money)
        assertEquals(2, repo.copyYear(2026, 2027))
        // 202612 带着 4000 结转，被复制到 202712 时结转必须归零，只搬预算额度。
        assertEquals(0, db.budgetQueries.selectOne(1, 202712).executeAsOneOrNull()!!.acf_money)
        assertEquals(10000, db.budgetQueries.selectOne(1, 202712).executeAsOneOrNull()!!.money)
    }

    @Test
    fun ensureCarryOverIsIdempotent() {
        val (repo, db) = repo()
        repo.save(202611, 10000, remind = false, remindRate = 50, carryDown = true)
        db.spend(6000)
        assertEquals(4000, repo.ensureCarryOver(202612)!!.acf_money)
        assertNull(repo.ensureCarryOver(202612))
        assertEquals(4000, db.budgetQueries.selectOne(1, 202612).executeAsOneOrNull()!!.acf_money)
        assertEquals(0, db.budgetQueries.selectByMonth(1, 202612).executeAsList().size)
    }

    @Test
    fun viewEffectiveTotalIncludesCarryIn() {
        val (repo, db) = repo()
        repo.save(202611, 10000, remind = false, remindRate = 50, carryDown = true)
        db.spend(6000)
        repo.rolloverInto(202611)
        val view = repo.view(202612)
        assertEquals(10000, view.budgetMoney)
        assertEquals(4000, view.carryIn)
        assertEquals(14000, view.effectiveTotal)
        assertEquals(14000, view.remaining)
    }

    @Test
    fun viewSplitsExcludedSpending() {
        val (repo, db) = repo()
        val food = CategoryRepository(db).create("餐饮", TYPE_EXPENSE, 0)
        repo.save(202611, 10000, remind = false, remindRate = 50)
        db.spend(3000, cateId = food.id)
        db.spend(2000, cateId = food.id, notInBudget = 1)
        val view = repo.view(202611)
        assertEquals(3000, view.spent)
        assertEquals(2000, view.excludedSpent)
        assertEquals(7000, view.remaining)
        assertTrue(view.includedBills.none { it.not_in_budget != 0L })
        assertTrue(view.excludedBills.all { it.not_in_budget == 1L })
    }

    /** 明细页要按净额展示，refunds 必须和汇总 spent 用同一套扣款口径。 */
    @Test
    fun viewExposesRefundsForDrillDown() {
        val (repo, db) = repo()
        val food = CategoryRepository(db).create("餐饮", TYPE_EXPENSE, 0)
        repo.save(202611, 10000, remind = false, remindRate = 50)
        val b = bill(20261103, 3000, food.id)
        BillsRepository(db).save(b)
        RefundRepository(db).add(b.client_id, b.money, 1000, 20261105)
        val view = repo.view(202611)
        assertEquals(2000, view.spent)
        assertEquals(1000, view.refunds[b.client_id])
    }
}
