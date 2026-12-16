package com.meow.ledger.shared.bills

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * M4 账单：金额输入边界。
 *
 * [toCents] 用字符串拆元/分，不走 double；[centsToYuan] 是它的展示逆运算。
 * 覆盖「不吞字符、不强制两位小数、不自动改数量级、非法输入返回 null」的纪律。
 */
class MoneyBoundaryTest {

    @Test
    fun parsesWholeAndAtMostTwoDecimals() {
        assertEquals(3500L, toCents("35"))
        assertEquals(3550L, toCents("35.5"))
        assertEquals(3556L, toCents("35.56"))
        assertEquals(1L, toCents("0.01"))
        assertEquals(10L, toCents("0.1"))
        assertEquals(0L, toCents("0"))
    }

    @Test
    fun trimsSurroundingSpacesButKeepsTheValue() {
        assertEquals(3550L, toCents("  35.5  "))
        assertEquals(3550L, toCents("\t35.5\n"))
    }

    @Test
    fun rejectsInvalidAmountsInsteadOfSilentlyChangingThem() {
        assertNull(toCents(""))
        assertNull(toCents(" "))
        assertNull(toCents("-5"))
        assertNull(toCents("+5"))
        assertNull(toCents("abc"))
        assertNull(toCents("1.234"))
        assertNull(toCents("1.2.3"))
        assertNull(toCents(".5"))
        assertNull(toCents("1e3"))
        assertNull(toCents("999999999999999999999"))
    }

    @Test
    fun trailingDotIsTreatedAsZeroCents() {
        assertEquals(500L, toCents("5."))
    }

    @Test
    fun formatsCentsWithoutForcingTwoDecimals() {
        assertEquals("0", centsToYuan(0))
        assertEquals("1", centsToYuan(100))
        assertEquals("35", centsToYuan(3500))
        assertEquals("35.5", centsToYuan(3550))
        assertEquals("35.56", centsToYuan(3556))
        assertEquals("0.01", centsToYuan(1))
        assertEquals("0.1", centsToYuan(10))
    }

    @Test
    fun roundTripStableForValidAmounts() {
        val inputs = listOf("0", "1", "0.01", "9.99", "35.5", "100", "12345.67")
        inputs.forEach { raw ->
            val cents = toCents(raw)
            assertEquals(raw, centsToYuan(cents!!), "round trip for $raw")
        }
    }
}
