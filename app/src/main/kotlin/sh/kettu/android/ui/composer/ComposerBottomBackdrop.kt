package sh.kettu.android.ui.composer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import sh.kettu.android.theme.Palette

/**
 * Shared bottom gradient fade backdrop behind floating composer trays across Session, New Session,
 * Bot Chat, and Task screens (matching iOS `ComposerTray` bottom fade):
 * softens messages scrolling into the composer area without a hard divider line and keeps card
 * drop shadows cleanly unclipped.
 */
@Composable
fun ComposerBottomBackdrop(
    modifier: Modifier = Modifier,
    fadeHeight: Dp = 18.dp,
    surfaceColor: Color = Palette.colors.app,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(fadeHeight)
                .background(
                    Brush.verticalGradient(
                        0f to surfaceColor.copy(alpha = 0f),
                        0.65f to surfaceColor.copy(alpha = 0.85f),
                        1f to surfaceColor,
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(surfaceColor),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}
