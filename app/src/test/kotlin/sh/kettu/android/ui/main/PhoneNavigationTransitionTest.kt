package sh.kettu.android.ui.main

import androidx.activity.BackEventCompat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.AppSection
import sh.kettu.android.app.SessionRef

class PhoneNavigationTransitionTest {

    @Test
    fun `resolves top and previous nav entries across empty, single, and multi-depth stacks`() {
        val r0 = AppRoute.Project("host-1", "/repo/a")
        val r1 = AppRoute.Session(SessionRef("host-1", "sess-1"))

        assertEquals(PhoneNavEntry.TabRoot(AppSection.Sessions), phoneTopNavEntry(AppSection.Sessions, emptyList()))
        assertEquals(PhoneNavEntry.TabRoot(AppSection.Sessions), phonePreviousNavEntry(AppSection.Sessions, emptyList()))

        val single = listOf(r0)
        assertEquals(PhoneNavEntry.Route(AppSection.Sessions, 0, r0), phoneTopNavEntry(AppSection.Sessions, single))
        assertEquals(PhoneNavEntry.TabRoot(AppSection.Sessions), phonePreviousNavEntry(AppSection.Sessions, single))

        val nested = listOf(r0, r1)
        assertEquals(PhoneNavEntry.Route(AppSection.Sessions, 1, r1), phoneTopNavEntry(AppSection.Sessions, nested))
        assertEquals(PhoneNavEntry.Route(AppSection.Sessions, 0, r0), phonePreviousNavEntry(AppSection.Sessions, nested))
        assertNotEquals(
            phoneTopNavEntry(AppSection.Sessions, nested).stateKey,
            phonePreviousNavEntry(AppSection.Sessions, nested).stateKey,
        )
    }

    @Test
    fun `all tab roots share one stable stateKey so bottom dock never remounts on tab switch`() {
        val keys = AppSection.entries.map { PhoneNavEntry.TabRoot(it).stateKey }.toSet()
        assertEquals(setOf(TAB_ROOT_STATE_KEY), keys)
        assertNotEquals(
            PhoneNavEntry.TabRoot(AppSection.Sessions).stateKey,
            PhoneNavEntry.Route(AppSection.Sessions, 0, AppRoute.You).stateKey,
        )
    }

    @Test
    fun `bottom dock scrub mapping and liquid glass stretch behave smoothly with rubber-band bounds`() {
        // 4 tabs, 100px per slot: slot centers sit at 50, 150, 250, 350.
        assertEquals(0f, tabSlotPositionFromOffset(50f, 100f, 4), 1e-4f)
        assertEquals(1f, tabSlotPositionFromOffset(150f, 100f, 4), 1e-4f)
        assertEquals(2.5f, tabSlotPositionFromOffset(300f, 100f, 4), 1e-4f)
        assertEquals(3f, tabSlotPositionFromOffset(350f, 100f, 4), 1e-4f)

        // Past left/right edges apply rubber-band damping.
        assertEquals(-0.5f * TAB_DOCK_OVERSCROLL_DAMPING, tabSlotPositionFromOffset(0f, 100f, 4), 1e-4f)
        assertEquals(3f + 0.5f * TAB_DOCK_OVERSCROLL_DAMPING, tabSlotPositionFromOffset(400f, 100f, 4), 1e-4f)

        assertEquals(0, nearestTabIndex(-0.2f, 4))
        assertEquals(1, nearestTabIndex(1.4f, 4))
        assertEquals(2, nearestTabIndex(1.6f, 4))
        assertEquals(3, nearestTabIndex(3.4f, 4))

        val (restX, restY) = computeTabPillLiquidScale(currentPosition = 2f, targetIndex = 2, isDragging = false)
        assertEquals(1f, restX, 1e-4f)
        assertEquals(1f, restY, 1e-4f)

        val (midX, midY) = computeTabPillLiquidScale(currentPosition = 0.5f, targetIndex = 2, isDragging = false)
        assertEquals(1f + TAB_DOCK_MAX_STRETCH_X, midX, 1e-4f)
        assertEquals(1f + TAB_DOCK_MAX_LIFT_Y, midY, 1e-4f)

        val (dragX, dragY) = computeTabPillLiquidScale(currentPosition = 1f, targetIndex = 1, isDragging = true)
        assertTrue(dragX > 1f && dragX < 1f + TAB_DOCK_MAX_STRETCH_X)
        assertTrue(dragY > 1f && dragY < 1f + TAB_DOCK_MAX_LIFT_Y)
    }

    @Test
    fun `push and pop visuals stay full-bleed opaque with calibrated light and dark scrims`() {
        val start = computePushPopVisuals(progress = 0f, isDark = false)
        assertEquals(0f, start.underlayOffsetFraction, 1e-4f)
        assertEquals(0f, start.underlayScrimAlpha, 1e-4f)
        assertEquals(1f, start.overlayOffsetFraction, 1e-4f)
        assertEquals(0f, start.edgeShadowAlpha, 1e-4f)
        assertEquals(1f, start.overlayAlpha, 1e-4f)
        assertEquals(1f, start.overlayScale, 1e-4f)
        assertEquals(0f, start.overlayCornerDp, 1e-4f)
        assertEquals(0f, start.overlayShadowDp, 1e-4f)

        val midLight = computePushPopVisuals(progress = 0.5f, isDark = false)
        assertEquals(-PUSH_POP_PARALLAX_FRACTION * 0.5f, midLight.underlayOffsetFraction, 1e-4f)
        assertEquals(NAV_UNDERLAY_MAX_SCRIM_ALPHA_LIGHT * 0.5f, midLight.underlayScrimAlpha, 1e-4f)
        assertEquals(0.5f, midLight.overlayOffsetFraction, 1e-4f)
        assertEquals(NAV_EDGE_SHADOW_MAX_ALPHA_LIGHT, midLight.edgeShadowAlpha, 1e-4f)
        assertEquals(1f, midLight.overlayAlpha, 1e-4f)
        assertEquals(1f, midLight.overlayScale, 1e-4f)
        assertEquals(0f, midLight.overlayCornerDp, 1e-4f)
        assertEquals(0f, midLight.overlayShadowDp, 1e-4f)

        val midDark = computePushPopVisuals(progress = 0.5f, isDark = true)
        assertEquals(NAV_UNDERLAY_MAX_SCRIM_ALPHA_DARK * 0.5f, midDark.underlayScrimAlpha, 1e-4f)
        assertEquals(NAV_EDGE_SHADOW_MAX_ALPHA_DARK, midDark.edgeShadowAlpha, 1e-4f)

        val endLight = computePushPopVisuals(progress = 1f, isDark = false)
        assertEquals(-PUSH_POP_PARALLAX_FRACTION, endLight.underlayOffsetFraction, 1e-4f)
        assertEquals(NAV_UNDERLAY_MAX_SCRIM_ALPHA_LIGHT, endLight.underlayScrimAlpha, 1e-4f)
        assertEquals(0f, endLight.overlayOffsetFraction, 1e-4f)
        assertEquals(0f, endLight.edgeShadowAlpha, 1e-4f)
    }

    @Test
    fun `left-edge predictive back slides full-bleed with C1 continuity into Pop commit`() {
        assertFalse(shouldShowPredictiveBackLayer(progress = 0f, swipeEdge = BackEventCompat.EDGE_LEFT))
        assertTrue(shouldShowPredictiveBackLayer(progress = 0.05f, swipeEdge = BackEventCompat.EDGE_LEFT))

        val atZero = computePredictiveBackVisuals(progress = 0f, swipeEdge = BackEventCompat.EDGE_LEFT, isDark = false)
        assertEquals(computePushPopVisuals(progress = 1f, isDark = false), atZero)

        val dragProgress = 0.6f
        val leftMid = computePredictiveBackVisuals(
            progress = dragProgress,
            swipeEdge = BackEventCompat.EDGE_LEFT,
            isDark = false,
        )
        val commitStart = predictiveCommitStartProgress(
            commitProgress = dragProgress,
            swipeEdge = BackEventCompat.EDGE_LEFT,
        )
        val popStart = computePushPopVisuals(progress = commitStart, isDark = false)

        // Exact C1 visual continuity between the final drag frame and the first Pop frame.
        assertEquals(leftMid, popStart)
        assertEquals(dragProgress * PREDICTIVE_LEFT_MAX_SLIDE_FRACTION, leftMid.overlayOffsetFraction, 1e-4f)
        assertEquals(1f, leftMid.overlayAlpha, 1e-4f)
        assertEquals(1f, leftMid.overlayScale, 1e-4f)
        assertEquals(0f, leftMid.overlayCornerDp, 1e-4f)
        assertEquals(0f, leftMid.overlayShadowDp, 1e-4f)
        assertTrue(leftMid.edgeShadowAlpha > 0f)
    }

    @Test
    fun `right-edge predictive back stays settled during drag and starts clean full-bleed Pop`() {
        assertFalse(shouldShowPredictiveBackLayer(progress = 0.5f, swipeEdge = BackEventCompat.EDGE_RIGHT))

        val rightMid = computePredictiveBackVisuals(
            progress = 0.5f,
            swipeEdge = BackEventCompat.EDGE_RIGHT,
            isDark = true,
        )
        assertEquals(computePushPopVisuals(progress = 1f, isDark = true), rightMid)
        assertEquals(1f, rightMid.overlayAlpha, 1e-4f)
        assertEquals(1f, rightMid.overlayScale, 1e-4f)
        assertEquals(0f, rightMid.overlayCornerDp, 1e-4f)
        assertEquals(0f, rightMid.overlayShadowDp, 1e-4f)

        val commitStart = predictiveCommitStartProgress(
            commitProgress = 0.7f,
            swipeEdge = BackEventCompat.EDGE_RIGHT,
        )
        assertEquals(1f, commitStart, 1e-4f)
    }
}
