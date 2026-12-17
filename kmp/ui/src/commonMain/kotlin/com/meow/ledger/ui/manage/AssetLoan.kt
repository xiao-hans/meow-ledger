package com.meow.ledger.ui.manage

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import com.meow.ledger.shared.manage.ASSET_CLASS_LOAN
import com.meow.ledger.shared.manage.AssetRepository
import com.meow.ledger.shared.manage.LoanRepository
import com.meow.ledger.shared.stats.validStatsDay
import com.meow.ledger.ui.auto.ActionButton
import com.meow.ledger.ui.auto.BackHeader
import com.meow.ledger.ui.theme.LocalPalette
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.abs

/** 新建借入 / 借出。路由 `asset-loan-new:in` / `asset-loan-new:out`。 */
@Composable
internal fun LoanFormPage(
    repository: AssetRepository,
    loans: LoanRepository,
    kindIn: Boolean,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    onChanged: () -> Unit,
) {
    val palette = LocalPalette.current
    val today = todayDay()
    var name by rememberSaveable { mutableStateOf("") }
    var money by rememberSaveable { mutableStateOf("") }
    var borrowDay by rememberSaveable { mutableStateOf(today.toString()) }
    var repayDay by rememberSaveable { mutableStateOf("") }
    var cashId by rememberSaveable(stateSaver = nullableLongSaver) { mutableStateOf<Long?>(null) }
    var desc by rememberSaveable { mutableStateOf("") }
    var inTotal by rememberSaveable { mutableStateOf(true) }
    var notice by rememberSaveable { mutableStateOf("") }

    val cashAccounts = remember { repository.visible().filter { it.type != ASSET_CLASS_LOAN && it.type_id != 19L && it.type_id != 20L } }
    val cents = toCents(money)
    val borrowValid = validStatsDay(borrowDay.toLongOrNull() ?: 0L)
    val repayValid = repayDay.isBlank() || validStatsDay(repayDay.toLongOrNull() ?: 0L)
    val canSave = name.isNotBlank() && cents != null && cents > 0L && borrowValid && repayValid

    Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BackHeader(if (kindIn) "记一笔借入" else "记一笔借出", onBack)
        Text(
            if (kindIn) "借入会同时增加欠款和资金账户余额。" else "借出会同时增加应收和减少资金账户余额。",
            color = palette.textSecondary,
            fontSize = 12.sp,
        )
        GlassCard {
            Field("对方名称", name, { name = it }, if (kindIn) "例如 张三" else "例如 李四")
            Field("金额（元）", money, { money = it }, "例如 1000.00")
            if (money.isNotBlank() && cents == null) Text("金额格式不对，例如 12.50", color = palette.danger, fontSize = 12.sp)
            Field("借款日 yyyyMMdd", borrowDay, { borrowDay = it.filter { c -> c.isDigit() }.take(8) }, "默认今天")
            if (!borrowValid) Text("借款日不是有效日期", color = palette.danger, fontSize = 12.sp)
            Field("还款日 yyyyMMdd（可选）", repayDay, { repayDay = it.filter { c -> c.isDigit() }.take(8) }, "例如 20270101")
            if (!repayValid) Text("还款日不是有效日期", color = palette.danger, fontSize = 12.sp)
            Field("备注（可选）", desc, { desc = it }, "例如 周转")
        }
        Text("资金账户（可选）", color = palette.textSecondary, fontSize = 12.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip("不动资金", cashId == null) { cashId = null }
            cashAccounts.forEach { cash ->
                ChoiceChip("${cash.name} ${centsToYuan(cash.balance_cents)}", cashId == cash.id) { cashId = cash.id }
            }
        }
        if (cashAccounts.isEmpty()) {
            Text("还没有资金账户，可以先只记借条。", color = palette.textSecondary, fontSize = 12.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip("计入总资产", inTotal) { inTotal = true }
            ChoiceChip("不计入", !inTotal) { inTotal = false }
        }
        if (notice.isNotEmpty()) Text(notice, color = palette.danger, fontSize = 13.sp)
        ActionButton("保存", canSave) {
            val amount = cents ?: return@ActionButton
            val created = try {
                if (kindIn) {
                    loans.borrowIn(name.trim(), amount, borrowDay.toLong(), repayDay.toLongOrNull() ?: 0L, cashId ?: 0L, desc.trim())
                } else {
                    loans.lendOut(name.trim(), amount, borrowDay.toLong(), repayDay.toLongOrNull() ?: 0L, cashId ?: 0L, desc.trim())
                }
            } catch (e: IllegalArgumentException) {
                notice = e.message ?: "保存失败"
                return@ActionButton
            }
            if (created == null) {
                notice = "保存失败，请检查账户"
                return@ActionButton
            }
            if (!inTotal) {
                val row = repository.one(created.id)
                if (row != null) {
                    repository.save(
                        name = row.name,
                        typeId = row.type_id,
                        balanceCents = row.balance_cents,
                        repaymentDate = row.repayment_date,
                        statementDate = row.statement_date,
                        desc = row.desc,
                        isTotalAssets = false,
                        isRemind = row.is_remind == 1L,
                        id = row.id,
                    )
                }
            }
            onChanged()
            onBack()
        }
        if (!canSave && money.isNotBlank()) {
            Text("名称、金额和日期填好才能保存", color = palette.textSecondary, fontSize = 12.sp)
        }
    }
}

/** 还款 / 收款。路由 `asset-repay:<id>`。 */
@Composable
internal fun RepayPage(
    repository: AssetRepository,
    loans: LoanRepository,
    id: Long,
    onBack: () -> Unit,
    onChanged: () -> Unit,
) {
    val palette = LocalPalette.current
    val asset = remember(id) { repository.one(id) }
    if (asset == null || assetClass(asset) != ASSET_CLASS_LOAN) {
        Missing("借款账户不存在", onBack)
        return
    }
    val isDebt = asset.balance_cents < 0
    val outstanding = abs(asset.balance_cents)
    val today = todayDay()
    var money by rememberSaveable { mutableStateOf(if (outstanding > 0L) centsToYuan(outstanding) else "") }
    var interest by rememberSaveable { mutableStateOf("") }
    var reckon by rememberSaveable { mutableStateOf(if (isDebt) 1L else 2L) }
    var cashId by rememberSaveable(stateSaver = nullableLongSaver) { mutableStateOf<Long?>(null) }
    var day by rememberSaveable { mutableStateOf(today.toString()) }
    var desc by rememberSaveable { mutableStateOf("") }
    var notice by rememberSaveable { mutableStateOf("") }

    val cashAccounts = remember { repository.visible().filter { it.id != asset.id } }
    val cents = toCents(money)
    val interestCents = if (interest.isBlank()) 0L else toCents(interest)
    val dayValid = validStatsDay(day.toLongOrNull() ?: 0L)
    val canSave = cents != null && cents > 0L && interestCents != null && dayValid

    Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BackHeader(if (isDebt) "还款" else "收款", onBack)
        GlassCard {
            Text(if (isDebt) "待还" else "待收", color = palette.textSecondary, fontSize = 12.sp)
            Text("${centsToYuan(outstanding)} 元", color = if (isDebt) palette.danger else palette.brand, fontSize = 20.sp, fontWeight = FontWeight.Medium)
            Text(asset.name, color = palette.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
        GlassCard {
            Field(if (isDebt) "还款金额（元）" else "收款金额（元）", money, { money = it }, "例如 500.00")
            if (money.isNotBlank() && cents == null) Text("金额格式不对，例如 12.50", color = palette.danger, fontSize = 12.sp)
            Field("利息（元，可选）", interest, { interest = it }, "0.00")
            if (interest.isNotBlank() && interestCents == null) Text("利息格式不对", color = palette.danger, fontSize = 12.sp)
            Field("日期 yyyyMMdd", day, { day = it.filter { c -> c.isDigit() }.take(8) }, "默认今天")
            if (!dayValid) Text("日期不是有效日期", color = palette.danger, fontSize = 12.sp)
            Field("备注（可选）", desc, { desc = it }, "")
        }
        Text("利息由谁承担", color = palette.textSecondary, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip(if (isDebt) "我多付" else "对方多付", reckon == (if (isDebt) 1L else 2L)) {
                reckon = if (isDebt) 1L else 2L
            }
            ChoiceChip(if (isDebt) "对方承担" else "我承担", reckon == (if (isDebt) 2L else 1L)) {
                reckon = if (isDebt) 2L else 1L
            }
        }
        Text("资金账户（可选）", color = palette.textSecondary, fontSize = 12.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip("不动资金", cashId == null) { cashId = null }
            cashAccounts.forEach { cash ->
                ChoiceChip("${cash.name} ${centsToYuan(cash.balance_cents)}", cashId == cash.id) { cashId = cash.id }
            }
        }
        if (notice.isNotEmpty()) Text(notice, color = palette.danger, fontSize = 13.sp)
        ActionButton(if (isDebt) "确认还款" else "确认收款", canSave) {
            val amount = cents ?: return@ActionButton
            val fee = interestCents ?: 0L
            try {
                val bill = if (isDebt) {
                    loans.repay(id, amount, day.toLong(), cashId ?: 0L, fee, reckon)
                } else {
                    loans.collect(id, amount, day.toLong(), cashId ?: 0L, fee, reckon)
                }
                if (bill == null) {
                    notice = "账户不存在，无法记账"
                } else {
                    onChanged()
                    onBack()
                }
            } catch (e: IllegalArgumentException) {
                notice = e.message ?: "金额不合法"
            }
        }
        if (outstanding == 0L) {
            Empty("这笔借款已经结清", "如需再借，去借贷页新建一笔", "返回", onBack)
        }
    }
}

private fun todayDay(): Long {
    val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
    return (now.year * 10000 + now.monthNumber * 100 + now.dayOfMonth).toLong()
}
