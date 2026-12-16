package com.meow.ledger

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import com.meow.ledger.shared.auto.KEY_THEME
import com.meow.ledger.shared.auto.SettingsStore
import com.meow.ledger.shared.auto.snapshot
import com.meow.ledger.shared.auto.THEME_DARK
import com.meow.ledger.shared.auto.THEME_LIGHT
import com.meow.ledger.shared.auto.THEME_SYSTEM
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.manage.WIDGET_KIND_BUDGET
import com.meow.ledger.shared.manage.WIDGET_KIND_MONTH
import com.meow.ledger.shared.manage.WIDGET_SIZE_MEDIUM
import com.meow.ledger.shared.manage.WIDGET_SIZE_SMALL
import com.meow.ledger.shared.manage.WidgetRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 主题持久化与小组件参数校验的仪器测试：
 * 在真机/模拟器进程中创建独立 SQLite 库，验证生产 Repository 的行为；
 * 不依赖 Compose UI 测试库，也不启动 Activity。
 */
@RunWith(AndroidJUnit4::class)
class ThemeAndWidgetInstrumentedTest {

    private val context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private lateinit var driver: AndroidSqliteDriver
    private lateinit var database: MeowDatabase

    @Before
    fun openDatabase() {
        context.deleteDatabase(DB_NAME)
        driver = AndroidSqliteDriver(MeowDatabase.Schema, context, DB_NAME)
        database = MeowDatabase(driver)
    }

    @After
    fun closeDatabase() {
        driver.close()
        context.deleteDatabase(DB_NAME)
    }

    @Test
    fun themeSettingPersistsAcrossStoreInstances() {
        val store = SettingsStore(database)
        assertEquals("默认应跟随系统", THEME_SYSTEM, store.text(KEY_THEME, THEME_SYSTEM))

        store.setText(KEY_THEME, THEME_DARK)
        val reopened = SettingsStore(database)
        assertEquals("深色模式应持久化", THEME_DARK, reopened.text(KEY_THEME, THEME_SYSTEM))
        assertEquals("快照应读取持久化值", THEME_DARK, reopened.snapshot().theme)

        reopened.setText(KEY_THEME, THEME_LIGHT)
        assertEquals("浅色模式应覆盖旧值", THEME_LIGHT, SettingsStore(database).text(KEY_THEME, THEME_SYSTEM))
    }

    @Test
    fun widgetConfigValidatesParamsAndSavesBinding() {
        val repository = WidgetRepository(database)
        val invalid = repository.saveConfig(42, name = "", size = "bogus-size", kind = "bogus-kind")

        assertEquals("aw42", invalid.id)
        assertEquals("非法尺寸回退到 small", WIDGET_SIZE_SMALL, invalid.size)
        assertEquals("非法类型回退到 month", WIDGET_KIND_MONTH, invalid.kind)
        assertEquals("空名称回退到类型名称", "本月收支", invalid.name)
        assertEquals("应用小组件 id 应绑定", "aw42", repository.bindingOf(42))

        val updated = repository.saveConfig(42, name = "", size = WIDGET_SIZE_MEDIUM, kind = WIDGET_KIND_BUDGET)
        assertEquals("重复保存不生成新 id", invalid.id, updated.id)
        assertEquals(WIDGET_SIZE_MEDIUM, updated.size)
        assertEquals(WIDGET_KIND_BUDGET, updated.kind)
        assertEquals("预算剩余", updated.name)
        assertEquals("aw42", repository.bindingOf(42))
        assertEquals("数据库里应只有一条配置", 1, database.widgetQueries.selectWidgets().executeAsList().size)
    }

    private companion object {
        const val DB_NAME = "instrumented-theme-widget.db"
    }
}
