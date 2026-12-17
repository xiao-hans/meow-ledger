package com.meow.ledger.shared.manage

import com.meow.ledger.shared.bills.BillsRepository
import com.meow.ledger.shared.db.Assets
import com.meow.ledger.shared.db.Bill
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.network.SyncEngine
import com.meow.ledger.shared.stats.validStatsDay
import com.meow.ledger.shared.stats.todayAsDay
import kotlin.math.abs
import kotlin.random.Random

/**
 * 借贷账户：借入 / 借出各建一个 `ASSET_CLASS_LOAN` 账户，余额由账单驱动。
 *
 * 符号约定：账户余额为负表示「待还」（借入），为正表示「待收」（借出）。
 * 账单类型沿用样本：12 借出、13 借入、14 收款、15 还款、6 追加借入、7 追加借出。
 */
class LoanRepository(private val db: MeowDatabase, private val sync: SyncEngine? = null) {

    /** 新建借入账户：借条余额 −money，现金账户 +money。 */
    fun borrowIn(
        name: String,
        money: Long,
        borrowDay: Long,
        repayDay: Long,
        cashAssetId: Long = 0L,
        desc: String = "",
    ): Assets? = createLoan(
        name = name,
        money = money,
        borrowDay = borrowDay,
        repayDay = repayDay,
        cashAssetId = cashAssetId,
        desc = desc,
        typeId = ASSET_TYPE_BORROW_IN,
        billType = 13L,
        loanIsSource = true,
    )

    /** 新建借出账户：借条余额 +money，现金账户 −money。 */
    fun lendOut(
        name: String,
        money: Long,
        borrowDay: Long,
        repayDay: Long,
        cashAssetId: Long = 0L,
        desc: String = "",
    ): Assets? = createLoan(
        name = name,
        money = money,
        borrowDay = borrowDay,
        repayDay = repayDay,
        cashAssetId = cashAssetId,
        desc = desc,
        typeId = ASSET_TYPE_BORROW_OUT,
        billType = 12L,
        loanIsSource = false,
    )

    /** 追加借入：欠款增加，现金增加。 */
    fun addBorrow(loanId: Long, money: Long, day: Long, cashAssetId: Long = 0L): Bill? =
        addLoanBill(loanId, money, day, cashAssetId, billType = 6L, loanIsSource = true)

    /** 追加借出：应收增加，现金减少。 */
    fun addLend(loanId: Long, money: Long, day: Long, cashAssetId: Long = 0L): Bill? =
        addLoanBill(loanId, money, day, cashAssetId, billType = 7L, loanIsSource = false)

    /** 还款：欠款减少，现金减少；利息按 [interestReckon] 决定从哪一头扣。 */
    fun repay(
        loanId: Long,
        money: Long,
        day: Long,
        cashAssetId: Long,
        interest: Long = 0L,
        interestReckon: Long = 1L,
    ): Bill? = settle(loanId, money, day, cashAssetId, interest, interestReckon, billType = 15L)

    /** 收款：应收减少，现金增加。 */
    fun collect(
        loanId: Long,
        money: Long,
        day: Long,
        cashAssetId: Long,
        interest: Long = 0L,
        interestReckon: Long = 2L,
    ): Bill? = settle(loanId, money, day, cashAssetId, interest, interestReckon, billType = 14L)

    /** 结清：把剩余待还/待收一次性写成账单；已清零返回 null。 */
    fun clear(loanId: Long): Bill? {
        val loan = loanOf(loanId) ?: return null
        val remaining = abs(loan.balance_cents)
        if (remaining == 0L) return null
        return if (loan.balance_cents < 0) {
            repay(loanId, remaining, todayAsDay(), cashAssetId = 0L)
        } else {
            collect(loanId, remaining, todayAsDay(), cashAssetId = 0L)
        }
    }

    /** 待还 / 待收金额，永远为非负。 */
    fun outstanding(loanId: Long): Long = abs(loanOf(loanId)?.balance_cents ?: 0L)

    /** 未来 [days] 天内到期的借款账户，按还款日升序；无还款日的不返回。 */
    fun upcoming(days: Int = 30, today: Long = todayAsDay()): List<Assets> {
        val limit = shiftDay(today, days.coerceAtLeast(0))
        return db.assetQueries.selectAll().executeAsList()
            .filter { classOf(it) == ASSET_CLASS_LOAN }
            .filter { it.repayment_date in today..limit }
            .sortedBy { it.repayment_date }
    }

    private fun createLoan(
        name: String,
        money: Long,
        borrowDay: Long,
        repayDay: Long,
        cashAssetId: Long,
        desc: String,
        typeId: Long,
        billType: Long,
        loanIsSource: Boolean,
    ): Assets? {
        require(money > 0) { "金额必须大于 0" }
        val type = ASSET_TYPES.first { it.id == typeId }
        val now = System.currentTimeMillis()
        val id = (db.assetQueries.selectEvery().executeAsList().maxOfOrNull { it.id } ?: 0L) + 1
        val row = Assets(
            id = id,
            type_id = type.id,
            type = type.classId,
            type_name = type.key,
            type_title = type.title,
            name = name.ifBlank { if (loanIsSource) "借入" else "借出" },
            desc = desc,
            icon = "loan",
            currency = "CNY",
            create_date = now,
            update_date = now,
            credit_line = 0,
            repayment_date = repayDay,
            statement_date = borrowDay,
            is_remind = 1,
            is_total_assets = 1,
            is_next_bills = 0,
            status = 1,
            balance_cents = 0,
        )
        val cash = visibleCash(cashAssetId)
        db.transaction {
            db.assetQueries.upsert(row)
            val bill = loanBill(row.id, money, borrowDay, billType, loanIsSource, cash, desc)
            BillsRepository(db, sync).saveWithBalance(bill)
        }
        AssetRepository(db, sync).enqueueCreate(row)
        return row
    }

    private fun addLoanBill(
        loanId: Long,
        money: Long,
        day: Long,
        cashAssetId: Long,
        billType: Long,
        loanIsSource: Boolean,
    ): Bill? {
        require(money > 0) { "金额必须大于 0" }
        val loan = loanOf(loanId) ?: return null
        val cash = visibleCash(cashAssetId)
        val bill = loanBill(loan.id, money, day, billType, loanIsSource, cash, "")
        db.transaction { BillsRepository(db, sync).saveWithBalance(bill) }
        return bill
    }

    private fun settle(
        loanId: Long,
        money: Long,
        day: Long,
        cashAssetId: Long,
        interest: Long,
        interestReckon: Long,
        billType: Long,
    ): Bill? {
        require(money > 0) { "金额必须大于 0" }
        require(interest >= 0) { "利息不能为负" }
        val loan = loanOf(loanId) ?: return null
        if (money + interest > outstanding(loanId)) {
            throw IllegalArgumentException("还款金额不能超过待还金额")
        }
        val cash = visibleCash(cashAssetId)
        // 还款（15）从现金转回借条，收款（14）从借条转到现金。
        val loanIsSource = billType == 14L
        val bill = loanBill(loan.id, money, day, billType, loanIsSource, cash, "").copy(
            interest = interest,
            interest_reckon_type = if (interest == 0L) 0L else interestReckon,
        )
        db.transaction { BillsRepository(db, sync).saveWithBalance(bill) }
        return bill
    }

    /**
     * `loanIsSource = true`：借条是转出方（余额变负），现金是转入方。
     * `loanIsSource = false`：现金是转出方，借条是转入方（余额变正）。
     */
    private fun loanBill(
        loanId: Long,
        money: Long,
        day: Long,
        type: Long,
        loanIsSource: Boolean,
        cashAssetId: Long,
        desc: String,
    ): Bill {
        val now = System.currentTimeMillis()
        return Bill(
            member_id = LOCAL_MEMBER_ID,
            client_id = "loan-$loanId-$type-${Random.nextLong()}",
            money = money,
            refund_money = 0,
            type = type,
            exchange = 0,
            book_id = DEFAULT_BOOK_ID,
            member_cate_id = 0,
            currency = "CNY",
            day = day,
            desc = desc,
            not_in_budget = 0,
            images = "",
            update_date = now,
            create_date = now,
            status = 0,
            to_assets_id = if (loanIsSource) cashAssetId else loanId,
            from_assets_id = if (loanIsSource) loanId else cashAssetId,
            interest = 0,
            interest_reckon_type = 0,
            tag_ids = "",
            source = 0,
            import_id = 0,
            repayment_day = 0,
            local_create_time = now,
            local_update_time = now,
            installment_plan_id = "",
            installment_num = 0,
            installment_money = 0,
            installment_interest = 0,
        )
    }

    private fun loanOf(loanId: Long): Assets? {
        if (loanId <= 0L) return null
        val row = db.assetQueries.selectOne(loanId).executeAsOneOrNull() ?: return null
        return row.takeIf { classOf(it) == ASSET_CLASS_LOAN }
    }

    /** 资金账户必须存在且可见，否则只动借条账户。 */
    private fun visibleCash(cashAssetId: Long): Long {
        if (cashAssetId <= 0L) return 0L
        val row = db.assetQueries.selectOne(cashAssetId).executeAsOneOrNull() ?: return 0L
        return if (row.status == 1L) cashAssetId else 0L
    }
}

/**
 * `yyyyMMdd` 整数按真实日历加减 [offset] 天，跨月跨年自动进位/退位。
 * 非法日期或结果超出 19700101..29991231 时原样返回，不抛异常。
 */
internal fun shiftDay(day: Long, offset: Int): Long {
    if (!validStatsDay(day)) return day
    val year = (day / 10000).toInt()
    val month = (day / 100 % 100).toInt()
    val date = (day % 100).toInt()
    val (newYear, newMonth, newDate) = civilFromDays(daysFromCivil(year, month, date) + offset)
    val result = newYear.toLong() * 10000 + newMonth * 100 + newDate
    return if (result in 19700101L..29991231L) result else day
}

/** 公历日期转「1970-01-01 起的天数」，纯整数算法，不依赖 java.time。 */
private fun daysFromCivil(year: Int, month: Int, date: Int): Long {
    val y = if (month <= 2) year - 1 else year
    val era = (if (y >= 0) y else y - 399) / 400
    val yearOfEra = y - era * 400
    val dayOfYear = (153 * (if (month > 2) month - 3 else month + 9) + 2) / 5 + date - 1
    val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
    return era * 146097L + dayOfEra - 719468L
}

/** [daysFromCivil] 的逆运算。 */
private fun civilFromDays(serial: Long): Triple<Int, Int, Int> {
    val z = serial + 719468
    val era = (if (z >= 0) z else z - 146096) / 146097
    val dayOfEra = z - era * 146097
    val yearOfEra = (dayOfEra - dayOfEra / 1460 + dayOfEra / 36524 - dayOfEra / 146096) / 365
    val year = yearOfEra + era * 400
    val dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
    val monthPart = (5 * dayOfYear + 2) / 153
    val date = dayOfYear - (153 * monthPart + 2) / 5 + 1
    val month = if (monthPart < 10) monthPart + 3 else monthPart - 9
    return Triple((if (month <= 2) year + 1 else year).toInt(), month.toInt(), date.toInt())
}
