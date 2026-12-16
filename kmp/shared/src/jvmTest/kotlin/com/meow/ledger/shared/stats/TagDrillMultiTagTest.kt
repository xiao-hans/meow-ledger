package com.meow.ledger.shared.stats

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.db.Bill
import com.meow.ledger.shared.db.Bill_tag
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.db.Refund_bill
import com.meow.ledger.shared.db.Tag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 标签统计的多对多口径：一笔多标签各计一次、金额各自全额计入。 */
class TagDrillMultiTagTest {

    private fun seed(): Pair<MeowDatabase, TagDrill> {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        return db to TagDrill(db)
    }

    private fun bill(clientId: String, money: Long, day: Long = 20261101) = Bill(
        member_id = 0, client_id = clientId, money = money, refund_money = 0, type = TYPE_EXPENSE,
        exchange = 0, book_id = 1, member_cate_id = 1, currency = "CNY", day = day, desc = clientId,
        not_in_budget = 0, images = "", update_date = 0, create_date = 0, status = 0,
        to_assets_id = 0, from_assets_id = 0, interest = 0, interest_reckon_type = 0, tag_ids = "",
        source = 0, import_id = 0L, repayment_day = 0, local_create_time = 0, local_update_time = 0,
        installment_plan_id = "", installment_num = 0, installment_money = 0, installment_interest = 0,
    )

    private fun tag(id: Long, name: String) = Tag(
        tag_id = id, book_id = 1, member_id = 0, name = name, sort = id,
        create_date = 0, update_date = 0,
    )

    private fun link(db: MeowDatabase, clientId: String, tagId: Long) {
        db.s2Queries.upsertBillTag(Bill_tag(client_id = clientId, member_id = 0, tag_id = tagId))
    }

    @Test
    fun oneBillTwoTagsCountedTwice() {
        val (db, drill) = seed()
        db.billQueries.upsert(bill("a", 10000))
        db.tagQueries.upsert(tag(1, "聚餐"))
        db.tagQueries.upsert(tag(2, "报销"))
        link(db, "a", 1)
        link(db, "a", 2)

        val rows = drill.byTag(20261101, 20261130, TYPE_EXPENSE)

        assertEquals(2, rows.size)
        val byKey = rows.associateBy { it.key }
        assertEquals(10000, byKey.getValue(1).cents)
        assertEquals(1, byKey.getValue(1).count)
        assertEquals(10000, byKey.getValue(2).cents)
        assertEquals(1, byKey.getValue(2).count)
    }

    @Test
    fun twoBillsOneTagAggregates() {
        val (db, drill) = seed()
        db.billQueries.upsert(bill("a", 4000))
        db.billQueries.upsert(bill("b", 4000, day = 20261102))
        db.tagQueries.upsert(tag(1, "聚餐"))
        link(db, "a", 1)
        link(db, "b", 1)

        val rows = drill.byTag(20261101, 20261130, TYPE_EXPENSE)

        assertEquals(1, rows.size)
        assertEquals(8000, rows[0].cents)
        assertEquals(2, rows[0].count)
    }

    @Test
    fun netOfRefundAppliesPerTag() {
        val (db, drill) = seed()
        db.billQueries.upsert(bill("a", 10000))
        db.tagQueries.upsert(tag(1, "聚餐"))
        db.tagQueries.upsert(tag(2, "报销"))
        link(db, "a", 1)
        link(db, "a", 2)
        db.refundQueries.upsert(
            Refund_bill(
                id = "r1", client_id = "a", member_id = 0, money = 3000, day = 20261102,
                desc = "退款", images = "", asset_id = 0, source = 0, status = 0,
                create_date = 0, update_date = 0,
            ),
        )

        val rows = drill.byTag(20261101, 20261130, TYPE_EXPENSE)

        assertEquals(listOf(7000L, 7000L), rows.map { it.cents })
    }

    @Test
    fun unlinkedBillNotCounted() {
        val (db, drill) = seed()
        db.billQueries.upsert(bill("a", 10000))
        db.billQueries.upsert(bill("b", 5000))
        db.tagQueries.upsert(tag(1, "聚餐"))
        link(db, "a", 1)

        val rows = drill.byTag(20261101, 20261130, TYPE_EXPENSE)

        assertEquals(1, rows.size)
        assertEquals(10000, rows[0].cents)
        assertEquals(1, rows[0].count)
        assertTrue(rows.none { it.key == 0L })
    }
}
