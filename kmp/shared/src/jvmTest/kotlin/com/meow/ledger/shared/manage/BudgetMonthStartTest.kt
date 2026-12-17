package com.meow.ledger.shared.manage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.bills.BillsRepository
import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.db.Bill
import com.meow.ledger.shared.db.Bill_book
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.db.Member_book
import kotlin.test.Test
import kotlin.test.assertEquals

class BudgetMonthStartTest {
    private fun database(withBookRow: Boolean, billBookId: Long): MeowDatabase {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        if (withBookRow) {
            db.bookQueries.upsert(Bill_book(2, "账本2", 1, "book", "", 0, 15))
        }
        db.memberQueries.upsertMember(Member_book(0, 99, 1))
        db.billQueries.upsert(expense("a", 20261114, 1000, billBookId))
        db.billQueries.upsert(expense("b", 20261115, 2000, billBookId))
        db.billQueries.upsert(expense("c", 20261214, 3000, billBookId))
        return db
    }

    private fun expense(clientId: String, day: Long, money: Long, bookId: Long) = Bill(
        member_id = 0, client_id = clientId, money = money, refund_money = 0, type = TYPE_EXPENSE,
        exchange = 0, book_id = bookId, member_cate_id = 1, currency = "CNY", day = day, desc = "x",
        not_in_budget = 0, images = "", update_date = 0, create_date = 0, status = 0,
        to_assets_id = 0, from_assets_id = 0, interest = 0, interest_reckon_type = 0, tag_ids = "",
        source = 0, import_id = 0, repayment_day = 0, local_create_time = 0, local_update_time = 0,
        installment_plan_id = "", installment_num = 0, installment_money = 0, installment_interest = 0,
    )

    @Test
    fun viewSumsLogicalMonthWindow() {
        val view = BudgetRepository(database(withBookRow = true, billBookId = 2)).view(202611, bookId = 2)
        assertEquals(5000, view.spent)
        assertEquals(15, view.monthStartDate)
    }

    @Test
    fun missingBookRowFallsBackToDay1() {
        val view = BudgetRepository(database(withBookRow = false, billBookId = 99)).view(202611, bookId = 99)
        assertEquals(3000, view.spent)
        assertEquals(1, view.monthStartDate)
    }

    @Test
    fun remainingDaysHonoursStartDay() {
        assertEquals(25, remainingDays(202611, 20261120, 15))
    }
}
