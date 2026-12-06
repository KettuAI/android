package sh.kettu.android.ui.main

import androidx.activity.BackEventCompat
import org.junit.jupiter.api.Assertions.assertEquals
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
    fun `push and pop visuals interpolate parallax, scrim, slide, and edge shadow`() {
        val start = computePushPopVisuals(progress = 0f, isDark = false)
        assertEquals(0f, start.underlayOffsetFraction, 1e-4f)
        assertEquals(0f, start.underlayScrimAlpha, 1e-4f)
        assertEquals(1f, start.overlayOffsetFraction, 1e-4f)
        assertEquals(0f, start.edgeShadowAlpha, 1e-4f)

        val midLight = computePushPopVisuals(progress = 0.5f, isDark = false)
        assertEquals(-PUSH_POP_PARALLAX_FRACTION * 0.5f, midLight.underlayOffsetFraction, 1e-4f)
        assertEquals(NAV_UNDERLAY_MAX_SCRIM_ALPHA * 0.5f, midLight.underlayScrimAlpha, 1e-4f)
        assertEquals(0.5f, midLight.overlayOffsetFraction, 1e-4f)
        assertEquals(0.12f, midLight.edgeShadowAlpha, 1e-4f)

        val midDark = computePushPopVisuals(progress = 0.5f, isDark = true)
        assertEquals(0.34f, midDark.edgeShadowAlpha, 1e-4f)

        val end = computePushPopVisuals(progress = 1f, isDark = false)
        assertEquals(-PUSH_POP_PARALLAX_FRACTION, end.underlayOffsetFraction, 1e-4f)
        assertEquals(NAV_UNDERLAY_MAX_SCRIM_ALPHA, end.underlayScrimAlpha, 1e-4f)
        assertEquals(0f, end.overlayOffsetFraction, 1e-4f)
        assertEquals(0f, end.edgeShadowAlpha, 1e-4f)
    }

    @Test
    fun `predictive back visuals reveal underlay and transform overlay for left and right edges`() {
        val atZero = computePredictiveBackVisuals(progress = 0f, swipeEdge = BackEventCompat.EDGE_LEFT)
        assertEquals(-PREDICTIVE_BACK_PARALLAX_FRACTION, atZero.underlayOffsetFraction, 1e-4f)
        assertEquals(NAV_UNDERLAY_MAX_SCRIM_ALPHA, atZero.underlayScrimAlpha, 1e-4f)
        assertEquals(0f, atZero.overlayOffsetDp, 1e-4f)
        assertEquals(1f, atZero.overlayScale, 1e-4f)
        assertEquals(0f, atZero.overlayCornerDp, 1e-4f)

        val leftFull = computePredictiveBackVisuals(progress = 1f, swipeEdge = BackEventCompat.EDGE_LEFT)
        assertEquals(0f, leftFull.underlayOffsetFraction, 1e-4f)
        assertEquals(0f, leftFull.underlayScrimAlpha, 1e-4f)
        assertEquals(PREDICTIVE_BACK_MAX_TRANSLATION_DP, leftFull.overlayOffsetDp, 1e-4f)
        assertEquals(PREDICTIVE_BACK_MIN_SCALE, leftFull.overlayScale, 1e-4f)
        assertEquals(PREDICTIVE_BACK_MAX_CORNER_DP, leftFull.overlayCornerDp, 1e-4f)
        assertEquals(16f, leftFull.overlayShadowDp, 1e-4f)

        val rightMid = computePredictiveBackVisuals(progress = 0.5f, swipeEdge = BackEventCompat.EDGE_RIGHT)
        assertEquals(-PREDICTIVE_BACK_MAX_TRANSLATION_DP * 0.5f, rightMid.overlayOffsetDp, 1e-4f)
    }

    @Test
    fun `predictive back commit finishes settling underlay and fades out overlay`() {
        val start = computePredictiveCommitVisuals(
            fraction = 0f,
            commitProgress = 0.6f,
            swipeEdge = BackEventCompat.EDGE_LEFT,
        )
        val end = computePredictiveCommitVisuals(
            fraction = 1f,
            commitProgress = 0.6f,
            swipeEdge = BackEventCompat.EDGE_LEFT,
        )

        assertTrue(start.underlayOffsetFraction < 0f)
        assertEquals(1f, start.overlayAlpha, 1e-4f)
        assertEquals(0f, end.underlayOffsetFraction, 1e-4f)
        assertEquals(0f, end.underlayScrimAlpha, 1e-4f)
        assertEquals(0f, end.overlayAlpha, 1e-4f)
        assertTrue(end.overlayOffsetFraction > 0f)
    }
}
