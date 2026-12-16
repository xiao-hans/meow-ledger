package com.meow.ledger.shared.bills

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.db.Assets
import com.meow.ledger.shared.db.Bill
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.network.SyncEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 批量改字段 / 批量标签 / 批量删除：null 不改列、空列表不写库、删除回滚余额。 */
class BatchUpdateTest {

    private fun database(): MeowDatabase {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        return MeowDatabase(driver)
    }

    private fun asset(id: Long, balance: Long) = Assets(
        id = id, type_id = 1, type = 1, type_name = "cash", type_title = "现金",
        name = "卡$id", desc = "", icon = "", currency = "CNY",
        create_date = 0, update_date = 0, credit_line = 0, repayment_date = 0,
        statement_date = 0, is_remind = 0, is_total_assets = 1, is_next_bills = 0,
        status = 1, balance_cents = balance,
    )

    private fun bill(
        clientId: String,
        money: Long = 1000,
        bookId: Long = 1,
        fromAsset: Long = 0,
        day: Long = 20261101,
    ) = Bill(
        member_id = 0, client_id = clientId, money = money, refund_money = 0,
        type = TYPE_EXPENSE, exchange = 0, book_id = bookId, member_cate_id = 1, currency = "CNY",
        day = day, desc = clientId, not_in_budget = 0, images = "", update_date = 0,
        create_date = 0, status = 0, to_assets_id = 0, from_assets_id = fromAsset,
        interest = 0, interest_reckon_type = 0, tag_ids = "", source = 0, import_id = 0L,
        repayment_day = 0, local_create_time = 0, local_update_time = 0,
        installment_plan_id = "", installment_num = 0, installment_money = 0,
        installment_interest = 0,
    )

    @Test
    fun batchUpdateChangesBookOnly() {
        val db = database()
        val repo = BillsRepository(db)
        repo.save(bill("a"))
        repo.save(bill("b"))

        val changed = repo.batchUpdate(0, listOf("a", "b"), bookId = 7)

        assertEquals(2, changed)
        assertEquals(7, db.billQueries.selectOne(0, "a").executeAsOne().book_id)
        assertEquals(1, db.billQueries.selectOne(0, "a").executeAsOne().member_cate_id)
        assertEquals(7, db.billQueries.selectOne(0, "b").executeAsOne().book_id)
    }

    @Test
    fun batchUpdateChangesAssetAndDay() {
        val db = database()
        db.assetQueries.upsert(asset(1, 10000))
        db.assetQueries.upsert(asset(2, 10000))
        val repo = BillsRepository(db)
        repo.saveWithBalance(bill("a", money = 2000, fromAsset = 1))
        assertEquals(8000, db.assetQueries.selectOne(1).executeAsOne().balance_cents)

        val changed = repo.batchUpdate(0, listOf("a"), assetId = 2, day = 20261115)

        assertEquals(1, changed)
        val updated = db.billQueries.selectOne(0, "a").executeAsOne()
        assertEquals(2, updated.from_assets_id)
        assertEquals(20261115, updated.day)
        assertEquals(10000, db.assetQueries.selectOne(1).executeAsOne().balance_cents)
        assertEquals(8000, db.assetQueries.selectOne(2).executeAsOne().balance_cents)
    }

    @Test
    fun batchUpdateIgnoresUnknownClientId() {
        val db = database()
        val repo = BillsRepository(db)
        repo.save(bill("a"))

        val changed = repo.batchUpdate(0, listOf("a", "missing"), cateId = 5)

        assertEquals(1, changed)
        assertEquals(5, db.billQueries.selectOne(0, "a").executeAsOne().member_cate_id)
        assertTrue(db.billQueries.selectAll().executeAsList().none { it.client_id == "missing" })
    }

    @Test
    fun batchUpdateEmptyListReturnsZero() {
        val db = database()
        val repo = BillsRepository(db)
        repo.save(bill("a"))

        assertEquals(0, repo.batchUpdate(0, emptyList(), cateId = 9))
        assertEquals(1, db.billQueries.selectOne(0, "a").executeAsOne().member_cate_id)
        assertEquals(0, repo.batchDelete(0, emptyList()))
        assertEquals(0, repo.batchSetTags(0, emptyList(), listOf(1)))
    }

    @Test
    fun batchSetTagsIsIdempotent() {
        val db = database()
        val repo = BillsRepository(db)
        repo.save(bill("a"))

        repo.batchSetTags(0, listOf("a"), listOf(1, 2))
        repo.batchSetTags(0, listOf("a"), listOf(1, 2))

        val links = db.s2Queries.selectTagsOfBill("a", 0).executeAsList()
        assertEquals(listOf(1L, 2L), links.map { it.tag_id })
        assertEquals("1,2", db.billQueries.selectOne(0, "a").executeAsOne().tag_ids)
    }

    @Test
    fun batchDeleteRollsBackAssetBalance() {
        val db = database()
        db.assetQueries.upsert(asset(1, 10000))
        val repo = BillsRepository(db)
        repo.saveWithBalance(bill("a", money = 2000, fromAsset = 1))
        repo.saveWithBalance(bill("b", money = 1500, fromAsset = 1))
        repo.save(bill("c", money = 700))
        val before = db.assetQueries.selectOne(1).executeAsOne().balance_cents
        val deletedExpense = db.billQueries.selectOne(0, "a").executeAsOne().money +
            db.billQueries.selectOne(0, "b").executeAsOne().money

        val deleted = repo.batchDelete(0, listOf("a", "b", "c"))

        assertEquals(3, deleted)
        val after = db.assetQueries.selectOne(1).executeAsOne().balance_cents
        assertEquals(deletedExpense, after - before)
        assertTrue(db.billQueries.selectAll().executeAsList().isEmpty())
    }

    @Test
    fun batchUpdateEnqueuesSync() {
        val db = database()
        val engine = SyncEngine(db)
        val repo = BillsRepository(db, engine)
        repo.save(bill("a"))
        repo.save(bill("b"))
        val before = engine.pendingCount()

        repo.batchUpdate(0, listOf("a", "b"), cateId = 3)

        assertEquals(2, engine.pendingCount() - before)
    }
}
