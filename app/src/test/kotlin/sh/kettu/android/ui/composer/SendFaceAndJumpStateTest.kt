package sh.kettu.android.ui.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import sh.kettu.android.theme.DarkKettuColors
import sh.kettu.android.theme.LightKettuColors
import sh.kettu.android.ui.session.JumpButtonState
import sh.kettu.android.ui.session.resolveJumpButtonState

class SendFaceAndJumpStateTest {

    @Test
    fun `send face obeys calibrated palette tokens in light and dark themes`() {
        for (colors in listOf(LightKettuColors, DarkKettuColors)) {
            val idle = resolveSendFaceColors(SendFace.Idle, colors)
            assertEquals(colors.selected, idle.background)
            assertEquals(colors.disabled, idle.foreground)

            for (activeFace in listOf(SendFace.Send, SendFace.Queue, SendFace.Steer)) {
                val active = resolveSendFaceColors(activeFace, colors)
                assertEquals(colors.primaryBg, active.background)
                assertEquals(colors.primaryInk, active.foreground)
            }

            val stop = resolveSendFaceColors(SendFace.Stop, colors)
            assertEquals(colors.inkFill, stop.background)
            assertEquals(colors.onFill, stop.foreground)
            assertNotEquals(colors.dangerStrong, stop.background)
        }
    }

    @Test
    fun `jump button state prioritizes waiting, failed, running, newBelow, then idle`() {
        assertEquals(
            JumpButtonState.Waiting,
            resolveJumpButtonState(
                hasPendingRequests = true,
                lastTurnFailed = true,
                isRunning = true,
                hasNewBelow = true,
            ),
        )
        assertEquals(
            JumpButtonState.Failed,
            resolveJumpButtonState(
                hasPendingRequests = false,
                lastTurnFailed = true,
                isRunning = true,
                hasNewBelow = true,
            ),
        )
        assertEquals(
            JumpButtonState.Running,
            resolveJumpButtonState(
                hasPendingRequests = false,
                lastTurnFailed = false,
                isRunning = true,
                hasNewBelow = true,
            ),
        )
        assertEquals(
            JumpButtonState.NewBelow,
            resolveJumpButtonState(
                hasPendingRequests = false,
                lastTurnFailed = false,
                isRunning = false,
                hasNewBelow = true,
            ),
        )
        assertEquals(
            JumpButtonState.Idle,
            resolveJumpButtonState(
                hasPendingRequests = false,
                lastTurnFailed = false,
                isRunning = false,
                hasNewBelow = false,
            ),
        )
    }
}
