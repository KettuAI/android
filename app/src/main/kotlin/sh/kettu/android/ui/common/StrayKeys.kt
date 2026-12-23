package sh.kettu.android.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent

/**
 * Takes the keys typed while nothing in the window has the cursor. Without it the first key moves
 * the focus to the first button of the window, and the next Space or Enter presses that button. Tab
 * and the arrows still go on from here to the buttons, and shortcuts are read before this.
 */
@Composable
fun Modifier.takesStrayKeys(): Modifier {
    val here = remember { booleanArrayOf(false) }
    return onFocusChanged { here[0] = it.isFocused }
        // Enter would go on to the first button too, for the key after it to press.
        .onKeyEvent { here[0] && (it.key == Key.Enter || it.key == Key.NumPadEnter) }
        .focusTarget()
}
