package com.meow.ledger.shared.manage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.db.MeowDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FixedBillsTest {
    private fun repo(): FixedBillRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        return FixedBillRepository(MeowDatabase(driver))
    }

    @Test
    fun saveAndEdit() {
        val repo = repo()
        val created = repo.save("房租", 350000, fixedDay = 5)!!
        assertEquals("房租", created.desc)
        assertEquals(5, created.fixed_day)
        assertEquals(1, created.status)
        val edited = repo.save("房租", 360000, fixedDay = 6, notInBudget = true, id = created.id)!!
        assertEquals(1, repo.all().size)
        assertEquals(360000, edited.money)
        assertEquals(1, edited.not_in_budget)
    }

    @Test
    fun dayIsClampedAndBlankNameFallsBack() {
        val repo = repo()
        val row = repo.save("", 100, fixedDay = 99)!!
        assertEquals("周期账", row.desc)
        assertEquals(31, row.fixed_day)
    }

    @Test
    fun missingIdIsRejected() {
        assertNull(repo().save("房租", 100, id = "missing"))
    }

    @Test
    fun deleteKeepsOthers() {
        val repo = repo()
        val first = repo.save("房租", 100)!!
        repo.save("会员费", 200)
        repo.delete(first.id)
        assertEquals(listOf("会员费"), repo.all().map { it.desc })
    }

    @Test
    fun categoryBookAccountAndTagsArePersisted() {
        val repo = repo()
        val row = repo.save(
            "房租", 350000, memberCateId = 12L, bookId = 2L, assetsId = 7L, tagIds = "3,4",
        )!!
        assertEquals(12L, row.member_cate_id)
        assertEquals(2L, row.book_id)
        assertEquals(7L, row.assets_id)
        assertEquals("3,4", row.tag_ids)
    }

    @Test
    fun omittingNewParamsKeepsOldValues() {
        val repo = repo()
        val created = repo.save("房租", 350000, memberCateId = 12L, bookId = 2L, assetsId = 7L, tagIds = "3,4")!!
        val edited = repo.save("房租", 360000, id = created.id)!!
        assertEquals(12L, edited.member_cate_id)
        assertEquals(2L, edited.book_id)
        assertEquals(7L, edited.assets_id)
        assertEquals("3,4", edited.tag_ids)
        assertEquals(0L, edited.not_in_budget)
    }

    @Test
    fun switchingBillTypeMovesTheDefaultCategory() {
        val repo = repo()
        val expense = repo.save("房租", 350000)!!
        assertEquals(9L, expense.member_cate_id)
        val income = repo.save("房租", 350000, billType = 2L, id = expense.id)!!
        assertEquals(101L, income.member_cate_id)
    }

    @Test
    fun explicitCategorySurvivesBillTypeSwitch() {
        val repo = repo()
        val created = repo.save("房租", 350000, memberCateId = 12L)!!
        val income = repo.save("房租", 350000, billType = 2L, memberCateId = 12L, id = created.id)!!
        assertEquals(12L, income.member_cate_id)
    }

    @Test
    fun blankTagsClearThem() {
        val repo = repo()
        val created = repo.save("房租", 350000, tagIds = "3,4")!!
        assertEquals("3,4", created.tag_ids)
        assertEquals("", repo.save("房租", 350000, tagIds = "", id = created.id)!!.tag_ids)
    }

    @Test
    fun zeroAssetsIdMeansNoAccount() {
        val repo = repo()
        val row = repo.save("房租", 350000, assetsId = 0L)!!
        assertEquals(0L, row.assets_id)
    }

    @Test
    fun reminderRejectsBlankAndFiltersByBill() {
        val repo = repo()
        assertNull(repo.saveReminder("  "))
        val saved = repo.saveReminder("交房租", day = 3, hour = 25, fixedBillId = "bill-1")!!
        repo.saveReminder("其他", fixedBillId = "bill-2")
        assertEquals(23, saved.hour)
        assertEquals(listOf("交房租"), repo.remindersOf("bill-1").map { it.title })
    }

    @Test
    fun dueListsReachedRemindersOnly() {
        val repo = repo()
        repo.saveReminder("已到", day = 1, hour = 0)
        repo.saveReminder("未到", day = 28, hour = 23)
        val due = repo.due(millisOf(2026, 6, 15, 10))
        assertEquals(listOf("已到"), due.map { it.title })
    }

    @Test
    fun calendarMath() {
        assertEquals(1, dayOfMonth(millisOf(1970, 1, 1, 0)))
        assertEquals(29, dayOfMonth(millisOf(2024, 2, 29, 8)))
        assertEquals(15, dayOfMonth(millisOf(2026, 6, 15, 10)))
        assertEquals(10, hourOfDay(millisOf(2026, 6, 15, 10)))
        assertTrue(dayOfMonth(millisOf(2025, 12, 31, 23)) == 31L)
    }

    /** 公历日期换算成 UTC 毫秒，和 dayOfMonth 互为逆运算。 */
    private fun millisOf(year: Int, month: Int, day: Int, hour: Int): Long {
        var days = 0L
        for (y in 1970 until year) days += if (leap(y)) 366 else 365
        val lengths = intArrayOf(31, if (leap(year)) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
        for (m in 1 until month) days += lengths[m - 1]
        days += day - 1
        return (days * 24 + hour) * 3_600_000
    }

    private fun leap(year: Int) = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)

    // ---------------------------------------------------------------- 周期编码与推进（A3）

    @Test
    fun periodLabelsFollowSampleRegularBillGetPeriod() {
        assertEquals("每天", fixedPeriodLabel(FIXED_DAILY.toLong(), 0L))
        assertEquals("每个工作日", fixedPeriodLabel(FIXED_DAILY.toLong(), 1L))
        assertEquals("每周", fixedPeriodLabel(FIXED_WEEKLY.toLong(), 3L))
        assertEquals("每月", fixedPeriodLabel(FIXED_MONTHLY.toLong(), 15L))
    }

    @Test
    fun saveNormalizesFixedDayByCycleType() {
        val repo = repo()
        assertEquals(0L, repo.save("d", 100, fixedType = FIXED_DAILY.toLong(), fixedDay = 0L)!!.fixed_day)
        assertEquals(5L, repo.save("w", 100, fixedType = FIXED_DAILY.toLong(), fixedDay = 5L)!!.fixed_day)
        assertEquals(7L, repo.save("wk", 100, fixedType = FIXED_WEEKLY.toLong(), fixedDay = 9L)!!.fixed_day)
        assertEquals(31L, repo.save("m", 100, fixedType = FIXED_MONTHLY.toLong(), fixedDay = 35L)!!.fixed_day)
    }

    @Test
    fun advanceDailyAddsOneDay() {
        assertEquals(
            ymdToMillis(2026, 11, 16),
            advancePeriod(ymdToMillis(2026, 11, 15), FIXED_DAILY.toLong(), 0L),
        )
    }

    @Test
    fun advanceWorkdaySkipsWeekend() {
        // 2024-01-05 是周五；下一个工作日应是 01-08 周一。
        val friday = millisOf(2024, 1, 5, 9)
        assertEquals(ymdToMillis(2024, 1, 8), advancePeriod(friday, FIXED_DAILY.toLong(), 1L))
        // 周六推进同样跳到周一。
        assertEquals(ymdToMillis(2024, 1, 8), advancePeriod(millisOf(2024, 1, 6, 9), FIXED_DAILY.toLong(), 1L))
    }

    @Test
    fun advanceWeeklyKeepsWeekday() {
        assertEquals(
            ymdToMillis(2026, 11, 9),
            advancePeriod(ymdToMillis(2026, 11, 2), FIXED_WEEKLY.toLong(), 1),
        )
    }

    @Test
    fun advanceMonthlyClampsToMonthLengthAndLeapYear() {
        // 月末 31 → 30
        assertEquals(ymdToMillis(2026, 4, 30), advancePeriod(ymdToMillis(2026, 3, 31), FIXED_MONTHLY.toLong(), 31))
        // 2/29 跨平年 → 2/28，不溢出到 3/1
        assertEquals(ymdToMillis(2025, 2, 28), advancePeriod(ymdToMillis(2025, 1, 29), FIXED_MONTHLY.toLong(), 29))
        // 闰年 2/29 保留
        assertEquals(ymdToMillis(2024, 2, 29), advancePeriod(ymdToMillis(2024, 1, 29), FIXED_MONTHLY.toLong(), 29))
    }

    @Test
    fun periodKeyIsStableAcrossDayBoundary() {
        val midnight = ymdToMillis(2026, 11, 15)
        assertEquals(20261114L, periodKey(midnight - 1))
        assertEquals(20261115L, periodKey(midnight))
        assertEquals(20261115L, periodKey(midnight + 86_399_999L))
        assertEquals(20261116L, periodKey(midnight + 86_400_000L))
    }

    @Test
    fun dualAccountTypesValidateAndUseReservedCategories() {
        val repo = repo()
        val transfer = repo.save(
            "互转", 1000, billType = BILL_TYPE_MUTUAL_TRANSFER,
            assetsId = 1L, toAssetsId = 2L,
        )!!
        assertEquals(104L, transfer.member_cate_id)
        assertEquals(2L, transfer.to_assets_id)
        assertEquals(1L, transfer.not_in_budget)
        assertEquals(null, repo.save("同账户", 1000, billType = BILL_TYPE_MUTUAL_TRANSFER, assetsId = 1L, toAssetsId = 1L))
        assertEquals(null, repo.save("空账户", 1000, billType = BILL_TYPE_CREDIT_REPAYMENT, assetsId = 0L, toAssetsId = 0L))
        val repayment = repo.save("还款", 1000, billType = BILL_TYPE_CREDIT_REPAYMENT, assetsId = 3L, toAssetsId = 4L)!!
        assertEquals(101L, repayment.member_cate_id)
    }

    @Test
    fun reservedCategoryForDualTypes() {
        val repo = repo()
        val transfer = repo.save(
            "互转", 1000, billType = BILL_TYPE_MUTUAL_TRANSFER,
            memberCateId = 1L, assetsId = 1L, toAssetsId = 2L,
        )!!
        assertEquals(104L, transfer.member_cate_id)
        val repayment = repo.save(
            "还款", 1000, billType = BILL_TYPE_CREDIT_REPAYMENT,
            memberCateId = 1L, assetsId = 3L, toAssetsId = 4L,
        )!!
        assertEquals(101L, repayment.member_cate_id)
    }

    @Test
    fun feeKeepsUserBudgetChoice() {
        listOf(BILL_TYPE_MUTUAL_TRANSFER, BILL_TYPE_CREDIT_REPAYMENT).forEach { type ->
            val repo = repo()
            val freeIncluded = repo.save(
                "免息计入预算", 1000, billType = type,
                assetsId = 1L, toAssetsId = 2L, notInBudget = false,
            )!!
            assertEquals(1L, freeIncluded.not_in_budget)
            val freeExcluded = repo.save(
                "免息不计预算", 1000, billType = type,
                assetsId = 1L, toAssetsId = 2L, notInBudget = true,
            )!!
            assertEquals(1L, freeExcluded.not_in_budget)
            val feeIncluded = repo.save(
                "有息计入预算", 1000, billType = type,
                assetsId = 1L, toAssetsId = 2L, interest = 10L,
                interestReckonType = INTEREST_FROM, notInBudget = false,
            )!!
            assertEquals(0L, feeIncluded.not_in_budget)
            val feeExcluded = repo.save(
                "有息不计预算", 1000, billType = type,
                assetsId = 1L, toAssetsId = 2L, interest = 10L,
                interestReckonType = INTEREST_FROM, notInBudget = true,
            )!!
            assertEquals(1L, feeExcluded.not_in_budget)
        }
    }

    @Test
    fun parseFixedBillDateRejectsImpossibleDates() {
        listOf("2026-02-31", "2026-04-31", "2023-02-29", "2026-13-01", "").forEach {
            assertEquals(null, parseFixedBillDate(it), it)
        }
        assertEquals(20240229L, parseFixedBillDate("2024-02-29"))
    }

    @Test
    fun interestValidationFollowsReckonTypeAndAmount() {
        val repo = repo()
        assertEquals(null, repo.save("负利息", 1000, billType = BILL_TYPE_MUTUAL_TRANSFER, assetsId = 1L, toAssetsId = 2L, interest = -1L))
        assertEquals(null, repo.save("无计入方", 1000, billType = BILL_TYPE_MUTUAL_TRANSFER, assetsId = 1L, toAssetsId = 2L, interest = 10L, interestReckonType = 0L))
        assertEquals(null, repo.save("利息超额", 1000, billType = BILL_TYPE_MUTUAL_TRANSFER, assetsId = 1L, toAssetsId = 2L, interest = 1001L, interestReckonType = 2L))
        val from = repo.save("转出扣息", 1000, billType = BILL_TYPE_CREDIT_REPAYMENT, assetsId = 1L, toAssetsId = 2L, interest = 30L, interestReckonType = 1L)!!
        assertEquals(30L, from.interest)
        assertEquals(1L, from.interest_reckon_type)
        val zero = repo.save("免息", 1000, billType = BILL_TYPE_MUTUAL_TRANSFER, assetsId = 1L, toAssetsId = 2L, interest = 0L, interestReckonType = 2L)!!
        assertEquals(0L, zero.interest_reckon_type)
        assertEquals(1L, zero.not_in_budget)
        val expense = repo.save("支出", 1000, interest = 50L, interestReckonType = 1L)!!
        assertEquals(0L, expense.interest)
        assertEquals(0L, expense.interest_reckon_type)
    }

    @Test
    fun dateHelpersAlignToGridAndInclusiveWindow() {
        val startDay = 20261110L
        val start = ymdToMillis(2026, 11, 10)
        assertEquals(start, alignFirst(ymdToMillis(2026, 11, 1), startDay, FIXED_DAILY.toLong(), 0L))
        assertEquals(
            ymdToMillis(2026, 11, 15),
            alignFirst(ymdToMillis(2026, 11, 1), startDay, FIXED_WEEKLY.toLong(), 7L),
        )
        assertTrue(isDueOn(20261110L, 20261110L, 20261120L))
        assertTrue(isDueOn(20261120L, 20261110L, 20261120L))
        assertTrue(!isDueOn(20261121L, 20261110L, 20261120L))
        assertTrue(isDueOn(20261121L, 20261110L, 0L))
        assertTrue(!isDueOn(0L, 0L, 0L))
    }
}
