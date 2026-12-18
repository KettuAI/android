package sh.kettu.android.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.model.AgentOptions
import sh.kettu.kit.model.AgentStatus
import sh.kettu.kit.model.BotList
import sh.kettu.kit.model.BotView
import sh.kettu.kit.model.HostModelProvider
import sh.kettu.kit.model.NoProject
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.TaskStatus
import sh.kettu.kit.model.TaskSummary
import sh.kettu.kit.remote.ChannelMessage
import sh.kettu.kit.remote.ClosingReason
import sh.kettu.kit.remote.ConnectionState
import sh.kettu.kit.remote.KnownHost
import sh.kettu.kit.remote.SESSION_LIST_DELTA_FEATURE
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class HostModelRefreshConflictTest {

    private class ControlledHostChannel(
        private val features: Set<String> = emptySet(),
    ) : HostChannel {
        private val _events = MutableSharedFlow<HostEvent>(replay = 0, extraBufferCapacity = 64)
        override val events: Flow<HostEvent> = _events

        val callCounts = ConcurrentHashMap<String, AtomicInteger>()
        private val handlers = ConcurrentHashMap<String, suspend (Int, JsonObject) -> JsonElement?>()

        override fun hasFeature(feature: String): Boolean = feature in features

        fun handle(method: String, handler: suspend (callIndex: Int, params: JsonObject) -> JsonElement?): ControlledHostChannel {
            handlers[method] = handler
            return this
        }

        fun count(method: String): Int = callCounts[method]?.get() ?: 0

        suspend fun emitEvent(name: String, payload: JsonObject) {
            _events.emit(HostEvent(name = name, payload = payload))
        }

        override suspend fun request(method: String, params: JsonObject): JsonElement? {
            val index = callCounts.computeIfAbsent(method) { AtomicInteger(0) }.incrementAndGet()
            handlers[method]?.let { return it(index, params) }
            return when (method) {
                "sessions.list" -> KettuJson.encodeToJsonElement(emptyList<SessionSummary>())
                "projects.list" -> KettuJson.encodeToJsonElement(emptyList<Project>())
                "projects.noProject" -> KettuJson.encodeToJsonElement(NoProject())
                "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
                "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
                "bots.list" -> KettuJson.encodeToJsonElement(BotList.EMPTY)
                "providers.list" -> KettuJson.encodeToJsonElement(emptyList<HostModelProvider>())
                "agentProviders.listAll" -> buildJsonObject {}
                "sessions.show" -> buildJsonObject {}
                else -> JsonNull
            }
        }
    }

    private fun testKnownHost() = KnownHost(
        name = "Studio",
        publicKey = ByteArray(32) { 0x34 },
    )

    private fun sampleSession(
        id: String,
        title: String = "Session $id",
        status: SessionStatus = SessionStatus.READY,
        updatedAt: Double = 1_000.0,
    ): SessionSummary = SessionSummary(
        id = id,
        agentId = "claude-code",
        projectPath = "/work/app",
        title = title,
        status = status,
        origin = SessionOrigin.USER,
        createdAt = 1_000.0,
        updatedAt = updatedAt,
    )

    private fun sampleProject(path: String = "/work/app", name: String = "app"): Project =
        Project(path = path, name = name, lastOpenedAt = 1_000.0)

    private fun sampleAgent(id: String = "claude-code", name: String = "Claude Code"): AgentStatus =
        AgentStatus(id = id, name = name, state = "ready")

    private fun sampleTask(id: String = "task-1"): TaskSummary = TaskSummary(
        id = id,
        projectPath = "/work/app",
        title = "Ship Fix",
        workflowId = "wf-1",
        workflowName = "Ship Fix",
        status = TaskStatus.RUNNING,
        running = true,
        createdAt = 1_000.0,
        updatedAt = 2_000.0,
    )

    private fun sampleBot(id: String = "bot-1", name: String = "Helper"): BotView =
        BotView(id = id, name = name, createdAt = 1_000.0, updatedAt = 1_000.0)

    private fun sampleProvider(id: String, name: String): HostModelProvider = HostModelProvider(
        id = id,
        name = name,
    )

    private fun sessionSummaryEvent(summary: SessionSummary, rev: Long? = null): JsonObject = buildJsonObject {
        put("type", "session.summary")
        put("summary", KettuJson.encodeToJsonElement(summary))
        if (rev != null) put("rev", rev)
    }

    private fun sessionRemovedEvent(sessionId: String, rev: Long? = null): JsonObject = buildJsonObject {
        put("type", "session.removed")
        put("sessionId", sessionId)
        if (rev != null) put("rev", rev)
    }

    private fun deltaPayload(
        revision: Long,
        full: Boolean,
        changed: List<SessionSummary>,
        removed: List<String> = emptyList(),
    ): JsonObject = buildJsonObject {
        put("revision", revision)
        put("full", full)
        put("changed", KettuJson.encodeToJsonElement(changed))
        put("removed", KettuJson.encodeToJsonElement(removed))
    }

    @Test
    fun `non-conflicting domains apply immediately and immediate retry only refetches conflicted domain`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val round1Gate = CompletableDeferred<List<SessionSummary>>()
        val round2Gate = CompletableDeferred<List<SessionSummary>>()

        val channel = ControlledHostChannel()
            .handle("sessions.list") { call, _ ->
                val list = when (call) {
                    1 -> round1Gate.await()
                    2 -> round2Gate.await()
                    else -> emptyList()
                }
                KettuJson.encodeToJsonElement(list)
            }
            .handle("projects.list") { _, _ -> KettuJson.encodeToJsonElement(listOf(sampleProject())) }
            .handle("agents.list") { _, _ -> KettuJson.encodeToJsonElement(listOf(sampleAgent())) }
            .handle("agents.options") { _, _ -> KettuJson.encodeToJsonElement(listOf(AgentOptions(agentId = "claude-code"))) }
            .handle("tasks.list") { _, _ -> KettuJson.encodeToJsonElement(listOf(sampleTask())) }
            .handle("bots.list") { _, _ -> KettuJson.encodeToJsonElement(BotList(bots = listOf(sampleBot()))) }
            .handle("providers.list") { _, _ -> KettuJson.encodeToJsonElement(listOf(sampleProvider("p1", "Primary"))) }

        val host = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = dispatcher,
        )
        try {
            runCurrent()
            assertEquals(1, channel.count("sessions.list"))

            // Concurrent session event arrives while round 1 is in flight.
            val liveSession = sampleSession("s-live", title = "Live update", status = SessionStatus.RUNNING, updatedAt = 2_000.0)
            channel.emitEvent("session.summary", sessionSummaryEvent(liveSession))
            runCurrent()

            // Round 1 returns stale sessions; non-session domains must apply right away and round 2 only refetches sessions.
            round1Gate.complete(listOf(sampleSession("s-live", title = "Stale round 1", updatedAt = 1_000.0)))
            runCurrent()

            assertEquals(2, channel.count("sessions.list"))
            assertEquals(1, channel.count("projects.list"))
            assertEquals(1, channel.count("projects.noProject"))
            assertEquals(1, channel.count("agents.list"))
            assertEquals(1, channel.count("agents.options"))
            assertEquals(1, channel.count("tasks.list"))
            assertEquals(1, channel.count("bots.list"))
            assertEquals(1, channel.count("providers.list"))
            assertEquals(1, channel.count("agentProviders.listAll"))

            assertEquals(listOf("/work/app"), host.state.value.projects.map { it.path })
            assertEquals(listOf("claude-code"), host.state.value.agents.map { it.id })
            assertEquals(listOf("task-1"), host.state.value.tasks.map { it.id })
            assertEquals(listOf("bot-1"), host.state.value.bots.map { it.id })
            assertEquals(listOf("p1"), host.state.value.providers.map { it.id })
            assertTrue(host.hasAuthoritativeTasks)
            // Live session event was not overwritten by stale round 1 snapshot, and hasLiveLists waits for sessions to settle.
            assertEquals("Live update", host.state.value.session("s-live")?.title)
            assertFalse(host.hasLiveListsSnapshot)

            // Round 2 completes cleanly without concurrent events.
            round2Gate.complete(listOf(liveSession, sampleSession("s-other", title = "Other")))
            runCurrent()

            assertTrue(host.hasLiveListsSnapshot)
            assertEquals(setOf("s-live", "s-other"), host.state.value.sessions.map { it.id }.toSet())
            assertEquals(1, channel.count("projects.list"))
        } finally {
            host.stop()
        }
    }

    @Test
    fun `consecutive concurrent list events schedule bounded backoff retries and converge hasLiveLists to true`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val gates = List(4) { CompletableDeferred<List<SessionSummary>>() }

        val channel = ControlledHostChannel()
            .handle("sessions.list") { call, _ ->
                val list = gates.getOrNull(call - 1)?.await() ?: emptyList()
                KettuJson.encodeToJsonElement(list)
            }
            .handle("projects.list") { _, _ -> KettuJson.encodeToJsonElement(listOf(sampleProject())) }

        val host = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = dispatcher,
        )
        try {
            runCurrent()
            assertEquals(1, channel.count("sessions.list"))

            // Round 1 conflicts with live event #1.
            channel.emitEvent(
                "session.summary",
                sessionSummaryEvent(sampleSession("s-busy", title = "Event 1", updatedAt = 2_000.0)),
            )
            runCurrent()
            gates[0].complete(listOf(sampleSession("s-busy", title = "Stale 1", updatedAt = 1_000.0)))
            runCurrent()
            assertEquals(2, channel.count("sessions.list"))
            assertFalse(host.hasLiveListsSnapshot)

            // Round 2 (immediate retry) ALSO conflicts with live event #2 -> previously silently dropped forever!
            channel.emitEvent(
                "session.summary",
                sessionSummaryEvent(sampleSession("s-busy", title = "Event 2", updatedAt = 3_000.0)),
            )
            runCurrent()
            gates[1].complete(listOf(sampleSession("s-busy", title = "Stale 2", updatedAt = 1_500.0)))
            runCurrent()

            assertEquals(2, channel.count("sessions.list"))
            assertEquals("Event 2", host.state.value.session("s-busy")?.title)
            assertFalse(host.hasLiveListsSnapshot)

            // Backoff #1 fires at exactly 500ms and only refetches sessions.
            advanceTimeBy(499L)
            runCurrent()
            assertEquals(2, channel.count("sessions.list"))

            advanceTimeBy(1L)
            runCurrent()
            assertEquals(3, channel.count("sessions.list"))
            assertEquals(1, channel.count("projects.list"))

            // Backoff #1 conflicts with event #3 -> schedules backoff #2 at 1_000ms.
            channel.emitEvent(
                "session.summary",
                sessionSummaryEvent(sampleSession("s-busy", title = "Event 3", updatedAt = 4_000.0)),
            )
            runCurrent()
            gates[2].complete(listOf(sampleSession("s-busy", title = "Stale 3", updatedAt = 2_500.0)))
            runCurrent()
            assertFalse(host.hasLiveListsSnapshot)

            advanceTimeBy(999L)
            runCurrent()
            assertEquals(3, channel.count("sessions.list"))

            advanceTimeBy(1L)
            runCurrent()
            assertEquals(4, channel.count("sessions.list"))

            // Backoff #2 finishes cleanly -> converges and sets hasLiveLists = true.
            gates[3].complete(
                listOf(
                    sampleSession("s-busy", title = "Event 3", updatedAt = 4_000.0),
                    sampleSession("s-quiet", title = "Quiet session", updatedAt = 1_000.0),
                ),
            )
            runCurrent()

            assertTrue(host.hasLiveListsSnapshot)
            assertEquals(setOf("s-busy", "s-quiet"), host.state.value.sessions.map { it.id }.toSet())
            assertEquals("Event 3", host.state.value.session("s-busy")?.title)
            assertEquals(1, channel.count("projects.list"))

            // No further retries after convergence.
            advanceTimeBy(10_000L)
            runCurrent()
            assertEquals(4, channel.count("sessions.list"))
        } finally {
            host.stop()
        }
    }

    @Test
    fun `continuous session event storm converges on final backoff via snapshot plus replay without clobbering or resurrecting`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        // 5 total attempts: round 1 + immediate round 2 + 500ms + 1_000ms + 2_000ms (final fallback merge).
        val gates = List(5) { CompletableDeferred<List<SessionSummary>>() }

        val channel = ControlledHostChannel()
            .handle("sessions.list") { call, _ ->
                val list = gates.getOrNull(call - 1)?.await() ?: emptyList()
                KettuJson.encodeToJsonElement(list)
            }
            .handle("projects.list") { _, _ -> KettuJson.encodeToJsonElement(listOf(sampleProject())) }

        val host = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = dispatcher,
        )
        try {
            runCurrent()

            // Rounds 1, 2, backoff #1 (500ms), backoff #2 (1_000ms) all suffer concurrent session events.
            val delaysBeforeCall = listOf(0L, 0L, 500L, 1_000L)
            for (idx in 0 until 4) {
                if (delaysBeforeCall[idx] > 0L) {
                    advanceTimeBy(delaysBeforeCall[idx])
                    runCurrent()
                }
                assertEquals(idx + 1, channel.count("sessions.list"))
                channel.emitEvent(
                    "session.summary",
                    sessionSummaryEvent(
                        sampleSession("s-live", title = "Live v${idx + 1}", updatedAt = 2_000.0 + idx * 100.0),
                    ),
                )
                runCurrent()
                gates[idx].complete(
                    listOf(sampleSession("s-live", title = "Stale v${idx + 1}", updatedAt = 1_000.0)),
                )
                runCurrent()
                assertFalse(host.hasLiveListsSnapshot)
            }

            // Final backoff attempt fires at 2_000ms.
            advanceTimeBy(1_999L)
            runCurrent()
            assertEquals(4, channel.count("sessions.list"))

            advanceTimeBy(1L)
            runCurrent()
            assertEquals(5, channel.count("sessions.list"))

            // Even during the final attempt, live events keep arriving: an update and a deletion.
            channel.emitEvent(
                "session.summary",
                sessionSummaryEvent(sampleSession("s-live", title = "Newest live", updatedAt = 5_000.0)),
            )
            channel.emitEvent("session.removed", sessionRemovedEvent("s-deleted"))
            runCurrent()

            // Stale RPC returns older s-live, already-deleted s-deleted, plus other baseline sessions.
            gates[4].complete(
                listOf(
                    sampleSession("s-live", title = "Stale final", updatedAt = 4_000.0),
                    sampleSession("s-deleted", title = "Should stay deleted", updatedAt = 1_000.0),
                    sampleSession("s-baseline", title = "Baseline", updatedAt = 1_000.0),
                ),
            )
            runCurrent()

            assertTrue(host.hasLiveListsSnapshot)
            assertEquals(setOf("s-live", "s-baseline"), host.state.value.sessions.map { it.id }.toSet())
            assertEquals("Newest live", host.state.value.session("s-live")?.title)
            assertNull(host.state.value.session("s-deleted"))

            // Bounded: no further retries scheduled after fallback convergence.
            advanceTimeBy(10_000L)
            runCurrent()
            assertEquals(5, channel.count("sessions.list"))
        } finally {
            host.stop()
        }
    }

    @Test
    fun `delta host fallback merge replays only events newer than delta revision and advances sessionsRevision`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val gates = List(5) { CompletableDeferred<JsonObject>() }

        val channel = ControlledHostChannel(features = setOf(SESSION_LIST_DELTA_FEATURE))
            .handle("sessions.list") { call, _ ->
                gates.getOrNull(call - 1)?.await() ?: deltaPayload(revision = 1L, full = true, changed = emptyList())
            }
            .handle("projects.list") { _, _ -> KettuJson.encodeToJsonElement(listOf(sampleProject())) }

        val host = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = dispatcher,
        )
        try {
            runCurrent()
            val delays = listOf(0L, 0L, 500L, 1_000L)
            for (idx in 0 until 4) {
                if (delays[idx] > 0L) {
                    advanceTimeBy(delays[idx])
                    runCurrent()
                }
                channel.emitEvent(
                    "session.summary",
                    sessionSummaryEvent(sampleSession("s-live", title = "Rev ${idx + 2}"), rev = (idx + 2).toLong()),
                )
                runCurrent()
                gates[idx].complete(
                    deltaPayload(revision = (idx + 1).toLong(), full = true, changed = listOf(sampleSession("s-live"))),
                )
                runCurrent()
            }

            // Final attempt at +2_000ms.
            advanceTimeBy(2_000L)
            runCurrent()
            assertEquals(5, channel.count("sessions.list"))

            // Emit an older-rev event (rev=10 <= delta 11), a newer-rev update (rev=12), and a newer-rev removal (rev=13).
            channel.emitEvent(
                "session.summary",
                sessionSummaryEvent(sampleSession("s-old", title = "Older rev 10", updatedAt = 9_000.0), rev = 10L),
            )
            channel.emitEvent(
                "session.summary",
                sessionSummaryEvent(sampleSession("s-new", title = "Newer rev 12", updatedAt = 1_500.0), rev = 12L),
            )
            channel.emitEvent("session.removed", sessionRemovedEvent("s-gone", rev = 13L))
            runCurrent()

            gates[4].complete(
                deltaPayload(
                    revision = 11L,
                    full = true,
                    changed = listOf(
                        sampleSession("s-old", title = "Authoritative rev 11", updatedAt = 2_000.0),
                        sampleSession("s-new", title = "Stale rev 11", updatedAt = 1_000.0),
                        sampleSession("s-gone", title = "Removed at 13", updatedAt = 1_000.0),
                        sampleSession("s-other", title = "Other", updatedAt = 1_000.0),
                    ),
                ),
            )
            runCurrent()

            assertTrue(host.hasLiveListsSnapshot)
            assertEquals(13L, host.sessionsRevision)
            assertEquals("Authoritative rev 11", host.state.value.session("s-old")?.title)
            assertEquals("Newer rev 12", host.state.value.session("s-new")?.title)
            assertNull(host.state.value.session("s-gone"))
            assertEquals("Other", host.state.value.session("s-other")?.title)
        } finally {
            host.stop()
        }
    }

    @Test
    fun `explicit refreshAll cancels pending backoff retry and Closing REMOVED aborts scheduled retries`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val round1Gate = CompletableDeferred<List<SessionSummary>>()
        val round2Gate = CompletableDeferred<List<SessionSummary>>()

        val channel = ControlledHostChannel()
            .handle("sessions.list") { call, _ ->
                val list = when (call) {
                    1 -> round1Gate.await()
                    2 -> round2Gate.await()
                    else -> listOf(sampleSession("s-manual"))
                }
                KettuJson.encodeToJsonElement(list)
            }

        val host = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = dispatcher,
        )
        try {
            runCurrent()
            channel.emitEvent("session.summary", sessionSummaryEvent(sampleSession("s-1", title = "E1")))
            runCurrent()
            round1Gate.complete(emptyList())
            runCurrent()

            channel.emitEvent("session.summary", sessionSummaryEvent(sampleSession("s-1", title = "E2")))
            runCurrent()
            round2Gate.complete(emptyList())
            runCurrent()

            // Backoff timer (500ms) is pending; manual refreshAll at +100ms supersedes it.
            assertFalse(host.hasLiveListsSnapshot)
            advanceTimeBy(100L)
            val manualJob = launch(dispatcher) { host.refreshAll() }
            runCurrent()
            manualJob.join()

            assertTrue(host.hasLiveListsSnapshot)
            assertEquals(3, channel.count("sessions.list"))
            assertEquals(listOf("s-manual"), host.state.value.sessions.map { it.id })

            // Advancing past the old 500ms window does not trigger any phantom retry.
            advanceTimeBy(5_000L)
            runCurrent()
            assertEquals(3, channel.count("sessions.list"))
        } finally {
            host.stop()
        }

        // Second host: verify Closing(REMOVED) aborts pending conflict retry.
        val closeGate1 = CompletableDeferred<List<SessionSummary>>()
        val closeGate2 = CompletableDeferred<List<SessionSummary>>()
        val closingChannel = ControlledHostChannel()
            .handle("sessions.list") { call, _ ->
                val list = when (call) {
                    1 -> closeGate1.await()
                    2 -> closeGate2.await()
                    else -> listOf(sampleSession("s-should-never-run"))
                }
                KettuJson.encodeToJsonElement(list)
            }
        val closingHost = HostModel(
            knownHost = testKnownHost(),
            channel = closingChannel,
            deviceCache = null,
            dispatcher = dispatcher,
        )
        try {
            runCurrent()
            closingChannel.emitEvent("session.summary", sessionSummaryEvent(sampleSession("s-1")))
            runCurrent()
            closeGate1.complete(emptyList())
            runCurrent()

            closingChannel.emitEvent("session.summary", sessionSummaryEvent(sampleSession("s-1", title = "v2")))
            runCurrent()
            closeGate2.complete(emptyList())
            runCurrent()
            assertEquals(2, closingChannel.count("sessions.list"))

            closingHost.handleChannelMessage(ChannelMessage.Closing(ClosingReason.REMOVED))
            advanceTimeBy(5_000L)
            runCurrent()

            assertEquals(2, closingChannel.count("sessions.list"))
            assertFalse(closingHost.hasLiveListsSnapshot)
            assertTrue(closingHost.state.value.sessions.isEmpty())
        } finally {
            closingHost.stop()
        }
    }

    @Test
    fun `resumed connection continues pending conflict retry and stale refreshOnce does not clobber ProvidersChanged`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val round1SessionsGate = CompletableDeferred<List<SessionSummary>>()
        val round2SessionsGate = CompletableDeferred<List<SessionSummary>>()
        val staleProvidersGate = CompletableDeferred<List<HostModelProvider>>()

        val channel = ControlledHostChannel()
            .handle("sessions.list") { call, _ ->
                val list = when (call) {
                    1 -> round1SessionsGate.await()
                    2 -> round2SessionsGate.await()
                    else -> listOf(sampleSession("s-resumed"))
                }
                KettuJson.encodeToJsonElement(list)
            }
            .handle("providers.list") { call, _ ->
                val list = when (call) {
                    // Initial refreshAll providers call finishes AFTER ProvidersChanged refresh.
                    1 -> staleProvidersGate.await()
                    else -> listOf(sampleProvider("p-fresh", "Fresh Provider"))
                }
                KettuJson.encodeToJsonElement(list)
            }

        val host = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = dispatcher,
        )
        try {
            runCurrent()

            // ProvidersChanged arrives while initial refreshAll is still waiting on staleProvidersGate.
            channel.emitEvent("providers.changed", buildJsonObject { put("type", "providers.changed") })
            runCurrent()
            assertEquals(listOf("p-fresh"), host.state.value.providers.map { it.id })

            // Now round 1's stale providers.list completes with older data; it must not overwrite p-fresh.
            channel.emitEvent("session.summary", sessionSummaryEvent(sampleSession("s-1", title = "E1")))
            runCurrent()
            staleProvidersGate.complete(listOf(sampleProvider("p-stale", "Stale Provider")))
            round1SessionsGate.complete(emptyList())
            runCurrent()
            assertEquals(listOf("p-fresh"), host.state.value.providers.map { it.id })

            // Round 2 also conflicts -> schedules 500ms backoff retry.
            channel.emitEvent("session.summary", sessionSummaryEvent(sampleSession("s-1", title = "E2")))
            runCurrent()
            round2SessionsGate.complete(emptyList())
            runCurrent()
            assertEquals(2, channel.count("sessions.list"))
            assertFalse(host.hasLiveListsSnapshot)

            // Brief disconnect followed by Resumed -> Online (shouldRefreshIfOnline = false) preserves & resumes retry.
            host.handleChannelMessage(ChannelMessage.State(ConnectionState.Reconnecting))
            advanceTimeBy(2_000L)
            runCurrent()
            // While disconnected, the retry timer was cancelled and must not fire.
            assertEquals(2, channel.count("sessions.list"))

            host.handleChannelMessage(ChannelMessage.Resumed)
            host.handleChannelMessage(ChannelMessage.State(ConnectionState.Online))
            runCurrent()

            advanceTimeBy(500L)
            runCurrent()

            assertEquals(3, channel.count("sessions.list"))
            assertTrue(host.hasLiveListsSnapshot)
            assertEquals(listOf("s-resumed"), host.state.value.sessions.map { it.id })
        } finally {
            host.stop()
        }
    }

    @Test
    fun `agent removed invalidates agents and options only while preserving clean sessions projects tasks and bots`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val round1AgentsGate = CompletableDeferred<List<AgentStatus>>()
        val round2AgentsGate = CompletableDeferred<List<AgentStatus>>()
        val round2OptionsGate = CompletableDeferred<List<AgentOptions>>()

        val channel = ControlledHostChannel()
            .handle("sessions.list") { _, _ -> KettuJson.encodeToJsonElement(listOf(sampleSession("s-1"))) }
            .handle("projects.list") { _, _ -> KettuJson.encodeToJsonElement(listOf(sampleProject())) }
            .handle("tasks.list") { _, _ -> KettuJson.encodeToJsonElement(listOf(sampleTask())) }
            .handle("bots.list") { _, _ -> KettuJson.encodeToJsonElement(BotList(bots = listOf(sampleBot()))) }
            .handle("agents.list") { call, _ ->
                val list = when (call) {
                    1 -> round1AgentsGate.await()
                    2 -> round2AgentsGate.await()
                    else -> emptyList()
                }
                KettuJson.encodeToJsonElement(list)
            }
            .handle("agents.options") { call, _ ->
                val list = when (call) {
                    1 -> listOf(AgentOptions(agentId = "removed-agent"))
                    2 -> round2OptionsGate.await()
                    else -> emptyList()
                }
                KettuJson.encodeToJsonElement(list)
            }

        val host = HostModel(
            knownHost = testKnownHost(),
            channel = channel,
            deviceCache = null,
            dispatcher = dispatcher,
        )
        try {
            runCurrent()
            // Emit agent.removed during round 1; both AGENTS and OPTIONS must retry, while other domains apply immediately.
            channel.emitEvent(
                "agent.removed",
                buildJsonObject {
                    put("type", "agent.removed")
                    put("agentId", "removed-agent")
                },
            )
            runCurrent()
            round1AgentsGate.complete(listOf(sampleAgent(id = "removed-agent", name = "Removed")))
            runCurrent()

            assertEquals(1, channel.count("sessions.list"))
            assertEquals(1, channel.count("projects.list"))
            assertEquals(1, channel.count("tasks.list"))
            assertEquals(1, channel.count("bots.list"))
            assertEquals(2, channel.count("agents.list"))
            assertEquals(2, channel.count("agents.options"))
            assertEquals(listOf("s-1"), host.state.value.sessions.map { it.id })
            assertTrue(host.state.value.agents.isEmpty())
            assertTrue(host.state.value.agentOptions.isEmpty())
            assertFalse(host.hasLiveListsSnapshot)

            round2AgentsGate.complete(listOf(sampleAgent(id = "claude-code", name = "Claude Code")))
            round2OptionsGate.complete(listOf(AgentOptions(agentId = "claude-code")))
            runCurrent()

            assertTrue(host.hasLiveListsSnapshot)
            assertEquals(listOf("claude-code"), host.state.value.agents.map { it.id })
            assertEquals(listOf("claude-code"), host.state.value.agentOptions.map { it.agentId })
        } finally {
            host.stop()
        }
    }
}
