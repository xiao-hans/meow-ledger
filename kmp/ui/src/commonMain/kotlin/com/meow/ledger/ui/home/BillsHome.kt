package com.meow.ledger.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.meow.ledger.shared.bills.DayGroup
import com.meow.ledger.shared.bills.MonthSummary
import com.meow.ledger.shared.bills.netPaid
import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.bills.TYPE_INCOME
import com.meow.ledger.shared.bills.TYPE_TRANSFER
import com.meow.ledger.shared.db.Bill
import com.meow.ledger.ui.theme.AppTypography
import com.meow.ledger.ui.theme.GlassChip
import com.meow.ledger.ui.theme.GlassPanel
import com.meow.ledger.ui.theme.LocalPalette
import com.meow.ledger.ui.theme.NotebookRootColumn
import com.meow.ledger.ui.theme.bold
import com.meow.ledger.ui.theme.semiBold

private val FILTERS = listOf("全部", "支出", "收入", "转账")
private val FILTER_TYPES = listOf(0L, TYPE_EXPENSE, TYPE_INCOME, TYPE_TRANSFER)

/** 0 表示不限类型；搜索只匹配备注，空串不过滤。 */
private fun matches(bill: Bill, type: Long, query: String): Boolean {
    if (type != 0L && bill.type != type) return false
    val q = query.trim()
    return q.isEmpty() || bill.desc.contains(q, ignoreCase = true)
}

@Composable
fun BillsHome(
    summary: MonthSummary,
    groups: List<DayGroup>,
    month: Int,
    books: List<Pair<Long, String>>,
    selectedBookId: Long,
    today: Long,
    onSelectBook: (Long) -> Unit,
    onMonthDelta: (Int) -> Unit,
    onAdd: () -> Unit = {},
    onOpen: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var calendarMode by rememberSaveable { mutableStateOf(false) }
    var selectedDay by rememberSaveable(selectedBookId, month) { mutableStateOf<Long?>(null) }
    var searchVisible by rememberSaveable { mutableStateOf(false) }
    val shown = groups.mapNotNull { group ->
        val bills = group.bills.filter { matches(it, FILTER_TYPES[filter], query) }
        if (bills.isEmpty()) null else group.copy(
            bills = bills,
            expense = bills.filter { it.type == TYPE_EXPENSE }.sumOf { netPaid(it.money, group.refunded[it.client_id] ?: 0) },
            income = bills.filter { it.type == TYPE_INCOME }.sumOf { netPaid(it.money, group.refunded[it.client_id] ?: 0) },
        )
    }
    val filteredSummary = MonthSummary(
        expense = shown.sumOf { it.expense },
        income = shown.sumOf { it.income },
        count = shown.sumOf { it.bills.size },
    )
    NotebookRootColumn(
        modifier = modifier,
        padding = PaddingValues(top = 18.dp, bottom = 18.dp, start = 10.dp, end = 10.dp),
        scrollable = true,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf("流水", "日历").forEachIndexed { index, label ->
                val active = calendarMode == (index == 1)
                Text(
                    label, color = if (active) palette.cardBg else palette.textSecondary,
                    style = AppTypography.titleSmall.bold(),
                    modifier = Modifier.rotate(if (active) -6f else 5f).padding(end = 8.dp)
                        .background(if (active) palette.brand else palette.searchBg)
                        .clickable { calendarMode = index == 1; selectedDay = null }
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Icon(
                Icons.Outlined.Search, "搜索与筛选", tint = if (searchVisible) palette.brand else palette.ink,
                modifier = Modifier.clip(CircleShape).clickable { searchVisible = !searchVisible }.padding(10.dp).size(24.dp),
            )
        }
        LedgerScope(books, selectedBookId, onSelectBook, month, { selectedDay = null; onMonthDelta(it) })

        if (searchVisible || query.isNotEmpty() || filter != 0) Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 18.dp, top = 10.dp)
                .height(44.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(palette.searchBg)
                .border(1.dp, palette.divider, RoundedCornerShape(999.dp))
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Search, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(9.dp))
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = AppTypography.bodyMedium.copy(color = palette.textPrimary),
                modifier = Modifier.weight(1f),
                decorationBox = { inner ->
                    if (query.isEmpty()) Text("搜索备注", color = palette.textSecondary, style = AppTypography.bodyMedium)
                    inner()
                },
            )
            Text("重置", color = palette.ink, modifier = Modifier.clickable { query = ""; filter = 0; selectedDay = null })
        }

        if (groups.isNotEmpty() || searchVisible || filter != 0) Row(
            Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FILTERS.forEachIndexed { index, label ->
                Chip(label, selected = index == filter) { filter = index }
            }
        }

        if (shown.isNotEmpty()) SummaryCard(filteredSummary, month, Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp))

        if (calendarMode) MonthCalendar(month, shown, today, selectedDay) { selectedDay = if (selectedDay == it) null else it }

        val visible = if (calendarMode && selectedDay != null) shown.filter { it.day == selectedDay } else shown
        if (visible.isEmpty()) {
            val filtered = query.isNotEmpty() || filter != 0 || selectedDay != null
            if (!calendarMode) Spacer(Modifier.height(86.dp))
            if (filtered) LedgerEmpty("没有符合条件的账单", "重置筛选") {
                query = ""; filter = 0; selectedDay = null
            } else LedgerEmpty("这个月还没有记录", "立即记账", onAdd)
        } else {
            visible.forEach { DaySection(it, onOpen) }
        }
    }
}

@Composable
internal fun LedgerScope(
    books: List<Pair<Long, String>>, selectedBookId: Long, onSelectBook: (Long) -> Unit,
    month: Int, onMonthDelta: (Int) -> Unit, onManage: (() -> Unit)? = null,
) {
    val palette = LocalPalette.current
    var picking by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.padding(horizontal = 18.dp, vertical = 10.dp).fillMaxWidth()
            .background(palette.searchBg, RoundedCornerShape(6.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            (books.firstOrNull { it.first == selectedBookId }?.second ?: "全部账本") + "  ▾",
            Modifier.weight(1f).clickable { picking = true }.padding(12.dp), color = palette.ink,
            style = AppTypography.bodyMedium.bold(), maxLines = 1,
        )
        Icon(Icons.Outlined.ChevronLeft, "上个月", Modifier.clickable { onMonthDelta(-1) }.padding(10.dp), tint = palette.ink)
        Text("${month / 100}.${(month % 100).toString().padStart(2, '0')}", color = palette.ink, style = AppTypography.bodyMedium.bold())
        Icon(Icons.Outlined.ChevronRight, "下个月", Modifier.clickable { onMonthDelta(1) }.padding(10.dp), tint = palette.ink)
    }
    if (picking) BookPicker(books, selectedBookId, onSelectBook, { picking = false }, onManage)
}

@Composable
internal fun BookPicker(
    books: List<Pair<Long, String>>, selectedBookId: Long, onSelectBook: (Long) -> Unit,
    onDismiss: () -> Unit, onManage: (() -> Unit)? = null,
) {
    val palette = LocalPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择账本", color = palette.ink) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                (listOf(0L to "全部账本") + books).forEach { (id, name) ->
                    TextButton(onClick = { onSelectBook(id); onDismiss() }) {
                        Text(if (selectedBookId == id) "✓  $name" else name, color = if (selectedBookId == id) palette.brand else palette.textPrimary)
                    }
                }
            }
        },
        dismissButton = { if (onManage != null) TextButton(onClick = { onDismiss(); onManage() }) { Text("管理账本", color = palette.ink) } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成", color = palette.ink) } },
        containerColor = palette.paper,
    )
}

@Composable
internal fun LedgerEmpty(title: String, action: String, onAction: () -> Unit) {
    val palette = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 26.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(12.dp)).background(palette.paper.copy(alpha = 0.94f))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(width = 62.dp, height = 76.dp).clip(RoundedCornerShape(6.dp))
                .background(palette.searchBg).border(1.dp, palette.divider, RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) { Box(Modifier.width(38.dp).height(3.dp).clip(CircleShape).background(palette.divider)) }
            }
        }
        Text(title, color = palette.textSecondary, style = AppTypography.bodySmall, modifier = Modifier.padding(top = 12.dp))
        Text(
            action, color = palette.cardBg, style = AppTypography.labelMedium.semiBold(),
            modifier = Modifier.padding(top = 10.dp).clip(CircleShape).background(palette.brand).clickable(onClick = onAction)
                .padding(horizontal = 24.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun MonthCalendar(month: Int, groups: List<DayGroup>, today: Long, selectedDay: Long?, onSelect: (Long) -> Unit) {
    val palette = LocalPalette.current
    val year = month / 100
    val monthNumber = month % 100
    val firstWeekday = weekday(year, monthNumber, 1)
    val days = daysInMonth(year, monthNumber)
    val billDays = remember(groups) { groups.map { (it.day % 100).toInt() }.toSet() }
    Column(Modifier.padding(horizontal = 18.dp).clip(RoundedCornerShape(12.dp)).background(palette.paper).padding(12.dp)) {
        Row(Modifier.fillMaxWidth()) {
            listOf("日", "一", "二", "三", "四", "五", "六").forEach {
                Text(it, Modifier.weight(1f), color = palette.textSecondary, style = AppTypography.labelSmall, textAlign = TextAlign.Center)
            }
        }
        for (week in 0 until 6) Row(Modifier.fillMaxWidth()) {
            for (weekday in 0 until 7) {
                val day = week * 7 + weekday - firstWeekday + 1
                val dayKey = year * 10000L + monthNumber * 100 + day
                Box(
                    Modifier.weight(1f).height(39.dp).clickable(enabled = day in 1..days) { onSelect(dayKey) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (day in 1..days) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            day.toString(),
                            modifier = if (dayKey == selectedDay) Modifier.background(palette.brand, CircleShape).padding(5.dp) else Modifier,
                            color = if (dayKey == selectedDay) palette.paper else if (dayKey == today) palette.brand else palette.ink,
                            style = AppTypography.labelMedium.copy(fontWeight = if (dayKey == today) FontWeight.Bold else FontWeight.Normal),
                        )
                        if (day in billDays) Box(Modifier.padding(top = 2.dp).size(4.dp).clip(CircleShape).background(palette.rose))
                    }
                }
            }
        }
    }
}

private fun daysInMonth(year: Int, month: Int): Int = when (month) {
    2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
    4, 6, 9, 11 -> 30
    else -> 31
}

private fun weekday(year: Int, month: Int, day: Int): Int {
    val offsets = intArrayOf(0, 3, 2, 5, 0, 3, 5, 1, 4, 6, 2, 4)
    val adjustedYear = if (month < 3) year - 1 else year
    return (adjustedYear + adjustedYear / 4 - adjustedYear / 100 + adjustedYear / 400 + offsets[month - 1] + day) % 7
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    // 统一走 theme 层的玻璃胶囊：选中态 = 更亮更实的玻璃面 + 半粗文字（风格对照 §2）。
    GlassChip(label = label, selected = selected, onClick = onClick)
}

@Composable
private fun SummaryCard(summary: MonthSummary, month: Int, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    GlassPanel(modifier = modifier, elevation = 2.dp, contentPadding = 16.dp) {
        Row(Modifier.fillMaxWidth()) {
            SummaryCell("${month % 100}月支出", summary.expense, palette.danger, Modifier.weight(1f))
            SummaryCell("${month % 100}月收入", summary.income, palette.brand, Modifier.weight(1f))
            SummaryCell("结余", summary.income - summary.expense, palette.textPrimary, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Text("${summary.count} 笔", color = palette.textSecondary, style = AppTypography.labelMedium)
    }
}

@Composable
private fun SummaryCell(label: String, cents: Long, valueColor: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    val palette = LocalPalette.current
    Column(modifier) {
        Text(label, color = palette.textSecondary, style = AppTypography.labelMedium)
        Spacer(Modifier.height(4.dp))
        Text(formatYuan(cents), color = valueColor, style = AppTypography.titleSmall.bold())
    }
}

@Composable
private fun DaySection(group: DayGroup, onOpen: (String) -> Unit) {
    val palette = LocalPalette.current
    Text(
        formatDay(group.day),
        color = palette.textSecondary,
        style = AppTypography.labelMedium,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp),
    )
    // 按天分组的玻璃卡：无内边距（行自带 padding），分隔线仍用 divider token。
    GlassPanel(
        modifier = Modifier.padding(horizontal = 18.dp),
        elevation = 2.dp,
        contentPadding = 0.dp,
    ) {
        group.bills.forEachIndexed { index, bill ->
            BillRow(bill, group.refunded[bill.client_id] ?: 0, onOpen)
            if (index != group.bills.lastIndex) {
                Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(1.dp).background(palette.divider))
            }
        }
    }
}

@Composable
private fun BillRow(bill: Bill, refunded: Long, onOpen: (String) -> Unit) {
    val palette = LocalPalette.current
    val sign = when (bill.type) {
        TYPE_INCOME -> "+"
        TYPE_TRANSFER -> ""
        else -> "-"
    }
    val color = when (bill.type) {
        TYPE_INCOME -> palette.brand
        TYPE_TRANSFER -> palette.textSecondary
        else -> palette.danger
    }
    Row(
        Modifier.fillMaxWidth().height(56.dp).clickable { onOpen(bill.client_id) }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(palette.searchBg),
            contentAlignment = Alignment.Center,
        ) {
            Text(typeGlyph(bill.type), color = palette.textPrimary, style = AppTypography.bodyMedium)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            bill.desc.ifBlank { "未填写" },
            color = palette.textPrimary,
            style = AppTypography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Text("$sign${formatYuan(netPaid(bill.money, refunded))}", color = color, style = AppTypography.bodyMedium.semiBold())
    }
}

private fun typeGlyph(type: Long) = when (type) {
    TYPE_INCOME -> "收"
    TYPE_TRANSFER -> "转"
    else -> "支"
}

/** 分转元，保留两位小数，不用 double 累加。 */
fun formatYuan(cents: Long): String {
    val sign = if (cents < 0) "-" else ""
    val abs = kotlin.math.abs(cents)
    return "$sign${abs / 100}.${(abs % 100).toString().padStart(2, '0')}"
}

/** yyyyMMdd 转 MM月dd日。 */
fun formatDay(day: Long): String {
    val month = (day / 100 % 100).toString().padStart(2, '0')
    val date = (day % 100).toString().padStart(2, '0')
    return "${month}月${date}日"
}
