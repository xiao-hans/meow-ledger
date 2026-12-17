package com.meow.ledger.shared.manage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.db.MeowDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** 总资产小组件：净值来自可见账户，第二行是可见账户数。 */
class WidgetAssetsTest {

    @Test
    fun assetWidgetShowsVisibleBalances() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        val assets = AssetRepository(db)
        assets.save("现金", 1, 3000)
        assets.save("工资卡", 2, 2000)
        assets.save("隐藏卡", 2, 9000).let { assets.setVisible(it!!.id, false) }
        val preview = WidgetRepository(db).preview(WIDGET_KIND_ASSETS, 202612, 20261215)
        assertEquals("总资产", preview.firstLabel)
        assertEquals(5000, preview.firstValue)
        assertEquals(2, preview.secondValue)
        assertFalse(preview.secondMoney)
    }
}
