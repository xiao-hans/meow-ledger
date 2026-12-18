package com.meow.ledger.ui.bills

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.bills.TYPE_INCOME
import com.meow.ledger.shared.bills.TYPE_TRANSFER
import com.meow.ledger.shared.bills.netPaid
import com.meow.ledger.shared.bills.refundedCents
import com.meow.ledger.shared.bills.toCents
import com.meow.ledger.shared.db.Bill
import com.meow.ledger.shared.db.Assets
import com.meow.ledger.shared.db.Refund_bill
import com.meow.ledger.shared.stats.validStatsDay
import com.meow.ledger.ui.auto.TicketThumb
import com.meow.ledger.ui.home.formatDay
import com.meow.ledger.ui.home.formatYuan
import com.meow.ledger.ui.theme.GlassChip
import com.meow.ledger.ui.theme.LocalPalette
import com.meow.ledger.ui.theme.glassCard

/** bill.source 文案，对齐样本 Bill.getSourceStr() 的语义；未知值与样本 default 一样回退手动。 */
private val SOURCE = mapOf(
    0L to "手动记账",
    1L to "自动记账",
    5L to "自动记账",
    2L to "导入账单",
    3L to "定期记账",
    4L to "存钱账单",
    6L to "截屏记账",
    7L to "OCR 识字记账",
    8L to "OCR 识字记账",
    9L to "消费分期",
    10L to "消费分期",
)

private fun typeName(type: Long) = when (type) {
    TYPE_INCOME -> "收入"
    TYPE_TRANSFER -> "转账"
    else -> "支出"
}

/**
 * 账单详情：完整字段、退款清单、删除与编辑入口。
 * 退款不改原账单，合计超过原金额的退款被拒绝。
 */
@Composable
fun BillDetail(
    bill: Bill,
    categoryName: String,
    bookName: String,
    assetName: String,
    tagNames: List<String>,
    assets: List<Assets>,
    refunds: List<Refund_bill>,
    message: String?,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onAddRefund: (cents: Long, day: Long, desc: String, assetId: Long) -> Unit,
    onEditRefund: (id: String, cents: Long, day: Long, desc: String, assetId: Long) -> Unit,
    onRevokeRefund: (String) -> Unit,
) {
    val palette = LocalPalette.current
    val refunded = refundedCents(refunds)
    var amount by rememberSaveable { mutableStateOf("") }
    var editRefundId by rememberSaveable { mutableStateOf<String?>(null) }
    var refundDay by rememberSaveable { mutableStateOf("") }
    var refundDesc by rememberSaveable { mutableStateOf("") }
    val defaultRefundAssetId = bill.from_assets_id.takeIf { it > 0L } ?: bill.to_assets_id
    var refundAssetId by rememberSaveable {
        mutableStateOf(defaultRefundAssetId)
    }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var revokeId by rememberSaveable { mutableStateOf<String?>(null) }
    val refundDayText = refundDay.ifBlank { bill.day.toString() }
    val refundDayOk = validStatsDay(refundDayText.toLongOrNull() ?: 0L)

    Box(Modifier.background(palette.appBg)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 104.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton("返回", onClick = onBack)
                Text(
                    "账单详情",
                    Modifier.weight(1f),
                    color = palette.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Column(
                Modifier
                    .padding(horizontal = 16.dp)
                    .glassCard(elevation = 2.dp)
                    .padding(18.dp),
            ) {
                Text(
                    "${typeName(bill.type)} · $categoryName",
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    signedMoney(bill.type, bill.money),
                    color = palette.textPrimary,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (refunded > 0) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "已退 ¥ ${formatYuan(refunded)} · 实付 ¥ ${formatYuan(netPaid(bill.money, refunded))}",
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(formatDay(bill.day), color = palette.textSecondary, fontSize = 12.sp)
            }

            SectionLabel("明细")
            Column(
                Modifier
                    .padding(horizontal = 16.dp)
                    .glassCard(elevation = 2.dp),
            ) {
                DetailRow("备注", bill.desc.ifBlank { "无" })
                if (bill.images.isNotBlank()) {
                    val paths = bill.images.split(',').filter { it.isNotBlank() }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("图片", color = palette.textSecondary, fontSize = 14.sp)
                        Spacer(Modifier.width(16.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(paths) { path ->
                                TicketThumb(
                                    path,
                                    Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)),
                                )
                            }
                        }
                    }
                }
                DetailRow("账本", bookName)
                DetailRow("账户", assetName)
                DetailRow("标签", tagNames.joinToString("、").ifBlank { "无" })
                DetailRow("来源", SOURCE[bill.source] ?: "手动记账")
                DetailRow("账单编号", shortId(bill.client_id))
            }

            SectionLabel("退款")
            Column(
                Modifier
                    .padding(horizontal = 16.dp)
                    .glassCard(elevation = 2.dp),
            ) {
                if (refunds.isEmpty()) {
                    Column(Modifier.padding(18.dp)) {
                        Text("还没有退款", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text("退款不改原账单，报表按实付金额统计", color = palette.textSecondary, fontSize = 12.sp)
                    }
                }
                refunds.forEach { refund ->
                    Row(
                        Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("退款 ¥ ${formatYuan(refund.money)}", color = palette.textPrimary, fontSize = 15.sp)
                            Text(
                                "${formatDay(refund.day)} · ${refund.desc.ifBlank { "无备注" }}",
                                color = palette.textSecondary,
                                fontSize = 12.sp,
                            )
                        }
                        TextButton("修改") {
                            editRefundId = refund.id
                            amount = formatYuan(refund.money)
                            refundDay = refund.day.toString()
                            refundDesc = refund.desc
                            refundAssetId = refund.asset_id
                        }
                        TextButton("撤销") { revokeId = refund.id }
                    }
                }
                val editing = editRefundId != null
                Row(
                    Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (!editing) "新增退款（元）" else "修改退款（元）", Modifier.weight(1f), color = palette.textPrimary, fontSize = 15.sp)
                    BasicTextField(
                        value = amount,
                        onValueChange = { amount = it },
                        singleLine = true,
                        textStyle = TextStyle(color = palette.textPrimary, fontSize = 15.sp),
                        cursorBrush = SolidColor(palette.brand),
                        modifier = Modifier.fillMaxWidth(0.4f),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterEnd) {
                                if (amount.isEmpty()) Text("0.00", color = palette.textSecondary, fontSize = 15.sp)
                                inner()
                            }
                        },
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("退款日期", Modifier.weight(1f), color = palette.textSecondary, fontSize = 14.sp)
                    BasicTextField(
                        value = refundDayText,
                        onValueChange = { refundDay = it.filter { ch -> ch.isDigit() }.take(8) },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = if (refundDayOk) palette.textPrimary else palette.danger,
                            fontSize = 15.sp,
                        ),
                        cursorBrush = SolidColor(palette.brand),
                        modifier = Modifier.width(110.dp),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterEnd) {
                                inner()
                            }
                        },
                    )
                }
                if (!refundDayOk) {
                    Text(
                        "日期按 yyyyMMdd 填，例如 ${bill.day}",
                        Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                        color = palette.danger,
                        fontSize = 12.sp,
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("退款备注", Modifier.weight(1f), color = palette.textSecondary, fontSize = 14.sp)
                    BasicTextField(
                        value = refundDesc,
                        onValueChange = { refundDesc = it },
                        singleLine = true,
                        textStyle = TextStyle(color = palette.textPrimary, fontSize = 15.sp),
                        cursorBrush = SolidColor(palette.brand),
                        modifier = Modifier.width(150.dp),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterEnd) {
                                if (refundDesc.isEmpty()) Text("退款", color = palette.textSecondary, fontSize = 15.sp)
                                inner()
                            }
                        },
                    )
                }
                Text(
                    "退回到账户",
                    Modifier.padding(start = 16.dp, top = 8.dp),
                    color = palette.textSecondary,
                    fontSize = 14.sp,
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GlassChip("未指定", refundAssetId == 0L, onClick = { refundAssetId = 0L })
                    assets.take(3).forEach { asset ->
                        GlassChip(asset.name, refundAssetId == asset.id, onClick = { refundAssetId = asset.id })
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            Spacer(Modifier.height(10.dp))
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (editRefundId != null) {
                    Box(Modifier.weight(1f)) {
                        ActionButton("取消修改", primary = false) {
                            editRefundId = null
                            amount = ""
                            refundDay = ""
                            refundDesc = ""
                            refundAssetId = defaultRefundAssetId
                        }
                    }
                }
                Box(Modifier.weight(1f)) {
                    ActionButton(if (editRefundId == null) "记录退款" else "保存修改", primary = false) {
                        val cents = toCents(amount)
                        if (cents == null || cents <= 0) return@ActionButton
                        if (!refundDayOk) return@ActionButton
                        val day = refundDayText.toLong()
                        val desc = refundDesc.ifBlank { "退款" }
                        val id = editRefundId
                        if (id == null) {
                            onAddRefund(cents, day, desc, refundAssetId)
                        } else {
                            onEditRefund(id, cents, day, desc, refundAssetId)
                        }
                        amount = ""
                        editRefundId = null
                        refundDay = ""
                        refundDesc = ""
                        refundAssetId = defaultRefundAssetId
                    }
                }
            }
            if (message != null) {
                Text(
                    message,
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    color = palette.danger,
                    fontSize = 12.sp,
                )
            }
            Text(
                "账单编号是端侧幂等键，离线记账后同步不会重复入账。",
                Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                color = palette.textSecondary,
                fontSize = 12.sp,
            )
        }

        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ActionButton("删除", primary = false, modifier = Modifier.weight(1f)) { confirmDelete = true }
            ActionButton("编辑这笔", modifier = Modifier.weight(2f)) { onEdit() }
        }

        if (confirmDelete) {
            ConfirmBox(
                title = "删除这笔账单？",
                message = "删除后不可恢复。",
                onConfirm = { confirmDelete = false; onDelete() },
                onCancel = { confirmDelete = false },
            )
        }
        if (revokeId != null) {
            ConfirmBox(
                title = "撤销这笔退款？",
                message = "撤销后报表按原金额重新统计。",
                onConfirm = { onRevokeRefund(revokeId!!); revokeId = null },
                onCancel = { revokeId = null },
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    val palette = LocalPalette.current
    Text(
        text,
        Modifier.padding(start = 20.dp, top = 18.dp, bottom = 8.dp),
        color = palette.textSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = palette.textSecondary, fontSize = 14.sp)
        Spacer(Modifier.weight(1f))
        Text(value, color = palette.textPrimary, fontSize = 14.sp)
    }
}

@Composable
private fun TextButton(label: String, onClick: () -> Unit) {
    GlassChip(label = label, selected = false, onClick = onClick)
}

@Composable
internal fun ConfirmBox(title: String, message: String, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val palette = LocalPalette.current
    Box(
        Modifier.background(palette.glassShadow).padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .glassCard(elevation = 8.dp)
                .padding(20.dp),
        ) {
            Text(title, color = palette.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(message, color = palette.textSecondary, fontSize = 14.sp)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionButton("取消", primary = false, modifier = Modifier.weight(1f), onClick = onCancel)
                ActionButton("确认", modifier = Modifier.weight(1f), onClick = onConfirm)
            }
        }
    }
}

@Composable
private fun ActionButton(
    label: String,
    primary: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(shape)
            .background(if (primary) palette.brand else palette.cardBg)
            .border(1.dp, if (primary) palette.brand else palette.divider, shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (primary) palette.cardBg else palette.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private fun signedMoney(type: Long, cents: Long): String {
    val sign = if (type == TYPE_INCOME) "+" else "-"
    return "$sign¥ ${formatYuan(cents)}"
}

private fun shortId(id: String): String = if (id.length > 14) id.take(14) + "…" else id
