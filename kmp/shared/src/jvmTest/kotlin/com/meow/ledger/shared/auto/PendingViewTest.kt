package com.meow.ledger.shared.auto

import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.bills.TYPE_INCOME
import com.meow.ledger.shared.bills.TYPE_TRANSFER
import com.meow.ledger.shared.db.Auto_event
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 待确认队列的筛选 / 分组 / 汇总 / 日期解析（纯函数）。 */
class PendingViewTest {

    private fun event(
        id: String,
        source: String,
        money: Long,
        type: Long = TYPE_EXPENSE,
        occurredAt: Long = DAY_A,
        merchant: String = id,
    ) = Auto_event(
        id = id, hash = id, source = source, source_app = "", merchant = merchant, money = money,
        type = type, occurred_at = occurredAt, raw_text = "", status = 0, member_cate_id = 0,
        assets_id = 0, tag_ids = "", book_id = 0, desc = "", rule_id = 0, create_time = 0,
    )

    private companion object {
        /** 2026-11-15 与 2026-11-16 的 UTC 零点；[billDayOf] 是纯 UTC 日历换算。 */
        const val DAY_A = 1_794_700_800_000L
        const val DAY_B = DAY_A + 86_400_000L
    }

    @Test
    fun filterAllReturnsInput() {
        val events = listOf(
            event("a", SOURCE_NOTIFICATION, 1000),
            event("b", SOURCE_SCREENSHOT, 2000),
            event("c", SOURCE_OCR, 3000),
        )
        assertEquals(events, filterPending(events, null))
        assertEquals(events, filterPending(events, "  "))
    }

    @Test
    fun filterBySourceKeepsOnlyMatch() {
        val events = listOf(
            event("a", SOURCE_NOTIFICATION, 1000),
            event("b", SOURCE_SCREENSHOT, 2000),
            event("c", SOURCE_OCR, 3000),
        )
        val filtered = filterPending(events, SOURCE_SCREENSHOT)
        assertEquals(listOf("b"), filtered.map { it.id })
    }

    @Test
    fun pendingSourcesFollowFixedOrder() {
        val events = listOf(
            event("a", SOURCE_OCR, 1000),
            event("b", SOURCE_NOTIFICATION, 1000),
            event("c", SOURCE_SCREENSHOT, 1000),
            event("d", SOURCE_ACCESSIBILITY, 1000),
        )
        assertEquals(
            listOf(SOURCE_NOTIFICATION, SOURCE_ACCESSIBILITY, SOURCE_SCREENSHOT, SOURCE_OCR),
            pendingSources(events),
        )
        assertEquals(emptyList(), pendingSources(emptyList()))
    }

    @Test
    fun groupByDayDescWithSubtotals() {
        val events = listOf(
            event("a1", SOURCE_NOTIFICATION, 1000, TYPE_EXPENSE, DAY_A),
            event("a2", SOURCE_NOTIFICATION, 2000, TYPE_EXPENSE, DAY_A),
            event("a3", SOURCE_NOTIFICATION, 5000, TYPE_INCOME, DAY_A),
            event("b1", SOURCE_OCR, 3000, TYPE_TRANSFER, DAY_B),
        )
        val groups = groupPendingByDay(events)
        assertEquals(2, groups.size)
        assertEquals(billDayOf(DAY_B), groups[0].day, "按日期倒序")
        assertEquals(3000L, groups[0].transfer)
        assertEquals(0L, groups[0].expense)
        assertEquals(billDayOf(DAY_A), groups[1].day)
        assertEquals(3000L, groups[1].expense)
        assertEquals(5000L, groups[1].income)
        assertEquals(0L, groups[1].transfer)
        assertEquals(listOf("a1", "a2", "a3"), groups[1].events.map { it.id }, "组内保持传入顺序")
    }

    @Test
    fun duplicatePendingIdsFlagsSameMerchantMoneyDay() {
        val events = listOf(
            event("a", SOURCE_NOTIFICATION, 2350, merchant = "瑞幸咖啡"),
            event("b", SOURCE_OCR, 2350, merchant = "瑞幸咖啡"),
            event("c", SOURCE_NOTIFICATION, 2350, merchant = "星巴克"),
            event("d", SOURCE_NOTIFICATION, 2350, occurredAt = DAY_B, merchant = "瑞幸咖啡"),
        )
        assertEquals(setOf("a", "b"), duplicatePendingIds(events))
    }

    @Test
    fun zeroMoneyIsNotDuplicateButMarkedByUi() {
        val events = listOf(
            event("a", SOURCE_OCR, 0, merchant = "未知商户"),
            event("b", SOURCE_OCR, 0, merchant = "未知商户"),
        )
        assertFalse("a" in duplicatePendingIds(events), "0 金额由 UI 单独标「金额待补充」")
    }

    @Test
    fun parseDayInputAcceptsBothFormats() {
        assertEquals(20261115L, parseDayInput("2026-11-15"))
        assertEquals(20261115L, parseDayInput("20261115"))
        assertEquals(20261115L, parseDayInput(" 2026-11-15 "))
        assertEquals(20240229L, parseDayInput("2024-02-29"), "闰年 2 月 29 日合法")
    }

    @Test
    fun parseDayInputRejectsGarbage() {
        assertNull(parseDayInput(""))
        assertNull(parseDayInput("2026/11/15"))
        assertNull(parseDayInput("2026-13-01"))
        assertNull(parseDayInput("2026-02-30"))
        assertNull(parseDayInput("2023-02-29"))
        assertNull(parseDayInput("abcd-ef-gh"))
    }

    @Test
    fun billDayOfMatchesCalendarDay() {
        assertEquals(20261115L, billDayOf(DAY_A))
        assertEquals(20261116L, billDayOf(DAY_B))
    }

    @Test
    fun duplicateIdsAreIndependentOfSource() {
        val events = listOf(
            event("a", SOURCE_NOTIFICATION, 2350, merchant = "瑞幸咖啡"),
            event("b", SOURCE_SCREENSHOT, 2350, merchant = "瑞幸咖啡"),
        )
        assertTrue(duplicatePendingIds(events).size == 2, "不同来源的同一笔也算疑似重复")
    }
}
