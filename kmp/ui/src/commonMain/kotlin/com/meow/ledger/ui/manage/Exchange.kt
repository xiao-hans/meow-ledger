package com.meow.ledger.ui.manage

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import com.meow.ledger.ui.ImportCsvButton
import com.meow.ledger.ui.shareTextFile
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meow.ledger.shared.manage.AccountRepository
import com.meow.ledger.shared.manage.AssetRepository
import com.meow.ledger.shared.manage.BookRepository
import com.meow.ledger.shared.bills.CategoryRepository
import com.meow.ledger.shared.manage.ExchangeRepository
import com.meow.ledger.shared.manage.DEFAULT_BOOK_ID
import com.meow.ledger.shared.manage.ImportDraft
import com.meow.ledger.shared.manage.ImportPlatform
import com.meow.ledger.shared.manage.ImportStep
import com.meow.ledger.shared.manage.ImportWizard
import com.meow.ledger.shared.manage.TagRepository
import com.meow.ledger.shared.manage.SOURCE_IMPORT
import com.meow.ledger.shared.manage.SOURCE_OCR
import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.bills.TYPE_INCOME
import com.meow.ledger.shared.bills.TYPE_TRANSFER
import com.meow.ledger.shared.bills.centsToYuan
import com.meow.ledger.shared.manage.templateCsv
import com.meow.ledger.ui.auto.ActionButton
import com.meow.ledger.ui.auto.BackHeader
import com.meow.ledger.ui.theme.DangerConfirmDialog
import com.meow.ledger.ui.theme.GlassChip
import com.meow.ledger.ui.theme.LocalPalette
import com.meow.ledger.ui.theme.glassCard

/** 导出与导入。page 为 export、import 或 import:<id>。 */
@Composable
fun ExchangePage(
    exchange: ExchangeRepository,
    account: AccountRepository,
    books: BookRepository,
    assets: AssetRepository,
    categories: CategoryRepository,
    tags: TagRepository,
    page: String,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    onOpenBills: () -> Unit = {},
) {
    when {
        page == "export" -> ExportHome(exchange, onBack)
        page.startsWith("import:") -> {
            val file = account.imports().firstOrNull { it.id.toString() == page.substringAfter(':') }
            if (file == null) Missing("这份导入记录不存在", onBack) else ImportPreview(exchange, account, books, assets, categories, tags, file.name, file.content, file.id, onBack)
        }
        else -> ImportWizardPage(exchange, account, books, assets, categories, tags, onOpen, onBack, onOpenBills)
    }
}

@Composable
private fun ExportHome(exchange: ExchangeRepository, onBack: () -> Unit) {
    val palette = LocalPalette.current
    val text = remember { exchange.csv() }
    var shared by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader("导出", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("下面是全部账单的 CSV，长按可以复制", color = palette.textSecondary, fontSize = 13.sp)
            Button(onClick = { shared = shareTextFile("meow-bills.csv", text) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (shared) "已生成分享文件" else "导出并分享")
            }
            if (shared) {
                Text("文件在应用缓存目录，已拉起系统分享", color = palette.textSecondary, fontSize = 12.sp)
            }
            BasicTextField(
                value = text,
                onValueChange = {},
                readOnly = true,
                textStyle = TextStyle(color = palette.textPrimary, fontSize = 12.sp),
                modifier = Modifier.fillMaxWidth().glassCard(elevation = 2.dp).padding(12.dp),
            )
        }
    }
}

/** 导入向导：1 来源 → 2 设置 → 3 核对 → 4 完成。草稿跨配置变更保留。 */
@Composable
private fun ImportWizardPage(
    exchange: ExchangeRepository,
    account: AccountRepository,
    books: BookRepository,
    assets: AssetRepository,
    categories: CategoryRepository,
    tags: TagRepository,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    onOpenBills: () -> Unit,
) {
    val palette = LocalPalette.current
    var draft by rememberSaveable(stateSaver = ImportDraftSaver) { mutableStateOf(ImportDraft()) }
    var pasteText by rememberSaveable { mutableStateOf("") }
    var askLeave by rememberSaveable { mutableStateOf(false) }
    var outcome by rememberSaveable { mutableStateOf("") }
    val bookList = remember { books.books().map { it.id to it.name } }
    val assetList = remember { assets.all() }
    val categoryList = remember { categories.ofType(TYPE_EXPENSE) + categories.ofType(TYPE_INCOME) }
    val tagList = remember(draft.bookId) { tags.list(if (draft.bookId > 0L) draft.bookId else DEFAULT_BOOK_ID) }
    fun leave() {
        if (draft.step != ImportStep.DONE && draft.rows.isNotEmpty() && !draft.result.contains("新增")) askLeave = true else onBack()
    }
    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader("导入账单", ::leave)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StepIndicator(draft.step)
            when (draft.step) {
                ImportStep.SOURCE -> SourceStep(
                    pasteText = pasteText,
                    onPaste = { pasteText = it },
                    onPicked = { name, content ->
                        draft = ImportWizard.build(content, name, draft.platform, draft.bookId, categoryList, assetList, tagList)
                    },
                    onImportPaste = {
                        draft = ImportWizard.build(pasteText, "粘贴导入", draft.platform, draft.bookId, categoryList, assetList, tagList)
                    },
                    onOpenHistory = { onOpen("imports") },
                    parseError = draft.parseError,
                )
                ImportStep.TARGET -> TargetStep(
                    draft = draft,
                    books = bookList,
                    onPlatform = { draft = draft.copy(platform = it, parseError = "") },
                    onBook = { draft = draft.copy(bookId = it) },
                    onNext = {
                        if (draft.parseError.isEmpty()) {
                            draft = ImportWizard.build(
                                draft.rawText, draft.fileName, draft.platform, draft.bookId, categoryList, assetList, tagList,
                            ).copy(step = ImportStep.REVIEW)
                        }
                    },
                    onReset = { draft = ImportDraft(); pasteText = "" },
                    onBack = { draft = draft.copy(step = ImportStep.SOURCE) },
                )
                ImportStep.REVIEW -> ReviewStep(
                    draft = draft,
                    assets = assetList,
                    categories = categoryList,
                    onChange = { draft = it },
                    onImport = {
                        val rows = ImportWizard.toRows(draft)
                        val batchId = account.nextImportBatchId()
                        val result = exchange.importRows(rows, SOURCE_IMPORT, 0, draft.bookId, batchId)
                        account.recordImport(draft.fileName.ifBlank { "粘贴导入" }, result.created, draft.rawText, batchId)
                        outcome = "新增 ${result.created} 条 · 重复 ${result.duplicate} 条 · 无效 ${result.skipped} 条"
                        draft = draft.copy(step = ImportStep.DONE, result = outcome)
                    },
                )
                ImportStep.DONE -> DoneStep(draft, outcome, onOpenBills, onReset = {
                    draft = ImportDraft()
                    pasteText = ""
                    outcome = ""
                }, onBack = ::leave)
            }
        }
    }
    if (askLeave) {
        DangerConfirmDialog(
            title = "离开导入向导？",
            message = "离开会丢失本次未导入的 ${draft.rows.size} 笔，确定离开？",
            confirmLabel = "离开",
            onConfirm = { askLeave = false; onBack() },
            onDismiss = { askLeave = false },
        )
    }
}

@Composable
private fun StepIndicator(step: ImportStep) {
    val labels = listOf("1 来源", "2 设置", "3 核对", "4 完成")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { index, label ->
            GlassChip(label, selected = ImportStep.entries[index] == step, onClick = {})
        }
    }
}

@Composable
private fun SourceStep(
    pasteText: String,
    onPaste: (String) -> Unit,
    onPicked: (String, String) -> Unit,
    onImportPaste: () -> Unit,
    onOpenHistory: () -> Unit,
    parseError: String,
) {
    val palette = LocalPalette.current
    var shareDone by rememberSaveable { mutableStateOf(false) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    ImportCsvButton(enabled = true, onPicked = onPicked)
    Text("粘贴 CSV，或选文件。相同备注、金额和日期的账单会被跳过，不会重复入账", color = palette.textSecondary, fontSize = 13.sp)
    BasicTextField(
        value = pasteText,
        onValueChange = onPaste,
        textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.sp),
        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp).glassCard(elevation = 2.dp).padding(12.dp),
    )
    ActionButton("用这段文本", pasteText.isNotBlank(), onImportPaste)
    if (parseError.isNotEmpty()) Text(parseError, color = palette.danger, fontSize = 12.sp)
    Button(onClick = { shareDone = shareTextFile("meow-import-template.csv", templateCsv()) }, modifier = Modifier.fillMaxWidth()) {
        Text(if (shareDone) "模板已生成分享文件" else "下载模板")
    }
    ActionButton("导入历史", true, onOpenHistory)
    ActionButton("怎么从支付宝/微信导出", true) { showHelp = !showHelp }
    if (showHelp) {
        Text("支付宝：我的 → 账单 → 开具交易流水证明 → 下载 CSV。", color = palette.textSecondary, fontSize = 12.sp)
        Text("微信：我 → 服务 → 钱包 → 账单 → 常见问题 → 下载账单 → 用于个人对账。", color = palette.textSecondary, fontSize = 12.sp)
    }
}

@Composable
private fun TargetStep(
    draft: ImportDraft,
    books: List<Pair<Long, String>>,
    onPlatform: (ImportPlatform) -> Unit,
    onBook: (Long) -> Unit,
    onNext: () -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = LocalPalette.current
    Text("来源平台", color = palette.textPrimary)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ImportPlatform.entries.forEach { platform ->
            GlassChip(platform.label, selected = draft.platform == platform, onClick = {
                if (platform.supported) onPlatform(platform)
            })
        }
    }
    Text("随手记/鲨鱼记账的原生格式没有样本证据，暂不支持，请另存为通用 CSV", color = palette.textSecondary, fontSize = 12.sp)
    Text("目标账本：${books.firstOrNull { it.first == draft.bookId }?.second ?: "未选择"}", color = palette.textPrimary)
    ImportBookPicker(books, draft.bookId, onBook)
    if (draft.parseError.isNotEmpty()) Text(draft.parseError, color = palette.danger, fontSize = 12.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionButton("下一步", draft.platform.supported && draft.bookId > 0L && draft.parseError.isEmpty(), onNext)
        ActionButton("重置", true, onReset)
        ActionButton("上一步", true, onBack)
    }
}

/** 私有账本选择器，避免 BookPicker 自带的「全部账本」成为导入目标。 */
@Composable
private fun ImportBookPicker(books: List<Pair<Long, String>>, selected: Long, onSelect: (Long) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        books.forEach { (id, name) -> GlassChip(name, selected = id == selected, onClick = { onSelect(id) }) }
    }
}

@Composable
private fun ReviewStep(
    draft: ImportDraft,
    assets: List<com.meow.ledger.shared.db.Assets>,
    categories: List<com.meow.ledger.shared.db.Category>,
    onChange: (ImportDraft) -> Unit,
    onImport: () -> Unit,
) {
    val palette = LocalPalette.current
    val summary = ImportWizard.summarize(draft)
    var editing by rememberSaveable { mutableIntStateOf(-1) }
    var showMapping by rememberSaveable { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = summary.selected == draft.rows.size && draft.rows.isNotEmpty(), onCheckedChange = {
            onChange(ImportWizard.selectAll(draft, it))
        })
        Text("全选 · 已选 ${summary.selected} / 共 ${summary.total} 笔", color = palette.textPrimary)
    }
    Text(
        "支出 ¥${centsToYuan(summary.expenseCents)} · 收入 ¥${centsToYuan(summary.incomeCents)} · 无效 ${summary.invalid} 笔",
        color = palette.textSecondary, fontSize = 12.sp,
    )
    ActionButton("批量账户 / 分类映射", true) { showMapping = !showMapping }
    if (showMapping) {
        GlassChip("未匹配分类全部归入其他", selected = false, onClick = {
            onChange(ImportWizard.fillUnmatchedCategories(draft))
        })
        GlassChip("未映射账户全部不计入", selected = false, onClick = {
            onChange(ImportWizard.clearUnmappedAssets(draft))
        })
        val sourceAccounts = draft.rows.map { it.row.account }.filter { it.isNotBlank() }.distinct()
        val sourceCategories = draft.rows.map { it.row.category }.filter { it.isNotBlank() }.distinct()
        sourceAccounts.forEach { name ->
            Text("源账户：$name", color = palette.textSecondary, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GlassChip("不计入账户", selected = draft.rows.any { it.row.account == name && it.assetId == 0L }, onClick = {
                    onChange(ImportWizard.remapAccount(draft, name, 0L))
                })
                assets.take(20).forEach { asset ->
                    GlassChip(asset.name, selected = false, onClick = { onChange(ImportWizard.remapAccount(draft, name, asset.id)) })
                }
            }
        }
        sourceCategories.forEach { name ->
            Text("源分类：$name", color = palette.textSecondary, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                categories.take(20).forEach { category ->
                    GlassChip(category.title, selected = false, onClick = { onChange(ImportWizard.remapCategory(draft, name, category.id)) })
                }
            }
        }
    }
    draft.rows.take(200).forEachIndexed { index, review ->
        GlassCard(onClick = { editing = index }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = review.selected, onCheckedChange = { onChange(ImportWizard.setSelected(draft, index, it)) })
                Column(Modifier.weight(1f)) {
                    Text("${review.row.day} · ${review.row.category} · ¥${review.row.money}", color = palette.textPrimary, fontSize = 13.sp)
                    Text(review.row.desc, color = palette.textSecondary, fontSize = 12.sp)
                }
            }
        }
    }
    if (draft.rows.size > 200) Text("还有 ${draft.rows.size - 200} 行，导入后到账单页查看", color = palette.textSecondary, fontSize = 12.sp)
    if (editing in draft.rows.indices) {
        val row = draft.rows[editing].row
        Text("改这一笔", color = palette.textPrimary)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GlassChip("支出", selected = row.type == TYPE_EXPENSE, onClick = { onChange(ImportWizard.setType(draft, editing, TYPE_EXPENSE)) })
            GlassChip("收入", selected = row.type == TYPE_INCOME, onClick = { onChange(ImportWizard.setType(draft, editing, TYPE_INCOME)) })
            GlassChip("转账", selected = row.type == TYPE_TRANSFER, onClick = { onChange(ImportWizard.setType(draft, editing, TYPE_TRANSFER)) })
        }
        var amount by remember(row.money) { mutableStateOf(row.money) }
        BasicTextField(value = amount, onValueChange = { amount = it; onChange(ImportWizard.setMoney(draft, editing, it)) },
            textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.sp),
            modifier = Modifier.fillMaxWidth().glassCard(elevation = 2.dp).padding(12.dp))
        var day by remember(row.day) { mutableStateOf(row.day.toString()) }
        BasicTextField(value = day, onValueChange = { day = it; onChange(ImportWizard.setDay(draft, editing, it.filter { c -> c.isDigit() }.take(8).toLongOrNull() ?: 0L)) },
            textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.sp),
            modifier = Modifier.fillMaxWidth().glassCard(elevation = 2.dp).padding(12.dp))
        var desc by remember(row.desc) { mutableStateOf(row.desc) }
        BasicTextField(value = desc, onValueChange = { desc = it; onChange(ImportWizard.setDesc(draft, editing, it)) },
            textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.sp),
            modifier = Modifier.fillMaxWidth().glassCard(elevation = 2.dp).padding(12.dp))
        ActionButton("完成修改", true) { editing = -1 }
    }
    val blocked = ImportWizard.blockReason(draft)
    if (blocked != null) Text(blocked, color = palette.danger, fontSize = 12.sp)
    ActionButton("导入 ${summary.selected} 笔", blocked == null, onImport)
}

@Composable
private fun DoneStep(
    draft: ImportDraft,
    outcome: String,
    onOpenBills: () -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = LocalPalette.current
    Text("导入完成", color = palette.textPrimary, fontSize = 18.sp)
    Text(outcome.ifBlank { draft.result }, color = palette.textPrimary)
    ActionButton("查看账单", true, onOpenBills)
    ActionButton("再导入一份", true, onReset)
    ActionButton("返回", true, onBack)
}

/** 重新导入一份已记录的文件。OCR 来源的文件按 OCR 记账。 */
@Composable
private fun ImportPreview(
    exchange: ExchangeRepository,
    account: AccountRepository,
    books: BookRepository,
    assets: AssetRepository,
    categories: CategoryRepository,
    tags: TagRepository,
    name: String,
    content: String,
    id: String,
    onBack: () -> Unit,
) {
    val palette = LocalPalette.current
    var result by rememberSaveable { mutableStateOf("") }
    var askDelete by rememberSaveable { mutableStateOf(false) }
    val source = if (name.startsWith("OCR")) SOURCE_OCR else SOURCE_IMPORT
    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader(name, onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (content.isBlank()) {
                Empty("这份记录没有保存内容", "只能重新导入带内容的记录", "去导入") { onBack() }
            } else {
                BasicTextField(
                    value = content,
                    onValueChange = {},
                    readOnly = true,
                    textStyle = TextStyle(color = palette.textPrimary, fontSize = 12.sp),
                    modifier = Modifier.fillMaxWidth().glassCard(elevation = 2.dp).padding(12.dp),
                )
            }
            if (result.isNotEmpty()) Text(result, color = palette.textPrimary, fontSize = 13.sp)
            Text("重新导入不会重复记账：相同备注、金额和日期的会被跳过", color = palette.textSecondary, fontSize = 12.sp)
        }
        if (askDelete) {
            DangerConfirmDialog(
                title = "删除这条导入记录？",
                message = "本批账单会保留在账单页，可到「批量操作」按批次删除。记录删除后不能恢复。",
                confirmLabel = "删除",
                onConfirm = { account.deleteImport(id); askDelete = false; onBack() },
                onDismiss = { askDelete = false },
            )
        } else {
            Box(Modifier.padding(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton("重新导入", content.isNotBlank()) {
                        val batchId = account.nextImportBatchId()
                        val outcome = exchange.importCsv(content, source, importId = batchId)
                        account.recordImport(name, outcome.created, content, batchId)
                        result = "新增 ${outcome.created} 条，跳过重复 ${outcome.duplicate} 条，跳过无效 ${outcome.skipped} 条"
                    }
                    ActionButton("删除记录", true) { askDelete = true }
                }
            }
        }
    }
}
