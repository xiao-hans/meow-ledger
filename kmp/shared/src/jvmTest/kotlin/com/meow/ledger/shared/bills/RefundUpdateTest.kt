package com.meow.ledger.shared.bills

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.db.Refund_bill
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** M4：退款编辑。合计退款不能超过原账单金额，排除本条自身。 */
class RefundUpdateTest {

    private fun repo(): RefundRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        return RefundRepository(MeowDatabase(driver))
    }

    @Test
    fun updateChangesMoney() {
        val repo = repo()
        val first = repo.add("bill-1", 10000, 3000, 20261112)
        val updated = repo.update(first, 5000, 10000)
        assertEquals(5000, updated.money)
        assertEquals(5000, repo.ofBill("bill-1").first().money)
    }

    @Test
    fun updateCountsOtherRefundsButNotItself() {
        val repo = repo()
        val first = repo.add("bill-1", 10000, 6000, 20261112)
        val second = repo.add("bill-1", 10000, 2000, 20261112)
        // 6000 + 5000 > 10000：超出
        assertFailsWith<RefundTooLarge> { repo.update(second, 5000, 10000) }
        // 本条 2000 改 4000：6000 + 4000 = 10000，恰好不超
        val updated = repo.update(second, 4000, 10000)
        assertEquals(4000, updated.money)
        assertEquals(2, repo.ofBill("bill-1").size)
        kotlin.test.assertNotNull(first)
    }

    @Test
    fun updateEditsAssetDayDesc() {
        val repo = repo()
        val first = repo.add("bill-1", 10000, 3000, 20261112)
        assertEquals(0, first.asset_id)

        val updated = repo.update(
            first,
            cents = 3500,
            billCents = 10000,
            day = 20261120,
            desc = "退运费",
            assetId = 2,
        )

        assertEquals(3500, updated.money)
        assertEquals(20261120, updated.day)
        assertEquals("退运费", updated.desc)
        assertEquals(2, updated.asset_id)
        val stored = repo.ofBill("bill-1").single()
        assertEquals(20261120, stored.day)
        assertEquals("退运费", stored.desc)
        assertEquals(2, stored.asset_id)
    }

    @Test
    fun updateRejectsNonPositiveCents() {
        val repo = repo()
        val first = repo.add("bill-1", 10000, 3000, 20261112)
        assertFailsWith<IllegalArgumentException> { repo.update(first, 0, 10000) }
        assertFailsWith<IllegalArgumentException> { repo.update(first, -100, 10000) }
        assertFailsWith<IllegalArgumentException> { repo.add("bill-2", 10000, 0, 20261112) }
        assertEquals(3000, repo.ofBill("bill-1").single().money)
    }
}
