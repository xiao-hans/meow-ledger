package com.meow.ledger.shared.manage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.db.Budget
import com.meow.ledger.shared.db.MeowDatabase
import kotlin.test.Test
import kotlin.test.assertEquals

/** M14：桌面小组件额外行配置存取。 */
class WidgetConfigTest {

    private fun repo(): WidgetRepository = repoWithDb().first

    private fun repoWithDb(): Pair<WidgetRepository, MeowDatabase> {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        return WidgetRepository(db) to db
    }

    @Test
    fun emptyByDefault() {
        assertEquals(emptySet(), repo().extraRows())
    }

    @Test
    fun roundTripSorted() {
        val repo = repo()
        repo.setExtraRows(setOf(WIDGET_ROW_REFUND, WIDGET_ROW_BUDGET))
        assertEquals(setOf(WIDGET_ROW_BUDGET, WIDGET_ROW_REFUND), repo.extraRows())
        repo.setExtraRows(setOf(WIDGET_ROW_PLAN))
        assertEquals(setOf(WIDGET_ROW_PLAN), repo.extraRows())
        repo.setExtraRows(emptySet())
        assertEquals(emptySet(), repo.extraRows())
    }

    @Test
    fun sevenKindsCoverSampleEntries() {
        assertEquals(
            listOf(
                WIDGET_KIND_MONTH, WIDGET_KIND_BUDGET, WIDGET_KIND_PLAN, WIDGET_KIND_ASSETS,
                WIDGET_KIND_QUICK, WIDGET_KIND_SAVE, WIDGET_KIND_TICKET,
            ),
            WIDGET_KINDS.map { it.id },
        )
        assertEquals(7, WIDGET_KINDS.map { it.name }.toSet().size)
    }

    @Test
    fun configBindsSystemWidgetIdAndReconfiguresInPlace() {
        val repo = repo()
        val first = repo.saveConfig(42, "", WIDGET_SIZE_MEDIUM, WIDGET_KIND_ASSETS)
        assertEquals("aw42", first.id)
        assertEquals(first.id, repo.bindingOf(42))
        assertEquals(WIDGET_KIND_ASSETS, repo.get("aw42")?.kind)

        // 长按重新配置：同一个 appWidgetId 只更新，不新增行。
        repo.saveConfig(42, "资产", WIDGET_SIZE_LARGE, WIDGET_KIND_QUICK)
        assertEquals(1, repo.all().size)
        assertEquals(WIDGET_KIND_QUICK, repo.get("aw42")?.kind)
        assertEquals(WIDGET_SIZE_LARGE, repo.get("aw42")?.size)

        repo.unbind(42)
        assertEquals(null, repo.bindingOf(42))
    }

    @Test
    fun illegalKindFallsBackToMonthName() {
        val repo = repo()
        val saved = repo.saveConfig(7, "", "bogus-size", "bogus-kind")
        assertEquals(WIDGET_KIND_MONTH, saved.kind)
        assertEquals(WIDGET_SIZE_SMALL, saved.size)
        // 空名称按回退后的 kind 取名，不能落到兜底「小组件」。
        assertEquals("本月收支", saved.name)
        assertEquals("本月收支", repo.save("", WIDGET_SIZE_SMALL, "bogus-kind")?.name)
    }

    @Test
    fun countKindsAreNotFormattedAsMoney() {
        val repo = repo()
        // 无数据时也应是计数语义：账户 0、笔数 0，不能被当成 0 元展示。
        assertEquals(false, repo.preview(WIDGET_KIND_ASSETS, 202611, 20261115).secondMoney)
        assertEquals(false, repo.preview(WIDGET_KIND_TICKET, 202611, 20261115).secondMoney)
        assertEquals(false, repo.preview(WIDGET_KIND_QUICK, 202611, 20261115).secondMoney)
        assertEquals(false, repo.preview(WIDGET_KIND_SAVE, 202611, 20261115).secondMoney)
    }

    @Test
    fun budgetPreviewIncludesCarryIn() {
        val (repo, db) = repoWithDb()
        // 直接摆一条带结转额的下月预算行，绕开 rolloverInto 的幂等分支，只验小组件取值口径。
        db.budgetQueries.upsert(
            Budget(
                book_id = 1,
                day = 202612,
                money = 10000,
                acf_money = 4000,
                is_remind = 0,
                remind_rate = 50,
                carry_down = 1,
                is_copy = 0,
            ),
        )
        val preview = repo.preview(WIDGET_KIND_BUDGET, 202612, 20261215)
        // 预算行要读结转后的有效总额，不是只读当月设定。
        assertEquals(14000, preview.firstValue)
        assertEquals(14000, preview.secondValue)
    }
}
