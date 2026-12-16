package com.meow.ledger.ui.manage

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meow.ledger.shared.bills.BillsRepository
import com.meow.ledger.shared.bills.CategoryRepository
import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.bills.TYPE_INCOME
import com.meow.ledger.shared.bills.netPaid
import com.meow.ledger.shared.bills.shiftMonth
import com.meow.ledger.shared.manage.AssetRepository
import com.meow.ledger.shared.manage.BookRepository
import com.meow.ledger.shared.manage.TagRepository
import com.meow.ledger.shared.stats.validStatsDay
import com.meow.ledger.ui.AppGraph
import com.meow.ledger.ui.auto.BackHeader
import com.meow.ledger.ui.bills.ConfirmBox
import com.meow.ledger.ui.theme.DangerConfirmDialog
import com.meow.ledger.ui.theme.LocalPalette
import com.meow.ledger.ui.theme.glassCard

private fun moneyYuan(cents: Long): String {
    val sign = if (cents < 0) "-" else ""
    val abs = kotlin.math.abs(cents)
    return "$sign${abs / 100}.${(abs % 100).toString().padStart(2, '0')}"
}

/** 批量修改可选的六种字段。 */
private enum class BatchField(val label: String) {
    CATE("改分类"),
    BOOK("改账本"),
    ASSET("改账户"),
    TAG("改标签"),
    DAY("改日期"),
    BUDGET("不计入预算"),
}

private data class BatchEdit(val field: BatchField, val text: String)

/**
 * 批量修改页：选中一个月里的多笔账单，一起改分类 / 账本 / 账户 / 标签 / 日期 / 预算标记。
 * 每笔改动都经 `BillsRepository.batchUpdate` 落库并入队 `Bills/Update`；删除单独走危险确认。
 */
@Composable
internal fun BatchPage(onBack: () -> Unit) {
    val palette = LocalPalette.current
    val database = AppGraph.database
    val bills = remember { BillsRepository(database, AppGraph.sync) }
    val cates = remember { CategoryRepository(database) }
    val books = remember { BookRepository(database).books() }
    val assets = remember { AssetRepository(database).visible() }
    val tags = remember { TagRepository(database).list(1) }
    val cateNames = remember {
        (cates.ofType(TYPE_EXPENSE) + cates.ofType(TYPE_INCOME)).associate { it.id to it.title }
    }
    val bookNames = remember { books.associate { it.id to it.name } }
    val assetNames = remember { assets.associate { it.id to it.name } }
    val tagNames = remember { tags.associate { it.tag_id to it.name } }

    // 默认月份：库里最新一笔账单的月份；空库回退 202611。
    var yearMonth by rememberSaveable {
        mutableIntStateOf(
            database.billQueries.selectAll().executeAsList().maxOfOrNull { (it.day / 100).toInt() } ?: 202611,
        )
    }
    var selected by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<BatchEdit?>(null) }
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    var doneCount by rememberSaveable { mutableIntStateOf(0) }
    var message by rememberSaveable { mutableStateOf("") }

    val view = remember(yearMonth, doneCount) { bills.month(yearMonth) }
    val flat = view.groups.flatMap { it.bills }

    fun apply(edit: BatchEdit): Int {
        val ids = selected.toList()
        return when (edit.field) {
            BatchField.CATE -> bills.batchUpdate(0, ids, cateId = edit.text.toLongOrNull())
            BatchField.BOOK -> bills.batchUpdate(0, ids, bookId = edit.text.toLongOrNull())
            BatchField.ASSET -> bills.batchUpdate(0, ids, assetId = edit.text.toLongOrNull())
            BatchField.TAG -> bills.batchSetTags(0, ids, edit.text.split(",").mapNotNull { it.toLongOrNull() })
            BatchField.DAY -> bills.batchUpdate(0, ids, day = edit.text.toIntOrNull())
            BatchField.BUDGET -> bills.batchUpdate(0, ids, notInBudget = edit.text.toLongOrNull())
        }
    }

    fun commit(edit: BatchEdit) {
        val n = apply(edit)
        doneCount = n
        message = "已改 $n 笔（${edit.field.label}），可继续选择或返回"
        selected = emptySet()
        pending = null
        picking = null
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BackHeader("批量修改", onBack)

        // 月份切换，显式展示当前值；跨年必须进位到下一年的 1 月，而不是 13 月。
        Row(
            Modifier.fillMaxWidth().glassCard(elevation = 2.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("‹", fontSize = 22.sp, color = palette.textSecondary,
                modifier = Modifier.clip(CircleShape).clickable { yearMonth = shiftMonth(yearMonth, -1) }
                    .padding(horizontal = 10.dp))
            Spacer(Modifier.weight(1f))
            Text("${yearMonth / 100} 年 ${yearMonth % 100} 月 · ${flat.size} 笔", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text("›", fontSize = 22.sp, color = palette.textSecondary,
                modifier = Modifier.clip(CircleShape).clickable { yearMonth = shiftMonth(yearMonth, +1) }
                    .padding(horizontal = 10.dp))
        }

        if (flat.isEmpty()) {
            Empty(
                title = "这个月还没有账单",
                hint = "先用 ‹ › 切到有账单的月份，或回去记一笔再来批量改",
                action = "切到上个月",
                onAction = { yearMonth = shiftMonth(yearMonth, -1) },
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (selected.size == flat.size) "取消全选" else "全选",
                    color = palette.brand,
                    modifier = Modifier.clickable {
                        selected = if (selected.size == flat.size) emptySet() else flat.map { it.client_id }.toSet()
                    }.padding(vertical = 6.dp),
                )
                Spacer(Modifier.weight(1f))
                Text("已选 ${selected.size} 笔", fontSize = 12.sp, color = palette.textSecondary)
            }

            flat.forEach { bill ->
                val checked = bill.client_id in selected
                GlassCard(onClick = {
                    selected = if (checked) selected - bill.client_id else selected + bill.client_id
                }) {
                    Row(
                        Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            Modifier.size(22.dp).clip(CircleShape)
                                .background(if (checked) palette.brand else palette.searchBg)
                                .border(1.dp, if (checked) palette.brand else palette.divider, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (checked) Text("✓", fontSize = 13.sp, color = palette.cardBg)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(bill.desc.ifBlank { "无备注" }, maxLines = 1)
                            Text(
                                "${bill.day} · ${cateNames[bill.member_cate_id] ?: "未分类"}",
                                fontSize = 12.sp, color = palette.textSecondary,
                            )
                        }
                        Text(
                            moneyYuan(netPaid(bill.money, 0)),
                            color = if (bill.type == TYPE_INCOME) palette.brand else palette.textPrimary,
                        )
                    }
                }
            }
        }

        if (flat.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text("批量修改", fontSize = 12.sp, color = palette.textSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                BatchActionButton(BatchField.CATE, selected.isEmpty(), Modifier.weight(1f)) {
                    picking = BatchField.CATE.name
                }
                BatchActionButton(BatchField.BOOK, selected.isEmpty(), Modifier.weight(1f)) {
                    picking = BatchField.BOOK.name
                }
                BatchActionButton(BatchField.ASSET, selected.isEmpty(), Modifier.weight(1f)) {
                    picking = BatchField.ASSET.name
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                BatchActionButton(BatchField.TAG, selected.isEmpty(), Modifier.weight(1f)) {
                    picking = BatchField.TAG.name
                }
                BatchActionButton(BatchField.DAY, selected.isEmpty(), Modifier.weight(1f)) {
                    picking = BatchField.DAY.name
                }
                BatchActionButton(BatchField.BUDGET, selected.isEmpty(), Modifier.weight(1f)) {
                    picking = BatchField.BUDGET.name
                }
            }
            if (selected.isEmpty()) {
                Text("先勾选要改的账单", fontSize = 12.sp, color = palette.textSecondary)
            }

            Spacer(Modifier.height(6.dp))
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .border(1.dp, palette.danger, RoundedCornerShape(16.dp))
                    .clickable(enabled = selected.isNotEmpty()) { confirmingDelete = true }
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (selected.isEmpty()) "批量删除（先勾选账单）" else "批量删除 ${selected.size} 笔",
                    color = if (selected.isEmpty()) palette.textSecondary else palette.danger,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        if (message.isNotEmpty()) {
            Text(message, fontSize = 12.sp, color = palette.textSecondary)
        }
    }

    when (picking) {
        BatchField.CATE.name -> PickerSheet("改成哪个分类", onDismiss = { picking = null }) {
            listOf("支出" to TYPE_EXPENSE, "收入" to TYPE_INCOME).forEach { (label, type) ->
                Text(label, fontSize = 12.sp, color = palette.textSecondary)
                cates.ofType(type).forEach { cate ->
                    Text(
                        cate.title,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable {
                                pending = BatchEdit(BatchField.CATE, cate.id.toString())
                                picking = null
                            }.padding(vertical = 8.dp, horizontal = 6.dp),
                    )
                }
            }
        }

        BatchField.BOOK.name -> PickerSheet("改到哪个账本", onDismiss = { picking = null }) {
            books.forEach { book ->
                Text(
                    book.name,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .clickable {
                            pending = BatchEdit(BatchField.BOOK, book.id.toString())
                            picking = null
                        }.padding(vertical = 8.dp, horizontal = 6.dp),
                )
            }
        }

        BatchField.ASSET.name -> PickerSheet("改到哪个账户", onDismiss = { picking = null }) {
            if (assets.isEmpty()) {
                Text("还没有账户，先去账户页新建", fontSize = 12.sp, color = palette.textSecondary)
            }
            assets.forEach { asset ->
                Text(
                    asset.name,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .clickable {
                            pending = BatchEdit(BatchField.ASSET, asset.id.toString())
                            picking = null
                        }.padding(vertical = 8.dp, horizontal = 6.dp),
                )
            }
        }

        BatchField.TAG.name -> TagPickerSheet(tags, onDismiss = { picking = null }) { ids ->
            pending = BatchEdit(BatchField.TAG, ids.joinToString(","))
            picking = null
        }

        BatchField.DAY.name -> DaySheet(onDismiss = { picking = null }) { value ->
            pending = BatchEdit(BatchField.DAY, value)
            picking = null
        }

        BatchField.BUDGET.name -> PickerSheet("预算标记", onDismiss = { picking = null }) {
            Text(
                "不计入预算",
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .clickable {
                        pending = BatchEdit(BatchField.BUDGET, "1")
                        picking = null
                    }.padding(vertical = 8.dp, horizontal = 6.dp),
            )
            Text(
                "计入预算",
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .clickable {
                        pending = BatchEdit(BatchField.BUDGET, "0")
                        picking = null
                    }.padding(vertical = 8.dp, horizontal = 6.dp),
            )
        }
    }

    // 非删除类改动：写明后果后确认。
    pending?.let { edit ->
        val target = when (edit.field) {
            BatchField.CATE -> cateNames[edit.text.toLongOrNull()] ?: "已选分类"
            BatchField.BOOK -> bookNames[edit.text.toLongOrNull()] ?: "已选账本"
            BatchField.ASSET -> assetNames[edit.text.toLongOrNull()] ?: "已选账户"
            BatchField.TAG -> edit.text.split(",").mapNotNull { it.toLongOrNull() }
                .mapNotNull { tagNames[it] }.joinToString("、").ifBlank { "无标签" }
            BatchField.DAY -> edit.text
            BatchField.BUDGET -> if (edit.text == "1") "不计入预算" else "计入预算"
        }
        ConfirmBox(
            title = "确认${edit.field.label}",
            message = "把选中的 ${selected.size} 笔账单改成「$target」。改动立即生效，之后仍可再次批量修改。",
            onConfirm = { commit(edit) },
            onCancel = { pending = null },
        )
    }

    if (confirmingDelete) {
        DangerConfirmDialog(
            title = "批量删除",
            message = "删除选中的 ${selected.size} 笔账单：账单会从列表消失，相关账户余额会回滚，删除后无法在 App 内恢复。",
            confirmLabel = "删除 ${selected.size} 笔",
            onConfirm = {
                val n = bills.batchDelete(0, selected.toList())
                doneCount = n
                message = "已删除 $n 笔，账户余额已回滚"
                selected = emptySet()
                confirmingDelete = false
            },
            onDismiss = { confirmingDelete = false },
        )
    }
}

@Composable
private fun BatchActionButton(
    field: BatchField,
    disabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    Box(
        modifier.clip(RoundedCornerShape(14.dp))
            .background(if (disabled) palette.searchBg else palette.cardBg)
            .border(1.dp, palette.divider, RoundedCornerShape(14.dp))
            .clickable(enabled = !disabled) { onClick() }
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            field.label,
            fontSize = 13.sp,
            color = if (disabled) palette.textSecondary else palette.textPrimary,
        )
    }
}

@Composable
private fun PickerSheet(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val palette = LocalPalette.current
    Box(
        Modifier.fillMaxSize().background(palette.glassShadow).clickable { onDismiss() },
        contentAlignment = Alignment.Center,
    ) {
        GlassCard {
            Column(
                Modifier.padding(16.dp).height(340.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(title, fontWeight = FontWeight.SemiBold)
                content()
            }
        }
    }
}

@Composable
private fun TagPickerSheet(
    tags: List<com.meow.ledger.shared.db.Tag>,
    onDismiss: () -> Unit,
    onConfirm: (List<Long>) -> Unit,
) {
    val palette = LocalPalette.current
    var picked by remember { mutableStateOf(emptySet<Long>()) }
    Box(
        Modifier.fillMaxSize().background(palette.glassShadow).clickable { onDismiss() },
        contentAlignment = Alignment.Center,
    ) {
        GlassCard {
            Column(
                Modifier.padding(16.dp).height(340.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("勾选标签（会替换原有标签）", fontWeight = FontWeight.SemiBold)
                if (tags.isEmpty()) {
                    Text("还没有标签，先去标签页新建", fontSize = 12.sp, color = palette.textSecondary)
                }
                tags.forEach { tag ->
                    val checked = tag.tag_id in picked
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable {
                                picked = if (checked) picked - tag.tag_id else picked + tag.tag_id
                            }.padding(vertical = 8.dp, horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            Modifier.size(18.dp).clip(CircleShape)
                                .background(if (checked) palette.brand else palette.searchBg)
                                .border(1.dp, if (checked) palette.brand else palette.divider, CircleShape),
                        )
                        Text(tag.name)
                    }
                }
                Text(
                    if (picked.isEmpty()) "不选标签 = 清空这批账单的标签" else "确定（${picked.size} 个标签）",
                    color = palette.brand,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .clickable { onConfirm(picked.toList()) }.padding(vertical = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun DaySheet(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    val palette = LocalPalette.current
    var text by rememberSaveable { mutableStateOf("") }
    val valid = text.length == 8 && text.all { it.isDigit() } && validStatsDay(text.toLongOrNull() ?: 0L)
    Box(
        Modifier.fillMaxSize().background(palette.glassShadow).clickable { onDismiss() },
        contentAlignment = Alignment.Center,
    ) {
        GlassCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("改成哪一天", fontWeight = FontWeight.SemiBold)
                Field("日期（yyyyMMdd）", text, onChange = { input ->
                    text = input.filter { it.isDigit() }.take(8)
                }, hint = "20261130")
                Text(
                    when {
                        text.isEmpty() -> "输入 8 位日期，如 20261130"
                        valid -> "日期有效"
                        else -> "日期不合法：需要 8 位 yyyyMMdd 且是真实日期"
                    },
                    fontSize = 12.sp,
                    color = if (text.isEmpty() || valid) palette.textSecondary else palette.danger,
                )
                Text(
                    "确定",
                    color = if (valid) palette.brand else palette.textSecondary,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = valid) { onConfirm(text) }.padding(vertical = 10.dp),
                )
            }
        }
    }
}
