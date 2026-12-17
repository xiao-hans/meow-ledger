package com.meow.ledger.shared.manage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlanSplitTest {
    private fun assertSplit(
        interest: Long,
        periods: Int,
        way: Long,
        expected: List<Long>,
        interestType: Long = 0L,
    ) {
        val result = interestSplit(interest, periods, interestType, way).toList()
        assertEquals(expected, result)
        assertEquals(interest, result.sum())
    }

    @Test
    fun principalSplitInvalidInputReturnsZeros() {
        assertEquals(0L to 0L, principalSplit(0, 3))
        assertEquals(0L to 0L, principalSplit(-1, 3))
        assertEquals(0L to 0L, principalSplit(100, 0))
        assertEquals(0L to 0L, principalSplit(100, -3))
    }

    @Test
    fun principalSplitAlwaysPutsRemainderInFirstPeriod() {
        assertEquals(34L to 33L, principalSplit(100, 3))
        assertEquals(100L to 100L, principalSplit(1000, 10))
        assertEquals(1L to 0L, principalSplit(1, 10))
    }

    @Test
    fun interestSplitInvalidInputReturnsEmptyOrZeroes() {
        assertTrue(interestSplit(100, 0, 0, 0).isEmpty())
        assertTrue(interestSplit(100, -1, 0, 0).isEmpty())
        assertEquals(listOf(0L, 0L, 0L), interestSplit(0, 3, 0, 0).toList())
        assertEquals(listOf(0L, 0L, 0L), interestSplit(-1, 3, 0, 0).toList())
    }

    @Test
    fun interestTypeOverridesRemainderMode() {
        assertSplit(31, 5, 2, listOf(31L, 0L, 0L, 0L, 0L), interestType = 1)
        assertSplit(31, 5, 1, listOf(0L, 0L, 0L, 0L, 31L), interestType = 2)
    }

    @Test
    fun wayZeroAndOneUseTruncatedCentsWithFirstPeriodRemainder() {
        assertSplit(100, 3, 0, listOf(34L, 33L, 33L))
        assertSplit(100, 3, 1, listOf(34L, 33L, 33L))
    }

    @Test
    fun wayTwoUsesTruncatedCentsWithLastPeriodRemainder() {
        assertSplit(100, 3, 2, listOf(33L, 33L, 34L))
    }

    @Test
    fun wayThreeUsesRoundedCentsWithFirstPeriodRemainder() {
        assertSplit(100, 3, 3, listOf(34L, 33L, 33L))
        // 101/3 四舍五入得 34，首期吸收 -1 后是 33（样本允许落点那期更小）。
        assertSplit(101, 3, 3, listOf(33L, 34L, 34L))
    }

    @Test
    fun wayFourUsesRoundedCentsWithLastPeriodRemainder() {
        assertSplit(100, 3, 4, listOf(33L, 33L, 34L))
        assertSplit(101, 3, 4, listOf(34L, 34L, 33L))
    }

    @Test
    fun wayFiveFloorsWholeYuanWithFirstPeriodRemainder() {
        assertSplit(31, 3, 5, listOf(31L, 0L, 0L))
        assertSplit(350, 2, 5, listOf(250L, 100L))
    }

    @Test
    fun waySixFloorsWholeYuanWithLastPeriodRemainder() {
        assertSplit(31, 3, 6, listOf(0L, 0L, 31L))
        assertSplit(350, 2, 6, listOf(100L, 250L))
    }

    @Test
    fun wayFiveAndWayOneAreDifferentForFractionalYuan() {
        assertSplit(350, 2, 1, listOf(175L, 175L))
        assertSplit(350, 2, 5, listOf(250L, 100L))
        assertSplit(350, 2, 2, listOf(175L, 175L))
        assertSplit(350, 2, 6, listOf(100L, 250L))
    }

    @Test
    fun roundedWaysNeverProduceNegativeInstallmentInterest() {
        assertSplit(5, 10, 3, listOf(5L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L))
        assertSplit(5, 10, 4, listOf(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 5L))
    }
}
