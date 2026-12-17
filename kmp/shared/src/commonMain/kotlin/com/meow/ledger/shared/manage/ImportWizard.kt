package com.meow.ledger.shared.manage

import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.bills.TYPE_INCOME
import com.meow.ledger.shared.bills.TYPE_TRANSFER
import com.meow.ledger.shared.bills.DEFAULT_CATEGORIES
import com.meow.ledger.shared.bills.toCents
import com.meow.ledger.shared.db.Assets
import com.meow.ledger.shared.db.Category
import com.meow.ledger.shared.db.Tag
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 向导四步。顺序即用户路径。 */
@Serializable
enum class ImportStep { SOURCE, TARGET, REVIEW, DONE }

/** 逐行核对状态。选中与覆盖值都在这里，解析结果 [row] 只读。 */
@Serializable
data class ImportReviewRow(
    val row: ImportRow,
    val selected: Boolean = true,
    val categoryId: Long = 0L,
    val assetId: Long = -1L,
    val tagIds: List<String> = emptyList(),
)

/** 行级问题码，与样本 100001..100004 对齐。 */
enum class ImportIssue(val code: Int) {
    BAD_DAY(100003),
    BAD_MONEY(100003),
    NO_CATEGORY(100002),
    NO_ASSET(100001),
    NO_SELECTION(100004),
}

data class ImportSummary(
    val total: Int,
    val selected: Int,
    val expenseCents: Long,
    val incomeCents: Long,
    val invalid: Int,
)

/** 向导全部状态。UI 用 rememberSaveable + ImportDraftSaver 持有。 */
@Serializable
data class ImportDraft(
    val step: ImportStep = ImportStep.SOURCE,
    val fileName: String = "",
    val rawText: String = "",
    val platform: ImportPlatform = ImportPlatform.GENERIC,
    val bookId: Long = 0L,
    val rows: List<ImportReviewRow> = emptyList(),
    val parseError: String = "",
    val result: String = "",
)

object ImportWizard {
    private const val MAX_SAVED_CHARS = 200_000
    private val json = Json { ignoreUnknownKeys = true }

    /** 解析 → 预匹配分类/账户/标签 → 默认全选；文件内重复行默认不选。 */
    fun build(
        rawText: String,
        fileName: String,
        platform: ImportPlatform,
        bookId: Long,
        categories: List<Category>,
        assets: List<Assets>,
        tags: List<Tag>,
    ): ImportDraft {
        if (rawText.isBlank()) {
            return ImportDraft(
                step = ImportStep.TARGET, fileName = fileName, rawText = rawText,
                platform = platform, bookId = bookId, parseError = "文件是空的",
            )
        }
        val parsed = parseCsvFor(platform, rawText)
        if (parsed.error.isNotEmpty()) {
            return ImportDraft(
                step = ImportStep.TARGET, fileName = fileName, rawText = rawText,
                platform = platform, bookId = bookId, parseError = parsed.error,
            )
        }
        val onlyHeader = cleaned(rawText).size <= 1
        if (parsed.rows.isEmpty() || onlyHeader) {
            return ImportDraft(
                step = ImportStep.TARGET, fileName = fileName, rawText = rawText,
                platform = platform, bookId = bookId,
                parseError = if (onlyHeader) "只读到表头，没有账单行" else "没有解析到账单行，请检查文件格式",
            )
        }
        val categoryIndex = categories.groupBy { it.title to it.type }
        val assetIndex = assets.associateBy { it.name }
        val tagIndex = tags.filter { it.book_id == bookId }.associateBy { it.name }
        val seen = mutableSetOf<String>()
        val rows = parsed.rows.map { row ->
            val key = dedupKey(row.desc, toCents(row.money) ?: -1L, row.day)
            val categoryId = categoryIndex[row.category.trim() to row.type]?.firstOrNull()?.id ?: 0L
            val assetId = if (row.account.isBlank()) 0L else (assetIndex[row.account.trim()]?.id ?: -1L)
            val tagIds = splitCsv(row.tags).map { it.trim() }.mapNotNull { name -> tagIndex[name]?.name }
            ImportReviewRow(
                row = row,
                selected = seen.add(key),
                categoryId = categoryId,
                assetId = assetId,
                tagIds = tagIds,
            )
        }
        return ImportDraft(
            step = ImportStep.TARGET, fileName = fileName, rawText = rawText,
            platform = platform, bookId = bookId, rows = rows,
        )
    }

    fun issues(draft: ImportDraft): Map<Int, List<ImportIssue>> = buildMap {
        draft.rows.forEachIndexed { index, review ->
            val row = review.row
            val found = mutableListOf<ImportIssue>()
            if (!validDay(row.day)) found += ImportIssue.BAD_DAY
            if (row.type != TYPE_INCOME && row.type != TYPE_EXPENSE && row.type != TYPE_TRANSFER) found += ImportIssue.BAD_MONEY
            val cents = toCents(row.money)
            if (cents == null || cents <= 0L) found += ImportIssue.BAD_MONEY
            if (review.selected && review.categoryId <= 0L) found += ImportIssue.NO_CATEGORY
            if (review.selected && review.assetId < 0L) found += ImportIssue.NO_ASSET
            if (found.isNotEmpty()) put(index, found)
        }
        if (draft.rows.isNotEmpty() && draft.rows.none { it.selected }) {
            getOrPut(0) { emptyList() }.let { put(0, it + ImportIssue.NO_SELECTION) }
        }
    }

    fun summarize(draft: ImportDraft): ImportSummary {
        var expenseCents = 0L
        var incomeCents = 0L
        var invalid = 0
        var selected = 0
        draft.rows.forEach { review ->
            val cents = toCents(review.row.money) ?: 0L
            if (!validDay(review.row.day) || cents <= 0L) invalid += 1
            if (!review.selected) return@forEach
            selected += 1
            if (review.row.type == TYPE_INCOME) incomeCents += cents else expenseCents += cents
        }
        return ImportSummary(draft.rows.size, selected, expenseCents, incomeCents, invalid)
    }

    fun selectAll(draft: ImportDraft, selected: Boolean): ImportDraft =
        draft.copy(rows = draft.rows.map { it.copy(selected = selected) })

    fun setSelected(draft: ImportDraft, index: Int, selected: Boolean): ImportDraft = update(draft, index) {
        it.copy(selected = selected)
    }

    fun setCategory(draft: ImportDraft, index: Int, categoryId: Long): ImportDraft = update(draft, index) {
        it.copy(categoryId = categoryId)
    }

    fun setAsset(draft: ImportDraft, index: Int, assetId: Long): ImportDraft = update(draft, index) {
        it.copy(assetId = assetId)
    }

    fun setType(draft: ImportDraft, index: Int, type: Long): ImportDraft = update(draft, index) {
        it.copy(row = it.row.copy(type = type))
    }

    fun setMoney(draft: ImportDraft, index: Int, money: String): ImportDraft = update(draft, index) {
        it.copy(row = it.row.copy(money = money))
    }

    fun setDay(draft: ImportDraft, index: Int, day: Long): ImportDraft = update(draft, index) {
        it.copy(row = it.row.copy(day = day))
    }

    fun setDesc(draft: ImportDraft, index: Int, desc: String): ImportDraft = update(draft, index) {
        it.copy(row = it.row.copy(desc = desc))
    }

    /** 批量：把某源分类名的所有行统一改到 [categoryId]。 */
    fun remapCategory(draft: ImportDraft, sourceName: String, categoryId: Long): ImportDraft =
        draft.copy(rows = draft.rows.map {
            if (it.row.category.trim() == sourceName.trim()) it.copy(categoryId = categoryId) else it
        })

    /** 批量：把某源账户名的所有行统一映射到 [assetId]（0 = 不计入账户）。 */
    fun remapAccount(draft: ImportDraft, sourceAccount: String, assetId: Long): ImportDraft =
        draft.copy(rows = draft.rows.map {
            if (it.row.account.trim() == sourceAccount.trim()) it.copy(assetId = assetId) else it
        })

    /** 一键把未匹配分类归入对应类型的「其他」；避免用户逐条找分类。 */
    fun fillUnmatchedCategories(draft: ImportDraft): ImportDraft = draft.copy(
        rows = draft.rows.map { review ->
            if (review.categoryId > 0L) return@map review
            val other = DEFAULT_CATEGORIES.firstOrNull {
                it.second == review.row.type && (it.third == "其他支出" || it.third == "其他收入")
            }
            if (other != null) review.copy(categoryId = other.first) else review
        }
    )

    /** 一键把未映射账户设为 0 = 不计入账户。 */
    fun clearUnmappedAssets(draft: ImportDraft): ImportDraft = draft.copy(
        rows = draft.rows.map { if (it.assetId < 0L) it.copy(assetId = 0L) else it }
    )

    /** 通过校验 → 转成可落库的行。 */
    fun toRows(draft: ImportDraft): List<ImportRow> = draft.rows.filter { it.selected }.map { review ->
        review.row.copy(
            categoryId = review.categoryId,
            assetId = review.assetId.coerceAtLeast(0L),
            bookId = draft.bookId,
            tags = review.tagIds.joinToString(","),
        )
    }

    /** 进入导入前的阻塞校验：返回 null 表示可以进。 */
    fun blockReason(draft: ImportDraft): String? {
        val found = issues(draft)
        if (ImportIssue.NO_SELECTION in found.values.flatten()) return "一笔都没选，请至少勾选一笔账单"
        if (found.values.any { ImportIssue.NO_CATEGORY in it }) return "100002：有账单没匹配到分类，请逐条选择或点「全部归入其他」"
        if (found.values.any { ImportIssue.NO_ASSET in it }) return "100001：有账户没映射，请逐条选择或点「不计入账户」"
        if (found.values.any { ImportIssue.BAD_DAY in it }) return "100003：日期要 8 位，例如 20261110"
        if (found.values.any { ImportIssue.BAD_MONEY in it }) return "100003：金额要写正数，最多两位小数"
        return null
    }

    /** 用于 rememberSaveable：只存必要字段，超长原文丢弃后回到第一步。 */
    fun encodeCompact(draft: ImportDraft): String {
        return json.encodeToString(draft.copy(
            rawText = if (draft.rawText.length <= MAX_SAVED_CHARS) draft.rawText else "",
            rows = draft.rows.map { it.copy(tagIds = it.tagIds.take(20)) },
        ))
    }

    fun decodeCompact(text: String): ImportDraft {
        val restored = runCatching {
            val draft = json.decodeFromString<ImportDraft>(text)
            if (draft.rawText.isEmpty() && draft.step != ImportStep.SOURCE) {
                draft.copy(step = ImportStep.SOURCE, parseError = "原文太长未保存，请重新选文件")
            } else {
                val base = if (draft.rows.isEmpty() && draft.rawText.isNotBlank()) {
                    val restoredRows = parseCsvFor(draft.platform, draft.rawText).rows
                    draft.copy(rows = restoredRows.map { ImportReviewRow(it) })
                } else draft
                base
            }
        }.getOrNull()
        return restored ?: ImportDraft(parseError = "草稿恢复失败，请重新选文件")
    }

    private fun update(draft: ImportDraft, index: Int, transform: (ImportReviewRow) -> ImportReviewRow): ImportDraft {
        if (index !in draft.rows.indices) return draft
        return draft.copy(rows = draft.rows.mapIndexed { i, row -> if (i == index) transform(row) else row })
    }

    private fun cleaned(text: String): List<String> =
        text.removePrefix("\ufeff").split('\n').map { it.trimEnd('\r') }.filter { it.isNotBlank() }
}
