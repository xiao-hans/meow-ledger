package com.meow.ledger.shared.manage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.db.MeowDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** 借贷账户：借入/借出建户、还款/收款冲减、结清与到期排序。 */
class LoanTest {

    private fun setup(): Pair<MeowDatabase, LoanRepository> {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        AssetRepository(db).ensureDefault()
        return db to LoanRepository(db)
    }

    private fun balance(db: MeowDatabase, id: Long): Long =
        db.assetQueries.selectOne(id).executeAsOne().balance_cents

    @Test
    fun borrowInCreatesNegativeIouAndCreditsCash() {
        val (db, loans) = setup()
        val loan = loans.borrowIn("借呗", 1000, 20261101L, 20261201L, cashAssetId = DEFAULT_ASSET_ID)
        assertNotNull(loan)
        assertEquals(ASSET_CLASS_LOAN, loan.type)
        assertEquals(ASSET_TYPE_BORROW_IN, loan.type_id)
        assertEquals(-1000, balance(db, loan.id))
        assertEquals(1000, balance(db, DEFAULT_ASSET_ID))
    }

    @Test
    fun lendOutCreatesPositiveIouAndDebitsCash() {
        val (db, loans) = setup()
        val loan = loans.lendOut("借给同事", 800, 20261101L, 20261201L, cashAssetId = DEFAULT_ASSET_ID)
        assertNotNull(loan)
        assertEquals(ASSET_TYPE_BORROW_OUT, loan.type_id)
        assertEquals(800, balance(db, loan.id))
        assertEquals(-800, balance(db, DEFAULT_ASSET_ID))
    }

    @Test
    fun repayReducesDebt() {
        val (db, loans) = setup()
        val loan = loans.borrowIn("借呗", 1000, 20261101L, 20261201L, cashAssetId = DEFAULT_ASSET_ID)!!
        loans.repay(loan.id, 400, 20261110L, DEFAULT_ASSET_ID)
        assertEquals(-600, balance(db, loan.id))
        assertEquals(600, balance(db, DEFAULT_ASSET_ID))
        assertEquals(600, loans.outstanding(loan.id))
    }

    @Test
    fun collectReducesReceivable() {
        val (db, loans) = setup()
        val loan = loans.lendOut("借给同事", 800, 20261101L, 20261201L, cashAssetId = DEFAULT_ASSET_ID)!!
        loans.collect(loan.id, 300, 20261110L, DEFAULT_ASSET_ID)
        assertEquals(500, balance(db, loan.id))
        assertEquals(-500, balance(db, DEFAULT_ASSET_ID))
    }

    @Test
    fun repayMoreThanOutstandingIsRejected() {
        val (_, loans) = setup()
        val loan = loans.borrowIn("借呗", 1000, 20261101L, 20261201L)!!
        assertFailsWith<IllegalArgumentException> {
            loans.repay(loan.id, 1500, 20261110L, 0L)
        }
    }

    @Test
    fun clearWritesRemainingBill() {
        val (db, loans) = setup()
        val loan = loans.borrowIn("借呗", 1000, 20261101L, 20261201L)!!
        val bill = loans.clear(loan.id)
        assertNotNull(bill)
        assertEquals(15L, bill.type)
        assertEquals(0, balance(db, loan.id))
        assertNull(loans.clear(loan.id))
    }

    @Test
    fun upcomingSortsByRepaymentDate() {
        val (_, loans) = setup()
        loans.borrowIn("晚", 100, 20261101L, 20261220L)
        loans.borrowIn("早", 100, 20261101L, 20261205L)
        val rows = loans.upcoming(days = 30, today = 20261201L)
        assertEquals(listOf("早", "晚"), rows.map { it.name })
    }
}
