package com.meow.ledger.ui.manage

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import com.meow.ledger.ui.theme.LocalPalette

@Composable
fun LedgerAvatar(modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    Canvas(modifier.size(64.dp)) {
        val factor = size.minDimension / 40f
        scale(factor, factor, pivot = Offset.Zero) {
            drawCircle(palette.printer.copy(alpha = 0.22f), 18.7f, Offset(20.5f, 20.6f))
            drawCircle(palette.mint.copy(alpha = 0.35f), 18f, Offset(20f, 20f))
            drawCircle(palette.illustrationPaper, 18.2f, Offset(20f, 20f), style = Stroke(1.4f))
            drawCircle(palette.illustrationPaper.copy(alpha = 0.5f), 18.9f, Offset(19.8f, 20.2f), style = Stroke(0.4f))
            artPolygon(palette.printer, 8f, 35f, 10f, 29f, 15f, 26f, 25f, 26f, 30f, 29f, 32f, 35f)
            artPolygon(palette.illustrationPaper, 14f, 28f, 20f, 32.5f, 26f, 28f, 24f, 35f, 16f, 35f)
            artPolygon(palette.sunny, 18f, 31f, 22f, 31f, 21f, 35.5f, 19f, 35.5f)
            val head = Path().apply {
                moveTo(10f, 18f)
                lineTo(10.2f, 9f)
                quadraticBezierTo(12.3f, 7.7f, 16.1f, 13f)
                quadraticBezierTo(20f, 11.3f, 23.9f, 13f)
                quadraticBezierTo(27.7f, 7.7f, 29.8f, 9f)
                lineTo(30f, 18f)
                cubicTo(33f, 26f, 27f, 29.8f, 20f, 29.7f)
                cubicTo(13f, 29.8f, 7f, 26f, 10f, 18f)
                close()
            }
            drawPath(head, palette.sunny)
            artPolygon(palette.rose, 11.8f, 11.5f, 12f, 16.1f, 15f, 14.2f)
            artPolygon(palette.rose, 28.2f, 11.5f, 28f, 16.1f, 25f, 14.2f)
            drawOval(palette.illustrationPaper, Offset(10.5f, 21.1f), Size(19f, 8.4f))
            drawCircle(palette.illustrationInk, 1.05f, Offset(15.3f, 19.6f))
            artLine(palette.illustrationInk, 24f, 18.7f, 26.2f, 19.7f, 1.15f)
            artLine(palette.illustrationInk, 26.2f, 19.7f, 24f, 20.3f, 1.15f)
            artPolygon(palette.illustrationInk, 18.2f, 21.9f, 21.8f, 21.9f, 20f, 23.4f)
            drawPath(Path().apply {
                moveTo(16.7f, 24.2f)
                quadraticBezierTo(18.2f, 26.3f, 20f, 24.1f)
                quadraticBezierTo(21.8f, 26.3f, 23.3f, 24.2f)
            }, palette.illustrationInk, style = Stroke(0.9f, cap = StrokeCap.Round))
            drawCircle(palette.rose.copy(alpha = 0.7f), 1.2f, Offset(12.5f, 22.6f))
            drawCircle(palette.rose.copy(alpha = 0.7f), 1.2f, Offset(27.5f, 22.6f))
            artLine(palette.printer, 6.6f, 23f, 10f, 23.8f, 0.7f)
            artLine(palette.printer, 29.8f, 23.8f, 33.3f, 23f, 0.7f)
            drawRoundRect(palette.printer, Offset(17f, 8.8f), Size(8f, 4.3f), CornerRadius(2f))
            drawOval(palette.printer, Offset(14.7f, 11.2f), Size(10.4f, 2.5f))
        }
    }
}

@Composable
fun MineArtwork(key: String, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    Canvas(modifier.size(30.dp)) {
        val factor = size.minDimension / 40f
        scale(factor, factor, pivot = Offset.Zero) {
            val blue = palette.printer
            val pink = palette.rose
            val yellow = palette.sunny
            val mint = palette.mint
            val paper = palette.paper
            when (key) {
                "auto" -> {
                    drawRoundRect(blue, Offset(5f, 6f), Size(25f, 30f), CornerRadius(4f))
                    artPolygon(paper, 9f, 9f, 13f, 11f, 17f, 9f, 21f, 11f, 25f, 9f, 25f, 31f, 9f, 31f)
                    artLine(blue, 12f, 17f, 21f, 17f, 1.7f)
                    artLine(blue, 12f, 23f, 18f, 23f, 1.7f)
                    artPolygon(yellow, 30f, 11f, 21f, 26f, 28f, 26f, 24f, 38f, 37f, 20f, 30f, 20f)
                    artLine(pink, 31f, 5f, 32f, 1.5f, 1.8f)
                    artLine(pink, 35f, 10f, 38f, 8f, 1.8f)
                }
                "report" -> {
                    drawRoundRect(blue, Offset(6f, 5f), Size(28f, 28f), CornerRadius(3f))
                    drawRoundRect(paper, Offset(9f, 8f), Size(22f, 22f), CornerRadius(1f))
                    drawRoundRect(mint, Offset(12f, 23f), Size(4f, 5f), CornerRadius(0.8f))
                    drawRoundRect(yellow, Offset(18f, 19f), Size(4f, 9f), CornerRadius(0.8f))
                    drawRoundRect(blue, Offset(24f, 15f), Size(4f, 13f), CornerRadius(0.8f))
                    artLine(pink, 12f, 18f, 19f, 13f, 1.7f)
                    artLine(pink, 19f, 13f, 24f, 14f, 1.7f)
                    artLine(pink, 24f, 14f, 28f, 10f, 1.7f)
                    artLine(blue, 20f, 33f, 20f, 37f, 2.8f)
                    artLine(blue, 13f, 37f, 27f, 37f, 2.8f)
                }
                "tags" -> {
                    artPolygon(pink, 18f, 3f, 34f, 4f, 37f, 18f, 21f, 35f, 7f, 21f)
                    artPolygon(blue, 7f, 7f, 24f, 7f, 32f, 22f, 18f, 37f, 3f, 22f)
                    drawCircle(paper, 2.7f, Offset(12f, 13f))
                    artLine(yellow, 13f, 22f, 21f, 29f, 2f)
                    artLine(yellow, 17f, 18f, 25f, 25f, 2f)
                    val loop = Path().apply {
                        moveTo(12f, 13f)
                        cubicTo(4f, 13f, 1f, 1f, 10f, 3f)
                        quadraticBezierTo(16f, 4f, 16f, 8f)
                    }
                    drawPath(loop, blue, style = Stroke(1.8f, cap = StrokeCap.Round))
                }
                "ocr" -> {
                    drawRoundRect(blue, Offset(9f, 9f), Size(22f, 23f), CornerRadius(2f))
                    drawCircle(yellow, 3f, Offset(24f, 15f))
                    artPolygon(paper, 11f, 27f, 17f, 19f, 21f, 23f, 25f, 20f, 29f, 27f)
                    artLine(blue, 4f, 13f, 4f, 5f, 2.7f)
                    artLine(blue, 4f, 5f, 12f, 5f, 2.7f)
                    artLine(blue, 28f, 5f, 36f, 5f, 2.7f)
                    artLine(blue, 36f, 5f, 36f, 13f, 2.7f)
                    artLine(blue, 4f, 28f, 4f, 36f, 2.7f)
                    artLine(blue, 4f, 36f, 12f, 36f, 2.7f)
                    artLine(blue, 28f, 36f, 36f, 36f, 2.7f)
                    artLine(blue, 36f, 36f, 36f, 28f, 2.7f)
                    artLine(pink, 2f, 22f, 38f, 22f, 2.3f)
                }
                "reminder" -> {
                    drawRoundRect(blue, Offset(6f, 7f), Size(27f, 28f), CornerRadius(4f))
                    drawRoundRect(paper, Offset(9f, 15f), Size(21f, 17f), CornerRadius(1.5f))
                    artLine(pink, 13f, 4f, 13f, 10f, 3.5f)
                    artLine(pink, 26f, 4f, 26f, 10f, 3.5f)
                    artLine(mint, 12f, 21f, 18f, 21f, 1.6f)
                    artLine(mint, 12f, 27f, 17f, 27f, 1.6f)
                    drawCircle(yellow, 9f, Offset(29f, 29f))
                    artLine(blue, 24f, 29f, 28f, 33f, 2.5f)
                    artLine(blue, 28f, 33f, 34f, 25f, 2.5f)
                }
                "sound" -> {
                    artLine(blue, 14f, 28f, 14f, 10f, 3f)
                    artLine(blue, 29f, 24f, 29f, 7f, 3f)
                    artPolygon(blue, 12.5f, 9f, 30.5f, 5.7f, 30.5f, 13f, 12.5f, 16.4f)
                    artLine(yellow, 16f, 10.1f, 27f, 8.3f, 1.5f)
                    drawOval(pink, Offset(5.5f, 25.2f), Size(11f, 10f))
                    drawOval(pink, Offset(20.5f, 21.2f), Size(11f, 10f))
                }
                "haptics", "change-phone" -> {
                    rotate(23f, Offset(20f, 20f)) {
                        drawRoundRect(blue, Offset(10f, 4f), Size(20f, 32f), CornerRadius(3.5f))
                        drawRoundRect(paper, Offset(12.3f, 7f), Size(15.4f, 22f), CornerRadius(1.8f), style = Stroke(1.2f))
                        drawCircle(yellow, 1.7f, Offset(20f, 32f))
                        artLine(paper, 17f, 5.7f, 23f, 5.7f, 0.8f)
                    }
                    if (key == "haptics") {
                        artLine(pink, 4f, 11f, 2f, 17f, 2f)
                        artLine(pink, 35f, 24f, 37f, 18f, 2f)
                    } else {
                        artArrow(pink, 31f, 31f, 37f, 26f)
                    }
                }
                "feedback" -> {
                    drawRoundRect(blue, Offset(5f, 9f), Size(28f, 25f), CornerRadius(5f))
                    artLine(paper, 10f, 16f, 23f, 16f, 1.7f)
                    artLine(paper, 10f, 22f, 20f, 22f, 1.7f)
                    artLine(paper, 10f, 28f, 25f, 28f, 1.7f)
                    artPencil(28f, 19f, blue, pink, yellow, paper)
                }
                "rate" -> {
                    drawRoundRect(pink, Offset(4f, 18f), Size(6f, 17f), CornerRadius(1.2f))
                    val thumb = Path().apply {
                        moveTo(12f, 19f)
                        quadraticBezierTo(20f, 14f, 20f, 7f)
                        quadraticBezierTo(20f, 3f, 24f, 5f)
                        quadraticBezierTo(27f, 7f, 25f, 17f)
                        lineTo(32f, 17f)
                        quadraticBezierTo(37f, 17f, 35f, 23f)
                        lineTo(32f, 33f)
                        quadraticBezierTo(31f, 36f, 25f, 35f)
                        lineTo(12f, 34f)
                        close()
                    }
                    drawPath(thumb, blue)
                    drawCircle(yellow, 1.2f, Offset(23f, 25f))
                    artLine(yellow, 27f, 28f, 30f, 26f, 1.3f)
                    artLine(yellow, 21f, 29f, 24f, 30f, 1.3f)
                }
                "about" -> {
                    drawRoundRect(pink, Offset(6f, 13f), Size(11f, 22f), CornerRadius(5.5f))
                    drawOval(blue, Offset(12f, 5f), Size(25f, 18f))
                    artPolygon(blue, 17f, 18f, 17f, 27f, 26f, 18f)
                    for (dot in 0..2) drawCircle(yellow, 1.3f, Offset(19f + dot * 5f, 13.2f))
                    artLine(paper, 10f, 19f, 12f, 24f, 2.1f)
                }
                "help" -> {
                    val pages = Path().apply {
                        moveTo(4f, 9f)
                        quadraticBezierTo(12f, 5f, 20f, 10f)
                        quadraticBezierTo(28f, 5f, 36f, 9f)
                        lineTo(36f, 33f)
                        quadraticBezierTo(28f, 29f, 20f, 34f)
                        quadraticBezierTo(12f, 29f, 4f, 33f)
                        close()
                    }
                    drawPath(pages, blue)
                    artLine(paper, 20f, 12f, 20f, 31f, 1.2f)
                    artLine(yellow, 8f, 15f, 15f, 15f, 1.5f)
                    artLine(paper, 8f, 20f, 15f, 20f, 1.3f)
                    artLine(paper, 8f, 25f, 15f, 25f, 1.3f)
                    drawPath(Path().apply {
                        moveTo(25f, 16f)
                        cubicTo(25f, 11f, 33f, 11f, 32f, 16f)
                        quadraticBezierTo(32f, 18f, 28f, 20f)
                        lineTo(28f, 22f)
                    }, pink, style = Stroke(2f, cap = StrokeCap.Round))
                    drawCircle(yellow, 1.2f, Offset(28f, 26.5f))
                }
                "settings" -> {
                    for (spoke in 0..7) rotate(spoke * 45f, Offset(20f, 20f)) {
                        drawRoundRect(blue, Offset(17f, 3f), Size(6f, 11f), CornerRadius(2f))
                    }
                    drawCircle(blue, 12f, Offset(20f, 20f))
                    drawCircle(paper, 6.2f, Offset(20f, 20f))
                    drawCircle(pink, 2.6f, Offset(20f, 20f))
                }
                "budget" -> {
                    drawRoundRect(blue, Offset(8f, 5f), Size(24f, 31f), CornerRadius(4f))
                    drawRoundRect(paper, Offset(12f, 9f), Size(16f, 8f), CornerRadius(1.5f))
                    for (row in 0..1) for (column in 0..2) {
                        drawRoundRect(if (column == 2) pink else yellow, Offset(12f + column * 6f, 22f + row * 6f), Size(3.5f, 3.5f), CornerRadius(0.8f))
                    }
                }
                "search" -> {
                    drawCircle(blue, 11.5f, Offset(17f, 16f), style = Stroke(4f))
                    drawCircle(mint.copy(alpha = 0.35f), 8f, Offset(17f, 16f))
                    artLine(pink, 25f, 25f, 34f, 34f, 6f)
                    artLine(paper, 12f, 12f, 15f, 10f, 1.5f)
                }
                "batch" -> {
                    drawRoundRect(yellow, Offset(12f, 4f), Size(23f, 29f), CornerRadius(3f))
                    drawRoundRect(blue, Offset(5f, 9f), Size(23f, 28f), CornerRadius(3f))
                    for (row in 0..2) {
                        artLine(paper, 10f, 16f + row * 7f, 12f, 18f + row * 7f, 1.3f)
                        artLine(paper, 12f, 18f + row * 7f, 15f, 14f + row * 7f, 1.3f)
                        artLine(paper, 19f, 16f + row * 7f, 23f, 16f + row * 7f, 1.4f)
                    }
                }
                "export", "imports" -> {
                    drawRoundRect(blue, Offset(7f, 5f), Size(22f, 29f), CornerRadius(3f))
                    artLine(paper, 12f, 11f, 24f, 11f, 1.5f)
                    artLine(paper, 12f, 16f, 20f, 16f, 1.5f)
                    artArrow(pink, if (key == "export") 22f else 36f, 27f, if (key == "export") 36f else 22f, 27f)
                    artLine(yellow, 11f, 36f, 28f, 36f, 2.2f)
                }
                "backup", "migration" -> {
                    drawRoundRect(blue, Offset(4f, 15f), Size(32f, 19f), CornerRadius(8f))
                    drawCircle(blue, 10f, Offset(20f, 15f))
                    drawCircle(blue, 7f, Offset(11f, 19f))
                    artArrow(yellow, 20f, 16f, 20f, 29f)
                    if (key == "migration") artArrow(pink, 29f, 33f, 35f, 27f)
                }
                "books" -> {
                    drawRoundRect(pink, Offset(9f, 5f), Size(25f, 31f), CornerRadius(3f))
                    drawRoundRect(blue, Offset(5f, 8f), Size(25f, 29f), CornerRadius(3f))
                    drawRect(yellow, Offset(10f, 8f), Size(3f, 29f))
                    artLine(paper, 17f, 16f, 25f, 16f, 1.7f)
                    artLine(paper, 17f, 21f, 25f, 21f, 1.7f)
                    artPolygon(pink, 21f, 8f, 26f, 8f, 26f, 15f, 23.5f, 13f, 21f, 15f)
                }
                "assets" -> {
                    drawRoundRect(yellow, Offset(8f, 5f), Size(24f, 18f), CornerRadius(3f))
                    drawRoundRect(blue, Offset(5f, 13f), Size(30f, 23f), CornerRadius(4f))
                    drawRoundRect(pink, Offset(24f, 21f), Size(13f, 9f), CornerRadius(2f))
                    drawCircle(paper, 1.6f, Offset(29f, 25.5f))
                    artLine(paper, 10f, 18f, 27f, 18f, 1.3f)
                }
                "categories" -> {
                    drawRoundRect(blue, Offset(5f, 5f), Size(13f, 13f), CornerRadius(3.5f))
                    drawRoundRect(pink, Offset(22f, 5f), Size(13f, 13f), CornerRadius(3.5f))
                    drawRoundRect(yellow, Offset(5f, 22f), Size(13f, 13f), CornerRadius(3.5f))
                    drawRoundRect(mint, Offset(22f, 22f), Size(13f, 13f), CornerRadius(3.5f))
                }
                "fixed" -> {
                    drawCircle(blue, 15f, Offset(20f, 21f))
                    drawCircle(paper, 11f, Offset(20f, 21f))
                    artLine(blue, 20f, 21f, 20f, 13f, 2.3f)
                    artLine(blue, 20f, 21f, 26f, 24f, 2.3f)
                    artLine(pink, 8f, 7f, 12f, 4f, 3.5f)
                    artLine(pink, 28f, 4f, 32f, 7f, 3.5f)
                    drawCircle(yellow, 2f, Offset(20f, 21f))
                }
                "installments" -> {
                    drawRoundRect(blue, Offset(5f, 8f), Size(30f, 28f), CornerRadius(4f))
                    drawRoundRect(pink, Offset(5f, 8f), Size(30f, 8f), CornerRadius(3f))
                    artLine(blue, 12f, 4f, 12f, 12f, 3f)
                    artLine(blue, 28f, 4f, 28f, 12f, 3f)
                    for (column in 0..2) drawRoundRect(yellow, Offset(10f + column * 8f, 21f), Size(4f, 8f), CornerRadius(1f))
                }
                "save-plans" -> {
                    drawRoundRect(blue, Offset(8f, 14f), Size(25f, 22f), CornerRadius(6f))
                    drawRect(pink, Offset(11f, 12f), Size(19f, 5f))
                    drawCircle(yellow, 6f, Offset(20f, 7f))
                    artLine(blue, 18f, 7f, 22f, 7f, 1.3f)
                    drawCircle(paper, 5.5f, Offset(20f, 25f))
                    artLine(pink, 17f, 25f, 23f, 25f, 1.5f)
                }
                "widgets" -> {
                    drawRoundRect(blue, Offset(4f, 7f), Size(32f, 27f), CornerRadius(4f))
                    drawRoundRect(paper, Offset(8f, 12f), Size(12f, 17f), CornerRadius(2f))
                    drawRoundRect(pink, Offset(24f, 12f), Size(8f, 7f), CornerRadius(1.5f))
                    drawRoundRect(yellow, Offset(24f, 23f), Size(8f, 6f), CornerRadius(1.5f))
                }
                "permissions" -> {
                    val shield = Path().apply {
                        moveTo(20f, 4f)
                        quadraticBezierTo(28f, 9f, 34f, 9f)
                        lineTo(32f, 24f)
                        quadraticBezierTo(30f, 32f, 20f, 37f)
                        quadraticBezierTo(10f, 32f, 8f, 24f)
                        lineTo(6f, 9f)
                        quadraticBezierTo(12f, 9f, 20f, 4f)
                        close()
                    }
                    drawPath(shield, blue)
                    artLine(yellow, 13f, 21f, 18f, 26f, 3f)
                    artLine(yellow, 18f, 26f, 28f, 15f, 3f)
                }
                "lock" -> {
                    drawRoundRect(blue, Offset(11f, 4f), Size(18f, 23f), CornerRadius(9f), style = Stroke(3.5f))
                    drawRoundRect(pink, Offset(6f, 17f), Size(28f, 20f), CornerRadius(4f))
                    drawCircle(yellow, 3f, Offset(20f, 25f))
                    artLine(yellow, 20f, 26f, 20f, 31f, 2f)
                }
                "push" -> {
                    val bell = Path().apply {
                        moveTo(8f, 29f)
                        quadraticBezierTo(12f, 25f, 11f, 17f)
                        cubicTo(11f, 5f, 29f, 5f, 29f, 17f)
                        quadraticBezierTo(28f, 25f, 32f, 29f)
                        close()
                    }
                    drawPath(bell, blue)
                    drawCircle(pink, 3f, Offset(20f, 34f))
                    drawCircle(yellow, 2f, Offset(20f, 6f))
                    artLine(paper, 15f, 15f, 15f, 22f, 1.5f)
                }
                "remote" -> {
                    drawRoundRect(blue, Offset(5f, 7f), Size(30f, 10f), CornerRadius(5f))
                    drawCircle(yellow, 4f, Offset(29f, 12f))
                    drawRoundRect(pink, Offset(5f, 23f), Size(30f, 10f), CornerRadius(5f))
                    drawCircle(paper, 4f, Offset(11f, 28f))
                }
                else -> {
                    drawRoundRect(blue, Offset(7f, 6f), Size(26f, 29f), CornerRadius(4f))
                    artLine(paper, 13f, 14f, 26f, 14f, 1.8f)
                    artLine(yellow, 13f, 21f, 26f, 21f, 1.8f)
                    artLine(paper, 13f, 28f, 21f, 28f, 1.8f)
                }
            }
        }
    }
}

private fun DrawScope.artLine(color: Color, startX: Float, startY: Float, endX: Float, endY: Float, width: Float) {
    drawLine(color, Offset(startX, startY), Offset(endX, endY), width, StrokeCap.Round)
}

private fun DrawScope.artPolygon(color: Color, vararg coordinates: Float) {
    val path = Path().apply {
        moveTo(coordinates[0], coordinates[1])
        for (index in 2 until coordinates.size step 2) lineTo(coordinates[index], coordinates[index + 1])
        close()
    }
    drawPath(path, color)
}

private fun DrawScope.artArrow(color: Color, startX: Float, startY: Float, endX: Float, endY: Float) {
    artLine(color, startX, startY, endX, endY, 2.7f)
    val horizontal = kotlin.math.abs(endX - startX) > kotlin.math.abs(endY - startY)
    val direction = if (horizontal) kotlin.math.sign(endX - startX) else kotlin.math.sign(endY - startY)
    if (horizontal) {
        artLine(color, endX - direction * 4f, endY - 4f, endX, endY, 2.7f)
        artLine(color, endX - direction * 4f, endY + 4f, endX, endY, 2.7f)
    } else {
        artLine(color, endX - 4f, endY - direction * 4f, endX, endY, 2.7f)
        artLine(color, endX + 4f, endY - direction * 4f, endX, endY, 2.7f)
    }
}

private fun DrawScope.artPencil(centerX: Float, centerY: Float, blue: Color, pink: Color, yellow: Color, paper: Color) {
    rotate(18f, Offset(centerX, centerY)) {
        drawRoundRect(yellow, Offset(centerX - 2.5f, centerY - 12f), Size(5f, 20f), CornerRadius(1.3f))
        drawRoundRect(pink, Offset(centerX - 2.5f, centerY - 15f), Size(5f, 5f), CornerRadius(1.3f))
        artPolygon(paper, centerX - 2.5f, centerY + 8f, centerX + 2.5f, centerY + 8f, centerX, centerY + 13f)
        artPolygon(blue, centerX - 1f, centerY + 10.5f, centerX + 1f, centerY + 10.5f, centerX, centerY + 13f)
        artLine(blue, centerX + 1f, centerY - 8f, centerX + 1f, centerY + 6f, 0.8f)
    }
}
