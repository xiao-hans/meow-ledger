package com.meow.ledger.ui.manage

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meow.ledger.shared.bills.centsToYuan
import com.meow.ledger.shared.bills.toCents
import com.meow.ledger.shared.manage.AssetRepository
import com.meow.ledger.shared.manage.BookRepository
import com.meow.ledger.shared.manage.CatalogRepository
import com.meow.ledger.shared.manage.FIXED_DAILY
import com.meow.ledger.shared.manage.FIXED_MONTHLY
import com.meow.ledger.shared.manage.FIXED_WEEKLY
import com.meow.ledger.shared.manage.FixedBillRepository
import com.meow.ledger.shared.manage.fixedPeriodLabel
import com.meow.ledger.ui.AppGraph
import com.meow.ledger.shared.manage.TagRepository
import com.meow.ledger.ui.auto.ActionButton
import com.meow.ledger.ui.auto.BackHeader
import com.meow.ledger.ui.theme.GlassChip
import com.meow.ledger.ui.theme.LocalPalette

// UI 选择器编码（两份「每天/每个工作日」共用样本 fixedType=0，靠 fixedDay 区分）。
private const val UI_DAILY = 0L
private const val UI_WORKDAY = 1L
private const val UI_WEEKLY = 2L
private const val UI_MONTHLY = 3L

private val CYCLES = listOf(
    UI_DAILY to "每天",
    UI_WORKDAY to "每个工作日",
    UI_WEEKLY to "每周",
    UI_MONTHLY to "每月",
)

/** 样本编码 → UI 选择器编码。 */
private fun uiCycleOf(fixedType: Long, fixedDay: Long): Long = when {
    fixedType == FIXED_DAILY.toLong() && fixedDay == 0L -> UI_DAILY
    fixedType == FIXED_DAILY.toLong() -> UI_WORKDAY
    fixedType == FIXED_WEEKLY.toLong() -> UI_WEEKLY
    fixedType == FIXED_MONTHLY.toLong() -> UI_MONTHLY
    else -> UI_MONTHLY
}

/** UI 选择器编码 → 样本字段。每天 fixedDay=0，工作日存非 0 哨兵值 1。 */
private fun sampleFixedOf(cycle: Long, day: Long): Pair<Long, Long> = when (cycle) {
    UI_DAILY -> FIXED_DAILY.toLong() to 0L
    UI_WORKDAY -> FIXED_DAILY.toLong() to 1L
    UI_WEEKLY -> FIXED_WEEKLY.toLong() to day
    else -> FIXED_MONTHLY.toLong() to day
}

/** 周期账：fixed / fixed-new / fixed-edit:<id>。到期自动入账（source=3 周期账，幂等），另可加提醒。 */
@Composable
fun FixedBillsPage(repository: FixedBillRepository, page: String, onOpen: (String) -> Unit, onBack: () -> Unit) {
    var notice by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when {
            page == "fixed" -> FixedList(repository, onOpen, onBack) { notice = it }
            page == "fixed-new" -> FixedForm(repository, "", onBack) { notice = it }
            page.startsWith("fixed-edit:") -> FixedForm(repository, page.substringAfter(":"), onBack) { notice = it }
        }
        if (notice.isNotEmpty()) Text(notice, color = LocalPalette.current.danger, modifier = Modifier.padding(top = 12.dp))
    }
}

@Composable
private fun FixedList(repository: FixedBillRepository, onOpen: (String) -> Unit, onBack: () -> Unit, onNotice: (String) -> Unit) {
    val palette = LocalPalette.current
    var version by remember { mutableStateOf(0) }
    val rows = remember(version) { repository.all() }
    val due = remember(version) { repository.due() }
    BackHeader("定时记账", onBack)
    Text("到期自动写入账单（来源记为「周期」），同一期只入一次；开启提醒还会在到期日通知。", color = palette.textSecondary)
    if (due.isNotEmpty()) {
        Text("今天该提醒", color = palette.textPrimary, modifier = Modifier.padding(top = 12.dp))
        due.forEach { reminder ->
            GlassCard {
                Text(reminder.title, color = palette.textPrimary)
                Text("${reminder.hour}:00", color = palette.textSecondary, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
    if (rows.isEmpty()) Empty("还没有定时记账", "房租、会员费这类固定支出可以设成定时记账", "新增定时记账") { onOpen("fixed-new") }
    rows.forEach { bill ->
        val cycle = fixedPeriodLabel(bill.fixed_type, bill.fixed_day)
        val dayText = if (bill.fixed_type == FIXED_DAILY.toLong()) "" else " ${bill.fixed_day}"
        GlassCard(onClick = { onOpen("fixed-edit:${bill.id}") }) {
            Text(bill.desc.ifBlank { "未命名" }, color = palette.textPrimary)
            Text(
                "$cycle$dayText · ${if (bill.type == 2L) "收入" else "支出"} ${centsToYuan(bill.money)} 元",
                color = palette.textSecondary,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
    ActionButton("新增定时记账", true) { onOpen("fixed-new") }
}

@Composable
private fun FixedForm(repository: FixedBillRepository, id: String, onBack: () -> Unit, onNotice: (String) -> Unit) {
    val palette = LocalPalette.current
    val existing = remember(id) { id.takeIf { it.isNotEmpty() }?.let(repository::one) }
    if (id.isNotEmpty() && existing == null) { Missing("定时记账不存在", onBack); return }
    var desc by rememberSaveable { mutableStateOf(existing?.desc ?: "") }
    var money by rememberSaveable { mutableStateOf(existing?.let { centsToYuan(it.money) } ?: "") }
    var billType by rememberSaveable { mutableStateOf(existing?.type ?: 1L) }
    var cycle by rememberSaveable { mutableStateOf(existing?.let { uiCycleOf(it.fixed_type, it.fixed_day) } ?: UI_MONTHLY) }
    var day by rememberSaveable { mutableStateOf(existing?.fixed_day?.takeIf { it > 0 }?.toString() ?: "1") }
    var remind by rememberSaveable { mutableStateOf(existing?.let { repository.remindersOf(it.id).isNotEmpty() } ?: true) }
    var hour by rememberSaveable { mutableStateOf(existing?.let { repository.remindersOf(it.id).firstOrNull()?.hour?.toString() } ?: "9") }
    var cateId by rememberSaveable { mutableStateOf(existing?.member_cate_id ?: 0L) }
    var assetsId by rememberSaveable { mutableStateOf(existing?.assets_id ?: 1L) }
    var bookId by rememberSaveable { mutableStateOf(existing?.book_id ?: 1L) }
    var tagIds by rememberSaveable { mutableStateOf(existing?.tag_ids ?: "") }
    var notInBudget by rememberSaveable { mutableStateOf(existing?.not_in_budget == 1L) }
    var confirm by remember { mutableStateOf(false) }
    val database = AppGraph.database
    val categories = remember(database, billType, bookId) { CatalogRepository(database).categories(billType, bookId) }
    val assets = remember(database) { AssetRepository(database).all() }
    val books = remember(database) { BookRepository(database).books() }
    val tags = remember(database, bookId) { TagRepository(database).list(bookId) }
    val selectedTags = remember(tagIds) { tagIds.split(',').filter { it.isNotEmpty() }.toSet() }
    val dayMax = when (cycle) {
        UI_WEEKLY -> 7L
        UI_MONTHLY -> 31L
        else -> 0L
    }
    val needsDay = cycle == UI_WEEKLY || cycle == UI_MONTHLY
    BackHeader(if (existing == null) "新增定时记账" else "编辑定时记账", onBack)
    Field("名称", desc, { desc = it }, "例如 房租")
    Field("金额（元）", money, { money = it }, "0.00")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
        ChoiceChip("支出", billType == 1L) {
            billType = 1
            if (cateId <= 0L || cateId == 101L) cateId = categories.firstOrNull { it.id == 9L }?.id ?: cateId
        }
        ChoiceChip("收入", billType == 2L) {
            billType = 2
            if (cateId <= 0L || cateId == 9L) cateId = categories.firstOrNull { it.id == 101L }?.id ?: cateId
        }
    }
    Text("分类", color = palette.textSecondary, fontSize = 12.sp)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        categories.forEach { cate ->
            GlassChip(label = cate.title, selected = cate.id == cateId, onClick = { cateId = cate.id })
        }
    }
    Text(if (billType == 2L) "转入账户" else "账户", color = palette.textSecondary, fontSize = 12.sp)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        assets.forEach { asset ->
            GlassChip(label = asset.name, selected = asset.id == assetsId, onClick = { assetsId = asset.id })
        }
    }
    if (books.size > 1) {
        Text("账本", color = palette.textSecondary, fontSize = 12.sp)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            books.forEach { book ->
                GlassChip(label = book.name, selected = book.id == bookId, onClick = { bookId = book.id })
            }
        }
    }
    if (tags.isNotEmpty()) {
        Text("标签", color = palette.textSecondary, fontSize = 12.sp)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            tags.forEach { tag ->
                val id = tag.tag_id.toString()
                GlassChip(
                    label = tag.name,
                    selected = id in selectedTags,
                    onClick = {
                        val next = if (id in selectedTags) selectedTags - id else selectedTags + id
                        tagIds = next.joinToString(",")
                    },
                )
            }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(
            checked = notInBudget,
            onCheckedChange = { notInBudget = it },
            colors = CheckboxDefaults.colors(checkedColor = palette.brand, uncheckedColor = palette.textSecondary),
        )
        Text("不计入预算", color = palette.textPrimary, fontSize = 13.sp)
    }
    Text("定时记账", color = palette.textSecondary, fontSize = 12.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CYCLES.forEach { (value, label) -> ChoiceChip(label, cycle == value) { cycle = value } }
    }
    if (needsDay) Field(if (cycle == UI_WEEKLY) "周几（1-7）" else "几号（1-31）", day, { day = it }, "1")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
        ChoiceChip("到期提醒", remind) { remind = true }
        ChoiceChip("不提醒", !remind) { remind = false }
    }
    if (remind) Field("提醒时间（0-23 点）", hour, { hour = it }, "9")
    ActionButton("保存", desc.isNotBlank() && toCents(money) != null) {
        val amount = toCents(money)
        val dayNumber = day.toLongOrNull()
        val hourNumber = hour.toLongOrNull() ?: 9L
        if (amount == null || amount <= 0) { onNotice("请填写大于 0 的金额"); return@ActionButton }
        if (needsDay && (dayNumber == null || dayNumber !in 1..dayMax)) { onNotice("日期要在 1 到 $dayMax 之间"); return@ActionButton }
        if (remind && hourNumber !in 0..23) { onNotice("提醒时间要在 0 到 23 之间"); return@ActionButton }
        val (fixedType, fixedDay) = sampleFixedOf(cycle, dayNumber ?: 1L)
        val saved = repository.save(
            desc.trim(), amount, billType, fixedType, fixedDay, notInBudget, existing?.id ?: "",
            memberCateId = cateId, bookId = bookId, assetsId = assetsId, tagIds = tagIds.trim(),
        ) ?: return@ActionButton
        repository.remindersOf(saved.id).forEach { repository.deleteReminder(it.id) }
        if (remind) repository.saveReminder(desc.trim(), if (needsDay) dayNumber!! else 1L, hourNumber, saved.id)
        AppGraph.permissionHost?.rescheduleReminders()
        onNotice("定时记账已保存")
        onBack()
    }
    if (existing != null) {
        if (confirm) ConfirmBar("删除定时记账「${existing.desc}」？已入账的账单不受影响，提醒会一起删掉。", { confirm = false }, {
            repository.delete(existing.id)
            AppGraph.permissionHost?.rescheduleReminders()
            onBack()
        }, "删除", danger = true)
        else ActionButton("删除定时记账", true) { confirm = true }
    }
}
