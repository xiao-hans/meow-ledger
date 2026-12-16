package com.meow.ledger.shared.bills

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 月份加减跨年：202612 + 1 必须是 202701，而不是 202613。 */
class MonthShiftTest {

    @Test
    fun shiftMonthForwardCrossesYear() {
        assertEquals(202701, shiftMonth(202612, 1))
    }

    @Test
    fun shiftMonthBackwardCrossesYear() {
        assertEquals(202512, shiftMonth(202601, -1))
    }

    @Test
    fun shiftMonthLargeOffset() {
        assertEquals(202506, shiftMonth(202607, -13))
    }

    @Test
    fun shiftMonthZeroOffsetIsIdentity() {
        assertEquals(202611, shiftMonth(202611, 0))
    }

    @Test
    fun shiftMonthClampsAtLowerBound() {
        assertEquals(197001, shiftMonth(197001, -1))
    }

    @Test
    fun shiftMonthRejectsIllegalMonth() {
        val result = shiftMonth(202613, 1)
        assertTrue(result in 197001..299912)
        assertTrue(shiftMonth(0, 1) in 197001..299912)
    }
}
