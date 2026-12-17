package com.meow.ledger.shared.imports

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.bills.seedCategoriesIfEmpty
import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.manage.ExchangeRepository
import com.meow.ledger.shared.manage.ImportRow
import com.meow.ledger.shared.manage.SOURCE_IMPORT
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * M13 导入导出：CSV 往返与幂等边界。
 *
 * 覆盖「导出→再导入不重复」「备注金额日期重复键去重」「非法行跳过且不写入」
 * 「引号/逗号单元格解析」。解析后的导入在内存库离线完成，不依赖真实文件。
 */
class ExchangeRoundTripTest {

    private fun repo(): ExchangeRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        seedCategoriesIfEmpty(db)
        return ExchangeRepository(db)
    }

    @Test
    fun selfFormatCsvRoundTripsWithoutCreatingDuplicates() {
        val repo = repo()
        val rows = listOf(
            ImportRow(20261110, TYPE_EXPENSE, "餐饮", "45.50", "午餐"),
            ImportRow(20261111, TYPE_EXPENSE, "交通", "12.00", "地铁"),
        )
        val first = repo.importRows(rows, SOURCE_IMPORT, 0)
        assertEquals(2, first.created)

        val csv = repo.csv()
        assertTrue(csv.startsWith("﻿日期,类型,分类,金额(元)"))
        // 导出格式自身可被 importCsv 解析回来，且按「备注+金额+日期」判重，不会新增。
        val second = repo.importCsv(csv, SOURCE_IMPORT, 0)
        assertEquals(0, second.created)
        assertEquals(2, second.duplicate)
        assertEquals(2, repo.all().size)
    }

    @Test
    fun duplicateRowsWithinOneImportAreCollapsed() {
        val repo = repo()
        val row = ImportRow(20261115, TYPE_EXPENSE, "餐饮", "9.90", "咖啡")
        val outcome = repo.importRows(listOf(row, row, row), SOURCE_IMPORT, 0)
        assertEquals(1, outcome.created)
        assertEquals(2, outcome.duplicate)
        assertEquals(0, outcome.skipped)
        assertEquals(1, repo.all().size)
        assertEquals(990L, repo.all().single().money)
    }

    @Test
    fun invalidAmountOrDayIsSkippedAndNotWritten() {
        val repo = repo()
        val outcomes = repo.importRows(
            listOf(
                ImportRow(20261115, TYPE_EXPENSE, "餐饮", "abc", "坏金额"),
                ImportRow(20261115, TYPE_EXPENSE, "餐饮", "0.00", "零金额"),
                ImportRow(0, TYPE_EXPENSE, "餐饮", "10.00", "坏日期"),
                ImportRow(20261115, TYPE_EXPENSE, "餐饮", "3.21", "有效"),
            ),
            SOURCE_IMPORT,
            0,
        )
        assertEquals(1, outcomes.created)
        assertEquals(3, outcomes.skipped)
        assertEquals(1, repo.all().size)
        assertEquals("有效", repo.all().single().desc)
        assertEquals(321L, repo.all().single().money)
    }

    @Test
    fun csvRoundTripKeepsCommasInDescription() {
        val repo = repo()
        val desc = "午餐,公司聚餐"
        val outcome = repo.importRows(
            listOf(ImportRow(20261116, TYPE_EXPENSE, "餐饮", "20.00", desc)),
            SOURCE_IMPORT,
            0,
        )
        assertEquals(1, outcome.created)

        val csv = repo.csv()
        assertTrue(csv.contains("\"午餐,公司聚餐\""), "CSV should quote cells with commas: $csv")
        val other = repo()
        val imported = other.importCsv(csv, SOURCE_IMPORT, 0)
        assertEquals(1, imported.created)
        assertEquals(0, imported.skipped)
        assertEquals(desc, other.all().single().desc)
        assertEquals(2000L, other.all().single().money)
    }
}
