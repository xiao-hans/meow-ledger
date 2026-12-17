package com.meow.ledger.ui.manage

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meow.ledger.shared.manage.PlanRepository
import com.meow.ledger.ui.auto.ActionButton
import com.meow.ledger.ui.auto.BackHeader
import com.meow.ledger.ui.theme.GlassChip
import com.meow.ledger.ui.theme.GlassPanel
import com.meow.ledger.ui.theme.LocalPalette

/** 计划模块的页面路由与共享组件。 */
@Composable
fun PlansPage(
    repo: PlanRepository,
    page: String,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    onLedgerChanged: () -> Unit = {},
) {
    val planId = page.substringAfter(":", "")
    when {
        page == "installments" -> InstallmentList(repo, onOpen, onBack)
        page == "installment-new" -> InstallmentEdit(repo, onBack)
        page.startsWith("installment-settle:") -> InstallmentSettle(repo, planId, onBack, onLedgerChanged)
        page.startsWith("installment:") -> InstallmentDetail(repo, planId, onOpen = onOpen, onBack = onBack, onLedgerChanged = onLedgerChanged)
        page == "save-plans" -> SavePlanList(repo, onOpen, onBack)
        page == "wishes" -> WishList(repo, onBack)
        page == "save-plan-new" -> SavePlanEdit(repo, "", onBack)
        page.startsWith("save-plan-edit:") -> SavePlanEdit(repo, planId, onBack)
        page.startsWith("save-plan:") -> SavePlanDetail(repo, planId, onOpen, onBack, onLedgerChanged)
    }
}

@Composable
internal fun ProgressBar(fraction: Float) {
    val palette = LocalPalette.current
    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(palette.divider)) {
        Box(
            Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(6.dp).background(palette.brand),
        )
    }
}

@Composable
internal fun StatusChip(label: String) {
    val palette = LocalPalette.current
    Text(
        label,
        color = palette.brand,
        fontSize = 11.sp,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(palette.searchBg).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
internal fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    // 统一走 theme 层玻璃胶囊：选中态不用墨色实底，用更亮更实的玻璃面 + 半粗文字。
    // 保持三参签名：50+ 调用点用尾随 lambda 传 onClick，加 modifier 会破坏全部调用。
    GlassChip(label = label, selected = selected, onClick = onClick)
}

/**
 * 列表卡（毛玻璃主题）。`manage` 包各页面的卡片统一走 theme 层的 [GlassPanel]：
 * 背板磨砂 + 玻璃填充 / 描边 / 投影 / sheen，内容保持清晰。
 * `onClick` 为空时不可点。保留本函数名与签名，60+ 调用点零改动即获得玻璃质感。
 */
@Composable
internal fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    GlassPanel(
        modifier = modifier,
        onClick = onClick,
        content = { content() },
    )
}

/** onChange 为空时只读，用于展示不可改的字段。 */
@Composable
internal fun Field(
    label: String,
    value: String,
    onChange: ((String) -> Unit)? = null,
    hint: String = "",
    focusRequester: FocusRequester? = null,
) {
    val palette = LocalPalette.current
    Column {
        Text(label, color = palette.textSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        BasicTextField(
            value = value,
            onValueChange = onChange ?: {},
            readOnly = onChange == null,
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(color = palette.textPrimary, fontSize = 15.sp),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(palette.searchBg).padding(12.dp)
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
            decorationBox = { inner -> if (value.isEmpty()) Text(hint, color = palette.textSecondary, fontSize = 15.sp); inner() },
        )
    }
}

/** 空态必须给出下一步；action 为空时只显示说明。 */
@Composable
internal fun Empty(title: String, hint: String = "", action: String = "", onAction: () -> Unit = {}) {
    val palette = LocalPalette.current
    Column(
        Modifier.padding(vertical = 24.dp).fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = palette.textPrimary, fontSize = 16.sp)
        if (hint.isNotEmpty()) {
            Text(hint, color = palette.textSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
        if (action.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            ActionButton(action, true, onAction)
        }
    }
}

@Composable
internal fun Missing(text: String, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(LocalPalette.current.appBg)) {
        BackHeader(text, onBack)
        Empty("记录不存在或已删除", "返回上一页继续")
    }
}

@Composable
internal fun ConfirmBar(
    text: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    confirmLabel: String = "确认",
    danger: Boolean = false,
) {
    val palette = LocalPalette.current
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text, color = palette.danger, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) { ActionButton("取消", true, onCancel) }
            if (danger) {
                // 危险操作的确认键用 danger token，不用品牌色冒充警告色（§6.10）。
                Box(Modifier.weight(1f)) {
                    TextButton(
                        onClick = onConfirm,
                        colors = ButtonDefaults.textButtonColors(contentColor = palette.danger),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(confirmLabel) }
                }
            } else {
                Box(Modifier.weight(1f)) { ActionButton(confirmLabel, true, onConfirm) }
            }
        }
    }
}

/** 两种危险操作的二次确认弹窗；两个操作按钮都用 danger token（交互纪律 §6.1 / §6.10）。 */
@Composable
internal fun TwoChoiceDangerDialog(
    title: String,
    message: String,
    primaryLabel: String,
    onPrimary: () -> Unit,
    secondaryLabel: String,
    onSecondary: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardBg,
        title = { Text(title, color = palette.textPrimary) },
        text = { Text(message, color = palette.textSecondary) },
        confirmButton = {
            TextButton(
                onClick = onPrimary,
                colors = ButtonDefaults.textButtonColors(contentColor = palette.danger),
            ) { Text(primaryLabel) }
        },
        dismissButton = {
            TextButton(
                onClick = onSecondary,
                colors = ButtonDefaults.textButtonColors(contentColor = palette.danger),
            ) { Text(secondaryLabel) }
        },
    )
}

/** 选择弹窗骨架，供后续 B/C 阶段的批量结算流程接入。 */
@Composable
internal fun ChoiceSheet(
    title: String,
    options: List<String>,
    onChoose: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardBg,
        title = { Text(title, color = palette.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEachIndexed { index, option ->
                    TextButton(
                        onClick = { onChoose(index) },
                        colors = ButtonDefaults.textButtonColors(contentColor = palette.textPrimary),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(option) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消", color = palette.textSecondary) } },
    )
}
