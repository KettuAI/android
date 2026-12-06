package sh.kettu.android.ui.common

import android.os.Build
import android.view.RoundedCorner
import android.view.View
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Snapshot of bottom display rounded-corner safe clearance (in dp).
 * - [bottomPadding]: residual bottom clearance when combined with IME lift (`max(effectiveBottom, imeBottom)`).
 * - [bottomRowHorizontalPadding]: horizontal inset for bottom-most content rows near curved display corners.
 */
data class BottomCornerSafeMetrics(
    val bottomPadding: Dp,
    val bottomRowHorizontalPadding: Dp,
    val imeVisible: Boolean,
)

/**
 * Computes the minimum bottom corner floor (in dp) required to clear curved display corners when
 * the system navigation bar / gesture bar is hidden.
 */
internal fun computeCornerBottomFloorDp(
    bottomCornerRadiusDp: Float,
    minBottomWhenNoNavBarDp: Float = 14f,
): Float {
    val radius = bottomCornerRadiusDp.coerceAtLeast(0f)
    return if (radius > 0f) {
        (radius * 0.36f).coerceIn(minBottomWhenNoNavBarDp, 24f)
    } else {
        minBottomWhenNoNavBarDp
    }
}

/**
 * Pure geometric calculation of bottom rounded-corner clearance (unit-tested on JVM):
 * - When the system navigation bar already clears the display corners, uses [navBottomDp] without
 *   double padding.
 * - When the gesture bar is hidden (`navBottomDp == 0`) on curved displays, computes bottom and
 *   horizontal corner clearance from the physical corner radius.
 * - During IME slide transitions, `imeBottomDp + bottomPadding` remains continuously equal to
 *   `max(effectiveBottom, imeBottomDp)` with zero jump.
 */
internal fun computeBottomCornerSafeInsets(
    navBottomDp: Float,
    imeBottomDp: Float,
    bottomCornerRadiusDp: Float,
    minBottomWhenNoNavBarDp: Float = 14f,
    baseHorizontalDp: Float = 18f,
): BottomCornerSafeMetrics {
    val radius = bottomCornerRadiusDp.coerceAtLeast(0f)
    val cornerBottomPad = computeCornerBottomFloorDp(
        bottomCornerRadiusDp = radius,
        minBottomWhenNoNavBarDp = minBottomWhenNoNavBarDp,
    )
    val effectiveBottom = max(navBottomDp, cornerBottomPad)
    val ime = imeBottomDp.coerceAtLeast(0f)
    val residualBottom = (effectiveBottom - ime).coerceAtLeast(0f)
    val totalLift = max(effectiveBottom, ime)

    // Horizontal inward cut of a circular display corner at height y = totalLift + 6dp from bottom.
    val horizontalCut = if (radius > 0f) {
        val yFromBottom = totalLift + 6f
        if (yFromBottom < radius) {
            val dy = radius - yFromBottom
            val cut = radius - sqrt((radius * radius - dy * dy).coerceAtLeast(0f))
            ceil(cut + 8f)
        } else {
            0f
        }
    } else {
        0f
    }
    val effectiveHorizontal = max(baseHorizontalDp, horizontalCut)

    return BottomCornerSafeMetrics(
        bottomPadding = residualBottom.dp,
        bottomRowHorizontalPadding = effectiveHorizontal.dp,
        imeVisible = ime > 0.5f,
    )
}

private fun readBottomCornerRadiusPx(view: View): Int {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return 0
    val insets = view.rootWindowInsets ?: return 0
    val left = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius ?: 0
    val right = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius ?: 0
    return max(left, right)
}

/**
 * Observes the physical bottom display corner radius in pixels (Android 12+, `0` on older APIs).
 * Refreshes on window attach, layout changes, and configuration changes (rotation / foldables)
 * without touching IME insets.
 */
@Composable
private fun rememberBottomCornerRadiusPx(): Int {
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    var cornerRadiusPx by remember(view) { mutableIntStateOf(readBottomCornerRadiusPx(view)) }
    DisposableEffect(view, configuration) {
        fun refresh() {
            val latest = readBottomCornerRadiusPx(view)
            if (latest != cornerRadiusPx) cornerRadiusPx = latest
        }
        refresh()
        val attachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = refresh()
            override fun onViewDetachedFromWindow(v: View) = Unit
        }
        val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> refresh() }
        view.addOnAttachStateChangeListener(attachListener)
        view.addOnLayoutChangeListener(layoutListener)
        onDispose {
            view.removeOnAttachStateChangeListener(attachListener)
            view.removeOnLayoutChangeListener(layoutListener)
        }
    }
    return cornerRadiusPx
}

@Composable
private fun rememberCornerBottomFloorDp(minBottomWhenNoNavBar: Dp): Dp {
    val density = LocalDensity.current
    val cornerRadiusPx = rememberBottomCornerRadiusPx()
    return remember(cornerRadiusPx, minBottomWhenNoNavBar, density) {
        val radiusDp = with(density) { cornerRadiusPx.toDp().value }
        computeCornerBottomFloorDp(
            bottomCornerRadiusDp = radiusDp,
            minBottomWhenNoNavBarDp = minBottomWhenNoNavBar.value,
        ).dp
    }
}

/**
 * Tracks whether the soft keyboard (IME) is currently visible (`bottom > 0`).
 * Backed by [derivedStateOf] so high-refresh IME slide animations trigger at most one boolean
 * recomposition when the keyboard starts opening and one when it finishes closing.
 */
@Composable
fun rememberImeVisibleState(): State<Boolean> {
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    return remember(ime, density) {
        derivedStateOf { ime.getBottom(density) > 0 }
    }
}

/**
 * Computes horizontal clearance for a bottom-most content row (such as the composer footer)
 * sitting near curved display corners when the soft keyboard is closed.
 * Never reads per-frame IME height in composition.
 */
@Composable
fun rememberBottomRowHorizontalPadding(
    minBottomWhenNoNavBar: Dp = 14.dp,
    baseHorizontal: Dp = 18.dp,
    imeVisible: Boolean = false,
): Dp {
    if (imeVisible) return baseHorizontal
    val density = LocalDensity.current
    val cornerRadiusPx = rememberBottomCornerRadiusPx()
    val navBottomPx = WindowInsets.navigationBars.getBottom(density)
    return remember(navBottomPx, cornerRadiusPx, minBottomWhenNoNavBar, baseHorizontal, density) {
        with(density) {
            computeBottomCornerSafeInsets(
                navBottomDp = navBottomPx.toDp().value,
                imeBottomDp = 0f,
                bottomCornerRadiusDp = cornerRadiusPx.toDp().value,
                minBottomWhenNoNavBarDp = minBottomWhenNoNavBar.value,
                baseHorizontalDp = baseHorizontal.value,
            ).bottomRowHorizontalPadding
        }
    }
}

/**
 * Reads bottom rounded-corner safe metrics without subscribing composition to per-frame IME
 * animations. Prefer [bottomSafeInsetPadding], [bottomSafeWithImePadding], [rememberImeVisibleState],
 * and [rememberBottomRowHorizontalPadding] for layout-phase inset handling.
 */
@Composable
fun rememberBottomCornerMetrics(
    minBottomWhenNoNavBar: Dp = 14.dp,
    baseHorizontal: Dp = 18.dp,
): BottomCornerSafeMetrics {
    val density = LocalDensity.current
    val cornerRadiusPx = rememberBottomCornerRadiusPx()
    val navBottomPx = WindowInsets.navigationBars.getBottom(density)
    val imeVisible by rememberImeVisibleState()
    return remember(navBottomPx, imeVisible, cornerRadiusPx, minBottomWhenNoNavBar, baseHorizontal, density) {
        with(density) {
            val closed = computeBottomCornerSafeInsets(
                navBottomDp = navBottomPx.toDp().value,
                imeBottomDp = 0f,
                bottomCornerRadiusDp = cornerRadiusPx.toDp().value,
                minBottomWhenNoNavBarDp = minBottomWhenNoNavBar.value,
                baseHorizontalDp = baseHorizontal.value,
            )
            if (imeVisible) {
                BottomCornerSafeMetrics(
                    bottomPadding = 0.dp,
                    bottomRowHorizontalPadding = baseHorizontal,
                    imeVisible = true,
                )
            } else {
                closed
            }
        }
    }
}

/**
 * Returns the bottom safe clearance (in dp) when the soft keyboard is closed
 * (`max(navigationBarsBottom, cornerFloor)`), without reading per-frame IME height.
 * Useful for computing `LazyColumn` bottom `contentPadding` beneath a floating glass tray.
 */
@Composable
fun rememberClosedBottomSafeClearanceDp(minBottomWhenNoNavBar: Dp = 14.dp): Dp {
    val density = LocalDensity.current
    val cornerFloorDp = rememberCornerBottomFloorDp(minBottomWhenNoNavBar)
    val navBottomPx = WindowInsets.navigationBars.getBottom(density)
    return remember(navBottomPx, cornerFloorDp, density) {
        val navBottomDp = with(density) { navBottomPx.toDp() }
        if (navBottomDp > cornerFloorDp) navBottomDp else cornerFloorDp
    }
}

/**
 * Bottom safe clearance for chrome that does NOT rise with the keyboard (such as floating tab bars,
 * bottom CTAs, and request bars).
 * Never reads [WindowInsets.ime], and resolves `max(navigationBarsBottom, cornerFloor)` purely in
 * the layout phase so IME animations cause zero recompositions.
 */
@Composable
fun Modifier.bottomSafeInsetPadding(minBottomWhenNoNavBar: Dp = 14.dp): Modifier {
    val cornerFloorDp = rememberCornerBottomFloorDp(minBottomWhenNoNavBar)
    val navBottom = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
    val insets = remember(navBottom, cornerFloorDp) {
        navBottom.union(WindowInsets(bottom = cornerFloorDp))
    }
    return this.windowInsetsPadding(insets)
}

/**
 * Bottom safe clearance with smooth soft-keyboard lift (such as composer trays, request docks,
 * new-session screens, task screens, and folder browsers).
 * Resolves `max(imeBottom, navigationBarsBottom, cornerFloor)` purely in the layout phase via
 * [WindowInsets.union] + [windowInsetsPadding], causing zero recompositions during 120Hz IME
 * open/close animations.
 */
@Composable
fun Modifier.bottomSafeWithImePadding(minBottomWhenNoNavBar: Dp = 14.dp): Modifier {
    val cornerFloorDp = rememberCornerBottomFloorDp(minBottomWhenNoNavBar)
    val imeBottom = WindowInsets.ime.only(WindowInsetsSides.Bottom)
    val navBottom = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
    val insets = remember(imeBottom, navBottom, cornerFloorDp) {
        imeBottom.union(navBottom).union(WindowInsets(bottom = cornerFloorDp))
    }
    return this.windowInsetsPadding(insets)
}

/**
 * Residual bottom safe inset (`max(navBottom, cornerFloor) - imeBottom`, clamped at 0) for chrome
 * inside a backdrop whose outer container already applies `Modifier.imePadding()`.
 *
 * This lets the backdrop paint seamlessly all the way to the display bottom edge when the keyboard
 * is closed (preventing scrolled content from peeking beneath rounded floating trays) while
 * keeping total lift equal to `max(imeBottom, navBottom, cornerFloor)` at every IME animation frame.
 */
@Composable
fun Modifier.bottomSafeResidualPadding(minBottomWhenNoNavBar: Dp = 14.dp): Modifier {
    val cornerFloorDp = rememberCornerBottomFloorDp(minBottomWhenNoNavBar)
    val imeBottom = WindowInsets.ime.only(WindowInsetsSides.Bottom)
    val navBottom = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
    val insets = remember(imeBottom, navBottom, cornerFloorDp) {
        navBottom.union(WindowInsets(bottom = cornerFloorDp)).exclude(imeBottom)
    }
    return this.windowInsetsPadding(insets)
}
