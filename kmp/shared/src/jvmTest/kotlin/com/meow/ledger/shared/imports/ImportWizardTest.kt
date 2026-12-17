package com.meow.ledger.shared.imports

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.bills.DEFAULT_CATEGORIES
import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.bills.TYPE_INCOME
import com.meow.ledger.shared.bills.ensureLedgerDefaults
import com.meow.ledger.shared.db.Assets
import com.meow.ledger.shared.db.Category
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.db.Tag
import com.meow.ledger.shared.manage.AssetRepository
import com.meow.ledger.shared.manage.DEFAULT_BOOK_ID
import com.meow.ledger.shared.manage.ImportDraft
import com.meow.ledger.shared.manage.ImportPlatform
import com.meow.ledger.shared.manage.ImportReviewRow
import com.meow.ledger.shared.manage.ImportStep
import com.meow.ledger.shared.manage.ImportWizard
import com.meow.ledger.shared.manage.parseCsv
import com.meow.ledger.shared.manage.parseSampleCsv
import com.meow.ledger.shared.manage.validDay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ImportWizardTest {
    private fun db(): MeowDatabase {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val database = MeowDatabase(driver)
        ensureLedgerDefaults(database)
        return database
    }

    private fun categories(): List<Category> = DEFAULT_CATEGORIES.map { (id, type, title) ->
        Category(id, 0, id, type, title, id, "", "", 0, 1, id, 0)
    }

    private fun assets(database: MeowDatabase): List<Assets> = AssetRepository(database).all()

    private fun tags(): List<Tag> = emptyList()

    private fun sampleCsv(vararg lines: String): String =
        "类型,分类,时间,金额,账户,账本,标签,记账人,备注,已退款金额\n" + lines.joinToString("\n") + "\n"

    private fun draft(database: MeowDatabase, text: String): ImportDraft = ImportWizard.build(
        rawText = text,
        fileName = "test.csv",
        platform = ImportPlatform.GENERIC,
        bookId = DEFAULT_BOOK_ID,
        categories = categories(),
        assets = assets(database),
        tags = tags(),
    )

    @Test
    fun sampleCsvKeepsAccountBookTagAndRefund() {
        val text = sampleCsv("支出,餐饮,2026/11/10 12:30,45.90,微信,日常账本,旅行,本机,午餐,3.00")
        val row = parseSampleCsv(text).single()
        assertEquals("微信", row.account)
        assertEquals("日常账本", row.book)
        assertEquals("旅行", row.tags)
        assertEquals("本机", row.recorder)
        assertEquals("3.00", row.refundMoney)
    }

    @Test
    fun selfFormatCsvKeepsBookAccountAndTags() {
        val text = "日期,类型,分类,金额(元),备注,账本,账户,标签\n" +
            "20261110,支出,餐饮,45.90,午餐,日常账本,现金,\"1,2\"\n"
        val row = parseCsv(text).single()
        assertEquals(20261110L, row.day)
        assertEquals(TYPE_EXPENSE, row.type)
        assertEquals("餐饮", row.category)
        assertEquals("45.90", row.money)
        assertEquals("午餐", row.desc)
        assertEquals("日常账本", row.book)
        assertEquals("现金", row.account)
        assertEquals("1,2", row.tags)
    }

    @Test
    fun parseRejectsShortDateInsteadOfInventingOne() {
        val rows = parseCsv("2026/1/5,支出,餐饮,10.00,午餐\n")
        assertTrue(rows.isEmpty() || rows.none { it.day == 202615L })
    }

    @Test
    fun validDayRejectsOutOfRange() {
        assertFalse(validDay(20261310L))
        assertFalse(validDay(20261132L))
        assertFalse(validDay(0L))
        assertTrue(validDay(20261110L))
    }

    @Test
    fun buildPreselectsEverythingAndPrematches() {
        val database = db()
        val text = sampleCsv(
            "支出,餐饮,2026/11/10 12:30,45.90,微信,日常账本,,本机,午餐,0.00",
            "支出,交通,2026/11/11 12:30,12.00,现金,日常账本,,本机,地铁,0.00",
        )
        val built = draft(database, text)
        assertTrue(built.rows.all { it.selected })
        assertEquals(1L, built.rows[0].categoryId)
        assertEquals(2L, built.rows[1].categoryId)
        assertEquals(1L, built.rows[1].assetId)
    }

    @Test
    fun buildReportsEmptyFile() {
        val database = db()
        assertTrue(draft(database, "").parseError.isNotEmpty())
        assertTrue(draft(database, "\n\n").parseError.isNotEmpty())
    }

    @Test
    fun buildReportsHeaderOnly() {
        val built = draft(db(), "类型,分类,时间,金额,账户,账本,标签,记账人,备注,已退款金额\n")
        assertTrue(built.parseError.contains("没有账单行"))
    }

    @Test
    fun blockReasonDemandsSelectionFirst() {
        val database = db()
        val built = ImportWizard.selectAll(
            draft(database, sampleCsv("支出,餐饮,2026/11/10 12:30,45.90,现金,日常账本,,本机,午餐,0.00")),
            false,
        )
        assertTrue(ImportWizard.blockReason(built)!!.contains("一笔都没选"))
    }

    @Test
    fun blockReasonDemandsCategoryThenAsset() {
        val database = db()
        val built = draft(
            database,
            sampleCsv("支出,未知分类,2026/11/10 12:30,45.90,未知账户,日常账本,,本机,午餐,0.00"),
        )
        assertTrue(ImportWizard.blockReason(built)!!.contains("100002"))
    }

    @Test
    fun remapCategoryFillsAllRowsOfSameName() {
        val database = db()
        val text = sampleCsv(
            "支出,未知分类,2026/11/10 12:30,45.90,现金,日常账本,,本机,午餐1,0.00",
            "支出,未知分类,2026/11/11 12:30,12.00,现金,日常账本,,本机,午餐2,0.00",
            "支出,未知分类,2026/11/12 12:30,3.00,现金,日常账本,,本机,午餐3,0.00",
        )
        val mapped = ImportWizard.remapCategory(draft(database, text), "未知分类", 9L)
        assertTrue(mapped.rows.all { it.categoryId == 9L })
    }

    @Test
    fun remapAccountZeroMeansNotCounted() {
        val database = db()
        val text = sampleCsv(
            "支出,餐饮,2026/11/10 12:30,45.90,余额宝,日常账本,,本机,午餐1,0.00",
            "支出,餐饮,2026/11/11 12:30,12.00,余额宝,日常账本,,本机,午餐2,0.00",
        )
        val mapped = ImportWizard.remapAccount(draft(database, text), "余额宝", 0L)
        assertTrue(mapped.rows.all { it.assetId == 0L })
        assertEquals(null, ImportWizard.blockReason(mapped))
    }

    @Test
    fun summarizeSplitsExpenseAndIncome() {
        val database = db()
        val text = sampleCsv(
            "支出,餐饮,2026/11/10 12:30,45.50,现金,日常账本,,本机,午餐,0.00",
            "收入,工资,2026/11/01 09:00,20000,现金,日常账本,,本机,十一月工资,0.00",
            "支出,餐饮,2026/11/12 12:30,乱写,现金,日常账本,,本机,坏金额,0.00",
        )
        val summary = ImportWizard.summarize(draft(database, text))
        assertEquals(3, summary.total)
        assertEquals(3, summary.selected)
        assertEquals(4550L, summary.expenseCents)
        assertEquals(2_000_000L, summary.incomeCents)
        assertEquals(1, summary.invalid)
    }

    @Test
    fun toRowsKeepsOverridesAndDropsUnselected() {
        val database = db()
        val text = sampleCsv(
            "支出,餐饮,2026/11/10 12:30,45.90,现金,日常账本,,本机,午餐,0.00",
            "支出,交通,2026/11/11 12:30,12.00,现金,日常账本,,本机,地铁,0.00",
        )
        var built = draft(database, text)
        built = ImportWizard.setSelected(built, 1, false)
        built = ImportWizard.setCategory(built, 0, 5L)
        val rows = ImportWizard.toRows(built)
        assertEquals(1, rows.size)
        assertEquals(5L, rows.single().categoryId)
    }

    @Test
    fun encodeCompactRoundTripsDraft() {
        val database = db()
        var built = draft(
            database,
            sampleCsv(
                "支出,餐饮,2026/11/10 12:30,45.90,现金,日常账本,,本机,午餐,0.00",
                "支出,交通,2026/11/11 12:30,12.00,现金,日常账本,,本机,地铁,0.00",
            ),
        )
        built = ImportWizard.setCategory(built, 0, 5L)
        built = ImportWizard.setAsset(built, 1, 0L)
        assertEquals(built, ImportWizard.decodeCompact(ImportWizard.encodeCompact(built)))
    }

    @Test
    fun encodeCompactDropsOversizeRawText() {
        val built = ImportDraft(
            step = ImportStep.REVIEW,
            rawText = sampleCsv("支出,餐饮,2026/11/10 12:30,45.90,现金,日常账本,,本机,午餐,0.00") + "x".repeat(300_000),
            rows = listOf(ImportReviewRow(parseSampleCsv(sampleCsv("支出,餐饮,2026/11/10 12:30,45.90,现金,日常账本,,本机,午餐,0.00")).single())),
        )
        val restored = ImportWizard.decodeCompact(ImportWizard.encodeCompact(built))
        assertEquals(ImportStep.SOURCE, restored.step)
    }
}
