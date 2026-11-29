package sh.kettu.android.system

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.model.LastTurn
import sh.kettu.kit.model.PlanItem
import sh.kettu.kit.model.PlanProgress
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.push.NotificationChoices

class LiveUpdateReducerTest {

    private val enStrings = LiveUpdateStringLookup { it }

    private fun session(
        id: String,
        status: SessionStatus = SessionStatus.READY,
        permissionCount: Int = 0,
        turnStartedAt: Double? = null,
        updatedAt: Double = 1_000.0,
        title: String? = "Refactor protocol",
        agentId: String = "claude-code",
        origin: SessionOrigin = SessionOrigin.USER,
        missing: Boolean = false,
        plan: PlanProgress? = null,
        lastTurn: LastTurn? = null,
    ): SessionSummary = SessionSummary(
        id = id,
        agentId = agentId,
        projectPath = "/work/kettu",
        title = title,
        status = status,
        updatedAt = updatedAt,
        origin = origin,
        missing = missing,
        permissionCount = permissionCount,
        turnStartedAt = turnStartedAt,
        plan = plan,
        lastTurn = lastTurn,
    )

    @Test
    fun `waiting preempts running and running preempts recent done`() {
        val reducer = LiveUpdateReducer(enStrings)

        val runningRef = LiveSessionRef(
            hostId = "h1",
            hostName = "Studio",
            session = session(id = "s-run", status = SessionStatus.RUNNING, turnStartedAt = 10_000.0, updatedAt = 20_000.0),
        )
        val waitingRef = LiveSessionRef(
            hostId = "h1",
            hostName = "Studio",
            session = session(
                id = "s-wait",
                status = SessionStatus.AWAITING_PERMISSION,
                permissionCount = 2,
                turnStartedAt = 15_000.0,
                updatedAt = 18_000.0,
            ),
        )

        val s1 = reducer.reduce(listOf(runningRef, waitingRef), nowMs = 20_000L)
        assertNotNull(s1)
        assertEquals(LiveUpdateReducer.Kind.WAITING, s1!!.kind)
        assertEquals("s-wait", s1.sessionId)
        assertEquals(2, s1.waitingCount)

        // Waiting resolves -> falls back to running
        val waitDoneRef = waitingRef.copy(
            session = session(id = "s-wait", status = SessionStatus.READY, permissionCount = 0, updatedAt = 25_000.0),
        )
        val s2 = reducer.reduce(listOf(runningRef, waitDoneRef), nowMs = 25_000L)
        assertNotNull(s2)
        assertEquals(LiveUpdateReducer.Kind.RUNNING, s2!!.kind)
        assertEquals("s-run", s2.sessionId)
    }

    @Test
    fun `transient done and error expire after their ttl and respect dismissTransient`() {
        val reducer = LiveUpdateReducer(enStrings)

        val active = LiveSessionRef(
            hostId = "h1",
            hostName = "Studio",
            session = session(id = "s1", status = SessionStatus.RUNNING, turnStartedAt = 1_000.0),
        )
        assertEquals(LiveUpdateReducer.Kind.RUNNING, reducer.reduce(listOf(active), nowMs = 2_000L)?.kind)

        val finished = active.copy(session = session(id = "s1", status = SessionStatus.READY, updatedAt = 5_000.0))
        val doneSnap = reducer.reduce(listOf(finished), nowMs = 5_000L)
        assertEquals(LiveUpdateReducer.Kind.DONE, doneSnap?.kind)

        // Still visible within DONE_KEEP_MS
        assertEquals(
            LiveUpdateReducer.Kind.DONE,
            reducer.reduce(listOf(finished), nowMs = 5_000L + LiveUpdateReducer.DONE_KEEP_MS - 1_000L)?.kind,
        )
        // Expired after DONE_KEEP_MS
        assertNull(reducer.reduce(listOf(finished), nowMs = 5_000L + LiveUpdateReducer.DONE_KEEP_MS + 1L))

        // Start a failed turn and test dismissTransient
        assertEquals(LiveUpdateReducer.Kind.RUNNING, reducer.reduce(listOf(active), nowMs = 100_000L)?.kind)
        val failed = active.copy(
            session = session(
                id = "s1",
                status = SessionStatus.FAILED,
                lastTurn = LastTurn(reason = LastTurn.Reason.FAILED, endedAt = 105_000.0, error = "Tool crashed"),
            ),
        )
        val errSnap = reducer.reduce(listOf(failed), nowMs = 105_000L)
        assertEquals(LiveUpdateReducer.Kind.ERROR, errSnap?.kind)
        assertEquals("Tool crashed", errSnap?.subtitle)

        reducer.dismissTransient(nowMs = 106_000L)
        assertNull(reducer.reduce(listOf(failed), nowMs = 107_000L))
    }

    @Test
    fun `plan limit failure formats reset countdown in minutes`() {
        val reducer = LiveUpdateReducer(enStrings)
        val active = LiveSessionRef(
            hostId = "h1",
            hostName = "Studio",
            session = session(id = "s1", status = SessionStatus.RUNNING, turnStartedAt = 1_000.0),
        )
        reducer.reduce(listOf(active), nowMs = 2_000L)

        val now = 10_000L
        val resetAt = now + 25L * 60_000L - 10_000L // ~24m50s -> rounds up to 25m
        val limited = active.copy(
            session = session(
                id = "s1",
                status = SessionStatus.READY,
                lastTurn = LastTurn(
                    reason = LastTurn.Reason.LIMIT,
                    endedAt = now.toDouble(),
                    limit = LastTurn.Limit(
                        window = "5h",
                        label = "5-hour",
                        account = "demo@kettu.sh",
                        resetsAt = resetAt.toDouble(),
                    ),
                ),
            ),
        )
        val snap = reducer.reduce(listOf(limited), nowMs = now)
        assertNotNull(snap)
        assertEquals(LiveUpdateReducer.Kind.ERROR, snap!!.kind)
        assertEquals("Limit", snap.shortChip)
        assertEquals("5-hour limit reached, resets in 25m", snap.subtitle)
        assertEquals(resetAt, snap.limitResetAtMs)
    }

    @Test
    fun `stale completed plan is suppressed on next turn until a new incomplete plan appears`() {
        val reducer = LiveUpdateReducer(enStrings)
        val todosDone = listOf(
            PlanItem(content = "Design API", status = PlanItem.Status.COMPLETED),
            PlanItem(content = "Write tests", status = PlanItem.Status.COMPLETED),
        )
        val todosInProg = listOf(
            PlanItem(content = "Design API", status = PlanItem.Status.COMPLETED),
            PlanItem(content = "Write tests", status = PlanItem.Status.IN_PROGRESS),
        )

        // Turn 1 runs with incomplete plan
        val t1Running = LiveSessionRef(
            hostId = "h1",
            hostName = "Studio",
            session = session(
                id = "s1",
                status = SessionStatus.RUNNING,
                turnStartedAt = 1_000.0,
                plan = PlanProgress(done = 1, total = 2),
            ),
        )
        val s1 = reducer.reduce(listOf(t1Running), mapOf("h1:s1" to LiveSessionDigest(todoItems = todosInProg)), nowMs = 2_000L)
        assertEquals(1, s1?.progressDone)
        assertEquals(2, s1?.progressTotal)

        // Turn 1 finishes -> completed plan shown once
        val t1Done = t1Running.copy(
            session = session(id = "s1", status = SessionStatus.READY, plan = PlanProgress(done = 2, total = 2)),
        )
        val sDone = reducer.reduce(listOf(t1Done), mapOf("h1:s1" to LiveSessionDigest(todoItems = todosDone)), nowMs = 3_000L)
        assertEquals(LiveUpdateReducer.Kind.DONE, sDone?.kind)
        assertEquals(2, sDone?.progressDone)

        // Turn 2 starts while host still carries old completed plan -> suppressed!
        val t2Running = t1Running.copy(
            session = session(
                id = "s1",
                status = SessionStatus.RUNNING,
                turnStartedAt = 10_000.0,
                plan = PlanProgress(done = 2, total = 2),
            ),
        )
        val s2 = reducer.reduce(listOf(t2Running), mapOf("h1:s1" to LiveSessionDigest(todoItems = todosDone)), nowMs = 11_000L)
        assertEquals(LiveUpdateReducer.Kind.RUNNING, s2?.kind)
        assertNull(s2?.progressDone)
        assertNull(s2?.progressTotal)
        assertTrue(s2!!.todoItems.isEmpty())
    }

    @Test
    fun `previous turn reply never leaks into next running turn`() {
        val reducer = LiveUpdateReducer(enStrings)
        val runningTurn2 = LiveSessionRef(
            hostId = "h1",
            hostName = "Studio",
            session = session(id = "s1", status = SessionStatus.RUNNING, turnStartedAt = 20_000.0),
        )
        val staleDigest = mapOf(
            "h1:s1" to LiveSessionDigest(
                latestPrompt = "Add dark mode",
                latestReply = "Old turn 1 answer",
                replyUpdatedForTurn = 10_000L,
            ),
        )
        val snap = reducer.reduce(listOf(runningTurn2), staleDigest, nowMs = 21_000L)
        assertNotNull(snap)
        assertNull(snap!!.replySummary)

        val freshDigest = mapOf(
            "h1:s1" to LiveSessionDigest(
                latestPrompt = "Add dark mode",
                latestReply = "Updated theme tokens",
                replyUpdatedForTurn = 20_000L,
            ),
        )
        val snapFresh = reducer.reduce(listOf(runningTurn2), freshDigest, nowMs = 22_000L)
        assertEquals("Updated theme tokens", snapFresh?.replySummary)
    }

    @Test
    fun `host notification choices mute, toggle events, and redact details`() {
        val reducer = LiveUpdateReducer(enStrings)

        // Muted session is ignored completely
        val mutedRef = LiveSessionRef(
            hostId = "h1",
            hostName = "Studio",
            session = session(id = "s-muted", status = SessionStatus.RUNNING, turnStartedAt = 1_000.0),
            choices = NotificationChoices(muted = listOf("s-muted")),
        )
        assertNull(reducer.reduce(listOf(mutedRef), nowMs = 2_000L))

        // permission = false skips WAITING
        val waitDisabled = LiveSessionRef(
            hostId = "h1",
            hostName = "Studio",
            session = session(id = "s-perm", status = SessionStatus.AWAITING_PERMISSION, permissionCount = 1),
            choices = NotificationChoices(permission = false),
        )
        assertNull(reducer.reduce(listOf(waitDisabled), nowMs = 2_000L))

        // turnEnded = false skips DONE; errors = false skips ERROR
        val noDoneRunning = LiveSessionRef(
            hostId = "h1",
            hostName = "Studio",
            session = session(id = "s-nodone", status = SessionStatus.RUNNING, turnStartedAt = 1_000.0),
            choices = NotificationChoices(turnEnded = false, errors = false),
        )
        assertEquals(LiveUpdateReducer.Kind.RUNNING, reducer.reduce(listOf(noDoneRunning), nowMs = 3_000L)?.kind)
        val noDoneFinished = noDoneRunning.copy(session = session(id = "s-nodone", status = SessionStatus.READY))
        assertNull(reducer.reduce(listOf(noDoneFinished), nowMs = 4_000L))

        // details = false redacts main snapshot itself
        val privateHostRef = LiveSessionRef(
            hostId = "h1",
            hostName = "Work Mac",
            session = session(
                id = "s-priv",
                status = SessionStatus.RUNNING,
                turnStartedAt = 5_000.0,
                title = "Secret payroll script",
            ),
            choices = NotificationChoices(details = false),
        )
        val digest = mapOf(
            "h1:s-priv" to LiveSessionDigest(
                latestPrompt = "Decrypt payroll table",
                latestReply = "Done",
                replyUpdatedForTurn = 5_000L,
            ),
        )
        val redacted = reducer.reduce(listOf(privateHostRef), digest, showLockScreenDetails = true, nowMs = 6_000L)
        assertNotNull(redacted)
        assertFalse(redacted!!.showDetails)
        assertEquals("Work Mac", redacted.title)
        assertEquals("Session running", redacted.subtitle)
        assertNull(redacted.userPrompt)
        assertNull(redacted.replySummary)

        // Global showLockScreenDetails = false also redacts even if host details = true
        val globalRedacted = reducer.reduce(
            listOf(privateHostRef.copy(choices = NotificationChoices(details = true))),
            digest,
            showLockScreenDetails = false,
            nowMs = 7_000L,
        )
        assertNotNull(globalRedacted)
        assertFalse(globalRedacted!!.showDetails)
        assertEquals("Work Mac", globalRedacted.title)
        assertNull(globalRedacted.userPrompt)
    }

    @Test
    fun `foreground suppression hides active and finished notifications for on-screen session`() {
        val reducer = LiveUpdateReducer(enStrings)
        val onScreen = LiveSessionRef(
            hostId = "h1",
            hostName = "Studio",
            session = session(id = "s1", status = SessionStatus.RUNNING, turnStartedAt = 1_000.0),
            suppressedInForeground = true,
        )
        assertNull(reducer.reduce(listOf(onScreen), nowMs = 2_000L))

        // Finishing while still on screen should NOT emit a transient DONE notification
        val finishedOnScreen = onScreen.copy(session = session(id = "s1", status = SessionStatus.READY))
        assertNull(reducer.reduce(listOf(finishedOnScreen), nowMs = 3_000L))
    }

    @Test
    fun `subagent and missing sessions are filtered out`() {
        val reducer = LiveUpdateReducer(enStrings)
        val subagent = LiveSessionRef(
            hostId = "h1",
            hostName = "Studio",
            session = session(
                id = "s-sub",
                status = SessionStatus.RUNNING,
                turnStartedAt = 1_000.0,
                origin = SessionOrigin.SUBAGENT,
            ),
        )
        val missing = LiveSessionRef(
            hostId = "h1",
            hostName = "Studio",
            session = session(
                id = "s-miss",
                status = SessionStatus.AWAITING_PERMISSION,
                permissionCount = 1,
                missing = true,
            ),
        )
        assertNull(reducer.reduce(listOf(subagent, missing), nowMs = 2_000L))
    }

    @Test
    fun `pruneToKnownKeys and removeHost drop stale transient events`() {
        val reducer = LiveUpdateReducer(enStrings)
        val running = LiveSessionRef(
            hostId = "h1",
            hostName = "Studio",
            session = session(id = "s1", status = SessionStatus.RUNNING, turnStartedAt = 1_000.0),
        )
        reducer.reduce(listOf(running), nowMs = 2_000L)
        val done = running.copy(session = session(id = "s1", status = SessionStatus.READY))
        assertEquals(LiveUpdateReducer.Kind.DONE, reducer.reduce(listOf(done), nowMs = 3_000L)?.kind)

        reducer.removeHost("h1")
        assertNull(reducer.reduce(emptyList(), nowMs = 4_000L))
    }

    @Test
    fun `markdown summarizer strips code blocks links and formatting cleanly`() {
        val raw = """
            ### Summary
            - Fixed **null check** in [Main.kt](https://example.com) with `safeCall()`
            ```kotlin
            val x = 1
            ```
        """.trimIndent()
        val summary = LiveUpdateMarkdown.summarize(raw, maxChars = 120)
        assertEquals("Summary Fixed null check in Main.kt with safeCall() [code]", summary)
        assertEquals("45s", LiveUpdateMarkdown.formatDuration(45_000L))
        assertEquals("2m5s", LiveUpdateMarkdown.formatDuration(125_000L))
    }

    @Test
    fun `multi-agent mode keeps sticky lead aggregates mixed waiting and running and routes taps cleanly`() {
        val reducer = LiveUpdateReducer(enStrings)
        val s1 = LiveSessionRef(
            hostId = "h1",
            hostName = "Studio",
            session = session(
                id = "s1",
                agentId = "antigravity",
                title = "Organize Android PR",
                status = SessionStatus.RUNNING,
                updatedAt = 2_000.0,
                turnStartedAt = 1_500.0,
                plan = PlanProgress(done = 2, total = 4),
            ),
        )
        val s2 = LiveSessionRef(
            hostId = "h1",
            hostName = "Studio",
            session = session(
                id = "s2",
                agentId = "codex",
                title = "Run unit tests",
                status = SessionStatus.RUNNING,
                updatedAt = 2_500.0,
                turnStartedAt = 1_000.0,
            ),
        )

        val snap1 = reducer.reduce(listOf(s1, s2), nowMs = 3_000L)
        assertNotNull(snap1)
        assertEquals("s1", snap1!!.sessionId)
        assertTrue(snap1.isMultiSession)
        assertTrue(snap1.isHeterogeneousAgents)
        assertTrue(snap1.openOverviewOnTap)
        assertEquals("2 tasks running", snap1.title)
        assertEquals(2, snap1.concurrentSessions.size)

        // Streaming updatedAt bumps on s2 must not thrash lead away from sticky s1.
        val s2Newer = s2.copy(session = s2.session.copy(updatedAt = 9_999.0))
        val snap2 = reducer.reduce(listOf(s1, s2Newer), nowMs = 4_000L)
        assertEquals("s1", snap2!!.sessionId)

        // A 3rd waiting session preempts with mixed chip "1w·2r" and direct tap to approve it.
        val s3Wait = LiveSessionRef(
            hostId = "h1",
            hostName = "Studio",
            session = session(
                id = "s3",
                agentId = "claude-code",
                title = "Fix OAuth",
                status = SessionStatus.AWAITING_PERMISSION,
                permissionCount = 1,
                updatedAt = 10_000.0,
                turnStartedAt = 3_000.0,
            ),
        )
        val snap3 = reducer.reduce(listOf(s1, s2Newer, s3Wait), nowMs = 5_000L)
        assertNotNull(snap3)
        assertEquals(LiveUpdateReducer.Kind.WAITING, snap3!!.kind)
        assertEquals("s3", snap3.sessionId)
        assertEquals("1w·2r", snap3.shortChip)
        assertEquals("1 waiting · 2 running", snap3.title)
        assertTrue(snap3.isMultiSession)
        assertTrue(snap3.isHeterogeneousAgents)
        assertFalse(snap3.openOverviewOnTap)
        assertEquals(3, snap3.concurrentSessions.size)

        // Two homogeneous Claude sessions keep isHeterogeneousAgents = false.
        val c1 = LiveSessionRef(
            hostId = "h1",
            hostName = "Studio",
            session = session(id = "c1", agentId = "claude-code", status = SessionStatus.RUNNING, turnStartedAt = 1_000.0),
        )
        val c2 = LiveSessionRef(
            hostId = "h1",
            hostName = "Studio",
            session = session(id = "c2", agentId = "claude", status = SessionStatus.RUNNING, turnStartedAt = 900.0),
        )
        val snap4 = LiveUpdateReducer(enStrings).reduce(listOf(c1, c2), nowMs = 6_000L)
        assertTrue(snap4!!.isMultiSession)
        assertFalse(snap4.isHeterogeneousAgents)
    }
}
