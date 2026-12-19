package com.meow.ledger.shared.bills

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.db.Assets
import com.meow.ledger.shared.db.Bill
import com.meow.ledger.shared.db.MeowDatabase
import kotlin.test.Test
import kotlin.test.assertEquals

/** 余额联动口径：编辑不重复扣、转账双边、利息归属、未知类型不碰余额。 */
class BalanceLedgerTest {

    private fun db(): MeowDatabase {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        return MeowDatabase(driver)
    }

    private fun asset(id: Long, balance: Long) = Assets(
        id = id, type_id = 1, type = 1, type_name = "bank", type_title = "储蓄卡",
        name = "卡$id", desc = "", icon = "", currency = "CNY",
        create_date = 0, update_date = 0, credit_line = 0, repayment_date = 0,
        statement_date = 0, is_remind = 0, is_total_assets = 1, is_next_bills = 0,
        status = 1, balance_cents = balance,
    )

    private fun bill(
        clientId: String,
        type: Long,
        money: Long,
        from: Long = 0,
        to: Long = 0,
        interest: Long = 0,
        reckon: Long = 0,
    ) = Bill(
        member_id = 0, client_id = clientId, money = money, refund_money = 0,
        type = type, exchange = 0, book_id = 1, member_cate_id = 1, currency = "CNY",
        day = 20261101L, desc = "", not_in_budget = 0, images = "", update_date = 0,
        create_date = 0, status = 0, to_assets_id = to, from_assets_id = from,
        interest = interest, interest_reckon_type = reckon, tag_ids = "", source = 0,
        import_id = 0L, repayment_day = 0, local_create_time = 0, local_update_time = 0,
        installment_plan_id = "", installment_num = 0, installment_money = 0,
        installment_interest = 0,
    )

    private fun balance(db: MeowDatabase, id: Long): Long =
        db.assetQueries.selectOne(id).executeAsOne().balance_cents

    @Test
    fun editingBillDoesNotDoubleDeduct() {
        val d = db()
        d.assetQueries.upsert(asset(1, 10000))
        val repo = BillsRepository(d)
        repo.saveWithBalance(bill("b1", TYPE_EXPENSE, 2500, from = 1))
        repo.saveWithBalance(bill("b1", TYPE_EXPENSE, 2500, from = 1))
        assertEquals(7500, balance(d, 1))
    }

    @Test
    fun editingChangesAmountAndAccount() {
        val d = db()
        d.assetQueries.upsert(asset(1, 10000))
        d.assetQueries.upsert(asset(2, 5000))
        val repo = BillsRepository(d)
        repo.saveWithBalance(bill("b1", TYPE_EXPENSE, 2500, from = 1))
        repo.saveWithBalance(bill("b1", TYPE_EXPENSE, 1000, from = 2))
        assertEquals(10000, balance(d, 1))
        assertEquals(4000, balance(d, 2))
    }

    @Test
    fun transferWithFeeDeductsFromSource() {
        val d = db()
        d.assetQueries.upsert(asset(1, 10000))
        d.assetQueries.upsert(asset(2, 100))
        BillsRepository(d).saveWithBalance(
            bill("t1", TYPE_TRANSFER, 4000, from = 1, to = 2, interest = 100, reckon = 1),
        )
        assertEquals(5900, balance(d, 1))
        assertEquals(4100, balance(d, 2))
    }

    @Test
    fun transferWithFeeCreditsTarget() {
        val d = db()
        d.assetQueries.upsert(asset(1, 10000))
        d.assetQueries.upsert(asset(2, 100))
        BillsRepository(d).saveWithBalance(
            bill("t1", TYPE_TRANSFER, 4000, from = 1, to = 2, interest = 100, reckon = 2),
        )
        assertEquals(6000, balance(d, 1))
        assertEquals(4200, balance(d, 2))
    }

    @Test
    fun loanBillsMoveBothLegs() {
        val d = db()
        d.assetQueries.upsert(asset(1, 0))
        d.assetQueries.upsert(asset(2, 0))
        BillsRepository(d).saveWithBalance(bill("l1", 13L, 1000, from = 2, to = 1))
        assertEquals(-1000, balance(d, 2))
        assertEquals(1000, balance(d, 1))
    }

    @Test
    fun typeFiveAndNineInterestIsACostOnTheSelectedSide() {
        listOf(5L, 9L).forEach { type ->
            val d = db()
            d.assetQueries.upsert(asset(1, 10000))
            d.assetQueries.upsert(asset(2, 1000))
            BillsRepository(d).saveWithBalance(bill("t$type", type, 4000, from = 1, to = 2, interest = 100, reckon = 1))
            assertEquals(5900, balance(d, 1))
            assertEquals(5000, balance(d, 2))
        }
    }

    @Test
    fun typeEightAndFourteenInterestIsIncomeOnTheSelectedSide() {
        listOf(8L, 14L).forEach { type ->
            val d = db()
            d.assetQueries.upsert(asset(1, 10000))
            d.assetQueries.upsert(asset(2, 1000))
            BillsRepository(d).saveWithBalance(bill("t$type", type, 4000, from = 1, to = 2, interest = 100, reckon = 2))
            assertEquals(6000, balance(d, 1))
            assertEquals(5100, balance(d, 2))
        }
    }

    @Test
    fun typeThreeFeeEditReversesCleanly() {
        val d = db()
        d.assetQueries.upsert(asset(1, 10000))
        d.assetQueries.upsert(asset(2, 1000))
        val repo = BillsRepository(d)
        repo.saveWithBalance(bill("t1", TYPE_TRANSFER, 4000, from = 1, to = 2, interest = 100, reckon = 1))
        assertEquals(5900, balance(d, 1))
        assertEquals(5000, balance(d, 2))
        repo.saveWithBalance(bill("t1", TYPE_TRANSFER, 4000, from = 1, to = 2, interest = 0, reckon = 0))
        assertEquals(6000, balance(d, 1))
        assertEquals(5000, balance(d, 2))
    }

    @Test
    fun unknownTypeLeavesBalancesAlone() {
        val d = db()
        d.assetQueries.upsert(asset(1, 10000))
        BillsRepository(d).saveWithBalance(bill("u1", 99L, 500, from = 1, to = 1))
        assertEquals(10000, balance(d, 1))
    }

    @Test
    fun sameAssetTransferCancelsOut() {
        val d = db()
        d.assetQueries.upsert(asset(1, 10000))
        BillsRepository(d).saveWithBalance(bill("t1", TYPE_TRANSFER, 4000, from = 1, to = 1))
        assertEquals(10000, balance(d, 1))
    }
}
