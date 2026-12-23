package sh.kettu.android.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import sh.kettu.android.app.KettuStrings

/**
 * The cross in a field that clears it. It goes away with the text, so when a key pressed it, the
 * cursor goes to [field] first; otherwise the focus would land on whatever comes first in the window.
 */
@Composable
internal fun Modifier.clearsField(field: FocusRequester, onClear: () -> Unit): Modifier {
    val press = remember { MutableInteractionSource() }
    val focused = remember { booleanArrayOf(false) }
    val label = KettuStrings.t("Clear")
    return onFocusChanged { focused[0] = it.hasFocus }
        .clickable(press, null, role = Role.Button) {
            if (focused[0]) runCatching { field.requestFocus() }
            onClear()
        }
        .semantics { contentDescription = label }
}
