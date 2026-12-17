package com.meow.ledger.shared.manage

import com.meow.ledger.shared.db.Assets
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.auto.billDayOf
import com.meow.ledger.shared.bills.assetDeltas
import com.meow.ledger.shared.bills.centsToYuan
import com.meow.ledger.shared.bills.newClientId
import com.meow.ledger.shared.network.SyncEngine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlin.math.abs

/** 账户大类：资金 / 信用 / 充值 / 借款。 */
const val ASSET_CLASS_FUND = 1L
const val ASSET_CLASS_CREDIT = 2L
const val ASSET_CLASS_RECHARGE = 3L
const val ASSET_CLASS_LOAN = 4L

/** 借入 / 借出两个借款子类型。 */
const val ASSET_TYPE_BORROW_IN = 19L
const val ASSET_TYPE_BORROW_OUT = 20L

/**
 * 账户类型。`id` 是子类型（写 `assets.type_id`），`classId` 是大类（写 `assets.type`）。
 */
data class AssetType(val id: Long, val key: String, val title: String, val classId: Long = ASSET_CLASS_FUND)

/** 账户汇总：净值为计入总资产的可见账户之和，负债另给绝对值。 */
data class AssetSummary(
    val netCents: Long,
    val positiveCents: Long,
    val debtCents: Long,
    val visibleCount: Int,
)

/**
 * 资金账户。
 *
 * status 与 React 一致：1 可见，0 隐藏。默认现金账户（id = 1）不可删除。
 * 借据是 type = 6 的账户，还清即隐藏，不单独建表。
 */
class AssetRepository(private val db: MeowDatabase, private val sync: SyncEngine? = null) {
    private val assets get() = db.assetQueries

    fun types(): List<AssetType> = ASSET_TYPES

    fun all(): List<Assets> = assets.selectEvery().executeAsList()

    fun visible(): List<Assets> = assets.selectAll().executeAsList()

    fun one(id: Long): Assets? = assets.selectOne(id).executeAsOneOrNull()

    fun ensureDefault() {
        if (one(DEFAULT_ASSET_ID) != null) return
        assets.upsert(
            Assets(
                id = DEFAULT_ASSET_ID,
                type_id = 1,
                type = 1,
                type_name = "cash",
                type_title = "现金",
                name = "现金",
                desc = "",
                icon = "wallet",
                currency = "CNY",
                create_date = currentTimeMillis(),
                update_date = currentTimeMillis(),
                credit_line = 0,
                repayment_date = 0,
                statement_date = 0,
                is_remind = 0,
                is_total_assets = 1,
                is_next_bills = 0,
                status = VISIBLE,
                balance_cents = 0,
            ),
        )
    }

    fun save(
        name: String,
        typeId: Long,
        balanceCents: Long,
        creditLine: Long = 0,
        repaymentDate: Long = 0,
        statementDate: Long = 0,
        desc: String = "",
        isTotalAssets: Boolean = true,
        isRemind: Boolean = false,
        id: Long = 0,
    ): Assets? {
        val type = ASSET_TYPES.firstOrNull { it.id == typeId } ?: ASSET_TYPES.first()
        val now = currentTimeMillis()
        if (id == 0L) {
            val next = (assets.selectEvery().executeAsList().maxOfOrNull { it.id } ?: 0L) + 1
            val row = Assets(
                id = next,
                type_id = type.id,
                type = type.classId,
                type_name = type.key,
                type_title = type.title,
                name = name,
                desc = desc,
                icon = "wallet",
                currency = "CNY",
                create_date = now,
                update_date = now,
                credit_line = creditLine,
                repayment_date = repaymentDate,
                statement_date = statementDate,
                is_remind = if (isRemind) 1 else 0,
                is_total_assets = if (isTotalAssets) 1 else 0,
                is_next_bills = 0,
                status = VISIBLE,
                balance_cents = balanceCents,
            )
            assets.upsert(row)
            enqueueCreate(row)
            return row
        }
        val old = one(id) ?: return null
        val row = old.copy(
            type_id = type.id,
            type = type.classId,
            type_name = type.key,
            type_title = type.title,
            name = name,
            desc = desc,
            update_date = now,
            credit_line = creditLine,
            repayment_date = repaymentDate,
            statement_date = statementDate,
            is_remind = if (isRemind) 1 else 0,
            is_total_assets = if (isTotalAssets) 1 else 0,
            balance_cents = balanceCents,
        )
        assets.upsert(row)
        enqueueUpdate(row)
        return row
    }

    /** 隐藏或恢复。 */
    fun setVisible(id: Long, visible: Boolean) {
        val old = one(id) ?: return
        val now = currentTimeMillis()
        assets.upsert(old.copy(status = if (visible) VISIBLE else HIDDEN, update_date = now))
        enqueueWrite(
            "FundAccount/UpdateStatus",
            buildJsonObject {
                put("id", JsonPrimitive(id.toString()))
                put("status", JsonPrimitive(if (visible) "1" else "2"))
            },
            "asset-$id",
        )
    }

    /** 硬删除。默认现金账户不可删除，已有账单保留。 */
    fun delete(id: Long): Boolean {
        if (id == DEFAULT_ASSET_ID || one(id) == null) return false
        assets.deleteOne(id)
        enqueueWrite(
            "FundAccount/Delete",
            buildJsonObject {
                put("id", JsonPrimitive(id.toString()))
                put("isSaveBill", JsonPrimitive("true"))
            },
            "asset-$id",
        )
        return true
    }

    /** 借贷页手工建账户会绕过 save，需要复用同一个 Create payload builder。 */
    internal fun enqueueCreate(row: Assets) =
        enqueueWrite("FundAccount/Create", fundAccountCreatePayload(row), "asset-${row.id}")

    private fun enqueueUpdate(row: Assets) =
        enqueueWrite("FundAccount/Update", fundAccountUpdatePayload(row), "asset-${row.id}")

    private fun enqueueWrite(path: String, payload: JsonObject, clientId: String) {
        val engine = sync ?: return
        engine.enqueue(path = path, method = "POST", payload = payload, clientId = clientId)
    }

    /** `FundAccount/Create` 16 个 @Field；金额是元字符串，由 centsToYuan 精确输出。 */
    internal fun fundAccountCreatePayload(row: Assets): JsonObject = buildJsonObject {
        put("fundAccountId", JsonPrimitive("0"))
        put("typeId", JsonPrimitive(row.type_id.toString()))
        put("name", JsonPrimitive(row.name))
        put("icon", JsonPrimitive(row.icon))
        put("desc", JsonPrimitive(row.desc))
        put("currency", JsonPrimitive(row.currency))
        put("balance", JsonPrimitive(centsToYuan(row.balance_cents)))
        put("creditLine", JsonPrimitive(centsToYuan(abs(row.credit_line))))
        putDayOrOmit("repaymentDate", row.repayment_date)
        putDayOrOmit("statementDate", row.statement_date)
        put("isRemind", JsonPrimitive(boolText(row.is_remind == 1L)))
        put("isTotalAssets", JsonPrimitive(boolText(row.is_total_assets == 1L)))
        put("isNextBills", JsonPrimitive(boolText(row.is_next_bills == 1L)))
        put("clientId", JsonPrimitive(newClientId()))
        put("type", JsonPrimitive(row.type.toString()))
        putTimeOrOmit("day", row.create_date)
    }

    /** `FundAccount/Update` 无 typeId/type，多 isCreateBill；账户本地改余额不生成账单。 */
    internal fun fundAccountUpdatePayload(row: Assets): JsonObject = buildJsonObject {
        put("fundAccountId", JsonPrimitive(row.id.toString()))
        put("name", JsonPrimitive(row.name))
        put("icon", JsonPrimitive(row.icon))
        put("desc", JsonPrimitive(row.desc))
        put("currency", JsonPrimitive(row.currency))
        put("balance", JsonPrimitive(centsToYuan(row.balance_cents)))
        put("creditLine", JsonPrimitive(centsToYuan(abs(row.credit_line))))
        putDayOrOmit("repaymentDate", row.repayment_date)
        putDayOrOmit("statementDate", row.statement_date)
        put("isRemind", JsonPrimitive(boolText(row.is_remind == 1L)))
        put("isTotalAssets", JsonPrimitive(boolText(row.is_total_assets == 1L)))
        put("isNextBills", JsonPrimitive(boolText(row.is_next_bills == 1L)))
        put("clientId", JsonPrimitive("asset-${row.id}"))
        put("isCreateBill", JsonPrimitive("false"))
        putTimeOrOmit("day", row.update_date)
    }

    /**
     * 借据名单，逗号拼接。
     * 注意 `FundAccount/GetIOU` 契约是按 status 取欠条模板 URL，不是本方法。
     */
    fun iouNames(): String = all()
        .filter { classOf(it) == ASSET_CLASS_LOAN && it.status == VISIBLE }
        .joinToString(",") { it.name }

    /**
     * 净值口径：只算 `status == 1` 的可见账户；`is_total_assets == 0` 的账户不计入合计，
     * 但仍算可见账户数。负债以负数计入净值，另给绝对值。
     */
    fun summary(): AssetSummary {
        val rows = visible()
        val counted = rows.filter { it.is_total_assets == 1L }
        val positive = counted.filter { it.balance_cents > 0 }.sumOf { it.balance_cents }
        val debt = counted.filter { it.balance_cents < 0 }.sumOf { -it.balance_cents }
        return AssetSummary(
            netCents = counted.sumOf { it.balance_cents },
            positiveCents = positive,
            debtCents = debt,
            visibleCount = rows.size,
        )
    }

    /**
     * 资产流水：该账户的全部账单变动，正为入账、负为出账，附逐笔余额（按天倒序）。
     * 逐笔余额始终按全量账单链推算，`fromDay..toDay` 只过滤返回行。
     */
    fun flow(assetId: Long, fromDay: Long = 0L, toDay: Long = Long.MAX_VALUE): List<AssetFlowRow> {
        val rows = db.billQueries.selectAll().executeAsList()
            .filter { it.status == 0L && (it.from_assets_id == assetId || it.to_assets_id == assetId) }
            .sortedBy { it.day }
        val delta: (com.meow.ledger.shared.db.Bill) -> Long = { bill ->
            assetDeltas(bill).sumOf { (id, cents) -> if (id == assetId) cents else 0L }
        }
        val current = one(assetId)?.balance_cents ?: 0L
        var running = current - rows.sumOf(delta)
        return rows.map { bill ->
            running += delta(bill)
            AssetFlowRow(bill.client_id, bill.day, bill.desc, delta(bill), running)
        }.filter { it.day in fromDay..toDay }
            .sortedByDescending { it.day }
    }
}

/** 一条资产流水。cents 正为入账、负为出账；balanceAfter 为该笔之后的账户余额。 */
data class AssetFlowRow(
    val clientId: String,
    val day: Long,
    val desc: String,
    val cents: Long,
    val balanceAfter: Long,
)

private fun currentTimeMillis(): Long = System.currentTimeMillis()

private fun JsonObjectBuilder.putDayOrOmit(key: String, value: Long) {
    if (value > 0) put(key, JsonPrimitive(value.toString()))
}

private fun JsonObjectBuilder.putTimeOrOmit(key: String, millis: Long) {
    if (millis > 0) put(key, JsonPrimitive(dayTimeText(millis)))
}

private fun boolText(value: Boolean): String = if (value) "true" else "false"

/** 毫秒 → yyyyMMddHHmmss；纯整数运算，JVM 可测，不依赖 SimpleDateFormat。 */
internal fun dayTimeText(millis: Long): String {
    val day = billDayOf(millis)
    val secs = ((millis / 1000) % 86_400).toInt().let { if (it < 0) it + 86_400 else it }
    fun two(value: Int) = value.toString().padStart(2, '0')
    return "$day${two(secs / 3600)}${two(secs / 60 % 60)}${two(secs % 60)}"
}

const val DEFAULT_ASSET_ID = 1L
private const val VISIBLE = 1L
private const val HIDDEN = 0L
internal const val IOU_TYPE = 6L

val ASSET_TYPES: List<AssetType> = listOf(
    AssetType(1, "cash", "现金", ASSET_CLASS_FUND),
    AssetType(2, "bank", "银行卡", ASSET_CLASS_FUND),
    AssetType(3, "credit", "信用卡", ASSET_CLASS_CREDIT),
    AssetType(4, "alipay", "支付宝", ASSET_CLASS_FUND),
    AssetType(5, "wechat", "微信", ASSET_CLASS_FUND),
    AssetType(6, "iou", "借条", ASSET_CLASS_LOAN),
    AssetType(ASSET_TYPE_BORROW_IN, "borrow_in", "借入", ASSET_CLASS_LOAN),
    AssetType(ASSET_TYPE_BORROW_OUT, "borrow_out", "借出", ASSET_CLASS_LOAN),
)

/** 先按 `type_id` 查（新行正确），查不到再退回旧的 `type` 字段。 */
internal fun classOf(asset: Assets): Long =
    ASSET_TYPES.firstOrNull { it.id == asset.type_id }?.classId
        ?: if (asset.type in 1L..4L) asset.type else ASSET_CLASS_FUND

/** 通用账户表单只列 1–3 类；借款账户走借贷页。 */
fun formTypes(): List<AssetType> = ASSET_TYPES.filter { it.classId != ASSET_CLASS_LOAN }
