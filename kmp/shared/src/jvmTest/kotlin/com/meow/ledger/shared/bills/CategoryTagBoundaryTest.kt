package com.meow.ledger.shared.bills

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.db.MeowDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** M5 分类与标签：排序/隐藏的账本+成员隔离，以及自定义分类 id 分配边界。 */
class CategoryTagBoundaryTest {

    private fun dbWithSeed(): MeowDatabase {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        seedCategoriesIfEmpty(db)
        return db
    }

    @Test
    fun hiddenAndSortAreScopedToOneBookAndMember() {
        val cate = CategoryRepository(dbWithSeed())
        // 在 member 0 / book 1 下隐藏分类 1 并给分类 9 置顶。
        cate.setExtend(1L, bookId = 1, memberId = 0, sort = 0, hidden = 1)
        cate.setExtend(9L, bookId = 1, memberId = 0, sort = -1, hidden = 0)

        val scoped = cate.listWithExtend(TYPE_EXPENSE, bookId = 1, memberId = 0)
        assertEquals(8, scoped.size)
        assertTrue(scoped.none { it.id == 1L })
        assertEquals(9L, scoped.first().id)

        // 另一账本 / 另一成员不受影响。
        assertEquals(9, cate.listWithExtend(TYPE_EXPENSE, bookId = 2, memberId = 0).size)
        assertEquals(9, cate.listWithExtend(TYPE_EXPENSE, bookId = 1, memberId = 7).size)
    }

    @Test
    fun customCategoryIdIsMaxPlusOneWithinItsType() {
        val cate = CategoryRepository(dbWithSeed())
        // 支出已有 1..9，新分类应为 10。
        val expense = cate.create("宠物", TYPE_EXPENSE, iconId = 99)
        assertEquals(10L, expense.id)
        assertEquals(1L, expense.is_custom)
        assertEquals("宠物", cate.detail(expense.id, 0)!!.title)

        // 收入已有 101..104，新分类应为 105，两类 id 空间互不干扰。
        val income = cate.create("红包", TYPE_INCOME, iconId = 88)
        assertEquals(105L, income.id)
    }

    @Test
    fun updateMissingCategoryReturnsNullAndRemoveIsIdempotent() {
        val cate = CategoryRepository(dbWithSeed())
        assertTrue(cate.update(9999L, 0, "不存在", 1L) == null)
        assertTrue(!cate.remove(9999L, 0))
        assertTrue(cate.remove(1L, 0))
        assertTrue(!cate.remove(1L, 0))
    }
}
