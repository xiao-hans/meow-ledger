package com.meow.ledger.shared.manage

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.db.MeowDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssetsTest {
    private fun db(): MeowDatabase {
        val driver: SqlDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        return MeowDatabase(driver)
    }

    @Test
    fun defaultAssetIsVisibleCash() {
        val repo = AssetRepository(db())
        repo.ensureDefault()
        repo.ensureDefault()
        val cash = repo.one(DEFAULT_ASSET_ID)
        assertNotNull(cash)
        assertEquals("现金", cash.name)
        assertEquals(1L, cash.status)
        assertEquals(1, repo.visible().size)
    }

    @Test
    fun hideKeepsTheRowOutOfTheVisibleList() {
        val repo = AssetRepository(db())
        val card = repo.save("工资卡", 2, 500_00)
        assertNotNull(card)
        repo.setVisible(card.id, false)
        assertEquals(0, repo.visible().size)
        assertEquals(1, repo.all().size)
        repo.setVisible(card.id, true)
        assertEquals(1, repo.visible().size)
    }

    @Test
    fun defaultAssetCannotBeDeleted() {
        val repo = AssetRepository(db())
        repo.ensureDefault()
        assertFalse(repo.delete(DEFAULT_ASSET_ID))
        assertNotNull(repo.one(DEFAULT_ASSET_ID))
        val card = repo.save("备用卡", 2, 0)
        assertNotNull(card)
        assertTrue(repo.delete(card.id))
        assertNull(repo.one(card.id))
    }

    @Test
    fun iouNamesListsOnlyVisibleIous() {
        val repo = AssetRepository(db())
        val owed = repo.save("张三", 6, 200_00, isTotalAssets = false)
        repo.save("李四", 6, 100_00, isTotalAssets = false)
        assertNotNull(owed)
        repo.setVisible(owed.id, false)
        assertEquals("李四", repo.iouNames())
    }

    @Test
    fun summaryExcludesHiddenAndNonTotal() {
        val repo = AssetRepository(db())
        repo.save("现金", 1, 3000)
        repo.save("工资卡", 2, 2000)
        repo.save("不计入", 2, 7000, isTotalAssets = false)
        val hidden = repo.save("隐藏卡", 2, 9000)
        assertNotNull(hidden)
        repo.setVisible(hidden.id, false)
        val summary = repo.summary()
        assertEquals(5000, summary.netCents)
        assertEquals(5000, summary.positiveCents)
        assertEquals(0, summary.debtCents)
        assertEquals(3, summary.visibleCount)
    }

    @Test
    fun loanClassIsBorrowing() {
        val repo = AssetRepository(db())
        val borrowIn = repo.save("借呗", ASSET_TYPE_BORROW_IN, -1000)
        val borrowOut = repo.save("借给同事", ASSET_TYPE_BORROW_OUT, 800)
        assertNotNull(borrowIn)
        assertNotNull(borrowOut)
        assertEquals(ASSET_CLASS_LOAN, classOf(borrowIn))
        assertEquals(ASSET_CLASS_LOAN, classOf(borrowOut))
        assertEquals(setOf("借呗", "借给同事"), repo.iouNames().split(",").toSet())
        assertTrue(formTypes().none { it.classId == ASSET_CLASS_LOAN })
    }
}
