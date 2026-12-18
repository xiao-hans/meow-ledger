package com.meow.ledger.shared.manage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.db.Sync_queue
import com.meow.ledger.shared.network.EndpointRequest
import com.meow.ledger.shared.network.Envelope
import com.meow.ledger.shared.network.JsonEnvelope
import com.meow.ledger.shared.network.MeowApi
import com.meow.ledger.shared.network.SyncEngine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlansSyncEnqueueTest {
    private data class Fixture(val repo: PlanRepository, val db: MeowDatabase)

    private fun setup(withSync: Boolean = true): Fixture {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        val sync = if (withSync) SyncEngine(db, api = object : MeowApi {
            override suspend fun call(request: EndpointRequest): JsonEnvelope = Envelope(data = JsonNull)
        }) else null
        return Fixture(PlanRepository(db, sync), db)
    }

    private fun MeowDatabase.pending(): List<Sync_queue> =
        s2Queries.selectPendingSync(System.currentTimeMillis(), 200L).executeAsList()

    private fun String.payload(): JsonObject = Json.parseToJsonElement(this).jsonObject

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    private fun Sync_queue.payloadObject(): JsonObject = payload.payload()

    @Test
    fun noSyncLeavesQueueEmpty() {
        val fixture = setup(withSync = false)
        fixture.repo.saveSavePlan("旅行", 10000)
        assertEquals(0, fixture.db.pending().size)
    }

    @Test
    fun createSavePlanEnqueuesYuanAmountAndClientId() {
        val fixture = setup()
        val start = dayToMillis(20260101)
        val end = dayToMillis(20261231)
        val plan = fixture.repo.createSavePlan(
            SavePlanDraft(
                name = "旅行", icon = "star", planType = PLAN_TYPE_FIXED,
                planCycle = PLAN_CYCLE_MONTH, cycleMoneyCents = 12345,
                planMoneyCents = 123450, startDate = start, endDate = end,
                periods = 10, desc = "攒钱",
            )
        )
        val row = fixture.db.pending().single()
        assertEquals("SavePlan/CreateSavePlan", row.path)
        assertEquals("POST", row.method)
        assertEquals("save-plan-${plan.id}", row.client_id)
        val payload = row.payloadObject()
        assertEquals(
            setOf(
                "memberId", "name", "planType", "planMoney", "cycleMoney",
                "planCycle", "icon", "currency", "startDate", "endDate",
            ),
            payload.keys,
        )
        assertEquals("0", payload.text("memberId"))
        assertEquals("旅行", payload.text("name"))
        assertEquals("2", payload.text("planType"))
        assertEquals("1234.5", payload.text("planMoney"))
        assertEquals("123.45", payload.text("cycleMoney"))
        assertEquals("2", payload.text("planCycle"))
        assertEquals("star", payload.text("icon"))
        assertEquals("CNY", payload.text("currency"))
        assertEquals("2026-01-01 00:00:00", payload.text("startDate"))
        assertEquals("2026-12-31 00:00:00", payload.text("endDate"))
    }

    @Test
    fun updateSavePlanEnqueuesUpdatePath() {
        val fixture = setup()
        val plan = fixture.repo.saveSavePlan("旅行", 10000)!!
        fixture.repo.saveSavePlan("旅行新版", 20000, icon = "heart", id = plan.id)
        val row = fixture.db.pending().last()
        assertEquals("SavePlan/UpdateSavePlan", row.path)
        val payload = row.payloadObject()
        assertEquals(setOf("planId", "name", "icon"), payload.keys)
        assertEquals(plan.id, payload.text("planId"))
        assertEquals("旅行新版", payload.text("name"))
        assertEquals("heart", payload.text("icon"))
    }

    @Test
    fun grantSavePlanKeepsPlanActive() {
        val fixture = setup()
        val plan = fixture.repo.saveSavePlan("旅行", 10000)!!
        fixture.repo.grantSavePlan(plan.id)
        val row = fixture.db.pending().last()
        assertEquals("SavePlan/UpdateSavePlanStatus", row.path)
        assertEquals(plan.id, row.payloadObject().text("planId"))
        assertTrue("id" !in row.payloadObject())
        assertEquals("1", row.payloadObject().text("status"))
    }

    @Test
    fun addSaveItemEnqueuesExactlyTheEightSampleFields() {
        val fixture = setup()
        val plan = fixture.repo.saveSavePlan("旅行", 10000)!!
        val item = fixture.repo.addSaveItem(plan.id, 1500, "工资", fromAssetId = 7, toAssetId = 9)!!
        val row = fixture.db.pending().last { it.path == "SavePlan/CreateSavePlanItem" }
        assertEquals("save-item-${item.id}", row.client_id)
        val payload = row.payloadObject()
        assertEquals(
            setOf(
                "planId", "saveMoney", "memberId", "num",
                "fromFundAccountId", "toFundAccountId", "desc", "saveDate",
            ),
            payload.keys,
        )
        assertEquals(plan.id, payload.text("planId"))
        assertEquals("15", payload.text("saveMoney"))
        assertEquals("0", payload.text("memberId"))
        assertEquals("1", payload.text("num"))
        assertEquals("7", payload.text("fromFundAccountId"))
        assertEquals("9", payload.text("toFundAccountId"))
        assertEquals("工资", payload.text("desc"))
        assertTrue(payload.text("saveDate").matches(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}")))
    }

    @Test
    fun archiveSavePlanEnqueuesStatusTwo() {
        val fixture = setup()
        val plan = fixture.repo.saveSavePlan("旅行", 10000)!!
        fixture.repo.archiveSavePlan(plan.id)
        val row = fixture.db.pending().last()
        assertEquals("SavePlan/UpdateSavePlanStatus", row.path)
        assertEquals("save-plan-${plan.id}", row.client_id)
        val payload = row.payloadObject()
        assertEquals(setOf("planId", "status"), payload.keys)
        assertEquals(plan.id, payload.text("planId"))
        assertEquals("2", payload.text("status"))
    }

    @Test
    fun unarchiveSavePlanEnqueuesStatusOne() {
        val fixture = setup()
        val plan = fixture.repo.saveSavePlan("旅行", 10000)!!
        fixture.repo.archiveSavePlan(plan.id)
        fixture.repo.unarchiveSavePlan(plan.id)
        val rows = fixture.db.pending().filter { it.path == "SavePlan/UpdateSavePlanStatus" }
        assertEquals(2, rows.size)
        val payload = rows.last().payloadObject()
        assertEquals(setOf("planId", "status"), payload.keys)
        assertEquals(plan.id, payload.text("planId"))
        assertEquals("1", payload.text("status"))
    }

    @Test
    fun deleteSavePlanEnqueuesStatusZeroAndRemovesLocalRows() {
        val fixture = setup()
        val plan = fixture.repo.saveSavePlan("旅行", 10000)!!
        fixture.repo.addSaveItem(plan.id, 1500)
        fixture.repo.deleteSavePlan(plan.id)
        assertEquals(null, fixture.repo.savePlan(plan.id))
        assertTrue(fixture.repo.saveItems(plan.id).isEmpty())
        val rows = fixture.db.pending().filter { it.path == "SavePlan/UpdateSavePlanStatus" }
        assertEquals(1, rows.size)
        val payload = rows.single().payloadObject()
        assertEquals(setOf("planId", "status"), payload.keys)
        assertEquals(plan.id, payload.text("planId"))
        assertEquals("0", payload.text("status"))
    }

    @Test
    fun updateSaveItemRemarkEnqueuesUpdate() {
        val fixture = setup()
        val plan = fixture.repo.saveSavePlan("旅行", 10000)!!
        val item = fixture.repo.addSaveItem(plan.id, 1500)!!
        fixture.repo.updateSaveItemRemark(plan.id, item.id, "奖金")
        val row = fixture.db.pending().last()
        assertEquals("SavePlan/UpdateSavePlanItem", row.path)
        val payload = row.payloadObject()
        assertEquals(setOf("planItemId", "desc"), payload.keys)
        assertEquals(item.id, payload.text("planItemId"))
        assertEquals("奖金", payload.text("desc"))
    }

    @Test
    fun cancelSaveItemEnqueuesVoidStatus() {
        val fixture = setup()
        val plan = fixture.repo.saveSavePlan("旅行", 10000)!!
        val item = fixture.repo.addSaveItem(plan.id, 1500)!!
        fixture.repo.cancelSaveItem(plan.id, item.id)
        val row = fixture.db.pending().last()
        assertEquals("SavePlan/UpdateSavePlanItemStatus", row.path)
        val payload = row.payloadObject()
        assertEquals(setOf("planItemId"), payload.keys)
        assertEquals(item.id, payload.text("planItemId"))
    }

    @Test
    fun createInstallmentEnqueuesFullBodyWithStringValues() {
        val fixture = setup()
        val plan = fixture.repo.createInstallment(
            name = "手机",
            money = 10000,
            count = 3,
            interest = 31,
            deductionAssetId = 7,
            interestType = 0,
            remainderProcessType = 5,
            bookId = 4,
            memberCateId = 9,
            desc = "分期",
            notInBudget = true,
            startDate = dayToMillis(20300101),
            generateExecutedBill = true,
        )
        val row = fixture.db.pending().single()
        assertEquals("ConsumptionInstallment/Create", row.path)
        assertEquals("POST", row.method)
        assertEquals("installment-${plan.id}", row.client_id)
        val payload = row.payloadObject()
        assertEquals("4", payload.text("billBookId"))
        assertEquals("CNY", payload.text("currency"))
        assertEquals("7", payload.text("deductionAccountId"))
        assertEquals("分期", payload.text("desc"))
        assertEquals("0", payload.text("executedCount"))
        assertEquals("0.31", payload.text("interest"))
        assertEquals("0", payload.text("interestType"))
        assertEquals("true", payload.text("isGenerateExecutedBill"))
        assertEquals("2030-01-01 00:00:00", payload.text("startDate"))
        assertEquals("9", payload.text("memberCateId"))
        assertEquals("100", payload.text("money"))
        assertEquals("手机", payload.text("name"))
        assertEquals("true", payload.text("notInBudget"))
        assertEquals("5", payload.text("remainderProcessType"))
        assertEquals("3", payload.text("totalCount"))
        val items = payload.getValue("items").jsonArray.map { it.jsonObject }
        assertEquals(listOf("1", "2", "3"), items.map { it.text("num") })
        assertEquals(listOf("33.34", "33.33", "33.33"), items.map { it.text("money") })
        assertEquals(listOf("0.31", "0", "0"), items.map { it.text("interest") })
        assertTrue(items.all { it.text("isExecuted") == "false" && it.text("executedDate") == "" })
        assertTrue(payload.getValue("images").jsonArray.isEmpty())
        payload.filterKeys { it != "items" && it != "images" }.forEach { (_, value) ->
            assertTrue(value is kotlinx.serialization.json.JsonPrimitive)
        }
    }

    @Test
    fun payOffEnqueuesMisspelledFormFundAccountId() {
        val fixture = setup()
        val plan = fixture.repo.createInstallment("手机", 10000, count = 3, interest = 31, deductionAssetId = 7, startDate = dayToMillis(20300101))
        fixture.repo.payOff(plan.id)
        val row = fixture.db.pending().last()
        assertEquals("ConsumptionInstallment/PayOff", row.path)
        assertEquals("settle-${plan.id}", row.client_id)
        val payload = row.payloadObject()
        assertEquals(plan.id, payload.text("planId"))
        assertEquals("7", payload.text("formFundAccountId"))
        assertEquals("0.31", payload.text("remainingInterest"))
        assertEquals("", payload.text("desc"))
    }

    @Test
    fun deleteInstallmentEnqueuesDeletePath() {
        val fixture = setup()
        val plan = fixture.repo.createInstallment("手机", 10000, count = 3)
        fixture.repo.deleteInstallment(plan.id)
        val row = fixture.db.pending().last()
        assertEquals("ConsumptionInstallment/Delete", row.path)
        val payload = row.payloadObject()
        assertEquals(plan.id, payload.text("planId"))
        assertEquals("true", payload.text("isSaveBill"))
    }

    @Test
    fun archivedSavePlansReturnsArchivedOnly() {
        val fixture = setup()
        val active = fixture.repo.saveSavePlan("进行中", 10000)!!
        val archived = fixture.repo.saveSavePlan("已归档", 20000)!!
        fixture.repo.archiveSavePlan(archived.id)
        assertEquals(listOf(active.id), fixture.repo.savePlans().map { it.id })
        assertEquals(listOf(archived.id), fixture.repo.archivedSavePlans().map { it.id })
        fixture.repo.unarchiveSavePlan(archived.id)
        assertTrue(active.id in fixture.repo.savePlans().map { it.id })
        assertTrue(archived.id in fixture.repo.savePlans().map { it.id })
        assertTrue(fixture.repo.archivedSavePlans().isEmpty())
    }

    @Test
    fun payOffMarksEveryPeriodExecutedWithExecuteDate() {
        val fixture = setup()
        val plan = fixture.repo.createInstallment("手机", 100, count = 6, startDate = dayToMillis(20300101))
        assertTrue(fixture.repo.installmentItems(plan.id).all { it.execute_date > 0L && it.status == 0L })
        fixture.repo.payOff(plan.id)
        val items = fixture.repo.installmentItems(plan.id)
        assertEquals(6, items.size)
        assertTrue(items.all { it.status == 2L && it.execute_date > 0L })
        assertEquals(6L, fixture.repo.installment(plan.id)!!.executed_count)
    }

    @Test
    fun payOffKeepsExecuteDateOfAlreadySettledPeriods() {
        val fixture = setup()
        val plan = fixture.repo.createInstallment("手机", 100, count = 6, startDate = dayToMillis(20300101))
        val items = fixture.repo.installmentItems(plan.id)
        // 模拟历史数据：一期已结清且带旧执行日，另一期已结清但执行日为 0。
        fixture.db.planQueries.upsertInstallmentItem(items[0].copy(status = 1L, execute_date = 123L))
        fixture.db.planQueries.upsertInstallmentItem(items[1].copy(status = 1L, execute_date = 0L))
        fixture.repo.payOff(plan.id)
        val after = fixture.repo.installmentItems(plan.id)
        assertEquals(123L, after[0].execute_date)
        assertEquals(0L, after[1].execute_date)
        assertTrue(after.drop(2).all { it.status == 2L && it.execute_date > 0L })
    }

    private fun billOf(planId: String, clientId: String) = com.meow.ledger.shared.db.Bill(
        member_id = 0, client_id = clientId, money = 3000, refund_money = 0,
        type = 1, exchange = 0, book_id = 1, member_cate_id = 1, currency = "CNY",
        day = 20261217, desc = "分期", not_in_budget = 0, images = "", update_date = 0,
        create_date = 0, status = 0, to_assets_id = 0, from_assets_id = 0,
        interest = 0, interest_reckon_type = 0, tag_ids = "", source = 0,
        import_id = 0, repayment_day = 0, local_create_time = 0, local_update_time = 0,
        installment_plan_id = planId, installment_num = 1, installment_money = 3000,
        installment_interest = 0,
    )

    @Test
    fun deletePlanKeepsBillsAndReportsSaveBillTrue() {
        val fixture = setup()
        val plan = fixture.repo.createInstallment("手机", 10000, count = 3)
        fixture.db.billQueries.upsert(billOf(plan.id, "keep-bill"))
        fixture.repo.deleteInstallment(plan.id)
        val row = fixture.db.pending().last { it.path == "ConsumptionInstallment/Delete" }
        assertEquals("true", row.payloadObject().text("isSaveBill"))
        assertTrue(fixture.db.billQueries.selectOne(0, "keep-bill").executeAsOneOrNull() != null)
        assertTrue(fixture.repo.installmentBills(plan.id).isEmpty())
    }

    @Test
    fun deletePlanWithBillsRemovesThemAndReportsSaveBillFalse() {
        val fixture = setup()
        val plan = fixture.repo.createInstallment("手机", 10000, count = 3)
        fixture.db.billQueries.upsert(billOf(plan.id, "drop-bill"))
        fixture.repo.deleteInstallment(plan.id, deleteBills = true)
        val row = fixture.db.pending().last { it.path == "ConsumptionInstallment/Delete" }
        assertEquals("false", row.payloadObject().text("isSaveBill"))
        assertTrue(fixture.db.billQueries.selectOne(0, "drop-bill").executeAsOneOrNull() == null)
    }

    /** 样本 SavePlan/UpdateSavePlanStatus 发 planId + status，不是 id。 */
    @Test
    fun grantSavePlanEnqueuesPlanIdAndStatus() {
        val fixture = setup()
        val plan = fixture.repo.addWish("旅行", 10000)
        fixture.repo.grantSavePlan(plan.id)
        val row = fixture.db.pending().single { it.path == "SavePlan/UpdateSavePlanStatus" }
        val payload = row.payloadObject()
        assertEquals(plan.id, payload.text("planId"))
        assertEquals("1", payload.text("status"))
        assertTrue("id" !in payload)
    }

    /** 存钱存入生成的转账账单 source=4（存钱账单），不是手工 0。 */
    @Test
    fun saveItemBillUsesSaveSource() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        val assets = AssetRepository(db)
        assets.ensureDefault()
        val from = assets.save("转出账户", 1, 100000, id = 0)!!
        val to = assets.save("存入账户", 1, 20000, id = 0)!!
        val repo = PlanRepository(db)
        val plan = repo.addWish("旅行", 10000)
        val item = repo.addSaveItem(plan.id, 1500, fromAssetId = from.id, toAssetId = to.id)!!
        val bill = com.meow.ledger.shared.bills.BillsRepository(db)
            .get(LOCAL_MEMBER_ID, "save-item-${item.id}")!!
        assertEquals(4L, bill.source)
    }
}
