package com.meow.ledger.shared.bills

import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.db.Refund_bill
import kotlin.random.Random

/** 退款合计不得超过原账单。超过则拒绝，不写入。 */
class RefundTooLarge(val billCents: Long, val alreadyCents: Long, val addingCents: Long) :
    IllegalArgumentException("退款合计不能超过原账单金额")

/**
 * 退款不改原账单：每笔退款是一行，报表按实付 = max(0, 原金额 − 已退) 统计。
 * 这与 React 版账单详情的规则一致：合计超过原金额的退款被拒绝。
 */
class RefundRepository(private val db: MeowDatabase) {
    fun ofBill(clientId: String): List<Refund_bill> = db.refundQueries.selectByBill(clientId).executeAsList()

    /** 全部退款记录，按创建时间倒序。统计下钻用。 */
    fun all(): List<Refund_bill> = db.refundQueries.selectAll().executeAsList().sortedByDescending { it.create_date }

    fun add(
        billClientId: String,
        billCents: Long,
        cents: Long,
        day: Long,
        desc: String = "退款",
        assetId: Long = 0,
        memberId: Long = 0,
    ): Refund_bill {
        // 金额必须为正：0 或负数不是退款。沿用现有校验口径（IllegalArgumentException），不新增异常类型。
        require(cents > 0) { "退款金额必须大于 0" }
        val already = ofBill(billClientId).sumOf { it.money }
        if (already + cents > billCents) throw RefundTooLarge(billCents, already, cents)
        val now = day * 1000000
        val row = Refund_bill(
            id = "refund-$billClientId-${Random.nextLong()}",
            client_id = billClientId,
            member_id = memberId,
            money = cents,
            asset_id = assetId,
            day = day,
            desc = desc,
            images = "",
            source = 0,
            status = 0,
            create_date = now,
            update_date = now,
        )
        db.transaction {
            db.refundQueries.upsert(row)
            adjustAsset(db, assetId, cents)
        }
        return row
    }

    /**
     * 修改退款金额 / 日期 / 备注 / 账户：本账单全部退款合计不能超过原账单金额（排除本条自身）。
     * `day` 原样保存，不改数量级；`assetId = 0` 表示未指定账户。
     */
    fun update(
        old: Refund_bill,
        cents: Long,
        billCents: Long,
        day: Long = old.day,
        desc: String = old.desc,
        assetId: Long = old.asset_id,
    ): Refund_bill {
        require(cents > 0) { "退款金额必须大于 0" }
        val others = ofBill(old.client_id).filter { it.id != old.id && it.status == 0L }.sumOf { it.money }
        if (others + cents > billCents) throw RefundTooLarge(billCents, others, cents)
        val row = old.copy(
            money = cents,
            day = day,
            desc = desc,
            asset_id = assetId,
            update_date = day * 1000000,
        )
        db.transaction {
            adjustAsset(db, old.asset_id, -old.money)
            db.refundQueries.upsert(row)
            adjustAsset(db, row.asset_id, row.money)
        }
        return row
    }

    fun remove(id: String) {
        // Refund.sq 没有 selectOne(id)，用全表取行；退款行数量小，成本可接受。
        val row = all().firstOrNull { it.id == id } ?: return
        db.transaction {
            adjustAsset(db, row.asset_id, -row.money)
            db.refundQueries.deleteOne(id)
        }
    }
}

/** 已退金额。只计 status = 0 的行，空 client_id 不计。 */
fun refundedCents(refunds: List<Refund_bill>): Long =
    refunds.filter { it.status == 0L && it.client_id.isNotEmpty() }.sumOf { it.money }

/** 实付，不会低于 0。 */
fun netPaid(billCents: Long, refunded: Long): Long = (billCents - refunded).coerceAtLeast(0)
