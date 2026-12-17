package com.meow.ledger.shared.manage

import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.bills.centsToYuan
import com.meow.ledger.shared.bills.monthPeriod
import com.meow.ledger.shared.bills.netPaid
import com.meow.ledger.shared.bills.shiftMonth
import com.meow.ledger.shared.db.Bill
import com.meow.ledger.shared.db.Budget
import com.meow.ledger.shared.db.Cate_budget
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.network.SyncEngine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** 样本提醒比例的缺省值：剩余 50% 时提醒（样本按剩余比例配置，不是已用比例）。 */
const val DEFAULT_REMIND_RATE = 50L

/** 一个分类在当月的预算与已用，金额都是分。acfMoney 是从上月结转到本月的余额。 */
data class CategoryBudget(
    val categoryId: Long,
    val title: String,
    val money: Long,
    val spent: Long,
    val acfMoney: Long = 0L,
) {
    /** 本月这个分类真正可用的额度：本月预算 + 上月结转。 */
    val effective: Long get() = money + acfMoney
}

/**
 * 一个月的预算全貌。没设过预算时 budget 为空。
 * `spent` 只算计入预算的支出；`excludedSpent` 是标了「不计入预算」的支出，两者不重叠。
 */
data class BudgetView(
    val yearMonth: Long,
    val bookId: Long,
    val budget: Budget?,
    val categories: List<CategoryBudget>,
    val spent: Long,
    val excludedSpent: Long,
    val includedBills: List<Bill>,
    val excludedBills: List<Bill>,
    /** client_id → 已退金额（分）。明细页展示净额时用它，避免与汇总的 spent 对不上。 */
    val refunds: Map<String, Long> = emptyMap(),
    val monthStartDate: Int = 1,
) {
    val budgetMoney: Long get() = budget?.money ?: 0L
    val carryIn: Long get() = budget?.acf_money ?: 0L

    /** 本月有效总预算 = 本月设定 + 上月结转。 */
    val effectiveTotal: Long get() = budgetMoney + carryIn
    val remaining: Long get() = effectiveTotal - spent
    val overspent: Boolean get() = remaining < 0L
    val categoryTotal: Long get() = categories.sumOf { it.effective }

    /** 已用百分比，向上取整；有效预算为 0 时返回 0，不除零。 */
    val usedPercent: Int
        get() = if (effectiveTotal <= 0L) 0
        else ((spent * 100 + effectiveTotal - 1) / effectiveTotal).coerceAtMost(999).toInt()
}

class BudgetRepository(private val db: MeowDatabase, private val sync: SyncEngine? = null) {

    /** yearMonth 形如 202611。已用只算支出，并扣掉退款，跳过不计入预算的账单。 */
    /** monthStartDate = null → 按 bookId 解析（账本不存在回退 1）。 */
    fun view(yearMonth: Long, bookId: Long = DEFAULT_BOOK_ID, monthStartDate: Int? = null): BudgetView {
        val msd = monthStartDate ?: BookRepository(db).monthStartDate(bookId)
        val budget = db.budgetQueries.selectOne(bookId, yearMonth).executeAsOneOrNull()
        val cateBudgets = db.budgetQueries.selectByMonth(bookId, yearMonth).executeAsList()
            .associateBy { it.member_cate_id }
        val bills = billsOfMonth(yearMonth, bookId, msd)
        val included = bills.filter { it.not_in_budget == 0L }
        val excluded = bills.filter { it.not_in_budget != 0L }
        val spent = spentOf(included)
        val categories = db.categoryQueries.selectAllOfType(TYPE_EXPENSE).executeAsList()
            .map { category ->
                val row = cateBudgets[category.id]
                CategoryBudget(
                    categoryId = category.id,
                    title = category.title,
                    money = row?.money ?: 0,
                    spent = spent[category.id] ?: 0,
                    acfMoney = row?.acf_money ?: 0,
                )
            }
        return BudgetView(
            yearMonth = yearMonth,
            bookId = bookId,
            budget = budget,
            categories = categories,
            spent = spent.values.sum(),
            excludedSpent = spentOf(excluded).values.sum(),
            includedBills = included,
            excludedBills = excluded,
            refunds = refundsOf(bills),
            monthStartDate = msd,
        )
    }

    /**
     * 设置月预算。money 为 0 时清掉这个月的预算和分类预算，返回 null。
     *
     * `carryDown` / `isCopy` 传 null 表示保留库里的现值，不是关掉 —— 既有三参调用点行为不变。
     * 手动设置预算会把 `acf_money` 归零，即打断上月结转（对齐样本 `BudgetEditDialog` 保存时
     * `setAcfMoney(0)`）。
     */
    fun save(
        yearMonth: Long,
        money: Long,
        remind: Boolean,
        remindRate: Long,
        bookId: Long = DEFAULT_BOOK_ID,
        carryDown: Boolean? = null,
        isCopy: Boolean? = null,
    ): Budget? {
        if (money <= 0) {
            clear(yearMonth, bookId)
            return null
        }
        val current = db.budgetQueries.selectOne(bookId, yearMonth).executeAsOneOrNull()
        db.budgetQueries.upsert(
            Budget(
                book_id = bookId,
                day = yearMonth,
                money = money,
                acf_money = 0,
                is_remind = if (remind) 1 else 0,
                remind_rate = remindRate.coerceIn(1, 100),
                carry_down = carryDown?.let { if (it) 1L else 0L } ?: current?.carry_down ?: 0,
                is_copy = isCopy?.let { if (it) 1L else 0L } ?: current?.is_copy ?: 0,
            ),
        )
        val row = db.budgetQueries.selectOne(bookId, yearMonth).executeAsOneOrNull()
        if (row != null) {
            if (current == null) enqueueCreate(row) else enqueueUpdate(row)
        }
        return row
    }

    /** 设置一个分类的预算。money 为 0 时清掉这个分类。 */
    fun saveCategory(yearMonth: Long, categoryId: Long, money: Long, bookId: Long = DEFAULT_BOOK_ID) {
        val existed = db.budgetQueries.selectByMonth(bookId, yearMonth).executeAsList()
            .any { it.member_cate_id == categoryId }
        db.budgetQueries.upsertCate(
            Cate_budget(
                book_id = bookId,
                day = yearMonth,
                member_cate_id = categoryId,
                money = money.coerceAtLeast(0),
                acf_money = 0,
            ),
        )
        db.budgetQueries.selectByMonth(bookId, yearMonth).executeAsList().firstOrNull { it.member_cate_id == categoryId }?.let { row ->
            if (!existed) enqueueCreateCate(row) else enqueueUpdateCate(row)
        }
    }

    /** 删掉一个月的预算，含分类预算。 */
    fun clear(yearMonth: Long, bookId: Long = DEFAULT_BOOK_ID) {
        val cates = db.budgetQueries.selectByMonth(bookId, yearMonth).executeAsList()
        val budgetExists = db.budgetQueries.selectOne(bookId, yearMonth).executeAsOneOrNull() != null
        db.budgetQueries.deleteCatesOfMonth(bookId, yearMonth)
        db.budgetQueries.deleteOne(bookId, yearMonth)
        cates.forEach { enqueueDeleteCate(bookId, yearMonth, it.member_cate_id) }
        if (budgetExists) enqueueDelete(bookId, yearMonth)
    }

    /** 删掉一个月里某个分类的预算（Budget/DeleteBudgetCate）。 */
    fun removeCategory(yearMonth: Long, categoryId: Long, bookId: Long = DEFAULT_BOOK_ID) {
        db.budgetQueries.deleteCateOne(bookId, yearMonth, categoryId)
        enqueueDeleteCate(bookId, yearMonth, categoryId)
    }

    /**
     * 复制上月预算到本月（Budget/CreateBudget 的 isCopy 语义）。上月没设预算返回 null。
     * 复制是「重新设定」，结转额必须归零，不搬上月的 acf_money。
     */
    fun copyPrevious(yearMonth: Long, bookId: Long = DEFAULT_BOOK_ID): Budget? {
        val year = (yearMonth / 100).toInt()
        val month = (yearMonth % 100).toInt()
        val previous = if (month == 1) (year - 1) * 100L + 12 else yearMonth - 1
        val last = db.budgetQueries.selectOne(bookId, previous).executeAsOneOrNull() ?: return null
        db.budgetQueries.upsert(last.copy(day = yearMonth, acf_money = 0, is_copy = 1))
        db.budgetQueries.selectByMonth(bookId, previous).executeAsList().forEach { cate ->
            db.budgetQueries.upsertCate(cate.copy(day = yearMonth, acf_money = 0))
        }
        val row = db.budgetQueries.selectOne(bookId, yearMonth).executeAsOneOrNull()
        if (row != null) {
            enqueueCreate(row)
            db.budgetQueries.selectByMonth(bookId, yearMonth).executeAsList().forEach { cate ->
                enqueueCreateCate(cate)
            }
        }
        return row
    }

    /** 复制整年预算到目标年。已有总预算的目标月跳过，返回成功复制的月份数。 */
    fun copyYear(fromYear: Int, toYear: Int, bookId: Long = DEFAULT_BOOK_ID): Int {
        var copied = 0
        for (month in 1..12) {
            val fromMonth = fromYear * 100L + month
            val toMonth = toYear * 100L + month
            val source = db.budgetQueries.selectOne(bookId, fromMonth).executeAsOneOrNull() ?: continue
            if (db.budgetQueries.selectOne(bookId, toMonth).executeAsOneOrNull() != null) continue
            val cates = db.budgetQueries.selectByMonth(bookId, fromMonth).executeAsList()
            db.budgetQueries.deleteCatesOfMonth(bookId, toMonth)
            db.budgetQueries.upsert(source.copy(day = toMonth, acf_money = 0, is_copy = 1))
            cates.forEach { cate -> db.budgetQueries.upsertCate(cate.copy(day = toMonth, acf_money = 0)) }
            enqueueCreate(source.copy(day = toMonth, acf_money = 0, is_copy = 1))
            cates.forEach { cate -> enqueueCreateCate(cate.copy(day = toMonth, acf_money = 0)) }
            copied++
        }
        return copied
    }

    /**
     * 把 [sourceMonth] 的结余滚进下个月，返回新建的下月预算行；不该结转或已结转时返回 null。
     *
     * 触发条件：来源月 `carry_down = 1`（结转结余）或 `is_copy = 1`（只复制额度，不结转）。
     * 幂等：目标月已有 budget 行就什么都不做，重复调用不会叠加。
     *
     * 负结余截断为 0：来源月超支时不产生负结转。样本服务端行为未确认，本地按「不产生负结转」
     * 处理，避免下月一开局就是负预算。
     *
     * 总预算联动：分类结转额之和可能大于总预算剩余，此时把 `acf_money` 抬到
     * `分类结转之和 - 本月预算`，保证有效总预算不小于分类有效预算之和。
     *
     * 不入 sync_queue：`acf_money` 是服务端权威值，本地结转只是无后端时的近似；
     * 回传本地重算的 acf_money 会污染服务端数据（见 UpdateBudget 的 acfMoney 取舍）。
     */
    /** monthStartDate = null → 按 bookId 解析。 */
    fun rolloverInto(sourceMonth: Long, bookId: Long = DEFAULT_BOOK_ID, monthStartDate: Int? = null): Budget? {
        val msd = monthStartDate ?: BookRepository(db).monthStartDate(bookId)
        val source = db.budgetQueries.selectOne(bookId, sourceMonth).executeAsOneOrNull() ?: return null
        val carry = source.carry_down == 1L
        if (!carry && source.is_copy != 1L) return null
        val targetMonth = shiftMonth(sourceMonth.toInt(), 1).toLong()
        if (db.budgetQueries.selectOne(bookId, targetMonth).executeAsOneOrNull() != null) return null
        val spent = spentOf(billsOfMonth(sourceMonth, bookId, msd).filter { it.not_in_budget == 0L })
        val cateRows = db.budgetQueries.selectByMonth(bookId, sourceMonth).executeAsList()
        val carries = mutableMapOf<Long, Long>()
        var cateCarryTotal = 0L
        for (cate in cateRows) {
            val carried = if (carry) {
                (cate.money + cate.acf_money - (spent[cate.member_cate_id] ?: 0L)).coerceAtLeast(0L)
            } else {
                0L
            }
            carries[cate.member_cate_id] = carried
            cateCarryTotal += carried
        }
        val remaining = if (carry) {
            (source.money + source.acf_money - spent.values.sum()).coerceAtLeast(0L)
        } else {
            0L
        }
        val acf = if (carry) maxOf(remaining, (cateCarryTotal - source.money).coerceAtLeast(0L)) else 0L
        db.budgetQueries.upsert(
            Budget(
                book_id = bookId,
                day = targetMonth,
                money = source.money,
                acf_money = acf,
                is_remind = source.is_remind,
                remind_rate = source.remind_rate,
                carry_down = source.carry_down,
                is_copy = 0,
            ),
        )
        cateRows.forEach { cate ->
            db.budgetQueries.upsertCate(
                Cate_budget(
                    book_id = bookId,
                    day = targetMonth,
                    member_cate_id = cate.member_cate_id,
                    money = cate.money,
                    acf_money = carries[cate.member_cate_id] ?: 0L,
                ),
            )
        }
        return db.budgetQueries.selectOne(bookId, targetMonth).executeAsOneOrNull()
    }

    /**
     * 打开某个月预算时补跑一次结转，返回新建的下月行；不需要结转或已经结转时返回 null。
     * 幂等由 [rolloverInto] 的目标月存在性检查保证，可以每次进页面都调。
     */
    fun ensureCarryOver(yearMonth: Long, bookId: Long = DEFAULT_BOOK_ID): Budget? {
        val msd = BookRepository(db).monthStartDate(bookId)
        return rolloverInto(shiftMonth(yearMonth.toInt(), -1).toLong(), bookId, msd)
    }

    private fun billsOfMonth(yearMonth: Long, bookId: Long, monthStartDate: Int = 1): List<Bill> {
        val window = monthPeriod(yearMonth.toInt(), monthStartDate)
        return db.billQueries.selectByRange(bookId, window.from, window.to).executeAsList()
            .filter { it.type == TYPE_EXPENSE }
    }

    /** 按分类汇总净支出（金额扣掉退款）。 */
    private fun spentOf(bills: List<Bill>): Map<Long, Long> = bills.groupBy { it.member_cate_id }.mapValues { (_, items) ->
        items.sumOf { netPaid(it.money, refundsOf(it.client_id)) }
    }

    /** 单张账单的已退金额（分）。明细页展示净额要和汇总的 spent 用同一套口径。 */
    private fun refundsOf(billClientId: String): Long =
        db.refundQueries.selectByBill(billClientId).executeAsList().sumOf { it.money }

    private fun refundsOf(bills: List<Bill>): Map<String, Long> =
        bills.associate { it.client_id to refundsOf(it.client_id) }

    private fun enqueueWrite(path: String, payload: JsonObject, clientId: String) {
        val engine = sync ?: return
        engine.enqueue(path = path, method = "POST", payload = payload, clientId = clientId)
    }

    private fun enqueueCreate(row: Budget) {
        enqueueWrite(
            path = "Budget/CreateBudget",
            payload = budgetPayload(row),
            clientId = "budget-${row.book_id}-${row.day}",
        )
    }

    private fun enqueueUpdate(row: Budget) {
        enqueueWrite(
            path = "Budget/UpdateBudget",
            payload = budgetPayload(row),
            clientId = "budget-${row.book_id}-${row.day}",
        )
    }

    private fun budgetPayload(row: Budget) = buildJsonObject {
        put("billsBookId", JsonPrimitive(row.book_id.toString()))
        put("day", JsonPrimitive(row.day.toString()))
        put("money", JsonPrimitive(centsToYuan(row.money)))
        put("isRemind", JsonPrimitive(boolText(row.is_remind == 1L)))
        put("remindRate", JsonPrimitive(rateText(row.remind_rate)))
        put("carryDown", JsonPrimitive(boolText(row.carry_down == 1L)))
        put("isCopy", JsonPrimitive(boolText(row.is_copy == 1L)))
    }

    private fun enqueueCreateCate(row: Cate_budget) {
        enqueueWrite("Budget/CreateBudgetCate", categoryPayload(row), "budget-cate-${row.book_id}-${row.day}-${row.member_cate_id}")
    }

    private fun enqueueUpdateCate(row: Cate_budget) {
        enqueueWrite("Budget/UpdateBudgetCate", categoryPayload(row), "budget-cate-${row.book_id}-${row.day}-${row.member_cate_id}")
    }

    private fun categoryPayload(row: Cate_budget) = buildJsonObject {
        put("billsBookId", JsonPrimitive(row.book_id.toString()))
        put("day", JsonPrimitive(row.day.toString()))
        put("cateId", JsonPrimitive(row.member_cate_id.toString()))
        put("money", JsonPrimitive(centsToYuan(row.money.coerceAtLeast(0))))
    }

    private fun enqueueDeleteCate(bookId: Long, day: Long, cateId: Long) {
        enqueueWrite(
            path = "Budget/DeleteBudgetCate",
            payload = buildJsonObject {
                put("billsBookId", JsonPrimitive(bookId.toString()))
                put("day", JsonPrimitive(day.toString()))
                put("cateId", JsonPrimitive(cateId.toString()))
            },
            clientId = "budget-cate-$bookId-$day-$cateId",
        )
    }

    private fun enqueueDelete(bookId: Long, day: Long) {
        enqueueWrite(
            path = "Budget/DeleteBudget",
            payload = buildJsonObject {
                put("billsBookId", JsonPrimitive(bookId.toString()))
                put("day", JsonPrimitive(day.toString()))
            },
            clientId = "budget-$bookId-$day",
        )
    }

    private fun boolText(value: Boolean): String = if (value) "true" else "false"

    private fun rateText(rate: Long): String = (rate.coerceIn(1, 100) / 100.0).toString()
}
