package com.meow.ledger.shared.manage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.bills.BillsRepository
import com.meow.ledger.shared.db.MeowDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SavePlanDepositTest {
    private data class Fixture(
        val repo: PlanRepository,
        val db: MeowDatabase,
        val fromId: Long,
        val toId: Long,
    )

    private fun setup(): Fixture {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        val assets = AssetRepository(db)
        assets.ensureDefault()
        val from = assets.save("转出账户", 1, 100000, id = 0)!!
        val to = assets.save("存入账户", 1, 20000, id = 0)!!
        return Fixture(PlanRepository(db), db, from.id, to.id)
    }

    private fun Fixture.balance(id: Long): Long = AssetRepository(db).one(id)!!.balance_cents

    @Test
    fun addSaveItemWithoutAssetIdsDoesNotCreateBill() {
        val fixture = setup()
        val plan = fixture.repo.saveSavePlan("旅行", 10000, WISH_TYPE + 1)!!
        val item = fixture.repo.addSaveItem(plan.id, 1000, "工资")
        assertNotNull(item)
        assertEquals(1000L, fixture.repo.savePlan(plan.id)!!.saved_money)
        assertNull(
            BillsRepository(fixture.db)
                .get(LOCAL_MEMBER_ID, "save-item-${item.id}"),
        )
    }

    @Test
    fun addSaveItemCreatesTransferBillAndMovesBothBalances() {
        val fixture = setup()
        val plan = fixture.repo.saveSavePlan("旅行", 10000, WISH_TYPE + 1)!!
        val item = fixture.repo.addSaveItem(
            planId = plan.id,
            cents = 1500,
            fromAssetId = fixture.fromId,
            toAssetId = fixture.toId,
        )
        assertNotNull(item)
        assertEquals(98500L, fixture.balance(fixture.fromId))
        assertEquals(21500L, fixture.balance(fixture.toId))
        val bill = BillsRepository(fixture.db).get(LOCAL_MEMBER_ID, "save-item-${item.id}")
        assertNotNull(bill)
        assertEquals(3L, bill.type)
        assertEquals(1500L, bill.money)
        assertEquals(fixture.fromId, bill.from_assets_id)
        assertEquals(fixture.toId, bill.to_assets_id)
        assertEquals("存入：${plan.name}", bill.desc)
    }

    @Test
    fun addSaveItemUsesProvidedDayAndRemark() {
        val fixture = setup()
        val plan = fixture.repo.saveSavePlan("旅行", 10000, WISH_TYPE + 1)!!
        val item = fixture.repo.addSaveItem(
            planId = plan.id,
            cents = 100,
            remark = "奖金",
            fromAssetId = fixture.fromId,
            toAssetId = fixture.toId,
            day = 20261218L,
        )!!
        val bill = BillsRepository(fixture.db).get(LOCAL_MEMBER_ID, "save-item-${item.id}")!!
        assertEquals(20261218L, bill.day)
        assertEquals("存入：${plan.name}（奖金）", bill.desc)
    }

    @Test
    fun addSaveItemWithSameAssetDoesNotCreateBill() {
        val fixture = setup()
        val plan = fixture.repo.saveSavePlan("旅行", 10000, WISH_TYPE + 1)!!
        val item = fixture.repo.addSaveItem(
            planId = plan.id,
            cents = 1000,
            fromAssetId = fixture.fromId,
            toAssetId = fixture.fromId,
        )!!
        assertEquals(100000L, fixture.balance(fixture.fromId))
        assertNull(BillsRepository(fixture.db).get(LOCAL_MEMBER_ID, "save-item-${item.id}"))
    }

    @Test
    fun addSaveItemWithMissingPlanReturnsNull() {
        val fixture = setup()
        assertNull(fixture.repo.addSaveItem("missing", 1000))
        assertEquals(0L, dbPendingBills(fixture.db))
    }

    private fun dbPendingBills(db: MeowDatabase): Long =
        db.billQueries.selectAll().executeAsList().size.toLong()

    @Test
    fun cancelSaveItemRemovesBillAndRestoresBalances() {
        val fixture = setup()
        val plan = fixture.repo.saveSavePlan("旅行", 10000, WISH_TYPE + 1)!!
        val item = fixture.repo.addSaveItem(
            planId = plan.id,
            cents = 1500,
            fromAssetId = fixture.fromId,
            toAssetId = fixture.toId,
        )!!
        assertEquals(true, fixture.repo.cancelSaveItem(plan.id, item.id))
        assertEquals(100000L, fixture.balance(fixture.fromId))
        assertEquals(20000L, fixture.balance(fixture.toId))
        assertEquals(0L, fixture.repo.savePlan(plan.id)!!.saved_money)
        assertNull(BillsRepository(fixture.db).get(LOCAL_MEMBER_ID, "save-item-${item.id}"))
        assertNull(fixture.repo.saveItems(plan.id).firstOrNull { it.id == item.id })
    }

    @Test
    fun cancelSaveItemNeverMakesSavedMoneyNegative() {
        val fixture = setup()
        val plan = fixture.repo.saveSavePlan("旅行", 10000, WISH_TYPE + 1)!!
        val item = fixture.repo.addSaveItem(plan.id, 500)
        assertNotNull(item)
        fixture.db.planQueries.upsertSavePlan(plan.copy(saved_money = 100L))
        assertEquals(true, fixture.repo.cancelSaveItem(plan.id, item.id))
        assertEquals(0L, fixture.repo.savePlan(plan.id)!!.saved_money)
    }

    @Test
    fun updateSaveItemRemarkPersists() {
        val fixture = setup()
        val plan = fixture.repo.saveSavePlan("旅行", 10000, WISH_TYPE + 1)!!
        val item = fixture.repo.addSaveItem(plan.id, 1000, "旧备注")!!
        assertEquals(true, fixture.repo.updateSaveItemRemark(plan.id, item.id, "新备注"))
        assertEquals("新备注", fixture.repo.saveItems(plan.id).single { it.id == item.id }.remark)
        assertEquals(false, fixture.repo.updateSaveItemRemark(plan.id, "missing", "无"))
    }

    @Test
    fun addSaveItemUsesRequestedNumWhenFree() {
        val fixture = setup()
        val plan = fixture.repo.saveSavePlan("365天", 6679500, PLAN_TYPE_DAY365)!!
        val item = fixture.repo.addSaveItem(plan.id, 100, num = 7)!!
        assertEquals(7L, item.num)
        assertEquals(7L, fixture.repo.saveItems(plan.id).single { it.id == item.id }.num)
    }

    @Test
    fun addSaveItemFallsBackToNextNumWhenRequestedNumOccupied() {
        val fixture = setup()
        val plan = fixture.repo.saveSavePlan("365天", 6679500, PLAN_TYPE_DAY365)!!
        val first = fixture.repo.addSaveItem(plan.id, 100, num = 3)!!
        val second = fixture.repo.addSaveItem(plan.id, 200, num = 3)!!
        assertEquals(3L, first.num)
        // 3 已占用，nextSaveNum({3}) 取最小缺失正整数 1，空洞优先于末尾追加。
        assertEquals(1L, second.num)
        assertEquals(setOf(1L, 3L), fixture.repo.saveItems(plan.id).map { it.num }.toSet())
    }
}
