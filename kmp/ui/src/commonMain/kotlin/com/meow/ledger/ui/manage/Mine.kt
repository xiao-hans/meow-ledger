package com.meow.ledger.ui.manage

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.meow.ledger.shared.db.Member_profile
import com.meow.ledger.ui.theme.AppTypography
import com.meow.ledger.ui.theme.LocalPalette
import com.meow.ledger.ui.theme.bold
import com.meow.ledger.ui.theme.drawNotebookPaper
import com.meow.ledger.ui.theme.notebookDockHeight

@Composable
fun MineHome(
    profile: Member_profile,
    recordedDays: Int = 0,
    soundEnabled: Boolean = true,
    hapticsEnabled: Boolean = true,
    onSoundChange: (Boolean) -> Unit = {},
    onHapticsChange: (Boolean) -> Unit = {},
    onOpen: (String) -> Unit,
) {
    val baseDensity = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val scale = if (maxHeight > maxWidth) (maxWidth.value / 375f).coerceIn(0.85f, 2f) else 1f
        CompositionLocalProvider(LocalDensity provides Density(baseDensity.density * scale, baseDensity.fontScale)) {
            Column(Modifier.fillMaxSize()) {
                MineProfile(profile, recordedDays, onOpen)
                Box(Modifier.weight(1f).padding(bottom = notebookDockHeight(LocalDensity.current.fontScale))) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            .padding(start = 15.dp, end = 11.dp, bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        MinePaper {
                            MineSectionTitle("常用功能")
                            featuredEntries.chunked(5).forEach { entries ->
                                Row(Modifier.fillMaxWidth()) {
                                    entries.forEach { entry ->
                                        Column(
                                            Modifier.weight(1f).clickable { onOpen(entry.key) }.padding(vertical = 10.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            MineArtwork(entry.icon, Modifier.size(32.dp))
                                            Text(
                                                entry.title,
                                                color = LocalPalette.current.textPrimary,
                                                style = AppTypography.labelMedium.bold(),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                            MineAssetRow(onOpen)
                        }
                        MinePaper {
                            MineSectionTitle("其他")
                            MineSettingRow("sound", "音效", checked = soundEnabled, onCheckedChange = onSoundChange)
                            MineSettingRow("haptics", "震动反馈", checked = hapticsEnabled, onCheckedChange = onHapticsChange)
                            MineSettingRow("feedback", "用户反馈", onClick = { onOpen("feedback") })
                            MineSettingRow("about", "关于我们", onClick = { onOpen("help") })
                            MineSettingRow("permissions", "权限与隐私", onClick = { onOpen("permissions") })
                            MineSettingRow("settings", "设置", onClick = { onOpen("settings") })
                        }
                        MinePaper {
                            MineSectionTitle("更多工具")
                            moreEntries.forEach { entry ->
                                MineSettingRow(entry.icon, entry.title, onClick = { onOpen(entry.key) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MineProfile(profile: Member_profile, recordedDays: Int, onOpen: (String) -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 36.dp, bottom = 20.dp)
            .clickable { onOpen("account") },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LedgerAvatar(Modifier.size(58.dp))
        Column(Modifier.weight(1f).padding(start = 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    profile.nickname.ifBlank { "本地用户" },
                    color = palette.textPrimary,
                    style = AppTypography.titleSmall.bold(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Canvas(Modifier.padding(start = 7.dp).size(18.dp)) {
                    val stroke = 1.7.dp.toPx()
                    drawLine(palette.ink, Offset(size.width * 0.15f, size.height * 0.3f), Offset(size.width * 0.15f, size.height * 0.8f), stroke, StrokeCap.Round)
                    drawLine(palette.ink, Offset(size.width * 0.15f, size.height * 0.8f), Offset(size.width * 0.76f, size.height * 0.8f), stroke, StrokeCap.Round)
                    drawLine(palette.ink, Offset(size.width * 0.76f, size.height * 0.8f), Offset(size.width * 0.76f, size.height * 0.6f), stroke, StrokeCap.Round)
                    drawLine(palette.ink, Offset(size.width * 0.4f, size.height * 0.57f), Offset(size.width * 0.8f, size.height * 0.15f), stroke * 1.3f, StrokeCap.Round)
                }
            }
            Text(
                "已经记账${recordedDays}天",
                color = palette.textPrimary,
                style = AppTypography.bodySmall,
                modifier = Modifier.padding(top = 5.dp),
            )
        }
    }
}

@Composable
private fun MinePaper(content: @Composable () -> Unit) {
    val palette = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().drawBehind { drawNotebookPaper(palette) }
            .padding(start = 13.dp, end = 14.dp, top = 25.dp, bottom = 12.dp),
    ) { content() }
}

@Composable
private fun MineSectionTitle(title: String) {
    Text(
        title,
        color = LocalPalette.current.textPrimary,
        style = AppTypography.bodyLarge.bold(),
        modifier = Modifier.padding(start = 8.dp, bottom = 5.dp),
    )
}

@Composable
private fun MineAssetRow(onOpen: (String) -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 46.dp)
            .drawBehind {
                drawRect(palette.searchBg.copy(alpha = 0.25f))
                drawLine(
                    palette.textSecondary.copy(alpha = 0.55f),
                    Offset(8.dp.toPx(), size.height - 4.dp.toPx()),
                    Offset(size.width - 8.dp.toPx(), size.height - 4.dp.toPx()),
                    strokeWidth = 0.65.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx())),
                )
                drawRoundRect(
                    palette.printer,
                    topLeft = Offset(-9.dp.toPx(), -4.dp.toPx()),
                    size = Size(9.dp.toPx(), 18.dp.toPx()),
                    cornerRadius = CornerRadius(4.dp.toPx()),
                    style = Stroke(1.2.dp.toPx()),
                )
            }
            .clickable { onOpen("assets") }.padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("资产账户", color = palette.textPrimary, style = AppTypography.bodyMedium.bold(), modifier = Modifier.weight(1f))
        Text("查看所有资产", color = palette.brand, style = AppTypography.labelSmall.bold())
        Spacer(Modifier.width(7.dp))
        MineChevron()
    }
}

@Composable
private fun MineSettingRow(
    icon: String,
    title: String,
    checked: Boolean? = null,
    onCheckedChange: (Boolean) -> Unit = {},
    onClick: () -> Unit = {},
) {
    val palette = LocalPalette.current
    val action = if (checked == null) Modifier.clickable(onClick = onClick)
    else Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
    Row(
        Modifier.fillMaxWidth().then(action).heightIn(min = 51.dp).padding(horizontal = 8.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MineArtwork(icon, Modifier.size(27.dp))
        Text(
            title,
            color = palette.textPrimary,
            style = AppTypography.bodyMedium.bold(),
            modifier = Modifier.weight(1f).padding(start = 14.dp, end = 10.dp),
        )
        if (checked != null) {
            Canvas(Modifier.size(width = 42.dp, height = 25.dp)) {
                drawRoundRect(
                    if (checked) palette.rose.copy(alpha = 0.48f) else palette.divider,
                    topLeft = Offset(0f, size.height * 0.2f),
                    size = Size(size.width, size.height * 0.64f),
                    cornerRadius = CornerRadius(size.height / 2f),
                )
                drawCircle(
                    if (checked) palette.printer else palette.textSecondary,
                    radius = size.height * 0.42f,
                    center = Offset(size.width * if (checked) 0.76f else 0.25f, size.height * 0.52f),
                )
            }
        } else MineChevron()
    }
}

@Composable
private fun MineChevron() {
    val palette = LocalPalette.current
    Canvas(Modifier.size(12.dp)) {
        val stroke = 1.4.dp.toPx()
        drawLine(palette.textSecondary, Offset(size.width * 0.35f, size.height * 0.22f), Offset(size.width * 0.65f, size.height * 0.5f), stroke, StrokeCap.Round)
        drawLine(palette.textSecondary, Offset(size.width * 0.65f, size.height * 0.5f), Offset(size.width * 0.35f, size.height * 0.78f), stroke, StrokeCap.Round)
    }
}

private data class MineEntry(val key: String, val title: String, val icon: String = key)

private val featuredEntries = listOf(
    MineEntry("auto", "自动记账"),
    MineEntry("books", "账本"),
    MineEntry("save-plans", "存钱罐"),
    MineEntry("budget", "预算"),
    MineEntry("report", "记账报告"),
    MineEntry("widgets", "小组件"),
    MineEntry("export", "账单导出"),
    MineEntry("imports", "账单导入"),
    MineEntry("lock", "密码锁"),
    MineEntry("fixed", "定时记账"),
    MineEntry("reminder", "记账提醒"),
    MineEntry("tags", "标签"),
    MineEntry("ocr", "识图记账"),
    MineEntry("installments", "消费分期"),
    MineEntry("categories", "分类管理"),
)

private val moreEntries = listOf(
    MineEntry("backup", "备份与恢复"),
    MineEntry("search", "搜索账单"),
    MineEntry("batch", "批量修改"),
    MineEntry("change-phone", "换绑手机"),
    MineEntry("migration", "老用户数据迁移"),
    MineEntry("push", "消息提醒", "push"),
    MineEntry("remote", "同步与配置", "remote"),
)
