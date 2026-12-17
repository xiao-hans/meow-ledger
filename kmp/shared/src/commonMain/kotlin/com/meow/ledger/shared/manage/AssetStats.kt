package com.meow.ledger.shared.manage

import com.meow.ledger.shared.bills.assetDeltas
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.stats.todayAsDay
import kotlin.math.abs
import kotlin.math.roundToInt

/** 一个大类的净资产合计。`pct` 为占净资产绝对值的整数百分比。 */
data class AssetClassTotal(
    val classId: Long,
    val title: String,
    val cents: Long,
    val count: Int,
    val pct: Int,
)

/** 净资产总览：净值、正资产、总负债与大类拆分。 */
data class AssetNetWorth(
    val netCents: Long,
    val positiveCents: Long,
    val debtCents: Long,
    val byClass: List<AssetClassTotal>,
)

/** 某一天的净资产。 */
data class AssetTrendPoint(val day: Long, val netCents: Long)

class AssetStatsRepository(private val db: MeowDatabase) {

    /**
     * 只统计 `status == 1` 且 `is_total_assets == 1` 的账户；
     * 负债以负数计入净值，`debtCents` 另给绝对值。
     */
    fun netWorth(): AssetNetWorth {
        val counted = db.assetQueries.selectAll().executeAsList()
            .filter { it.is_total_assets == 1L }
        val positive = counted.filter { it.balance_cents > 0 }.sumOf { it.balance_cents }
        val debt = counted.filter { it.balance_cents < 0 }.sumOf { -it.balance_cents }
        val totalAbs = counted.sumOf { abs(it.balance_cents) }
        val byClass = CLASS_ORDER.mapNotNull { classId ->
            val rows = counted.filter { classOf(it) == classId }
            if (rows.isEmpty()) return@mapNotNull null
            val cents = rows.sumOf { it.balance_cents }
            val pct = if (totalAbs == 0L) 0 else (abs(cents) * 100.0 / totalAbs).roundToInt()
            AssetClassTotal(classId, classTitle(classId), cents, rows.size, pct)
        }
        return AssetNetWorth(
            netCents = counted.sumOf { it.balance_cents },
            positiveCents = positive,
            debtCents = debt,
            byClass = byClass,
        )
    }

    /**
     * 最近 [days] 天的净资产，按天升序、含今天。
     * 末点等于 [netWorth]，历史点由账单反推：`net(d-1) = net(d) - 当天变动`。
     */
    fun trend(days: Int = 30, today: Long = todayAsDay()): List<AssetTrendPoint> {
        val span = days.coerceIn(1, 365)
        val countedIds = db.assetQueries.selectAll().executeAsList()
            .filter { it.is_total_assets == 1L }
            .map { it.id }
            .toSet()
        val daily = mutableMapOf<Long, Long>()
        db.billQueries.selectAll().executeAsList().forEach { bill ->
            val delta = assetDeltas(bill).sumOf { (id, cents) -> if (id in countedIds) cents else 0L }
            if (delta != 0L) daily[bill.day] = (daily[bill.day] ?: 0L) + delta
        }
        var net = netWorth().netCents
        val points = ArrayList<AssetTrendPoint>(span)
        var day = today
        points += AssetTrendPoint(day, net)
        repeat(span - 1) {
            net -= daily[day] ?: 0L
            day = previousDay(day)
            points += AssetTrendPoint(day, net)
        }
        return points.asReversed()
    }
}

/** 信用卡下一月度周期还款日：`dayOfMonth` 只接受 1–28，其它返回 null。 */
fun nextCycleDay(dayOfMonth: Long, today: Long): Long? {
    if (dayOfMonth !in 1L..28L) return null
    val year = (today / 10000).toInt()
    val month = (today / 100 % 100).toInt()
    if (month !in 1..12) return null
    val candidate = year * 10000L + month * 100L + dayOfMonth
    if (candidate >= today) return candidate
    return if (month == 12) {
        (year + 1) * 10000L + 100L + dayOfMonth
    } else {
        year * 10000L + (month + 1) * 100L + dayOfMonth
    }
}

private val CLASS_ORDER = listOf(ASSET_CLASS_FUND, ASSET_CLASS_CREDIT, ASSET_CLASS_RECHARGE, ASSET_CLASS_LOAN)

private fun classTitle(classId: Long): String = when (classId) {
    ASSET_CLASS_CREDIT -> "信用"
    ASSET_CLASS_RECHARGE -> "充值"
    ASSET_CLASS_LOAN -> "借款"
    else -> "资金"
}

private fun previousDay(day: Long): Long {
    val year = (day / 10000).toInt()
    val month = (day / 100 % 100).toInt()
    val date = (day % 100).toInt()
    if (date > 1) return day - 1
    if (month > 1) {
        val prevMonth = month - 1
        return year * 10000L + prevMonth * 100L + daysInMonth(year, prevMonth)
    }
    return (year - 1) * 10000L + 1231L
}

private fun daysInMonth(year: Int, month: Int): Int = when (month) {
    2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
    4, 6, 9, 11 -> 30
    else -> 31
}
