package sh.kettu.android.ui.home

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.projects.hasProjectSwitcherMenu
import sh.kettu.android.ui.projects.resolveProjectPageTarget
import sh.kettu.android.ui.projects.sameProjectPathTarget
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.int
import sh.kettu.kit.core.jsonObj
import sh.kettu.kit.core.obj
import sh.kettu.kit.core.str
import sh.kettu.kit.model.AgentOptions
import sh.kettu.kit.model.AgentStatus
import sh.kettu.kit.model.ArchivedProjectFilter
import sh.kettu.kit.model.ArchivedSessionsModel
import sh.kettu.kit.model.BotList
import sh.kettu.kit.model.HomeProjectLayout
import sh.kettu.kit.model.HomeProjectSort
import sh.kettu.kit.model.HostModelProvider
import sh.kettu.kit.model.NoProject
import sh.kettu.kit.model.PinScope
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.ProjectRepository
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.SessionWorktree
import sh.kettu.kit.model.TaskSummary
import sh.kettu.kit.remote.ChannelMessage
import sh.kettu.kit.remote.ClientInfo
import sh.kettu.kit.remote.ConnectionState
import sh.kettu.kit.remote.DirectAddress
import sh.kettu.kit.remote.HostReach
import sh.kettu.kit.remote.HostRelay
import sh.kettu.kit.remote.KnownHost
import sh.kettu.kit.remote.MemoryTransport
import sh.kettu.kit.remote.NoiseChannel
import sh.kettu.kit.remote.NoiseHandshake
import sh.kettu.kit.remote.NoiseKeyPair
import sh.kettu.kit.remote.NoisePattern
import sh.kettu.kit.remote.PROTOCOL_VERSION
import sh.kettu.kit.remote.Relay
import sh.kettu.kit.remote.RelaySocket
import sh.kettu.kit.remote.RelaySocketClosedException
import sh.kettu.kit.remote.RelaySocketMessage
import sh.kettu.kit.remote.RemoteChannel
import sh.kettu.kit.remote.pongMessage
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class HomeProjectsCompletenessTest {

    private class ScriptedHostChannel : HostChannel {
        private val _events = MutableSharedFlow<HostEvent>(replay = 0, extraBufferCapacity = 64)
        override val events: Flow<HostEvent> = _events

        val callCounts = ConcurrentHashMap<String, AtomicInteger>()
        private val handlers = ConcurrentHashMap<String, suspend (Int, JsonObject) -> JsonElement?>()

        fun handle(method: String, handler: suspend (callIndex: Int, params: JsonObject) -> JsonElement?): ScriptedHostChannel {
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
                "sessions.show", "sessions.watch", "sessions.unwatch" -> buildJsonObject {}
                "workflows.suggestions" -> buildJsonArray {}
                else -> JsonNull
            }
        }
    }

    private fun host(
        name: String,
        keyByte: Byte,
        channel: HostChannel = ScriptedHostChannel(),
        dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Unconfined,
    ): HostModel = HostModel(
        knownHost = KnownHost(
            name = name,
            publicKey = ByteArray(32) { keyByte },
        ),
        channel = channel,
        deviceCache = null,
        dispatcher = dispatcher,
    )

    private fun hostState(
        host: HostModel,
        projects: List<Project> = emptyList(),
        sessions: List<SessionSummary> = emptyList(),
        noProject: NoProject? = null,
    ): HostUiState = HostUiState(
        id = host.id,
        name = host.knownHost.name,
        linkVisual = HostLinkVisual.Online,
        projects = projects,
        sessions = sessions,
        noProject = noProject,
        loaded = true,
    )

    private fun session(
        id: String,
        projectPath: String,
        archivedAt: Double? = null,
        worktree: SessionWorktree? = null,
        pinnedAt: Double? = null,
        pinScope: PinScope? = null,
        updatedAt: Double = 2_000.0,
    ): SessionSummary = SessionSummary(
        id = id,
        agentId = "codex",
        projectPath = projectPath,
        title = "Session $id",
        status = SessionStatus.READY,
        origin = SessionOrigin.USER,
        archivedAt = archivedAt,
        worktree = worktree,
        pinnedAt = pinnedAt,
        pinScope = pinScope,
        createdAt = 1_000.0,
        updatedAt = updatedAt,
    )

    @Test
    fun `projects with no sessions ever opened are shown by default and counted when empty hidden`() {
        val h = host("Desk", 1)
        try {
            val active = Project(path = "/work/active", name = "active", lastOpenedAt = 2_000.0)
            val neverOpened = Project(path = "/work/fresh", name = "fresh", lastOpenedAt = 1_000.0)
            val st = hostState(
                h,
                projects = listOf(active, neverOpened),
                sessions = listOf(session("s1", "/work/active")),
            )

            val shown = HomeProjectsSnapshot.build(
                hostPairs = listOf(h to st),
                several = false,
                layout = HomeProjectLayout.COMPUTER,
                sort = HomeProjectSort.CUSTOM,
                showEmpty = true,
                flatOrder = emptyList(),
            )
            assertEquals(listOf("/work/active", "/work/fresh"), shown.flatItems.mapNotNull { it.project?.path })
            assertEquals(2, shown.visibleProjectCount)
            assertEquals(0, shown.hiddenEmptyCount)

            val hidden = HomeProjectsSnapshot.build(
                hostPairs = listOf(h to st),
                several = false,
                layout = HomeProjectLayout.COMPUTER,
                sort = HomeProjectSort.CUSTOM,
                showEmpty = false,
                flatOrder = emptyList(),
            )
            assertEquals(listOf("/work/active"), hidden.flatItems.mapNotNull { it.project?.path })
            assertEquals(1, hidden.hiddenEmptyCount)
        } finally {
            h.stop()
        }
    }

    @Test
    fun `projects with only archived sessions stay visible by default and keep archived count`() {
        val h = host("Desk", 2)
        try {
            val archivedOnly = Project(path = "/work/legacy", name = "legacy", lastOpenedAt = 2_000.0)
            val st = hostState(
                h,
                projects = listOf(archivedOnly),
                sessions = listOf(session("s-arch", "/work/legacy", archivedAt = 3_000.0)),
            )

            val snapshot = HomeProjectsSnapshot.build(
                hostPairs = listOf(h to st),
                several = false,
                layout = HomeProjectLayout.COMPUTER,
                sort = HomeProjectSort.CUSTOM,
                showEmpty = true,
                flatOrder = emptyList(),
            )
            val row = snapshot.flatItems.single()
            assertEquals("/work/legacy", row.project?.path)
            assertEquals(1, row.archivedCount)
            assertTrue(row.nodes.isEmpty())
        } finally {
            h.stop()
        }
    }

    @Test
    fun `same project name and identical path across multiple computers stay distinct in grouped and flat layouts`() {
        val mac = host("MacBook", 3)
        val linux = host("Workstation", 4)
        try {
            val sharedPath = "/workspace/kettu"
            val macState = hostState(
                mac,
                projects = listOf(Project(path = sharedPath, name = "kettu", lastOpenedAt = 3_000.0)),
                sessions = listOf(session("s-mac", sharedPath, updatedAt = 3_000.0)),
            )
            val linuxState = hostState(
                linux,
                projects = listOf(Project(path = sharedPath, name = "kettu", lastOpenedAt = 2_000.0)),
                sessions = listOf(session("s-linux", sharedPath, updatedAt = 2_000.0)),
            )

            for (layout in HomeProjectLayout.entries) {
                for (sort in HomeProjectSort.entries) {
                    val snapshot = HomeProjectsSnapshot.build(
                        hostPairs = listOf(mac to macState, linux to linuxState),
                        several = true,
                        layout = layout,
                        sort = sort,
                        showEmpty = true,
                        flatOrder = emptyList(),
                    )
                    assertEquals(2, snapshot.visibleProjectCount, "layout=$layout sort=$sort")
                    val displayedHostIds = snapshot.allDisplayedItems.map { it.host.id }.toSet()
                    assertEquals(setOf(mac.id, linux.id), displayedHostIds, "layout=$layout sort=$sort")
                }
            }
        } finally {
            mac.stop()
            linux.stop()
        }
    }

    @Test
    fun `project with only worktree sessions stays visible and non-empty`() {
        val h = host("Desk", 5)
        try {
            val repo = Project(path = "/work/app", name = "app", lastOpenedAt = 2_000.0)
            val wtSession = session(
                id = "s-wt",
                projectPath = "/work/app",
                worktree = SessionWorktree(
                    path = "/work/app/.worktrees/feat-x",
                    branch = "feat-x",
                    base = "dev",
                    baseOid = "0123456789abcdef0123456789abcdef01234567",
                    state = "ready",
                ),
            )
            val st = hostState(h, projects = listOf(repo), sessions = listOf(wtSession))

            val snapshot = HomeProjectsSnapshot.build(
                hostPairs = listOf(h to st),
                several = false,
                layout = HomeProjectLayout.COMPUTER,
                sort = HomeProjectSort.CUSTOM,
                showEmpty = false,
                flatOrder = emptyList(),
            )
            val row = snapshot.flatItems.single()
            assertEquals("/work/app", row.project?.path)
            assertEquals(listOf("s-wt"), row.nodes.map { it.parentId })
            assertFalse(row.isEmptyProject)
        } finally {
            h.stop()
        }
    }

    @Test
    fun `sessions in secondary folders, nested repos, or non-canonical Windows paths attach to their project`() {
        val h = host("WinBox", 6)
        try {
            val multiFolder = Project(
                path = """C:\Users\Dev\MainApp""",
                name = "MainApp",
                folders = listOf("""C:\Users\Dev\MainApp""", """C:\Users\Dev\SharedLib"""),
                repositories = listOf(
                    ProjectRepository(path = """C:\Users\Dev\MainApp""", name = "MainApp", source = "root", git = true),
                    ProjectRepository(
                        path = """C:\Users\Dev\MainApp\packages\nested""",
                        name = "nested",
                        source = "discovered",
                        git = true,
                    ),
                ),
                lastOpenedAt = 2_000.0,
            )
            val secondaryJson = buildJsonObject {
                put("id", "s-secondary")
                put("agentId", "codex")
                put("projectPath", """C:\Users\Dev\SharedLib""")
                put("projectOwner", """C:\Users\Dev\MainApp""")
                put("status", "ready")
                put("createdAt", 1_000.0)
                put("updatedAt", 3_000.0)
            }
            val nestedWorktreeJson = buildJsonObject {
                put("id", "s-nested-wt")
                put("agentId", "codex")
                put("projectPath", """c:/users/dev/mainapp/packages/nested/""")
                put("status", "ready")
                put("worktree", buildJsonObject {
                    put("path", """C:\Users\Dev\MainApp\.worktrees\wt-1""")
                    put("branch", "feat/nested")
                    put("base", "main")
                    put("baseOid", "0123456789abcdef0123456789abcdef01234567")
                    put("state", "ready")
                })
                put("createdAt", 1_100.0)
                put("updatedAt", 4_000.0)
            }
            val secondarySession = KettuJson.decodeFromJsonElement<SessionSummary>(secondaryJson)
            val nestedSession = KettuJson.decodeFromJsonElement<SessionSummary>(nestedWorktreeJson)
            val st = hostState(
                h,
                projects = listOf(multiFolder),
                sessions = listOf(secondarySession, nestedSession),
            )

            // Even with Show empty projects OFF, the project must stay visible with both sessions attached.
            val snapshot = HomeProjectsSnapshot.build(
                hostPairs = listOf(h to st),
                several = false,
                layout = HomeProjectLayout.COMPUTER,
                sort = HomeProjectSort.CUSTOM,
                showEmpty = false,
                flatOrder = emptyList(),
            )
            assertEquals(1, snapshot.flatItems.size)
            val row = snapshot.flatItems.single()
            assertEquals("""C:\Users\Dev\MainApp""", row.project?.path)
            assertEquals(setOf("s-secondary", "s-nested-wt"), row.nodes.map { it.parentId }.toSet())
            assertFalse(row.isEmptyProject)
        } finally {
            h.stop()
        }
    }

    @Test
    fun `sessions arriving before projects list or outside active projects still appear on Home matching All sessions`() {
        val h = host("Desk", 7)
        try {
            // Case 1: sessions arrived before projects.list returned (state.projects is still empty).
            val beforeProjectsState = hostState(
                h,
                projects = emptyList(),
                sessions = listOf(
                    session("s-alpha", "/work/alpha", updatedAt = 3_000.0),
                    session("s-beta", "/work/beta", updatedAt = 2_000.0),
                ),
            )
            val beforeSnapshot = HomeProjectsSnapshot.build(
                hostPairs = listOf(h to beforeProjectsState),
                several = false,
                layout = HomeProjectLayout.COMPUTER,
                sort = HomeProjectSort.CUSTOM,
                showEmpty = true,
                flatOrder = emptyList(),
            )
            assertEquals(
                setOf("/work/alpha", "/work/beta"),
                beforeSnapshot.flatItems.mapNotNull { it.project?.path }.toSet(),
            )
            assertEquals(2, beforeSnapshot.visibleProjectCount)

            // Case 2: projects.list arrived with alpha + empty gamma, while beta has a live session
            // (e.g. unregistered folder or archived project with an active session visible in All sessions).
            val archivedBeta = Project(path = "/work/beta", name = "Beta Custom", archivedAt = 1_500.0)
            val afterProjectsState = hostState(
                h,
                projects = listOf(
                    Project(path = "/work/alpha", name = "Alpha", lastOpenedAt = 3_000.0),
                    Project(path = "/work/gamma", name = "Gamma", lastOpenedAt = 1_000.0),
                    archivedBeta,
                ),
                sessions = listOf(
                    session("s-alpha", "/work/alpha", updatedAt = 3_000.0),
                    session("s-beta", "/work/beta", updatedAt = 2_000.0),
                ),
            )
            val afterSnapshot = HomeProjectsSnapshot.build(
                hostPairs = listOf(h to afterProjectsState),
                several = false,
                layout = HomeProjectLayout.COMPUTER,
                sort = HomeProjectSort.CUSTOM,
                showEmpty = true,
                flatOrder = emptyList(),
            )
            assertEquals(
                setOf("/work/alpha", "/work/beta", "/work/gamma"),
                afterSnapshot.flatItems.mapNotNull { it.project?.path }.toSet(),
            )
            assertEquals(
                "Beta Custom",
                afterSnapshot.flatItems.first { it.project?.path == "/work/beta" }.displayName,
            )
        } finally {
            h.stop()
        }
    }

    @Test
    fun `project whose only live session is pinned to Pinned is not hidden when hiding empty projects`() {
        val h = host("Desk", 8)
        try {
            val proj = Project(path = "/work/pinned-sess", name = "pinned-sess", lastOpenedAt = 2_000.0)
            val pinnedSession = session(
                id = "s-pin",
                projectPath = "/work/pinned-sess",
                pinnedAt = 3_000.0,
                pinScope = PinScope.SIDEBAR,
            )
            val st = hostState(
                h,
                projects = listOf(proj),
                sessions = listOf(pinnedSession),
                noProject = NoProject(sidebarPins = true),
            )

            val snapshot = HomeProjectsSnapshot.build(
                hostPairs = listOf(h to st),
                several = false,
                layout = HomeProjectLayout.COMPUTER,
                sort = HomeProjectSort.CUSTOM,
                showEmpty = false,
                flatOrder = emptyList(),
            )
            assertEquals(listOf("s-pin"), snapshot.pinned.nodes.map { it.parentId })
            assertEquals(listOf("/work/pinned-sess"), snapshot.flatItems.mapNotNull { it.project?.path })
            assertEquals(0, snapshot.hiddenEmptyCount)
        } finally {
            h.stop()
        }
    }

    @Test
    fun `projects and sessions arriving in either order and transient projects list failure converge to full project list`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val projectsGate = CompletableDeferred<List<Project>>()
        val sessionsGate = CompletableDeferred<List<SessionSummary>>()

        // 1) projects.list arrives BEFORE sessions.list on cold connect.
        val channelProjectsFirst = ScriptedHostChannel()
            .handle("projects.list") { _, _ -> KettuJson.encodeToJsonElement(projectsGate.await()) }
            .handle("sessions.list") { _, _ -> KettuJson.encodeToJsonElement(sessionsGate.await()) }

        val hostProjectsFirst = host("HostA", 9, channel = channelProjectsFirst, dispatcher = dispatcher)
        try {
            runCurrent()
            projectsGate.complete(
                listOf(
                    Project(path = "/work/a", name = "A"),
                    Project(path = "/work/empty", name = "Empty"),
                ),
            )
            runCurrent()
            sessionsGate.complete(listOf(session("s-a", "/work/a")))
            runCurrent()

            val snap = HomeProjectsSnapshot.build(
                hostPairs = listOf(hostProjectsFirst to hostProjectsFirst.state.value),
                several = false,
                layout = HomeProjectLayout.COMPUTER,
                sort = HomeProjectSort.CUSTOM,
                showEmpty = true,
                flatOrder = emptyList(),
            )
            assertEquals(listOf("/work/a", "/work/empty"), snap.flatItems.mapNotNull { it.project?.path })
            assertEquals(listOf("s-a"), snap.flatItems.first { it.project?.path == "/work/a" }.nodes.map { it.parentId })
        } finally {
            hostProjectsFirst.stop()
        }

        // 2) sessions.list succeeds while projects.list fails transiently on round 1 -> must retry and recover empty projects too.
        val channelProjectsFailsOnce = ScriptedHostChannel()
            .handle("sessions.list") { _, _ ->
                KettuJson.encodeToJsonElement(listOf(session("s-live", "/work/live")))
            }
            .handle("projects.list") { call, _ ->
                if (call == 1) throw RuntimeException("transient projects.list timeout")
                KettuJson.encodeToJsonElement(
                    listOf(
                        Project(path = "/work/live", name = "Live"),
                        Project(path = "/work/empty-only", name = "EmptyOnly"),
                    ),
                )
            }

        val hostRetry = host("HostB", 10, channel = channelProjectsFailsOnce, dispatcher = dispatcher)
        try {
            runCurrent()
            advanceTimeBy(1_000L)
            runCurrent()

            assertTrue(channelProjectsFailsOnce.count("projects.list") >= 2)
            assertTrue(hostRetry.hasLiveListsSnapshot)
            assertEquals(
                listOf("/work/live", "/work/empty-only"),
                hostRetry.state.value.projects.map { it.path },
            )
        } finally {
            hostRetry.stop()
        }
    }

    @Test
    fun `simultaneous LAN and relay routes preserve all projects across route move`() = runBlocking<Unit> {
        val hostKey = NoiseKeyPair.generate()
        val deviceKey = NoiseKeyPair.generate()
        val directAddr = DirectAddress("127.0.0.1", 42420)
        val relayOrigin = "https://relay.example.test"
        val relayId = Relay.hostId(hostKey.publicKey)
        val serverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        val expectedProjects = listOf(
            Project(path = "/work/p1", name = "p1", lastOpenedAt = 3_000.0),
            Project(path = "/work/p2", name = "p2", lastOpenedAt = 2_000.0),
            Project(path = "/work/p3-empty", name = "p3-empty", lastOpenedAt = 1_000.0),
        )
        val expectedSessions = listOf(
            session("s1", "/work/p1", updatedAt = 3_000.0),
            session("s2", "/work/p2", updatedAt = 2_000.0),
        )

        val directGate = CompletableDeferred<Unit>()
        fun serveHostTransport(transport: MemoryTransport, direct: Boolean) {
            serverScope.launch {
                try {
                    val hs = NoiseHandshake(
                        pattern = NoisePattern.IK,
                        role = NoiseHandshake.Role.Responder { true },
                        staticKey = hostKey,
                    )
                    hs.readMessage(transport.receive())
                    if (!direct) delay(250L)
                    transport.send(hs.writeMessage())
                    val ch = NoiseChannel(hs.split())
                    fun sendJson(obj: JsonObject) {
                        for (frame in ch.seal(NoiseChannel.Message.Json(obj))) transport.send(frame)
                    }
                    val hello = ch.open(transport.receive()) as NoiseChannel.Message.Json
                    val isResume = hello.value.obj("resume") != null
                    val welcome = LinkedHashMap<String, JsonElement>()
                    welcome["type"] = JsonPrimitive("welcome")
                    welcome["protocol"] = JsonPrimitive(PROTOCOL_VERSION)
                    welcome["host"] = jsonObj("name" to "DualHost", "platform" to "macos", "version" to "0.1.90")
                    welcome["features"] = JsonArray(emptyList())
                    welcome["terminal"] = JsonPrimitive(false)
                    welcome["addresses"] = JsonArray(listOf(jsonObj("host" to directAddr.host, "port" to directAddr.port)))
                    welcome["resume"] = JsonPrimitive("tok_dual")
                    if (isResume) welcome["resumed"] = jsonObj("request" to 0)
                    sendJson(JsonObject(welcome))

                    while (true) {
                        val msg = ch.open(transport.receive()) as? NoiseChannel.Message.Json ?: continue
                        when (msg.value.str("type")) {
                            "ping" -> sendJson(pongMessage())
                            "request" -> {
                                val wireId = msg.value.int("id")!!
                                val result: JsonElement = when (msg.value.str("method")) {
                                    "sessions.list" -> KettuJson.encodeToJsonElement(expectedSessions)
                                    "projects.list" -> KettuJson.encodeToJsonElement(expectedProjects)
                                    "projects.noProject" -> KettuJson.encodeToJsonElement(NoProject())
                                    "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                                    "agents.options" -> KettuJson.encodeToJsonElement(emptyList<AgentOptions>())
                                    "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
                                    "bots.list" -> KettuJson.encodeToJsonElement(BotList.EMPTY)
                                    "providers.list" -> KettuJson.encodeToJsonElement(emptyList<HostModelProvider>())
                                    "agentProviders.listAll" -> buildJsonObject {}
                                    else -> JsonNull
                                }
                                sendJson(jsonObj("type" to "response", "id" to wireId, "result" to result))
                            }
                        }
                    }
                } catch (_: Throwable) {
                }
            }
        }

        val known = KnownHost(
            name = "DualHost",
            publicKey = hostKey.publicKey,
            addresses = listOf(directAddr),
            relay = HostRelay(id = relayId, urls = listOf(relayOrigin)),
        )
        val remote = RemoteChannel(
            host = known,
            client = ClientInfo(version = "0.0.42"),
            deviceKey = { deviceKey },
            relay = RemoteChannel.RelayAccess(
                main = relayOrigin,
                token = { "tok" },
                open = { _, _ ->
                    val (cMem, sMem) = MemoryTransport.pair()
                    serveHostTransport(sMem, direct = false)
                    object : RelaySocket {
                        private var joinedSent = false
                        override suspend fun open() = Unit
                        override fun send(message: RelaySocketMessage) {
                            when (message) {
                                is RelaySocketMessage.Text -> Unit
                                is RelaySocketMessage.Data -> cMem.send(message.data)
                            }
                        }
                        override suspend fun receive(): RelaySocketMessage {
                            if (!joinedSent) {
                                joinedSent = true
                                return RelaySocketMessage.Text("""{"type":"joined"}""")
                            }
                            return try {
                                RelaySocketMessage.Data(cMem.receive())
                            } catch (_: Throwable) {
                                throw RelaySocketClosedException(1000)
                            }
                        }
                        override suspend fun drained(below: Int) = cMem.drained(below)
                        override fun close() = cMem.close()
                    }
                },
            ),
            timing = RemoteChannel.Timing(attemptMs = 3_000L, compareAfterMs = 60_000L),
            connect = {
                // Hold the initial direct dial until unlocked so Relay connects first without
                // placing the LAN address on failure cooldown, then route move switches to Direct.
                directGate.await()
                val (cMem, sMem) = MemoryTransport.pair()
                serveHostTransport(sMem, direct = true)
                cMem
            },
        )
        val hostModel = HostModel(known, remote, deviceCache = null, dispatcher = Dispatchers.Unconfined)
        try {
            remote.start()
            withTimeout(10_000L) {
                hostModel.state.first {
                    it.linkVisual == HostLinkVisual.Online &&
                        it.projects.size == 3 &&
                        hostModel.hasLiveListsSnapshot
                }
            }
            delay(50L)
            assertTrue(remote.reachState.value is HostReach.Relay)

            // Unlock LAN and trigger path comparison to switch from Relay to LAN while online.
            directGate.complete(Unit)
            remote.comparePaths()
            withTimeout(10_000L) {
                remote.reachState.first { it is HostReach.Direct }
            }
            delay(100L)

            val snap = HomeProjectsSnapshot.build(
                hostPairs = listOf(hostModel to hostModel.state.value),
                several = false,
                layout = HomeProjectLayout.COMPUTER,
                sort = HomeProjectSort.CUSTOM,
                showEmpty = true,
                flatOrder = emptyList(),
            )
            assertEquals(listOf("/work/p1", "/work/p2", "/work/p3-empty"), snap.flatItems.mapNotNull { it.project?.path })
            assertEquals(3, snap.visibleProjectCount)
        } finally {
            hostModel.stop()
            serverScope.cancel()
        }
    }

    @Test
    fun `more projects than a single screen are all kept without truncation`() {
        val h1 = host("MacBook", 11)
        val h2 = host("LinuxBox", 12)
        try {
            val p1 = (1..18).map { i -> Project(path = "/mac/proj-$i", name = "mac-proj-$i", lastOpenedAt = i * 1_000.0) }
            val p2 = (1..16).map { i -> Project(path = "/linux/proj-$i", name = "linux-proj-$i", lastOpenedAt = i * 1_000.0) }
            val s1 = hostState(h1, projects = p1, sessions = listOf(session("s-m1", "/mac/proj-1")))
            val s2 = hostState(h2, projects = p2, sessions = listOf(session("s-l1", "/linux/proj-1")))

            val grouped = HomeProjectsSnapshot.build(
                hostPairs = listOf(h1 to s1, h2 to s2),
                several = true,
                layout = HomeProjectLayout.COMPUTER,
                sort = HomeProjectSort.CUSTOM,
                showEmpty = true,
                flatOrder = emptyList(),
            )
            assertEquals(34, grouped.visibleProjectCount)
            assertEquals(34, grouped.allDisplayedItems.size)
            assertEquals(18, grouped.groups[0].items.size)
            assertEquals(16, grouped.groups[1].items.size)

            val flat = HomeProjectsSnapshot.build(
                hostPairs = listOf(h1 to s1, h2 to s2),
                several = true,
                layout = HomeProjectLayout.FLAT,
                sort = HomeProjectSort.CUSTOM,
                showEmpty = true,
                flatOrder = emptyList(),
            )
            assertEquals(34, flat.visibleProjectCount)
            assertEquals(34, flat.flatItems.size)
        } finally {
            h1.stop()
            h2.stop()
        }
    }

    @Test
    fun `unregistered fallback project rows disable host project actions and open safely in ProjectPage`() {
        val h = host("Ubuntu", 13)
        try {
            val activeProject = Project(path = "/work/quantdesk", name = "quantdesk", lastOpenedAt = 3_000.0)
            val archivedProject = Project(
                path = "/work/legacy",
                name = "Legacy",
                archivedAt = 1_500.0,
                lastOpenedAt = 1_500.0,
            )
            val scratchSession = SessionSummary(
                id = "s-scratch",
                agentId = "codex",
                projectPath = "/home/demo/.local/share/kettu/scratch/scratch-2026-12-30-a1b2c3",
                scratch = true,
                title = "Scratch",
                status = SessionStatus.READY,
                origin = SessionOrigin.USER,
                createdAt = 1_000.0,
                updatedAt = 1_800.0,
            )
            val state = hostState(
                h,
                projects = listOf(activeProject, archivedProject),
                sessions = listOf(
                    scratchSession,
                    session("s-active", "/work/quantdesk", updatedAt = 3_000.0),
                    session("s-archived", "/work/legacy", updatedAt = 2_500.0),
                    session("s-unreg", "/work/cli-tools", updatedAt = 2_000.0),
                ),
            )

            val rows = HomeProject.rowsForHost(h, state)
            val noProjectRow = rows.first { it.project == null }
            val activeRow = rows.first { it.project?.path == "/work/quantdesk" }
            val archivedFallbackRow = rows.first { it.project?.path == "/work/legacy" }
            val unregisteredFallbackRow = rows.first { it.project?.path == "/work/cli-tools" }

            assertFalse(noProjectRow.isRegisteredProject)
            assertFalse(noProjectRow.isArchivedOnHost)
            assertFalse(noProjectRow.canManageRegisteredProject)
            assertFalse(noProjectRow.canArchiveRegisteredProject)
            assertTrue(noProjectRow.canStartSession)
            assertFalse(noProjectRow.canReorderOnHost)
            assertTrue(noProjectRow.canPinOrSortOnHost)

            assertTrue(activeRow.isRegisteredProject)
            assertFalse(activeRow.isArchivedOnHost)
            assertTrue(activeRow.canManageRegisteredProject)
            assertTrue(activeRow.canArchiveRegisteredProject)
            assertTrue(activeRow.canStartSession)
            assertTrue(activeRow.canReorderOnHost)
            assertTrue(activeRow.canPinOrSortOnHost)

            assertTrue(archivedFallbackRow.isRegisteredProject)
            assertTrue(archivedFallbackRow.isArchivedOnHost)
            assertTrue(archivedFallbackRow.canManageRegisteredProject)
            assertFalse(archivedFallbackRow.canArchiveRegisteredProject)
            assertFalse(archivedFallbackRow.canStartSession)
            assertFalse(archivedFallbackRow.canReorderOnHost)
            assertTrue(archivedFallbackRow.canPinOrSortOnHost)

            assertFalse(unregisteredFallbackRow.isRegisteredProject)
            assertFalse(unregisteredFallbackRow.isArchivedOnHost)
            assertFalse(unregisteredFallbackRow.canManageRegisteredProject)
            assertFalse(unregisteredFallbackRow.canArchiveRegisteredProject)
            assertFalse(unregisteredFallbackRow.canStartSession)
            assertFalse(unregisteredFallbackRow.canReorderOnHost)
            assertFalse(unregisteredFallbackRow.canPinOrSortOnHost)

            // Opening the unregistered fallback row keeps its folder name and live sessions
            // instead of misreporting "This project is gone".
            val fallbackTarget = resolveProjectPageTarget(h, state, rows, "/work/cli-tools")
            assertNull(fallbackTarget.registeredProject)
            assertEquals("cli-tools", fallbackTarget.displayProject?.name)
            assertEquals("/work/cli-tools", fallbackTarget.canonicalPath)
            assertFalse(fallbackTarget.canStartSession)
            assertNull(fallbackTarget.newSessionProjectPath)
            assertEquals(listOf("s-unreg"), fallbackTarget.currentItem.nodes.map { it.parentId })
            assertFalse(fallbackTarget.isGone)
            assertFalse(fallbackTarget.isRegisteredProject)
            assertFalse(fallbackTarget.canArchiveProject)
            assertFalse(fallbackTarget.canSortOnHost)

            // Opening an archived registered project keeps management/remove available but hides Archive and New session.
            val archivedTarget = resolveProjectPageTarget(h, state, rows, "/work/legacy/")
            assertNotNull(archivedTarget.registeredProject)
            assertEquals("/work/legacy", archivedTarget.canonicalPath)
            assertFalse(archivedTarget.canArchiveProject)
            assertFalse(archivedTarget.canStartSession)
            assertNull(archivedTarget.newSessionProjectPath)
            assertFalse(archivedTarget.isGone)

            // Opening a registered project with a trailing slash resolves to the exact stored path
            // so NewSessionScreen's exact-equality check selects it instead of a more recent project.
            val otherRecent = Project(path = "/work/other", name = "other", lastOpenedAt = 9_000.0)
            val composerState = hostState(
                h,
                projects = listOf(activeProject, otherRecent),
                sessions = listOf(session("s-active", "/work/quantdesk", updatedAt = 3_000.0)),
            )
            val composerRows = HomeProject.rowsForHost(h, composerState)
            val registeredTarget = resolveProjectPageTarget(h, composerState, composerRows, "/work/quantdesk/")
            assertNotNull(registeredTarget.registeredProject)
            assertEquals("/work/quantdesk", registeredTarget.registeredProject?.path)
            assertEquals("/work/quantdesk", registeredTarget.canonicalPath)
            assertEquals("/work/quantdesk", registeredTarget.newSessionProjectPath)
            assertTrue(registeredTarget.canArchiveProject)
            assertFalse(registeredTarget.isGone)
            assertTrue(registeredTarget.isRegisteredProject)
            assertTrue(registeredTarget.canSortOnHost)
            val availableComposerPaths = composerState.projects
                .filterNot { it.missing || it.archivedAt != null }
                .map { it.path }
            assertTrue(registeredTarget.newSessionProjectPath in availableComposerPaths)
            assertFalse("/work/quantdesk/" in availableComposerPaths)

            // Opening a path that is neither registered nor backed by live nodes reports gone,
            // while keeping the header switcher enabled when even one other Home project exists.
            val singleOtherState = hostState(h, projects = listOf(activeProject))
            val singleOtherRows = HomeProject.rowsForHost(h, singleOtherState)
            val goneTarget = resolveProjectPageTarget(h, singleOtherState, singleOtherRows, "/work/deleted-proj")
            assertNull(goneTarget.registeredProject)
            assertNull(goneTarget.displayProject)
            assertNull(goneTarget.canonicalPath)
            assertNull(goneTarget.newSessionProjectPath)
            assertTrue(goneTarget.isGone)
            assertFalse(goneTarget.canSortOnHost)
            assertTrue(
                hasProjectSwitcherMenu(
                    switcherChoices = singleOtherRows,
                    activePath = "/work/deleted-proj",
                    registeredProject = goneTarget.registeredProject,
                ),
            )
            assertFalse(
                hasProjectSwitcherMenu(
                    switcherChoices = emptyList(),
                    activePath = "/work/deleted-proj",
                    registeredProject = goneTarget.registeredProject,
                ),
            )

            // Opening No project remains valid and sortable.
            val noProjectTarget = resolveProjectPageTarget(h, state, rows, null)
            assertNull(noProjectTarget.registeredProject)
            assertNull(noProjectTarget.displayProject)
            assertNull(noProjectTarget.newSessionProjectPath)
            assertFalse(noProjectTarget.isGone)
            assertTrue(noProjectTarget.canSortOnHost)

            // Normalized path equality handles trailing slashes and Windows slash/case variants.
            assertTrue(sameProjectPathTarget("/work/quantdesk/", "/work/quantdesk"))
            assertTrue(sameProjectPathTarget("""C:\Users\Dev\App\""", "c:/users/dev/app"))
            assertFalse(sameProjectPathTarget("/work/quantdesk", null))
            assertTrue(sameProjectPathTarget(null, null))
        } finally {
            h.stop()
        }
    }

    @Test
    fun `host project reorder helpers exclude archived and unregistered fallback rows`() {
        val projects = listOf(
            Project(path = "/work/a", name = "a"),
            Project(path = "/work/b", name = "b"),
            Project(path = "/work/archived", name = "archived", archivedAt = 1_000.0),
        )
        val hostId = "h1"

        // Moving an archived or unregistered fallback row is rejected.
        assertNull(
            resolveHostProjectMove(
                hostId = hostId,
                fromIndex = 2,
                toIndex = 0,
                initialIds = listOf("h1//work/a", "h1//work/b", "h1//work/archived"),
                finalIds = listOf("h1//work/archived", "h1//work/a", "h1//work/b"),
                projects = projects,
            ),
        )
        assertNull(
            resolveHostProjectMove(
                hostId = hostId,
                fromIndex = 2,
                toIndex = 0,
                initialIds = listOf("h1//work/a", "h1//work/b", "h1//work/unregistered"),
                finalIds = listOf("h1//work/unregistered", "h1//work/a", "h1//work/b"),
                projects = projects,
            ),
        )

        // Dropping an active project before an archived/unregistered neighbor skips those neighbors.
        assertEquals(
            HostProjectMove(movedPath = "/work/a", beforePath = "/work/b"),
            resolveHostProjectMove(
                hostId = hostId,
                fromIndex = 0,
                toIndex = 0,
                initialIds = listOf("h1//work/a", "h1//work/archived", "h1//work/unregistered", "h1//work/b"),
                finalIds = listOf("h1//work/a", "h1//work/archived", "h1//work/unregistered", "h1//work/b"),
                projects = projects,
            ),
        )
        assertEquals(
            HostProjectMove(movedPath = "/work/a", beforePath = null),
            resolveHostProjectMove(
                hostId = hostId,
                fromIndex = 0,
                toIndex = 1,
                initialIds = listOf("h1//work/a", "h1//work/b", "h1//work/archived"),
                finalIds = listOf("h1//work/b", "h1//work/a", "h1//work/archived"),
                projects = projects,
            ),
        )

        // Pinned bucket order retains only active registered projects and ignores foreign host prefixes.
        assertEquals(
            listOf("/work/b", "/work/a"),
            filterPinnedHostProjectOrder(
                hostId = hostId,
                finalIds = listOf("other//work/a", "h1/__none__", "h1//work/b", "h1//work/archived", "h1//work/unregistered", "h1//work/a/"),
                projects = projects,
            ),
        )

        // Out-of-range indices and foreign host IDs are rejected safely without throwing.
        assertNull(
            resolveHostProjectMove(
                hostId = hostId,
                fromIndex = -1,
                toIndex = 0,
                initialIds = listOf("h1//work/a"),
                finalIds = listOf("h1//work/a"),
                projects = projects,
            ),
        )
        assertNull(
            resolveHostProjectMove(
                hostId = hostId,
                fromIndex = 0,
                toIndex = 5,
                initialIds = listOf("h1//work/a"),
                finalIds = listOf("h1//work/a"),
                projects = projects,
            ),
        )
        assertNull(
            resolveHostProjectMove(
                hostId = hostId,
                fromIndex = 0,
                toIndex = 0,
                initialIds = listOf("other//work/a"),
                finalIds = listOf("other//work/a"),
                projects = projects,
            ),
        )
    }

    @Test
    fun `ArchivedSessionsModel filter matches every archived session counted by HomeProject archivedCount`() {
        val h = host("WinBox", 14)
        try {
            val multiFolder = Project(
                path = """C:\Users\Dev\MainApp""",
                name = "MainApp",
                folders = listOf("""C:\Users\Dev\MainApp""", """C:\Users\Dev\SharedLib"""),
                repositories = listOf(
                    ProjectRepository(
                        path = """C:\Users\Dev\MainApp\packages\nested""",
                        name = "nested",
                        source = "discovered",
                        git = true,
                    ),
                ),
            )
            val archivedPrimaryVariant = session("a-primary", """c:/users/dev/mainapp/""", archivedAt = 1_000.0)
            val archivedSecondary = KettuJson.decodeFromJsonElement<SessionSummary>(
                buildJsonObject {
                    put("id", "a-secondary")
                    put("agentId", "codex")
                    put("projectPath", """C:\Users\Dev\SharedLib""")
                    put("projectOwner", """C:\Users\Dev\MainApp""")
                    put("status", "ready")
                    put("archivedAt", 1_100.0)
                    put("createdAt", 900.0)
                    put("updatedAt", 1_100.0)
                },
            )
            val archivedRepo = session("a-repo", """C:\Users\Dev\MainApp\packages\nested""", archivedAt = 1_200.0)
            val archivedOwnerOnly = KettuJson.decodeFromJsonElement<SessionSummary>(
                buildJsonObject {
                    put("id", "a-owner")
                    put("agentId", "codex")
                    put("projectPath", """C:\Users\Dev\DetachedFolder""")
                    put("projectOwner", """c:/users/dev/mainapp/""")
                    put("status", "ready")
                    put("archivedAt", 1_300.0)
                    put("createdAt", 950.0)
                    put("updatedAt", 1_300.0)
                },
            )
            val archivedOther = session("a-other", """C:\Users\Dev\Other""", archivedAt = 1_400.0)
            val allArchived = listOf(
                archivedPrimaryVariant,
                archivedSecondary,
                archivedRepo,
                archivedOwnerOnly,
                archivedOther,
            )
            val state = HostUiState(
                id = h.id,
                name = h.knownHost.name,
                linkVisual = HostLinkVisual.Online,
                projects = listOf(multiFolder),
                sessions = allArchived,
                loaded = true,
            )

            val homeRow = HomeProject.rowsForHost(h, state).single()
            assertEquals(4, homeRow.archivedCount)

            val filtered = ArchivedSessionsModel.filter(
                sessions = allArchived,
                project = ArchivedProjectFilter.Project(multiFolder.path),
                agentId = null,
                query = "",
                projectName = { state.projectName(it) },
                agentName = { state.agentName(it) },
                projects = state.projects,
            )
            assertEquals(
                setOf("a-primary", "a-secondary", "a-repo", "a-owner"),
                filtered.map { it.id }.toSet(),
            )
            assertEquals(homeRow.archivedCount, filtered.size)

            // Gone-project route with trailing-slash variant still finds its archived sessions.
            val goneFiltered = ArchivedSessionsModel.filter(
                sessions = listOf(archivedOther),
                project = ArchivedProjectFilter.Project("""c:/users/dev/other/"""),
                agentId = null,
                query = "",
                projectName = { it },
                agentName = { it ?: "" },
                projects = emptyList(),
            )
            assertEquals(listOf("a-other"), goneFiltered.map { it.id })

            // Unmatched paths with slash variants and gone projectOwner collapse into one facet
            // whose count matches ArchivedSessionsModel.filter() 1:1.
            val goneSlashA = session("g-1", "/work/gone", archivedAt = 1_500.0)
            val goneSlashB = session("g-2", "/work/gone/", archivedAt = 1_600.0)
            val goneSubOwner = KettuJson.decodeFromJsonElement<SessionSummary>(
                buildJsonObject {
                    put("id", "g-3")
                    put("agentId", "codex")
                    put("projectPath", "/work/gone/sub")
                    put("projectOwner", "/work/gone/")
                    put("status", "ready")
                    put("archivedAt", 1_700.0)
                    put("createdAt", 1_000.0)
                    put("updatedAt", 1_700.0)
                },
            )
            val goneSessions = listOf(goneSlashB, goneSlashA, goneSubOwner)
            val goneFacets = ArchivedSessionsModel.projectFacets(
                sessions = goneSessions,
                projectName = { it.substringAfterLast('/') },
                projects = emptyList(),
            )
            assertEquals(1, goneFacets.size)
            assertEquals(ArchivedProjectFilter.Project("/work/gone"), goneFacets.single().filter)
            assertEquals(3, goneFacets.single().count)
            val goneFacetFiltered = ArchivedSessionsModel.filter(
                sessions = goneSessions,
                project = goneFacets.single().filter,
                agentId = null,
                query = "",
                projectName = { it },
                agentName = { it ?: "" },
                projects = emptyList(),
            )
            assertEquals(3, goneFacetFiltered.size)
            assertTrue(
                ArchivedSessionsModel.matchesProjectFilter(
                    active = ArchivedProjectFilter.Project("/work/gone/"),
                    candidate = goneFacets.single().filter,
                    projects = emptyList(),
                ),
            )
            assertTrue(
                ArchivedSessionsModel.matchesProjectFilter(
                    active = ArchivedProjectFilter.Project("""c:/users/dev/sharedlib/"""),
                    candidate = ArchivedProjectFilter.Project(multiFolder.path),
                    projects = state.projects,
                ),
            )

            // Active repo colliding with an archived project's primary path stays idempotent:
            // every facet count equals ArchivedSessionsModel.filter() for that facet.
            val activeParent = Project(
                path = "/work/app",
                name = "app",
                repositories = listOf(
                    ProjectRepository(
                        path = "/work/app/sub",
                        name = "sub",
                        source = "discovered",
                        git = true,
                    ),
                ),
            )
            val archivedSub = Project(
                path = "/work/app/sub",
                name = "sub",
                folders = listOf("/work/app/sub", "/work/shared"),
                archivedAt = 2_000.0,
            )
            val sharedSession = session("s-shared", "/work/shared", archivedAt = 2_100.0)
            val collisionProjects = listOf(activeParent, archivedSub)
            val collisionFacets = ArchivedSessionsModel.projectFacets(
                sessions = listOf(sharedSession),
                projectName = { it.substringAfterLast('/') },
                projects = collisionProjects,
            )
            assertEquals(1, collisionFacets.size)
            val collisionFacet = collisionFacets.single()
            assertEquals(1, collisionFacet.count)
            val collisionFiltered = ArchivedSessionsModel.filter(
                sessions = listOf(sharedSession),
                project = collisionFacet.filter,
                agentId = null,
                query = "",
                projectName = { it },
                agentName = { it ?: "" },
                projects = collisionProjects,
            )
            assertEquals(listOf("s-shared"), collisionFiltered.map { it.id })
        } finally {
            h.stop()
        }
    }

    @Test
    fun `archived multi-repo project indexes discovered repositories for live fallback rows`() {
        val h = host("RepoBox", 15)
        try {
            val archivedMultiRepo = Project(
                path = "/work/monorepo",
                name = "Monorepo",
                archivedAt = 5_000.0,
                repositories = listOf(
                    ProjectRepository(
                        path = "/work/monorepo/packages/subrepo",
                        name = "subrepo",
                        source = "discovered",
                        git = true,
                    ),
                ),
            )
            // Live sessions/tasks in primary path and inside the discovered repo without projectOwner
            // coalesce into a single archived fallback row, and Mark-as-read selects all of them.
            val liveInPrimary = session("s-primary", "/work/monorepo", updatedAt = 5_500.0)
            val unreadInRepo = KettuJson.decodeFromJsonElement<SessionSummary>(
                buildJsonObject {
                    put("id", "s-subrepo")
                    put("agentId", "codex")
                    put("projectPath", "/work/monorepo/packages/subrepo")
                    put("status", "ready")
                    put("attention", "unread")
                    put("createdAt", 5_800.0)
                    put("updatedAt", 6_000.0)
                },
            )
            val unreadTaskInRepo = KettuJson.decodeFromJsonElement<TaskSummary>(
                buildJsonObject {
                    put("id", "t-subrepo")
                    put("workflowId", "wf-1")
                    put("workflowName", "Workflow")
                    put("title", "Subrepo task")
                    put("projectPath", "/work/monorepo/packages/subrepo")
                    put("status", "done")
                    put("unread", true)
                    put("createdAt", 5_900.0)
                    put("updatedAt", 6_100.0)
                },
            )
            val state = HostUiState(
                id = h.id,
                name = h.knownHost.name,
                linkVisual = HostLinkVisual.Online,
                projects = listOf(archivedMultiRepo),
                sessions = listOf(liveInPrimary, unreadInRepo),
                tasks = listOf(unreadTaskInRepo),
                loaded = true,
            )

            val row = HomeProject.rowsForHost(h, state).single()
            assertEquals("Monorepo", row.project?.name)
            assertEquals(setOf("s-primary", "s-subrepo"), row.nodes.mapNotNull { it.session?.id }.toSet())
            assertEquals(listOf("t-subrepo"), row.nodes.mapNotNull { it.task?.id })
            assertEquals(listOf("s-subrepo"), row.unreadSessions.map { it.id })
            assertEquals(listOf("t-subrepo"), row.unreadTasks.map { it.id })
            val (unreadSessions, unreadTasks) = state.unreadIdsForProject(row.project?.path)
            assertEquals(listOf("s-subrepo"), unreadSessions)
            assertEquals(listOf("t-subrepo"), unreadTasks)
            assertTrue(row.isRegisteredProject)
            assertTrue(row.isArchivedOnHost)
            assertFalse(row.canStartSession)
            assertFalse(row.canArchiveRegisteredProject)
            assertFalse(row.canReorderOnHost)
        } finally {
            h.stop()
        }
    }

    @Test
    fun `single-host drag buckets exclude non-reorderable fallback rows while preserving display order`() {
        val h = host("DragBox", 16)
        try {
            val activeOne = Project(path = "/work/mid", name = "mid", movable = true)
            val activeTwo = Project(path = "/work/zeta", name = "zeta", movable = true)
            val archived = Project(path = "/work/archived", name = "archived", archivedAt = 1_000.0, movable = true)
            val stateSingleActive = HostUiState(
                id = h.id,
                name = h.knownHost.name,
                linkVisual = HostLinkVisual.Online,
                projects = listOf(activeTwo, archived),
                sessions = listOf(
                    session("s-arch", "/work/archived", updatedAt = 2_000.0),
                    session("s-unreg", "/work/alpha", updatedAt = 2_100.0),
                ),
                loaded = true,
            )
            // Name-sorted input places unregistered "alpha" and "archived" before registered "zeta".
            val nameSortedSingle = HomeProject.rowsForHost(h, stateSingleActive).sortedBy { it.sortName }
            val singleHostBuckets = partitionHomeProjectDragBuckets(nameSortedSingle, allowOfflineDrag = false)
            assertEquals(listOf("/work/zeta"), singleHostBuckets.unpinnedReorderable.map { it.project?.path })
            assertEquals(
                listOf("/work/alpha", "/work/archived", "/work/zeta"),
                singleHostBuckets.unpinnedAll.map { it.project?.path },
            )
            assertEquals(
                listOf("/work/alpha", "/work/archived", "/work/zeta"),
                mergeReorderedHomeProjectBucket(
                    allInBucket = singleHostBuckets.unpinnedAll,
                    reorderedDraggable = singleHostBuckets.unpinnedReorderable,
                    allowOfflineDrag = false,
                ).map { it.project?.path },
            )

            val flatBuckets = partitionHomeProjectDragBuckets(nameSortedSingle, allowOfflineDrag = true)
            assertEquals(3, flatBuckets.unpinnedReorderable.size)

            // With two active projects plus fixed rows in between, dragging swaps only active slots.
            val stateTwoActive = stateSingleActive.copy(projects = listOf(activeOne, activeTwo, archived))
            val nameSortedTwo = HomeProject.rowsForHost(h, stateTwoActive).sortedBy { it.sortName }
            val twoActiveBuckets = partitionHomeProjectDragBuckets(nameSortedTwo, allowOfflineDrag = false)
            assertEquals(
                listOf("/work/mid", "/work/zeta"),
                twoActiveBuckets.unpinnedReorderable.map { it.project?.path },
            )
            assertEquals(
                listOf("/work/alpha", "/work/archived", "/work/zeta", "/work/mid"),
                mergeReorderedHomeProjectBucket(
                    allInBucket = twoActiveBuckets.unpinnedAll,
                    reorderedDraggable = twoActiveBuckets.unpinnedReorderable.reversed(),
                    allowOfflineDrag = false,
                ).map { it.project?.path },
            )
        } finally {
            h.stop()
        }
    }

    @Test
    fun `cachedPermissionCount normalizes scope while respecting nested registered project ownership`() {
        fun waitingSession(
            id: String,
            projectPath: String,
            projectOwner: String? = null,
        ): SessionSummary = KettuJson.decodeFromJsonElement(
            buildJsonObject {
                put("id", id)
                put("agentId", "codex")
                put("projectPath", projectPath)
                if (projectOwner != null) put("projectOwner", projectOwner)
                put("status", "ready")
                put("permissionCount", 1)
                put("attention", "permission")
                put("createdAt", 1_000.0)
                put("updatedAt", 2_000.0)
            },
        )

        val posixProject = Project(
            path = "/work/app",
            name = "app",
            folders = listOf("/work/app", "/work/shared"),
            repositories = listOf(
                ProjectRepository(
                    path = "/work/app/packages/nested",
                    name = "nested",
                    source = "discovered",
                    git = true,
                ),
                ProjectRepository(
                    path = "/work/app/packages/registered-child",
                    name = "registered-child",
                    source = "discovered",
                    git = true,
                ),
            ),
        )
        val nestedRegistered = Project(
            path = "/work/app/packages/registered-child",
            name = "registered-child",
        )
        val winProject = Project(path = """C:\Work\WinApp""", name = "WinApp")
        val state = HostUiState(
            id = "h-perm",
            name = "PermBox",
            linkVisual = HostLinkVisual.Online,
            projects = listOf(posixProject, nestedRegistered, winProject),
            sessions = listOf(
                waitingSession("w-slash", "/work/app/"),
                waitingSession("w-folder", "/work/shared"),
                waitingSession("w-repo", "/work/app/packages/nested"),
                waitingSession("w-child-project", "/work/app/packages/registered-child"),
                waitingSession("w-owner", "/work/detached", projectOwner = "/work/app/"),
                waitingSession("w-win", """c:/work/winapp/"""),
                waitingSession("w-other", "/work/other"),
            ),
            loaded = true,
        )

        assertEquals(7, state.cachedPermissionCount())
        // w-child-project belongs to nestedRegistered, NOT posixProject, so it stays waiting-elsewhere for /work/app.
        assertEquals(4, state.cachedPermissionCount(inProject = "/work/app"))
        assertEquals(4, state.cachedPermissionCount(inProject = "/work/app/"))
        assertEquals(1, state.cachedPermissionCount(inProject = "/work/app/packages/registered-child"))
        assertEquals(1, state.cachedPermissionCount(inProject = """C:\Work\WinApp"""))
        assertEquals(1, state.cachedPermissionCount(inProject = "/work/other/"))
    }

    @Test
    fun `Home rows, archivedCount, permissionCount, and ProjectPage target agree across active-archived collisions`() {
        val h = host("ParityBox", 17)
        try {
            fun waitingSession(
                id: String,
                projectPath: String,
                projectOwner: String? = null,
            ): SessionSummary = KettuJson.decodeFromJsonElement(
                buildJsonObject {
                    put("id", id)
                    put("agentId", "codex")
                    put("projectPath", projectPath)
                    if (projectOwner != null) put("projectOwner", projectOwner)
                    put("status", "ready")
                    put("permissionCount", 1)
                    put("attention", "permission")
                    put("createdAt", 1_000.0)
                    put("updatedAt", 2_000.0)
                },
            )

            val activeParent = Project(
                path = "/work/a",
                name = "Parent A",
                repositories = listOf(
                    ProjectRepository(path = "/work/b", name = "b", source = "discovered", git = true),
                    ProjectRepository(path = "/work/child", name = "child", source = "discovered", git = true),
                ),
            )
            val activeChild = Project(path = "/work/child", name = "Child")
            val archivedB = Project(
                path = "/work/b",
                name = "Archived B",
                folders = listOf("/work/b", "/work/shared"),
                archivedAt = 1_000.0,
            )
            val archivedStandalone = Project(path = "/work/c", name = "Archived C", archivedAt = 1_500.0)
            // Duplicate normalized path where archived entry precedes active entry.
            val archivedDuplicateA = Project(path = "/work/a/", name = "Stale Archived A", archivedAt = 900.0)

            val waitingActiveOwnerOverArchivedPath = waitingSession(
                id = "w-owner-a",
                projectPath = "/work/c",
                projectOwner = "/work/a",
            )
            val waitingPromotedShared = waitingSession(
                id = "w-shared",
                projectPath = "/work/shared",
            )
            val archivedInChild = session("arch-child", "/work/child", archivedAt = 3_000.0)
            val archivedInPromoted = session("arch-shared", "/work/shared", archivedAt = 3_100.0)

            val state = HostUiState(
                id = h.id,
                name = h.knownHost.name,
                linkVisual = HostLinkVisual.Online,
                projects = listOf(archivedDuplicateA, archivedB, archivedStandalone, activeParent, activeChild),
                sessions = listOf(
                    waitingActiveOwnerOverArchivedPath,
                    waitingPromotedShared,
                    archivedInChild,
                    archivedInPromoted,
                ),
                loaded = true,
            )

            val rows = HomeProject.rowsForHost(h, state)
            val rowA = rows.first { it.project?.path == "/work/a" }
            val rowChild = rows.first { it.project?.path == "/work/child" }

            // Both waiting sessions land in active /work/a — no archived /work/b or /work/c fallback row is created.
            assertEquals(setOf("w-owner-a", "w-shared"), rowA.nodes.mapNotNull { it.session?.id }.toSet())
            assertTrue(rows.none { it.project?.path == "/work/b" || it.project?.path == "/work/c" })
            assertEquals(2, state.cachedPermissionCount(inProject = "/work/a"))
            assertEquals(0, state.cachedPermissionCount(inProject = "/work/child"))

            // archivedCount on Parent A excludes Child's archived session, matching ArchivedSessionsModel.filter 1:1.
            assertEquals(1, rowA.archivedCount)
            assertEquals(1, rowChild.archivedCount)
            assertEquals(
                rowA.archivedCount,
                ArchivedSessionsModel.filter(
                    sessions = state.archivedSessions,
                    project = ArchivedProjectFilter.Project("/work/a"),
                    agentId = null,
                    query = "",
                    projectName = { state.projectName(it) },
                    agentName = { state.agentName(it) },
                    ownerIndex = state.projectOwnerIndex,
                ).size,
            )

            // resolveProjectPageTarget prefers active /work/a over archivedDuplicateA (/work/a/).
            val targetA = resolveProjectPageTarget(h, state, rows, "/work/a/")
            assertEquals("/work/a", targetA.registeredProject?.path)
            assertNull(targetA.registeredProject?.archivedAt)
            assertTrue(targetA.canArchiveProject)
            assertTrue(targetA.canStartSession)
        } finally {
            h.stop()
        }
    }
}
