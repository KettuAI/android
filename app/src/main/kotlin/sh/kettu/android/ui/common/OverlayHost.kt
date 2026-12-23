package sh.kettu.android.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

// Drawers and small menus are drawn in the app's own tree, over everything else in the window and
// under the lock cover. A window of their own could not blur what is behind them, would open a
// frame late, and would not follow a back gesture with the page.

/** What stands over the window's pages right now, bottom first. */
class KettuOverlays {
    internal val entries = mutableStateListOf<OverlayEntry>()
    internal var origin by mutableStateOf(Offset.Zero)

    /** Everything under the top overlay, for its glass. */
    internal val haze = HazeState()

    val isOpen: Boolean get() = entries.isNotEmpty()
}

internal class OverlayEntry {
    var locals by mutableStateOf<CompositionLocalContext?>(null)
    var content by mutableStateOf<@Composable () -> Unit>({})
}

val LocalKettuOverlays = staticCompositionLocalOf<KettuOverlays?> { null }

/** How deep in the stack this overlay stands, 0 for the pages themselves. */
internal val LocalOverlayDepth = compositionLocalOf { 0 }

/** Whether a list stands beside the page, where drawers open as cards at their control. */
val LocalSplitLayout = staticCompositionLocalOf { false }

/** Holds [content] and draws the drawers and menus opened inside it over it. Once, at the root. */
@Composable
fun KettuOverlayHost(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val overlays = remember { KettuOverlays() }
    val open = overlays.isOpen
    Box(modifier.fillMaxSize().onGloballyPositioned { overlays.origin = it.positionInRoot() }) {
        Box(
            Modifier
                .fillMaxSize()
                .then(
                    if (open) {
                        Modifier.hazeSource(overlays.haze, zIndex = 0f).clearAndSetSemantics { }
                    } else {
                        Modifier
                    },
                ),
        ) {
            CompositionLocalProvider(LocalKettuOverlays provides overlays, content = content)
        }
        overlays.entries.forEachIndexed { index, entry ->
            key(entry) {
                val locals = entry.locals
                if (locals != null) {
                    val covered = index < overlays.entries.lastIndex
                    Box(Modifier.fillMaxSize().then(if (covered) Modifier.clearAndSetSemantics { } else Modifier)) {
                        CompositionLocalProvider(locals) {
                            CompositionLocalProvider(LocalOverlayDepth provides index + 1) { entry.content() }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Draws [content] over the window's pages while this is in the tree. The host is told of every
 * change here: a composable lambda alone does not reliably wake a reader elsewhere in the tree, and
 * a drawer then missed that it was closed.
 */
@NonSkippableComposable
@Composable
internal fun OverlayPortal(content: @Composable () -> Unit) {
    val overlays = LocalKettuOverlays.current ?: return
    val entry = remember { OverlayEntry() }
    val locals = currentCompositionLocalContext
    SideEffect {
        entry.locals = locals
        entry.content = { content() }
    }
    DisposableEffect(overlays) {
        overlays.entries += entry
        onDispose { overlays.entries -= entry }
    }
}

/**
 * A soft shadow [y] below the shape, only outside it so glass does not show it through. The
 * system's own shadows take no blur or offset. Not drawn before Android 9.
 */
fun Modifier.softShadow(shape: Shape, color: Color, radius: Dp, y: Dp = 0.dp): Modifier = drawWithCache {
    val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
    val paint = Paint().asFrameworkPaint().apply {
        isAntiAlias = true
        this.color = Color.Black.toArgb()
        setShadowLayer((radius.toPx() * 0.87f).coerceAtLeast(0.1f), 0f, y.toPx(), color.toArgb())
    }
    onDrawBehind {
        if (android.os.Build.VERSION.SDK_INT >= 28 && color.alpha > 0f) {
            clipPath(path, ClipOp.Difference) {
                drawIntoCanvas { it.nativeCanvas.drawPath(path.asAndroidPath(), paint) }
            }
        }
    }
}
