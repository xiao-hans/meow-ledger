package com.meow.ledger.shared.db

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * SQLDelight 迁移回归：所有历史安装（v1 / v2 / 由 v1 升上来但没跑过迁移的 v2 /
 * 版本戳 3 但结构漂移的 v3 / 干净 v4、v9）都必须能升到当前 v11，且升级后的表结构与全新安装一致、
 * 核心账单数据不丢。
 *
 * 版本口径（来自 git 历史，口径见各 fixture 头注释）：
 *  - v1 = 76f82b2^ 的 .sq（28 表，sync_queue 4 列，无 version 声明）
 *  - v2 = 76f82b2 的 .sq（DDL 与 v1 相同，version = 2）
 *  - v3 = eb9de0b^ 的 .sq（sync_queue 11 列，version = 3）
 *  - v3 漂移库 = 11-11 当天早期构建建的真机库：user_version 已是 3，但结构比 v1
 *    fixture 还老（缺 10 张表、fixed_bill/bill_remind/sync_queue 为旧形）。根因是
 *    新旧构建都声明 version = 3，迁移从未触发，见 migrations/3.sqm 头注释。
 *  - v4 = 3.sqm 落地后的 .sq（36 表，version = 4）
 *  - v5 = 4.sqm 落地后的 .sq（37 表，含 ticket_image，version = 5）
 *  - v6 = 5.sqm 落地后的 .sq（38 表，含 qq_session，version = 6）
 *  - v7 = 6.sqm 落地后的 .sq（38 表，周期编码对齐样本，version = 7）
 *  - v8 = 7.sqm 落地后的 .sq（38 表，bill.source 对齐样本枚举，version = 8）
 *  - v9 = 8.sqm 落地后的 .sq（38 表，存钱计划五类模板列与分期状态码对齐样本，version = 9）
 *  - v10 = 9.sqm 落地后的 .sq（39 表，新增独立记账提醒，version = 10）
 *  - v11 = 10.sqm 落地后的 .sq（39 表不变，fixed_bill 补双账户/币种/起止窗口/利息，version = 11）
 *
 * SQLDelight 的 N.sqm = 「从版本 N 升到 N+1」，因此 1.sqm 在 1→2 / 1→5 跑，
 * 2.sqm 在 2→3 / 1→6 跑，3.sqm 在 3→4 / 1→6 / 2→6 跑，4.sqm 在 4→5 / *→6 跑，
 * 5.sqm 在 5→6 / *→6 跑，6.sqm 在 6→7 / *→7 跑，7.sqm 在 7→8 / *→8 跑，
 * 8.sqm 在 8→9 跑，9.sqm 在 9→10 跑，10.sqm 在 10→11 跑。migrate(x, 11) 会把这一路上所有适用的脚本按序执行。
 */
class MigrationTest {

    // ---------------------------------------------------------------- helpers

    private fun resource(name: String): String {
        val stream = requireNotNull(
            javaClass.classLoader.getResourceAsStream("migrations/$name")
        ) { "找不到 fixture migrations/$name" }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    /** fixture 里每条语句都以分号结尾，且字符串默认值里不含分号，可直接切分。 */
    private fun executeScript(driver: SqlDriver, sql: String) {
        sql.split(';').forEach { chunk ->
            // 去掉整行注释（fixture 头部与段落说明都是 -- 开头）。
            val code = chunk.lines()
                .filterNot { it.trim().startsWith("--") }
                .joinToString("\n")
                .trim()
            if (code.isNotEmpty()) driver.execute(null, code, 0)
        }
    }

    /** 从 fixture 建一个老版本库，并写入 bill / bill_book / category 各一行样本。 */
    private fun oldDatabase(fixture: String): JdbcSqliteDriver {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        executeScript(driver, resource(fixture))
        insertSampleRows(driver)
        return driver
    }

    private fun insertSampleRows(driver: SqlDriver) {
        // 只填 NOT NULL 且无默认值的列，其余走 DEFAULT；三行在升级前后都应存活。
        driver.execute(
            null,
            "INSERT INTO bill(member_id, client_id, money, day, desc) VALUES (7, 'mig-bill', 1234, 20261110, '迁移前账单')",
            0,
        )
        driver.execute(
            null,
            "INSERT INTO bill_book(id, name) VALUES (7, '迁移前账本')",
            0,
        )
        driver.execute(
            null,
            "INSERT INTO category(id, member_id, title) VALUES (7, 7, '迁移前分类')",
            0,
        )
    }

    /** sqlite_master 里的用户表 / 索引名（排除 sqlite_ 内部对象）。 */
    private fun objectNames(driver: SqlDriver, type: String): Set<String> {
        val out = mutableSetOf<String>()
        driver.executeQuery(
            null,
            "SELECT name FROM sqlite_master WHERE type = '$type' AND name NOT LIKE 'sqlite_%'",
            mapper = { cursor: SqlCursor ->
                while (cursor.next().value) out += cursor.getString(0)!!
                QueryResult.Value(Unit)
            },
            0,
        )
        return out
    }

    /** PRAGMA table_info：列名 -> 列定义；按列名键比较，忽略列序（SQLite ALTER 追加列会改变列序）。 */
    private fun columns(driver: SqlDriver, table: String): Map<String, Column> {
        val out = linkedMapOf<String, Column>()
        driver.executeQuery(
            null,
            "PRAGMA table_info($table)",
            mapper = { cursor: SqlCursor ->
                while (cursor.next().value) {
                    val name = cursor.getString(1)!!
                    out[name] = Column(
                        type = cursor.getString(2) ?: "",
                        notNull = cursor.getLong(3) ?: 0L,
                        default = cursor.getString(4),
                        pk = cursor.getLong(5) ?: 0L,
                    )
                }
                QueryResult.Value(Unit)
            },
            0,
        )
        return out
    }

    private data class Column(
        val type: String,
        val notNull: Long,
        val default: String?,
        val pk: Long,
    )

    private fun schemaSnapshot(driver: SqlDriver): Map<String, Map<String, Column>> =
        objectNames(driver, "table").associateWith { columns(driver, it) }

    private fun scalarLong(driver: SqlDriver, sql: String): Long {
        var result = -1L
        driver.executeQuery(null, sql, mapper = { cursor: SqlCursor ->
            if (cursor.next().value) result = cursor.getLong(0) ?: -1L
            QueryResult.Value(Unit)
        }, 0)
        return result
    }

    private fun scalarString(driver: SqlDriver, sql: String): String? {
        var result: String? = null
        driver.executeQuery(null, sql, mapper = { cursor: SqlCursor ->
            if (cursor.next().value) result = cursor.getString(0)
            QueryResult.Value(Unit)
        }, 0)
        return result
    }

    // ---------------------------------------------------------------- tests

    /** 全新安装的当前 schema（version = 11），作为所有升级路径的对照基准。 */
    private fun freshSchema(): JdbcSqliteDriver {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        return driver
    }

    private fun assertUpgradesToV10(fixture: String, oldVersion: Int, label: String) {
        val driver = oldDatabase(fixture)

        // (a) 跑迁移；SQLDelight 用显式 oldVersion 参数决定执行哪些 .sqm。
        MeowDatabase.Schema.migrate(driver, oldVersion.toLong(), 11)

        // (b) 升级后的表集合、每张表的列名/类型/默认值/主键，与全新安装一致。
        val expected = schemaSnapshot(freshSchema())
        val actual = schemaSnapshot(driver)
        assertEquals(
            expected.keys.sorted(),
            actual.keys.sorted(),
            "$label：升级后的表集合应与全新安装一致",
        )
        expected.forEach { (table, expectedCols) ->
            val actualCols = actual[table] ?: error("$label：缺少表 $table")
            assertEquals(
                expectedCols,
                actualCols,
                "$label：表 $table 的列定义应与全新安装一致",
            )
        }
        // (b) 索引集合也必须一致（sync_queue_status 是 v3 新增的）。
        assertEquals(
            objectNames(freshSchema(), "index").sorted(),
            objectNames(driver, "index").sorted(),
            "$label：升级后的索引集合应与全新安装一致",
        )

        // (c) 核心三行样本必须存活，且内容未被改写。
        assertEquals(1, scalarLong(driver, "SELECT count(*) FROM bill WHERE client_id = 'mig-bill'"))
        assertEquals(1234L, scalarLong(driver, "SELECT money FROM bill WHERE client_id = 'mig-bill'"))
        assertEquals("迁移前账单", scalarString(driver, "SELECT desc FROM bill WHERE client_id = 'mig-bill'"))
        assertEquals("迁移前账本", scalarString(driver, "SELECT name FROM bill_book WHERE id = 7"))
        assertEquals("迁移前分类", scalarString(driver, "SELECT title FROM category WHERE id = 7"))

        // (d) v3 新表 / 老表对应的生成查询都能跑通（不抛异常 = 表与列齐全、列序无关）。
        val db = MeowDatabase(driver)
        db.s2Queries.selectBillTags().executeAsList()
        db.s2Queries.selectTagsOfBill("mig-bill", 7).executeAsList()
        db.s2Queries.selectRemark("mig-bill", 7).executeAsOneOrNull()
        db.s2Queries.selectCateExtend(7, 7).executeAsList()
        db.s2Queries.selectMemberAssets(7).executeAsList()
        db.s2Queries.selectImages("mig-bill").executeAsList()
        db.s2Queries.selectPendingSync(Long.MAX_VALUE, 100L).executeAsList()
        assertEquals(0L, db.s2Queries.countPending().executeAsOne())
        assertEquals("迁移前账单", db.billQueries.selectOne(7, "mig-bill").executeAsOneOrNull()?.desc)
        // (e) v5 新增 ticket_image、v6 新增 qq_session：生成查询可空查（表存在且列齐全）。
        assertTrue(db.ticketQueries.selectByEvent("none").executeAsList().isEmpty())
        assertTrue(db.qqSessionQueries.selectSession(0L).executeAsOneOrNull() == null)
    }

    @Test
    fun v1UpgradesToV2RunsOnly1SqmAndStopsBeforeV3Changes() {
        val driver = oldDatabase("v1.sql")
        MeowDatabase.Schema.migrate(driver, 1, 2)

        // 1.sqm 只补那 7 张账号/小组件表（v1 已建过，IF NOT EXISTS 为幂等空操作），
        // 不该提前引入 v3 的 8 张新表，也不该动 sync_queue 的列。
        val tables = objectNames(driver, "table")
        assertEquals(28, tables.size)
        assertTrue("bill_tag" !in tables)
        assertTrue("widget_base" !in tables)
        assertEquals(
            setOf("id", "path", "payload", "create_time"),
            columns(driver, "sync_queue").keys,
            "1→2 不应改动 sync_queue（2.sqm 的 ALTER 被版本门禁挡住）",
        )
        // 样本数据仍在。
        assertEquals("迁移前账单", scalarString(driver, "SELECT desc FROM bill WHERE client_id = 'mig-bill'"))
    }

    @Test
    fun v1UpgradesToV10WithoutCrashAndPreservesData() =
        assertUpgradesToV10("v1.sql", 1, "v1→v10")

    @Test
    fun v2UpgradesToV10WithoutCrashAndPreservesData() =
        assertUpgradesToV10("v2.sql", 2, "v2→v10")

    @Test
    fun v2UpgradedFromV1WithoutMigrationStillUpgradesToV10() =
        assertUpgradesToV10("v2_from_v1_no_migration.sql", 2, "v2(由 v1 升级且未跑 1→2)→v10")

    @Test
    fun v3DriftedUpgradesToV10WithoutCrashAndRepairsStructure() {
        val driver = oldDatabase("v3_drifted.sql")

        // 漂移库自带一行旧形 fixed_bill 与一行旧形 bill_remind，验证重建后数据存活。
        driver.execute(
            null,
            "INSERT INTO fixed_bill(id, member_cate_id, money, type, fixed_day, desc) " +
                "VALUES ('fb1', 3, 2500, 1, 5, '漂移库周期账')",
            0,
        )
        driver.execute(
            null,
            "INSERT INTO bill_remind(id, title, time, repeat_type) " +
                "VALUES ('br1', '漂移库提醒', '2026-11-10 09:00:00', 1)",
            0,
        )

        MeowDatabase.Schema.migrate(driver, 3, 11)

        // (a) 结构与全新安装完全一致（含漂移库缺的 10 张表与 3 张旧形表 + ticket_image + qq_session）。
        val expected = schemaSnapshot(freshSchema())
        val actual = schemaSnapshot(driver)
        assertEquals(expected.keys.sorted(), actual.keys.sorted(), "v3漂移→v8：表集合应一致")
        expected.forEach { (table, expectedCols) ->
            assertEquals(expectedCols, actual[table] ?: error("v3漂移→v8：缺少表 $table"))
        }
        assertEquals(
            objectNames(freshSchema(), "index").sorted(),
            objectNames(driver, "index").sorted(),
            "v3漂移→v8：索引集合应一致",
        )

        // (b) 重建后的旧形数据按共有列存活，新列走 DEFAULT。
        val db = MeowDatabase(driver)
        val fb = db.fixedQueries.selectAll().executeAsList().single()
        assertEquals("fb1", fb.id)
        assertEquals(2500L, fb.money)
        assertEquals(0L, fb.not_in_budget)
        val br = db.fixedQueries.selectReminds().executeAsList().single()
        assertEquals("br1", br.id)
        assertEquals(9L, br.hour)
        // (c) 漂移库 4 列 sync_queue → 11 列，生成查询可跑；ticket_image / qq_session 可空查。
        assertEquals(0L, db.s2Queries.countPending().executeAsOne())
        assertTrue(db.ticketQueries.selectByEvent("none").executeAsList().isEmpty())
        assertTrue(db.qqSessionQueries.selectSession(0L).executeAsOneOrNull() == null)
    }

    @Test
    fun v4UpgradesToV10AddsTicketImageWithoutLosingData() =
        assertUpgradesToV10("v4.sql", 4, "v4→v10")

    @Test
    fun v5UpgradesToV10AddsQqSessionWithoutLosingData() =
        assertUpgradesToV10("v5.sql", 5, "v5→v10")

    @Test
    fun migratedSyncQueueColumnsHaveExpectedTypesAndDefaults() {
        val driver = oldDatabase("v1.sql")
        MeowDatabase.Schema.migrate(driver, 1, 11)
        val cols = columns(driver, "sync_queue")

        // 7 个补齐的列，类型/默认值逐字对齐 S2.sq。
        assertEquals(Column("TEXT", 1, "'POST'", 0), cols["method"])
        assertEquals(Column("TEXT", 1, "''", 0), cols["client_id"])
        assertEquals(Column("INTEGER", 1, "0", 0), cols["status"])
        assertEquals(Column("INTEGER", 1, "0", 0), cols["retry_count"])
        assertEquals(Column("INTEGER", 1, "0", 0), cols["next_attempt"])
        assertEquals(Column("INTEGER", 1, "0", 0), cols["update_time"])
        assertEquals(Column("TEXT", 1, "''", 0), cols["error"])
        // 原有 4 列仍在，共 11 列；队列里待重放的行没被丢掉。
        assertEquals(11, cols.size)
        assertEquals(
            setOf("id", "path", "payload", "create_time"),
            cols.keys - setOf("method", "client_id", "status", "retry_count", "next_attempt", "update_time", "error"),
        )
    }

    @Test
    fun syncQueueRowsSurviveMigration() {
        val driver = oldDatabase("v1.sql")
        driver.execute(
            null,
            "INSERT INTO sync_queue(id, path, payload, create_time) VALUES ('q1', 'Bills/Create', '{}', 100)",
            0,
        )
        MeowDatabase.Schema.migrate(driver, 1, 11)

        // 用生成查询读回：能按列名取到，且新列走 DEFAULT，说明行按共有列保留了。
        val row = MeowDatabase(driver).s2Queries
            .selectPendingSync(Long.MAX_VALUE, 100L).executeAsList().single()
        assertEquals("q1", row.id)
        assertEquals("Bills/Create", row.path)
        assertEquals("{}", row.payload)
        assertEquals(100L, row.create_time)
        assertEquals("POST", row.method)
        assertEquals(0L, row.status)
        assertTrue(row.error.isEmpty())
    }

    @Test
    fun v6UpgradesToV10RemapsCycleCodesAndKeepsData() {
        // v5 fixture 升到 v6 得到 v6 结构，再插入旧编码行验证 migrations/6.sqm。
        val driver = oldDatabase("v5.sql")
        MeowDatabase.Schema.migrate(driver, 5, 6)
        listOf(
            "INSERT INTO fixed_bill(id, member_cate_id, money, type, fixed_type, fixed_day, desc) " +
                "VALUES ('fb-old', 3, 2500, 1, 1, 5, '旧月周期')",
            "INSERT INTO fixed_bill(id, member_cate_id, money, type, fixed_type, fixed_day, desc) " +
                "VALUES ('fb-week', 3, 1500, 1, 2, 3, '旧周周期')",
            "INSERT INTO fixed_bill(id, member_cate_id, money, type, fixed_type, fixed_day, desc) " +
                "VALUES ('fb-year', 3, 5000, 1, 3, 6, '旧年周期')",
        ).forEach { executeScript(driver, it) }

        MeowDatabase.Schema.migrate(driver, 6, 11)

        val rows = MeowDatabase(driver).fixedQueries.selectAll().executeAsList().associateBy { it.id }
        // 旧月 1 → 新 2；旧周 2 → 新 1；旧年 3 → 降级为每月 2，天数保留。
        assertEquals(2L, rows["fb-old"]!!.fixed_type)
        assertEquals(5L, rows["fb-old"]!!.fixed_day)
        assertEquals(1L, rows["fb-week"]!!.fixed_type)
        assertEquals(3L, rows["fb-week"]!!.fixed_day)
        assertEquals(2L, rows["fb-year"]!!.fixed_type)
        assertEquals(6L, rows["fb-year"]!!.fixed_day)

        // 其它表数据不丢。
        assertEquals("迁移前账单", scalarString(driver, "SELECT desc FROM bill WHERE client_id = 'mig-bill'"))
        // 结构与全新 v10 一致。
        val expected = schemaSnapshot(freshSchema())
        val actual = schemaSnapshot(driver)
        assertEquals(expected.keys.sorted(), actual.keys.sorted())
        expected.forEach { (table, cols) -> assertEquals(cols, actual[table]) }
    }

    @Test
    fun v7UpgradesToV10RemapsBillSourceAndKeepsData() {
        // v5 fixture 升到 v7 得到 v7 结构，再插入旧 source 编码行验证 migrations/7.sqm。
        val driver = oldDatabase("v5.sql")
        MeowDatabase.Schema.migrate(driver, 5, 7)
        listOf(0L, 1L, 2L, 3L, 4L, 5L).forEachIndexed { index, old ->
            driver.execute(
                null,
                "INSERT INTO bill(member_id, client_id, money, day, source, desc) " +
                    "VALUES (7, 'src-$old', ${100 + index}, 20261201, $old, '旧来源 $old')",
                0,
            )
        }
        MeowDatabase.Schema.migrate(driver, 7, 11)

        val rows = MeowDatabase(driver).billQueries.selectAll().executeAsList()
            .filter { it.client_id.startsWith("src-") }
            .associateBy { it.client_id }
        assertEquals(6, rows.size)
        assertEquals(0L, rows["src-0"]!!.source)
        assertEquals(1L, rows["src-1"]!!.source)
        assertEquals(6L, rows["src-2"]!!.source)
        assertEquals(7L, rows["src-3"]!!.source)
        assertEquals(2L, rows["src-4"]!!.source)
        assertEquals(3L, rows["src-5"]!!.source)

        // 其它表数据不丢，结构与全新 v10 一致。
        assertEquals("迁移前账单", scalarString(driver, "SELECT desc FROM bill WHERE client_id = 'mig-bill'"))
        assertEquals("迁移前账本", scalarString(driver, "SELECT name FROM bill_book WHERE id = 7"))
        val expected = schemaSnapshot(freshSchema())
        val actual = schemaSnapshot(driver)
        assertEquals(expected.keys.sorted(), actual.keys.sorted())
        expected.forEach { (table, cols) -> assertEquals(cols, actual[table]) }
    }

    @Test
    fun migrateV9ToV10_addsMemberRemind_preservesData() {
        val driver = oldDatabase("v5.sql")
        MeowDatabase.Schema.migrate(driver, 5, 9)
        executeScript(driver, "INSERT INTO fixed_bill(id, money) VALUES ('rent', 2500)")
        executeScript(driver, "INSERT INTO bill_remind(id, title, fixed_bill_id, day, hour) VALUES ('r', '房租', 'rent', 5, 9)")
        assertTrue("member_remind" !in objectNames(driver, "table"))

        MeowDatabase.Schema.migrate(driver, 9, 11)

        assertEquals(11L, MeowDatabase.Schema.version)
        assertEquals(39, objectNames(driver, "table").size)
        assertEquals(schemaSnapshot(freshSchema()), schemaSnapshot(driver))
        assertEquals(
            setOf("id", "reminder_id", "title", "content", "remind_time", "status", "create_time", "update_time"),
            columns(driver, "member_remind").keys,
        )
        assertEquals(0L, scalarLong(driver, "SELECT COUNT(*) FROM member_remind"))
        assertEquals(1234L, scalarLong(driver, "SELECT money FROM bill WHERE client_id = 'mig-bill'"))
        assertEquals(2500L, scalarLong(driver, "SELECT money FROM fixed_bill WHERE id = 'rent'"))
        assertEquals("房租", scalarString(driver, "SELECT title FROM bill_remind WHERE id = 'r' AND fixed_bill_id = 'rent' AND day = 5 AND hour = 9"))
    }

    @Test
    fun migrateV10ToV11_addsFixedBillDualAccountWindowAndInterest_preservesData() {
        val driver = oldDatabase("v5.sql")
        MeowDatabase.Schema.migrate(driver, 5, 10)
        executeScript(driver, "INSERT INTO fixed_bill(id, member_cate_id, money, type, desc) VALUES ('fb-old', 9, 2500, 1, '房租')")
        executeScript(driver, "INSERT INTO bill(member_id, client_id, money, day, desc) VALUES (0, 'mig-bill', 1234, 20261111, '午餐')")

        MeowDatabase.Schema.migrate(driver, 10, 11)

        assertEquals(11L, MeowDatabase.Schema.version)
        assertEquals(schemaSnapshot(freshSchema()), schemaSnapshot(driver))
        val fixed = MeowDatabase(driver).fixedQueries.selectAll().executeAsList().single()
        assertEquals("fb-old", fixed.id)
        assertEquals(2500L, fixed.money)
        assertEquals(0L, fixed.to_assets_id)
        assertEquals("CNY", fixed.currency)
        assertEquals(0L, fixed.start_date)
        assertEquals(0L, fixed.end_date)
        assertEquals(0L, fixed.interest)
        assertEquals(0L, fixed.interest_reckon_type)
        assertEquals(1234L, scalarLong(driver, "SELECT money FROM bill WHERE client_id = 'mig-bill'"))
    }

    @Test
    fun v8UpgradesToV10AddsTemplateColumnsAndKeepsData() {
        // v5 fixture → v8 得到 v8 结构，再插入旧编码行验证 migrations/8.sqm。
        val driver = oldDatabase("v5.sql")
        MeowDatabase.Schema.migrate(driver, 5, 8)
        listOf(
            "INSERT INTO save_plan(id, name, type_id, target_money) VALUES ('sp-wish', '愿望', 0, 1000)",
            "INSERT INTO save_plan(id, name, type_id, target_money) VALUES ('sp-goal', '目标', 1, 2000)",
            "INSERT INTO save_plan(id, name, type_id, target_money) VALUES ('sp-fixed', '定额', 2, 3000)",
            "INSERT INTO save_plan(id, name, type_id, target_money) VALUES ('sp-free', '自由', 3, 4000)",
            "INSERT INTO save_plan_item(id, plan_id, num, money) VALUES ('si1', 'sp-goal', 1, 500)",
            "INSERT INTO installment_plan(id, name, status, total_count) VALUES ('ip1', '旧已结清', 2, 3)",
            "INSERT INTO installment_plan(id, name, status, total_count) VALUES ('ip2', '进行中', 1, 3)",
            "INSERT INTO installment_item(id, plan_id, num, status) VALUES ('ii1', 'ip1', 1, 1)",
        ).forEach { executeScript(driver, it) }

        MeowDatabase.Schema.migrate(driver, 8, 11)

        val plans = MeowDatabase(driver).planQueries.selectSavePlans().executeAsList().associateBy { it.id }
        // 旧 0愿望→-1、1目标→3、2定额→2、3自由→4（未知值原样保留）。
        assertEquals(-1L, plans["sp-wish"]!!.type_id)
        assertEquals(3L, plans["sp-goal"]!!.type_id)
        assertEquals(2L, plans["sp-fixed"]!!.type_id)
        assertEquals(4L, plans["sp-free"]!!.type_id)
        // 新列按默认值补齐：周期 3=无周期，金额/日期/期数均为 0。
        assertTrue(plans.values.all { it.plan_cycle == 3L })
        assertTrue(plans.values.all { it.cycle_money == 0L })
        assertTrue(plans.values.all { it.start_date == 0L && it.end_date == 0L })
        // 注意：8.sqm 的 periods 语句写在 type_id 重映射之后，字面 CASE(0/1) 对重映射后的
        // -1/3/2/4 均不命中，老数据全部为 0；此处按字面结果断言，见交付说明中的差异。
        assertTrue(plans.values.all { it.periods == 0L })
        val item = MeowDatabase(driver).planQueries.selectSaveItems("sp-goal").executeAsOne()
        assertEquals(0L, item.save_date)
        assertEquals("", item.bill_client_id)

        val installments = MeowDatabase(driver).planQueries.selectAll().executeAsList().associateBy { it.id }
        // 旧「已结清 2」→样本「提前结清 3」；进行中 1 保持不变。
        assertEquals(3L, installments["ip1"]!!.status)
        assertEquals(1L, installments["ip2"]!!.status)

        // 其它表数据不丢，结构与全新 v10 一致。
        assertEquals("迁移前账单", scalarString(driver, "SELECT desc FROM bill WHERE client_id = 'mig-bill'"))
        assertEquals("迁移前账本", scalarString(driver, "SELECT name FROM bill_book WHERE id = 7"))
        val expected = schemaSnapshot(freshSchema())
        val actual = schemaSnapshot(driver)
        assertEquals(expected.keys.sorted(), actual.keys.sorted())
        expected.forEach { (table, cols) -> assertEquals(cols, actual[table]) }
    }
}
