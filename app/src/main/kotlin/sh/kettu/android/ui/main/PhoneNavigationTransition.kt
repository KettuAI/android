package sh.kettu.android.ui.main

import androidx.activity.BackEventCompat
import kotlin.math.abs
import kotlin.math.roundToInt
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.AppSection

/**
 * Identity of a single layer rendered in [PhoneMainShell]'s 2-layer navigation stack.
 * Stable [stateKey] values let Compose `key(...)` and `SaveableStateHolder` preserve composition
 * and scroll state across push, pop, and predictive-back handoffs without re-mounting screens.
 */
internal sealed interface PhoneNavEntry {
    val stateKey: String

    /**
     * All primary tabs share a single stable [stateKey] (`"tab_root"`) so switching sections in
     * [PhoneFloatingBottomBar] never destroys and remounts [PhoneTabRootContent], its Haze blur
     * surface, its top bar, or the sliding bottom dock indicator. Per-tab scroll and UI state stay
     * isolated inside `PhoneTabRootContent` under `"tab_content:<section>"`.
     */
    data class TabRoot(val section: AppSection) : PhoneNavEntry {
        override val stateKey: String = TAB_ROOT_STATE_KEY
    }

    data class Route(
        val section: AppSection,
        val depth: Int,
        val route: AppRoute,
    ) : PhoneNavEntry {
        override val stateKey: String = "route:${section.name}:$depth:$route"
    }
}

internal const val TAB_ROOT_STATE_KEY = "tab_root"
internal const val TAB_DOCK_OVERSCROLL_DAMPING = 0.18f
internal const val TAB_DOCK_MAX_STRETCH_X = 0.07f
internal const val TAB_DOCK_MAX_LIFT_Y = 0.05f

/**
 * Maps a horizontal touch X offset inside the 4-tab dock track to a continuous fractional slot
 * index in `0f..(tabCount - 1)` with gentle rubber-band damping beyond either end.
 */
internal fun tabSlotPositionFromOffset(
    offsetPx: Float,
    slotWidthPx: Float,
    tabCount: Int,
): Float {
    if (tabCount <= 1 || slotWidthPx <= 0f) return 0f
    val maxIndex = (tabCount - 1).toFloat()
    val raw = (offsetPx / slotWidthPx) - 0.5f
    return when {
        raw < 0f -> raw * TAB_DOCK_OVERSCROLL_DAMPING
        raw > maxIndex -> maxIndex + (raw - maxIndex) * TAB_DOCK_OVERSCROLL_DAMPING
        else -> raw
    }
}

/** Rounds a fractional tab slot position to the nearest valid tab index. */
internal fun nearestTabIndex(slotPosition: Float, tabCount: Int): Int {
    if (tabCount <= 1) return 0
    return slotPosition.roundToInt().coerceIn(0, tabCount - 1)
}

/**
 * Computes subtle horizontal stretch and vertical lift for the Liquid Glass sliding tab pill while
 * it travels between tabs or tracks a live finger scrub.
 */
internal fun computeTabPillLiquidScale(
    currentPosition: Float,
    targetIndex: Int,
    isDragging: Boolean,
): Pair<Float, Float> {
    val travel = (abs(targetIndex - currentPosition) + if (isDragging) 0.45f else 0f).coerceIn(0f, 1f)
    return (1f + TAB_DOCK_MAX_STRETCH_X * travel) to (1f + TAB_DOCK_MAX_LIFT_Y * travel)
}

/** Resolves the top entry for [stack] in [section] (`TabRoot` when the stack is empty). */
internal fun phoneTopNavEntry(section: AppSection, stack: List<AppRoute>): PhoneNavEntry =
    if (stack.isEmpty()) {
        PhoneNavEntry.TabRoot(section)
    } else {
        PhoneNavEntry.Route(section = section, depth = stack.lastIndex, route = stack.last())
    }

/** Resolves the entry immediately beneath the top of a non-empty [stack]. */
internal fun phonePreviousNavEntry(section: AppSection, stack: List<AppRoute>): PhoneNavEntry =
    if (stack.size <= 1) {
        PhoneNavEntry.TabRoot(section)
    } else {
        PhoneNavEntry.Route(
            section = section,
            depth = stack.lastIndex - 1,
            route = stack[stack.lastIndex - 1],
        )
    }

/**
 * Pure frame-level transform outputs for the 2-layer phone navigation stack.
 * Consumed directly inside `graphicsLayer` so push, pop, and 120Hz predictive-back frames cause
 * zero recompositions.
 */
internal data class PhoneTransitionVisuals(
    val underlayOffsetFraction: Float,
    val underlayScrimAlpha: Float,
    val overlayOffsetFraction: Float,
    val overlayOffsetDp: Float,
    val overlayScale: Float,
    val overlayCornerDp: Float,
    val overlayAlpha: Float,
    val overlayShadowDp: Float,
    val edgeShadowAlpha: Float,
)

internal const val PUSH_POP_PARALLAX_FRACTION = 0.16f
internal const val PREDICTIVE_LEFT_MAX_SLIDE_FRACTION = 0.55f
internal const val NAV_UNDERLAY_MAX_SCRIM_ALPHA_LIGHT = 0.06f
internal const val NAV_UNDERLAY_MAX_SCRIM_ALPHA_DARK = 0.22f
internal const val NAV_EDGE_SHADOW_MAX_ALPHA_LIGHT = 0.08f
internal const val NAV_EDGE_SHADOW_MAX_ALPHA_DARK = 0.24f

/**
 * Computes full-bleed horizontal push/pop parallax transforms for [progress] in `0f..1f`:
 * - `0f`: overlay off-screen right (`+100%`), underlay at rest (`0%`, scrim `0`).
 * - `1f`: overlay settled (`0%`), underlay shifted `-16%` with subtle theme-tuned scrim.
 */
internal fun computePushPopVisuals(
    progress: Float,
    isDark: Boolean,
): PhoneTransitionVisuals {
    val p = progress.coerceIn(0f, 1f)
    val maxScrim = if (isDark) NAV_UNDERLAY_MAX_SCRIM_ALPHA_DARK else NAV_UNDERLAY_MAX_SCRIM_ALPHA_LIGHT
    val maxEdgeShadow = if (isDark) NAV_EDGE_SHADOW_MAX_ALPHA_DARK else NAV_EDGE_SHADOW_MAX_ALPHA_LIGHT
    // Fade the left-edge drop shadow smoothly to zero at both endpoints so settled screens cast none.
    val edgeVisibility = (4f * p * (1f - p)).coerceIn(0f, 1f)
    return PhoneTransitionVisuals(
        underlayOffsetFraction = -PUSH_POP_PARALLAX_FRACTION * p,
        underlayScrimAlpha = maxScrim * p,
        overlayOffsetFraction = 1f - p,
        overlayOffsetDp = 0f,
        overlayScale = 1f,
        overlayCornerDp = 0f,
        overlayAlpha = 1f,
        overlayShadowDp = 0f,
        edgeShadowAlpha = maxEdgeShadow * edgeVisibility,
    )
}

/**
 * Returns whether the 2-layer predictive-back drag stack should mount beneath the top screen.
 * Right-edge drags keep the active screen full-bleed so system edge-arrow affordances never fight
 * counter-directional card motion; releasing still runs a crisp rightward full-bleed Pop.
 */
internal fun shouldShowPredictiveBackLayer(
    progress: Float,
    swipeEdge: Int,
): Boolean = swipeEdge != BackEventCompat.EDGE_RIGHT && progress > 0.001f

/**
 * Computes full-bleed horizontal predictive-back transforms while the user drags with [progress]
 * in `0f..1f`:
 * - Left-edge drags slide the full-bleed overlay smoothly rightward up to 55% of the screen width
 *   using the exact same curve as [computePushPopVisuals] for C1 handoff continuity on commit.
 * - Right-edge drags stay settled at `progress = 1f` with no shrinking card or corner clipping.
 */
internal fun computePredictiveBackVisuals(
    progress: Float,
    swipeEdge: Int,
    isDark: Boolean,
): PhoneTransitionVisuals {
    if (swipeEdge == BackEventCompat.EDGE_RIGHT) {
        return computePushPopVisuals(progress = 1f, isDark = isDark)
    }
    val pushProgress = 1f - (progress.coerceIn(0f, 1f) * PREDICTIVE_LEFT_MAX_SLIDE_FRACTION)
    return computePushPopVisuals(progress = pushProgress, isDark = isDark)
}

/**
 * Maps a committed predictive-back gesture ([commitProgress], [swipeEdge]) into the exact
 * starting `progress` (`0f..1f`) for the unified full-bleed [computePushPopVisuals] Pop animation.
 */
internal fun predictiveCommitStartProgress(
    commitProgress: Float,
    swipeEdge: Int,
): Float {
    if (swipeEdge == BackEventCompat.EDGE_RIGHT) return 1f
    return (1f - commitProgress.coerceIn(0f, 1f) * PREDICTIVE_LEFT_MAX_SLIDE_FRACTION).coerceIn(0f, 1f)
}
