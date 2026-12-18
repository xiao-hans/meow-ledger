package com.meow.ledger.shared.manage

import com.meow.ledger.shared.auto.billDayOf
import com.meow.ledger.shared.bills.BillsRepository
import com.meow.ledger.shared.bills.centsToYuan
import com.meow.ledger.shared.db.Bill
import com.meow.ledger.shared.db.Bill_remind
import com.meow.ledger.shared.db.Fixed_bill
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.network.SyncEngine
import kotlin.random.Random
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 周期编码对齐样本 RegularBill.getPeriod()：
 * - 0 + fixedDay 0 = 每天；0 + fixedDay 非 0 = 每个工作日（样本还排除节假日，KMP 无节假日数据）
 * - 1 = 每周（fixedDay 1..7）；2 = 每月（fixedDay 1..31）。样本没有「每年」。
 */
const val FIXED_DAILY = 0
const val FIXED_WEEKLY = 1
const val FIXED_MONTHLY = 2

/** 样本周期的可读标签，供 UI 列表与表单复用。 */
fun fixedPeriodLabel(fixedType: Long, fixedDay: Long): String = when {
    fixedType == FIXED_DAILY.toLong() && fixedDay == 0L -> "每天"
    fixedType == FIXED_DAILY.toLong() -> "每个工作日"
    fixedType == FIXED_WEEKLY.toLong() -> "每周"
    fixedType == FIXED_MONTHLY.toLong() -> "每月"
    else -> "周期"
}

/** 周期账：到日只提醒，确认后才入账。 */
class FixedBillRepository(private val db: MeowDatabase, private val sync: SyncEngine? = null) {
    fun all(): List<Fixed_bill> = db.fixedQueries.selectAll().executeAsList()

    fun one(id: String): Fixed_bill? = all().firstOrNull { it.id == id }

    fun save(
        desc: String,
        money: Long,
        billType: Long = 1L,
        fixedType: Long = FIXED_MONTHLY.toLong(),
        fixedDay: Long = 1L,
        notInBudget: Boolean = false,
        id: String = "",
        memberCateId: Long? = null,
        bookId: Long? = null,
        assetsId: Long? = null,
        tagIds: String? = null,
    ): Fixed_bill? {
        val now = currentTimeMillis()
        val old = if (id.isEmpty()) null else one(id) ?: return null
        val row = Fixed_bill(
            id = old?.id ?: newId(),
            member_cate_id = memberCateId?.takeIf { it > 0 } ?: old?.takeIf { it.type == billType }?.member_cate_id ?: if (billType == 2L) 101 else 9,
            money = money,
            type = billType,
            fixed_type = fixedType,
            fixed_day = when (fixedType) {
                // 样本口径：fixedType=0 时 fixedDay=0 是「每天」，非 0 是「每个工作日」。
                FIXED_DAILY.toLong() -> fixedDay.coerceAtLeast(0L)
                FIXED_WEEKLY.toLong() -> fixedDay.coerceIn(1L, 7L)
                else -> fixedDay.coerceIn(1L, 31L)
            },
            book_id = bookId?.takeIf { it > 0 } ?: old?.book_id ?: 1,
            assets_id = assetsId ?: old?.assets_id ?: 1,
            desc = desc.ifBlank { "周期账" },
            tag_ids = tagIds ?: old?.tag_ids ?: "",
            status = 1,
            not_in_budget = if (notInBudget) 1 else 0,
            next_execute_date = old?.next_execute_date ?: now,
            create_time = old?.create_time ?: now,
            update_time = now,
        )
        db.fixedQueries.upsert(row)
        if (old == null) enqueueCreate(row) else enqueueUpdate(row)
        return row
    }

    fun delete(id: String) {
        db.fixedQueries.deleteOne(id)
        enqueueDelete(id)
    }

    fun reminders(): List<Bill_remind> = db.fixedQueries.selectReminds().executeAsList()

    fun remindersOf(fixedBillId: String): List<Bill_remind> =
        reminders().filter { it.fixed_bill_id == fixedBillId }

    /** 本月已到点：只提示，不写账单。 */
    fun due(nowMillis: Long = currentTimeMillis()): List<Bill_remind> {
        val day = dayOfMonth(nowMillis)
        val hour = hourOfDay(nowMillis)
        return reminders().filter {
            it.enabled == 1L && it.day in 1..day && it.hour <= hour
        }
    }

    fun saveReminder(
        title: String,
        day: Long = 1L,
        hour: Long = 9L,
        fixedBillId: String = "",
    ): Bill_remind? {
        val text = title.trim()
        if (text.isEmpty()) return null
        val now = currentTimeMillis()
        val row = Bill_remind(
            id = newId(),
            title = text,
            time = "",
            day = day.coerceIn(1, 31),
            hour = hour.coerceIn(0, 23),
            fixed_bill_id = fixedBillId,
            repeat_type = 1,
            enabled = 1,
            create_time = now,
            update_time = now,
        )
        db.fixedQueries.upsertRemind(row)
        return row
    }

    fun deleteReminder(id: String) {
        db.fixedQueries.deleteRemind(id)
    }

    private fun newId(): String = "f${currentTimeMillis()}${Random.nextInt(1000, 9999)}"

    /** 到期周期账自动入账：source=5 周期，余额与埋点走 BillsRepository.saveWithBalance；幂等可重入。 */
    fun generateDueBills(nowMillis: Long = currentTimeMillis(), memberId: Long = 0L): Int {
        val bills = BillsRepository(db, sync)
        var created = 0
        all().filter { it.status == 1L }.forEach { fb ->
            var next = if (fb.next_execute_date > 0L) fb.next_execute_date else fb.create_time
            var guard = 0
            while (next in 1..nowMillis && guard < 120) {
                val period = periodKey(next)
                val clientId = "fixed-${fb.id}-$period"
                if (bills.get(memberId, clientId) == null) {
                    val bill = Bill(
                        member_id = memberId, client_id = clientId, money = fb.money, refund_money = 0, type = fb.type,
                        exchange = 0, book_id = fb.book_id, member_cate_id = fb.member_cate_id, currency = "CNY",
                        day = period, desc = fb.desc, not_in_budget = fb.not_in_budget, images = "",
                        update_date = nowMillis, create_date = nowMillis, status = 0,
                        to_assets_id = if (fb.type == 2L) fb.assets_id else 0,
                        from_assets_id = if (fb.type == 2L) 0 else fb.assets_id,
                        interest = 0, interest_reckon_type = 0, tag_ids = fb.tag_ids,
                        source = 5, import_id = 0L, repayment_day = 0,
                        local_create_time = nowMillis, local_update_time = nowMillis,
                        installment_plan_id = "", installment_num = 0, installment_money = 0, installment_interest = 0,
                    )
                    bills.saveWithBalance(bill)
                    created++
                }
                next = advancePeriod(next, fb.fixed_type, fb.fixed_day)
                guard++
            }
            if (guard >= 120) next = nowMillis + 1
            if (next != fb.next_execute_date) {
                db.fixedQueries.upsert(fb.copy(next_execute_date = next, update_time = nowMillis))
            }
        }
        return created
    }

    // ---------------------------------------------------------------- sync

    private fun enqueueWrite(path: String, payload: JsonObject, clientId: String) {
        val engine = sync ?: return
        engine.enqueue(path = path, method = "POST", payload = payload, clientId = clientId)
    }

    private fun enqueueCreate(row: Fixed_bill) {
        enqueueWrite(
            path = "Bills/CreateFixedBill",
            payload = fixedBillPayload(row, includeId = false),
            clientId = "fixed-${row.id}",
        )
    }

    private fun enqueueUpdate(row: Fixed_bill) {
        enqueueWrite(
            path = "Bills/UpdateFixedBill",
            payload = fixedBillPayload(row, includeId = true),
            clientId = "fixed-${row.id}",
        )
    }

    private fun enqueueDelete(id: String) {
        enqueueWrite(
            path = "Bills/DeleteFixedBill",
            payload = buildJsonObject { put("id", JsonPrimitive(id)) },
            clientId = "fixed-delete-$id",
        )
    }

    /** 字段集对齐 EndpointCatalog 的 Create/UpdateFixedBill；金额是元字符串。 */
    private fun fixedBillPayload(row: Fixed_bill, includeId: Boolean): JsonObject = buildJsonObject {
        // 本地 id 是 f... 字符串，服务端期待 long；本批不建映射，真实后端会拒 update/delete，见批次报告。
        if (includeId) put("id", JsonPrimitive(row.id))
        put("memberId", JsonPrimitive(LOCAL_MEMBER_ID.toString()))
        put("money", JsonPrimitive(centsToYuan(row.money)))
        put("billBookId", JsonPrimitive(row.book_id.toString()))
        put("memberCateId", JsonPrimitive(row.member_cate_id.toString()))
        put("billType", JsonPrimitive(row.type.toString()))
        put("fromFundAccountId", JsonPrimitive((if (row.type == 2L) 0L else row.assets_id).toString()))
        put("toFundAccountId", JsonPrimitive((if (row.type == 2L) row.assets_id else 0L).toString()))
        put("interest", JsonPrimitive("0"))
        put("interestReckonType", JsonPrimitive("0"))
        put("notInBudget", JsonPrimitive(boolText(row.not_in_budget == 1L)))
        put("currency", JsonPrimitive("CNY"))
        put("tagIds", JsonPrimitive(row.tag_ids))
        put("fixedType", JsonPrimitive(row.fixed_type.toString()))
        put("fixedDay", JsonPrimitive(row.fixed_day.toString()))
        put("desc", JsonPrimitive(row.desc))
        put("startDate", JsonPrimitive(isoDateTime(row.next_execute_date)))
        put("endDate", JsonPrimitive(""))
    }

    private fun boolText(value: Boolean): String = if (value) "true" else "false"

    private fun isoDateTime(millis: Long): String {
        val day = billDayOf(millis)
        val seconds = ((millis / 1000) % 86_400).let { if (it < 0) it + 86_400 else it }
        fun two(value: Long): String = value.toString().padStart(2, '0')
        return "${day / 10_000}-${two(day / 100 % 100)}-${two(day % 100)} " +
            "${two(seconds / 3600)}:${two(seconds / 60 % 60)}:${two(seconds % 60)}"
    }
}

private fun currentTimeMillis(): Long = System.currentTimeMillis()

/** 与账单 day 字段同一口径（Auto.kt 的 billDayOf）：yyyyMMdd，JVM 可测。 */
internal fun dayOfMonth(millis: Long): Long = billDayOf(millis) % 100

internal fun hourOfDay(millis: Long): Long =
    ((millis / 3_600_000L) % 24L).let { if (it < 0) it + 24L else it }

private fun isLeap(year: Int): Boolean = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)

/** yyyyMMdd 期次键，同时是自动入账幂等 client_id 的一部分。 */
internal fun periodKey(millis: Long): Long = billDayOf(millis)

/** yyyyMMdd → (年, 月, 日)。 */
private fun ymdOf(day: Long): Triple<Int, Int, Int> =
    Triple((day / 10_000).toInt(), (day / 100 % 100).toInt(), (day % 100).toInt())

/**
 * yyyyMMdd → 当日 00:00 的 millis。
 * 不复用 Plans.kt 的 dayToMillis：那个函数的 era 计算是错的（少除以 400），
 * 此前无人调用所以一直没暴露，本批首次使用会算出 2032 年。
 */
private fun localDayMillis(day: Long): Long {
    val (y, m, d) = ymdOf(day)
    return ymdToMillis(y, m, d)
}

/** 该日 00:00 对应的 serial day（1970-01-01 = 0）。 */
private fun serialDayOf(millis: Long): Long = localDayMillis(billDayOf(millis)) / 86_400_000L

/** 周几：0=周日 … 6=周六。 */
private fun weekdayOf(serial: Long): Int = (((serial + 4L) % 7L + 7L) % 7L).toInt()

/**
 * 推进到下一期应执行时间，语义对齐样本 RegularBill.getPeriod()：
 * - 每天（fixedType=0, fixedDay=0）：+1 天
 * - 每个工作日（fixedType=0, fixedDay 非 0）：+1 天并跳过周六/周日
 * - 每周：+7 天（保持周几）
 * - 每月：按 fixed_day 收敛到当月长度（31→2 月 28/29；2/29 跨平年→2/28，不溢出到 3/1）
 */
internal fun advancePeriod(millis: Long, fixedType: Long, fixedDay: Long): Long {
    val day = billDayOf(millis)
    return when (fixedType) {
        FIXED_DAILY.toLong() -> when {
            fixedDay == 0L -> localDayMillis(day) + 86_400_000L
            else -> {
                var serial = serialDayOf(millis) + 1L
                while (weekdayOf(serial) == 0 || weekdayOf(serial) == 6) serial += 1L
                serial * 86_400_000L
            }
        }
        FIXED_WEEKLY.toLong() -> millis + 7L * 86_400_000L
        FIXED_MONTHLY.toLong() -> {
            val (year, month, dom) = ymdOf(day)
            val want = fixedDay.coerceIn(1L, 31L).toInt()
            var ny = year
            var nm = month
            if (dom >= want.coerceAtMost(monthLength(year, month))) {
                if (nm == 12) { ny += 1; nm = 1 } else nm += 1
            }
            ymdToMillis(ny, nm, want.coerceAtMost(monthLength(ny, nm)))
        }
        else -> localDayMillis(day) + 86_400_000L
    }
}

internal fun millisToYmd(millis: Long): Triple<Int, Int, Int> {
    val days = millis / 86_400_000
    var year = 1970
    var left = days
    while (true) {
        val yearDays = if (isLeap(year)) 366L else 365L
        if (left < yearDays) break
        left -= yearDays
        year += 1
    }
    val lengths = intArrayOf(31, if (isLeap(year)) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
    var month = 1
    for (length in lengths) {
        if (left < length) break
        left -= length
        month += 1
    }
    return Triple(year, month, (left + 1).toInt())
}

internal fun ymdToMillis(year: Int, month: Int, day: Int): Long {
    var days = 0L
    for (y in 1970 until year) days += if (isLeap(y)) 366L else 365L
    val lengths = intArrayOf(31, if (isLeap(year)) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
    for (m in 1 until month) days += lengths[m - 1]
    days += day - 1
    return days * 86_400_000L
}

internal fun monthLength(year: Int, month: Int): Int =
    intArrayOf(31, if (isLeap(year)) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)[month - 1]