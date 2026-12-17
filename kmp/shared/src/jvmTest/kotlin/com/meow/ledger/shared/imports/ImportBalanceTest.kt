package com.meow.ledger.shared.imports

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.bills.TYPE_INCOME
import com.meow.ledger.shared.bills.ensureLedgerDefaults
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.manage.AccountRepository
import com.meow.ledger.shared.manage.AssetRepository
import com.meow.ledger.shared.manage.ExchangeRepository
import com.meow.ledger.shared.manage.ImportRow
import com.meow.ledger.shared.manage.SOURCE_IMPORT
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ImportBalanceTest {
    private fun db(): MeowDatabase {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val database = MeowDatabase(driver)
        ensureLedgerDefaults(database)
        return database
    }

    private fun row(
        day: Long = 20261110L,
        type: Long = TYPE_EXPENSE,
        category: String = "餐饮",
        money: String = "45.50",
        desc: String = "午餐",
        account: String = "",
        refundMoney: String = "",
    ) = ImportRow(day, type, category, money, desc, account = account, refundMoney = refundMoney)

    @Test
    fun importMovesAssetBalanceThroughSaveWithBalance() {
        val database = db()
        val outcome = ExchangeRepository(database).importRows(
            listOf(row(account = "现金")), SOURCE_IMPORT, 0,
        )
        assertEquals(1, outcome.created)
        assertEquals(-4_550L, AssetRepository(database).one(1L)!!.balance_cents)
    }

    @Test
    fun incomeAddsToToAssets() {
        val database = db()
        val outcome = ExchangeRepository(database).importRows(
            listOf(row(type = TYPE_INCOME, category = "工资", account = "现金")), SOURCE_IMPORT, 0,
        )
        assertEquals(1, outcome.created)
        assertEquals(4_550L, AssetRepository(database).one(1L)!!.balance_cents)
    }

    @Test
    fun unknownAccountLeavesBalanceUntouched() {
        val database = db()
        val outcome = ExchangeRepository(database).importRows(listOf(row()), SOURCE_IMPORT, 0)
        assertEquals(1, outcome.created)
        assertEquals(0L, AssetRepository(database).one(1L)!!.balance_cents)
    }

    @Test
    fun unknownCategoryIsSkippedNotSilentlyFilled() {
        val database = db()
        val repo = ExchangeRepository(database)
        val outcome = repo.importRows(listOf(row(category = "不存在的分类")), SOURCE_IMPORT, 0)
        assertEquals(1, outcome.skipped)
        assertEquals(0, outcome.created)
        assertTrue(repo.all().isEmpty())
    }

    @Test
    fun importWritesBatchIdToBills() {
        val database = db()
        val repo = ExchangeRepository(database)
        repo.importRows(listOf(row()), SOURCE_IMPORT, 0, importId = 777L)
        assertEquals(777L, repo.all().single().import_id)
    }

    @Test
    fun billsOfImportFiltersByBatch() {
        val database = db()
        val repo = ExchangeRepository(database)
        repo.importRows(listOf(row(desc = "第一批")), SOURCE_IMPORT, 0, importId = 1L)
        repo.importRows(listOf(row(desc = "第二批")), SOURCE_IMPORT, 0, importId = 2L)
        val bills = AccountRepository(database).billsOfImport(1L)
        assertEquals(1, bills.size)
        assertEquals("第一批", bills.single().desc)
    }

    @Test
    fun refundColumnIsPersisted() {
        val database = db()
        val repo = ExchangeRepository(database)
        repo.importRows(listOf(row(refundMoney = "3.00")), SOURCE_IMPORT, 0)
        assertEquals(300L, repo.all().single().refund_money)
    }
}
