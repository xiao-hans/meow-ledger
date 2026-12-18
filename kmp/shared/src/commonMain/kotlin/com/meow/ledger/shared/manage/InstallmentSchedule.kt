package com.meow.ledger.shared.manage

import com.meow.ledger.shared.auto.billDayOf

private const val DAY_MILLIS = 86_400_000L

/**
 * 分期的到期日：从 [startMillis] 起每月同一日，UTC 口径。
 * 锚日取起始日的「日号」，遇小月夹到月末（1/31 → 2/28，闰年 2/29），
 * 后续月份仍按原锚日推进，不会逐月漂到 2/28。
 */
fun installmentSchedule(
    startMillis: Long,
    totalCount: Long,
): List<Long> {
    val count = totalCount.coerceAtLeast(0L)
    if (count == 0L || startMillis <= 0L) return emptyList()
    return (0L until count).map { step ->
        planCycleOffsetMillis(PLAN_CYCLE_MONTH, startMillis, step)
    }
}

/** 到期日不晚于 [nowMillis] 当日 23:59:59.999 的期数。 */
fun executedCountAt(
    schedule: List<Long>,
    nowMillis: Long,
): Long {
    if (nowMillis <= 0L) return 0L
    val endOfToday = dayToMillis(billDayOf(nowMillis)) + DAY_MILLIS - 1L
    return schedule.count { it <= endOfToday }.toLong()
}

/** 样本 InstallmentItemReq.executedDate 用的 "yyyy-MM-dd" 文本。 */
fun installmentExecutedDate(executeMillis: Long): String {
    if (executeMillis <= 0L) return ""
    val day = billDayOf(executeMillis)

    fun two(value: Long) = value.toString().padStart(2, '0')
    return "${day / 10_000}-${two(day / 100 % 100)}-${two(day % 100)}"
}
