package sh.kettu.android.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.theme.tabular
import sh.kettu.android.ui.home.listText

/** A section's gray title, with what goes at its end. */
@Composable
fun SectionTitle(title: String, modifier: Modifier = Modifier, top: Dp = 22.dp, trail: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = top, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            Modifier.weight(1f).padding(vertical = 1.25.dp).semantics { heading() },
            style = KettuType.section,
            color = Palette.colors.ink3,
        )
        trail()
    }
}

/** The blue words at the end of a [SectionTitle] that do something. */
@Composable
fun SectionAction(text: String, onClick: () -> Unit) {
    Text(
        text,
        Modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick)
            .padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
        style = listText(13.5f, FontWeight.Medium),
        color = Palette.colors.primaryInk,
        maxLines = 1,
    )
}

/** A two-line row: a round mark, the title with the time at its end, then what goes under it. */
@Composable
fun ListRow(
    title: AnnotatedString,
    modifier: Modifier = Modifier,
    time: String? = null,
    onClick: () -> Unit,
    lead: @Composable () -> Unit,
    under: @Composable () -> Unit = {},
) {
    val colors = Palette.colors
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    Row(
        modifier
            .fillMaxWidth()
            .then(if (pressed) Modifier.background(colors.hover) else Modifier)
            .clickable(press, null, role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 44.dp)
            .padding(horizontal = 20.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.padding(top = 2.dp)) { lead() }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                Modifier.padding(vertical = 1.5.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    title,
                    Modifier.weight(1f).alignByBaseline(),
                    style = KettuType.body.copy(fontWeight = FontWeight.Medium),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (time != null) {
                    Text(
                        time,
                        Modifier.alignByBaseline(),
                        style = KettuType.facts.tabular,
                        color = colors.ink3,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            under()
        }
    }
}

/** A row's mark on its white disc with the card's ring. */
@Composable
fun Bubble(size: Dp = 30.dp, content: @Composable () -> Unit) {
    Box(Modifier.size(size).kettuRaised(KettuRaise.Card, CircleShape), Alignment.Center) { content() }
}

/** A filter: gray, or the ink fill while it is the one chosen. */
@Composable
fun FilterChip(title: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = Palette.colors
    Box(
        modifier
            .clip(CircleShape)
            .background(if (on) colors.inkFill else colors.subtle)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { selected = on }
            .defaultMinSize(minHeight = 32.dp)
            .padding(horizontal = 12.dp),
        Alignment.Center,
    ) {
        Text(
            title,
            style = listText(14f, FontWeight.Medium).tabular,
            color = if (on) colors.onFill else colors.ink2,
            maxLines = 1,
        )
    }
}

/** A search field on the sunk gray, with a cross that clears it once something is typed. */
@Composable
fun SearchField(
    text: String,
    onText: (String) -> Unit,
    prompt: String,
    modifier: Modifier = Modifier,
    field: Modifier = Modifier,
    onSearch: () -> Unit = {},
) {
    val colors = Palette.colors
    Row(
        modifier
            .background(colors.subtle, RoundedCornerShape(Palette.radii.control.dp))
            .defaultMinSize(minHeight = 38.dp)
            .padding(horizontal = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KettuIconView(KettuIcon.Search, size = 17.dp, tint = colors.ink3)
        BasicTextField(
            value = text,
            onValueChange = onText,
            modifier = field.weight(1f).semantics { contentDescription = prompt },
            textStyle = KettuType.body.copy(color = colors.ink),
            singleLine = true,
            cursorBrush = SolidColor(colors.control),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Search,
            ),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) Text(prompt, style = KettuType.body, color = colors.faint, maxLines = 1)
                    inner()
                }
            },
        )
        if (text.isNotEmpty()) {
            val clear = KettuStrings.t("Clear")
            Box(
                Modifier
                    .size(width = 28.dp, height = 38.dp)
                    .clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { onText("") }
                    .semantics { contentDescription = clear },
                Alignment.CenterEnd,
            ) { KettuIconView(KettuIcon.XCircle, size = 16.dp, tint = colors.faint) }
        }
    }
}
