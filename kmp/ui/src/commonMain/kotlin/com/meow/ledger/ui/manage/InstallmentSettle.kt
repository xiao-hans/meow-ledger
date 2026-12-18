package com.meow.ledger.ui.manage

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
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
import com.meow.ledger.shared.manage.PlanRepository
import com.meow.ledger.ui.auto.ActionButton
import com.meow.ledger.ui.auto.BackHeader
import com.meow.ledger.ui.theme.DangerConfirmDialog
import com.meow.ledger.ui.theme.LocalPalette

/** 独立提前结清页：剩余利息可改，转出账户可选，余额由本地优先的 payOff 写入。 */
@Composable
internal fun InstallmentSettle(
    repo: PlanRepository,
    planId: String,
    onBack: () -> Unit,
    onLedgerChanged: () -> Unit,
) {
    val palette = LocalPalette.current
    var version by remember { mutableStateOf(0) }
    val plan = remember(version) { repo.installment(planId) }

    var interest by rememberSaveable(plan?.id) { mutableStateOf(plan?.let { centsToYuan(it.remaining_interest) } ?: "") }
    var desc by rememberSaveable(plan?.id) { mutableStateOf(plan?.let { "${it.name}_提前结清" } ?: "") }
    var fromAssetId by rememberSaveable(plan?.id) { mutableStateOf(plan?.deduction_asset_id ?: 0L) }
    var choosingAsset by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    if (plan == null) {
        Missing("分期不存在", onBack)
        return
    }
    val assets = remember(version) { repo.assets() }
    val interestCents = toCents(interest)
    val sameAccount = fromAssetId == plan.deduction_asset_id
    val canSubmit = interestCents != null && interestCents >= 0 && !sameAccount
    val settleTotal = plan.remaining_money + (interestCents?.coerceAtLeast(0) ?: 0L)

    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader("提前结清", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassCard {
                Text(plan.name, color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "剩余 ${(plan.total_count - plan.executed_count).coerceAtLeast(0)} 期 / 共 ${plan.total_count} 期",
                    color = palette.textSecondary, fontSize = 13.sp,
                )
                Spacer(Modifier.height(8.dp))
                ProgressBar(plan.executed_count.toFloat() / plan.total_count.coerceAtLeast(1))
            }
            Text("剩余本金（元）", color = palette.textSecondary, fontSize = 12.sp)
            Field("剩余本金", centsToYuan(plan.remaining_money), null, "由计划计算，不可修改")
            Field("剩余利息（元）", interest, { interest = it; error = "" }, centsToYuan(plan.remaining_interest))
            if (interestCents == null || interestCents < 0) {
                Text("利息需为有效金额且不能为负数", color = palette.danger, fontSize = 12.sp)
            }

            Text("扣款账户（只读）", color = palette.textSecondary, fontSize = 12.sp)
            Field(
                "扣款账户",
                assets.firstOrNull { it.id == plan.deduction_asset_id }?.name ?: plan.deduction_asset_id.toString(),
                null,
            )
            Text("转出账户", color = palette.textSecondary, fontSize = 12.sp)
            Field(
                "转出账户",
                assets.firstOrNull { it.id == fromAssetId }?.name ?: "未选择",
                null,
                "点击选择",
            )
            ChoiceChip("选择转出账户", fromAssetId > 0) {
                if (assets.isNotEmpty()) choosingAsset = true
            }
            if (sameAccount) {
                Text("出账账户不能与入账账户相同", color = palette.danger, fontSize = 12.sp)
            } else {
                Text(
                    "换用其它账户出账时，会额外生成一笔结清转账流水，从转出账户划入扣款账户。",
                    color = palette.textSecondary, fontSize = 12.sp,
                )
            }
            Field("备注", desc, { desc = it }, "${plan.name}_提前结清")
            Text("结清总额 ${centsToYuan(settleTotal)} 元", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (error.isNotEmpty()) Text(error, color = palette.danger, fontSize = 12.sp)
        }
        Box(Modifier.padding(16.dp)) {
            ActionButton("确认结清", plan.status != 2L && canSubmit) {
                if (!canSubmit) {
                    error = "请检查利息与转出账户"
                } else {
                    confirming = true
                }
            }
        }
    }

    if (choosingAsset) {
        ChoiceSheet(
            title = "转出账户",
            options = assets.map { it.name },
            onChoose = { index ->
                fromAssetId = assets.getOrNull(index)?.id ?: 0L
                choosingAsset = false
            },
            onDismiss = { choosingAsset = false },
        )
    }
    if (confirming && interestCents != null) {
        DangerConfirmDialog(
            title = "提前结清",
            message = "结清后剩余金额与利息都会归零，并生成一笔结清流水。",
            confirmLabel = "确认结清",
            onConfirm = {
                val result = repo.payOff(
                    id = planId,
                    fromAssetId = fromAssetId,
                    remainingInterest = interestCents,
                    desc = desc,
                )
                if (result == null) {
                    error = "结清失败，请返回后重试"
                } else {
                    onLedgerChanged()
                    onBack()
                }
                confirming = false
            },
            onDismiss = { confirming = false },
        )
    }
}
