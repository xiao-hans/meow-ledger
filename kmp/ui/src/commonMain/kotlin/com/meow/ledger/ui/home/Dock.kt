package com.meow.ledger.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import com.meow.ledger.ui.manage.LedgerAvatar
import com.meow.ledger.ui.theme.LocalPalette
import com.meow.ledger.ui.theme.drawNotebookGrain
import com.meow.ledger.ui.theme.notebookDockHeight

@Composable
fun NotebookBackdrop(modifier: Modifier = Modifier, paper: Boolean = true, board: Boolean = false) {
    val palette = LocalPalette.current
    Box(
        modifier.fillMaxWidth().drawBehind {
            drawRect(palette.appBg)
            val top = if (board) 112.dp.toPx() else 8.dp.toPx()
            val inset = if (board) 8.dp.toPx() else 12.dp.toPx()
            val bottom = 67.dp.toPx()
            drawNotebookGrain(palette)
            if (board) {
                drawRoundRect(palette.printer.copy(alpha = 0.58f), Offset(14.dp.toPx(), 45.dp.toPx()),
                    Size(size.width - 28.dp.toPx(), size.height - 92.dp.toPx()), CornerRadius(22.dp.toPx()))
            }
            if (paper) {
                val paperSize = Size(size.width - inset * 2, size.height - top - bottom)
                drawRoundRect(palette.sunny, Offset(inset - 3.dp.toPx(), top), paperSize, CornerRadius(14.dp.toPx()))
                drawRoundRect(palette.paper, Offset(inset + 3.dp.toPx(), top + 5.dp.toPx()), paperSize, CornerRadius(10.dp.toPx()))
                drawRoundRect(palette.sunny, Offset(size.width * 0.38f, top - 4.dp.toPx()),
                    Size(size.width * 0.24f, 13.dp.toPx()), CornerRadius(3.dp.toPx()))
                drawRoundRect(palette.printer, Offset(size.width * 0.43f, top - 14.dp.toPx()),
                    Size(size.width * 0.14f, 20.dp.toPx()), CornerRadius(6.dp.toPx()))
                drawCircle(palette.mint, 3.dp.toPx(), Offset(size.width / 2, top - 7.dp.toPx()))
            }
        },
    )
}

@Composable
fun Dock(selected: Int, onSelect: (Int) -> Unit, onAdd: () -> Unit, modifier: Modifier = Modifier) {
    val baseDensity = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val viewportScale = if (maxHeight > maxWidth) (maxWidth.value / 375f).coerceIn(0.85f, 2f) else 1f
        CompositionLocalProvider(
            LocalDensity provides Density(baseDensity.density * viewportScale, baseDensity.fontScale),
        ) {
            NotebookDock(selected, onSelect, onAdd)
        }
    }
}

@Composable
private fun NotebookDock(selected: Int, onSelect: (Int) -> Unit, onAdd: () -> Unit) {
    val palette = LocalPalette.current
    val fontScale = LocalDensity.current.fontScale
    val bodyHeight = notebookDockHeight(fontScale) - 18.dp
    val capsuleHeight = (49f + 14f * (fontScale - 1f).coerceAtLeast(0f)).dp
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 18.dp)
            .height(bodyHeight),
    ) {
        Box(
            Modifier.fillMaxWidth().height(capsuleHeight).align(Alignment.BottomCenter)
                .shadow(2.dp, RoundedCornerShape(32.dp), ambientColor = palette.printer, spotColor = palette.printer)
                .clip(RoundedCornerShape(32.dp))
                .background(palette.paper),
        )
        Row(
            Modifier.fillMaxWidth().height(bodyHeight).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            DockItem("首页", "home", selected == 0, Modifier.weight(1f), capsuleHeight) { onSelect(0) }
            DockItem("账单", "bills", selected == 1, Modifier.weight(1f), capsuleHeight) { onSelect(1) }
            Column(
                Modifier.weight(1f).height(bodyHeight).clickable(onClick = onAdd)
                    .padding(bottom = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                PencilIcon(Modifier.size(46.dp).semantics { contentDescription = "记一笔" })
                Text("记一笔", color = palette.textPrimary, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
            }
            DockItem("统计", "stats", selected == 3, Modifier.weight(1f), capsuleHeight) { onSelect(3) }
            DockItem("我的", "mine", selected == 4, Modifier.weight(1f), capsuleHeight) { onSelect(4) }
        }
    }
}

@Composable
private fun DockItem(label: String, icon: String, selected: Boolean, modifier: Modifier, height: Dp, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val iconColor = when {
        selected -> palette.printer
        palette.paper.luminance() < 0.5f -> palette.printer.copy(alpha = 0.65f)
        else -> palette.brand.copy(alpha = 0.24f)
    }
    Column(
        modifier.height(height).clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(top = 4.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        if (icon == "mine" && selected) {
            LedgerAvatar(Modifier.size(27.dp).semantics { contentDescription = label })
        } else {
            Canvas(Modifier.size(25.dp).semantics { contentDescription = label }) {
                scale(size.width / 48f, size.height / 48f, pivot = Offset.Zero) {
                    when (icon) {
                        "home" -> drawHomeIcon(iconColor)
                        "bills" -> drawBillsIcon(iconColor)
                        "stats" -> drawStatsIcon(iconColor)
                        else -> drawProfileIcon(iconColor)
                    }
                }
            }
        }
        Text(
            label,
            color = if (selected) palette.textPrimary else palette.textSecondary.copy(alpha = 0.68f),
            fontSize = 12.sp,
            lineHeight = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

private fun DrawScope.drawHomeIcon(color: Color) {
    drawRoundRect(color.copy(alpha = 0.26f), Offset(3f, 28f), Size(42f, 16f), CornerRadius(2f))
    drawRoundRect(color, Offset(9f, 8f), Size(30f, 31f), CornerRadius(2f), style = Stroke(3.4f))
    val paperTop = Path().apply {
        moveTo(9f, 8f)
        lineTo(13f, 4f)
        lineTo(18f, 8f)
        lineTo(23f, 4f)
        lineTo(28f, 8f)
        lineTo(33f, 4f)
        lineTo(39f, 8f)
    }
    drawPath(paperTop, color, style = Stroke(2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawLine(color, Offset(15f, 17f), Offset(33f, 17f), 2.4f, StrokeCap.Round)
    drawLine(color, Offset(15f, 24f), Offset(31f, 24f), 2.4f, StrokeCap.Round)
    drawLine(color, Offset(6f, 39f), Offset(42f, 39f), 3f, StrokeCap.Round)
}

private fun DrawScope.drawBillsIcon(color: Color) {
    drawRoundRect(color, Offset(8f, 8f), Size(32f, 36f), CornerRadius(3f), style = Stroke(3.5f))
    drawRoundRect(color, Offset(17f, 3f), Size(14f, 9f), CornerRadius(2f))
    drawLine(color, Offset(14f, 20f), Offset(33f, 20f), 2.5f, StrokeCap.Round)
    drawLine(color, Offset(14f, 27f), Offset(33f, 27f), 2.5f, StrokeCap.Round)
    drawLine(color, Offset(14f, 34f), Offset(27f, 34f), 2.5f, StrokeCap.Round)
}

private fun DrawScope.drawStatsIcon(color: Color) {
    drawRoundRect(color, Offset(4f, 9f), Size(40f, 31f), CornerRadius(5f), style = Stroke(5f))
    drawRoundRect(color, Offset(13f, 23f), Size(5f, 10f), CornerRadius(1f))
    drawRoundRect(color, Offset(21f, 17f), Size(5f, 16f), CornerRadius(1f))
    drawRoundRect(color, Offset(29f, 25f), Size(5f, 8f), CornerRadius(1f))
    drawLine(color, Offset(17f, 44f), Offset(31f, 44f), 3f, StrokeCap.Round)
}

private fun DrawScope.drawProfileIcon(color: Color) {
    drawCircle(color, 9f, Offset(24f, 14f), style = Stroke(3.5f))
    val shoulders = Path().apply {
        moveTo(8f, 42f)
        cubicTo(8f, 25f, 40f, 25f, 40f, 42f)
        close()
    }
    drawPath(shoulders, color, style = Stroke(3.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

@Composable
private fun PencilIcon(modifier: Modifier) {
    val palette = LocalPalette.current
    Canvas(modifier) {
        scale(size.width / 48f, size.height / 48f, pivot = Offset.Zero) {
            val silhouette = Path().apply {
                moveTo(5f, 43f)
                lineTo(8f, 28f)
                lineTo(29f, 7f)
                cubicTo(36f, -1f, 49f, 8f, 41f, 17f)
                lineTo(20f, 38f)
                close()
            }
            drawPath(silhouette, palette.illustrationPaper, style = Stroke(5.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(silhouette, palette.printer, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            val cap = Path().apply {
                moveTo(29f, 7f)
                cubicTo(36f, -1f, 49f, 8f, 41f, 17f)
                close()
            }
            drawPath(cap, palette.printer)
            val body = Path().apply {
                moveTo(8f, 28f)
                lineTo(29f, 7f)
                lineTo(41f, 17f)
                lineTo(20f, 38f)
                close()
            }
            drawPath(body, palette.sunny)
            drawLine(palette.printer, Offset(18f, 25f), Offset(29f, 14f), 2f, StrokeCap.Round)
            drawLine(palette.printer, Offset(25f, 30f), Offset(35f, 20f), 2f, StrokeCap.Round)
            val nib = Path().apply {
                moveTo(5f, 43f)
                lineTo(8f, 28f)
                quadraticBezierTo(17f, 28f, 20f, 38f)
                close()
            }
            drawPath(nib, palette.illustrationPaper)
            drawPath(nib, palette.printer, style = Stroke(1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(palette.printer, Offset(5f, 43f), Offset(10f, 41f), 2.7f, StrokeCap.Round)
        }
    }
}
