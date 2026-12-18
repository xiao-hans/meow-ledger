package com.meow.ledger.shared.manage

import kotlin.test.Test
import kotlin.test.assertEquals

/** dayToMillis 的 era 计算曾少 /400，导致 2026 年算出天文数字；此处锁死互逆口径。 */
class DayToMillisTest {
    @Test
    fun epochDayIsZero() = assertEquals(0L, dayToMillis(19700101))

    @Test
    fun knownSerialDayMatchesExpected() = assertEquals(20454L * 86_400_000L, dayToMillis(20260101))

    @Test
    fun leapDaysMatchYmdToMillis() {
        assertEquals(ymdToMillis(2024, 3, 1), dayToMillis(20240301))
        assertEquals(ymdToMillis(2024, 2, 29), dayToMillis(20240229))
        assertEquals(ymdToMillis(2000, 1, 1), dayToMillis(20000101))
        assertEquals(ymdToMillis(1970, 1, 2), dayToMillis(19700102))
    }

    @Test
    fun outOfRangeDayReturnsZero() {
        assertEquals(0L, dayToMillis(19691231))
        assertEquals(0L, dayToMillis(19000301))
        assertEquals(0L, dayToMillis(0))
        assertEquals(0L, dayToMillis(20261301))
        assertEquals(0L, dayToMillis(20260132))
    }
}
