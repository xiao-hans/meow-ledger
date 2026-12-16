package com.meow.ledger.shared.manage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.db.Bill
import com.meow.ledger.shared.db.MeowDatabase
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * M13 搜索：日期区间、起止写反自动交换、账本过滤。
 *
 * 搜索在内存库离线完成；`0` 表示该条件不限。
 */
class ExchangeSearchTest {

    private fun database(): MeowDatabase {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        return MeowDatabase(driver)
    }

    private fun bill(clientId: String, day: Long, bookId: Long = 1, desc: String = clientId) = Bill(
        member_id = 0, client_id = clientId, money = 1000, refund_money = 0,
        type = TYPE_EXPENSE, exchange = 0, book_id = bookId, member_cate_id = 1, currency = "CNY",
        day = day, desc = desc, not_in_budget = 0, images = "", update_date = 0,
        create_date = 0, status = 0, to_assets_id = 0, from_assets_id = 0,
        interest = 0, interest_reckon_type = 0, tag_ids = "", source = 0, import_id = 0L,
        repayment_day = 0, local_create_time = 0, local_update_time = 0,
        installment_plan_id = "", installment_num = 0, installment_money = 0,
        installment_interest = 0,
    )

    @Test
    fun searchFiltersByDayRange() {
        val db = database()
        val repo = ExchangeRepository(db)
        seedThreeDays(db)

        val hits = repo.search("", fromDay = 20261101, toDay = 20261130)

        assertEquals(setOf("月初", "月中"), hits.map { it.desc }.toSet())
    }

    @Test
    fun searchSwapsReversedRange() {
        val db = database()
        val repo = ExchangeRepository(db)
        seedThreeDays(db)

        // 起止写反：交换后仍应命中区间内的两笔，而不是空结果。
        val hits = repo.search("", fromDay = 20261130, toDay = 20261101)

        assertEquals(setOf("月初", "月中"), hits.map { it.desc }.toSet())
    }

    @Test
    fun searchFiltersByBook() {
        val db = database()
        val repo = ExchangeRepository(db)
        db.billQueries.upsert(bill("a", 20261110, bookId = 1, desc = "甲账本"))
        db.billQueries.upsert(bill("b", 20261111, bookId = 2, desc = "乙账本"))

        assertEquals(2, repo.search("", bookId = 0).size)
        assertEquals(1, repo.search("", bookId = 1).size)
        assertEquals(0, repo.search("", bookId = 9).size)
        assertEquals("乙账本", repo.search("", bookId = 2).single().desc)
    }

    private fun seedThreeDays(db: MeowDatabase) {
        db.billQueries.upsert(bill("d1", 20261101, desc = "月初"))
        db.billQueries.upsert(bill("d2", 20261115, desc = "月中"))
        db.billQueries.upsert(bill("d3", 20261201, desc = "月末"))
    }
}
