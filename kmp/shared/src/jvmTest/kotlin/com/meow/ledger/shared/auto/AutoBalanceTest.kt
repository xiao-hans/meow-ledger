package com.meow.ledger.shared.auto

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.db.Assets
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.db.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

/** 自动记账确认入账时，账户余额必须跟着动；规则里的账户优先。 */
class AutoBalanceTest {

    private fun setup(): Pair<MeowDatabase, AutoRepository> {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        db.assetQueries.upsert(asset(1, 10000))
        db.assetQueries.upsert(asset(2, 10000))
        return db to AutoRepository(db)
    }

    private fun asset(id: Long, balance: Long) = Assets(
        id = id, type_id = 1, type = 1, type_name = "bank", type_title = "储蓄卡",
        name = "卡$id", desc = "", icon = "", currency = "CNY",
        create_date = 0, update_date = 0, credit_line = 0, repayment_date = 0,
        statement_date = 0, is_remind = 0, is_total_assets = 1, is_next_bills = 0,
        status = 1, balance_cents = balance,
    )

    private fun rule(keyWord: String, assetsId: Long, type: Long = 1L) = Rule(
        id = keyWord.hashCode().toLong(), key_word = keyWord, source = 0, member_id = 0,
        type = type, book_id = 0, member_cate_id = 9, assets_id = assetsId, tag_ids = "",
        create_date = 0, update_date = 0,
    )

    private fun balance(db: MeowDatabase, id: Long): Long =
        db.assetQueries.selectOne(id).executeAsOne().balance_cents

    @Test
    fun expenseConfirmDeductsFromRuleAsset() {
        val (db, repo) = setup()
        db.ruleQueries.upsert(rule("瑞幸", 2))
        val event = repo.capture("在 瑞幸咖啡 消费 ¥23.50", "notification", occurredAt = 1_700_000_000_000L)
        assertEquals(1, event.created)
        repo.confirm(repo.pending().single())
        assertEquals(10000, balance(db, 1))
        assertEquals(7650, balance(db, 2))
    }

    @Test
    fun incomeConfirmCreditsRuleAsset() {
        val (db, repo) = setup()
        db.ruleQueries.upsert(rule("工资", 2, type = 2L))
        repo.capture("工资到账 ¥30.00", "notification", occurredAt = 1_700_000_000_000L)
        val event = repo.pending().single()
        repo.confirm(event)
        assertEquals(13000, balance(db, 2))
        val bill = db.billQueries.selectAll().executeAsList().single()
        assertEquals(0L, bill.from_assets_id)
        assertEquals(2L, bill.to_assets_id)
    }

    @Test
    fun editCanOverrideAsset() {
        val (db, repo) = setup()
        db.ruleQueries.upsert(rule("瑞幸", 2))
        repo.capture("在 瑞幸咖啡 消费 ¥23.50", "notification", occurredAt = 1_700_000_000_000L)
        val event = repo.pending().single()
        repo.confirm(event, edit = PendingEdit(event.money, "请客", 9L, assetsId = 1L))
        assertEquals(7650, balance(db, 1))
        assertEquals(10000, balance(db, 2))
    }

    @Test
    fun confirmAllAppliesEveryBill() {
        val (db, repo) = setup()
        db.ruleQueries.upsert(rule("瑞幸", 2))
        repo.capture("在 瑞幸咖啡 消费 ¥23.50", "notification", occurredAt = 1_700_000_000_000L)
        repo.capture("在 瑞幸咖啡 消费 ¥16.50", "notification", occurredAt = 1_700_000_120_000L)
        val ids = repo.pending().map { it.id }
        assertEquals(2, repo.confirmAll(ids))
        assertEquals(6000, balance(db, 2))
    }

    @Test
    fun reconfirmDoesNotDoubleApply() {
        val (db, repo) = setup()
        db.ruleQueries.upsert(rule("瑞幸", 2))
        repo.capture("在 瑞幸咖啡 消费 ¥23.50", "notification", occurredAt = 1_700_000_000_000L)
        val event = repo.pending().single()
        repo.confirm(event)
        assertEquals(0, repo.confirmAll(setOf(event.id)))
        assertEquals(7650, balance(db, 2))
    }
}
