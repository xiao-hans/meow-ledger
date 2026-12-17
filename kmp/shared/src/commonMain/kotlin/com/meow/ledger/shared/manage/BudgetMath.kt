package com.meow.ledger.shared.manage

/**
 * [month]（yyyyMM）从 [today]（yyyyMMdd）算起还剩几天，含今天。
 *
 * - today 在 month 之前：整月天数。
 * - today 在 month 之内：含今天到月末。
 * - today 在 month 之后：0，表示这个月已经过去，没有可分配的天数。
 */
fun remainingDays(month: Long, today: Long): Int {
    val todayMonth = today / 100
    return when {
        todayMonth < month -> daysInMonth(month)
        todayMonth > month -> 0
        else -> {
            val day = (today % 100).toInt().coerceIn(1, daysInMonth(month))
            daysInMonth(month) - day + 1
        }
    }
}

/** 剩余额度按天摊。天数 <= 0 时返回 null，不除零；结果为负表示已经超支。 */
fun dailyAvailable(remaining: Long, days: Int): Long? = if (days <= 0) null else remaining / days

private fun daysInMonth(month: Long): Int {
    val year = (month / 100).toInt()
    return when ((month % 100).toInt()) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
        else -> 30
    }
}
