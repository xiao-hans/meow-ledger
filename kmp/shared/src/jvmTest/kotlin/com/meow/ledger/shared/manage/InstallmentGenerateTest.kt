package com.meow.ledger.shared.manage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.auto.billDayOf
import com.meow.ledger.shared.bills.SOURCE_INSTALLMENT
import com.meow.ledger.shared.bills.SOURCE_INSTALLMENT_PAID_OFF
import com.meow.ledger.shared.db.MeowDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InstallmentGenerateTest {
    private data class Fixture(
        val repo: PlanRepository,
        val db: MeowDatabase,
        val assetId: Long,
        val otherAssetId: Long,
    )

    private fun setup(): Fixture {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        val assets = AssetRepository(db)
        assets.ensureDefault()
        val first = assets.save("扣款账户", 1, 100_000, id = 0)!!
        val second = assets.save("结清账户", 1, 200_000, id = 0)!!
        return Fixture(PlanRepository(db), db, first.id, second.id)
    }

    private fun bills(f: Fixture) =
        f.db.billQueries
            .selectAll()
            .executeAsList()

    @Test
    fun generatesDueBillsWithBalanceAndPlanProgress() {
        val f = setup()
        val before =
            f.db.assetQueries
                .selectOne(f.assetId)
                .executeAsOneOrNull()!!
                .balance_cents
        val plan =
            f.repo.createInstallment(
                "手机",
                30_000,
                count = 3,
                deductionAssetId = f.assetId,
                startDate = dayToMillis(20270101),
                bookId = 2,
                memberCateId = 3,
                notInBudget = true,
            )
        assertEquals(0L, f.repo.installment(plan.id)!!.executed_count)

        assertEquals(3, f.repo.generateDueInstallments(nowMillis = dayToMillis(20270301)))

        val all = bills(f)
        assertEquals(3, all.size)
        assertTrue(all.all { it.source == SOURCE_INSTALLMENT && it.type == 1L })
        assertTrue(all.all { it.installment_plan_id == plan.id })
        assertEquals(
            setOf("inst-${plan.id}-1", "inst-${plan.id}-2", "inst-${plan.id}-3"),
            all.map { it.client_id }.toSet(),
        )
        assertEquals("分期：手机 第1期", all.first { it.installment_num == 1L }.desc)
        assertEquals(2L, all.first().book_id)
        assertEquals(3L, all.first().member_cate_id)
        assertEquals(1L, all.first().not_in_budget)
        assertEquals(
            listOf(20270101L, 20270201L, 20270301L),
            all.sortedBy { it.installment_num }.map { it.day },
        )
        assertEquals(
            before - 30_000L,
            f.db.assetQueries
                .selectOne(f.assetId)
                .executeAsOneOrNull()!!
                .balance_cents,
        )

        val done = f.repo.installment(plan.id)!!
        assertEquals(INSTALLMENT_FINISHED, done.status)
        assertEquals(3L, done.executed_count)
        assertEquals(0L, done.remaining_money)
        assertEquals(0L, done.next_execute_date)
        assertTrue(f.repo.installmentItems(plan.id).all { it.status == 1L })
    }

    @Test
    fun repeatedGenerationIsIdempotent() {
        val f = setup()
        f.repo.createInstallment(
            "电脑",
            9_000,
            count = 3,
            deductionAssetId = f.assetId,
            startDate = dayToMillis(20270101),
        )
        val now = dayToMillis(20270201)
        assertEquals(2, f.repo.generateDueInstallments(nowMillis = now))
        val count = bills(f).size
        val balance =
            f.db.assetQueries
                .selectOne(f.assetId)
                .executeAsOneOrNull()!!
                .balance_cents

        assertEquals(0, f.repo.generateDueInstallments(nowMillis = now))
        assertEquals(count, bills(f).size)
        assertEquals(
            balance,
            f.db.assetQueries
                .selectOne(f.assetId)
                .executeAsOneOrNull()!!
                .balance_cents,
        )
    }

    @Test
    fun partialGenerationLeavesNextDateAndPayOffStopsFutureGeneration() {
        val f = setup()
        val plan =
            f.repo.createInstallment(
                "相机",
                9_000,
                count = 3,
                deductionAssetId = f.assetId,
                startDate = dayToMillis(20270101),
            )
        assertEquals(2, f.repo.generateDueInstallments(nowMillis = dayToMillis(20270201)))
        val mid = f.repo.installment(plan.id)!!
        assertEquals(INSTALLMENT_ACTIVE, mid.status)
        assertEquals(2L, mid.executed_count)
        assertEquals(20270301L, billDayOf(mid.next_execute_date))

        val paid = f.repo.payOff(plan.id)!!
        assertEquals(INSTALLMENT_PAID_OFF, paid.status)
        assertEquals(1, f.repo.installmentItems(plan.id).count { it.status == 2L })
        assertEquals(0, f.repo.generateDueInstallments(nowMillis = dayToMillis(20270401)))
        assertEquals(2, bills(f).size)
    }

    @Test
    fun payOffSettlementBillUsesSampleSourceAndTransferType() {
        val f = setup()
        val plan =
            f.repo.createInstallment(
                "电视",
                6_000,
                count = 3,
                deductionAssetId = f.assetId,
                startDate = dayToMillis(20270101),
            )
        f.repo.payOff(plan.id, fromAssetId = f.otherAssetId)
        val settlement = bills(f).single { it.source == SOURCE_INSTALLMENT_PAID_OFF }
        assertEquals(3L, settlement.type)
        assertEquals(plan.id, settlement.installment_plan_id)
        assertEquals(f.otherAssetId, settlement.from_assets_id)
    }

    @Test
    fun generateDueInstallmentsCanBeScopedToOnePlan() {
        val f = setup()
        val phone = f.repo.createInstallment(
            "手机",
            9_000,
            count = 3,
            deductionAssetId = f.assetId,
            startDate = dayToMillis(20270101),
        )
        val laptop = f.repo.createInstallment(
            "电脑",
            6_000,
            count = 3,
            deductionAssetId = f.assetId,
            startDate = dayToMillis(20270101),
        )

        // 2027-01-01 当天只有第 1 期到期，统计不应该掺另一笔计划。
        assertEquals(1, f.repo.generateDueInstallments(nowMillis = dayToMillis(20270101), planId = phone.id))
        assertEquals(phone.id, bills(f).single().installment_plan_id)
        assertEquals(0L, f.repo.installment(laptop.id)!!.executed_count)

        assertEquals(1, f.repo.generateDueInstallments(nowMillis = dayToMillis(20270101), planId = laptop.id))
        assertEquals(setOf(phone.id, laptop.id), bills(f).map { it.installment_plan_id }.toSet())
        assertEquals(1L, f.repo.installment(phone.id)!!.executed_count)
        assertEquals(1L, f.repo.installment(laptop.id)!!.executed_count)
    }

    @Test
    fun pastStartDateIsNotSilentlyMarkedExecuted() {
        val f = setup()
        val plan = f.repo.createInstallment(
            "补记手机",
            9_000,
            count = 3,
            deductionAssetId = f.assetId,
            startDate = dayToMillis(20260101),
        )
        val saved = f.repo.installment(plan.id)!!
        assertEquals(0L, saved.executed_count)
        assertTrue(f.repo.installmentItems(plan.id).all { it.status == 0L })
        assertEquals(0, bills(f).size)
        assertEquals(9_000L, saved.remaining_money)
        assertEquals(dayToMillis(20260101), saved.next_execute_date)
    }

    @Test
    fun createWithGenerateFlagBillsDuePeriodsImmediately() {
        val f = setup()
        val plan = f.repo.createInstallment(
            "补记手机",
            9_000,
            count = 3,
            deductionAssetId = f.assetId,
            startDate = dayToMillis(20260101),
            generateExecutedBill = true,
        )
        val all = bills(f)
        assertEquals(3, all.size)
        assertTrue(all.all { it.installment_plan_id == plan.id && it.source == SOURCE_INSTALLMENT })
        assertEquals(setOf("inst-${plan.id}-1", "inst-${plan.id}-2", "inst-${plan.id}-3"), all.map { it.client_id }.toSet())
        assertEquals(3L, plan.executed_count)
        assertEquals(INSTALLMENT_FINISHED, plan.status)
        assertEquals(0L, plan.remaining_money)
        assertTrue(f.repo.installmentItems(plan.id).all { it.status == 1L })
    }
}
