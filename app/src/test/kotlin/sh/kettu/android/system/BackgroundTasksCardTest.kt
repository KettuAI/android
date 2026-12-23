package sh.kettu.android.system

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.model.LastTurn
import sh.kettu.kit.model.SessionAttention
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionWork

class BackgroundTasksCardTest {
    private val reducer = LiveUpdateReducer()

    private val running = LiveSessionSnapshot(
        hostId = "h",
        hostName = "Mac",
        sessionId = "s",
        agentId = "claude-code",
        title = "Build",
        status = SessionStatus.RUNNING,
        turnStartedAtMs = 1_000L,
    )

    private fun replied(tasks: Int, endedAt: Double = 5_000.0) = running.copy(
        status = SessionStatus.READY,
        attention = SessionAttention.UNREAD,
        turnStartedAtMs = null,
        lastTurn = LastTurn(reason = LastTurn.Reason.END_TURN, endedAt = endedAt),
        work = if (tasks > 0) SessionWork.Background(tasks) else SessionWork.Ended,
    )

    private fun reduce(vararg sessions: LiveSessionSnapshot, at: Long, foreground: Boolean = false) =
        reducer.reduce(
            sessions = sessions.toList(),
            appInForeground = foreground,
            showLockScreenDetails = true,
            nowMs = at,
        )

    @Test
    fun `a reply is done only once its last background task ended`() {
        reduce(running, at = 2_000L)
        val waiting = reduce(replied(tasks = 2), at = 6_000L)
        assertEquals(LiveUpdatePhase.BACKGROUND, waiting.phase)
        assertEquals(2, waiting.backgroundTasks)
        assertEquals(0, waiting.runningSessionCount)
        assertEquals(0, waiting.totalActiveCount)
        val content = buildLiveUpdateContent(waiting, 6_000L)
        assertTrue(content.body.contains("2"), content.body)
        assertEquals(BackgroundWords.replied(2), content.body)
        assertFalse(showsLiveClock(waiting))

        // Long after the reply it still waits, and is done when the last task ends.
        assertEquals(LiveUpdatePhase.BACKGROUND, reduce(replied(tasks = 1), at = 600_000L).phase)
        assertEquals(LiveUpdatePhase.DONE, reduce(replied(tasks = 0), at = 601_000L).phase)
    }

    @Test
    fun `a task that wakes the agent goes straight back to running`() {
        reduce(running, at = 2_000L)
        reduce(replied(tasks = 1), at = 6_000L)
        val woken = reduce(running.copy(turnStartedAtMs = 7_000L), at = 7_500L)
        assertEquals(LiveUpdatePhase.RUNNING, woken.phase)
        assertEquals(1, woken.runningSessionCount)
        assertEquals(7_000L, woken.startedAtMs)
    }

    @Test
    fun `a waiting session is not counted beside a running one`() {
        val state = reduce(running.copy(sessionId = "other"), replied(tasks = 1), at = 6_000L)
        assertEquals(LiveUpdatePhase.RUNNING, state.phase)
        assertEquals(1, state.totalActiveCount)
        assertEquals("other", state.leadSessionId)
    }

    @Test
    fun `an open turn that only waits is not running`() {
        val held = running.copy(work = SessionWork.Background(null))
        val state = reduce(held, at = 2_000L)
        assertEquals(LiveUpdatePhase.BACKGROUND, state.phase)
        assertNull(state.backgroundTasks)
    }

    @Test
    fun `a reply that was read or put away has no card, also when its tasks end`() {
        reduce(running, at = 2_000L)
        reduce(replied(tasks = 1), at = 6_000L)
        assertEquals(
            LiveUpdatePhase.IDLE,
            reduce(replied(tasks = 1).copy(attention = SessionAttention.NONE), at = 7_000L).phase,
        )
        assertEquals(
            LiveUpdatePhase.IDLE,
            reduce(replied(tasks = 0).copy(attention = SessionAttention.NONE), at = 8_000L).phase,
        )

        val next = replied(tasks = 1, endedAt = 9_000.0)
        assertEquals(LiveUpdatePhase.BACKGROUND, reduce(next, at = 9_500L).phase)
        reducer.dismissTransient("h:s")
        assertEquals(LiveUpdatePhase.IDLE, reduce(next, at = 9_600L).phase)
        assertEquals(LiveUpdatePhase.IDLE, reduce(replied(tasks = 0, endedAt = 9_000.0), at = 9_700L).phase)
        assertEquals(LiveUpdatePhase.BACKGROUND, reduce(replied(tasks = 1, endedAt = 12_000.0), at = 12_500L).phase)
    }

    @Test
    fun `a finished turn's notification says that tasks go on`() {
        assertEquals("Built it.", BackgroundWords.notification(0, "Built it."))
        assertEquals("${BackgroundWords.replied(2)} · Built it.", BackgroundWords.notification(2, "Built it."))
        assertEquals(BackgroundWords.replied(1), BackgroundWords.notification(1, ""))
    }
}
