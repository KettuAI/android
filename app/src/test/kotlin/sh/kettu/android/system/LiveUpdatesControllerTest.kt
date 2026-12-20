package sh.kettu.android.system

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.model.PlanProgress
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.push.HostAttention
import sh.kettu.kit.push.NotificationChoices

class LiveUpdatesControllerTest {

    private inline fun withLocale(locale: String, block: () -> Unit) {
        val previous = KettuStrings.currentLocale
        KettuStrings.currentLocale = locale
        try {
            block()
        } finally {
            KettuStrings.currentLocale = previous
        }
    }

    private fun snapshot(
        hostId: String = "host-1",
        hostName: String = "MacBook Pro",
        sessionId: String,
        agentId: String = "claude-code~main",
        agentName: String? = "Claude Code",
        title: String? = "Session $sessionId",
        status: SessionStatus = SessionStatus.RUNNING,
        permissionCount: Int = 0,
        turnStartedAtMs: Long? = 1_000L,
        plan: PlanProgress? = null,
        choices: NotificationChoices = NotificationChoices(),
        pendingApproval: LivePendingApproval? = null,
    ) = LiveSessionSnapshot(
        hostId = hostId,
        hostName = hostName,
        sessionId = sessionId,
        agentId = agentId,
        agentName = agentName,
        title = title,
        status = status,
        permissionCount = permissionCount,
        turnStartedAtMs = turnStartedAtMs,
        plan = plan,
        choices = choices,
        pendingApproval = pendingApproval,
    )

    @Test
    fun `single active running session preserves ProgressStyle, lead plan chip, and Chronometer yield`() {
        val reducer = LiveUpdateReducer()
        withLocale("en") {
            val withPlan = reducer.reduce(
                sessions = listOf(
                    snapshot(
                        sessionId = "s-1",
                        title = "Fix OAuth callback race",
                        plan = PlanProgress(
                            done = 0,
                            total = 3,
                            current = PlanProgress.Step(index = 0, text = "Inspect callback state"),
                        ),
                    ),
                ),
                appInForeground = false,
                showLockScreenDetails = true,
                nowMs = 5_000L,
            )
            val content = buildLiveUpdateContent(withPlan, nowMs = 5_000L)
            assertEquals(LiveActiveNotificationStyle.PROGRESS, resolveLiveActiveNotificationStyle(withPlan))
            assertFalse(shouldUseBrandIconFallback(withPlan))
            assertEquals("Fix OAuth callback race", content.title)
            assertEquals("Step 1/3 · Inspect callback state", content.body)
            assertEquals("Step 1/3 · Inspect callback state", content.expandedBody)
            assertEquals("Claude Code · MacBook Pro", content.subText)
            assertEquals("0/3", content.chipText)
            assertEquals(LiveNotificationActionsSpec.None, resolveLiveNotificationActions(withPlan))

            val progressBar = resolveLiveProgressBarSpec(withPlan) as LiveProgressBarSpec.Segmented
            assertEquals(
                listOf(
                    LiveProgressSegmentKind.ACTIVE,
                    LiveProgressSegmentKind.PENDING,
                    LiveProgressSegmentKind.PENDING,
                ),
                progressBar.segments,
            )

            // Without a plan, single running session yields the capsule chip to native Chronometer.
            val noPlan = reducer.reduce(
                sessions = listOf(snapshot(sessionId = "s-2", title = "Audit logs", plan = null)),
                appInForeground = false,
                showLockScreenDetails = true,
                nowMs = 6_000L,
            )
            assertEquals(LiveActiveNotificationStyle.PROGRESS, resolveLiveActiveNotificationStyle(noPlan))
            assertNull(buildLiveShortCriticalChip(noPlan, nowMs = 6_000L))
            assertEquals(LiveNotificationActionsSpec.None, resolveLiveNotificationActions(noPlan))
        }
    }

    @Test
    fun `two active running sessions switch to BigTextStyle, list both titles, and prioritize multi-run chip over lead plan`() {
        val reducer = LiveUpdateReducer()
        val sessions = listOf(
            snapshot(
                sessionId = "s-1",
                agentId = "claude-code~main",
                title = "Fix OAuth callback race",
                turnStartedAtMs = 1_000L,
                plan = PlanProgress(
                    done = 0,
                    total = 3,
                    current = PlanProgress.Step(index = 0, text = "Reproduce timeout"),
                ),
            ),
            snapshot(
                sessionId = "s-2",
                agentId = "claude-code~work",
                title = "Refactor SQLite parser",
                turnStartedAtMs = 2_000L,
                plan = PlanProgress(done = 1, total = 3),
            ),
        )
        val state = reducer.reduce(
            sessions = sessions,
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 5_000L,
        )

        assertEquals(LiveActiveNotificationStyle.BIG_TEXT, resolveLiveActiveNotificationStyle(state))
        assertFalse(shouldUseBrandIconFallback(state))
        assertEquals(LiveNotificationActionsSpec.OpenOverview, resolveLiveNotificationActions(state))

        withLocale("en") {
            val content = buildLiveUpdateContent(state, nowMs = 5_000L)
            assertEquals("2 sessions running", content.title)
            assertEquals("2 run", content.chipText)
            assertEquals("Fix OAuth callback race · Refactor SQLite parser", content.body)
            assertEquals(
                "• Fix OAuth callback race · 0/3 · Reproduce timeout\n• Refactor SQLite parser · 1/3",
                content.expandedBody,
            )
            assertEquals("Claude Code · MacBook Pro", content.subText)
            assertEquals("Open overview", resolveOverviewActionLabel(state))
        }

        withLocale("zh-CN") {
            val content = buildLiveUpdateContent(state, nowMs = 5_000L)
            assertEquals("2 个会话运行中", content.title)
            assertEquals("2运行中", content.chipText)
            assertEquals("Fix OAuth callback race · Refactor SQLite parser", content.body)
            assertEquals(
                "• Fix OAuth callback race · 0/3 · Reproduce timeout\n• Refactor SQLite parser · 1/3",
                content.expandedBody,
            )
            assertEquals("打开总览", resolveOverviewActionLabel(state))
        }
    }

    @Test
    fun `three and five active running sessions bound expanded list to 3 items plus overflow line`() {
        val reducer = LiveUpdateReducer()
        val fiveSessions = listOf(
            snapshot(
                hostId = "h1",
                hostName = "MacBook Pro",
                sessionId = "s-1",
                agentId = "claude-code",
                title = "Auth fix",
                turnStartedAtMs = 1_000L,
                plan = PlanProgress(done = 0, total = 3),
            ),
            snapshot(
                hostId = "h2",
                hostName = "build-box",
                sessionId = "s-2",
                agentId = "codex",
                agentName = "Codex",
                title = "Test cleanup",
                turnStartedAtMs = 2_000L,
                plan = PlanProgress(done = 1, total = 3),
            ),
            snapshot(
                hostId = "h1",
                hostName = "MacBook Pro",
                sessionId = "s-3",
                agentId = "claude-code",
                title = "Build docs",
                turnStartedAtMs = 3_000L,
            ),
            snapshot(
                hostId = "h2",
                hostName = "build-box",
                sessionId = "s-4",
                agentId = "codex",
                agentName = "Codex",
                title = "Lint check",
                turnStartedAtMs = 4_000L,
            ),
            snapshot(
                hostId = "h1",
                hostName = "MacBook Pro",
                sessionId = "s-5",
                agentId = "claude-code",
                title = "Release notes",
                turnStartedAtMs = 5_000L,
            ),
        )

        // Exactly 3 sessions: all 3 listed in expandedBody with no overflow line; collapsed previews 2 + overflow.
        val threeState = reducer.reduce(
            sessions = fiveSessions.take(3),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 6_000L,
        )
        assertTrue(shouldUseBrandIconFallback(threeState))
        withLocale("en") {
            val content = buildLiveUpdateContent(threeState, nowMs = 6_000L)
            assertEquals("3 sessions running", content.title)
            assertEquals("3 run", content.chipText)
            assertEquals("2 computers", content.subText)
            assertEquals("Auth fix · Test cleanup · +1 more", content.body)
            assertEquals(
                listOf(
                    "• Auth fix · 0/3",
                    "• Test cleanup · 1/3",
                    "• Build docs · Working…",
                ),
                content.expandedBody.lines(),
            )
        }

        // 5 sessions: expandedBody caps at 3 items and appends a "+2 more" / "另有 2 个" overflow line.
        val fiveState = reducer.reduce(
            sessions = fiveSessions,
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 7_000L,
        )
        withLocale("en") {
            val content = buildLiveUpdateContent(fiveState, nowMs = 7_000L)
            assertEquals("5 sessions running", content.title)
            assertEquals("5 run", content.chipText)
            assertEquals("Auth fix · Test cleanup · +3 more", content.body)
            assertEquals(
                listOf(
                    "• Auth fix · 0/3",
                    "• Test cleanup · 1/3",
                    "• Build docs · Working…",
                    "+2 more",
                ),
                content.expandedBody.lines(),
            )
            assertFalse(content.expandedBody.contains("Lint check"))
            assertFalse(content.expandedBody.contains("Release notes"))
        }
        withLocale("zh-CN") {
            val content = buildLiveUpdateContent(fiveState, nowMs = 7_000L)
            assertEquals("5 个会话运行中", content.title)
            assertEquals("5运行中", content.chipText)
            assertEquals("2 台电脑", content.subText)
            assertEquals("Auth fix · Test cleanup · 另有 3 个", content.body)
            assertEquals(
                listOf(
                    "• Auth fix · 0/3",
                    "• Test cleanup · 1/3",
                    "• Build docs · 工作中…",
                    "另有 2 个",
                ),
                content.expandedBody.lines(),
            )
        }
    }

    @Test
    fun `mixed waiting and running sessions show combined title, prioritize approval chip, and list waiting first`() {
        val reducer = LiveUpdateReducer()
        val waitingSession = snapshot(
            sessionId = "s-wait",
            agentId = "codex",
            agentName = "Codex",
            title = "Deploy script",
            status = SessionStatus.AWAITING_PERMISSION,
            permissionCount = 1,
            turnStartedAtMs = 1_000L,
            pendingApproval = LivePendingApproval(
                allowOnce = HostAttention.AllowOnce(requestId = "req-1", optionId = "allow"),
                summary = "pnpm deploy",
            ),
        )
        val runningA = snapshot(
            sessionId = "s-r1",
            agentId = "claude-code",
            title = "Auth fix",
            turnStartedAtMs = 2_000L,
            plan = PlanProgress(done = 0, total = 3),
        )
        val runningB = snapshot(
            sessionId = "s-r2",
            agentId = "claude-code",
            title = "Test cleanup",
            turnStartedAtMs = 3_000L,
        )

        val oneWaitTwoRun = reducer.reduce(
            sessions = listOf(waitingSession, runningA, runningB),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 5_000L,
        )
        assertEquals(LiveActiveNotificationStyle.BIG_TEXT, resolveLiveActiveNotificationStyle(oneWaitTwoRun))
        assertTrue(shouldUseBrandIconFallback(oneWaitTwoRun))
        val actions = resolveLiveNotificationActions(oneWaitTwoRun) as LiveNotificationActionsSpec.Approval
        assertTrue(actions.allowOnceEnabled)
        assertFalse(actions.openOverviewEnabled)

        withLocale("zh-CN") {
            val content = buildLiveUpdateContent(oneWaitTwoRun, nowMs = 5_000L)
            assertEquals("1 个等你 · 2 运行中", content.title)
            assertEquals("待审批", content.chipText)
            assertEquals("Deploy script · pnpm deploy", content.body)
            assertEquals(
                listOf(
                    "• Deploy script · 待审批 · pnpm deploy",
                    "• Auth fix · 0/3",
                    "• Test cleanup · 工作中…",
                ),
                content.expandedBody.lines(),
            )
        }
        withLocale("en") {
            val content = buildLiveUpdateContent(oneWaitTwoRun, nowMs = 5_000L)
            assertEquals("1 needs you · 2 running", content.title)
            assertEquals("Needs OK", content.chipText)
            assertEquals(
                listOf(
                    "• Deploy script · Needs OK · pnpm deploy",
                    "• Auth fix · 0/3",
                    "• Test cleanup · Working…",
                ),
                content.expandedBody.lines(),
            )
        }

        // 2 waiting requests + 1 running -> chip escalates to "2待批" / "2 wait" and includes View all requests.
        val twoWaitOneRun = reducer.reduce(
            sessions = listOf(waitingSession.copy(permissionCount = 2), runningA),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 6_000L,
        )
        val multiWaitActions = resolveLiveNotificationActions(twoWaitOneRun) as LiveNotificationActionsSpec.Approval
        assertTrue(multiWaitActions.openOverviewEnabled)
        withLocale("zh-CN") {
            val content = buildLiveUpdateContent(twoWaitOneRun, nowMs = 6_000L)
            assertEquals("2 个等你 · 1 运行中", content.title)
            assertEquals("2待批", content.chipText)
            assertEquals("打开总览", resolveOverviewActionLabel(twoWaitOneRun))
        }
        withLocale("en") {
            val content = buildLiveUpdateContent(twoWaitOneRun, nowMs = 6_000L)
            assertEquals("2 need you · 1 running", content.title)
            assertEquals("2 wait", content.chipText)
            assertEquals("View all requests", resolveOverviewActionLabel(twoWaitOneRun))
        }
    }

    @Test
    fun `lock screen privacy redaction hides titles and actions while preserving aggregate counts`() {
        val reducer = LiveUpdateReducer()
        val runningSessions = listOf(
            snapshot(sessionId = "s-1", title = "Secret refactor", turnStartedAtMs = 1_000L, plan = PlanProgress(1, 3)),
            snapshot(sessionId = "s-2", title = "Private key rotation", turnStartedAtMs = 2_000L),
        )
        val redactedRunning = reducer.reduce(
            sessions = runningSessions,
            appInForeground = false,
            showLockScreenDetails = false,
            nowMs = 5_000L,
        )
        assertTrue(redactedRunning.redacted)
        assertTrue(shouldUseBrandIconFallback(redactedRunning))
        assertEquals(LiveActiveNotificationStyle.BIG_TEXT, resolveLiveActiveNotificationStyle(redactedRunning))
        assertEquals(LiveNotificationActionsSpec.None, resolveLiveNotificationActions(redactedRunning))

        withLocale("zh-CN") {
            val content = buildLiveUpdateContent(redactedRunning, nowMs = 5_000L)
            assertEquals("2 个会话运行中", content.title)
            assertEquals("2 个会话运行中", content.redactedTitle)
            assertEquals("轻点在 Kettu 中查看", content.body)
            assertEquals("轻点在 Kettu 中查看", content.expandedBody)
            assertEquals("轻点在 Kettu 中查看", content.redactedBody)
            assertEquals("2运行中", content.chipText)
            assertNull(content.subText)
            assertFalse(content.expandedBody.contains("Secret"))
            assertFalse(content.expandedBody.contains("Private"))
        }
        withLocale("en") {
            val content = buildLiveUpdateContent(redactedRunning, nowMs = 5_000L)
            assertEquals("2 sessions running", content.title)
            assertEquals("Tap to view in Kettu", content.body)
            assertEquals("Tap to view in Kettu", content.expandedBody)
            assertEquals("2 run", content.chipText)
            assertNull(content.subText)
        }

        // Mixed waiting + running redacted.
        val redactedMixed = reducer.reduce(
            sessions = listOf(
                runningSessions[0].copy(
                    status = SessionStatus.AWAITING_PERMISSION,
                    permissionCount = 1,
                    pendingApproval = LivePendingApproval(
                        allowOnce = HostAttention.AllowOnce(requestId = "req-secret", optionId = "allow"),
                        summary = "cat /etc/shadow",
                    ),
                ),
                runningSessions[1],
            ),
            appInForeground = false,
            showLockScreenDetails = false,
            nowMs = 6_000L,
        )
        assertEquals(LiveNotificationActionsSpec.None, resolveLiveNotificationActions(redactedMixed))
        withLocale("zh-CN") {
            val content = buildLiveUpdateContent(redactedMixed, nowMs = 6_000L)
            assertEquals("1 个等你 · 1 运行中", content.title)
            assertEquals("点击在 Kettu 中回复", content.body)
            assertEquals("1待批", content.chipText)
            assertFalse(content.expandedBody.contains("shadow"))
            assertFalse(content.expandedBody.contains("Secret"))
        }
    }

    @Test
    fun `partial per-host redaction masks private host session without leaking title or plan`() {
        val reducer = LiveUpdateReducer()
        val state = reducer.reduce(
            sessions = listOf(
                snapshot(
                    hostId = "h-pub",
                    hostName = "Studio",
                    sessionId = "s-pub",
                    title = "Public task",
                    turnStartedAtMs = 1_000L,
                    plan = PlanProgress(done = 1, total = 3),
                    choices = NotificationChoices(details = true),
                ),
                snapshot(
                    hostId = "h-priv",
                    hostName = "Work Mac",
                    sessionId = "s-priv",
                    title = "Confidential audit",
                    turnStartedAtMs = 2_000L,
                    plan = PlanProgress(done = 2, total = 4),
                    choices = NotificationChoices(details = false),
                ),
            ),
            appInForeground = false,
            showLockScreenDetails = true,
            nowMs = 5_000L,
        )
        assertFalse(state.redacted)
        assertTrue(shouldUseBrandIconFallback(state))

        withLocale("en") {
            val content = buildLiveUpdateContent(state, nowMs = 5_000L)
            assertEquals("2 sessions running", content.title)
            assertEquals("Public task · Work Mac", content.body)
            assertEquals(
                listOf(
                    "• Public task · 1/3",
                    "• Work Mac · Session running",
                ),
                content.expandedBody.lines(),
            )
            assertFalse(content.body.contains("Confidential"))
            assertFalse(content.expandedBody.contains("Confidential"))
            assertFalse(content.expandedBody.contains("2/4"))
        }
    }

    @Test
    fun `multi-session state without activeItems falls back cleanly to non-blank lead summary`() {
        val synthetic = LiveUpdateState(
            phase = LiveUpdatePhase.RUNNING,
            leadHostName = "MacBook Pro",
            leadTitle = "Fix build",
            leadPlan = PlanProgress(done = 1, total = 4),
            runningSessionCount = 2,
            totalActiveCount = 2,
            activeItems = emptyList(),
        )
        withLocale("en") {
            val content = buildLiveUpdateContent(synthetic, nowMs = 5_000L)
            assertEquals("2 sessions running", content.title)
            assertEquals("2 run", content.chipText)
            assertTrue(content.body.contains("Fix build"))
            assertTrue(content.expandedBody.contains("Fix build"))
        }
    }
}
