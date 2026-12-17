package com.meow.ledger.shared.bills

/** 账本自定义月周期的闭区间，两端都是 yyyyMMdd 整数。 */
data class MonthPeriod(val from: Long, val to: Long)

/** 把月起始日夹到 1..31；0 视为 1（自然月）。 */
fun normalizeMonthStartDate(day: Int): Int = day.coerceIn(1, 31)

/** 该月天数；month 非 yyyyMM 时按 31 处理，不抛异常。 */
fun daysInMonth(month: Int): Int {
    val year = month / 100
    val mon = month % 100
    if (mon !in 1..12) return 31
    return when (mon) {
        2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }
}

/**
 * 逻辑月的日区间闭区间。
 * startDate == 1 → 当月 1 日..当月最后一天（与旧硬编码窗口等价）。
 * startDate > 1  → 当月 min(startDate, 当月天数)..次月 min(startDate, 次月天数)-1。
 * month 非 yyyyMM（含 202613 这类月份越界）→ 退回 month*100+1..month*100+31，不抛异常。
 */
fun monthPeriod(month: Int, monthStartDate: Int = 1): MonthPeriod {
    val start = normalizeMonthStartDate(monthStartDate)
    if (month !in 197001..299912 || month % 100 !in 1..12) {
        val base = month.toLong() * 100
        return MonthPeriod(base + 1, base + 31)
    }
    val currentDays = daysInMonth(month)
    if (start == 1) return MonthPeriod(month.toLong() * 100 + 1, month.toLong() * 100 + currentDays)
    val from = month.toLong() * 100 + minOf(start, currentDays)
    val nextMonth = shiftMonth(month, 1)
    val nextDays = daysInMonth(nextMonth)
    val to = nextMonth.toLong() * 100 + maxOf(1, minOf(start, nextDays) - 1)
    return MonthPeriod(from, to)
}

/**
 * day 归属的逻辑月（yyyyMM）。
 * d < min(startDate, 当月天数) → 退回上一个月，否则当月。
 * day 非 yyyyMMdd → 退回 day / 100，不抛异常。
 */
fun logicalMonthOf(day: Long, monthStartDate: Int = 1): Int {
    val month = (day / 100).toInt()
    if (day !in 19700101..29991231 || month % 100 !in 1..12) return month
    val start = normalizeMonthStartDate(monthStartDate)
    val startDay = minOf(start, daysInMonth(month))
    return if (day % 100 < startDay) shiftMonth(month, -1) else month
}

/**
 * 逻辑 month 还剩几天（含今天）。
 * today 落在周期内 → (today..to) 的天数 + 1；today 早于周期 → 整段天数；晚于周期 → 0。
 */
fun remainingDays(month: Long, today: Long, monthStartDate: Int = 1): Int {
    val period = monthPeriod(month.toInt(), monthStartDate)
    return when {
        today < period.from -> (daySerial(period.to) - daySerial(period.from) + 1).toInt()
        today <= period.to -> (daySerial(period.to) - daySerial(today) + 1).toInt()
        else -> 0
    }
}

/** Howard Hinnant days-from-civil：把 yyyyMMdd 映射为连续日序号，只用于日差。 */
private fun daySerial(day: Long): Long {
    val year = day / 10000
    val mon = day / 100 % 100
    val dom = day % 100
    val adjustedYear = year - if (mon <= 2) 1 else 0
    val era = if (adjustedYear >= 0) adjustedYear else adjustedYear - 399
    val yearOfEra = adjustedYear - era * 400
    val monthPrime = mon + if (mon > 2) -3 else 9
    val dayOfYear = (153 * monthPrime + 2) / 5 + dom - 1
    val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
    return era * 146097 + dayOfEra - 719468
}
