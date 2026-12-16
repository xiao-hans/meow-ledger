package com.meow.ledger.ui.manage

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.bills.TYPE_INCOME
import com.meow.ledger.shared.bills.TYPE_TRANSFER
import com.meow.ledger.shared.bills.centsToYuan
import com.meow.ledger.shared.manage.ExchangeRepository
import com.meow.ledger.shared.stats.validStatsDay
import com.meow.ledger.ui.auto.BackHeader
import com.meow.ledger.ui.theme.LocalPalette

private val filters = listOf(0L to "全部", TYPE_EXPENSE to "支出", TYPE_INCOME to "收入", TYPE_TRANSFER to "转账")

/**
 * 搜索账单。匹配备注、分类名、账单编号、金额和日期，并可叠加日期区间与账本。
 * 当前筛选值在顶部显式展示，「重置」是独立按钮，不靠切换其它条件清空。
 */
@Composable
fun SearchPage(
    repo: ExchangeRepository,
    books: List<Pair<Long, String>>,
    onOpenBill: (String) -> Unit,
    onBack: () -> Unit,
) {
    val palette = LocalPalette.current
    var query by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf(0L) }
    var fromDay by rememberSaveable { mutableStateOf("") }
    var toDay by rememberSaveable { mutableStateOf("") }
    var bookId by rememberSaveable { mutableStateOf(0L) }
    val fromOk = fromDay.isBlank() || validStatsDay(fromDay.toLongOrNull() ?: 0L)
    val toOk = toDay.isBlank() || validStatsDay(toDay.toLongOrNull() ?: 0L)
    val fromValue = if (fromOk) fromDay.toIntOrNull() ?: 0 else 0
    val toValue = if (toOk) toDay.toIntOrNull() ?: 0 else 0
    val bills = remember(query, type, fromDay, toDay, bookId) {
        repo.search(query, type, fromValue, toValue, bookId)
    }
    val bookName = books.firstOrNull { it.first == bookId }?.second ?: "全部账本"
    val current = buildList {
        add(filters.first { it.first == type }.second)
        if (fromDay.isNotBlank() || toDay.isNotBlank()) {
            add("${fromDay.ifBlank { "不限" }} → ${toDay.ifBlank { "不限" }}")
        }
        if (bookId != 0L) add(bookName)
    }.joinToString(" · ")
    val reset = {
        query = ""
        type = 0L
        fromDay = ""
        toDay = ""
        bookId = 0L
    }
    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader("搜索", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Field("关键字", query, { query = it }, "备注、分类、金额或日期")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                filters.forEach { (value, label) ->
                    ChoiceChip(label, type == value) { type = value }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    Field(
                        "起始日期",
                        fromDay,
                        { text -> fromDay = text.filter { it.isDigit() }.take(8) },
                        "yyyyMMdd",
                    )
                }
                Box(Modifier.weight(1f)) {
                    Field(
                        "结束日期",
                        toDay,
                        { text -> toDay = text.filter { it.isDigit() }.take(8) },
                        "yyyyMMdd",
                    )
                }
            }
            if (!fromOk || !toOk) {
                Text("日期按 yyyyMMdd 填，例如 20261101", color = palette.danger, fontSize = 12.sp)
            }
            Text("账本", color = palette.textSecondary, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip("全部账本", bookId == 0L) { bookId = 0L }
                books.forEach { (id, name) ->
                    ChoiceChip(name, bookId == id) { bookId = id }
                }
            }
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("当前：$current", Modifier.weight(1f), color = palette.textSecondary, fontSize = 12.sp)
                ChoiceChip("重置", false) { reset() }
            }
            Text("${bills.size} 条", color = palette.textSecondary, fontSize = 12.sp)
            if (bills.isEmpty()) {
                Empty("没有匹配的账单", "换个关键字，或放宽日期与账本", "重置筛选") { reset() }
            }
            bills.forEach { bill ->
                GlassCard(onClick = { onOpenBill(bill.client_id) }) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(bill.desc.ifBlank { "未填写备注" }, color = palette.textPrimary)
                        Text("${centsToYuan(bill.money)} 元", color = palette.textPrimary, fontSize = 13.sp)
                    }
                    Text("${bill.day}", color = palette.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}
