package com.meow.ledger.shared.manage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.db.MeowDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * M10 存钱计划 / M12 消费分期：目标达成、期数边界、分摊与级联删除。
 *
 * 背景：这些逻辑在真机上需要多步 UI 操作才能走到，这里在 JVM 上用 SQLDelight
 * 内存库直接覆盖状态机边界，作为「待证据」模块的可重复逻辑回归。
 */
class PlanBoundaryTest {

    private fun repo(): PlanRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        return PlanRepository(MeowDatabase(driver))
    }

    // ---------- M10 目标达成 ----------

    @Test
    fun savedAmountAccumulatesTowardTargetWithoutAutoGrant() {
        val repo = repo()
        val plan = repo.saveSavePlan("旅行", 10_000)!!
        assertEquals(0L, plan.saved_money)
        assertEquals(SAVE_PLAN_ACTIVE, plan.status)

        repo.addSaveItem(plan.id, 6_000)
        repo.addSaveItem(plan.id, 4_000)
        val full = repo.savePlan(plan.id)!!
        assertEquals(10_000L, full.saved_money)
        // 到达目标不会自动置为已达成：达成是显式动作（grantSavePlan）。
        assertEquals(SAVE_PLAN_ACTIVE, full.status)

        repo.grantSavePlan(plan.id)
        assertEquals(SAVE_PLAN_DONE, repo.savePlan(plan.id)!!.status)
        // 达成后仍保留已存金额，供详情页展示。
        assertEquals(10_000L, repo.savePlan(plan.id)!!.saved_money)
    }

    @Test
    fun addSaveItemNumbersSequentiallyAndMissingPlanIsIgnored() {
        val repo = repo()
        val plan = repo.saveSavePlan("换电脑", 30_000)!!
        val first = repo.addSaveItem(plan.id, 500, "第一个月")!!
        val second = repo.addSaveItem(plan.id, 700, "第二个月")!!
        assertEquals(1L, first.num)
        assertEquals(2L, second.num)
        assertEquals("第二个月", second.remark)
        assertEquals(1_200L, repo.savePlan(plan.id)!!.saved_money)
        assertNull(repo.addSaveItem("missing-plan", 500))
    }

    @Test
    fun deleteSavePlanCascadesItems() {
        val repo = repo()
        val plan = repo.saveSavePlan("装修", 50_000)!!
        repo.addSaveItem(plan.id, 1_000)
        repo.addSaveItem(plan.id, 2_000)
        assertEquals(2, repo.saveItems(plan.id).size)
        repo.deleteSavePlan(plan.id)
        assertNull(repo.savePlan(plan.id))
        assertTrue(repo.saveItems(plan.id).isEmpty())
    }

    @Test
    fun archivedPlanIsStillReachableById() {
        val repo = repo()
        val plan = repo.saveSavePlan("教育金", 100_000)!!
        repo.archiveSavePlan(plan.id)
        assertTrue(repo.savePlans().none { it.id == plan.id })
        // 归档只是从进行中列表隐藏，详情按 id 仍可取。
        assertEquals(1L, repo.savePlan(plan.id)!!.archived)
    }

    @Test
    fun unarchiveRestoresPlanWithoutTouchingMoneyOrItems() {
        val repo = repo()
        val plan = repo.saveSavePlan("教育金", 100_000)!!
        repo.addSaveItem(plan.id, 6_000)
        val done = repo.grantSavePlan(plan.id)!!
        repo.archiveSavePlan(plan.id)
        val restored = repo.unarchiveSavePlan(plan.id)!!
        assertEquals(0L, restored.archived)
        assertEquals(done.status, restored.status)
        assertEquals(6_000L, restored.saved_money)
        assertEquals(1, repo.saveItems(plan.id).size)
        assertTrue(repo.savePlans().any { it.id == plan.id })
    }

    @Test
    fun unarchiveMissingPlanReturnsNull() {
        assertNull(repo().unarchiveSavePlan("missing"))
    }

    // ---------- M12 消费分期 ----------

    @Test
    fun installmentCountIsClampedTo1Through360() {
        val repo = repo()
        val tooFew = repo.createInstallment("低于下限", 100, count = 0)
        assertEquals(1L, tooFew.total_count)
        assertEquals(1, repo.installmentItems(tooFew.id).size)

        val tooMany = repo.createInstallment("高于上限", 3600, count = 999)
        assertEquals(360L, tooMany.total_count)
        assertEquals(360, repo.installmentItems(tooMany.id).size)
    }

    @Test
    fun installmentSplitsEvenlyAndInterestFollows() {
        val repo = repo()
        // 100 分 / 3 期整除，每期 33 分，余数留在总额（不改单期金额）。
        val plan = repo.createInstallment("手机", 100, count = 3, interest = 30)
        val items = repo.installmentItems(plan.id).sortedBy { it.num }
        assertEquals(listOf(1L, 2L, 3L), items.map { it.num })
        assertTrue(items.all { it.money == 33L })
        assertTrue(items.all { it.interest == 10L })
        assertEquals(100L, plan.remaining_money)
        assertEquals(30L, plan.remaining_interest)
    }

    @Test
    fun payOffSetsExecutedCountAndClearsRemainder() {
        val repo = repo()
        val plan = repo.createInstallment("电脑", 12_000, count = 6, interest = 60)
        val done = repo.payOff(plan.id)!!
        assertEquals(INSTALLMENT_PAID_OFF, done.status)
        assertEquals(0L, done.remaining_money)
        assertEquals(0L, done.remaining_interest)
        assertEquals(6L, done.executed_count)
        assertNull(repo.payOff("missing"))
    }

    @Test
    fun deleteInstallmentCascadesAllPeriods() {
        val repo = repo()
        val plan = repo.createInstallment("分期", 900, count = 9)
        assertEquals(9, repo.installmentItems(plan.id).size)
        repo.deleteInstallment(plan.id)
        assertNull(repo.installment(plan.id))
        assertTrue(repo.installmentItems(plan.id).isEmpty())
    }

    @Test
    fun legacySplitKeepsRemainderOutOfItems() {
        val repo = repo()
        val plan = repo.createInstallment("手机", 100, count = 3)
        assertEquals(listOf(33L, 33L, 33L), repo.installmentItems(plan.id).sortedBy { it.num }.map { it.money })
        assertEquals(100L, plan.remaining_money)
    }

    @Test
    fun remainderGoesToTheFirstPeriod() {
        val repo = repo()
        val plan = repo.createInstallment("手机", 100, count = 3, remainderProcessType = 1)
        assertEquals(listOf(34L, 33L, 33L), repo.installmentItems(plan.id).sortedBy { it.num }.map { it.money })
        assertEquals(100L, plan.remaining_money)
    }

    @Test
    fun remainderGoesToTheLastPeriod() {
        val repo = repo()
        val plan = repo.createInstallment("手机", 100, count = 3, remainderProcessType = 2)
        assertEquals(listOf(33L, 33L, 34L), repo.installmentItems(plan.id).sortedBy { it.num }.map { it.money })
    }

    @Test
    fun roundedWaysMatchTheirFirstLastPair() {
        val repo = repo()
        val first = repo.createInstallment("首期", 100, count = 3, remainderProcessType = 1)
        val last = repo.createInstallment("末期", 100, count = 3, remainderProcessType = 5)
        assertEquals(
            repo.installmentItems(first.id).sortedBy { it.num }.map { it.money },
            repo.installmentItems(last.id).sortedBy { it.num }.map { it.money },
        )
    }

    @Test
    fun interestAllInFirstPeriod() {
        val repo = repo()
        val plan = repo.createInstallment("手机", 100, count = 3, interest = 30, interestType = 1)
        assertEquals(listOf(30L, 0L, 0L), repo.installmentItems(plan.id).sortedBy { it.num }.map { it.interest })
        assertEquals(30L, plan.remaining_interest)
    }

    @Test
    fun interestAllInLastPeriod() {
        val repo = repo()
        val plan = repo.createInstallment("手机", 100, count = 3, interest = 30, interestType = 2)
        assertEquals(listOf(0L, 0L, 30L), repo.installmentItems(plan.id).sortedBy { it.num }.map { it.interest })
    }

    @Test
    fun interestIsSpreadByDefault() {
        val repo = repo()
        val plan = repo.createInstallment("手机", 100, count = 3, interest = 30)
        assertEquals(listOf(10L, 10L, 10L), repo.installmentItems(plan.id).sortedBy { it.num }.map { it.interest })
        assertEquals(30L, plan.remaining_interest)
    }

    @Test
    fun createStoresTheNewFields() {
        val repo = repo()
        val plan = repo.createInstallment(
            "装修", 100000, bookId = 2, memberCateId = 3, notInBudget = true,
            desc = " 装修 ", tagIds = " 1,2 ", startDate = 1735660800000,
        )
        assertEquals(2L, plan.book_id)
        assertEquals(3L, plan.member_cate_id)
        assertEquals(1L, plan.not_in_budget)
        assertEquals("装修", plan.desc)
        assertEquals("1,2", plan.tag_ids)
        assertEquals(1735660800000L, plan.start_date)
        assertEquals(1735660800000L, plan.next_execute_date)
    }

    @Test
    fun outOfRangeWaysAreClamped() {
        val repo = repo()
        val plan = repo.createInstallment("手机", 100, interestType = 9, remainderProcessType = 99)
        assertEquals(2L, plan.interest_type)
        assertEquals(6L, plan.remainder_process_type)
    }

    @Test
    fun zeroMoneyDoesNotCrash() {
        val repo = repo()
        val plan = repo.createInstallment("手机", 0, count = 3)
        assertEquals(listOf(0L, 0L, 0L), repo.installmentItems(plan.id).sortedBy { it.num }.map { it.money })
        assertEquals(0L, plan.remaining_money)
    }
}