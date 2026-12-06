package sh.kettu.android.ui.main

import androidx.activity.BackEventCompat
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.AppSection

/**
 * Identity of a single layer rendered in [PhoneMainShell]'s 2-layer navigation stack.
 * Stable [stateKey] values let Compose `key(...)` and `SaveableStateHolder` preserve composition
 * and scroll state across push, pop, and predictive-back handoffs without re-mounting screens.
 */
internal sealed interface PhoneNavEntry {
    val stateKey: String

    data class TabRoot(val section: AppSection) : PhoneNavEntry {
        override val stateKey: String = "tab:${section.name}"
    }

    data class Route(
        val section: AppSection,
        val depth: Int,
        val route: AppRoute,
    ) : PhoneNavEntry {
        override val stateKey: String = "route:${section.name}:$depth:$route"
    }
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

internal const val PUSH_POP_PARALLAX_FRACTION = 0.24f
internal const val PREDICTIVE_BACK_PARALLAX_FRACTION = 0.12f
internal const val NAV_UNDERLAY_MAX_SCRIM_ALPHA = 0.14f
internal const val PREDICTIVE_BACK_MAX_TRANSLATION_DP = 36f
internal const val PREDICTIVE_BACK_MIN_SCALE = 0.92f
internal const val PREDICTIVE_BACK_MAX_CORNER_DP = 28f

/**
 * Computes push/pop parallax transforms for progress [progress] in `0f..1f`:
 * - `0f`: overlay off-screen right (`+100%`), underlay at rest (`0%`, scrim `0`).
 * - `1f`: overlay settled (`0%`), underlay shifted `-24%` with `14%` dark scrim.
 */
internal fun computePushPopVisuals(
    progress: Float,
    isDark: Boolean,
): PhoneTransitionVisuals {
    val p = progress.coerceIn(0f, 1f)
    val maxEdgeShadow = if (isDark) 0.34f else 0.12f
    // Fade the left-edge drop shadow smoothly to zero at both endpoints so settled screens cast none.
    val edgeVisibility = (4f * p * (1f - p)).coerceIn(0f, 1f)
    return PhoneTransitionVisuals(
        underlayOffsetFraction = -PUSH_POP_PARALLAX_FRACTION * p,
        underlayScrimAlpha = NAV_UNDERLAY_MAX_SCRIM_ALPHA * p,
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
 * Computes Android 14+ predictive-back transforms while the user drags with [progress] in `0f..1f`:
 * - Underlay reveals smoothly from `-12%` parallax & `14%` scrim toward `0`.
 * - Overlay shifts `±36.dp`, scales `1f -> 0.92f`, clips to `0 -> 28.dp` rounded corners,
 *   and casts a soft calibrated shadow.
 */
internal fun computePredictiveBackVisuals(
    progress: Float,
    swipeEdge: Int,
): PhoneTransitionVisuals {
    val g = progress.coerceIn(0f, 1f)
    val edgeSign = if (swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
    val remaining = 1f - g
    return PhoneTransitionVisuals(
        underlayOffsetFraction = -PREDICTIVE_BACK_PARALLAX_FRACTION * remaining,
        underlayScrimAlpha = NAV_UNDERLAY_MAX_SCRIM_ALPHA * remaining,
        overlayOffsetFraction = 0f,
        overlayOffsetDp = edgeSign * g * PREDICTIVE_BACK_MAX_TRANSLATION_DP,
        overlayScale = 1f - (1f - PREDICTIVE_BACK_MIN_SCALE) * g,
        overlayCornerDp = g * PREDICTIVE_BACK_MAX_CORNER_DP,
        overlayAlpha = 1f,
        overlayShadowDp = g * 16f,
        edgeShadowAlpha = 0f,
    )
}

/**
 * Computes the post-commit exit animation after a predictive-back gesture commits at
 * [commitProgress], flying the scaled/rounded overlay off the swiped edge while the real underlay
 * finishes settling cleanly to `0`.
 */
internal fun computePredictiveCommitVisuals(
    fraction: Float,
    commitProgress: Float,
    swipeEdge: Int,
): PhoneTransitionVisuals {
    val t = fraction.coerceIn(0f, 1f)
    val startG = commitProgress.coerceIn(0f, 1f)
    val start = computePredictiveBackVisuals(progress = startG, swipeEdge = swipeEdge)
    val edgeSign = if (swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
    val remaining = 1f - t
    return PhoneTransitionVisuals(
        underlayOffsetFraction = start.underlayOffsetFraction * remaining,
        underlayScrimAlpha = start.underlayScrimAlpha * remaining,
        overlayOffsetFraction = edgeSign * 0.28f * t,
        overlayOffsetDp = start.overlayOffsetDp,
        overlayScale = start.overlayScale - 0.04f * t,
        overlayCornerDp = start.overlayCornerDp.coerceAtLeast(18f),
        overlayAlpha = (1f - t * 1.15f).coerceIn(0f, 1f),
        overlayShadowDp = start.overlayShadowDp * remaining,
        edgeShadowAlpha = 0f,
    )
}
