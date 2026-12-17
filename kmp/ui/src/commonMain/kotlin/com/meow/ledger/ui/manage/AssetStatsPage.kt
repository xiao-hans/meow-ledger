package com.meow.ledger.ui.manage

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meow.ledger.shared.bills.centsToYuan
import com.meow.ledger.shared.manage.AssetRepository
import com.meow.ledger.shared.manage.AssetStatsRepository
import com.meow.ledger.ui.auto.BackHeader
import com.meow.ledger.ui.theme.LocalPalette
import kotlin.math.abs
import kotlin.math.max

/** 资产统计：净值三卡 + 大类占比 + 30 天净值折线。路由 `asset-stats`。 */
@Composable
internal fun AssetStatsPage(
    repository: AssetRepository,
    stats: AssetStatsRepository,
    version: Int,
    onBack: () -> Unit,
) {
    val palette = LocalPalette.current
    val netWorth = remember(version) { stats.netWorth() }
    val trend = remember(version) { stats.trend(30) }
    val summary = remember(version) { repository.summary() }

    Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BackHeader("资产统计", onBack)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard("净资产", netWorth.netCents, Modifier.weight(1f))
            StatCard("正资产", netWorth.positiveCents, Modifier.weight(1f))
            StatCard("总负债", netWorth.debtCents, Modifier.weight(1f), danger = true)
        }
        Text("共 ${summary.visibleCount} 个可见账户", color = palette.textSecondary, fontSize = 12.sp)

        Text("大类占比", color = palette.textPrimary, fontWeight = FontWeight.Medium)
        GlassCard {
            if (netWorth.byClass.isEmpty() || netWorth.byClass.all { it.cents == 0L }) {
                Empty("还没有资产数据", "先新增一个账户，或记一笔收支", "去资产页", onBack)
            } else {
                Canvas(Modifier.fillMaxWidth().height(18.dp)) {
                    val total = netWorth.byClass.sumOf { abs(it.cents) }.coerceAtLeast(1L)
                    var x = 0f
                    netWorth.byClass.forEachIndexed { index, item ->
                        val width = size.width * (abs(item.cents).toFloat() / total)
                        val color = when (index % 4) {
                            0 -> palette.brand
                            1 -> palette.mint
                            2 -> palette.sunny
                            else -> palette.rose
                        }
                        drawRect(color, Offset(x, 0f), Size(width, size.height))
                        x += width
                    }
                }
                netWorth.byClass.forEachIndexed { index, item ->
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Canvas(Modifier.padding(top = 3.dp).size(8.dp)) {
                                drawRect(
                                    when (index % 4) {
                                        0 -> palette.brand
                                        1 -> palette.mint
                                        2 -> palette.sunny
                                        else -> palette.rose
                                    },
                                )
                            }
                            Text("${item.title} · ${item.count} 个", color = palette.textSecondary, fontSize = 12.sp)
                        }
                        Text("${centsToYuan(item.cents)} 元 · ${item.pct}%", color = palette.textPrimary, fontSize = 12.sp)
                    }
                }
            }
        }

        Text("近 30 天净资产", color = palette.textPrimary, fontWeight = FontWeight.Medium)
        GlassCard {
            if (trend.size < 2) {
                Text("数据太少，记几天账就能画出趋势。", color = palette.textSecondary, fontSize = 12.sp)
            } else {
                val min = trend.minOf { it.netCents }
                val maxValue = trend.maxOf { it.netCents }
                val span = max(1L, maxValue - min)
                Canvas(Modifier.fillMaxWidth().height(120.dp)) {
                    val stepX = size.width / (trend.size - 1)
                    val path = Path()
                    trend.forEachIndexed { index, point ->
                        val ratio = (point.netCents - min).toFloat() / span
                        val y = size.height - ratio * size.height
                        val x = stepX * index
                        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, palette.brand, style = Stroke(width = 2.5f, cap = StrokeCap.Round))
                    drawLine(
                        palette.divider,
                        Offset(0f, size.height),
                        Offset(size.width, size.height),
                        strokeWidth = 1f,
                    )
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${trend.first().day}", color = palette.textSecondary, fontSize = 11.sp)
                    Text("${trend.last().day}", color = palette.textSecondary, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun StatCard(title: String, cents: Long, modifier: Modifier = Modifier, danger: Boolean = false) {
    val palette = LocalPalette.current
    GlassCard(modifier) {
        Text(title, color = palette.textSecondary, fontSize = 11.sp)
        Text(
            centsToYuan(cents),
            color = if (danger) palette.danger else palette.textPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
