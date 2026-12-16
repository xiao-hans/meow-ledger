package com.meow.ledger.shared.bills

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.db.Refund_bill
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * M4 账单：退款统计边界（纯函数 + 仓储组合）。
 *
 * [refundedCents] 只计 status = 0 且 client_id 非空的行；[netPaid] 是实付，不为负。
 */
class RefundNetBoundaryTest {

    private fun refund(clientId: String, money: Long, status: Long): Refund_bill = Refund_bill(
        id = "r-$clientId-$money-$status",
        client_id = clientId,
        member_id = 0,
        money = money,
        asset_id = 0,
        day = 20261115,
        desc = "",
        images = "",
        source = 0,
        status = status,
        create_date = 0,
        update_date = 0,
    )

    @Test
    fun onlyActiveRefundsWithClientIdCount() {
        val refunds = listOf(
            refund("bill-1", 1000, 0),
            refund("bill-1", 500, 0),
            refund("bill-1", 700, 1),       // 已撤销，不计
            refund("", 900, 0),             // 空 client_id，不计
        )
        assertEquals(1500L, refundedCents(refunds))
    }

    @Test
    fun netPaidNeverGoesNegative() {
        assertEquals(8500L, netPaid(10000, 1500))
        assertEquals(0L, netPaid(10000, 10000))
        // 退款合计理论上被 add/update 拦住，但统计口径本身要抗脏数据。
        assertEquals(0L, netPaid(10000, 12000))
    }

    @Test
    fun addRejectsRefundExceedingBillAndKeepsState() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val repo = RefundRepository(MeowDatabase(driver))
        repo.add("bill-1", 10000, 6000, 20261115)
        // 合计 6000 + 5000 > 10000，应被拒绝且不写入。
        try {
            repo.add("bill-1", 10000, 5000, 20261115)
            kotlin.test.fail("超出原账单的退款必须被拒绝")
        } catch (e: RefundTooLarge) {
            assertEquals(10000L, e.billCents)
            assertEquals(6000L, e.alreadyCents)
            assertEquals(5000L, e.addingCents)
        }
        assertEquals(6000L, refundedCents(repo.ofBill("bill-1")))
    }

    @Test
    fun removeRestoresRefundBudget() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val repo = RefundRepository(MeowDatabase(driver))
        val first = repo.add("bill-1", 10000, 6000, 20261115)
        val second = repo.add("bill-1", 10000, 4000, 20261115)
        assertEquals(10000L, refundedCents(repo.ofBill("bill-1")))
        repo.remove(first.id)
        assertEquals(4000L, refundedCents(repo.ofBill("bill-1")))
        assertEquals(1, repo.ofBill("bill-1").size)
        assertEquals(second.id, repo.ofBill("bill-1").single().id)
    }
}
