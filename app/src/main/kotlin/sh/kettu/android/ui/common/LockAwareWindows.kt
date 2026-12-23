package sh.kettu.android.ui.common

import android.graphics.PixelFormat
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheetDefaults
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.PopupProperties
import androidx.core.content.getSystemService
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.delay
import sh.kettu.android.system.AppLockCover
import sh.kettu.android.theme.Palette

// Sheets, dialogs and menus are windows of their own, above the cover drawn over the content, so
// the app uses these instead of Material's and Compose's: each is out of sight and out of reach
// while something covers Kettu, and is back with what was typed and the cursor once it is gone.
// They also apply Kettu's surface geometry, hairline borders, and drag handle by default.

/** What covers Kettu's screens right now. */
val LocalAppCover = compositionLocalOf { AppLockCover.CLEAR }

/** Whether the keyboard, with the words it suggests, was up when the cover came. */
internal class CoveredKeyboard {
    var wasUp = false

    /** What puts it away from each window that is open. */
    val windows = mutableSetOf<() -> Unit>()

    fun putAway() = windows.toList().forEach { it() }
}

internal val LocalCoveredKeyboard = compositionLocalOf { CoveredKeyboard() }

private val SheetTopShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
private val DialogCardShape = RoundedCornerShape(20.dp)
private val MenuPopoverShape = RoundedCornerShape(18.dp)

/**
 * Whether a window [wanted] now is there: one asked for under a cover waits until the cover is
 * gone, and one that was open before the cover stays, hidden by [HideWithCover].
 */
@Composable
internal fun rememberWindowOpen(wanted: Boolean = true): Boolean {
    val covered = LocalAppCover.current.hidesWindows
    var opened by remember(wanted) { mutableStateOf(!covered) }
    if (!covered && !opened) opened = true
    return wanted && opened
}

/**
 * Hides the window this is composed in while something covers Kettu. An invisible window is not in
 * the picture the app switcher takes, gets no touches, keys or keyboard, and keeps its focus; its
 * root view must not be `GONE`, which would clear that focus.
 */
@Composable
private fun HideWithCover() {
    val hidden = LocalAppCover.current.hidesWindows
    val view = LocalView.current
    SideEffect { view.rootView.visibility = if (hidden) View.INVISIBLE else View.VISIBLE }
    HideKeyboardWithCover()
}

/** Puts the keyboard of the window this is composed in away under a cover, and back up after it. */
@Composable
internal fun HideKeyboardWithCover() {
    val hidden = LocalAppCover.current.hidesWindows
    val view = LocalView.current
    val focused = LocalWindowInfo.current.isWindowFocused
    val covered = LocalCoveredKeyboard.current
    val keyboard = LocalSoftwareKeyboardController.current
    DisposableEffect(covered, view) {
        val putAway = {
            val up = ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == true
            // Only the window that is typed in may put it away.
            val away = view.context.getSystemService<InputMethodManager>()?.hideSoftInputFromWindow(view.windowToken, 0) == true
            if (up && away) covered.wasUp = true
        }
        covered.windows += putAway
        onDispose { covered.windows -= putAway }
    }
    SideEffect {
        if (hidden) {
            covered.putAway()
        } else if (focused && covered.wasUp) {
            covered.wasUp = false
            keyboard?.show()
        }
    }
}

/**
 * Has the system note that the keyboard belongs to Kettu's main window now, so it puts both away
 * together when Kettu is left.
 *
 * When the keyboard comes to this window straight from another one, such as the system's own that
 * asks for the PIN, the system still has that one down as the last typed in, and takes leaving Kettu
 * for a change of window. It looks again when a window is added, so an empty one is added and taken
 * away once the keyboard has settled here.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettleKeyboardOwner() {
    val view = LocalView.current
    if (!LocalWindowInfo.current.isWindowFocused || !WindowInsets.isImeVisible) return
    LaunchedEffect(view) {
        // The keyboard says whom it types into a moment after it came, later on a busy phone.
        for (wait in KEYBOARD_SETTLES_MS) {
            delay(wait)
            view.addAndRemoveWindow()
        }
    }
}

private val KEYBOARD_SETTLES_MS = longArrayOf(300, 700, 2000)

private fun View.addAndRemoveWindow() {
    val windows = context.getSystemService<WindowManager>() ?: return
    val empty = View(context)
    val params = WindowManager.LayoutParams(
        1,
        1,
        WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        PixelFormat.TRANSPARENT,
    ).apply { token = windowToken ?: return }
    // The window may be going away just now.
    runCatching {
        windows.addView(empty, params)
        windows.removeViewImmediate(empty)
    }
}

/** Slim `36×4dp` rounded grabber pill used at the top of Kettu bottom sheets. */
@Composable
fun KettuSheetDragHandle(modifier: Modifier = Modifier) {
    val colors = Palette.colors
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 36.dp, height = 4.dp)
                .clip(CircleShape)
                .background(colors.lineStrong),
        )
    }
}

/**
 * Computes the top breathing clearance (in dp) applied to every [ModalBottomSheet] so tall sheets
 * stop comfortably below the status bar and display cutout rather than colliding with system icons.
 */
internal fun computeSheetTopClearanceDp(statusAndCutoutTopDp: Float): Float =
    statusAndCutoutTopDp.coerceAtLeast(24f) + 24f

/** Kettu-styled [androidx.compose.material3.ModalBottomSheet], hidden while something covers Kettu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    sheetMaxWidth: Dp = BottomSheetDefaults.SheetMaxWidth,
    shape: Shape = SheetTopShape,
    containerColor: Color = Palette.colors.card,
    contentColor: Color = Palette.colors.ink,
    tonalElevation: Dp = 0.dp,
    scrimColor: Color = Palette.colors.scrim,
    dragHandle: @Composable (() -> Unit)? = { KettuSheetDragHandle() },
    contentWindowInsets: @Composable () -> WindowInsets = { BottomSheetDefaults.windowInsets },
    properties: ModalBottomSheetProperties = ModalBottomSheetDefaults.properties,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!rememberWindowOpen()) return
    val statusAndCutoutTop = WindowInsets.statusBars
        .union(WindowInsets.displayCutout)
        .asPaddingValues()
        .calculateTopPadding()
    val topClearance = computeSheetTopClearanceDp(statusAndCutoutTop.value).dp
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = Modifier.padding(top = topClearance).then(modifier).takesStrayKeys(),
        sheetState = sheetState,
        sheetMaxWidth = sheetMaxWidth,
        shape = shape,
        containerColor = containerColor,
        contentColor = contentColor,
        tonalElevation = tonalElevation,
        scrimColor = scrimColor,
        dragHandle = dragHandle,
        contentWindowInsets = contentWindowInsets,
        properties = properties,
    ) {
        HideWithCover()
        content()
    }
}

/** Kettu-styled [androidx.compose.material3.AlertDialog], hidden while something covers Kettu. */
@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    shape: Shape = DialogCardShape,
    containerColor: Color = Palette.colors.card,
    iconContentColor: Color = Palette.colors.ink2,
    titleContentColor: Color = Palette.colors.ink,
    textContentColor: Color = Palette.colors.ink2,
    tonalElevation: Dp = 0.dp,
    properties: DialogProperties = DialogProperties(),
) {
    if (!rememberWindowOpen()) return
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            HideWithCover()
            confirmButton()
        },
        modifier = modifier.takesStrayKeys(),
        dismissButton = dismissButton,
        icon = icon,
        title = title,
        text = text,
        shape = shape,
        containerColor = containerColor,
        iconContentColor = iconContentColor,
        titleContentColor = titleContentColor,
        textContentColor = textContentColor,
        tonalElevation = tonalElevation,
        properties = properties,
    )
}

/** Compose's [androidx.compose.ui.window.Dialog], hidden while something covers Kettu. */
@Composable
fun Dialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit,
) {
    if (!rememberWindowOpen()) return
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        HideWithCover()
        Box(modifier = Modifier.takesStrayKeys(), propagateMinConstraints = true) { content() }
    }
}

/** Compose's [androidx.compose.ui.window.Popup], hidden while something covers Kettu. */
@Composable
fun Popup(
    alignment: Alignment = Alignment.TopStart,
    offset: IntOffset = IntOffset.Zero,
    onDismissRequest: (() -> Unit)? = null,
    properties: PopupProperties = PopupProperties(),
    content: @Composable () -> Unit,
) {
    if (!rememberWindowOpen()) return
    androidx.compose.ui.window.Popup(
        alignment = alignment,
        offset = offset,
        onDismissRequest = onDismissRequest,
        properties = properties,
    ) {
        HideWithCover()
        content()
    }
}

/** Material's [androidx.compose.material3.DatePickerDialog], hidden while something covers Kettu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!rememberWindowOpen()) return
    androidx.compose.material3.DatePickerDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier.takesStrayKeys(),
        dismissButton = dismissButton,
    ) {
        HideWithCover()
        content()
    }
}

/** Kettu-styled [androidx.compose.material3.DropdownMenu], hidden while something covers Kettu. */
@Composable
fun DropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    scrollState: ScrollState = rememberScrollState(),
    properties: PopupProperties = PopupProperties(focusable = true),
    shape: Shape = MenuPopoverShape,
    containerColor: Color = Palette.colors.raised,
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 10.dp,
    border: BorderStroke? = BorderStroke(0.5.dp, Palette.colors.lineStrong),
    content: @Composable ColumnScope.() -> Unit,
) {
    androidx.compose.material3.DropdownMenu(
        expanded = rememberWindowOpen(expanded),
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        offset = offset,
        scrollState = scrollState,
        properties = properties,
        shape = shape,
        containerColor = containerColor,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        border = border,
    ) {
        HideWithCover()
        content()
    }
}
