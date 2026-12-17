package com.meow.ledger.shared.manage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** T2：剩余天数与日均可用额度。 */
class BudgetMathTest {

    @Test
    fun remainingDaysCountsFromTodayToMonthEnd() {
        // 2026-11-20 看 202611：20 到 30 共 11 天（含今天）。
        assertEquals(11, remainingDays(202611, 20261120))
    }

    @Test
    fun remainingDaysForFutureMonthIsWholeMonth() {
        assertEquals(31, remainingDays(202612, 20261120))
        assertEquals(29, remainingDays(202802, 20261220))
    }

    @Test
    fun remainingDaysForPastMonthIsZero() {
        assertEquals(0, remainingDays(202610, 20261120))
    }

    @Test
    fun dailyAvailableDividesByDaysAndGuardsZero() {
        assertEquals(500L, dailyAvailable(5000, 10))
        assertEquals(-200L, dailyAvailable(-1000, 5))
        assertNull(dailyAvailable(5000, 0))
        assertNull(dailyAvailable(5000, -3))
    }
}
