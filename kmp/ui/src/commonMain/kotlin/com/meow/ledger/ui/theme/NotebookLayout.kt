package com.meow.ledger.ui.theme

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

fun notebookDockHeight(fontScale: Float): Dp = (100f + 18f * (fontScale - 1f).coerceAtLeast(0f)).dp

@Composable
fun NotebookRootColumn(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(),
    scrollable: Boolean = false,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val viewportScale = if (maxHeight > maxWidth) (maxWidth.value / 375f).coerceIn(0.85f, 2f) else 1f
        val dockSpace = (notebookDockHeight(LocalDensity.current.fontScale).value * viewportScale + 8f).dp
        val scrollModifier = if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier
        Column(
            Modifier.fillMaxSize().padding(bottom = dockSpace).padding(padding).clipToBounds().then(scrollModifier),
            verticalArrangement = verticalArrangement,
            content = content,
        )
    }
}
