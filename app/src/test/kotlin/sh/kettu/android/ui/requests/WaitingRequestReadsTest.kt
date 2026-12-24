package sh.kettu.android.ui.requests

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.RequestStore
import sh.kettu.android.testing.withComposition
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.model.Pace
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.StepState
import sh.kettu.kit.model.TaskStatus
import sh.kettu.kit.model.TaskStepSummary
import sh.kettu.kit.model.TaskSummary
import sh.kettu.kit.model.TaskView
import sh.kettu.kit.model.Workflow
import sh.kettu.kit.model.WorkflowStep
import sh.kettu.kit.remote.ChannelMessage
import sh.kettu.kit.remote.ConnectionState
import sh.kettu.kit.remote.KnownHost

/** What a session or task waits for is read when its computer comes online, once per connection. */
class WaitingRequestReadsTest {

    private val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val computers = mutableListOf<Computer>()

    @AfterEach
    fun tearDown() {
        storeScope.cancel()
        computers.forEach { it.host.stop() }
    }

    private val task = TaskSummary(
        id = "task-1",
        projectPath = "/work/app",
        title = "Ship",
        workflowId = "wf-1",
        workflowName = "Ship",
        status = TaskStatus.RUNNING,
        steps = listOf(TaskStepSummary(id = "s1", name = "Review", state = StepState.NEEDS_YOU)),
        needsYou = true,
        running = true,
        createdAt = 1_000.0,
        updatedAt = 2_000.0,
    )
    private val session = SessionSummary(
        id = "session-1",
        agentId = "codex",
        projectPath = "/work/app",
        title = "Session",
        status = SessionStatus.RUNNING,
        permissionCount = 1,
        createdAt = 1_000.0,
        updatedAt = 2_000.0,
    )

    /** A computer whose waiting items are known from the cache, before any connection. */
    private inner class Computer(keyByte: Byte) {
        var askReply: suspend () -> JsonElement = { buildJsonObject { put("entries", buildJsonArray {}) } }
        val channel = FixtureChannel()
            .handle("sessions.requests") { askReply() }
            .handle("tasks.get") {
                KettuJson.encodeToJsonElement(
                    TaskView(
                        summary = task,
                        text = "Ship it",
                        pace = Pace.BALANCED,
                        workflow = Workflow(name = "Ship", steps = listOf(WorkflowStep(id = "s1", name = "Review"))),
                        workflowHash = "hash",
                    ),
                )
            }
        val host = HostModel(
            knownHost = KnownHost(name = "Computer $keyByte", publicKey = ByteArray(32) { keyByte }),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
        )
        val asks get() = channel.recorded.count { it.method == "sessions.requests" }
        val taskReads get() = channel.recorded.count { it.method == "tasks.get" }

        init {
            computers += this
            become(ConnectionState.Connecting)
        }

        fun become(state: ConnectionState) = host.handleChannelMessage(ChannelMessage.State(state))

        fun ui(): HostUiState = host.state.value.copy(sessions = listOf(session), tasks = listOf(task))
    }

    private fun check(
        vararg shown: Computer,
        block: suspend (store: RequestStore, recompose: () -> Unit) -> Unit,
    ) = runTest {
        val store = RequestStore(storeScope)
        fun states() = shown.associate { it.host.id to it.ui() }
        var hostStates by mutableStateOf(states())
        withComposition(
            content = { WaitingRequestReads(store, shown.map { it.host }, hostStates, reading = true) },
        ) { pumpFrame ->
            block(store) {
                hostStates = states()
                pumpFrame()
                pumpFrame()
            }
        }
    }

    @Test
    fun `cached waiting items are read once their computer connects`() {
        val computer = Computer(1)
        check(computer) { store, recompose ->
            assertEquals(0, computer.asks)
            assertEquals(0, computer.taskReads)

            computer.become(ConnectionState.Online)
            recompose()

            assertNotNull(store.state.value.asksByKey["${computer.host.id}/session-1"])
            assertNotNull(store.state.value.taskViewFor(computer.host.id, "task-1"))
            recompose()
            assertEquals(1, computer.asks)
            assertEquals(1, computer.taskReads)
        }
    }

    @Test
    fun `computers that connect one after another are each read once`() {
        val first = Computer(1)
        val second = Computer(2)
        check(first, second) { _, recompose ->
            first.become(ConnectionState.Online)
            recompose()
            assertEquals(listOf(1, 1, 0, 0), listOf(first.asks, first.taskReads, second.asks, second.taskReads))

            second.become(ConnectionState.Online)
            recompose()
            assertEquals(listOf(1, 1, 1, 1), listOf(first.asks, first.taskReads, second.asks, second.taskReads))
        }
    }

    @Test
    fun `a new connection reads again and keeps what is shown until then`() {
        val computer = Computer(1)
        check(computer) { store, recompose ->
            computer.become(ConnectionState.Online)
            recompose()

            computer.become(ConnectionState.Reconnecting)
            recompose()
            assertNotNull(store.state.value.asksByKey["${computer.host.id}/session-1"])
            assertNotNull(store.state.value.taskViewFor(computer.host.id, "task-1"))
            assertEquals(1, computer.asks)

            computer.become(ConnectionState.Online)
            recompose()
            assertEquals(2, computer.asks)
            assertEquals(2, computer.taskReads)
        }
    }

    @Test
    fun `a read that dies with its connection does not swallow the next one`() {
        val computer = Computer(1)
        val firstReply = CompletableDeferred<JsonElement>()
        val reply = computer.askReply
        computer.askReply = { firstReply.await() }
        check(computer) { store, recompose ->
            computer.become(ConnectionState.Online)
            recompose()
            computer.askReply = reply
            computer.become(ConnectionState.Reconnecting)
            recompose()
            computer.become(ConnectionState.Online)
            recompose()

            firstReply.completeExceptionally(HostRpcException("closed", "closed"))
            recompose()

            assertEquals(2, computer.asks)
            assertNotNull(store.state.value.asksByKey["${computer.host.id}/session-1"])
        }
    }
}
