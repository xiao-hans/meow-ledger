package com.meow.ledger.ui.bills

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.meow.ledger.ui.theme.LocalPalette

@Composable
internal fun CategoryIcon(categoryId: Long, title: String, modifier: Modifier = Modifier, iconKey: String = "") {
    val palette = LocalPalette.current
    val colors = listOf(palette.brand, palette.printer, palette.rose, palette.sunny, palette.ink)
    val accent = colors[((categoryId * 7 + title.length).mod(colors.size.toLong())).toInt()]
    Canvas(modifier.size(42.dp).semantics { contentDescription = title }) {
        val factor = size.minDimension / 48f
        scale(factor, factor, pivot = Offset.Zero) {
            drawCategoryArt(categoryId, title, iconKey, palette.paper, accent, palette.brand, palette.printer, palette.rose, palette.sunny, palette.ink)
        }
    }
}

private fun DrawScope.drawCategoryArt(
    id: Long,
    title: String,
    iconKey: String,
    paper: Color,
    accent: Color,
    teal: Color,
    blue: Color,
    pink: Color,
    yellow: Color,
    ink: Color,
) {
    val subject = when (iconKey) {
        "wallet" -> "工资"
        "book" -> "教育"
        "star" -> "奖金"
        "heart" -> "医疗"
        "coin" -> "其他收入"
        "pet" -> "宠物"
        "note" -> "记录"
        "image" -> "数码"
        "grid" -> "其他支出"
        else -> title
    }
    when {
        subject.contains("餐") || subject.contains("美食") || subject.contains("早餐") -> {
            drawRoundRect(yellow, Offset(7f, 13f), Size(25f, 9f), CornerRadius(5f))
            drawRoundRect(ink, Offset(8f, 22f), Size(24f, 5f), CornerRadius(2f))
            drawRoundRect(pink, Offset(7f, 27f), Size(26f, 8f), CornerRadius(4f))
            drawRoundRect(yellow, Offset(9f, 34f), Size(22f, 6f), CornerRadius(3f))
            drawLine(blue, Offset(36f, 11f), Offset(40f, 37f), 2.5f)
            drawLine(blue, Offset(34f, 11f), Offset(32f, 20f), 1.5f)
        }
        subject.contains("交通") || subject.contains("出行") -> {
            drawRoundRect(blue, Offset(8f, 12f), Size(32f, 25f), CornerRadius(6f))
            drawRoundRect(paper, Offset(12f, 16f), Size(11f, 9f), CornerRadius(2f))
            drawRoundRect(yellow, Offset(25f, 16f), Size(11f, 9f), CornerRadius(2f))
            drawRect(ink, Offset(12f, 29f), Size(24f, 3f))
            drawCircle(ink, 3.5f, Offset(16f, 38f))
            drawCircle(ink, 3.5f, Offset(33f, 38f))
            drawCircle(yellow, 1.5f, Offset(16f, 38f))
            drawCircle(yellow, 1.5f, Offset(33f, 38f))
        }
        subject.contains("购物") -> {
            drawRoundRect(accent, Offset(9f, 18f), Size(30f, 24f), CornerRadius(4f))
            drawRoundRect(ink, Offset(16f, 8f), Size(16f, 16f), CornerRadius(8f), style = Stroke(2.5f))
            drawLine(yellow, Offset(15f, 27f), Offset(33f, 27f), 2f)
            drawCircle(pink, 2f, Offset(24f, 34f))
        }
        subject.contains("居住") || subject.contains("住房") -> {
            polygon(listOf(Offset(5f, 23f), Offset(24f, 8f), Offset(43f, 23f), Offset(39f, 27f), Offset(24f, 15f), Offset(9f, 27f)), blue)
            drawRoundRect(pink, Offset(10f, 24f), Size(28f, 19f), CornerRadius(2f))
            drawRoundRect(paper, Offset(20f, 30f), Size(8f, 13f), CornerRadius(2f))
            drawRoundRect(yellow, Offset(13f, 28f), Size(5f, 5f), CornerRadius(1f))
            drawRoundRect(yellow, Offset(30f, 28f), Size(5f, 5f), CornerRadius(1f))
        }
        subject.contains("游戏") -> {
            drawRoundRect(pink, Offset(7f, 16f), Size(34f, 23f), CornerRadius(10f))
            drawLine(ink, Offset(15f, 25f), Offset(23f, 25f), 2.5f)
            drawLine(ink, Offset(19f, 21f), Offset(19f, 29f), 2.5f)
            drawCircle(yellow, 2.3f, Offset(31f, 23f))
            drawCircle(blue, 2.3f, Offset(35f, 29f))
        }
        subject.contains("医疗") || subject.contains("健康") || subject.contains("药") -> {
            drawRoundRect(pink, Offset(8f, 17f), Size(32f, 16f), CornerRadius(8f))
            drawRoundRect(yellow, Offset(8f, 17f), Size(16f, 16f), CornerRadius(8f))
            drawLine(paper, Offset(24f, 18f), Offset(24f, 32f), 1.8f)
            drawCircle(teal, 3f, Offset(34f, 12f))
        }
        subject.contains("教育") || subject.contains("学习") || subject.contains("书") -> {
            drawRoundRect(blue, Offset(6f, 11f), Size(17f, 28f), CornerRadius(3f))
            drawRoundRect(teal, Offset(25f, 11f), Size(17f, 28f), CornerRadius(3f))
            drawLine(paper, Offset(24f, 14f), Offset(24f, 38f), 2f)
            drawLine(yellow, Offset(10f, 19f), Offset(19f, 19f), 1.5f)
            drawLine(yellow, Offset(29f, 19f), Offset(38f, 19f), 1.5f)
            drawLine(paper, Offset(29f, 24f), Offset(37f, 24f), 1.4f)
        }
        subject.contains("人情") || subject.contains("礼") -> {
            drawRoundRect(pink, Offset(8f, 20f), Size(32f, 22f), CornerRadius(3f))
            drawRoundRect(yellow, Offset(6f, 15f), Size(36f, 9f), CornerRadius(4f))
            drawRect(blue, Offset(21f, 15f), Size(6f, 27f))
            drawCircle(teal, 5f, Offset(18f, 13f), style = Stroke(2.5f))
            drawCircle(teal, 5f, Offset(30f, 13f), style = Stroke(2.5f))
        }
        subject.contains("工资") -> {
            drawRoundRect(blue, Offset(7f, 13f), Size(34f, 26f), CornerRadius(4f))
            drawRoundRect(paper, Offset(11f, 18f), Size(26f, 15f), CornerRadius(3f))
            drawCircle(yellow, 6f, Offset(24f, 25f))
            drawCircle(teal, 2f, Offset(24f, 25f))
            drawLine(pink, Offset(14f, 36f), Offset(34f, 36f), 1.5f)
        }
        subject.contains("奖金") -> {
            drawRoundRect(yellow, Offset(15f, 9f), Size(18f, 20f), CornerRadius(6f))
            drawArc(blue, 65f, 230f, false, Offset(6f, 10f), Size(15f, 16f), style = Stroke(3f))
            drawArc(blue, -115f, 230f, false, Offset(27f, 10f), Size(15f, 16f), style = Stroke(3f))
            drawRect(blue, Offset(22f, 28f), Size(4f, 9f))
            drawRoundRect(pink, Offset(14f, 37f), Size(20f, 5f), CornerRadius(2f))
            drawCircle(paper, 3f, Offset(24f, 18f))
        }
        subject.contains("理财") -> {
            drawRoundRect(blue, Offset(7f, 7f), Size(34f, 34f), CornerRadius(4f))
            drawRect(yellow, Offset(13f, 27f), Size(5f, 8f))
            drawRect(pink, Offset(22f, 21f), Size(5f, 14f))
            drawRect(teal, Offset(31f, 13f), Size(5f, 22f))
            drawLine(paper, Offset(12f, 15f), Offset(24f, 11f), 2f)
        }
        subject.contains("收入") -> {
            drawCircle(yellow, 15f, Offset(24f, 25f))
            drawCircle(blue, 11f, Offset(24f, 25f), style = Stroke(2f))
            drawLine(blue, Offset(18f, 19f), Offset(24f, 25f), 2f)
            drawLine(blue, Offset(30f, 19f), Offset(24f, 25f), 2f)
            drawLine(blue, Offset(24f, 25f), Offset(24f, 33f), 2f)
            drawLine(blue, Offset(18f, 28f), Offset(30f, 28f), 2f)
        }
        subject.contains("娱乐") -> {
            drawOval(pink, Offset(10f, 24f), Size(22f, 19f))
            drawOval(yellow, Offset(18f, 17f), Size(14f, 16f))
            drawLine(blue, Offset(25f, 25f), Offset(35f, 7f), 5f)
            drawCircle(ink, 3f, Offset(23f, 30f))
            drawLine(paper, Offset(20f, 38f), Offset(36f, 7f), 1f)
            drawLine(yellow, Offset(32f, 7f), Offset(40f, 11f), 3f)
        }
        subject.contains("日用") -> {
            drawRoundRect(teal, Offset(10f, 18f), Size(13f, 23f), CornerRadius(4f))
            drawRoundRect(pink, Offset(26f, 15f), Size(14f, 26f), CornerRadius(4f))
            drawRect(blue, Offset(30f, 9f), Size(6f, 6f))
            drawLine(blue, Offset(29f, 8f), Offset(40f, 8f), 3f)
            drawRect(yellow, Offset(13f, 26f), Size(7f, 9f))
            drawRect(yellow, Offset(29f, 24f), Size(8f, 11f))
        }
        subject.contains("零食") -> {
            polygon(listOf(Offset(12f, 24f), Offset(36f, 24f), Offset(25f, 44f)), yellow)
            drawCircle(pink, 9f, Offset(19f, 20f))
            drawCircle(pink, 9f, Offset(30f, 20f))
            drawCircle(pink, 8f, Offset(25f, 11f))
            drawCircle(yellow, 1.5f, Offset(24f, 10f))
            drawCircle(paper, 1.5f, Offset(17f, 18f))
            drawLine(blue, Offset(20f, 31f), Offset(30f, 31f), 1f)
        }
        subject.contains("饮品") -> {
            polygon(listOf(Offset(11f, 18f), Offset(37f, 18f), Offset(33f, 42f), Offset(15f, 42f)), blue)
            polygon(listOf(Offset(15f, 22f), Offset(33f, 22f), Offset(30f, 38f), Offset(18f, 38f)), teal)
            drawLine(pink, Offset(25f, 35f), Offset(30f, 9f), 3f)
            drawLine(pink, Offset(30f, 9f), Offset(40f, 6f), 3f)
            drawCircle(yellow, 7f, Offset(14f, 16f))
            drawLine(paper, Offset(10f, 12f), Offset(18f, 20f), 1.5f)
        }
        subject.contains("蔬菜") -> {
            polygon(listOf(Offset(9f, 22f), Offset(33f, 14f), Offset(17f, 43f)), pink)
            drawLine(teal, Offset(29f, 17f), Offset(28f, 6f), 4f)
            drawLine(teal, Offset(31f, 16f), Offset(39f, 9f), 4f)
            drawLine(yellow, Offset(13f, 25f), Offset(22f, 28f), 2f)
            drawLine(yellow, Offset(16f, 33f), Offset(21f, 34f), 2f)
        }
        subject.contains("水果") -> {
            drawCircle(pink, 12f, Offset(18f, 26f))
            drawCircle(pink, 12f, Offset(30f, 26f))
            polygon(listOf(Offset(13f, 28f), Offset(35f, 28f), Offset(24f, 42f)), pink)
            polygon(listOf(Offset(24f, 17f), Offset(14f, 9f), Offset(23f, 10f), Offset(32f, 7f), Offset(30f, 17f)), teal)
            drawCircle(yellow, 1.4f, Offset(17f, 26f))
            drawCircle(yellow, 1.4f, Offset(28f, 29f))
            drawCircle(yellow, 1.4f, Offset(23f, 35f))
        }
        subject.contains("服") -> {
            polygon(listOf(Offset(14f, 9f), Offset(19f, 9f), Offset(24f, 14f), Offset(29f, 9f), Offset(34f, 9f), Offset(44f, 20f), Offset(36f, 26f), Offset(33f, 22f), Offset(33f, 41f), Offset(15f, 41f), Offset(15f, 22f), Offset(12f, 26f), Offset(4f, 20f)), blue)
            drawCircle(yellow, 4f, Offset(25f, 25f))
            drawLine(paper, Offset(20f, 37f), Offset(29f, 37f), 1.5f)
        }
        subject.contains("美容") -> {
            drawCircle(yellow, 13f, Offset(29f, 23f))
            drawCircle(blue, 14f, Offset(29f, 23f), style = Stroke(3f))
            drawLine(paper, Offset(24f, 25f), Offset(34f, 18f), 2f)
            drawRect(blue, Offset(8f, 26f), Size(8f, 16f))
            drawRoundRect(pink, Offset(8f, 15f), Size(8f, 16f), CornerRadius(3f))
            drawRect(teal, Offset(7f, 31f), Size(10f, 4f))
        }
        subject.contains("通讯") -> {
            drawRoundRect(blue, Offset(12f, 5f), Size(24f, 38f), CornerRadius(5f))
            drawRoundRect(teal, Offset(15f, 10f), Size(18f, 26f), CornerRadius(2f))
            drawCircle(yellow, 2f, Offset(24f, 39f))
            drawArc(paper, 20f, 145f, false, Offset(19f, 17f), Size(10f, 10f), style = Stroke(3f))
        }
        subject.contains("红包") -> {
            drawRoundRect(pink, Offset(10f, 8f), Size(28f, 34f), CornerRadius(4f))
            polygon(listOf(Offset(10f, 10f), Offset(24f, 23f), Offset(38f, 10f)), teal)
            drawCircle(yellow, 6f, Offset(24f, 24f))
            drawLine(paper, Offset(22f, 24f), Offset(26f, 24f), 2f)
        }
        subject.contains("家庭") -> {
            drawRoundRect(blue, Offset(10f, 7f), Size(29f, 35f), CornerRadius(3f))
            drawRect(pink, Offset(15f, 11f), Size(20f, 27f))
            drawLine(yellow, Offset(20f, 23f), Offset(25f, 29f), 5f)
            drawLine(yellow, Offset(25f, 29f), Offset(30f, 21f), 5f)
            drawLine(teal, Offset(12f, 12f), Offset(12f, 36f), 2f)
        }
        subject.contains("快递") -> {
            drawRoundRect(yellow, Offset(8f, 12f), Size(32f, 29f), CornerRadius(3f))
            drawRect(blue, Offset(21f, 12f), Size(6f, 29f))
            drawRect(paper, Offset(12f, 27f), Size(8f, 7f))
            drawLine(pink, Offset(8f, 20f), Offset(40f, 20f), 2f)
        }
        subject.contains("社交") -> {
            drawRoundRect(blue, Offset(6f, 10f), Size(29f, 23f), CornerRadius(8f))
            polygon(listOf(Offset(12f, 29f), Offset(12f, 39f), Offset(24f, 30f)), blue)
            drawRoundRect(pink, Offset(24f, 24f), Size(18f, 14f), CornerRadius(5f))
            drawCircle(yellow, 2f, Offset(15f, 21f))
            drawCircle(yellow, 2f, Offset(25f, 21f))
        }
        subject.contains("宠物") -> {
            drawOval(yellow, Offset(15f, 22f), Size(20f, 18f))
            drawCircle(pink, 4f, Offset(11f, 19f))
            drawCircle(pink, 4f, Offset(20f, 12f))
            drawCircle(pink, 4f, Offset(31f, 13f))
            drawCircle(pink, 4f, Offset(39f, 21f))
        }
        subject.contains("汽车") -> {
            drawRoundRect(blue, Offset(5f, 22f), Size(38f, 16f), CornerRadius(6f))
            polygon(listOf(Offset(12f, 23f), Offset(18f, 11f), Offset(31f, 11f), Offset(38f, 23f)), blue)
            polygon(listOf(Offset(16f, 21f), Offset(20f, 14f), Offset(29f, 14f), Offset(34f, 21f)), paper)
            drawCircle(ink, 5f, Offset(14f, 37f))
            drawCircle(ink, 5f, Offset(35f, 37f))
            drawCircle(yellow, 2.5f, Offset(14f, 37f))
            drawCircle(yellow, 2.5f, Offset(35f, 37f))
        }
        subject.contains("数码") -> {
            drawRoundRect(pink, Offset(6f, 15f), Size(36f, 25f), CornerRadius(4f))
            drawRect(blue, Offset(10f, 10f), Size(11f, 8f))
            drawCircle(blue, 10f, Offset(25f, 27f))
            drawCircle(paper, 7f, Offset(25f, 27f))
            drawCircle(teal, 4f, Offset(25f, 27f))
            drawRect(yellow, Offset(34f, 19f), Size(4f, 4f))
        }
        subject.contains("其他支出") -> {
            listOf(Offset(9f, 9f), Offset(27f, 9f), Offset(9f, 27f), Offset(27f, 27f)).forEachIndexed { index, offset ->
                drawRoundRect(listOf(blue, pink, yellow, teal)[index], offset, Size(13f, 13f), CornerRadius(4f))
            }
        }
        else -> drawCustomMark(id, title, accent, teal, blue, pink, yellow, paper, ink)
    }
}

private fun DrawScope.drawCustomMark(
    id: Long,
    title: String,
    accent: Color,
    teal: Color,
    blue: Color,
    pink: Color,
    yellow: Color,
    paper: Color,
    ink: Color,
) {
    val colors = listOf(teal, blue, pink, yellow, accent)
    val variant = ((id * 3 + title.codePointSum()).mod(6)).toInt()
    val color = colors[variant % colors.size]
    when (variant) {
        0 -> {
            drawRoundRect(color, Offset(9f, 10f), Size(30f, 29f), CornerRadius(8f))
            drawCircle(yellow, 5f, Offset(24f, 24f)); drawCircle(paper, 2f, Offset(24f, 24f))
        }
        1 -> {
            polygon(listOf(Offset(24f, 6f), Offset(42f, 24f), Offset(24f, 42f), Offset(6f, 24f)), color)
            drawCircle(yellow, 5f, Offset(24f, 24f))
        }
        2 -> {
            drawCircle(color, 15f, Offset(24f, 24f)); drawCircle(paper, 8f, Offset(24f, 24f))
            drawCircle(pink, 4f, Offset(24f, 24f))
        }
        3 -> {
            drawRoundRect(color, Offset(7f, 13f), Size(34f, 24f), CornerRadius(6f))
            drawLine(yellow, Offset(12f, 20f), Offset(36f, 20f), 2f)
            drawLine(paper, Offset(12f, 27f), Offset(31f, 27f), 2f)
        }
        4 -> {
            polygon(listOf(Offset(24f, 6f), Offset(29f, 19f), Offset(43f, 20f), Offset(32f, 29f), Offset(35f, 42f), Offset(24f, 34f), Offset(13f, 42f), Offset(16f, 29f), Offset(5f, 20f), Offset(19f, 19f)), yellow)
            drawCircle(color, 6f, Offset(24f, 24f))
        }
        else -> {
            drawRoundRect(blue, Offset(10f, 10f), Size(28f, 30f), CornerRadius(4f))
            drawRoundRect(color, Offset(15f, 15f), Size(18f, 20f), CornerRadius(3f))
            drawLine(ink, Offset(19f, 20f), Offset(29f, 20f), 1.5f)
            drawLine(ink, Offset(19f, 25f), Offset(29f, 25f), 1.5f)
        }
    }
}

private fun String.codePointSum(): Long = fold(0L) { total, char -> total + char.code }

private fun DrawScope.polygon(points: List<Offset>, color: Color) {
    val path = Path().apply {
        moveTo(points.first().x, points.first().y)
        points.drop(1).forEach { lineTo(it.x, it.y) }
        close()
    }
    drawPath(path, color)
}
