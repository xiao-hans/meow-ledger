package com.meow.ledger.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 *
 * 【单一真相】玻璃质感（fill / fillStrong / darkFill / liquidTint / border / shadow /
 * chipFill / chipSelectedFill / dockHighlight / sheenAlpha）统一由 `Glass.kt` 的
 * [GlassScheme] 定义取值；[PaletteScheme] 只持有「与本配色配套的那一份玻璃方案」
 * （[glass] 字段），不复制任何颜色值。下面六个 `glassXxx` / `chipXxx` / `dockHighlight`
 * 成员是为旧调用点保留的**委托只读属性**，全部转发到 [glass]，因此：
 *   - 取值永远只有 `Glass.kt` 一处定义（无两份真相）；
 *   - `palette.glassFill` 等 35 处旧调用零改动，且随 [paletteOf] 的三态解析自动切换深浅玻璃。
 */
data class PaletteScheme(
    val brand: Color,
    val brandSecondary: Color,
    val appBg: Color,
    val cardBg: Color,
    val searchBg: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val divider: Color,
    val danger: Color,
    val mint: Color,
    val printer: Color,
    val sunny: Color,
    val rose: Color,
    val ink: Color,
    val paper: Color,
    val illustrationPaper: Color,
    val illustrationInk: Color,
    /** 与本配色配套的玻璃方案，取值唯一来源为 `Glass.kt`。 */
    val glass: GlassScheme,
) {
    // ——— 兼容委托：不在本类重复定义任何玻璃色值 ———
    val glassFill: Color get() = glass.fill
    val glassBorder: Color get() = glass.border
    val glassShadow: Color get() = glass.shadow
    val chipFill: Color get() = glass.chipFill
    val chipSelectedFill: Color get() = glass.chipSelectedFill
    val dockHighlight: Color get() = glass.dockHighlight
}

val LightPalette = PaletteScheme(
    brand = Color(0xFF12BFAE),
    brandSecondary = Color(0xFFFF819F),
    appBg = Color(0xFF3DCDB8),
    cardBg = Color(0xFFFFFEFC),
    searchBg = Color(0xFFE5F8F3),
    textPrimary = Color(0xFF202824),
    textSecondary = Color(0xFF557774),
    divider = Color(0xFFC9E1DC),
    danger = Color(0xFFD7444C),
    mint = Color(0xFF39D2BE),
    printer = Color(0xFF3295A6),
    sunny = Color(0xFFFFE16C),
    rose = Color(0xFFFF819F),
    ink = Color(0xFF203A39),
    paper = Color(0xFFFFFEFC),
    illustrationPaper = Color(0xFFFFFEFC),
    illustrationInk = Color(0xFF203A39),
    glass = LightGlass,
)

val DarkPalette = PaletteScheme(
    brand = Color(0xFF57C9BB),
    brandSecondary = Color(0xFFF19AB0),
    appBg = Color(0xFF142B29),
    cardBg = Color(0xFF203936),
    searchBg = Color(0xFF2A4642),
    textPrimary = Color(0xFFF5F5E9),
    textSecondary = Color(0xFFB6D0CA),
    divider = Color(0xFF365753),
    danger = Color(0xFFFF7B7E),
    mint = Color(0xFF12564F),
    printer = Color(0xFF63C4D1),
    sunny = Color(0xFFE9BC60),
    rose = Color(0xFFF692AA),
    ink = Color(0xFFF5F5E9),
    paper = Color(0xFF203936),
    illustrationPaper = Color(0xFFFFFEFC),
    illustrationInk = Color(0xFF203A39),
    glass = DarkGlass,
)

val LocalPalette = staticCompositionLocalOf { LightPalette }
