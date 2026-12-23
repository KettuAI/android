package sh.kettu.android.ui.common

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints

/**
 * Text that gives up its middle when it is too long, so that how it ends still shows. The
 * platform's own middle ellipsis only does this on one line.
 */
@Composable
internal fun MiddleEllipsisText(text: String, style: TextStyle, color: Color, maxLines: Int, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val width = constraints.maxWidth
        val shown = remember(text, style, maxLines, width, measurer) {
            middleEllipsis(text) { piece ->
                !measurer.measure(piece, style, maxLines = maxLines, constraints = Constraints(maxWidth = width)).hasVisualOverflow
            }
        }
        Text(shown, style = style, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

/** The most of [text], from both its ends, that [fits]. */
internal fun middleEllipsis(text: String, fits: (String) -> Boolean): String {
    if (fits(text)) return text
    val ends = java.text.BreakIterator.getCharacterInstance().run {
        setText(text)
        generateSequence(first()) { next().takeIf { it != java.text.BreakIterator.DONE } }.toList()
    }
    val count = ends.size - 1
    fun cut(kept: Int): String {
        val head = (kept + 1) / 2
        return text.substring(0, ends[head]).trimEnd() + "\u2026" + text.substring(ends[count - kept / 2]).trimStart()
    }
    var low = 0
    var high = count - 1
    while (low < high) {
        val middle = (low + high + 1) / 2
        if (fits(cut(middle))) low = middle else high = middle - 1
    }
    return cut(low)
}
