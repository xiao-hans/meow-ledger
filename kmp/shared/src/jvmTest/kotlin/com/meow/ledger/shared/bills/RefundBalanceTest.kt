package com.meow.ledger.shared.bills

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.db.Assets
import com.meow.ledger.shared.db.Bill
import com.meow.ledger.shared.db.MeowDatabase
import kotlin.test.Test
import kotlin.test.assertEquals

/** 退款与资产联动：退款回到原账户，改/删要回滚差额。 */
class RefundBalanceTest {

    private fun setup(): Pair<MeowDatabase, RefundRepository> {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        db.assetQueries.upsert(asset(1, 10000))
        db.assetQueries.upsert(asset(2, 0))
        BillsRepository(db).saveWithBalance(
            Bill(
                member_id = 0, client_id = "bill-1", money = 2500, refund_money = 0,
                type = TYPE_EXPENSE, exchange = 0, book_id = 1, member_cate_id = 1,
                currency = "CNY", day = 20261110L, desc = "", not_in_budget = 0, images = "",
                update_date = 0, create_date = 0, status = 0, to_assets_id = 0,
                from_assets_id = 1, interest = 0, interest_reckon_type = 0, tag_ids = "",
                source = 0, import_id = 0L, repayment_day = 0, local_create_time = 0,
                local_update_time = 0, installment_plan_id = "", installment_num = 0,
                installment_money = 0, installment_interest = 0,
            ),
        )
        return db to RefundRepository(db)
    }

    private fun asset(id: Long, balance: Long) = Assets(
        id = id, type_id = 1, type = 1, type_name = "bank", type_title = "储蓄卡",
        name = "卡$id", desc = "", icon = "", currency = "CNY",
        create_date = 0, update_date = 0, credit_line = 0, repayment_date = 0,
        statement_date = 0, is_remind = 0, is_total_assets = 1, is_next_bills = 0,
        status = 1, balance_cents = balance,
    )

    private fun balance(db: MeowDatabase, id: Long): Long =
        db.assetQueries.selectOne(id).executeAsOne().balance_cents

    @Test
    fun refundCreditsAsset() {
        val (db, repo) = setup()
        assertEquals(7500, balance(db, 1))
        repo.add("bill-1", 2500, 500, 20261112L, assetId = 1)
        assertEquals(8000, balance(db, 1))
    }

    @Test
    fun removingRefundRollsBack() {
        val (db, repo) = setup()
        val refund = repo.add("bill-1", 2500, 500, 20261112L, assetId = 1)
        repo.remove(refund.id)
        assertEquals(7500, balance(db, 1))
    }

    @Test
    fun editingRefundMovesDelta() {
        val (db, repo) = setup()
        val refund = repo.add("bill-1", 2500, 500, 20261112L, assetId = 1)
        repo.update(refund, 200, 2500)
        assertEquals(7700, balance(db, 1))
    }

    @Test
    fun refundWithoutAssetDoesNotTouchBalances() {
        val (db, repo) = setup()
        repo.add("bill-1", 2500, 500, 20261112L, assetId = 0)
        assertEquals(7500, balance(db, 1))
        assertEquals(0, balance(db, 2))
    }

    @Test
    fun refundOnOtherAssetCreditsThatAsset() {
        val (db, repo) = setup()
        repo.add("bill-1", 2500, 500, 20261112L, assetId = 2)
        assertEquals(7500, balance(db, 1))
        assertEquals(500, balance(db, 2))
    }
}
