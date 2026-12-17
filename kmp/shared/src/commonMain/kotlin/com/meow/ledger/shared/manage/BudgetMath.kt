package com.meow.ledger.shared.manage

/**
 * [month]（yyyyMM）从 [today]（yyyyMMdd）算起还剩几天，含今天。
 *
 * - today 在 month 之前：整月天数。
 * - today 在 month 之内：含今天到月末。
 * - today 在 month 之后：0，表示这个月已经过去，没有可分配的天数。
 */
fun remainingDays(month: Long, today: Long, monthStartDate: Int = 1): Int =
    com.meow.ledger.shared.bills.remainingDays(month, today, monthStartDate)

/** 剩余额度按天摊。天数 <= 0 时返回 null，不除零；结果为负表示已经超支。 */
fun dailyAvailable(remaining: Long, days: Int): Long? = if (days <= 0) null else remaining / days
