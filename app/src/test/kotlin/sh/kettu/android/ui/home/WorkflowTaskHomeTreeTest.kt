package sh.kettu.android.ui.home

import kotlinx.coroutines.Dispatchers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.model.BotChat
import sh.kettu.kit.model.BotSessionRef
import sh.kettu.kit.model.BotView
import sh.kettu.kit.model.HeldByUser
import sh.kettu.kit.model.HomeProjectLayout
import sh.kettu.kit.model.HomeProjectSort
import sh.kettu.kit.model.NoProject
import sh.kettu.kit.model.PinScope
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.SessionAttention
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.StepRoundSessionRef
import sh.kettu.kit.model.StepState
import sh.kettu.kit.model.TaskFrom
import sh.kettu.kit.model.TaskStatus
import sh.kettu.kit.model.TaskStepSummary
import sh.kettu.kit.model.TaskSummary
import sh.kettu.kit.remote.KnownHost

class WorkflowTaskHomeTreeTest {
    private fun testHost(): HostModel = HostModel(
        knownHost = KnownHost(name = "Test Host", publicKey = ByteArray(32) { 7 }),
        channel = FixtureChannel(),
        deviceCache = null,
        dispatcher = Dispatchers.Unconfined,
    )

    @Test
    fun `step row with NEEDS_YOU state marks child as waiting even before step session summary loads`() {
        val host = testHost()
        try {
            val task = TaskSummary(
                id = "task-1",
                projectPath = "/work/app",
                title = "Interrupted workflow",
                workflowId = "wf-1",
                workflowName = "Feature flow",
                status = TaskStatus.RUNNING,
                needsYou = true,
                steps = listOf(
                    TaskStepSummary(
                        id = "design",
                        name = "Design",
                        state = StepState.NEEDS_YOU,
                        rounds = 1,
                        agentId = "claude-code",
                        sessionId = "sess-step-design",
                        startedAt = 1_500.0,
                    ),
                ),
                createdAt = 1_000.0,
                updatedAt = 2_000.0,
            )
            val state = HostUiState(
                id = host.id,
                name = host.knownHost.name,
                linkVisual = HostLinkVisual.Online,
                tasks = listOf(task),
                loaded = true,
            )
            val node = buildHostHomeTree(host, state).single()
            val stepChild = node.children.single()
            assertTrue(stepChild.waits, "Step in NEEDS_YOU state should report waits = true")
            assertEquals(1, node.requestsCount, "Task waiting count must not be double counted")
        } finally {
            host.stop()
        }
    }

    @Test
    fun `interrupted workflow expands origin Started here and multi-round step sessions from taskSessionsById`() {
        val host = testHost()
        try {
            val origin = SessionSummary(
                id = "sess-origin",
                agentId = "claude-code",
                projectPath = "/work/app",
                title = "Ship feature",
                status = SessionStatus.READY,
                origin = SessionOrigin.USER,
                createdAt = 1_000.0,
                updatedAt = 2_000.0,
            )
            val r1Session = SessionSummary(
                id = "sess-api-r1",
                agentId = "codex",
                projectPath = "/work/app",
                title = "Backend API (Round 1)",
                status = SessionStatus.READY,
                origin = SessionOrigin.TASK,
                createdAt = 1_100.0,
                updatedAt = 1_500.0,
            )
            val r2Session = SessionSummary(
                id = "sess-api-r2",
                agentId = "codex",
                projectPath = "/work/app",
                title = "Backend API (Round 2)",
                status = SessionStatus.READY,
                attention = SessionAttention.UNREAD,
                origin = SessionOrigin.TASK,
                createdAt = 1_600.0,
                updatedAt = 1_900.0,
            )
            val task = TaskSummary(
                id = "task-interrupted",
                projectPath = "/work/app",
                title = "Ship feature",
                workflowId = "wf-1",
                workflowName = "Feature flow",
                status = TaskStatus.RUNNING,
                error = true,
                from = TaskFrom(sessionId = "sess-origin"),
                steps = listOf(
                    TaskStepSummary(
                        id = "api",
                        name = "Backend API",
                        state = StepState.ERROR,
                        rounds = 2,
                        agentId = "codex",
                        sessionId = "sess-api-r2",
                        startedAt = 1_100.0,
                        roundSessions = listOf(
                            StepRoundSessionRef(roundId = "r1", n = 1, sessionId = "sess-api-r1", agentId = "codex"),
                            StepRoundSessionRef(roundId = "r2", n = 2, sessionId = "sess-api-r2", agentId = "codex"),
                        ),
                    ),
                ),
                createdAt = 1_000.0,
                updatedAt = 2_000.0,
            )
            val state = HostUiState(
                id = host.id,
                name = host.knownHost.name,
                linkVisual = HostLinkVisual.Online,
                sessions = listOf(origin),
                tasks = listOf(task),
                taskSessionsById = mapOf(
                    r1Session.id to r1Session,
                    r2Session.id to r2Session,
                ),
                loaded = true,
            )

            val nodes = buildHostHomeTree(host, state)
            assertEquals(1, nodes.size, "Origin session is folded under its workflow task")
            val node = nodes.single()
            assertTrue(node.isTask)
            assertFalse(node.isInterrupted)
            assertEquals(3, node.children.size)

            val startedHere = node.children[0]
            assertTrue(startedHere.startedHere)
            assertEquals("sess-origin", startedHere.sessionId)

            val round1 = node.children[1]
            assertEquals("sess-api-r1", round1.sessionId)
            assertEquals(1, round1.roundNumber)
            assertFalse(round1.isLatestRound)
            assertFalse(round1.failed)
            assertEquals(r1Session, round1.session)

            val round2 = node.children[2]
            assertEquals("sess-api-r2", round2.sessionId)
            assertEquals(2, round2.roundNumber)
            assertTrue(round2.isLatestRound)
            assertTrue(round2.failed)
            assertEquals(r2Session, round2.session)
            assertTrue(round2.isUnread)
            assertFalse(round2.showsUnreadDot, "Failed indicator takes priority over unread dot")

            // Stopped (CANCELLED) workflow is calm: not interrupted, not needsYou, no failed step error.
            val stoppedState = state.copy(tasks = listOf(task.copy(status = TaskStatus.CANCELLED)))
            val stoppedNode = buildHostHomeTree(host, stoppedState).single()
            assertFalse(stoppedNode.isInterrupted)
            assertFalse(stoppedNode.needsYou)
            assertNull(stoppedNode.stoppedReason)
            assertFalse(stoppedNode.children.last().failed)

            // Held step never shows as waiting or failed in the Home tree.
            val heldTask = task.copy(
                status = TaskStatus.RUNNING,
                error = true,
                needsYou = false,
                steps = listOf(task.steps.single().copy(heldByUser = HeldByUser.STOPPED)),
            )
            val heldNode = buildHostHomeTree(host, state.copy(tasks = listOf(heldTask))).single()
            assertFalse(heldNode.needsYou)
            assertNull(heldNode.stoppedReason)
            assertFalse(heldNode.children.last().failed)
            assertFalse(heldNode.children.last().waits)

            // Expand/collapse toggle respects defaultOpen and foldedParents
            assertFalse(isHomeNodeExpanded(node, emptySet()))
            assertTrue(isHomeNodeExpanded(node, setOf(node.id)))
            assertNull(startedHere.roundNumber)
        } finally {
            host.stop()
        }
    }

    @Test
    fun `workflow task started from scratch session appears under No project without double counting`() {
        val host = testHost()
        try {
            val scratchPath = "C:\\Users\\demo\\AppData\\Roaming\\Kettu\\scratch\\scratch-2026-12-25-abcdef"
            val regularProject = Project(path = "C:\\work\\plugin", name = "plugin")
            val origin = SessionSummary(
                id = "sess-scratch-origin",
                agentId = "codex",
                projectPath = scratchPath,
                scratch = true,
                title = "Investigate Pi on Windows",
                status = SessionStatus.READY,
                origin = SessionOrigin.USER,
                createdAt = 1_000.0,
                updatedAt = 1_500.0,
            )
            val stepSession = SessionSummary(
                id = "sess-scratch-step-1",
                agentId = "codex",
                projectPath = scratchPath,
                scratch = true,
                title = "Analyze requirements",
                status = SessionStatus.RUNNING,
                origin = SessionOrigin.TASK,
                createdAt = 1_600.0,
                updatedAt = 2_000.0,
            )
            val scratchTask = TaskSummary(
                id = "task-scratch",
                projectPath = scratchPath,
                title = "Investigate Pi on Windows",
                workflowId = "wf-1",
                workflowName = "Feature flow",
                status = TaskStatus.RUNNING,
                running = true,
                from = TaskFrom(sessionId = origin.id),
                steps = listOf(
                    TaskStepSummary(
                        id = "analyze",
                        name = "Analyze requirements",
                        state = StepState.RUNNING,
                        rounds = 1,
                        agentId = "codex",
                        sessionId = stepSession.id,
                        startedAt = 1_600.0,
                    ),
                ),
                createdAt = 1_550.0,
                updatedAt = 2_000.0,
            )
            val state = HostUiState(
                id = host.id,
                name = host.knownHost.name,
                linkVisual = HostLinkVisual.Online,
                projects = listOf(regularProject),
                sessions = listOf(origin, stepSession),
                tasks = listOf(scratchTask),
                loaded = true,
            )

            val tree = buildHostHomeTree(host, state)
            assertEquals(1, tree.size, "Origin scratch session is folded under the workflow task")
            val taskNode = tree.single()
            assertTrue(taskNode.isTask)
            assertTrue(taskNode.scratch, "Workflow task started from scratch session must be marked scratch")

            val rows = HomeProject.rowsForHost(host, state)
            val noProjectRow = rows.firstOrNull { it.project == null }
            assertEquals(listOf("task-scratch"), noProjectRow?.nodes?.map { it.parentId })
            assertEquals(
                listOf(null, regularProject.path),
                rows.map { it.project?.path },
                "Scratch workflow task must not create a synthetic fallback project row",
            )

            val groups = buildHomeProjectGroups(state, tree, projectFilter = null)
            assertEquals(
                listOf("task-scratch"),
                groups.firstOrNull { it.scratch }?.nodes?.map { it.parentId },
            )

            val cache = hostHomeDerivedCache(host, state)
            assertEquals(1, cache.runningCount, "Running scratch workflow task must count once")
            assertEquals(0, cache.needsCount)
            assertEquals(1, noProjectRow?.runningCount)
            assertEquals(0, noProjectRow?.waitingCount)
        } finally {
            host.stop()
        }
    }

    @Test
    fun `scratch workflow task falls under No project even when origin is missing and respects registered projects`() {
        val host = testHost()
        try {
            val scratchDir = "/home/demo/.config/Kettu/scratch/scratch-2026-12-25-12ab34"
            val registeredScratchNamed = Project(
                path = "/work/scratch-2026-12-25-99ff00",
                name = "scratch-demo",
            )
            val orphanScratchTask = TaskSummary(
                id = "task-orphan-scratch",
                projectPath = scratchDir,
                title = "Orphan scratch task",
                workflowId = "wf-1",
                workflowName = "Feature flow",
                status = TaskStatus.RUNNING,
                needsYou = true,
                steps = listOf(
                    TaskStepSummary(
                        id = "s1",
                        name = "Review",
                        state = StepState.NEEDS_YOU,
                        rounds = 1,
                        agentId = "claude-code",
                        sessionId = "sess-orphan-step",
                        startedAt = 2_000.0,
                    ),
                ),
                createdAt = 1_900.0,
                updatedAt = 2_500.0,
            )
            val registeredTask = TaskSummary(
                id = "task-registered",
                projectPath = registeredScratchNamed.path,
                title = "Registered project task",
                workflowId = "wf-1",
                workflowName = "Feature flow",
                status = TaskStatus.DONE,
                createdAt = 1_000.0,
                updatedAt = 1_200.0,
            )
            val state = HostUiState(
                id = host.id,
                name = host.knownHost.name,
                linkVisual = HostLinkVisual.Online,
                projects = listOf(registeredScratchNamed),
                tasks = listOf(orphanScratchTask, registeredTask),
                loaded = true,
            )

            val rows = HomeProject.rowsForHost(host, state)
            val noProjectRow = rows.firstOrNull { it.project == null }
            val registeredRow = rows.firstOrNull { it.project?.path == registeredScratchNamed.path }
            assertEquals(listOf("task-orphan-scratch"), noProjectRow?.nodes?.map { it.parentId })
            assertEquals(listOf("task-registered"), registeredRow?.nodes?.map { it.parentId })
            assertEquals(2, rows.size)

            val cache = hostHomeDerivedCache(host, state)
            assertEquals(1, cache.needsCount, "Waiting scratch task must not be double counted")
            assertEquals(0, cache.runningCount)
        } finally {
            host.stop()
        }
    }

    @Test
    fun `bot workflow tasks in unregistered bot workspaces are excluded from Home and do not synthesize workspace rows`() {
        val host = testHost()
        try {
            val regularProject = Project(path = "/work/quantdesk", name = "quantdesk")
            val linuxBotWorkspace = "/home/demo/.local/share/kettu/bots/bot-878ebbaa5957/workspace"
            val winBotWorkspace = """C:\Users\demo\AppData\Roaming\Kettu\bots\bot-win\workspace"""
            val customDataBotWorkspace = "/srv/agent-data/bots/bot-878ebbaa5957/workspace"

            val botMainOrigin = SessionSummary(
                id = "sess-bot-main",
                agentId = "antigravity",
                projectPath = linuxBotWorkspace,
                title = "Strategy monitor",
                status = SessionStatus.READY,
                origin = SessionOrigin.BOT_MAIN,
                bot = BotSessionRef(botId = "bot-878ebbaa5957", role = BotSessionRef.Role.MAIN),
                createdAt = 1_000.0,
                updatedAt = 2_000.0,
            )
            val botTaskWithOrigin = TaskSummary(
                id = "task-bot-origin",
                projectPath = linuxBotWorkspace,
                title = "QuantDesk breakout workflow",
                workflowId = "wf-1",
                workflowName = "Test-first feature",
                status = TaskStatus.DONE,
                from = TaskFrom(sessionId = botMainOrigin.id),
                createdAt = 1_500.0,
                updatedAt = 2_500.0,
            )
            val botTaskWindowsPathOnly = TaskSummary(
                id = "task-bot-win",
                projectPath = winBotWorkspace,
                title = "Windows bot workspace task",
                workflowId = "wf-1",
                workflowName = "Test-first feature",
                status = TaskStatus.DONE,
                createdAt = 1_600.0,
                updatedAt = 2_600.0,
            )
            val botTaskCustomDataDir = TaskSummary(
                id = "task-bot-custom",
                projectPath = customDataBotWorkspace,
                title = "Custom data dir bot task",
                workflowId = "wf-1",
                workflowName = "Test-first feature",
                status = TaskStatus.DONE,
                createdAt = 1_700.0,
                updatedAt = 2_700.0,
            )
            val state = HostUiState(
                id = host.id,
                name = host.knownHost.name,
                linkVisual = HostLinkVisual.Online,
                projects = listOf(regularProject),
                sessions = listOf(botMainOrigin),
                tasks = listOf(botTaskWithOrigin, botTaskWindowsPathOnly, botTaskCustomDataDir),
                bots = listOf(BotView(id = "bot-878ebbaa5957", name = "QDesk", mainSessionId = botMainOrigin.id)),
                loaded = true,
            )

            assertTrue(
                buildHostHomeTree(host, state).isEmpty(),
                "Bot workspace workflow tasks must be excluded from the normal Home tree",
            )
            val rows = HomeProject.rowsForHost(host, state)
            assertEquals(
                listOf(regularProject.path),
                rows.map { it.project?.path },
                "Must not synthesize unregistered workspace project rows for Bot workflow tasks",
            )
        } finally {
            host.stop()
        }
    }

    @Test
    fun `bot-started workflow task in an explicitly registered project stays visible under that project`() {
        val host = testHost()
        try {
            val registered = Project(path = "/work/quantdesk", name = "quantdesk")
            val botMainOrigin = SessionSummary(
                id = "sess-bot-main",
                agentId = "antigravity",
                projectPath = "/home/demo/.local/share/kettu/bots/bot-878ebbaa5957/workspace",
                title = "Bot chat",
                status = SessionStatus.READY,
                origin = SessionOrigin.BOT_MAIN,
                bot = BotSessionRef(botId = "bot-878ebbaa5957", role = BotSessionRef.Role.MAIN),
                createdAt = 1_000.0,
                updatedAt = 2_000.0,
            )
            val taskInRegisteredProject = TaskSummary(
                id = "task-in-quantdesk",
                projectPath = registered.path,
                title = "Refactor engine",
                workflowId = "wf-1",
                workflowName = "Feature flow",
                status = TaskStatus.DONE,
                from = TaskFrom(sessionId = botMainOrigin.id),
                createdAt = 1_500.0,
                updatedAt = 2_500.0,
            )
            val state = HostUiState(
                id = host.id,
                name = host.knownHost.name,
                linkVisual = HostLinkVisual.Online,
                projects = listOf(registered),
                sessions = listOf(botMainOrigin),
                tasks = listOf(taskInRegisteredProject),
                bots = listOf(BotView(id = "bot-878ebbaa5957", name = "QDesk", mainSessionId = botMainOrigin.id)),
                loaded = true,
            )

            val rows = HomeProject.rowsForHost(host, state)
            assertEquals(listOf(registered.path), rows.map { it.project?.path })
            assertEquals(listOf("task-in-quantdesk"), rows.single().nodes.map { it.parentId })
        } finally {
            host.stop()
        }
    }

    @Test
    fun `user workflow task in a non-Kettu workspace folder is not misclassified as a Bot workspace`() {
        val host = testHost()
        try {
            val userWorkspacePath = "/work/my-team/bots/sample/workspace"
            val userOrigin = SessionSummary(
                id = "sess-user",
                agentId = "codex",
                projectPath = userWorkspacePath,
                title = "Build sample",
                status = SessionStatus.READY,
                origin = SessionOrigin.USER,
                createdAt = 1_000.0,
                updatedAt = 1_500.0,
            )
            val userTask = TaskSummary(
                id = "task-user-ws",
                projectPath = userWorkspacePath,
                title = "Ship sample workspace",
                workflowId = "wf-1",
                workflowName = "Feature flow",
                status = TaskStatus.DONE,
                from = TaskFrom(sessionId = userOrigin.id),
                createdAt = 1_600.0,
                updatedAt = 2_000.0,
            )
            val state = HostUiState(
                id = host.id,
                name = host.knownHost.name,
                linkVisual = HostLinkVisual.Online,
                sessions = listOf(userOrigin),
                tasks = listOf(userTask),
                loaded = true,
            )

            assertFalse(isBotWorkspaceDirectoryPath(userWorkspacePath))
            val rows = HomeProject.rowsForHost(host, state)
            assertEquals(listOf(userWorkspacePath), rows.map { it.project?.path })
            assertEquals(listOf("task-user-ws"), rows.single().nodes.map { it.parentId })
            assertFalse(rows.single().isRegisteredProject)
        } finally {
            host.stop()
        }
    }

    @Test
    fun `user workflow task under unregistered kettu-prefixed path is not hidden by Bot path heuristic`() {
        val host = testHost()
        try {
            val kettuPrefixedUserPath = "/work/kettu-plugins/bots/demo/workspace"
            val userOrigin = SessionSummary(
                id = "sess-user-kettu-plugins",
                agentId = "codex",
                projectPath = kettuPrefixedUserPath,
                title = "Build plugin demo",
                status = SessionStatus.READY,
                origin = SessionOrigin.USER,
                createdAt = 1_000.0,
                updatedAt = 1_500.0,
            )
            val userTask = TaskSummary(
                id = "task-user-kettu-plugins",
                projectPath = kettuPrefixedUserPath,
                title = "Ship plugin demo",
                workflowId = "wf-1",
                workflowName = "Feature flow",
                status = TaskStatus.DONE,
                from = TaskFrom(sessionId = userOrigin.id),
                createdAt = 1_600.0,
                updatedAt = 2_000.0,
            )
            val state = HostUiState(
                id = host.id,
                name = host.knownHost.name,
                linkVisual = HostLinkVisual.Online,
                sessions = listOf(userOrigin),
                tasks = listOf(userTask),
                loaded = true,
            )

            assertTrue(
                isBotWorkspaceDirectoryPath(kettuPrefixedUserPath),
                "Path heuristic alone matches kettu- prefix; USER origin must short-circuit it",
            )
            val tree = buildHostHomeTree(host, state)
            assertEquals(listOf("task-user-kettu-plugins"), tree.map { it.parentId })
            val rows = HomeProject.rowsForHost(host, state)
            assertEquals(listOf(kettuPrefixedUserPath), rows.map { it.project?.path })
            assertEquals(listOf("task-user-kettu-plugins"), rows.single().nodes.map { it.parentId })
        } finally {
            host.stop()
        }
    }

    @Test
    fun `bot workflow tasks matched via unhydrated bot chat id or bot_work step session are filtered out`() {
        val host = testHost()
        try {
            val regularProject = Project(path = "/work/quantdesk", name = "quantdesk")
            val botChatOnlyTask = TaskSummary(
                id = "task-bot-chat-ref",
                projectPath = "/srv/private/custom-folder",
                title = "Started from unhydrated Bot chat",
                workflowId = "wf-1",
                workflowName = "Feature flow",
                status = TaskStatus.DONE,
                from = TaskFrom(sessionId = "sess-bot-chat-unhydrated"),
                createdAt = 1_000.0,
                updatedAt = 2_000.0,
            )
            val botWorkStepSession = SessionSummary(
                id = "sess-step-botwork",
                agentId = "codex",
                projectPath = "/srv/private/another-folder",
                title = "Bot work step",
                status = SessionStatus.READY,
                origin = SessionOrigin.BOT_WORK,
                bot = BotSessionRef(botId = "bot-1", role = BotSessionRef.Role.WORK),
                createdAt = 1_100.0,
                updatedAt = 2_100.0,
            )
            val botWorkStepTask = TaskSummary(
                id = "task-botwork-step",
                projectPath = "/srv/private/another-folder",
                title = "Task with bot_work step",
                workflowId = "wf-1",
                workflowName = "Feature flow",
                status = TaskStatus.DONE,
                steps = listOf(
                    TaskStepSummary(
                        id = "s1",
                        name = "Build",
                        state = StepState.DONE,
                        rounds = 1,
                        agentId = "codex",
                        sessionId = botWorkStepSession.id,
                        startedAt = 1_100.0,
                    ),
                ),
                createdAt = 1_050.0,
                updatedAt = 2_100.0,
            )
            val state = HostUiState(
                id = host.id,
                name = host.knownHost.name,
                linkVisual = HostLinkVisual.Online,
                projects = listOf(regularProject),
                sessions = listOf(botWorkStepSession),
                tasks = listOf(botChatOnlyTask, botWorkStepTask),
                bots = listOf(
                    BotView(
                        id = "bot-1",
                        name = "QDesk",
                        chats = listOf(BotChat(id = "c1", sessionId = "sess-bot-chat-unhydrated")),
                    ),
                ),
                loaded = true,
            )

            assertTrue(buildHostHomeTree(host, state).isEmpty())
            assertEquals(listOf(regularProject.path), HomeProject.rowsForHost(host, state).map { it.project?.path })
        } finally {
            host.stop()
        }
    }

    @Test
    fun `explicitly pinned Bot workspace workflow tasks remain visible in Pinned without synthesizing a workspace project`() {
        val host = testHost()
        try {
            val regularProject = Project(path = "/work/quantdesk", name = "quantdesk")
            val botWorkspace = "/home/demo/.local/share/kettu/bots/bot-878ebbaa5957/workspace"
            val pinnedGlobalBotTask = TaskSummary(
                id = "task-bot-pin-global",
                projectPath = botWorkspace,
                title = "Pinned global Bot task",
                workflowId = "wf-1",
                workflowName = "Feature flow",
                status = TaskStatus.DONE,
                pinnedAt = 3_000.0,
                pinScope = PinScope.SIDEBAR,
                createdAt = 1_000.0,
                updatedAt = 3_000.0,
            )
            val pinnedComputerBotTask = TaskSummary(
                id = "task-bot-pin-computer",
                projectPath = botWorkspace,
                title = "Pinned computer Bot task",
                workflowId = "wf-1",
                workflowName = "Feature flow",
                status = TaskStatus.DONE,
                pinnedAt = 2_500.0,
                pinScope = PinScope.GLOBAL,
                createdAt = 1_000.0,
                updatedAt = 2_500.0,
            )
            val state = HostUiState(
                id = host.id,
                name = host.knownHost.name,
                linkVisual = HostLinkVisual.Online,
                projects = listOf(regularProject),
                tasks = listOf(pinnedGlobalBotTask, pinnedComputerBotTask),
                noProject = NoProject(sidebarPins = true),
                loaded = true,
            )

            val grouped = HomeProjectsSnapshot.build(
                hostPairs = listOf(host to state),
                several = true,
                layout = HomeProjectLayout.COMPUTER,
                sort = HomeProjectSort.CUSTOM,
                showEmpty = true,
                flatOrder = emptyList(),
            )
            assertEquals(listOf(regularProject.path), grouped.allDisplayedItems.mapNotNull { it.project?.path })
            assertEquals(listOf("task-bot-pin-global"), grouped.pinned.nodes.map { it.parentId })
            assertEquals(
                listOf("task-bot-pin-computer"),
                grouped.groups.single().computerPinned.nodes.map { it.parentId },
            )
        } finally {
            host.stop()
        }
    }
}
