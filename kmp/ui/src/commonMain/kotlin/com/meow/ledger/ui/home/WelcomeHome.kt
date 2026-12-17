package com.meow.ledger.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meow.ledger.shared.bills.DayGroup
import com.meow.ledger.shared.bills.MonthSummary
import com.meow.ledger.shared.bills.logicalMonthOf
import com.meow.ledger.shared.bills.monthPeriod
import com.meow.ledger.ui.theme.AppTypography
import com.meow.ledger.ui.theme.LocalPalette
import com.meow.ledger.ui.theme.NotebookRootColumn
import com.meow.ledger.ui.theme.bold
import com.meow.ledger.ui.theme.semiBold

@Composable
fun WelcomeHome(
    summary: MonthSummary,
    groups: List<DayGroup>,
    today: Long,
    month: Int,
    books: List<Pair<Long, String>>,
    selectedBookId: Long,
    onSelectBook: (Long) -> Unit,
    onMonthDelta: (Int) -> Unit,
    onManageBooks: () -> Unit,
    pendingCount: Int,
    onBills: () -> Unit,
    onAdd: () -> Unit,
    onAuto: () -> Unit,
    onPending: () -> Unit,
    onOpenBill: (String) -> Unit,
    modifier: Modifier = Modifier,
    monthStartDate: Int = 1,
) {
    val palette = LocalPalette.current
    val isCurrentMonth = month == logicalMonthOf(today, monthStartDate)
    val stampDay = if (isCurrentMonth) today else monthPeriod(month, monthStartDate).from
    val periodLabel = if (isCurrentMonth) "本月" else "${month / 100}年${month % 100}月"
    NotebookRootColumn(
        modifier = modifier,
        padding = PaddingValues(start = 18.dp, top = 10.dp, end = 18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("欢迎光临", color = palette.ink, style = AppTypography.homeDisplay)
                Text("让每一笔花销都有迹可循", color = palette.ink.copy(alpha = 0.82f), style = AppTypography.bodySmall)
            }
            Box(Modifier.size(42.dp).clip(CircleShape).background(palette.mint), contentAlignment = Alignment.Center) {
                Text("账", color = palette.ink, style = AppTypography.titleMedium.bold())
            }
        }
        LedgerScope(books, selectedBookId, onSelectBook, month, onMonthDelta, onManageBooks)
        Column(
            Modifier.weight(1f).fillMaxWidth().shadow(4.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp))
                .background(palette.paper).border(2.dp, palette.sunny, RoundedCornerShape(12.dp)).padding(18.dp),
        ) {
            Box(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                contentAlignment = Alignment.TopStart,
            ) {
                Box(Modifier.padding(start = 3.dp, top = 3.dp).size(width = 42.dp, height = 32.dp).background(palette.printer))
                Column(
                    Modifier.padding(start = 12.dp).width(48.dp).heightIn(min = 40.dp).background(palette.sunny),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text((stampDay % 100).toString(), color = palette.ink, style = AppTypography.titleMedium.bold())
                    Text("${stampDay / 100 % 100}.${(stampDay / 10000) % 100}", color = palette.ink, style = AppTypography.labelSmall)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${month / 100}.${(month % 100).toString().padStart(2, '0')} 小账本", color = palette.ink, style = AppTypography.titleMedium.bold(), modifier = Modifier.weight(1f))
                Text("查看流水  ›", color = palette.brand, style = AppTypography.labelMedium.semiBold(), modifier = Modifier.clickable(onClick = onBills))
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("支出 ¥${formatYuan(summary.expense)}", color = palette.rose, style = AppTypography.labelMedium.semiBold())
                Text("收入 ¥${formatYuan(summary.income)}", color = palette.printer, style = AppTypography.labelMedium.semiBold())
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (summary.count == 0) EmptyLedgerMark()
                else Column(Modifier.fillMaxWidth()) {
                    groups.take(5).forEach { group ->
                        group.bills.take(2).forEach { bill ->
                            Row(Modifier.fillMaxWidth().clickable { onOpenBill(bill.client_id) }.padding(vertical = 8.dp)) {
                                Text(bill.desc.ifBlank { "未填写" }, color = palette.ink, modifier = Modifier.weight(1f))
                                Text("¥${formatYuan(bill.money)}", color = palette.textPrimary)
                            }
                        }
                    }
                }
            }
            if (summary.count == 0) {
                Text("${periodLabel}还没有记录，快来记一笔吧", color = palette.textSecondary, modifier = Modifier.align(Alignment.CenterHorizontally))
                Text("立即记账", color = palette.cardBg, style = AppTypography.bodyMedium.semiBold(),
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp).clip(CircleShape)
                        .background(palette.brand).clickable(onClick = onAdd).padding(horizontal = 24.dp, vertical = 9.dp))
            } else Text("${summary.count} 笔记录", color = palette.textSecondary, style = AppTypography.labelSmall)
            Row(Modifier.fillMaxWidth().clickable(onClick = onAuto).padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                HomeAction("自动记账", if (pendingCount > 0) "$pendingCount 笔待确认" else "自动识别后确认入账", Icons.Outlined.NotificationsActive, palette.sunny, Modifier.weight(1f), onAuto)
                if (pendingCount > 0) Text("去确认 ›", color = palette.ink, modifier = Modifier.clickable(onClick = onPending).padding(horizontal = 12.dp))
            }
            Text("查看全部流水 ›", color = palette.brand, modifier = Modifier.align(Alignment.CenterHorizontally)
                .clickable(onClick = onBills).padding(top = 8.dp))
        }
    }
}

@Composable
private fun EmptyLedgerMark() {
    val palette = LocalPalette.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(width = 94.dp, height = 116.dp).background(palette.searchBg, RoundedCornerShape(8.dp)).border(1.dp, palette.divider, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(4) { Box(Modifier.width(58.dp).height(4.dp).background(palette.divider, CircleShape)) }
            }
        }
        Text("✦", color = palette.sunny, style = AppTypography.titleLarge, modifier = Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun HomeAction(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: androidx.compose.ui.graphics.Color,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    Row(
        modifier.clip(RoundedCornerShape(12.dp)).background(palette.paper).clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(tint.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = palette.ink, modifier = Modifier.size(20.dp))
        }
        Column {
            Text(title, color = palette.ink, style = AppTypography.bodySmall.semiBold())
            Text(subtitle, color = palette.textSecondary, fontSize = 10.sp)
        }
    }
}
