package sh.kettu.android.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.home.listText

/** One [Primary] per screen; [Secondary] is white with a hairline; [Danger] stops or deletes. */
enum class ActionKind { Primary, Secondary, Danger, Quiet, Ghost }

enum class ActionSize(
    internal val height: Dp,
    internal val radius: Dp,
    internal val side: Dp,
    internal val gap: Dp,
    internal val text: Float,
    internal val weight: FontWeight,
) {
    Small(30.dp, 9.dp, 11.dp, 5.dp, 13.5f, FontWeight.Medium),
    Regular(36.dp, 11.dp, 14.dp, 6.dp, 15f, FontWeight.Medium),
    Large(48.dp, 15.dp, 18.dp, 6.dp, 16f, FontWeight.SemiBold),
}

/**
 * The app's button. [fill] stretches it to the width offered. Pages not yet rebuilt still use
 * [KettuButton], which this replaces.
 */
@Composable
fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ActionKind = ActionKind.Secondary,
    size: ActionSize = ActionSize.Regular,
    icon: KettuIcon? = null,
    fill: Boolean = false,
    enabled: Boolean = true,
) {
    val colors = Palette.colors
    val shape = RoundedCornerShape(size.radius)
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val ink = when (kind) {
        ActionKind.Primary -> colors.primaryInk
        ActionKind.Secondary, ActionKind.Quiet -> colors.ink
        ActionKind.Danger -> colors.danger
        ActionKind.Ghost -> colors.ink2
    }
    Row(
        modifier
            .then(if (fill) Modifier.fillMaxWidth() else Modifier)
            .alpha(if (!enabled) 0.45f else if (pressed) 0.72f else 1f)
            .then(
                when (kind) {
                    ActionKind.Primary -> Modifier.background(colors.primaryBg, shape)
                    ActionKind.Secondary -> Modifier.kettuRaised(KettuRaise.Control, shape)
                    ActionKind.Danger -> Modifier.background(colors.dangerTint, shape).border(0.5.dp, colors.dangerBorder, shape)
                    ActionKind.Quiet -> Modifier.background(colors.subtle, shape)
                    ActionKind.Ghost -> Modifier
                },
            )
            .clickable(touch, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = size.height)
            .padding(horizontal = if (fill) 6.dp else size.side),
        horizontalArrangement = Arrangement.spacedBy(size.gap, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) KettuIconView(icon, size = (size.text + 1).dp, tint = ink)
        Text(text, style = listText(size.text, size.weight), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
