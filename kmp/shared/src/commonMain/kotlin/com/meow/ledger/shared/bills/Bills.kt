package com.meow.ledger.shared.bills

import com.meow.ledger.shared.db.Bill
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.manage.AccountRepository
import com.meow.ledger.shared.manage.TagRepository
import com.meow.ledger.shared.network.SyncEngine
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

const val TYPE_EXPENSE = 1L
const val TYPE_INCOME = 2L
const val TYPE_TRANSFER = 3L

/**
 * bill.source 的唯一口径，对齐样本 `Bill.getSourceStr()`
 * （`jadx_out/sources/com/android/miaoa/achai/entity/bill/Bill.java:349`）。
 * KMP 旧自创枚举 0手工/1通知/2截屏/3OCR/4导入/5周期 已废弃，
 * 老库数据由 `migrations/7.sqm` 重写为新编码。
 */
const val SOURCE_MANUAL = 0L              // 手动记账（样本 default）
const val SOURCE_AUTO = 1L                // 自动记账：通知
const val SOURCE_IMPORT = 2L              // 导入账单
const val SOURCE_FIXED = 3L               // 周期账（定时记账）
const val SOURCE_SAVE = 4L                // 存钱账单
const val SOURCE_AUTO_ACCESSIBILITY = 5L  // 自动记账：无障碍（样本与 1 同文案）
const val SOURCE_SCREENSHOT = 6L          // 截屏记账
const val SOURCE_OCR = 7L                 // 识图记账（样本 8 同义）
const val SOURCE_INSTALLMENT = 9L         // 消费分期（样本 10 同义）
const val SOURCE_INSTALLMENT_PAID_OFF = 10L // 分期提前结清流水（样本 Bill.isInstallmentBill() 覆盖 9..10）

/** 一个月的收支汇总，金额全部整数分。 */
data class MonthSummary(
    val expense: Long,
    val income: Long,
    val count: Int,
)

/** 按天分组后的一天账单。day 为 yyyyMMdd。 */
data class DayGroup(
    val day: Long,
    val bills: List<Bill>,
    val expense: Long,
    val income: Long,
    /** 每笔已退的分，列表用它显示实付而不是原价。 */
    val refunded: Map<String, Long> = emptyMap(),
)

/** 当月账单的展示结果。 */
data class MonthView(
    val summary: MonthSummary,
    val groups: List<DayGroup>,
)

/**
 * 账单仓储。`sync` 可选注入：null 时是纯本地模式（测试默认），
 * 非 null 时先落库再入 `sync_queue`，由 SyncScheduler 异步送达，云端不可达不阻塞 UI。
 */
class BillsRepository(private val db: MeowDatabase, private val sync: SyncEngine? = null) {

    /** 取一个月的账单并汇总。yearMonth 形如 202611，bookId 为 0 时不限账本。 */
    fun month(yearMonth: Int, bookId: Long = 0, monthStartDate: Int = 1): MonthView {
        val window = monthPeriod(yearMonth, monthStartDate)
        val bills = db.billQueries.selectByRange(bookId, window.from, window.to).executeAsList()
        val refunded = refundsOf(bills)
        return viewOf(bills, refunded)
    }

    /** 每个账单已退的分，只算 status 为 0 的退款。 */
    private fun refundsOf(bills: List<Bill>): Map<String, Long> =
        bills.associate { bill ->
            bill.client_id to db.refundQueries.selectByBill(bill.client_id).executeAsList().sumOf { it.money }
        }

    fun get(memberId: Long, clientId: String): Bill? =
        db.billQueries.selectOne(memberId, clientId).executeAsOneOrNull()

    fun save(bill: Bill) {
        db.billQueries.upsert(bill)
    }

    /**
     * 记一笔并联动资产余额：支出扣 from 卡、收入加 to 卡、转账两头走。
     * 同 client_id 视为编辑，先回滚旧影响再记新的，避免重复扣款。
     * `track` 为 false 时由调用方自行上报，避免同一次确认写两条行为。
     */
    /**
     * 保存账单并同步资产余额（余额唯一口径）。
     *
     * [enqueue] = false 时只写本地、不产生 `Bills/Create|Update` 同步项，
     * 供「已有专属上报口径」的调用方（如 OCR 确认走 `Bills/ImportBills`）避免重复上报。
     */
    fun saveWithBalance(bill: Bill, track: Boolean = true, enqueue: Boolean = true) {
        // 本地优先：先落库，再异步入队。云端不可达不影响这一步的结果。
        // 同 client_id 已存在说明是编辑，走 Bills/Update；新账单走 Bills/Create。
        val old = db.billQueries.selectOne(bill.member_id, bill.client_id).executeAsOneOrNull()
        db.transaction {
            if (old != null) applyAssetDeltas(db, old, sign = -1L)
            db.billQueries.upsert(bill)
            applyAssetDeltas(db, bill)
        }
        if (track) AccountRepository(db, sync).track("ac_add_bill", "${bill.client_id}|${bill.money}|${bill.type}")
        if (enqueue) enqueueBillWrite(if (old != null) "Bills/Update" else "Bills/Create", bill)
    }

    /**
     * `Items<BillItem>` 口径：单笔写操作包一层 `items`，client_id 作幂等键。
     * `saveWithBalance` 与 `batchUpdate` 共用这个 payload builder，保证每笔入队都带
     * 完整的 BillItem，而不是只带 `memberCateId`。
     */
    private fun enqueueBillWrite(path: String, bill: Bill) {
        val engine = sync ?: return
        engine.enqueue(path, "POST", billItemPayload(bill), bill.client_id)
    }

    /** `Items<BillDelInfo>` 口径：删除只带账本 id 与幂等键，按 clientId 入队。 */
    private fun enqueueBillDelete(bookId: Long, clientId: String) {
        val engine = sync ?: return
        engine.enqueue("Bills/Delete", "POST", billDeletePayload(bookId, clientId), clientId)
    }

    /** 删一笔并回滚资产余额，与 [saveWithBalance] 对称。 */
    fun deleteWithBalance(memberId: Long, clientId: String) {
        val bill = db.billQueries.selectOne(memberId, clientId).executeAsOneOrNull() ?: return
        db.transaction {
            db.billQueries.deleteOne(memberId, clientId)
            applyAssetDeltas(db, bill, sign = -1L)
        }
        enqueueBillDelete(bill.book_id, clientId)
    }

    fun delete(memberId: Long, clientId: String) {
        val bookId = db.billQueries.selectOne(memberId, clientId).executeAsOneOrNull()?.book_id ?: 0L
        db.billQueries.deleteOne(memberId, clientId)
        enqueueBillDelete(bookId, clientId)
    }

    /**
     * 批量改字段：逐笔落库，再逐笔入队 `Bills/Update`。
     * 每笔都用 [billItemPayload] 发完整的 `Items<BillItem>`（与 [saveWithBalance] 同形状），
     * 不带残缺 item。除 `memberId/clientIds` 外的形参为 null 表示「不改这一列」。
     * `cateId = 0` 是合法值（未分类）；不存在的 clientId 静默跳过；空列表直接返回 0 不写库。
     * 改账户时先回滚旧账户余额再按新账户记账，避免批量换账户后余额对不上。
     * 返回实际改动条数。
     */
    fun batchUpdate(
        memberId: Long,
        clientIds: List<String>,
        cateId: Long? = null,
        bookId: Long? = null,
        assetId: Long? = null,
        day: Int? = null,
        notInBudget: Long? = null,
    ): Int {
        if (clientIds.isEmpty()) return 0
        val changed = clientIds.distinct().mapNotNull { clientId ->
            val bill = db.billQueries.selectOne(memberId, clientId).executeAsOneOrNull() ?: return@mapNotNull null
            bill to bill.copy(
                member_cate_id = cateId ?: bill.member_cate_id,
                book_id = bookId ?: bill.book_id,
                from_assets_id = assetId ?: bill.from_assets_id,
                day = day?.toLong() ?: bill.day,
                not_in_budget = notInBudget ?: bill.not_in_budget,
                local_update_time = now(),
            )
        }
        changed.forEach { (old, updated) ->
            db.transaction {
                db.billQueries.upsert(updated)
                if (old.from_assets_id != updated.from_assets_id || old.to_assets_id != updated.to_assets_id) {
                    applyAssetDeltas(db, old, sign = -1L)
                    applyAssetDeltas(db, updated)
                }
            }
            enqueueBillWrite("Bills/Update", updated)
        }
        return changed.size
    }

    /** 批量重设标签集（幂等：先清后写）。只处理本地存在的账单，返回改动条数。 */
    fun batchSetTags(memberId: Long, clientIds: List<String>, tagIds: List<Long>): Int {
        if (clientIds.isEmpty()) return 0
        val tags = TagRepository(db)
        val changed = clientIds.distinct().mapNotNull { clientId ->
            val bill = db.billQueries.selectOne(memberId, clientId).executeAsOneOrNull() ?: return@mapNotNull null
            tags.setBillTags(clientId, memberId, tagIds.distinct())
            bill.copy(tag_ids = tagIds.distinct().joinToString(","), local_update_time = now())
        }
        changed.forEach { updated ->
            db.billQueries.upsert(updated)
            enqueueBillWrite("Bills/Update", updated)
        }
        return changed.size
    }

    /** 批量删除：逐笔走 [deleteWithBalance]，账户余额必须跟着回滚。返回删除条数。 */
    fun batchDelete(memberId: Long, clientIds: List<String>): Int {
        if (clientIds.isEmpty()) return 0
        var deleted = 0
        clientIds.distinct().forEach { clientId ->
            if (db.billQueries.selectOne(memberId, clientId).executeAsOneOrNull() == null) return@forEach
            deleteWithBalance(memberId, clientId)
            deleted += 1
        }
        return deleted
    }

    /** 按备注关键字搜账单，bookId 为 0 时不限账本。 */
    fun search(keyword: String, bookId: Long = 0): List<Bill> =
        db.billQueries.selectAll().executeAsList()
            .filter { bill -> bookId == 0L || bill.book_id == bookId }
            .filter { bill -> bill.desc.contains(keyword) }
            .sortedByDescending { it.local_create_time }

    /** 分页取账单，page 从 1 开始。 */
    fun page(page: Int, size: Int, bookId: Long = 0): List<Bill> =
        search("", bookId).drop((page - 1).coerceAtLeast(0) * size).take(size)

    /** 批量导入。同 member_id + client_id 再次导入会覆盖而非重复，幂等键语义。 */
    fun importAll(bills: List<Bill>): Int {
        bills.forEach { db.billQueries.upsert(it) }
        return bills.size
    }

    /** 某一天的收支合计。 */
    fun daySum(day: Long): MonthSummary {
        val bills = db.billQueries.selectByRange(0, day, day).executeAsList()
        return MonthSummary(
            expense = bills.filter { it.type == TYPE_EXPENSE }.sumOf { it.money },
            income = bills.filter { it.type == TYPE_INCOME }.sumOf { it.money },
            count = bills.size,
        )
    }

    /** 带图片的账单数。 */
    fun hasPicCount(): Int =
        db.billQueries.selectAll().executeAsList().count { it.images.isNotBlank() }
}

/** 样本 Bill.getTagIdsString()：空返回 null，非空返回 `,1,2,`（首尾带逗号）。 */
internal fun sampleTagIds(raw: String): String {
    val text = raw.trim()
    return if (text.isEmpty()) "" else ",$text,"
}

/**
 * 账单图片上报：样本 BillImg 只有 local / url 两个可空 String 字段，
 * 上报用的 Gson 未开启 serializeNulls，url 为空时整个键被省略，
 * 因此每个元素只发 {"local": "<路径>"}。
 */
internal fun billImagesPayload(images: String): JsonArray = buildJsonArray {
    images.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { path ->
        add(buildJsonObject { put("local", JsonPrimitive(path)) })
    }
}

private fun boolText(value: Boolean): String = if (value) "true" else "false"

/**
 * 一笔完整 BillItem 的 `{"items":[...]}` 请求体；字段名与样本 BillItem 的 20 个字段一一对应。
 * 金额从整数分换算成元字符串；exchange 语义未定义（全仓恒为 0），原样透传。
 * 所有数值都以 JsonPrimitive(String) 发送，与 Plans.kt / Auto.kt 的既有口径一致。
 */
internal fun billItemPayload(bill: Bill): JsonObject = buildJsonObject {
    putJsonArray("items") {
        add(buildJsonObject {
            put("clientId", JsonPrimitive(bill.client_id))
            put("money", JsonPrimitive(centsToYuan(bill.money)))
            put("type", JsonPrimitive(bill.type.toString()))
            put("exchange", JsonPrimitive(bill.exchange.toString()))
            put("billsBookId", JsonPrimitive(bill.book_id.toString()))
            put("memberCateId", JsonPrimitive(bill.member_cate_id.toString()))
            put("currency", JsonPrimitive(bill.currency))
            put("day", JsonPrimitive(bill.day.toString()))
            put("desc", JsonPrimitive(bill.desc))
            put("notInBudget", JsonPrimitive(boolText(bill.not_in_budget == 1L)))
            put("images", billImagesPayload(bill.images))
            put("fromFundAccountId", JsonPrimitive(bill.from_assets_id.toString()))
            put("toFundAccountId", JsonPrimitive(bill.to_assets_id.toString()))
            put("interest", JsonPrimitive(centsToYuan(bill.interest)))
            put("interestReckonType", JsonPrimitive(bill.interest_reckon_type.toString()))
            put("tagIds", JsonPrimitive(sampleTagIds(bill.tag_ids)))
            put("source", JsonPrimitive(bill.source.toString()))
            put("repaymentDay", JsonPrimitive(bill.repayment_day.toString()))
            put("localCreateTime", JsonPrimitive(bill.local_create_time.toString()))
            put("localUpdateTime", JsonPrimitive(bill.local_update_time.toString()))
        })
    }
}

/** `Items<BillDelInfo>`：`BillDelInfo` 只有 billsBookId + clientId，没有 memberId。 */
internal fun billDeletePayload(bookId: Long, clientId: String): JsonObject = buildJsonObject {
    putJsonArray("items") {
        add(buildJsonObject {
            put("billsBookId", JsonPrimitive(bookId.toString()))
            put("clientId", JsonPrimitive(clientId))
        })
    }
}

/** 幂等键：时间戳 + 计数，进程内唯一。 */
private var clientIdSeq = 0L

fun newClientId(): String {
    clientIdSeq += 1
    return "%d%03d".format(System.currentTimeMillis(), clientIdSeq % 1000)
}

internal fun now(): Long = System.currentTimeMillis()


internal fun viewOf(bills: List<Bill>, refunded: Map<String, Long> = emptyMap()): MonthView {
    val active = bills.filter { it.status == 0L }
    val groups = active.groupBy { it.day }
        .entries
        .sortedByDescending { it.key }
        .map { (day, items) ->
            DayGroup(
                day = day,
                bills = items,
                expense = items.filter { it.type == TYPE_EXPENSE }.sumOf { netPaid(it.money, refunded[it.client_id] ?: 0) },
                income = items.filter { it.type == TYPE_INCOME }.sumOf { netPaid(it.money, refunded[it.client_id] ?: 0) },
                refunded = items.associate { it.client_id to (refunded[it.client_id] ?: 0) },
            )
        }
    return MonthView(
        summary = MonthSummary(
            expense = groups.sumOf { it.expense },
            income = groups.sumOf { it.income },
            count = active.size,
        ),
        groups = groups,
    )
}
