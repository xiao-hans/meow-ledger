package com.meow.ledger.ui.manage

import androidx.compose.foundation.background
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
import com.meow.ledger.shared.bills.centsToYuan
import com.meow.ledger.shared.bills.toCents
import com.meow.ledger.shared.db.Installment_item
import com.meow.ledger.shared.manage.INSTALLMENT_PAID_OFF
import com.meow.ledger.shared.manage.PlanRepository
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
                        StatusChip(if (plan.status == INSTALLMENT_PAID_OFF) "已结清" else "进行中")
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
    var notInBudget by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader("新建分期", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Field("名称", name, { name = it }, "例如：手机分期")
            Field("金额（元）", money, { money = it }, "0.00")
            Field("期数（2-60）", count, { count = it.filter(Char::isDigit).take(2) }, "12")
            Field("利息（元，可选）", interest, { interest = it }, "0.00")
            Field("备注", desc, { desc = it }, "可选")
            Field("标签 ID（逗号分隔）", tagIds, { tagIds = it }, "1,2")
            Text("利息分摊", color = palette.textSecondary, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip("按期", interestType == 0L) { interestType = 0 }
                ChoiceChip("首期", interestType == 1L) { interestType = 1 }
                ChoiceChip("末期", interestType == 2L) { interestType = 2 }
            }
            Text("余数处理", color = palette.textSecondary, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0L to "不计", 1L to "首期", 2L to "末期", 3L to "首期(舍入)", 4L to "末期(舍入)", 5L to "首期(四舍五入)", 6L to "末期(四舍五入)").forEach { (value, label) ->
                    ChoiceChip(label, remainderProcessType == value) { remainderProcessType = value }
                }
            }
            Row(Modifier.clickable { notInBudget = !notInBudget }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = notInBudget,
                    onCheckedChange = { notInBudget = it },
                    colors = CheckboxDefaults.colors(checkedColor = palette.brand, uncheckedColor = palette.textSecondary),
                )
                Text("不计入预算", color = palette.textPrimary, fontSize = 13.sp)
            }
            if (error.isNotEmpty()) Text(error, color = palette.danger, fontSize = 12.sp)
        }
        Box(Modifier.padding(16.dp)) {
            ActionButton("保存", true) {
                val cents = toCents(money)
                val periods = count.toIntOrNull() ?: 0
                if (cents == null || cents <= 0) { error = "请填写大于 0 的金额"; return@ActionButton }
                if (periods !in 2..60) { error = "期数要在 2 到 60 之间"; return@ActionButton }
                repo.createInstallment(
                    name, cents, periods, toCents(interest) ?: 0,
                    interestType = interestType, remainderProcessType = remainderProcessType,
                    desc = desc, tagIds = tagIds, notInBudget = notInBudget,
                )
                onBack()
            }
        }
    }
}

@Composable
internal fun InstallmentDetail(repo: PlanRepository, id: String, onBack: () -> Unit) {
    val palette = LocalPalette.current
    var version by remember { mutableStateOf(0) }
    val plan = remember(version) { repo.installment(id) }
    var confirm by remember { mutableStateOf("") }
    if (plan == null) { Missing("分期不存在", onBack); return }
    val items = remember(version) { repo.installmentItems(id) }
    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader(plan.name, onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlassCard {
                Text("总额 ${centsToYuan(plan.money)} 元 · 利息 ${centsToYuan(plan.interest)} 元", color = palette.textPrimary, fontSize = 14.sp)
                Text("剩余 ${centsToYuan(plan.remaining_money)} 元", color = palette.textSecondary, fontSize = 12.sp)
                Text("账本 ${plan.book_id} · 分类 ${plan.member_cate_id}", color = palette.textSecondary, fontSize = 12.sp)
                if (plan.desc.isNotEmpty()) Text(plan.desc, color = palette.textSecondary, fontSize = 12.sp)
                if (plan.tag_ids.isNotEmpty()) Text("标签 ${plan.tag_ids}", color = palette.textSecondary, fontSize = 12.sp)
                if (plan.not_in_budget == 1L) Text("不计入预算", color = palette.textSecondary, fontSize = 12.sp)
            }
            items.forEach { PeriodRow(it) }
        }
        if (confirm.isEmpty()) {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    ActionButton("提前结清", plan.status != INSTALLMENT_PAID_OFF) { confirm = "payoff" }
                }
                Box(Modifier.weight(1f)) { ActionButton("删除分期", true) { confirm = "delete" } }
            }
        } else {
            ConfirmBar(
                text = if (confirm == "payoff") "结清后剩余金额与利息都会归零。" else "删除分期不会删掉已入账的账单。",
                onCancel = { confirm = "" },
                onConfirm = {
                    if (confirm == "payoff") { repo.payOff(id); version += 1 } else { repo.deleteInstallment(id); onBack() }
                    confirm = ""
                },
                danger = true,
            )
        }
    }
}

@Composable
internal fun PeriodRow(item: Installment_item) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("第 ${item.num} 期", color = palette.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text("${centsToYuan(item.money)} 元", color = palette.textPrimary, fontSize = 14.sp)
        Spacer(Modifier.width(10.dp))
        StatusChip(if (item.status == 1L) "已还" else "待还")
    }
}
