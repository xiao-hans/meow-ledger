package com.meow.ledger.shared.bills

import com.meow.ledger.shared.db.Bill
import com.meow.ledger.shared.db.MeowDatabase

/** 转移类账单：一律「转出账户减、转入账户加」。 */
val TRANSFER_LIKE_TYPES: Set<Long> = setOf(3L, 5L, 6L, 7L, 8L, 9L, 12L, 13L, 14L, 15L)

/** 正期初快照：把钱补进目标账户。 */
const val TYPE_SNAPSHOT_POSITIVE = 10L

/** 负期初快照：从来源账户扣掉负债。 */
const val TYPE_SNAPSHOT_NEGATIVE = 11L

/**
 * 一笔账单对资产余额的影响：assetId -> 变化的分（正为增）。
 * 纯函数，同一账户自动合并；口径见 docs 与计划 §1，全仓库唯一。
 */
fun assetDeltas(bill: Bill): List<Pair<Long, Long>> {
    val merged = LinkedHashMap<Long, Long>()
    var recognized = true

    fun add(assetId: Long, delta: Long) {
        if (assetId <= 0L || delta == 0L) return
        merged[assetId] = (merged[assetId] ?: 0L) + delta
    }

    when (bill.type) {
        TYPE_EXPENSE -> add(bill.from_assets_id, -bill.money)
        TYPE_INCOME -> add(bill.to_assets_id, bill.money)
        TYPE_SNAPSHOT_POSITIVE -> add(bill.to_assets_id, bill.money)
        TYPE_SNAPSHOT_NEGATIVE -> add(bill.from_assets_id, -bill.money)
        in TRANSFER_LIKE_TYPES -> {
            add(bill.from_assets_id, -bill.money)
            add(bill.to_assets_id, bill.money)
        }
        else -> recognized = false
    }

    if (recognized && bill.interest != 0L) {
        when (bill.type) {
            // 3 来自旧调拨 UI：手续费仍按转出口径 1 / 转入口径 2 兼容。
            3L -> when (bill.interest_reckon_type) {
                1L -> add(bill.from_assets_id, -bill.interest)
                2L -> add(bill.to_assets_id, bill.interest)
            }
            // 5/9/15：利息是成本。1 从转出账户另扣，2 从转入账户另扣。
            5L, 9L, 15L -> when (bill.interest_reckon_type) {
                1L -> add(bill.from_assets_id, -bill.interest)
                2L -> add(bill.to_assets_id, -bill.interest)
            }
            // 8/14：利息是收益。1 补回转出账户，2 补进转入账户。
            8L, 14L -> when (bill.interest_reckon_type) {
                1L -> add(bill.from_assets_id, bill.interest)
                2L -> add(bill.to_assets_id, bill.interest)
            }
            // 1/2/10/11 与其它类型忽略利息。
            else -> Unit
        }
    }
    return merged.filterValues { it != 0L }.map { it.key to it.value }
}

/** sign = 1 记账，-1 回滚。账户不存在静默跳过。 */
internal fun applyAssetDeltas(db: MeowDatabase, bill: Bill, sign: Long = 1L) {
    if (sign == 0L) return
    assetDeltas(bill).forEach { (assetId, delta) -> adjustAsset(db, assetId, delta * sign) }
}

/** 单账户调整：退款、结清、期初修正走它。delta == 0 或 assetId <= 0 静默返回。 */
internal fun adjustAsset(db: MeowDatabase, assetId: Long, delta: Long) {
    if (assetId <= 0L || delta == 0L) return
    val asset = db.assetQueries.selectOne(assetId).executeAsOneOrNull() ?: return
    db.assetQueries.upsert(asset.copy(balance_cents = asset.balance_cents + delta))
}
