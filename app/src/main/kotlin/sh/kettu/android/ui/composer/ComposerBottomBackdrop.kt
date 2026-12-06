package sh.kettu.android.ui.composer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import sh.kettu.android.theme.Palette

/**
 * Shared bottom translucent fade backdrop behind floating Liquid Glass composer trays and request
 * docks across Session, New Session, Bot Chat, and Task screens:
 * softens messages gliding behind the glass tray without a hard divider line, keeps drop shadows
 * cleanly unclipped, and lets live backdrop blur sample the thread underneath.
 */
@Composable
fun ComposerBottomBackdrop(
    modifier: Modifier = Modifier,
    fadeHeight: Dp = 18.dp,
    surfaceColor: Color = Palette.colors.app,
    content: @Composable ColumnScope.() -> Unit,
) {
    val isDark = Palette.colors.isDark
    val baseAlpha = surfaceColor.alpha
    val bottomAlpha = baseAlpha * if (isDark) 0.70f else 0.74f
    val midAlpha = bottomAlpha * 0.42f

    Box(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0f to surfaceColor.copy(alpha = 0f),
                        0.32f to surfaceColor.copy(alpha = midAlpha),
                        1f to surfaceColor.copy(alpha = bottomAlpha),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = (fadeHeight * 0.45f).coerceAtLeast(0.dp)),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}
