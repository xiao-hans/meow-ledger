package com.meow.ledger.ui.theme

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp

fun DrawScope.drawNotebookGrain(palette: PaletteScheme, paper: Boolean = false) {
    var seed = 19790327
    fun fraction(): Float {
        seed = seed * 1664525 + 1013904223
        return (seed ushr 8).toFloat() / 16777216f
    }
    val spacing = if (paper) 7.dp.toPx() else 4.dp.toPx()
    val count = (size.width * size.height / (spacing * spacing)).toInt().coerceIn(300, 12000)
    repeat(count) { index ->
        val start = Offset(fraction() * size.width, fraction() * size.height)
        val length = (0.35f + fraction() * 1.6f).dp.toPx()
        val tint = if (index % 3 == 0) palette.printer else palette.paper
        drawLine(
            color = tint.copy(alpha = if (paper) 0.09f else 0.17f),
            start = start,
            end = start + Offset(length * 0.6f, -length),
            strokeWidth = (0.25f + fraction() * 0.45f).dp.toPx(),
        )
        if (index % 4 == 0) {
            drawCircle(palette.ink.copy(alpha = if (paper) 0.07f else 0.035f), 0.35.dp.toPx(), start)
        }
    }
}

fun DrawScope.drawNotebookPaper(palette: PaletteScheme) {
    val shadowInset = 4.dp.toPx()
    val corner = CornerRadius(8.dp.toPx())
    val sheetSize = Size(size.width - shadowInset, size.height - shadowInset)
    drawRoundRect(palette.printer.copy(alpha = 0.75f), Offset(shadowInset, shadowInset), sheetSize, corner)
    drawRoundRect(palette.sunny, size = sheetSize, cornerRadius = corner)
    drawRoundRect(
        palette.paper,
        topLeft = Offset(4.dp.toPx(), 2.dp.toPx()),
        size = Size(sheetSize.width - 4.dp.toPx(), sheetSize.height - 2.dp.toPx()),
        cornerRadius = corner,
    )
    drawLine(
        palette.divider,
        Offset(1.dp.toPx(), 10.dp.toPx()),
        Offset(sheetSize.width - 1.dp.toPx(), 10.dp.toPx()),
        0.8.dp.toPx(),
    )
    drawNotebookGrain(palette, paper = true)
}
