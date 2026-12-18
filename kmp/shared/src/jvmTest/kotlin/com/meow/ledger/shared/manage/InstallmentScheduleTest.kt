package com.meow.ledger.shared.manage

import com.meow.ledger.shared.auto.billDayOf
import kotlin.test.Test
import kotlin.test.assertEquals

class InstallmentScheduleTest {
    @Test
    fun monthlyDueDaysClampToEndOfMonth() {
        val schedule = installmentSchedule(dayToMillis(20260131), 4)
        assertEquals(
            listOf(20260131L, 20260228L, 20260331L, 20260430L),
            schedule.map(::billDayOf),
        )
    }

    @Test
    fun leapFebruaryUses29() {
        val schedule = installmentSchedule(dayToMillis(20240131), 3)
        assertEquals(listOf(20240131L, 20240229L, 20240331L), schedule.map(::billDayOf))
    }

    @Test
    fun anchorDayDoesNotDriftAfterClamp() {
        val schedule = installmentSchedule(dayToMillis(20260131), 5)
        assertEquals(31L, billDayOf(schedule[2]) % 100)
        assertEquals(31L, billDayOf(schedule[4]) % 100)
        assertEquals(dayToMillis(20260131), schedule.first())
    }

    @Test
    fun executedCountUsesEndOfDayBoundary() {
        val schedule = listOf(dayToMillis(20260101), dayToMillis(20260102), dayToMillis(20260103))
        val firstDayEnd = dayToMillis(20260101) + 86_400_000L - 1L
        assertEquals(1L, executedCountAt(schedule, firstDayEnd))
        assertEquals(2L, executedCountAt(schedule, firstDayEnd + 1L))
        assertEquals(3L, executedCountAt(schedule, dayToMillis(20260103) + 86_400_000L - 1L))
        assertEquals(0L, executedCountAt(schedule, 0L))
    }

    @Test
    fun executedDateIsIsoText() {
        assertEquals("2026-01-31", installmentExecutedDate(dayToMillis(20260131)))
        assertEquals("2024-02-29", installmentExecutedDate(dayToMillis(20240229)))
        assertEquals("", installmentExecutedDate(0L))
    }
}
