package sh.kettu.android.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import sh.kettu.android.app.ListedModel
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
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
 * A model in one line, its origin muted before its name. The origin gets only the room the name leaves, and
 * none when that is little; a screen reader reads both all the same.
 */
@Composable
internal fun ModelWithOrigin(
    origin: String?,
    name: String,
    nameStyle: TextStyle,
    originStyle: TextStyle,
    originColor: Color,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    Layout(
        content = {
            Text(text = name, style = nameStyle, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!origin.isNullOrBlank()) {
                Text(
                    text = origin,
                    style = originStyle,
                    color = originColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        modifier = modifier.clearAndSetSemantics { text = AnnotatedString(modelWords(origin, name)) },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val model = measurables.first().measure(loose)
        val gap = 5.dp.roundToPx()
        val room = if (loose.hasBoundedWidth) loose.maxWidth - model.width - gap else Constraints.Infinity
        val before = measurables.getOrNull(1)?.takeIf { room >= 28.dp.roundToPx() }?.measure(loose.copy(maxWidth = room))
        val start = before?.let { it.width + gap } ?: 0
        val height = maxOf(model.height, before?.height ?: 0)
        layout(start + model.width, height) {
            before?.placeRelative(0, (height - before.height) / 2)
            model.placeRelative(start, (height - model.height) / 2)
        }
    }
}
