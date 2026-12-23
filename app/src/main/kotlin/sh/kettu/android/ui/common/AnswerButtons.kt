package sh.kettu.android.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette

/** One answer to a request. */
data class Answer(
    val id: String,
    val title: String,
    val look: Look,
    /** In place of the look's own icon. */
    val icon: KettuIcon? = null,
) {
    enum class Look {
        /** Red, at the left. */
        Deny,

        /** Green, at the right. */
        Allow,

        /** Allowing what cannot be undone: the green only as an outline. */
        DestructiveAllow,

        /** Allowing from now on. */
        Always,

        /** Neither allows nor refuses. */
        Quiet,
    }
}

/**
 * The answers to a request side by side, refusing at the left and allowing at the right, or one
 * over the other when their words do not fit. [busy] is the answer on its way: it shows a spinner
 * and every button waits.
 */
@Composable
fun AnswerButtons(answers: List<Answer>, modifier: Modifier = Modifier, busy: String? = null, onAnswer: (Answer) -> Unit) {
    Layout(
        content = { answers.forEach { AnswerButton(it, busy = busy == it.id, enabled = busy == null) { onAnswer(it) } } },
        modifier = modifier,
    ) { measurables, constraints ->
        val gap = 10.dp.roundToPx()
        val line = 8.dp.roundToPx()
        val count = measurables.size
        if (count == 0) return@Layout layout(constraints.minWidth, 0) {}
        val width = constraints.maxWidth
        val natural = measurables.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val spare = width - gap * (count - 1) - natural.sum()
        if (spare >= 0) {
            // Equal widths when every one fits its share, their own plus an equal part otherwise.
            val share = (width - gap * (count - 1)) / count
            val widths = if (natural.all { it <= share }) natural.map { share } else natural.map { it + spare / count }
            val height = measurables.zip(widths).maxOf { (item, w) -> item.minIntrinsicHeight(w) }
            val placeables = measurables.zip(widths).map { (item, w) -> item.measure(Constraints(w, w, height, height)) }
            layout(width, height) {
                var x = 0
                placeables.forEach {
                    it.placeRelative(x, 0)
                    x += it.width + gap
                }
            }
        } else {
            val placeables = measurables.map { it.measure(Constraints(width, width, 0, Constraints.Infinity)) }
            layout(width, placeables.sumOf { it.height } + line * (count - 1)) {
                var y = 0
                placeables.forEach {
                    it.placeRelative(0, y)
                    y += it.height + line
                }
            }
        }
    }
}

@Composable
private fun AnswerButton(answer: Answer, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = Palette.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val shape = CircleShape
    val ink = when (answer.look) {
        Answer.Look.Deny -> colors.denyInk
        Answer.Look.Allow, Answer.Look.DestructiveAllow -> colors.allowInk
        else -> colors.ink
    }
    val ground = when (answer.look) {
        Answer.Look.Deny -> colors.denyFill
        Answer.Look.Allow -> colors.allowFill
        Answer.Look.DestructiveAllow -> Color.Transparent
        else -> if (colors.isDark) colors.raised else colors.card
    }
    val edge = when (answer.look) {
        Answer.Look.DestructiveAllow -> BorderStroke(1.2.dp, colors.allowEdge)
        Answer.Look.Always, Answer.Look.Quiet ->
            BorderStroke(0.5.dp, if (colors.isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.14f))
        else -> null
    }
    val icon = answer.icon ?: when (answer.look) {
        Answer.Look.Deny -> KettuIcon.Close
        Answer.Look.Always -> KettuIcon.CheckDouble
        Answer.Look.Quiet -> KettuIcon.More
        else -> KettuIcon.Check
    }
    val iconInk = when (answer.look) {
        Answer.Look.Always -> colors.ok
        Answer.Look.Quiet -> colors.ink3
        else -> ink
    }
    Row(
        Modifier
            .heightIn(min = 50.dp)
            .alpha(if (pressed) 0.6f else if (enabled || busy) 1f else 0.45f)
            .clip(shape)
            .background(ground)
            .then(if (edge != null) Modifier.border(edge, shape) else Modifier)
            .clickable(source, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(15.dp), color = ink, strokeWidth = 1.5.dp)
        } else {
            KettuIconView(icon, size = 16.dp, tint = iconInk)
        }
        Text(answer.title, style = KettuType.body.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
