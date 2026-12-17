package com.meow.ledger.shared.manage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.db.MeowDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** `yyyyMMdd` 日期加减：跨月、跨年、闰年与非法输入。 */
class ShiftDayTest {

    @Test
    fun crossesMonthBoundary() {
        assertEquals(20270124L, shiftDay(20261225L, 30))
    }

    @Test
    fun crossesNonLeapFebruary() {
        assertEquals(20260301L, shiftDay(20260228L, 1))
    }

    @Test
    fun crossesLeapFebruary() {
        assertEquals(20240229L, shiftDay(20240228L, 1))
    }

    @Test
    fun shiftsBackwardsAcrossYear() {
        assertEquals(20251231L, shiftDay(20260101L, -1))
    }

    @Test
    fun invalidInputReturnsAsIs() {
        assertEquals(20261301L, shiftDay(20261301L, 5))
        assertEquals(20260230L, shiftDay(20260230L, 5))
        assertEquals(0L, shiftDay(0L, 5))
    }

    @Test
    fun upcomingCrossesMonthBoundary() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        AssetRepository(db).ensureDefault()
        val loans = LoanRepository(db)
        loans.borrowIn("跨年", 100, 20261201L, 20270105L)
        loans.borrowIn("太远", 100, 20261201L, 20270301L)
        val rows = loans.upcoming(days = 30, today = 20261225L)
        assertEquals(listOf("跨年"), rows.map { it.name })
        assertTrue(rows.single().repayment_date == 20270105L)
    }
}
