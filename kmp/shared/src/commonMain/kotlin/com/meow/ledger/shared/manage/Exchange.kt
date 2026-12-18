package com.meow.ledger.shared.manage

import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.bills.TYPE_INCOME
import com.meow.ledger.shared.bills.TYPE_TRANSFER
import com.meow.ledger.shared.bills.centsToYuan
import com.meow.ledger.shared.bills.toCents
import com.meow.ledger.shared.bills.BillsRepository
import com.meow.ledger.shared.bills.SOURCE_AUTO
import com.meow.ledger.shared.bills.SOURCE_AUTO_ACCESSIBILITY
import com.meow.ledger.shared.bills.SOURCE_FIXED
import com.meow.ledger.shared.bills.SOURCE_IMPORT
import com.meow.ledger.shared.bills.SOURCE_INSTALLMENT
import com.meow.ledger.shared.bills.SOURCE_OCR
import com.meow.ledger.shared.bills.SOURCE_SAVE
import com.meow.ledger.shared.bills.SOURCE_SCREENSHOT
import com.meow.ledger.shared.db.Bill
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.network.SyncEngine
import com.meow.ledger.shared.stats.todayAsDay
import kotlinx.serialization.Serializable
import kotlin.random.Random

/** 一次导入的结果。 */
data class ImportOutcome(
    val created: Int,
    val duplicate: Int,
    val skipped: Int,
)

/** 一条可导入的账单，金额是元的文本。 */
@Serializable
data class ImportRow(
    val day: Long,
    val type: Long,
    val category: String,
    val money: String,
    val desc: String,
    val account: String = "",
    val book: String = "",
    val tags: String = "",
    val recorder: String = "",
    val refundMoney: String = "",
    val categoryId: Long = 0L,
    val assetId: Long = 0L,
    val bookId: Long = 0L,
)

/** 来源平台。code 与样本 Sources.id 一致；[supported] 为 false 时 UI 置灰并说明原因。 */
@Serializable
enum class ImportPlatform(val code: Long, val label: String, val supported: Boolean) {
    GENERIC(0, "通用 CSV", true),
    ACHAI(5, "阿柴模板", true),
    ALIPAY(1, "支付宝", true),
    WECHAT(2, "微信", true),
    SUISHOUJI(3, "随手记", false),
    SHAYU(4, "鲨鱼记账", false),
}

/** 解析结果：错误信息非空时 [rows] 必为空，UI 直接展示 [error]。 */
data class ParseResult(val rows: List<ImportRow>, val error: String = "")

/** 导入模板，带两条示例；自绘文案，不复制样本资产。 */
fun templateCsv(): String = buildString {
    append(SAMPLE_HEAD_REFUND.joinToString(","))
    append('\n')
    append("支出,餐饮,20261110 12:30,45.90,微信,日常账本,,本机,午餐,0.00")
    append('\n')
    append("收入,工资,20261101 09:00,20000.00,银行卡,日常账本,,本机,十一月工资,0.00")
}

/** 样本 App 的导出表头（apktool_out/res/values/arrays.xml）。 */
private val SAMPLE_HEAD = listOf("类型", "分类", "时间", "金额", "账户", "账本", "标签", "记账人", "备注")
private val SAMPLE_HEAD_REFUND = SAMPLE_HEAD + "已退款金额"

/** 样本 CSV 是否已按证据列登记。仅识别表头，不猜任意文件。 */
fun isSampleCsv(text: String): Boolean {
    val first = text.removePrefix("\ufeff").lineSequence().firstOrNull { it.isNotBlank() } ?: return false
    val head = splitCsv(first).map { it.trim() }
    return head.take(SAMPLE_HEAD.size) == SAMPLE_HEAD
}

/** 解析样本 App 导出的 CSV；时间 yyyy/MM/dd HH:mm，金额按元文本保留。 */
fun parseSampleCsv(text: String): List<ImportRow> {
    val lines = text.removePrefix("\ufeff").split('\n').map { it.trimEnd('\r') }.filter { it.isNotBlank() }
    if (lines.isEmpty()) return emptyList()
    val head = splitCsv(lines.first()).map { it.trim() }
    if (head.take(SAMPLE_HEAD.size) != SAMPLE_HEAD) return emptyList()
    return lines.drop(1).mapNotNull { line ->
        val cells = splitCsv(line)
        val day = sampleDay(cells.getOrElse(2) { "" }) ?: return@mapNotNull null
        ImportRow(
            day = day,
            type = typeOf(cells.getOrElse(0) { "" }),
            category = cells.getOrElse(1) { "" },
            money = cells.getOrElse(3) { "" }.trim(),
            desc = cells.getOrElse(8) { "" },
            account = cells.getOrElse(4) { "" }.trim(),
            book = cells.getOrElse(5) { "" }.trim(),
            tags = cells.getOrElse(6) { "" }.trim(),
            recorder = cells.getOrElse(7) { "" }.trim(),
            refundMoney = cells.getOrElse(9) { "" }.trim(),
        )
    }
}

private fun sampleDay(text: String): Long? {
    val value = text.trim()
    val digits = value.filter { it.isDigit() }
    if (digits.length < 8) return null
    val day = digits.take(8).toLongOrNull() ?: return null
    return day.takeIf { validDay(it) }
}

class ExchangeRepository(
    private val db: MeowDatabase,
    private val sync: SyncEngine? = null,
) {

    /** 全部账单，导出和搜索都从这里取。 */
    fun all(): List<Bill> = db.billQueries.selectAll().executeAsList()

    /**
     * 按备注、分类名、账单号、金额、日期筛选。query 为空时只按类型 / 日期 / 账本筛。
     * `fromDay`、`toDay` 为 0 表示不限；`bookId` 为 0 表示不限账本。
     */
    fun search(query: String, type: Long = 0, fromDay: Int = 0, toDay: Int = 0, bookId: Long = 0): List<Bill> {
        val needle = query.trim()
        val names = categoryNames()
        // 起止日期填反了按用户手滑处理：交换后继续筛，不给空结果。
        val low = if (fromDay != 0 && toDay != 0 && fromDay > toDay) toDay else fromDay
        val high = if (fromDay != 0 && toDay != 0 && fromDay > toDay) fromDay else toDay
        return all().filter { bill ->
            (type == 0L || bill.type == type) &&
                (low == 0 || bill.day >= low) &&
                (high == 0 || bill.day <= high) &&
                (bookId == 0L || bill.book_id == bookId) &&
                (needle.isEmpty() || hit(bill, needle, names[bill.member_cate_id] ?: ""))
        }
    }

    /** 备注、分类名、账单号、金额（元）、日期里任意一个包含关键字就算命中。 */
    private fun hit(bill: Bill, needle: String, category: String): Boolean {
        val fields = listOf(bill.desc, category, bill.client_id, centsToYuan(bill.money), bill.day.toString())
        return fields.any { it.contains(needle, ignoreCase = true) }
    }

    /** 账单导出成 CSV 文本，带 UTF-8 BOM，Excel 直接打开不乱码。 */
    fun csv(): String {
        val names = categoryNames()
        val books = db.bookQueries.selectAll().executeAsList().associate { it.id to it.name }
        val rows = all().joinToString("\n") { bill ->
            listOf(
                dayText(bill.day),
                typeText(bill.type),
                names[bill.member_cate_id] ?: "未分类",
                centsToYuan(bill.money),
                bill.desc,
                books[bill.book_id] ?: "",
                "",
                bill.tag_ids,
                sourceText(bill.source),
                bill.client_id,
            ).joinToString(",") { cell(it) }
        }
        return "﻿日期,类型,分类,金额(元),备注,账本,账户,标签,来源,账单编号\n$rows"
    }

    /**
     * 解析 CSV 并写入账单。表头行自动跳过；重复按「备注 + 金额 + 日期」判断；
     * 金额、日期解析不了的行计入 skipped。
     */
    fun importCsv(
        text: String,
        source: Long = SOURCE_IMPORT,
        today: Long = todayAsDay(),
        bookId: Long = DEFAULT_BOOK_ID,
        importId: Long = 0L,
        platform: ImportPlatform = ImportPlatform.GENERIC,
    ): ImportOutcome {
        val rows = parseCsvFor(platform, text).rows
        return importRows(rows, source, today, bookId, importId)
    }

    fun importRows(
        rows: List<ImportRow>,
        source: Long,
        today: Long,
        bookId: Long = DEFAULT_BOOK_ID,
        importId: Long = 0L,
    ): ImportOutcome {
        var created = 0
        var duplicate = 0
        var skipped = 0
        val seen = existingKeys()
        val bills = BillsRepository(db, sync)
        val tags = TagRepository(db)
        db.transaction {
            rows.forEach { row ->
                val cents = toCents(row.money)
                if (cents == null || cents == 0L || !validDay(row.day)) {
                    skipped += 1
                    return@forEach
                }
                val key = dedupKey(row.desc, cents, row.day)
                if (key in seen) {
                    duplicate += 1
                    return@forEach
                }
                seen += key
                val bill = billOf(row, cents, source, today, bookId, importId) ?: run {
                    skipped += 1
                    return@forEach
                }
                bills.saveWithBalance(bill, track = false, enqueue = true)
                val tagIds = resolveTagIds(row.tags, bill.book_id)
                if (tagIds.isNotEmpty()) {
                    tags.setBillTags(bill.client_id, bill.member_id, tagIds)
                    db.billQueries.upsert(bill.copy(tag_ids = tagIds.joinToString(",")))
                }
                created += 1
            }
        }
        if (created > 0) AccountRepository(db, sync).track("ac_add_bill", "import:$importId|$created")
        return ImportOutcome(created, duplicate, skipped)
    }

    private fun existingKeys(): MutableSet<String> =
        all().map { dedupKey(it.desc, it.money, it.day) }.toMutableSet()

    private fun billOf(row: ImportRow, cents: Long, source: Long, today: Long, bookId: Long, importId: Long): Bill? {
        val type = if (row.type == TYPE_INCOME || row.type == TYPE_TRANSFER) row.type else TYPE_EXPENSE
        val categoryId = row.categoryId.takeIf { it > 0L } ?: categoryIdOf(row.category, type) ?: return null
        val assetId = row.assetId.takeIf { it > 0L } ?: assetIdOf(row.account)
        return Bill(
            member_id = 0,
            client_id = "import-$importId-${row.day}-${Random.nextLong()}",
            money = cents,
            refund_money = toCents(row.refundMoney) ?: 0,
            type = type, exchange = 0,
            book_id = row.bookId.takeIf { it > 0L } ?: bookId,
            member_cate_id = categoryId, currency = "CNY",
            day = row.day, desc = row.desc.trim(), not_in_budget = 0, images = "",
            update_date = today, create_date = today, status = 0,
            to_assets_id = if (type == TYPE_INCOME || type == TYPE_TRANSFER) assetId else 0,
            from_assets_id = if (type == TYPE_EXPENSE || type == TYPE_TRANSFER) assetId else 0,
            interest = 0, interest_reckon_type = 0,
            tag_ids = "", source = source, import_id = importId, repayment_day = 0,
            local_create_time = today, local_update_time = today,
            installment_plan_id = "", installment_num = 0, installment_money = 0, installment_interest = 0,
        )
    }

    /** 按名称精确匹配分类；匹配不到返回 null（由调用方计 skipped 或由向导预先解析）。 */
    private fun categoryIdOf(name: String, type: Long): Long? =
        db.categoryQueries.selectAllOfType(type).executeAsList()
            .firstOrNull { it.title == name.trim() }?.id

    /** 按账户名精确匹配资产；匹配不到返回 0 = 不计入账户（Balance.kt 对 0 静默跳过）。 */
    private fun assetIdOf(name: String): Long {
        val needle = name.trim()
        if (needle.isEmpty()) return 0L
        return db.assetQueries.selectEvery().executeAsList().firstOrNull { it.name == needle }?.id ?: 0L
    }

    private fun resolveTagIds(raw: String, bookId: Long): List<Long> {
        val names = splitCsv(raw).map { it.trim() }.filter { it.isNotEmpty() }
        if (names.isEmpty()) return emptyList()
        val tags = TagRepository(db)
        val existing = tags.list(bookId).associateBy { it.name }
        return names.map { name -> existing[name]?.tag_id ?: tags.create(name, bookId).tag_id }
    }

    private fun categoryNames(): Map<Long, String> =
        (db.categoryQueries.selectAllOfType(TYPE_EXPENSE).executeAsList() +
            db.categoryQueries.selectAllOfType(TYPE_INCOME).executeAsList())
            .associate { it.id to it.title }
}

/** 去重键：备注 + 金额分 + 日期。 */
internal fun dedupKey(desc: String, cents: Long, day: Long): String = "${desc.trim()}|$cents|$day"

/** 解析 CSV。跳过空行和表头，列顺序与导出一致。 */
internal fun parseCsv(text: String): List<ImportRow> {
    val lines = text.removePrefix("﻿").split('\n').map { it.trimEnd('\r') }.filter { it.isNotBlank() }
    return lines.mapNotNull { line ->
        val cells = splitCsv(line)
        if (cells.isEmpty() || cells[0] == "日期") return@mapNotNull null
        val day = cells.getOrNull(0)?.filter { it.isDigit() }?.toLongOrNull() ?: return@mapNotNull null
        if (!validDay(day)) return@mapNotNull null
        ImportRow(
            day = day,
            type = typeOf(cells.getOrElse(1) { "" }),
            category = cells.getOrElse(2) { "" },
            money = cells.getOrElse(3) { "" },
            desc = cells.getOrElse(4) { "" },
            book = cells.getOrElse(5) { "" }.trim(),
            account = cells.getOrElse(6) { "" }.trim(),
            tags = cells.getOrElse(7) { "" }.trim(),
        )
    }
}

/** 按平台解析；找不到必需表头返回带错误的空结果，不猜列序。 */
fun parseCsvFor(platform: ImportPlatform, text: String): ParseResult = when (platform) {
    ImportPlatform.GENERIC ->
        if (isSampleCsv(text)) ParseResult(parseSampleCsv(text)) else ParseResult(parseCsv(text))
    ImportPlatform.ACHAI -> ParseResult(parseSampleCsv(text))
    ImportPlatform.ALIPAY -> parseAlipayCsv(text)
    ImportPlatform.WECHAT -> parseWechatCsv(text)
    ImportPlatform.SUISHOUJI, ImportPlatform.SHAYU ->
        ParseResult(emptyList(), "${platform.label}的原生格式没有样本证据，暂不支持，请另存为通用 CSV")
}

/** 支付宝导出：交易时间 / 交易分类 / 金额 / 收/支 / 商品说明 / 交易对方。 */
internal fun parseAlipayCsv(text: String): ParseResult {
    val lines = cleanedLines(text)
    if (lines.isEmpty()) return ParseResult(emptyList(), "文件是空的")
    val head = splitCsv(lines.first()).map { it.trim().removePrefix("\ufeff") }
    val dayColumn = head.indexOfFirst { it == "交易时间" || it == "交易创建时间" }
    val categoryColumn = head.indexOfFirst { it == "交易分类" }
    val moneyColumn = head.indexOfFirst { it == "金额（元）" || it == "金额(元)" || it == "金额" }
    val typeColumn = head.indexOfFirst { it == "收/支" || it == "收支" }
    if (dayColumn < 0) return ParseResult(emptyList(), "这份文件缺少「交易时间」列，可能不是支付宝导出")
    if (moneyColumn < 0) return ParseResult(emptyList(), "这份文件缺少「金额」列，可能不是支付宝导出")
    if (typeColumn < 0) return ParseResult(emptyList(), "这份文件缺少「收/支」列，可能不是支付宝导出")
    val rows = lines.drop(1).mapNotNull { line ->
        val cells = splitCsv(line)
        val day = sampleDay(cellAt(cells, dayColumn))
        val money = cellAt(cells, moneyColumn).trim().removePrefix("¥")
        if (day == null || money.isEmpty()) return@mapNotNull null
        val desc = listOf(cellAt(cells, head.indexOfFirst { it == "商品说明" }), cellAt(cells, head.indexOfFirst { it == "交易对方" }))
            .filter { it.isNotBlank() }.joinToString(" - ")
        ImportRow(
            day = day,
            type = if (cellAt(cells, typeColumn).trim() == "收入") TYPE_INCOME else TYPE_EXPENSE,
            category = cellAt(cells, categoryColumn).trim(),
            money = money,
            desc = desc,
        )
    }
    return ParseResult(rows)
}

/** 微信导出：交易时间 / 交易类型 / 交易对方 / 商品 / 收/支 / 金额(元) / 备注。 */
internal fun parseWechatCsv(text: String): ParseResult {
    val lines = cleanedLines(text)
    if (lines.isEmpty()) return ParseResult(emptyList(), "文件是空的")
    val head = splitCsv(lines.first()).map { it.trim().removePrefix("\ufeff") }
    val dayColumn = head.indexOfFirst { it == "交易时间" }
    val moneyColumn = head.indexOfFirst { it == "金额(元)" || it == "金额（元）" || it == "金额" }
    val typeColumn = head.indexOfFirst { it == "收/支" || it == "收支" }
    if (dayColumn < 0) return ParseResult(emptyList(), "这份文件缺少「交易时间」列，可能不是微信导出")
    if (moneyColumn < 0) return ParseResult(emptyList(), "这份文件缺少「金额」列，可能不是微信导出")
    if (typeColumn < 0) return ParseResult(emptyList(), "这份文件缺少「收/支」列，可能不是微信导出")
    val rows = lines.drop(1).mapNotNull { line ->
        val cells = splitCsv(line)
        val day = sampleDay(cellAt(cells, dayColumn))
        val money = cellAt(cells, moneyColumn).trim().removePrefix("¥")
        if (day == null || money.isEmpty()) return@mapNotNull null
        val desc = listOf(
            cellAt(cells, head.indexOfFirst { it == "交易对方" }),
            cellAt(cells, head.indexOfFirst { it == "商品" }),
            cellAt(cells, head.indexOfFirst { it == "备注" }),
        ).filter { it.isNotBlank() }.joinToString(" - ")
        ImportRow(
            day = day,
            type = if (cellAt(cells, typeColumn).trim() == "收入") TYPE_INCOME else TYPE_EXPENSE,
            category = cellAt(cells, head.indexOfFirst { it == "交易类型" }).trim(),
            money = money,
            desc = desc,
        )
    }
    return ParseResult(rows)
}

private fun cleanedLines(text: String): List<String> =
    text.removePrefix("\ufeff").split('\n').map { it.trimEnd('\r') }.filter { it.isNotBlank() }

private fun cellAt(cells: List<String>, index: Int): String = cells.getOrElse(index) { "" }

/** yyyyMMdd 且年月日合法，0 与越界都返回 false。 */
internal fun validDay(day: Long): Boolean {
    if (day !in 19000101L..29991231L) return false
    val month = (day / 100) % 100
    val date = day % 100
    return month in 1..12 && date in 1..31
}

/** UTF-8 解码后出现替换字符，说明字节流大概率是 GBK，需要回退解码。 */
fun needsLegacyDecode(utf8Text: String): Boolean = '\uFFFD' in utf8Text

internal fun splitCsv(line: String): List<String> {
    val cells = mutableListOf<String>()
    val current = StringBuilder()
    var quoted = false
    line.forEach { char ->
        when {
            char == '"' -> quoted = !quoted
            char == ',' && !quoted -> {
                cells += current.toString()
                current.clear()
            }
            else -> current.append(char)
        }
    }
    cells += current.toString()
    return cells
}

private fun cell(value: String): String =
    if (value.any { it == ',' || it == '"' || it == '\n' }) "\"${value.replace("\"", "\"\"")}\"" else value

private fun typeOf(text: String): Long = when (text.trim()) {
    "收入", "2" -> TYPE_INCOME
    "转账", "3" -> TYPE_TRANSFER
    else -> TYPE_EXPENSE
}

private fun typeText(type: Long): String = when (type) {
    TYPE_INCOME -> "收入"
    TYPE_TRANSFER -> "转账"
    else -> "支出"
}

/** 导出/记录里的来源文案，与 UI 详情的来源标签同一套语义（样本 getSourceStr()）。 */
private fun sourceText(source: Long): String = when (source) {
    SOURCE_AUTO, SOURCE_AUTO_ACCESSIBILITY -> "自动记账"
    SOURCE_IMPORT -> "导入账单"
    SOURCE_FIXED -> "定期记账"
    SOURCE_SAVE -> "存钱账单"
    SOURCE_SCREENSHOT -> "截屏记账"
    SOURCE_OCR, 8L -> "OCR 识字记账"
    SOURCE_INSTALLMENT, 10L -> "消费分期"
    else -> "手动记账"
}

private fun dayText(day: Long): String {
    val text = day.toString()
    return if (text.length == 8) "${text.substring(0, 4)}-${text.substring(4, 6)}-${text.substring(6, 8)}" else text
}
