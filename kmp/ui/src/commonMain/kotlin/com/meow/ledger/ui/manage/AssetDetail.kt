package com.meow.ledger.ui.manage

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meow.ledger.shared.bills.centsToYuan
import com.meow.ledger.shared.bills.toCents
import com.meow.ledger.shared.db.Assets
import com.meow.ledger.shared.manage.ASSET_CLASS_CREDIT
import com.meow.ledger.shared.manage.ASSET_CLASS_FUND
import com.meow.ledger.shared.manage.ASSET_CLASS_LOAN
import com.meow.ledger.shared.manage.ASSET_CLASS_RECHARGE
import com.meow.ledger.shared.manage.ASSET_TYPES
import com.meow.ledger.shared.manage.AssetRepository
import com.meow.ledger.shared.manage.DEFAULT_ASSET_ID
import com.meow.ledger.shared.manage.LoanRepository
import com.meow.ledger.shared.manage.nextCycleDay
import com.meow.ledger.shared.stats.StatsRange
import com.meow.ledger.shared.stats.StatsRangeError
import com.meow.ledger.shared.stats.parseStatsRange
import com.meow.ledger.shared.stats.validStatsDay
import com.meow.ledger.ui.AppGraph
import com.meow.ledger.ui.auto.ActionButton
import com.meow.ledger.ui.auto.BackHeader
import com.meow.ledger.ui.theme.DangerConfirmDialog
import com.meow.ledger.ui.theme.LocalPalette
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.abs

/**
 * 账户详情：头卡按大类给不同口径，下面挂可筛选的流水。
 * 路由 `asset-detail:<id>`。
 */
@Composable
internal fun AssetDetailPage(
    repository: AssetRepository,
    id: Long,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    onChanged: () -> Unit,
    onCompose: () -> Unit = {},
) {
    val palette = LocalPalette.current
    var version by remember { mutableStateOf(0) }
    val asset = remember(id, version) { repository.one(id) }
    if (asset == null) {
        Missing("账户不存在", onBack)
        return
    }
    val today = todayDay()
    val classId = assetClass(asset)

    var mode by rememberSaveable { mutableStateOf("月") }
    var fromText by rememberSaveable { mutableStateOf("") }
    var toText by rememberSaveable { mutableStateOf("") }
    var rangeError by rememberSaveable { mutableStateOf("") }
    var rangeFrom by rememberSaveable { mutableStateOf(0L) }
    var rangeTo by rememberSaveable { mutableStateOf(0L) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var clearing by rememberSaveable { mutableStateOf(false) }
    var hiding by rememberSaveable { mutableStateOf(false) }
    var appending by rememberSaveable { mutableStateOf(false) }
    var appendMoney by rememberSaveable { mutableStateOf("") }
    var appendCash by rememberSaveable(stateSaver = nullableLongSaver) { mutableStateOf<Long?>(null) }
    var notice by rememberSaveable { mutableStateOf("") }

    val bounds = remember(mode, rangeFrom, rangeTo, today) {
        when (mode) {
            "年" -> (today / 10000) * 10000 + 101 to (today / 10000) * 10000 + 1231
            "日" -> today to today
            "区间" -> if (rangeFrom > 0L && rangeTo > 0L) rangeFrom to rangeTo else 0L to Long.MAX_VALUE
            else -> {
                val head = today / 100
                head * 100 + 1 to head * 100 + daysInMonth(today)
            }
        }
    }
    val rows = remember(id, version, bounds) { repository.flow(id, bounds.first, bounds.second) }
    val changed: () -> Unit = {
        version += 1
        onChanged()
    }

    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader(asset.name, onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (classId) {
                ASSET_CLASS_CREDIT -> CreditHead(asset, today)
                ASSET_CLASS_RECHARGE -> RechargeHead(asset)
                ASSET_CLASS_LOAN -> LoanHead(
                    asset = asset,
                    today = today,
                    onRepay = { onOpen("asset-repay:${asset.id}") },
                    onClear = { clearing = true },
                    onAppend = { appending = !appending },
                )
                else -> FundHead(asset, rows)
            }

            if (classId == ASSET_CLASS_LOAN && appending) {
                GlassCard {
                    Text("追加金额", color = palette.textPrimary, fontWeight = FontWeight.Medium)
                    Field("金额（元）", appendMoney, { appendMoney = it }, "例如 500.00")
                    Text("资金账户（可选）", color = palette.textSecondary, fontSize = 12.sp)
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ChoiceChip("不动资金", appendCash == null) { appendCash = null }
                        repository.visible()
                            .filter { it.id != asset.id }
                            .forEach { cash ->
                                ChoiceChip(cash.name, appendCash == cash.id) { appendCash = cash.id }
                            }
                    }
                    val cents = toCents(appendMoney)
                    if (appendMoney.isNotBlank() && cents == null) {
                        Text("金额格式不对，例如 12.50", color = palette.danger, fontSize = 12.sp)
                    }
                    ActionButton("确认追加", cents != null && cents > 0L) {
                        val money = cents ?: return@ActionButton
                        val loans = LoanRepository(AppGraph.database, AppGraph.sync)
                        val bill = if (asset.balance_cents < 0) {
                            loans.addBorrow(asset.id, money, today, appendCash ?: 0L)
                        } else {
                            loans.addLend(asset.id, money, today, appendCash ?: 0L)
                        }
                        if (bill == null) {
                            notice = "追加失败，账户可能已不存在"
                        } else {
                            appendMoney = ""
                            appending = false
                            notice = "已追加 ${centsToYuan(money)} 元"
                            changed()
                        }
                    }
                }
            }

            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip("编辑", false) { onOpen("asset-edit:${asset.id}") }
                ChoiceChip("调拨", false) { onOpen("asset-transfer") }
                if (classId == ASSET_CLASS_LOAN) {
                    ChoiceChip(if (asset.balance_cents < 0) "还款" else "收款", false) {
                        onOpen("asset-repay:${asset.id}")
                    }
                }
                ChoiceChip("隐藏", false) {
                    hiding = true
                }
                if (asset.id != DEFAULT_ASSET_ID) ChoiceChip("删除", false) { deleting = true }
            }

            if (notice.isNotEmpty()) Text(notice, color = palette.textSecondary, fontSize = 13.sp)

            Text("流水", color = palette.textPrimary, fontWeight = FontWeight.Medium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("年", "月", "日", "区间").forEach { item ->
                    ChoiceChip(item, mode == item) {
                        mode = item
                        rangeError = ""
                    }
                }
                ChoiceChip("重置", false) {
                    mode = "月"
                    fromText = ""
                    toText = ""
                    rangeError = ""
                    rangeFrom = 0L
                    rangeTo = 0L
                }
            }
            if (mode == "区间") {
                GlassCard {
                    Field("开始日期 yyyyMMdd", fromText, { fromText = it.filter { c -> c.isDigit() }.take(8) }, "例如 20261101")
                    Field("结束日期 yyyyMMdd", toText, { toText = it.filter { c -> c.isDigit() }.take(8) }, "例如 20261130")
                    if (rangeError.isNotEmpty()) Text(rangeError, color = palette.danger, fontSize = 12.sp)
                    ActionButton("应用区间", true) {
                        when (val result = parseStatsRange(fromText, toText)) {
                            is StatsRange -> {
                                rangeError = ""
                                rangeFrom = result.from
                                rangeTo = result.to
                            }
                            is StatsRangeError -> rangeError = result.message
                        }
                    }
                }
            }
            if (rows.isEmpty()) {
                Empty(
                    title = "这段时间没有流水",
                    hint = "换个时间范围，或去记一笔",
                    action = "去记一笔",
                    onAction = onCompose,
                )
            }
            rows.forEach { row ->
                GlassCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(row.desc.ifBlank { "账单" }, color = palette.textPrimary)
                        Text(
                            (if (row.cents >= 0) "+" else "") + centsToYuan(row.cents) + " 元",
                            color = if (row.cents >= 0) palette.brand else palette.danger,
                        )
                    }
                    Text(
                        "${row.day} · 余额 ${centsToYuan(row.balanceAfter)} 元",
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }

    if (clearing) {
        val outstanding = abs(asset.balance_cents)
        DangerConfirmDialog(
            title = "结清「${asset.name}」",
            message = "将把剩余 ${centsToYuan(outstanding)} 元一次性结清，并写入一条账单。结清后不能撤销。",
            confirmLabel = "结清",
            onConfirm = {
                clearing = false
                val bill = LoanRepository(AppGraph.database, AppGraph.sync).clear(asset.id)
                notice = if (bill == null) "已经结清，无需再操作" else "已结清 ${centsToYuan(outstanding)} 元"
                if (bill != null) changed()
            },
            onDismiss = { clearing = false },
        )
    }
    if (hiding) {
        DangerConfirmDialog(
            title = "隐藏账户「${asset.name}」",
            message = "隐藏后不出现在账户列表和总额里，流水仍保留，可在「已隐藏」里恢复。",
            confirmLabel = "隐藏",
            onConfirm = {
                hiding = false
                repository.setVisible(asset.id, false)
                notice = "已隐藏，可在「已隐藏」里恢复"
                changed()
            },
            onDismiss = { hiding = false },
        )
    }
    if (deleting) {
        DangerConfirmDialog(
            title = "删除账户「${asset.name}」",
            message = "账户下的账单会保留，余额统计不再计入。删除后不能恢复。",
            confirmLabel = "删除",
            onConfirm = {
                deleting = false
                if (repository.delete(asset.id)) {
                    changed()
                    onBack()
                } else {
                    notice = "默认账户不能删除"
                }
            },
            onDismiss = { deleting = false },
        )
    }
}

@Composable
private fun FundHead(asset: Assets, rows: List<com.meow.ledger.shared.manage.AssetFlowRow>) {
    val palette = LocalPalette.current
    val inflow = rows.filter { it.cents > 0 }.sumOf { it.cents }
    val outflow = rows.filter { it.cents < 0 }.sumOf { -it.cents }
    GlassCard {
        Text("当前余额", color = palette.textSecondary, fontSize = 12.sp)
        Text("${centsToYuan(asset.balance_cents)} 元", color = palette.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.Medium)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Column(Modifier.weight(1f)) {
                Text("本期流入", color = palette.textSecondary, fontSize = 12.sp)
                Text(centsToYuan(inflow), color = palette.brand, fontSize = 15.sp)
            }
            Column(Modifier.weight(1f)) {
                Text("本期流出", color = palette.textSecondary, fontSize = 12.sp)
                Text(centsToYuan(outflow), color = palette.danger, fontSize = 15.sp)
            }
        }
        if (asset.desc.isNotBlank()) {
            Text(asset.desc, color = palette.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun CreditHead(asset: Assets, today: Long) {
    val palette = LocalPalette.current
    val used = if (asset.balance_cents < 0) -asset.balance_cents else 0L
    val available = asset.credit_line + asset.balance_cents
    val next = nextCycleDay(asset.repayment_date, today)
    GlassCard {
        Text("已用额度", color = palette.textSecondary, fontSize = 12.sp)
        Text("${centsToYuan(used)} 元", color = palette.danger, fontSize = 22.sp, fontWeight = FontWeight.Medium)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Column(Modifier.weight(1f)) {
                Text("可用额度", color = palette.textSecondary, fontSize = 12.sp)
                Text(centsToYuan(available), color = palette.textPrimary, fontSize = 15.sp)
            }
            Column(Modifier.weight(1f)) {
                Text("本期还款日", color = palette.textSecondary, fontSize = 12.sp)
                Text(next?.toString() ?: "未设置", color = palette.textPrimary, fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun RechargeHead(asset: Assets) {
    val palette = LocalPalette.current
    GlassCard {
        Text("卡内余额", color = palette.textSecondary, fontSize = 12.sp)
        Text("${centsToYuan(asset.balance_cents)} 元", color = palette.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.Medium)
        if (asset.desc.isNotBlank()) {
            Text(asset.desc, color = palette.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun LoanHead(
    asset: Assets,
    today: Long,
    onRepay: () -> Unit,
    onClear: () -> Unit,
    onAppend: () -> Unit,
) {
    val palette = LocalPalette.current
    val outstanding = abs(asset.balance_cents)
    val remaining = if (asset.repayment_date > 0L) daySerial(asset.repayment_date) - daySerial(today) else null
    GlassCard {
        Text(if (asset.balance_cents < 0) "待还" else "待收", color = palette.textSecondary, fontSize = 12.sp)
        Text(
            "${centsToYuan(outstanding)} 元",
            color = if (asset.balance_cents < 0) palette.danger else palette.brand,
            fontSize = 22.sp,
            fontWeight = FontWeight.Medium,
        )
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Column(Modifier.weight(1f)) {
                Text("借款日", color = palette.textSecondary, fontSize = 12.sp)
                Text(if (asset.statement_date > 0L) asset.statement_date.toString() else "未填", color = palette.textPrimary, fontSize = 15.sp)
            }
            Column(Modifier.weight(1f)) {
                Text("还款日", color = palette.textSecondary, fontSize = 12.sp)
                Text(if (asset.repayment_date > 0L) asset.repayment_date.toString() else "未填", color = palette.textPrimary, fontSize = 15.sp)
            }
            Column(Modifier.weight(1f)) {
                Text("剩余天数", color = palette.textSecondary, fontSize = 12.sp)
                Text(
                    when {
                        remaining == null -> "未填"
                        remaining < 0 -> "已逾期 ${-remaining} 天"
                        else -> "$remaining 天"
                    },
                    color = if (remaining != null && remaining < 0) palette.danger else palette.textPrimary,
                    fontSize = 15.sp,
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip(if (asset.balance_cents < 0) "还款" else "收款", false, onRepay)
            ChoiceChip("结清", false, onClear)
            ChoiceChip("追加", false, onAppend)
        }
    }
}

/** 账户大类：先按 type_id 查，查不到退回旧的 type 字段。 */
internal fun assetClass(asset: Assets): Long =
    ASSET_TYPES.firstOrNull { it.id == asset.type_id }?.classId
        ?: if (asset.type in 1L..4L) asset.type else ASSET_CLASS_FUND

private fun todayDay(): Long {
    val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
    return (now.year * 10000 + now.monthNumber * 100 + now.dayOfMonth).toLong()
}

private fun daysInMonth(day: Long): Long {
    val year = (day / 10000).toInt()
    val month = (day / 100 % 100).toInt()
    val max = when (month) {
        2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }
    return max.toLong()
}

/** 公历日期转天数序号，只用于算相差天数。 */
private fun daySerial(day: Long): Long {
    if (!validStatsDay(day)) return 0L
    val year = (day / 10000).toInt()
    val month = (day / 100 % 100).toInt()
    val date = (day % 100).toInt()
    val y = if (month <= 2) year - 1 else year
    val era = (if (y >= 0) y else y - 399) / 400
    val yearOfEra = y - era * 400
    val dayOfYear = (153 * (if (month > 2) month - 3 else month + 9) + 2) / 5 + date - 1
    val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
    return era * 146097L + dayOfEra - 719468L
}
