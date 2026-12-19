package com.meow.ledger.ui.bills

import com.meow.ledger.shared.bills.TYPE_INCOME
import com.meow.ledger.shared.bills.TYPE_TRANSFER
import com.meow.ledger.shared.manage.BILL_TYPE_CREDIT_REPAYMENT
import com.meow.ledger.shared.manage.BILL_TYPE_MUTUAL_TRANSFER

private val NEUTRAL_TRANSFER_TYPES = setOf(
    TYPE_TRANSFER,
    BILL_TYPE_MUTUAL_TRANSFER,
    BILL_TYPE_CREDIT_REPAYMENT,
    6L, 7L, 8L, 12L, 13L, 14L, 15L,
)

/** 账单类型文案按 bill.type 优先，不能让保留分类的旧名字盖掉账户语义。 */
fun billTypeTitle(type: Long): String = when (type) {
    TYPE_INCOME -> "收入"
    BILL_TYPE_MUTUAL_TRANSFER -> "账户互转"
    BILL_TYPE_CREDIT_REPAYMENT -> "信用还款"
    else -> "支出"
}

fun billTypeGlyphOf(type: Long): String = when (type) {
    TYPE_INCOME -> "收"
    BILL_TYPE_MUTUAL_TRANSFER -> "转"
    BILL_TYPE_CREDIT_REPAYMENT -> "还"
    else -> "支"
}

fun billAmountSignOf(type: Long): String = when (type) {
    TYPE_INCOME -> "+"
    in NEUTRAL_TRANSFER_TYPES -> ""
    else -> "-"
}

fun billAmountIsNeutral(type: Long): Boolean = type in NEUTRAL_TRANSFER_TYPES

fun billCategoryTitle(type: Long, categoryName: String): String = when (type) {
    BILL_TYPE_MUTUAL_TRANSFER, BILL_TYPE_CREDIT_REPAYMENT -> billTypeTitle(type)
    else -> categoryName
}
