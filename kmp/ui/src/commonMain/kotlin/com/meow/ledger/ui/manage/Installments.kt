package com.meow.ledger.ui.manage

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.datetime.toLocalDateTime
import com.meow.ledger.shared.bills.centsToYuan
import com.meow.ledger.shared.bills.toCents
import com.meow.ledger.shared.db.Installment_item
import com.meow.ledger.shared.manage.DEFAULT_BOOK_ID
import com.meow.ledger.shared.manage.INSTALLMENT_ACTIVE
import com.meow.ledger.shared.manage.INSTALLMENT_FINISHED
import com.meow.ledger.shared.manage.INSTALLMENT_PAID_OFF
import com.meow.ledger.shared.manage.INSTALLMENT_TERMINATED
import com.meow.ledger.shared.manage.PlanRepository
import com.meow.ledger.shared.manage.dayToMillis
import com.meow.ledger.shared.stats.validStatsDay
import com.meow.ledger.ui.auto.ActionButton
import com.meow.ledger.ui.auto.BackHeader
import com.meow.ledger.ui.theme.LocalPalette

@Composable
internal fun InstallmentList(repo: PlanRepository, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val palette = LocalPalette.current
    var version by remember { mutableStateOf(0) }
    val plans = remember(version) { repo.installments() }
    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader("分期", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (plans.isEmpty()) {
                Empty("还没有分期", "每期金额和还款日会自动算好", "新建分期") { onOpen("installment-new") }
            }
            plans.forEach { plan ->
                val done = plan.executed_count
                val total = plan.total_count.coerceAtLeast(1)
                GlassCard(onClick = { onOpen("installment:${plan.id}") }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(plan.name, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Text(
                                "已还 ${done}/${plan.total_count} 期 · 剩余 ${centsToYuan(plan.remaining_money)} 元",
                                color = palette.textSecondary, fontSize = 12.sp,
                            )
                        }
                        StatusChip(installmentStatusText(plan.status))
                    }
                    Spacer(Modifier.height(8.dp))
                    ProgressBar(done.toFloat() / total)
                }
            }
        }
        Box(Modifier.padding(16.dp)) { ActionButton("新建分期", true) { onOpen("installment-new") } }
    }
}

@Composable
internal fun InstallmentEdit(repo: PlanRepository, onBack: () -> Unit) {
    val palette = LocalPalette.current
    var name by rememberSaveable { mutableStateOf("") }
    var money by rememberSaveable { mutableStateOf("") }
    var count by rememberSaveable { mutableStateOf("12") }
    var interest by rememberSaveable { mutableStateOf("") }
    var interestType by rememberSaveable { mutableStateOf(0L) }
    var remainderProcessType by rememberSaveable { mutableStateOf(0L) }
    var desc by rememberSaveable { mutableStateOf("") }
    var tagIds by rememberSaveable { mutableStateOf("") }
    var startDay by rememberSaveable { mutableStateOf("") }
    var notInBudget by rememberSaveable { mutableStateOf(false) }
    var generateExecutedBill by rememberSaveable { mutableStateOf(false) }
    var deductionAssetId by rememberSaveable { mutableStateOf(0L) }
    var bookId by rememberSaveable { mutableStateOf(0L) }
    var memberCateId by rememberSaveable { mutableStateOf(0L) }
    var choosing by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    val books = remember { repo.books() }
    val assets = remember { repo.assets() }
    val effectiveBookId = bookId.takeIf { it > 0 } ?: books.firstOrNull()?.id ?: DEFAULT_BOOK_ID
    val categories = remember(effectiveBookId) { repo.categories(1L, effectiveBookId) }
    val effectiveAssetId = deductionAssetId.takeIf { it > 0 } ?: assets.firstOrNull()?.id ?: 0L
    val effectiveCateId = memberCateId.takeIf { it > 0 } ?: categories.firstOrNull { it.id == 9L }?.id ?: categories.firstOrNull()?.id ?: 9L
    val tags = remember(effectiveBookId) { repo.tags(effectiveBookId) }
    val selectedTagIds = tagIds.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader("新建分期", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Field("名称", name, { name = it }, "例如：手机分期")
            Field("金额（元）", money, { money = it }, "0.00")
            Field("期数（1-360）", count, { count = it.filter(Char::isDigit).take(3) }, "12")
            Field("利息（元，可选）", interest, { interest = it }, "0.00")

            Text("扣款账户", color = palette.textSecondary, fontSize = 12.sp)
            Text(assets.firstOrNull { it.id == effectiveAssetId }?.name ?: "未选择", color = palette.textPrimary, fontSize = 14.sp)
            ChoiceChip("选择扣款账户", deductionAssetId > 0) {
                if (assets.isNotEmpty()) choosing = "asset"
            }

            Text("账本", color = palette.textSecondary, fontSize = 12.sp)
            Text(books.firstOrNull { it.id == effectiveBookId }?.name ?: effectiveBookId.toString(), color = palette.textPrimary, fontSize = 14.sp)
            ChoiceChip("选择账本", bookId > 0) {
                if (books.isNotEmpty()) choosing = "book"
            }

            Text("分类", color = palette.textSecondary, fontSize = 12.sp)
            Text(categories.firstOrNull { it.id == effectiveCateId }?.title ?: effectiveCateId.toString(), color = palette.textPrimary, fontSize = 14.sp)
            ChoiceChip("选择分类", memberCateId > 0) {
                if (categories.isNotEmpty()) choosing = "category"
            }

            Field("标签", selectedTagIds.joinToString("、") { id ->
                tags.firstOrNull { it.tag_id == id.toLongOrNull() }?.name ?: "已删除标签"
            }, null, "点击选择")
            ChoiceChip("选择标签", tagIds.isNotEmpty()) {
                if (tags.isNotEmpty()) choosing = "tag"
            }

            Field("开始日期 yyyyMMdd", startDay, { startDay = it.filter(Char::isDigit).take(8) }, "默认今天")
            Field("备注", desc, { desc = it }, "可选")
            Text("利息分摊", color = palette.textSecondary, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0L to "按期", 1L to "首期", 2L to "末期").forEach { (value, label) ->
                    ChoiceChip(label, interestType == value) { interestType = value }
                }
            }
            Text("余数处理", color = palette.textSecondary, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    0L to "不计", 1L to "均分-首期", 2L to "均分-末期",
                    3L to "四舍五入-首期", 4L to "四舍五入-末期",
                    5L to "取整-首期", 6L to "取整-末期",
                ).forEach { (value, label) ->
                    ChoiceChip(label, remainderProcessType == value) { remainderProcessType = value }
                }
            }
            Row(Modifier.fillMaxWidth().clickable { notInBudget = !notInBudget }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = notInBudget,
                    onCheckedChange = { notInBudget = it },
                    colors = CheckboxDefaults.colors(checkedColor = palette.brand),
                )
                Text("不计入预算", color = palette.textPrimary, fontSize = 13.sp)
            }
            Row(
                Modifier.fillMaxWidth().clickable { generateExecutedBill = !generateExecutedBill },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = generateExecutedBill,
                    onCheckedChange = { generateExecutedBill = it },
                    colors = CheckboxDefaults.colors(checkedColor = palette.brand),
                )
                Text("同时生成已执行账单", color = palette.textPrimary, fontSize = 13.sp)
            }
            Text(
                "开始日期留空即从今天算起；各期到期日为每月同一日，小月取月末，之后仍按原日推进。",
                color = palette.textSecondary, fontSize = 12.sp,
            )
            if (error.isNotEmpty()) Text(error, color = palette.danger, fontSize = 12.sp)
        }
        Box(Modifier.padding(16.dp)) {
            ActionButton("保存", true) {
                val cents = toCents(money)
                val periods = count.toIntOrNull() ?: 0
                val interestCents = toCents(interest) ?: 0
                val day = startDay.toLongOrNull() ?: 0L
                when {
                    cents == null || cents <= 0L -> error = "请输入有效金额（最多两位小数）"
                    periods !in 1..360 -> error = "期数需为 1-360"
                    interestCents < 0 -> error = "利息不能为负数"
                    startDay.isNotEmpty() && (day == 0L || !validStatsDay(day) || dayToMillis(day) == 0L) -> error = "开始日期无效"
                    else -> {
                        repo.createInstallment(
                            name, cents, periods, interestCents,
                            deductionAssetId = effectiveAssetId,
                            interestType = interestType,
                            remainderProcessType = remainderProcessType,
                            bookId = effectiveBookId,
                            memberCateId = effectiveCateId,
                            desc = desc,
                            tagIds = tagIds,
                            startDate = if (day == 0L) 0L else dayToMillis(day),
                            notInBudget = notInBudget,
                            generateExecutedBill = generateExecutedBill,
                        )
                        onBack()
                    }
                }
            }
        }
    }

    when (choosing) {
        "asset" -> ChoiceSheet(
            title = "扣款账户",
            options = assets.map { it.name },
            onChoose = { deductionAssetId = assets.getOrNull(it)?.id ?: 0L; choosing = "" },
            onDismiss = { choosing = "" },
        )
        "book" -> ChoiceSheet(
            title = "账本",
            options = books.map { it.name },
            onChoose = { bookId = books.getOrNull(it)?.id ?: 0L; choosing = "" },
            onDismiss = { choosing = "" },
        )
        "category" -> ChoiceSheet(
            title = "分类",
            options = categories.map { it.title },
            onChoose = { memberCateId = categories.getOrNull(it)?.id ?: 0L; choosing = "" },
            onDismiss = { choosing = "" },
        )
        "tag" -> MultiChoiceSheet(
            title = "标签",
            options = tags.map { it.name },
            selected = tags.mapIndexed { index, tag -> index to tag.tag_id.toString() }
                .filter { it.second in selectedTagIds }.map { it.first }.toSet(),
            onToggle = { index ->
                val id = tags.getOrNull(index)?.tag_id?.toString() ?: return@MultiChoiceSheet
                val next = if (id in selectedTagIds) selectedTagIds - id else selectedTagIds + id
                tagIds = next.joinToString(",")
            },
            onDismiss = { choosing = "" },
        )
    }
}

@Composable
internal fun InstallmentDetail(
    repo: PlanRepository,
    id: String,
    onOpen: (String) -> Unit = {},
    onBack: () -> Unit,
    onLedgerChanged: () -> Unit = {},
) {
    val palette = LocalPalette.current
    var version by remember { mutableStateOf(0) }
    val plan = remember(version) { repo.installment(id) }
    if (plan == null) {
        Missing("分期不存在", onBack)
        return
    }
    val items = remember(version) { repo.installmentItems(id) }
    val books = remember(version) { repo.books() }
    val tags = remember(version) { repo.tags(plan.book_id) }
    val categories = remember(version) { repo.categories(1L, plan.book_id) }
    var deleteDialog by remember { mutableStateOf(false) }
    var generatedMessage by remember { mutableStateOf("") }

    val bookName = books.firstOrNull { it.id == plan.book_id }?.name ?: plan.book_id.toString()
    val categoryName = categories.firstOrNull { it.id == plan.member_cate_id }?.title ?: plan.member_cate_id.toString()
    val tagNames = plan.tag_ids.split(',').mapNotNull { raw ->
        val tagId = raw.trim().toLongOrNull() ?: return@mapNotNull null
        tags.firstOrNull { it.tag_id == tagId }?.name
    }

    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader("分期详情", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlassCard {
                Text(plan.name, color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "已执行 ${plan.executed_count}/${plan.total_count} 期 · 剩余 ${(plan.total_count - plan.executed_count).coerceAtLeast(0)} 期",
                    color = palette.textPrimary, fontSize = 13.sp,
                )
                Text("总额 ${centsToYuan(plan.money)} 元 · 利息 ${centsToYuan(plan.interest)} 元", color = palette.textPrimary, fontSize = 14.sp)
                Text("剩余本金 ${centsToYuan(plan.remaining_money)} 元 · 剩余利息 ${centsToYuan(plan.remaining_interest)} 元", color = palette.textSecondary, fontSize = 12.sp)
                Text(
                    "下一到期日 ${if (plan.next_execute_date > 0) isoDayText(plan.next_execute_date) else "—"} · 状态 ${installmentStatusText(plan.status)}",
                    color = palette.textSecondary, fontSize = 12.sp,
                )
                Text("账本 $bookName · 分类 $categoryName", color = palette.textSecondary, fontSize = 12.sp)
                if (plan.desc.isNotEmpty()) Text(plan.desc, color = palette.textSecondary, fontSize = 12.sp)
                if (tagNames.isNotEmpty()) Text("标签 ${tagNames.joinToString("、")}", color = palette.textSecondary, fontSize = 12.sp)
                if (plan.not_in_budget == 1L) Text("不计入预算", color = palette.textSecondary, fontSize = 12.sp)
            }
            if (items.isEmpty()) {
                if (plan.status == INSTALLMENT_ACTIVE) {
                    Empty("暂无每期明细", "提前结清可以一次性处理剩余期数", "提前结清") {
                        onOpen("installment-settle:$id")
                    }
                } else {
                    Empty("暂无每期明细", "该分期已结束，没有待还期数", "返回列表", onBack)
                }
            }
            items.forEach { PeriodRow(it) }
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (generatedMessage.isNotEmpty()) {
                Text(generatedMessage, color = palette.textSecondary, fontSize = 12.sp)
            }
            if (plan.status == INSTALLMENT_ACTIVE) {
                Box(Modifier.fillMaxWidth()) {
                    ActionButton("补齐到期账单", true) {
                        // 只补当前这一笔分期的到期账单，计数不掺其它进行中计划。
                        val created = repo.generateDueInstallments(planId = plan.id)
                        if (created > 0) onLedgerChanged()
                        generatedMessage = if (created > 0) "已补生成 $created 张到期账单" else "没有需要补出的到期账单"
                        version++
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (plan.status == INSTALLMENT_ACTIVE) {
                    Box(Modifier.weight(1f)) {
                        ActionButton("提前结清", true) {
                            onOpen("installment-settle:$id")
                        }
                    }
                }
                Box(Modifier.weight(1f)) { ActionButton("删除分期", true) { deleteDialog = true } }
            }
        }
    }

    if (deleteDialog) {
        TwoChoiceDangerDialog(
            title = "删除分期",
            message = "请确认删除分期计划处理方式，删除后不再执行，请谨慎选择！\n选择「删除计划和历史账单」时，历史账单与其资产余额变动会一起撤销。",
            primaryLabel = "仅删除计划",
            onPrimary = {
                repo.deleteInstallment(id, deleteBills = false)
                onLedgerChanged()
                onBack()
            },
            secondaryLabel = "删除计划和历史账单",
            onSecondary = {
                repo.deleteInstallment(id, deleteBills = true)
                onLedgerChanged()
                onBack()
            },
            onDismiss = { deleteDialog = false },
        )
    }
}

@Composable
internal fun PeriodRow(item: Installment_item) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("第 ${item.num} 期", color = palette.textPrimary, fontSize = 14.sp)
            Text(
                if (item.execute_date > 0) isoDayText(item.execute_date) else "执行日待生成",
                color = palette.textSecondary, fontSize = 12.sp,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("${centsToYuan(item.money)} 元", color = palette.textPrimary, fontSize = 14.sp)
            Text("利息 ${centsToYuan(item.interest)} 元", color = palette.textSecondary, fontSize = 12.sp)
        }
        Spacer(Modifier.width(10.dp))
        StatusChip(
            when (item.status) {
                1L -> "已还"
                2L -> "提前还款"
                else -> "未还"
            },
        )
    }
}

/** 分期状态文案：进行中 / 已结清（全部到期）/ 已提前结清 / 已终止。 */
private fun installmentStatusText(status: Long): String = when (status) {
    INSTALLMENT_ACTIVE -> "进行中"
    INSTALLMENT_FINISHED -> "已结清"
    INSTALLMENT_PAID_OFF -> "已提前结清"
    INSTALLMENT_TERMINATED -> "已终止"
    else -> "状态未知"
}

/** yyyy-MM-dd 文本；只在有真实执行日时调用。 */
private fun isoDayText(millis: Long): String {
    val date = kotlinx.datetime.Instant.fromEpochMilliseconds(millis)
        .toLocalDateTime(kotlinx.datetime.TimeZone.UTC).date
    return buildString {
        append(date.year).append('-')
        append(date.monthNumber.toString().padStart(2, '0')).append('-')
        append(date.dayOfMonth.toString().padStart(2, '0'))
    }
}

/** 多选标签弹窗：确认关闭，点选项即时切换，不引入自定义 Saver。 */
@Composable
private fun MultiChoiceSheet(
    title: String,
    options: List<String>,
    selected: Set<Int>,
    onToggle: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalPalette.current
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardBg,
        title = { Text(title, color = palette.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                options.forEachIndexed { index, option ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onToggle(index) }.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = index in selected,
                            onCheckedChange = null,
                            colors = CheckboxDefaults.colors(checkedColor = palette.brand),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(option, color = palette.textPrimary, fontSize = 14.sp)
                    }
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text("完成", color = palette.brand) }
        },
    )
}
