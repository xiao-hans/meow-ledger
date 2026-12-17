package com.meow.ledger.shared.stats

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.db.Bill
import com.meow.ledger.shared.db.MeowDatabase
import kotlin.test.Test
import kotlin.test.assertEquals

class StatsMonthStartTest {
    private fun database(): MeowDatabase {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        return MeowDatabase(driver)
    }

    private fun expense(clientId: String, day: Long, money: Long) = Bill(
        member_id = 0, client_id = clientId, money = money, refund_money = 0, type = TYPE_EXPENSE,
        exchange = 0, book_id = 0, member_cate_id = 1, currency = "CNY", day = day, desc = "x",
        not_in_budget = 0, images = "", update_date = 0, create_date = 0, status = 0,
        to_assets_id = 0, from_assets_id = 0, interest = 0, interest_reckon_type = 0, tag_ids = "",
        source = 0, import_id = 0, repayment_day = 0, local_create_time = 0, local_update_time = 0,
        installment_plan_id = "", installment_num = 0, installment_money = 0, installment_interest = 0,
    )

    @Test
    fun trendBucketsByLogicalMonth() {
        val db = database()
        db.billQueries.upsert(expense("a", 20261114, 1000))
        db.billQueries.upsert(expense("b", 20261115, 2000))
        db.billQueries.upsert(expense("c", 20261214, 3000))
        val trend = StatsRepository(db).trendOfRange(
            20261101, 20261231, TrendPeriod.MONTH, bookId = 0, monthStartDate = 15,
        )
        assertEquals(listOf(202610, 202611, 202612), trend.map { it.key })
        assertEquals(listOf(1000L, 5000L, 0L), trend.map { it.expense })
    }

    @Test
    fun monthsOfYearCoversLogicalYear() {
        val db = database()
        db.billQueries.upsert(expense("a", 20260110, 1000))
        db.billQueries.upsert(expense("b", 20260115, 2000))
        val months = StatsRepository(db).monthsOfYear(2026, 0, 15)
        assertEquals(12, months.size)
        assertEquals(202601, months.first().key)
        assertEquals(2000, months.first().expense)
    }

    @Test
    fun periodSpanHonoursStartDay() {
        assertEquals(20261115L to 20261214L, periodSpan(TrendPeriod.MONTH, 1, 20261120, 15))
    }
}
