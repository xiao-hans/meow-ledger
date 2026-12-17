package com.meow.ledger.shared.auto

import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.bills.TYPE_INCOME
import com.meow.ledger.shared.bills.TYPE_TRANSFER
import com.meow.ledger.shared.db.Auto_event

/** 待确认队列的筛选、分组、汇总与日期解析。全部纯函数，JVM 可测。 */

/** 来源在筛选条里的固定顺序：通知 → 无障碍 → 截屏 → OCR。 */
private val SOURCE_ORDER = listOf(SOURCE_NOTIFICATION, SOURCE_ACCESSIBILITY, SOURCE_SCREENSHOT, SOURCE_OCR)

/** 来源筛选；null 或空白表示全部。 */
fun filterPending(events: List<Auto_event>, source: String?): List<Auto_event> =
    if (source.isNullOrBlank()) events else events.filter { it.source == source }

/** 队列里出现过的来源，按固定顺序排列；未知来源排在最后。 */
fun pendingSources(events: List<Auto_event>): List<String> {
    val present = events.map { it.source }.toSet()
    val known = SOURCE_ORDER.filter { it in present }
    val unknown = present.filter { it !in SOURCE_ORDER }.sorted()
    return known + unknown
}

/** 一天的分组：组内保持传入顺序，金额单位是分。 */
data class PendingDay(
    val day: Long,
    val events: List<Auto_event>,
    val expense: Long,
    val income: Long,
    val transfer: Long,
)

/** 按 occurred_at 的 yyyyMMdd 倒序分组；组内顺序不变。 */
fun groupPendingByDay(events: List<Auto_event>): List<PendingDay> =
    events.groupBy { billDayOf(it.occurred_at) }
        .toSortedMap(compareByDescending { it })
        .map { (day, group) ->
            PendingDay(
                day = day,
                events = group,
                expense = group.filter { it.type == TYPE_EXPENSE }.sumOf { it.money },
                income = group.filter { it.type == TYPE_INCOME }.sumOf { it.money },
                transfer = group.filter { it.type == TYPE_TRANSFER }.sumOf { it.money },
            )
        }

/**
 * 疑似重复：同商户 + 同金额 + 同一天出现多条。
 * 金额为 0 的条目不算重复（那类由 UI 单独标「金额待补充」）。
 */
fun duplicatePendingIds(events: List<Auto_event>): Set<String> =
    events.filter { it.money > 0 }
        .groupBy { Triple(it.merchant, it.money, billDayOf(it.occurred_at)) }
        .filterValues { it.size > 1 }
        .values
        .flatten()
        .map { it.id }
        .toSet()

/** 日期输入 `yyyy-MM-dd` 或 `yyyyMMdd` → 整数 day；非法返回 null。 */
fun parseDayInput(text: String): Long? {
    val trimmed = text.trim()
    val parts = when {
        trimmed.length == 10 && trimmed[4] == '-' && trimmed[7] == '-' ->
            listOf(trimmed.substring(0, 4), trimmed.substring(5, 7), trimmed.substring(8, 10))
        trimmed.length == 8 && trimmed.all { it.isDigit() } ->
            listOf(trimmed.substring(0, 4), trimmed.substring(4, 6), trimmed.substring(6, 8))
        else -> return null
    }
    val year = parts[0].toIntOrNull() ?: return null
    val month = parts[1].toIntOrNull() ?: return null
    val day = parts[2].toIntOrNull() ?: return null
    if (year < 1900 || year > 2999) return null
    if (month !in 1..12) return null
    if (day < 1 || day > daysInMonth(year, month)) return null
    return year * 10000L + month * 100L + day
}

private fun daysInMonth(year: Int, month: Int): Int = when (month) {
    1, 3, 5, 7, 8, 10, 12 -> 31
    4, 6, 9, 11 -> 30
    2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
    else -> 0
}
