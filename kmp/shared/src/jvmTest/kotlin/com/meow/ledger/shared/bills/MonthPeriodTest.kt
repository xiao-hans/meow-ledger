package com.meow.ledger.shared.bills

import kotlin.test.Test
import kotlin.test.assertEquals

class MonthPeriodTest {

    private fun assertPeriod(expectedFrom: Long, expectedTo: Long, actual: MonthPeriod) {
        assertEquals(expectedFrom, actual.from)
        assertEquals(expectedTo, actual.to)
    }

    @Test
    fun naturalMonthMatchesLegacyWindow() {
        assertPeriod(20261101L, 20261130L, monthPeriod(202611, 1))
    }

    @Test
    fun naturalMonthIsTheDefaultArgument() {
        assertPeriod(20261101L, 20261130L, monthPeriod(202611))
    }

    @Test
    fun naturalFebruaryNonLeap() {
        assertPeriod(20260201L, 20260228L, monthPeriod(202602, 1))
    }

    @Test
    fun naturalFebruaryLeap() {
        assertPeriod(20280201L, 20280229L, monthPeriod(202802, 1))
    }

    @Test
    fun startDaySplitsAcrossMonths() {
        assertPeriod(20261115L, 20261214L, monthPeriod(202611, 15))
    }

    @Test
    fun startDayTwoEndsOnNextMonthFirst() {
        assertPeriod(20261102L, 20261201L, monthPeriod(202611, 2))
    }

    @Test
    fun startDayLastDayOfThirtyDayMonth() {
        assertPeriod(20261130L, 20261229L, monthPeriod(202611, 30))
    }

    @Test
    fun startDay31ClampsInShortMonth() {
        assertPeriod(20261130L, 20261230L, monthPeriod(202611, 31))
    }

    @Test
    fun startDay31ClampsInFebruary() {
        assertPeriod(20260228L, 20260330L, monthPeriod(202602, 31))
    }

    @Test
    fun startDay29InLeapFebruary() {
        assertPeriod(20280229L, 20280328L, monthPeriod(202802, 29))
    }

    @Test
    fun periodCrossesYearBoundary() {
        assertPeriod(20261215L, 20270114L, monthPeriod(202612, 15))
    }

    @Test
    fun logicalMonthFallsBackBeforeStartDay() {
        assertEquals(202610, logicalMonthOf(20261110, 15))
    }

    @Test
    fun logicalMonthKeepsOnAndAfterStartDay() {
        assertEquals(202611, logicalMonthOf(20261115, 15))
        assertEquals(202611, logicalMonthOf(20261116, 15))
        assertEquals(202611, logicalMonthOf(20261214, 15))
    }

    @Test
    fun logicalMonthNaturalNeverFallsBack() {
        assertEquals(202611, logicalMonthOf(20261101, 1))
        assertEquals(202611, logicalMonthOf(20261130, 1))
    }

    @Test
    fun logicalMonthUsesClampedStartInFebruary() {
        assertEquals(202601, logicalMonthOf(20260227, 31))
        assertEquals(202602, logicalMonthOf(20260228, 31))
    }

    @Test
    fun remainingDaysInsidePeriod() {
        assertEquals(25, remainingDays(202611, 20261120, 15))
    }

    @Test
    fun remainingDaysOutsidePeriod() {
        assertEquals(31, remainingDays(202612, 20261120, 15))
        assertEquals(0, remainingDays(202610, 20261120, 15))
        assertEquals(1, remainingDays(202611, 20261214, 15))
    }

    @Test
    fun normalizeMonthStartDateClamps() {
        assertEquals(1, normalizeMonthStartDate(0))
        assertEquals(1, normalizeMonthStartDate(-5))
        assertEquals(31, normalizeMonthStartDate(32))
        assertEquals(15, normalizeMonthStartDate(15))
    }

    @Test
    fun zeroStartDateMeansNaturalMonth() {
        assertPeriod(20261101L, 20261130L, monthPeriod(202611, 0))
    }

    @Test
    fun invalidMonthFallsBackWithoutThrowing() {
        assertPeriod(20261301L, 20261331L, monthPeriod(202613, 15))
        assertPeriod(1L, 31L, monthPeriod(0, 15))
    }

    @Test
    fun invalidDayFallsBackWithoutThrowing() {
        assertEquals(202611, logicalMonthOf(20261199, 15))
        assertEquals(0, logicalMonthOf(0, 15))
    }
}
