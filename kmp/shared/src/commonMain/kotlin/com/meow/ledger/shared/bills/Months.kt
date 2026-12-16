package com.meow.ledger.shared.bills

/**
 * 月份（yyyyMM）加减 offset 个月，跨年自动进位/退位。
 * 非法月份原样夹到 197001..299912，不抛异常。
 */
fun shiftMonth(month: Int, offset: Int): Int {
    val year = month / 100
    val mon = month % 100
    if (year < 1970 || mon !in 1..12) return month.coerceIn(197001, 299912)
    val serial = year * 12 + mon - 1 + offset
    return (serial / 12 * 100 + serial % 12 + 1).coerceIn(197001, 299912)
}
