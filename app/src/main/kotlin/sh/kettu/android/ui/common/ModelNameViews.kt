package sh.kettu.android.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sh.kettu.android.app.ListedModel
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.kit.model.ModelOrigin
import sh.kettu.kit.model.modelWords

/** A model in a menu of them: its name, and where it comes from under that. */
@Composable
internal fun ModelMenuText(model: ListedModel, modifier: Modifier = Modifier) {
    val colors = Palette.colors
    Column(modifier = modifier) {
        Text(text = model.name, style = KettuType.facts, color = colors.ink)
        if (model.line.isNotBlank()) {
            Text(
                text = model.line,
                style = KettuType.tag,
                color = colors.ink3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * A model in one line: its origin muted before its name, then its [badge] and effort. When room is short the
 * source is cut first and then left out, next goes the effort, then the upstream is cut and left out, and the
 * name is cut last. Without an upstream the source stands in for it. A screen reader reads all of it.
 */
@Composable
internal fun ModelWithOrigin(
    origin: ModelOrigin?,
    name: String,
    nameStyle: TextStyle,
    quietStyle: TextStyle,
    quietColor: Color,
    modifier: Modifier = Modifier,
    nameColor: Color = Palette.colors.ink,
    effort: String? = null,
    badge: @Composable () -> Unit = {},
) {
    val source = origin?.source.orEmpty()
    val upstream = origin?.upstream.orEmpty()
    val quiet: @Composable (String) -> Unit = { words ->
        if (words.isNotEmpty()) {
            Text(text = words, style = quietStyle, color = quietColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    val spoken = listOfNotNull(modelWords(origin?.text, name), effort).joinToString(" ")
    Layout(
        contents = listOf(
            { Text(text = name, style = nameStyle, color = nameColor, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            badge,
            { quiet(effort.orEmpty()) },
            { quiet(source) },
            { if (source.isNotEmpty() && upstream.isNotEmpty()) quiet(" \u00B7 $upstream") },
            { quiet(upstream) },
        ),
        modifier = modifier.clearAndSetSemantics { text = AnnotatedString(spoken) },
    ) { measurables, constraints ->
        val gap = 5.dp.roundToPx()
        // Three or four letters.
        val least = 34.sp.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val room = loose.maxWidth
        fun List<Measurable>.width() = firstOrNull()?.maxIntrinsicWidth(Constraints.Infinity) ?: 0
        fun List<Measurable>.cutTo(width: Int) = firstOrNull()?.measure(loose.copy(maxWidth = width.coerceAtLeast(0)))
        val (nameText, badgeRow, effortText, sourceText, tailText) = measurables
        val upstreamText = measurables[5]

        val badgeAt = badgeRow.firstOrNull()?.measure(loose)
        val alone = nameText.width() + (badgeAt?.let { it.width + gap } ?: 0)
        val whole = alone + if (effortText.isEmpty()) 0 else effortText.width() + gap
        val nearest = upstreamText.ifEmpty { sourceText }
        val cutSource = minOf(least, sourceText.width())
        val tail = tailText.width()
        val besideWhole = room - whole - gap
        val besideAlone = room - alone - gap

        val lead: List<Placeable>
        val withEffort: Boolean
        when {
            nearest.isEmpty() -> {
                lead = emptyList()
                withEffort = whole <= room
            }
            sourceText.isNotEmpty() && cutSource + tail <= besideWhole -> {
                lead = listOfNotNull(sourceText.cutTo(besideWhole - tail), tailText.cutTo(tail))
                withEffort = true
            }
            upstreamText.isNotEmpty() && upstreamText.width() <= besideWhole -> {
                lead = listOfNotNull(upstreamText.cutTo(besideWhole))
                withEffort = true
            }
            minOf(least, nearest.width()) <= besideAlone -> {
                lead = listOfNotNull(nearest.cutTo(besideAlone))
                withEffort = false
            }
            else -> {
                lead = emptyList()
                withEffort = whole <= room
            }
        }
        val effortAt = if (withEffort) effortText.cutTo(room) else null
        val leadWidth = lead.sumOf { it.width }
        val start = if (lead.isEmpty()) 0 else leadWidth + gap
        val after = listOfNotNull(badgeAt, effortAt)
        val model = nameText.cutTo(room - start - after.sumOf { it.width + gap })
        val placed = lead + listOfNotNull(model) + after
        val height = constraints.constrainHeight(placed.maxOf { it.height })
        layout(constraints.constrainWidth(start + (model?.width ?: 0) + after.sumOf { it.width + gap }), height) {
            var x = 0
            fun place(one: Placeable) {
                one.placeRelative(x, (height - one.height) / 2)
                x += one.width
            }
            lead.forEach(::place)
            x = start
            model?.let(::place)
            for (one in after) {
                x += gap
                place(one)
            }
        }
    }
}
