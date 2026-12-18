package com.meow.ledger.shared.manage

import com.meow.ledger.shared.auto.billDayOf
import com.meow.ledger.shared.bills.BillsRepository
import com.meow.ledger.shared.bills.SOURCE_INSTALLMENT
import com.meow.ledger.shared.bills.SOURCE_INSTALLMENT_PAID_OFF
import com.meow.ledger.shared.bills.SOURCE_SAVE
import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.bills.billDeletePayload
import com.meow.ledger.shared.bills.billImagesPayload
import com.meow.ledger.shared.bills.TYPE_TRANSFER
import com.meow.ledger.shared.bills.applyAssetDeltas
import com.meow.ledger.shared.bills.centsToYuan
import com.meow.ledger.shared.db.Assets
import com.meow.ledger.shared.db.Bill
import com.meow.ledger.shared.db.Bill_book
import com.meow.ledger.shared.db.Category
import com.meow.ledger.shared.db.Installment_item
import com.meow.ledger.shared.db.Installment_plan
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.db.Save_plan
import com.meow.ledger.shared.db.Save_plan_item
import com.meow.ledger.shared.db.Tag
import com.meow.ledger.shared.network.SyncEngine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.random.Random

/** 分期状态，对齐样本 ConsumptionInstallmentPlan.status。 */
const val INSTALLMENT_ACTIVE = 1L
/** 全部期数到期完成。 */
const val INSTALLMENT_FINISHED = 2L
/** 提前结清。 */
const val INSTALLMENT_PAID_OFF = 3L
/** 终止（保留契约常量，UI 不暴露入口）。 */
const val INSTALLMENT_TERMINATED = 4L

/** 存钱计划进行中。 */
const val SAVE_PLAN_ACTIVE = 1L

/** 计划已达成。 */
const val SAVE_PLAN_DONE = 2L

/** 愿望清单哨兵：样本 SaveMoneyPlan.type = -1。 */
const val WISH_TYPE = -1L

/** 存钱类型，对应 React 的 plan_type 表。 */
data class PlanType(val id: Long, val name: String)

val PLAN_TYPES = listOf(
    PlanType(1, "目标存钱"),
    PlanType(2, "定期存款"),
    PlanType(3, "自由存钱"),
)

/** 存钱封面，对应 React 的 plan_cover 表。 */
val PLAN_ICONS = listOf("wallet", "star", "heart", "coin", "book", "note")

/** 新建存钱计划的表单快照：提交成功后由调用方清空草稿。 */
data class SavePlanDraft(
    val name: String,
    val icon: String,
    val planType: Long,
    val planCycle: Long,
    val cycleMoneyCents: Long,
    val planMoneyCents: Long,
    val startDate: Long,
    val endDate: Long,
    val periods: Long,
    val desc: String,
)

/**
 * 本金余数固定并入第 1 期（样本口径），返回 (首期, 其余每期)。
 * 金额或期数非法时没有可分摊的本金，返回 (0, 0)。
 */
internal fun principalSplit(money: Long, periods: Int): Pair<Long, Long> {
    if (money <= 0 || periods <= 0) return 0L to 0L
    val base = money / periods
    val remainder = money - base * periods
    return (base + remainder) to base
}

/**
 * 利息分摊：对齐样本 `CreateInstallmentPlanActivity.b1(...)` 的 6 种余数处理：
 * - way 0/1：按分截断，余数首期；way 2：按分截断，余数末期；
 * - way 3/4：按分四舍五入，余数首期/末期；
 * - way 5/6：先按元向下取整，余数首期/末期；way 0/1/2 与 5/6 不是同一口径。
 * `interestType` 1/2 是全首期/全末期并忽略 way。返回值合计恒等于 interest。
 * 有意偏离：样本四舍五入在利息极小时会算出负的一期，这里回退到按分截断以避免负利息。
 */
internal fun interestSplit(
    interest: Long,
    periods: Int,
    interestType: Long,
    remainderProcessType: Long,
): LongArray {
    if (periods <= 0) return longArrayOf()
    val result = LongArray(periods)
    if (interest <= 0) return result
    when (interestType.coerceIn(0L, 2L)) {
        1L -> result[0] = interest
        2L -> result[periods - 1] = interest
        else -> {
            val way = remainderProcessType.coerceIn(0L, 6L)
            val base = when (way) {
                3L, 4L -> {
                    val rounded = ((interest.toDouble() / periods) + 0.5).toLong()
                    // 样本允许落点那期小于其余期（101 分 3 期 → 33/34/34）；
                    // 只有落点那期会被算成负数时才回退到截断。
                    if (rounded * (periods - 1) > interest) interest / periods else rounded
                }
                5L, 6L -> ((interest.toDouble() / 100.0 / periods).let { kotlin.math.floor(it) } * 100.0).toLong()
                else -> interest / periods
            }
            val lastIndex = if (way == 2L || way == 4L || way == 6L) periods - 1 else 0
            for (index in result.indices) result[index] = base
            result[lastIndex] += interest - base * periods
        }
    }
    return result
}

/** 分期与存钱计划。本地写入先落库，再按可选 `sync` 入队；云端不可达不阻塞记账。 */
class PlanRepository(private val db: MeowDatabase, private val sync: SyncEngine? = null) {

    fun installments(): List<Installment_plan> = db.planQueries.selectAll().executeAsList()

    fun installment(id: String): Installment_plan? = db.planQueries.selectPlan(id).executeAsOneOrNull()

    fun installmentItems(planId: String): List<Installment_item> =
        db.planQueries.selectInstallmentItems(planId).executeAsList()

    /** 可选的扣款账户。UI 用它填「扣款账户」选择器，不直接碰数据库。 */
    fun assets(): List<Assets> = AssetRepository(db).visible()

    /** 可选的账本。 */
    fun books(): List<Bill_book> = BookRepository(db).books()

    /** 可选的分类。`bookId = 0` 表示全部账本。 */
    fun categories(type: Long = 1L, bookId: Long = 0L): List<Category> =
        CatalogRepository(db).categories(type, bookId)

    /** 可选的标签。 */
    fun tags(bookId: Long = DEFAULT_BOOK_ID): List<Tag> = TagRepository(db).list(bookId)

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
        /** 样本的「同时生成已执行账单」勾选值，真实透传，不再固定 false。 */
        generateExecutedBill: Boolean = false,
    ): Installment_plan {
        val now = currentTimeMillis()
        val periods = count.coerceIn(1, 360)
        val interestWay = interestType.coerceIn(0L, 2L)
        val remainderWay = remainderProcessType.coerceIn(0L, 6L)
        val planStart = if (startDate > 0) startDate else now
        val (firstPrincipal, basePrincipal) = principalSplit(money, periods)
        val interests = interestSplit(interest, periods, interestWay, remainderWay)
        val schedule = installmentSchedule(planStart, periods.toLong())
        // 建单时每一期都记为未还：到期账单只能由 generateDueInstallments 出账，
        // 不再把到期期数静默标成已还（旧行为会首期不出账却计入已执行）。
        val items = List(periods) { index ->
            val execute = schedule[index]
            Installment_item(
                id = "${newId("i")}_${index + 1}",
                plan_id = "",
                num = (index + 1).toLong(),
                money = if (index == 0) firstPrincipal else basePrincipal,
                interest = interests[index],
                status = 0L,
                execute_date = execute,
            )
        }
        val doneCount = 0L
        val remainingMoney = money
        val remainingInterest = interest
        val nextExecute = items.firstOrNull { it.execute_date > 0L }?.execute_date ?: 0L
        val row = Installment_plan(
            id = newId("i"),
            member_id = LOCAL_MEMBER_ID,
            name = name.ifBlank { "消费分期" },
            deduction_asset_id = deductionAssetId,
            start_date = planStart,
            money = money,
            total_count = periods.toLong(),
            executed_count = doneCount,
            interest = interest,
            interest_type = interestWay,
            remainder_process_type = remainderWay,
            remaining_money = remainingMoney,
            remaining_interest = remainingInterest,
            next_execute_date = nextExecute,
            book_id = bookId,
            member_cate_id = memberCateId,
            not_in_budget = if (notInBudget) 1 else 0,
            desc = desc.trim(),
            images = "",
            tag_ids = tagIds.trim(),
            status = if (doneCount == periods.toLong()) INSTALLMENT_FINISHED else INSTALLMENT_ACTIVE,
            create_time = now,
            update_time = now,
        )
        val storedItems = items.map { it.copy(plan_id = row.id) }
        db.transaction {
            db.planQueries.upsert(row)
            storedItems.forEach { db.planQueries.upsertInstallmentItem(it) }
        }
        enqueueCreateInstallment(row, storedItems, generateExecutedBill)
        // 勾选「同时生成已执行账单」时把到期期数真正出账，不再只改期状态。
        if (generateExecutedBill) generateDueInstallments(nowMillis = now, planId = row.id)
        return installment(row.id) ?: row
    }

    /**
     * 补齐已到期的分期账单：每月一期，到期日 <= [nowMillis] 当日就出一张支出账单。
     * client_id 固定为 inst-<planId>-<num>，重复调用不会重复出账；只处理进行中的计划。
     * 返回本次新生成的账单条数。
     */
    fun generateDueInstallments(
        nowMillis: Long = currentTimeMillis(),
        /** 只补这一个计划的到期账单；空串表示全部进行中计划。 */
        planId: String = "",
    ): Int {
        var created = 0
        installments()
            .filter { it.status == INSTALLMENT_ACTIVE && (planId.isEmpty() || it.id == planId) }
            .forEach { seed ->
            while (true) {
                val plan = installment(seed.id) ?: break
                if (plan.status != INSTALLMENT_ACTIVE) break
                val item = installmentItems(plan.id).firstOrNull {
                    it.status == 0L && it.execute_date > 0L && it.execute_date <= nowMillis
                } ?: break
                val clientId = "inst-${plan.id}-${item.num}"
                val already = db.billQueries.selectOne(LOCAL_MEMBER_ID, clientId).executeAsOneOrNull()
                    ?: db.billQueries.selectAll().executeAsList().firstOrNull {
                        it.installment_plan_id == plan.id && it.installment_num == item.num
                    }
                if (already != null) {
                    // 历史账单已存在：只补齐期标记，绝不重复出账。
                    db.transaction { db.planQueries.upsertInstallmentItem(item.copy(status = 1L)) }
                    continue
                }
                BillsRepository(db, sync).saveWithBalance(
                    installmentDueBill(plan, item, clientId, nowMillis),
                )
                db.transaction {
                    db.planQueries.upsertInstallmentItem(item.copy(status = 1L))
                    val current = installment(plan.id) ?: error("分期计划刚刚被删除")
                    val executed = current.executed_count + 1L
                    val allDone = executed >= current.total_count
                    val next = installmentItems(plan.id)
                        .filter { it.status == 0L }
                        .minByOrNull { it.execute_date }?.execute_date ?: 0L
                    db.planQueries.upsert(
                        current.copy(
                            executed_count = executed,
                            remaining_money = (current.remaining_money - item.money).coerceAtLeast(0L),
                            remaining_interest = (current.remaining_interest - item.interest).coerceAtLeast(0L),
                            next_execute_date = next,
                            status = if (allDone) INSTALLMENT_FINISHED else current.status,
                            update_time = nowMillis,
                        ),
                    )
                }
                created++
            }
        }
        return created
    }

    /** 到期期账单：支出、source=9，金额/利息与期记录一致，账户余额走统一入口。 */
    private fun installmentDueBill(
        plan: Installment_plan,
        item: Installment_item,
        clientId: String,
        now: Long,
    ): com.meow.ledger.shared.db.Bill = com.meow.ledger.shared.db.Bill(
        member_id = LOCAL_MEMBER_ID,
        client_id = clientId,
        money = item.money,
        refund_money = 0,
        type = TYPE_EXPENSE,
        exchange = 0,
        book_id = plan.book_id,
        member_cate_id = plan.member_cate_id,
        currency = "CNY",
        day = billDayOf(item.execute_date),
        desc = "分期：${plan.name} 第${item.num}期",
        not_in_budget = plan.not_in_budget,
        images = "",
        update_date = now,
        create_date = now,
        status = 0,
        to_assets_id = 0,
        from_assets_id = plan.deduction_asset_id,
        interest = item.interest,
        interest_reckon_type = 0,
        tag_ids = plan.tag_ids,
        source = SOURCE_INSTALLMENT,
        import_id = 0,
        repayment_day = 0,
        local_create_time = now,
        local_update_time = now,
        installment_plan_id = plan.id,
        installment_num = item.num,
        installment_money = item.money,
        installment_interest = item.interest,
    )

    /** 还清：状态改为提前结清，未到期期数标记样本 status=2，剩余金额与利息归零。 */
    fun payOff(
        id: String,
        fromAssetId: Long = 0,
        remainingInterest: Long = -1,
        desc: String = "",
    ): Installment_plan? {
        val old = installment(id) ?: return null
        // -1 表示沿用计划里的剩余利息；0 表示用户把剩余利息抹成 0（提前结清常见）。
        val settleInterest = if (remainingInterest < 0) old.remaining_interest else remainingInterest.coerceAtLeast(0)
        val settleAsset = if (fromAssetId > 0) fromAssetId else old.deduction_asset_id
        val now = currentTimeMillis()
        val row = old.copy(
            status = INSTALLMENT_PAID_OFF,
            remaining_money = 0,
            remaining_interest = 0,
            executed_count = old.total_count,
            update_time = now,
        )
        db.transaction {
            db.planQueries.upsert(row)
            installmentItems(id).forEach { item ->
                // 样本提前还款期 status=2；历史已到期期保留 status=1 与原执行日。
                if (item.status != 1L) db.planQueries.upsertInstallmentItem(item.copy(status = 2L, execute_date = now))
            }
        }
        enqueueWrite(
            path = "ConsumptionInstallment/PayOff",
            payload = buildJsonObject {
                put("planId", JsonPrimitive(id))
                put("formFundAccountId", JsonPrimitive(settleAsset.toString()))
                put("remainingInterest", JsonPrimitive(centsToYuan(settleInterest)))
                put("desc", JsonPrimitive(desc))
            },
            clientId = "settle-$id",
        )
        // 结清流水：换了出账账户（且不是借据类）时，把剩余本金 + 结清利息记成一笔转账，
        // 让账户余额跟着动、账单页看得到这笔钱去哪了。借据类账户另有下面的归零逻辑。
        if (settleAsset > 0L) {
            db.assetQueries.selectOne(settleAsset).executeAsOneOrNull()?.let { asset ->
                if (classOf(asset) == ASSET_CLASS_LOAN) {
                    if (asset.balance_cents != 0L) {
                        val money = kotlin.math.abs(asset.balance_cents)
                        val bill = if (asset.balance_cents > 0) {
                            clearingBill(old.id, money, 14L, from = asset.id, to = 0L, desc = "结清：${asset.name}")
                        } else {
                            clearingBill(old.id, money, 15L, from = 0L, to = asset.id, desc = "结清：${asset.name}")
                        }
                        BillsRepository(db, sync).saveWithBalance(bill)
                    }
                } else if (settleAsset != old.deduction_asset_id) {
                    val settleMoney = old.remaining_money + settleInterest
                    if (settleMoney > 0L) {
                        BillsRepository(db, sync).saveWithBalance(
                            clearingBill(
                                planId = old.id,
                                money = settleMoney,
                                type = TYPE_TRANSFER,
                                from = settleAsset,
                                to = old.deduction_asset_id,
                                source = SOURCE_INSTALLMENT_PAID_OFF,
                                desc = desc.ifBlank { "${old.name}_提前结清" },
                                bookId = old.book_id,
                                clientId = "settle-$id",
                            ),
                        )
                    }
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
        bookId: Long = DEFAULT_BOOK_ID,
        clientId: String = "payoff-$planId-${Random.nextLong()}",
        source: Long = 0L,
    ): com.meow.ledger.shared.db.Bill {
        val now = currentTimeMillis()
        return com.meow.ledger.shared.db.Bill(
            member_id = LOCAL_MEMBER_ID,
            client_id = clientId,
            money = money,
            refund_money = 0,
            type = type,
            exchange = 0,
            book_id = bookId,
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
            source = source,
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

    /** 该分期已入账的账单，按执行日升序。 */
    fun installmentBills(planId: String): List<Bill> =
        db.billQueries.selectAll().executeAsList()
            .filter { it.installment_plan_id == planId }
            .sortedBy { it.day }

    /**
     * 删除分期计划与其每一期。
     * `deleteBills = false` 只删计划，已入账账单保留（样本「仅删计划」）；
     * `deleteBills = true` 连同该计划的账单一起删并回滚账户余额（样本「删计划+历史账单」）。
     */
    fun deleteInstallment(id: String, deleteBills: Boolean = false) {
        val bills = installmentBills(id)
        db.transaction {
            db.planQueries.deleteInstallmentItems(id)
            db.planQueries.deletePlan(id)
            if (!deleteBills) {
                // 仅删计划：账单保留但解除分期关联（样本 BillDao.q 解绑 installment_*）。
                bills.forEach {
                    db.billQueries.upsert(
                        it.copy(
                            installment_plan_id = "",
                            installment_num = 0,
                            installment_money = 0,
                            installment_interest = 0,
                        ),
                    )
                }
            }
        }
        // 账单删除走统一余额入口，保证账户余额跟着回滚。
        if (deleteBills) bills.forEach { BillsRepository(db, sync).deleteWithBalance(it.member_id, it.client_id) }
        enqueueWrite(
            path = "ConsumptionInstallment/Delete",
            payload = buildJsonObject {
                put("planId", JsonPrimitive(id))
                // isSaveBill = 保留历史账单：仅删计划时为 true，连账单一起删时为 false。
                put("isSaveBill", JsonPrimitive(boolText(!deleteBills)))
            },
            clientId = "installment-$id",
        )
    }

    /** 存钱计划（进行中），不含愿望清单与已归档。 */
    fun savePlans(): List<Save_plan> = db.planQueries.selectSavePlans().executeAsList().filter { it.type_id != WISH_TYPE }

    /** 已归档的存钱计划，使用独立查询，避免改变 `selectSavePlans` 的四个既有依赖点。 */
    fun archivedSavePlans(): List<Save_plan> =
        db.planQueries.selectArchivedSavePlans().executeAsList().filter { it.type_id != WISH_TYPE }

    fun savePlan(id: String): Save_plan? = db.planQueries.selectSavePlan(id).executeAsOneOrNull()

    fun saveItems(planId: String): List<Save_plan_item> =
        db.planQueries.selectSaveItems(planId).executeAsList()

    /** 按模板草稿新建存钱计划：写入五类模板列并入队，返回落库行。 */
    fun createSavePlan(draft: SavePlanDraft): Save_plan {
        val now = currentTimeMillis()
        val row = Save_plan(
            id = newId("s"),
            name = draft.name.ifBlank { "存钱计划" },
            icon = draft.icon.ifBlank { "wallet" },
            type_id = draft.planType,
            target_money = draft.planMoneyCents,
            saved_money = 0,
            status = SAVE_PLAN_ACTIVE,
            archived = 0,
            desc = draft.desc.trim(),
            create_time = now,
            update_time = now,
            plan_cycle = draft.planCycle,
            cycle_money = draft.cycleMoneyCents,
            start_date = draft.startDate,
            end_date = draft.endDate,
            periods = draft.periods,
        )
        db.planQueries.upsertSavePlan(row)
        enqueueCreateSavePlan(row)
        return row
    }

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
            plan_cycle = old?.plan_cycle ?: 3,
            cycle_money = old?.cycle_money ?: 0,
            start_date = old?.start_date ?: 0,
            end_date = old?.end_date ?: 0,
            periods = old?.periods ?: 0,
        )
        db.planQueries.upsertSavePlan(row)
        if (old == null) enqueueCreateSavePlan(row) else enqueueUpdateSavePlan(row)
        return row
    }

    /** 归档：不再出现在进行中列表。 */
    fun archiveSavePlan(id: String): Save_plan? {
        val old = savePlan(id) ?: return null
        val row = old.copy(archived = 1, update_time = currentTimeMillis())
        db.planQueries.upsertSavePlan(row)
        enqueueSavePlanStatus(id, 2)
        return row
    }

    /** 恢复：把归档计划放回进行中列表，不动状态、金额与存入记录。 */
    fun unarchiveSavePlan(id: String): Save_plan? {
        val old = savePlan(id) ?: return null
        val row = old.copy(archived = 0, update_time = currentTimeMillis())
        db.planQueries.upsertSavePlan(row)
        enqueueSavePlanStatus(id, 1)
        return row
    }

    fun deleteSavePlan(id: String) {
        db.transaction {
            db.planQueries.deleteSaveItemsOf(id)
            db.planQueries.deleteSavePlan(id)
        }
        enqueueSavePlanStatus(id, 0)
    }

    /**
     * 记一笔存入。传入两张不同账户时同步生成一笔转账账单；否则保持纯计划记录。
     * [num] 是打卡格号：>0 且未被占用时按它落库，否则回退到最小缺失号（空洞优先）。
     */
    fun addSaveItem(
        planId: String,
        cents: Long,
        remark: String = "",
        fromAssetId: Long = 0L,
        toAssetId: Long = 0L,
        day: Long = 0L,
        num: Long = 0L,
    ): Save_plan_item? {
        val plan = savePlan(planId) ?: return null
        val now = currentTimeMillis()
        val savedNums = saveItems(planId).map { it.num }.toSet()
        val next = if (num > 0L && num !in savedNums) num else nextSaveNum(savedNums)
        val itemId = newId("si")
        val item = Save_plan_item(
            id = itemId,
            plan_id = planId,
            num = next,
            money = cents,
            status = 1,
            remark = remark,
            create_time = now,
            update_time = now,
            save_date = if (day > 0) day else com.meow.ledger.shared.stats.todayAsDay(),
            bill_client_id = "save-item-$itemId",
        )
        db.transaction {
            db.planQueries.upsertSaveItem(item)
            db.planQueries.upsertSavePlan(plan.copy(saved_money = plan.saved_money + cents, update_time = now))
        }
        val clientId = "save-item-${item.id}"
        if (cents > 0 && fromAssetId > 0 && toAssetId > 0 && fromAssetId != toAssetId) {
            val bill = saveItemBill(plan.name, clientId, cents, remark, fromAssetId, toAssetId, day, now)
            BillsRepository(db, sync).saveWithBalance(bill)
        }
        enqueueCreateSavePlanItem(item, fromAssetId, toAssetId)
        return item
    }

    /** 取消存入：删除记录、扣回已存金额，并回滚对应的转账账单。 */
    fun cancelSaveItem(planId: String, itemId: String): Boolean {
        val plan = savePlan(planId) ?: return false
        val item = saveItems(planId).firstOrNull { it.id == itemId } ?: return false
        val saved = (plan.saved_money - item.money).coerceAtLeast(0L)
        val clientId = "save-item-$itemId"
        val bill = db.billQueries.selectOne(LOCAL_MEMBER_ID, clientId).executeAsOneOrNull()
        db.transaction {
            db.planQueries.deleteSaveItem(itemId)
            db.planQueries.upsertSavePlan(plan.copy(saved_money = saved, update_time = currentTimeMillis()))
            if (bill != null) {
                db.billQueries.deleteOne(LOCAL_MEMBER_ID, clientId)
                applyAssetDeltas(db, bill, sign = -1L)
            }
        }
        if (bill != null) {
            val engine = sync ?: return true
            engine.enqueue("Bills/Delete", "POST", billDeletePayload(bill.book_id, clientId), clientId)
        }
        enqueueWrite(
            path = "SavePlan/UpdateSavePlanItemStatus",
            payload = buildJsonObject {
                // 样本 api/c.java:853：取消存入只认 planItemId，不带 status。
                put("planItemId", JsonPrimitive(itemId))
            },
            clientId = "save-item-$itemId",
        )
        return true
    }

    /** 改存入备注：只更新记录文本。 */
    fun updateSaveItemRemark(planId: String, itemId: String, remark: String): Boolean {
        val item = saveItems(planId).firstOrNull { it.id == itemId } ?: return false
        val updated = item.copy(remark = remark, update_time = currentTimeMillis())
        db.planQueries.upsertSaveItem(updated)
        enqueueWrite(
            path = "SavePlan/UpdateSavePlanItem",
            payload = buildJsonObject {
                // 样本 api/c.java:598：改备注只发 planItemId + desc。
                put("planItemId", JsonPrimitive(itemId))
                put("desc", JsonPrimitive(remark))
            },
            clientId = "save-item-$itemId",
        )
        return true
    }

    private fun saveItemBill(
        planName: String,
        clientId: String,
        cents: Long,
        remark: String,
        fromAssetId: Long,
        toAssetId: Long,
        day: Long,
        now: Long,
    ): Bill = Bill(
        member_id = LOCAL_MEMBER_ID,
        client_id = clientId,
        money = cents,
        refund_money = 0,
        type = TYPE_TRANSFER,
        exchange = 0,
        book_id = DEFAULT_BOOK_ID,
        member_cate_id = 0,
        currency = "CNY",
        day = if (day > 0) day else com.meow.ledger.shared.stats.todayAsDay(),
        desc = if (remark.isBlank()) "存入：$planName" else "存入：$planName（$remark）",
        not_in_budget = 1,
        images = "",
        update_date = now,
        create_date = now,
        status = 0,
        to_assets_id = toAssetId,
        from_assets_id = fromAssetId,
        interest = 0,
        interest_reckon_type = 0,
        tag_ids = "",
        source = SOURCE_SAVE,
        import_id = 0,
        repayment_day = 0,
        local_create_time = now,
        local_update_time = now,
        installment_plan_id = "",
        installment_num = 0,
        installment_money = 0,
        installment_interest = 0,
    )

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
        // 样本 UpdateSavePlanStatus：1=进行中、2=已归档。达成不等于归档，
        // 上报保持「进行中」避免误把计划从进行中列表移走；本地仍标记 SAVE_PLAN_DONE。
        enqueueSavePlanStatus(id, 1)
        return row
    }

    private fun enqueueWrite(path: String, payload: JsonObject, clientId: String) {
        val engine = sync ?: return
        engine.enqueue(path = path, method = "POST", payload = payload, clientId = clientId)
    }

    private fun enqueueCreateSavePlan(row: Save_plan) {
        enqueueWrite(
            path = "SavePlan/CreateSavePlan",
            payload = buildJsonObject {
                put("memberId", JsonPrimitive(LOCAL_MEMBER_ID.toString()))
                put("name", JsonPrimitive(row.name))
                put("planType", JsonPrimitive(row.type_id.toString()))
                put("planMoney", JsonPrimitive(centsToYuan(row.target_money)))
                put("cycleMoney", JsonPrimitive(centsToYuan(row.cycle_money)))
                put("planCycle", JsonPrimitive(row.plan_cycle.toString()))
                put("icon", JsonPrimitive(row.icon))
                put("currency", JsonPrimitive("CNY"))
                put("startDate", JsonPrimitive(isoDateTime(row.start_date)))
                put("endDate", JsonPrimitive(if (row.end_date == 0L) "" else isoDateTime(row.end_date)))
            },
            clientId = "save-plan-${row.id}",
        )
    }

    private fun enqueueUpdateSavePlan(row: Save_plan) {
        enqueueWrite(
            path = "SavePlan/UpdateSavePlan",
            payload = buildJsonObject {
                // 样本 api/c.java:332-335：改名只发三字段。
                put("planId", JsonPrimitive(row.id))
                put("name", JsonPrimitive(row.name))
                put("icon", JsonPrimitive(row.icon))
            },
            clientId = "save-plan-${row.id}",
        )
    }

    private fun enqueueCreateSavePlanItem(
        item: Save_plan_item,
        fromAssetId: Long,
        toAssetId: Long,
    ) {
        enqueueWrite(
            path = "SavePlan/CreateSavePlanItem",
            payload = buildJsonObject {
                put("planId", JsonPrimitive(item.plan_id))
                put("saveMoney", JsonPrimitive(centsToYuan(item.money)))
                put("memberId", JsonPrimitive(LOCAL_MEMBER_ID.toString()))
                put("num", JsonPrimitive(item.num.toString()))
                put("fromFundAccountId", JsonPrimitive(fromAssetId.toString()))
                put("toFundAccountId", JsonPrimitive(toAssetId.toString()))
                put("desc", JsonPrimitive(item.remark))
                put("saveDate", JsonPrimitive(isoDateTime(item.create_time)))
            },
            clientId = "save-item-${item.id}",
        )
    }

    /** 归档 / 恢复 / 删除在样本里都走 UpdateSavePlanStatus，status 2/1/0。 */
    private fun enqueueSavePlanStatus(id: String, status: Int) {
        enqueueWrite(
            path = "SavePlan/UpdateSavePlanStatus",
            payload = buildJsonObject {
                put("planId", JsonPrimitive(id))
                put("status", JsonPrimitive(status.toString()))
            },
            clientId = "save-plan-$id",
        )
    }

    private fun enqueueCreateInstallment(
        row: Installment_plan,
        items: List<Installment_item>,
        generateExecutedBill: Boolean = false,
    ) {
        enqueueWrite(
            path = "ConsumptionInstallment/Create",
            payload = buildJsonObject {
                put("billBookId", JsonPrimitive(row.book_id.toString()))
                put("currency", JsonPrimitive("CNY"))
                put("deductionAccountId", JsonPrimitive(row.deduction_asset_id.toString()))
                put("desc", JsonPrimitive(row.desc))
                put("executedCount", JsonPrimitive(row.executed_count.toString()))
                put("images", billImagesPayload(row.images))
                put("interest", JsonPrimitive(centsToYuan(row.interest)))
                put("interestType", JsonPrimitive(row.interest_type.toString()))
                put("isGenerateExecutedBill", JsonPrimitive(boolText(generateExecutedBill)))
                putJsonArray("items") {
                    items.forEach { item ->
                        add(buildJsonObject {
                            put("num", JsonPrimitive(item.num.toString()))
                            put("money", JsonPrimitive(centsToYuan(item.money)))
                            put("interest", JsonPrimitive(centsToYuan(item.interest)))
                            put("isExecuted", JsonPrimitive(boolText(item.status == 1L)))
                            // 未执行期的到期日不是执行日，只有已执行期才带 executedDate。
                            put("executedDate", JsonPrimitive(if (item.status == 1L) installmentExecutedDate(item.execute_date) else ""))
                        })
                    }
                }
                put("memberCateId", JsonPrimitive(row.member_cate_id.toString()))
                put("money", JsonPrimitive(centsToYuan(row.money)))
                put("name", JsonPrimitive(row.name))
                put("notInBudget", JsonPrimitive(boolText(row.not_in_budget == 1L)))
                put("remainderProcessType", JsonPrimitive(row.remainder_process_type.toString()))
                put("startDate", JsonPrimitive(isoDateTime(row.start_date)))
                put("tagIds", JsonPrimitive(row.tag_ids))
                put("totalCount", JsonPrimitive(row.total_count.toString()))
            },
            clientId = "installment-${row.id}",
        )
    }

    private fun boolText(value: Boolean): String = if (value) "true" else "false"

    private fun isoDateTime(millis: Long): String {
        val day = billDayOf(millis)
        val seconds = ((millis / 1000) % 86_400).let { if (it < 0) it + 86_400 else it }
        fun two(value: Long): String = value.toString().padStart(2, '0')
        return "${day / 10_000}-${two(day / 100 % 100)}-${two(day % 100)} " +
            "${two(seconds / 3600)}:${two(seconds / 60 % 60)}:${two(seconds % 60)}"
    }

    private fun newId(prefix: String): String = "$prefix${currentTimeMillis()}${Random.nextInt(1000, 9999)}"
}

/** `yyyyMMdd` 整数 day → 当日 00:00 毫秒（UTC 口径，与 [billDayOf] 互逆）。非法日期原样按 0 处理。 */
fun dayToMillis(day: Long): Long {
    if (day !in 19700101..29991231) return 0L
    val year = day / 10000
    val mon = day / 100 % 100
    val dom = day % 100
    if (mon !in 1..12 || dom !in 1..31) return 0L
    val adjustedYear = year - if (mon <= 2) 1 else 0
    val era = (if (adjustedYear >= 0) adjustedYear else adjustedYear - 399) / 400
    val yearOfEra = adjustedYear - era * 400
    val monthPrime = mon + if (mon > 2) -3 else 9
    val dayOfYear = (153 * monthPrime + 2) / 5 + dom - 1
    val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
    val serial = era * 146097 + dayOfEra - 719468
    return serial * 86_400_000L
}

private fun currentTimeMillis(): Long = System.currentTimeMillis()
