package com.meow.ledger.shared.manage

import com.meow.ledger.shared.db.Installment_item
import com.meow.ledger.shared.db.Installment_plan
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.db.Save_plan
import com.meow.ledger.shared.db.Save_plan_item
import kotlin.random.Random

/** 分期未结清 / 已还清。 */
const val INSTALLMENT_ACTIVE = 1L
const val INSTALLMENT_PAID_OFF = 2L

/** 存钱计划进行中。 */
const val SAVE_PLAN_ACTIVE = 1L

/** 计划已达成。 */
const val SAVE_PLAN_DONE = 2L

/** 愿望清单：type_id = 0 的存钱计划。 */
const val WISH_TYPE = 0L

/** 存钱类型，对应 React 的 plan_type 表。 */
data class PlanType(val id: Long, val name: String)

val PLAN_TYPES = listOf(
    PlanType(1, "目标存钱"),
    PlanType(2, "定期存款"),
    PlanType(3, "自由存钱"),
)

/** 存钱封面，对应 React 的 plan_cover 表。 */
val PLAN_ICONS = listOf("wallet", "star", "heart", "coin", "book", "note")

/** 分期与存钱计划。本地没有网络，行为对齐 React 版的 mock。 */
class PlanRepository(private val db: MeowDatabase) {

    fun installments(): List<Installment_plan> = db.planQueries.selectAll().executeAsList()

    fun installment(id: String): Installment_plan? = db.planQueries.selectPlan(id).executeAsOneOrNull()

    fun installmentItems(planId: String): List<Installment_item> =
        db.planQueries.selectInstallmentItems(planId).executeAsList()

    /** 新建一笔分期，并按期数平分生成每一期。 */
    fun createInstallment(
        name: String,
        money: Long,
        count: Int = 12,
        interest: Long = 0,
        deductionAssetId: Long = DEFAULT_ASSET_ID,
        interestType: Long = 0,
        remainderProcessType: Long = 0,
        bookId: Long = DEFAULT_BOOK_ID,
        memberCateId: Long = 9,
        desc: String = "",
        tagIds: String = "",
        startDate: Long = 0,
        notInBudget: Boolean = false,
    ): Installment_plan {
        val now = currentTimeMillis()
        val periods = count.coerceIn(1, 360)
        val interestWay = interestType.coerceIn(0L, 2L)
        val remainderWay = remainderProcessType.coerceIn(0L, 6L)
        val planStart = if (startDate > 0) startDate else now
        val row = Installment_plan(
            id = newId("i"),
            member_id = LOCAL_MEMBER_ID,
            name = name.ifBlank { "消费分期" },
            deduction_asset_id = deductionAssetId,
            start_date = planStart,
            money = money,
            total_count = periods.toLong(),
            executed_count = 0,
            interest = interest,
            interest_type = interestWay,
            remainder_process_type = remainderWay,
            remaining_money = money,
            remaining_interest = interest,
            next_execute_date = planStart,
            book_id = bookId,
            member_cate_id = memberCateId,
            not_in_budget = if (notInBudget) 1 else 0,
            desc = desc.trim(),
            images = "",
            tag_ids = tagIds.trim(),
            status = INSTALLMENT_ACTIVE,
            create_time = now,
            update_time = now,
        )
        db.planQueries.upsert(row)
        val perPeriod = money / periods
        val remainder = money - perPeriod * periods
        val extra = when (remainderWay) {
            1L, 3L, 5L -> 0
            2L, 4L, 6L -> periods - 1
            else -> -1
        }
        if (interestWay == 1L) {
            var left = interest
            repeat(periods) { index ->
                val share = if (index == 0) left else 0
                left -= share
                db.planQueries.upsertInstallmentItem(
                    Installment_item(
                        id = "${row.id}_${index + 1}",
                        plan_id = row.id,
                        num = (index + 1).toLong(),
                        money = perPeriod + if (index == extra) remainder else 0,
                        interest = share,
                        status = 0,
                        execute_date = 0,
                    ),
                )
            }
            return row
        }
        val interestIndex = if (interestWay == 2L) periods - 1 else -1
        val baseInterest = if (interestWay == 0L) interest / periods else 0
        val interestRemainder = if (interestWay == 0L) interest - baseInterest * periods else 0
        repeat(periods) { index ->
            db.planQueries.upsertInstallmentItem(
                Installment_item(
                    id = "${row.id}_${index + 1}",
                    plan_id = row.id,
                    num = (index + 1).toLong(),
                    money = perPeriod + if (index == extra) remainder else 0,
                    interest = if (index == interestIndex) interest else baseInterest + if (index == periods - 1) interestRemainder else 0,
                    status = 0,
                    execute_date = 0,
                ),
            )
        }
        return row
    }

    /** 还清：状态改为已结清，剩余金额与利息归零。 */
    fun payOff(id: String): Installment_plan? {
        val old = installment(id) ?: return null
        val row = old.copy(
            status = INSTALLMENT_PAID_OFF,
            remaining_money = 0,
            remaining_interest = 0,
            executed_count = old.total_count,
            update_time = currentTimeMillis(),
        )
        db.planQueries.upsert(row)
        // 借据联动结清：扣款资产是借款类账户时，写一笔结清账单让余额归零并留下流水。
        if (old.deduction_asset_id > 0L) {
            db.assetQueries.selectOne(old.deduction_asset_id).executeAsOneOrNull()?.let { asset ->
                if (classOf(asset) == ASSET_CLASS_LOAN && asset.balance_cents != 0L) {
                    val money = kotlin.math.abs(asset.balance_cents)
                    val bill = if (asset.balance_cents > 0) {
                        clearingBill(old.id, money, 14L, from = asset.id, to = 0L, desc = "结清：${asset.name}")
                    } else {
                        clearingBill(old.id, money, 15L, from = 0L, to = asset.id, desc = "结清：${asset.name}")
                    }
                    com.meow.ledger.shared.bills.BillsRepository(db).saveWithBalance(bill)
                }
            }
        }
        return row
    }

    /** 结清借条账户的账单：正余额收回（type 14），负余额还清（type 15）。 */
    private fun clearingBill(
        planId: String,
        money: Long,
        type: Long,
        from: Long,
        to: Long,
        desc: String,
    ): com.meow.ledger.shared.db.Bill {
        val now = currentTimeMillis()
        return com.meow.ledger.shared.db.Bill(
            member_id = LOCAL_MEMBER_ID,
            client_id = "payoff-$planId-${Random.nextLong()}",
            money = money,
            refund_money = 0,
            type = type,
            exchange = 0,
            book_id = DEFAULT_BOOK_ID,
            member_cate_id = 0,
            currency = "CNY",
            day = com.meow.ledger.shared.stats.todayAsDay(),
            desc = desc,
            not_in_budget = 0,
            images = "",
            update_date = now,
            create_date = now,
            status = 0,
            to_assets_id = to,
            from_assets_id = from,
            interest = 0,
            interest_reckon_type = 0,
            tag_ids = "",
            source = 0,
            import_id = 0,
            repayment_day = 0,
            local_create_time = now,
            local_update_time = now,
            installment_plan_id = planId,
            installment_num = 0,
            installment_money = 0,
            installment_interest = 0,
        )
    }

    /** 删除分期计划与其每一期。已入账的账单保留。 */
    fun deleteInstallment(id: String) {
        db.planQueries.deleteInstallmentItems(id)
        db.planQueries.deletePlan(id)
    }

    /** 存钱计划（进行中 + 已归档）。愿望清单不算存钱计划。 */
    fun savePlans(): List<Save_plan> = db.planQueries.selectSavePlans().executeAsList().filter { it.type_id != WISH_TYPE }

    fun savePlan(id: String): Save_plan? = db.planQueries.selectSavePlan(id).executeAsOneOrNull()

    fun saveItems(planId: String): List<Save_plan_item> =
        db.planQueries.selectSaveItems(planId).executeAsList()

    /** 新建或修改存钱计划。修改不存在的计划返回 null。 */
    fun saveSavePlan(
        name: String,
        targetMoney: Long,
        typeId: Long = 1,
        icon: String = "wallet",
        id: String = "",
    ): Save_plan? {
        val now = currentTimeMillis()
        val old = if (id.isEmpty()) null else savePlan(id) ?: return null
        val row = Save_plan(
            id = old?.id ?: newId("s"),
            name = name.ifBlank { "存钱计划" },
            icon = icon,
            type_id = typeId,
            target_money = targetMoney,
            saved_money = old?.saved_money ?: 0,
            status = SAVE_PLAN_ACTIVE,
            archived = old?.archived ?: 0,
            desc = old?.desc ?: "",
            create_time = old?.create_time ?: now,
            update_time = now,
        )
        db.planQueries.upsertSavePlan(row)
        return row
    }

    /** 归档：不再出现在进行中列表。 */
    fun archiveSavePlan(id: String): Save_plan? {
        val old = savePlan(id) ?: return null
        val row = old.copy(archived = 1, update_time = currentTimeMillis())
        db.planQueries.upsertSavePlan(row)
        return row
    }

    /** 恢复：把归档计划放回进行中列表，不动状态、金额与存入记录。 */
    fun unarchiveSavePlan(id: String): Save_plan? {
        val old = savePlan(id) ?: return null
        val row = old.copy(archived = 0, update_time = currentTimeMillis())
        db.planQueries.upsertSavePlan(row)
        return row
    }

    fun deleteSavePlan(id: String) {
        db.planQueries.deleteSaveItemsOf(id)
        db.planQueries.deleteSavePlan(id)
    }

    /** 记一笔存入，并把金额累加到计划的已存金额。 */
    fun addSaveItem(planId: String, money: Long, remark: String = ""): Save_plan_item? {
        val plan = savePlan(planId) ?: return null
        val now = currentTimeMillis()
        val next = (saveItems(planId).maxOfOrNull { it.num } ?: 0L) + 1
        val item = Save_plan_item(
            id = newId("si"),
            plan_id = planId,
            num = next,
            money = money,
            status = 1,
            remark = remark,
            create_time = now,
            update_time = now,
        )
        db.planQueries.upsertSaveItem(item)
        db.planQueries.upsertSavePlan(plan.copy(saved_money = plan.saved_money + money, update_time = now))
        return item
    }

    /** 愿望清单：许愿-攒钱-达成。 */
    fun wishes(): List<Save_plan> = db.planQueries.selectSavePlans().executeAsList().filter { it.type_id == WISH_TYPE }

    /** 新增愿望。目标金额是分。 */
    fun addWish(name: String, targetMoney: Long): Save_plan =
        saveSavePlan(name = name.ifBlank { "未命名愿望" }, targetMoney = targetMoney, typeId = WISH_TYPE, icon = "star")
            ?: error("unreachable: saveSavePlan 新建分支不返回 null")

    /** 标记达成。计划不存在返回 null。 */
    fun grantSavePlan(id: String): Save_plan? {
        val old = savePlan(id) ?: return null
        val row = old.copy(status = SAVE_PLAN_DONE, update_time = currentTimeMillis())
        db.planQueries.upsertSavePlan(row)
        return row
    }

    private fun newId(prefix: String): String = "$prefix${currentTimeMillis()}${Random.nextInt(1000, 9999)}"
}

private fun currentTimeMillis(): Long = System.currentTimeMillis()
