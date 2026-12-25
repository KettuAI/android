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
                status = TaskStatus.CANCELLED,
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
            assertTrue(node.isInterrupted)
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

            // Expand/collapse toggle respects defaultOpen and foldedParents
            assertFalse(isHomeNodeExpanded(node, emptySet()))
            assertTrue(isHomeNodeExpanded(node, setOf(node.id)))
            assertNull(startedHere.roundNumber)
        } finally {
            host.stop()
        }
    }
}
