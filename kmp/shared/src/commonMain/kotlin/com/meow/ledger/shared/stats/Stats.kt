package com.meow.ledger.shared.stats

import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.bills.TYPE_INCOME
import com.meow.ledger.shared.bills.logicalMonthOf
import com.meow.ledger.shared.bills.monthPeriod
import com.meow.ledger.shared.db.Bill
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.db.Refund_bill

/** 一个分类的汇总。cents 为扣掉退款后的净额，pct 为占本期同类型总额的百分比。 */
data class CateTotal(
    val id: Long,
    val name: String,
    val cents: Long,
    val count: Int,
    val pct: Int,
)

/** 一天的收支。day 为 yyyyMMdd。 */
data class DayTotal(
    val day: Long,
    val expense: Long,
    val income: Long,
)

/** 一段时间的统计结果。金额全部整数分，net = income - expense。 */
data class Summary(
    val expense: Long,
    val income: Long,
    val net: Long,
    val count: Int,
    val byCate: List<CateTotal>,
    val byDay: List<DayTotal>,
)

/** 一个统计期间。key 按周为距纪元的周序号，按月为 yyyyMM，按年为 yyyy。 */
data class PeriodTotal(
    val key: Int,
    val expense: Long,
    val income: Long,
)

class StatsRepository(private val db: MeowDatabase) {

    /** 取一段日期内的账单并按类型汇总。type 为 1 支出或 2 收入，转账不计入。 */
    fun summary(
        fromDay: Long,
        toDay: Long,
        type: Long,
        categoryName: (Long) -> String,
        bookId: Long = 0,
    ): Summary {
        val bills = db.billQueries.selectByRange(bookId, fromDay, toDay).executeAsList()
        val refunds = db.refundQueries.selectByRange(fromDay, toDay).executeAsList()
        return summarize(bills, type, categoryName, refundByBill(refunds))
    }

    /** 最近 count 个周期的收支对比，按时间从早到晚。 */
    fun trend(
        period: TrendPeriod,
        count: Int = 12,
        bookId: Long = 0,
        monthStartDate: Int = 1,
    ): List<PeriodTotal> {
        val (from, to) = periodSpan(period, count, monthStartDate = monthStartDate)
        val bills = db.billQueries.selectByRange(bookId, from, to).executeAsList()
        val refunds = db.refundQueries.selectByRange(from, to).executeAsList()
        return trendOf(bills, refundByBill(refunds), period, count, monthStartDate)
    }

    /** 自定义起止区间内的趋势。按 period 分桶，缺数据的桶补 0。 */
    fun trendOfRange(
        fromDay: Long,
        toDay: Long,
        period: TrendPeriod,
        bookId: Long = 0,
        monthStartDate: Int = 1,
    ): List<PeriodTotal> {
        val bills = db.billQueries.selectByRange(bookId, fromDay, toDay).executeAsList()
        val refunds = refundByBill(db.refundQueries.selectByRange(fromDay, toDay).executeAsList())
        val totals = mutableMapOf<Int, PeriodTotal>()
        for (bill in bills) {
            if (bill.status != 0L) continue
            val key = period.keyOf(bill.day, monthStartDate) ?: continue
            val current = totals[key] ?: PeriodTotal(key, 0L, 0L)
            val money = netMoney(bill, refunds)
            totals[key] = when (bill.type) {
                TYPE_EXPENSE -> current.copy(expense = current.expense + money)
                TYPE_INCOME -> current.copy(income = current.income + money)
                else -> current
            }
        }
        val first = period.keyOf(fromDay, monthStartDate) ?: return emptyList()
        val last = period.keyOf(toDay, monthStartDate) ?: return emptyList()
        val keys = mutableListOf<Int>()
        var key = first
        var guard = 0
        while (key <= last && guard < 1200) {
            keys.add(key)
            key = period.shift(key, 1)
            guard++
        }
        return keys.map { totals[it] ?: PeriodTotal(it, 0L, 0L) }
    }

    /** 指定期间某类型的全部账单，按日期倒序。下钻页与标签页共用。 */
    fun billsOfPeriod(fromDay: Long, toDay: Long, type: Long, bookId: Long = 0): List<Bill> =
        db.billQueries.selectByRange(bookId, fromDay, toDay).executeAsList()
            .filter { it.status == 0L && it.type == type }
            .sortedByDescending { it.day }

    /** 一个分类下指定期间的账单，净额、按日期倒序。 */
    fun billsOfCategory(
        fromDay: Long,
        toDay: Long,
        cateId: Long,
        type: Long,
        bookId: Long = 0,
    ): List<Bill> = db.billQueries.selectByRange(bookId, fromDay, toDay).executeAsList()
        .filter { it.status == 0L && it.type == type && it.member_cate_id == cateId }
        .sortedByDescending { it.day }

    /** 指定年 12 个月的收支，key 为 yyyyMM，按时间从早到晚。 */
    fun monthsOfYear(year: Long, bookId: Long = 0, monthStartDate: Int = 1): List<PeriodTotal> {
        val from = monthPeriod((year * 100 + 1).toInt(), monthStartDate).from
        val to = monthPeriod((year * 100 + 12).toInt(), monthStartDate).to
        val bills = db.billQueries.selectByRange(bookId, from, to).executeAsList()
            .filter { it.status == 0L }
        val refunds = refundByBill(db.refundQueries.selectByRange(from, to).executeAsList())
        return (1..12).map { month ->
            val monthKey = year * 100 + month
            val items = bills.filter { monthOf(it.day, monthStartDate) == monthKey.toInt() }
            PeriodTotal(
                key = monthKey.toInt(),
                expense = items.filter { it.type == TYPE_EXPENSE }.sumOf { netMoney(it, refunds) },
                income = items.filter { it.type == TYPE_INCOME }.sumOf { netMoney(it, refunds) },
            )
        }
    }
}

/** 按月还是按年归组。 */
enum class TrendPeriod { WEEK, MONTH, YEAR }

/** 自定义区间解析结果：成功带起止日，失败带可显示的错误文案。 */
sealed interface StatsRangeResult

data class StatsRange(val from: Long, val to: Long) : StatsRangeResult

data class StatsRangeError(val message: String) : StatsRangeResult

/** 校验 yyyyMMdd 是否为真实日历日期。 */
fun validStatsDay(day: Long): Boolean {
    if (day < 19700101L || day > 29991231L) return false
    val year = (day / 10000).toInt()
    val month = (day / 100 % 100).toInt()
    val date = (day % 100).toInt()
    if (month !in 1..12 || date < 1) return false
    val monthDays = intArrayOf(0, 31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
    val maxDay = if (month == 2 && leap(year)) 29 else monthDays[month]
    return date <= maxDay
}

/** 解析两个 8 位日期文本；空文本、非法日期、倒序区间都返回错误。 */
fun parseStatsRange(fromText: String, toText: String): StatsRangeResult {
    if (fromText.length != 8 || toText.length != 8 ||
        fromText.any { !it.isDigit() } || toText.any { !it.isDigit() }
    ) {
        return StatsRangeError("日期必须是 8 位 yyyyMMdd")
    }
    val from = fromText.toLongOrNull() ?: return StatsRangeError("请输入有效日期")
    val to = toText.toLongOrNull() ?: return StatsRangeError("请输入有效日期")
    if (!validStatsDay(from) || !validStatsDay(to)) return StatsRangeError("请输入有效日期")
    if (from > to) return StatsRangeError("结束日期必须大于或等于开始日期")
    return StatsRange(from, to)
}

/** 退款按账单 client_id 归集。统计一律用净额，避免退款后支出被多记。 */
internal fun refundByBill(refunds: List<Refund_bill>): Map<String, Long> {
    val map = mutableMapOf<String, Long>()
    for (refund in refunds) {
        if (refund.status != 0L || refund.client_id.isEmpty()) continue
        map[refund.client_id] = (map[refund.client_id] ?: 0L) + refund.money
    }
    return map
}

/** 扣掉退款后的金额，不会低于 0。 */
internal fun netMoney(bill: Bill, refunds: Map<String, Long>): Long =
    (bill.money - (refunds[bill.client_id] ?: 0L)).coerceAtLeast(0L)

/** 把账单汇总成分类与按天的结果。已删除的账单不计入。 */
internal fun summarize(
    bills: List<Bill>,
    type: Long,
    categoryName: (Long) -> String,
    refunds: Map<String, Long> = emptyMap(),
): Summary {
    val active = bills.filter { it.status == 0L }
    val amount = { bill: Bill -> netMoney(bill, refunds) }
    val expense = active.filter { it.type == TYPE_EXPENSE }.sumOf(amount)
    val income = active.filter { it.type == TYPE_INCOME }.sumOf(amount)
    val picked = active.filter { it.type == type }
    val total = picked.sumOf(amount)
    val byCate = picked.groupBy { it.member_cate_id }
        .map { (id, items) ->
            val cents = items.sumOf(amount)
            CateTotal(
                id = id,
                name = categoryName(id),
                cents = cents,
                count = items.size,
                pct = if (total == 0L) 0 else (cents * 100 / total).toInt(),
            )
        }
        .sortedByDescending { it.cents }
    val byDay = active.groupBy { it.day }
        .entries
        .sortedBy { it.key }
        .map { (day, items) ->
            DayTotal(
                day = day,
                expense = items.filter { it.type == TYPE_EXPENSE }.sumOf(amount),
                income = items.filter { it.type == TYPE_INCOME }.sumOf(amount),
            )
        }
    return Summary(
        expense = expense,
        income = income,
        net = income - expense,
        count = picked.size,
        byCate = byCate,
        byDay = byDay,
    )
}

/** 最近 count 个周期，缺数据的周期补 0，从早到晚。 */
internal fun trendOf(
    bills: List<Bill>,
    refunds: Map<String, Long>,
    period: TrendPeriod,
    count: Int,
    monthStartDate: Int = 1,
): List<PeriodTotal> {
    val (from, _) = periodSpan(period, count, monthStartDate = monthStartDate)
    val totals = mutableMapOf<Int, PeriodTotal>()
    for (bill in bills) {
        if (bill.status != 0L) continue
        val key = period.keyOf(bill.day, monthStartDate) ?: continue
        val current = totals[key] ?: PeriodTotal(key, 0L, 0L)
        val money = netMoney(bill, refunds)
        totals[key] = when (bill.type) {
            TYPE_EXPENSE -> current.copy(expense = current.expense + money)
            TYPE_INCOME -> current.copy(income = current.income + money)
            else -> current
        }
    }
    val firstKey = period.keyOf(from, monthStartDate) ?: 0
    return (0 until count).map { offset ->
        val key = period.shift(firstKey, offset)
        totals[key] ?: PeriodTotal(key, 0L, 0L)
    }
}

/** yyyyMMdd 取月份。非法值返回 null。 */
internal fun monthOf(day: Long, monthStartDate: Int = 1): Int? =
    logicalMonthOf(day, monthStartDate).takeIf { it in 190001..299912 }

/** yyyyMMdd 取年份。 */
internal fun yearOf(day: Long): Int? {
    val year = (day / 10000).toInt()
    return if (year in 1900..2999) year else null
}

private fun TrendPeriod.keyOf(day: Long, monthStartDate: Int = 1): Int? = when (this) {
    TrendPeriod.WEEK -> weekOf(day)
    TrendPeriod.MONTH -> monthOf(day, monthStartDate)
    TrendPeriod.YEAR -> yearOf(day)
}

fun TrendPeriod.shift(key: Int, offset: Int): Int = when (this) {
    TrendPeriod.WEEK -> key + offset
    TrendPeriod.MONTH -> {
        val months = key / 100 * 12 + key % 100 - 1 + offset
        months / 12 * 100 + months % 12 + 1
    }
    TrendPeriod.YEAR -> key + offset
}

/** 覆盖最近 count 个周期的日期范围。结束日取当前月末或当年底，以便查询包住本期。 */
fun periodSpan(
    period: TrendPeriod,
    count: Int,
    today: Long = todayAsDay(),
    monthStartDate: Int = 1,
): Pair<Long, Long> {
    return period.covering(count, today, monthStartDate)
}

private fun TrendPeriod.covering(count: Int, today: Long, monthStartDate: Int = 1): Pair<Long, Long> {
    val key = keyOf(today, monthStartDate) ?: return 0L to 0L
    val start = shift(key, -(count - 1))
    return when (this) {
        TrendPeriod.WEEK -> addDays(start * 7L) to addDays(key * 7L + 6)
        TrendPeriod.MONTH -> monthPeriod(start, monthStartDate).from to
            monthPeriod(key, monthStartDate).to
        TrendPeriod.YEAR -> start.toLong() * 10000 + 101 to key.toLong() * 10000 + 1231
    }
}

/** 周序号：1970-01-05（周一）为第 0 周，之后每 7 天一周。 */
internal fun weekOf(day: Long): Int? {
    val days = daysSinceEpoch(day) ?: return null
    return ((days - 4) / 7).toInt()
}

private fun daysSinceEpoch(day: Long): Long? {
    val year = (day / 10000).toInt()
    val month = (day / 100 % 100).toInt()
    val date = (day % 100).toInt()
    if (year !in 1970..2999 || month !in 1..12 || date !in 1..31) return null
    val monthDays = intArrayOf(0, 31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
    if (date > monthDays[month] && !(month == 2 && date == 29 && leap(year))) return null
    var days = (1970 until year).sumOf { if (leap(it)) 366L else 365L }
    for (m in 1 until month) days += if (m == 2 && leap(year)) 29 else monthDays[m]
    return days + date - 1
}

private fun addDays(weekDay: Long): Long {
    var days = weekDay + 4
    var year = 1970
    while (true) {
        val length = if (leap(year)) 366L else 365L
        if (days < length) break
        days -= length
        year++
    }
    val monthDays = intArrayOf(31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
    var month = 1
    for (length in monthDays) {
        val daysInMonth = if (month == 2 && leap(year)) 29 else length
        if (days < daysInMonth) break
        days -= daysInMonth
        month++
    }
    return year * 10000L + month * 100 + days + 1
}

private fun leap(year: Int) = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)

internal expect fun todayAsDay(): Long

/** 一个下钻行：标签或月份的金额与笔数。cents 为净额。 */
data class DrillRow(val key: Long, val cents: Long, val count: Int)

class TagDrill(private val db: MeowDatabase) {

    /**
     * 按标签聚合一段期间的账单。只算 bill_tag 关联表里出现的标签。
     * 一笔账单挂多个标签时，每个标签各计一次、金额各自全额计入（不摊分），
     * 因此各标签净额合计可能大于总支出；同一 (client_id, tag_id) 重复行先去重。
     */
    fun byTag(fromDay: Long, toDay: Long, type: Long, bookId: Long = 0): List<DrillRow> {
        val refunds = refundsOf(fromDay, toDay)
        val links = db.s2Queries.selectBillTags().executeAsList()
            .groupBy({ it.client_id }, { it.tag_id })
            .mapValues { (_, tagIds) -> tagIds.distinct() }
        return drill(fromDay, toDay, type, bookId)
            .flatMap { bill -> links[bill.client_id].orEmpty().map { tagId -> tagId to bill } }
            .groupBy({ it.first }) { it.second }
            .map { (tagId, items) ->
                DrillRow(
                    key = tagId,
                    cents = items.sumOf { bill -> netMoney(bill, refunds) },
                    count = items.size,
                )
            }
            .sortedByDescending { it.cents }
    }

    /** 一个标签下的账单，净额、按日期倒序。 */
    fun billsOfTag(fromDay: Long, toDay: Long, tagId: Long, type: Long, bookId: Long = 0): List<Bill> {
        val clients = db.s2Queries.selectBillTags().executeAsList()
            .filter { it.tag_id == tagId }
            .map { it.client_id }
            .toSet()
        return drill(fromDay, toDay, type, bookId)
            .filter { it.client_id in clients }
            .sortedByDescending { it.day }
    }

    private fun drill(fromDay: Long, toDay: Long, type: Long, bookId: Long): List<Bill> =
        db.billQueries.selectByRange(bookId, fromDay, toDay).executeAsList()
            .filter { it.status == 0L && it.type == type }

    private fun refundsOf(fromDay: Long, toDay: Long) =
        refundByBill(db.refundQueries.selectByRange(fromDay, toDay).executeAsList())
}
