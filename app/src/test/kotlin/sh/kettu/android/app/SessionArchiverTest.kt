package sh.kettu.android.app

import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.common.KettuToast
import sh.kettu.android.ui.home.listFailed
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.model.AgentStatus
import sh.kettu.kit.model.BotList
import sh.kettu.kit.model.HostModelProvider
import sh.kettu.kit.model.NoProject
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.TaskSummary
import sh.kettu.kit.remote.KnownHost

/** Archiving one session or several, the one note about it, its Undo, and a computer that cannot. */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionArchiverTest {

    private val locale = KettuStrings.currentLocale

    @BeforeEach
    fun english() {
        KettuStrings.currentLocale = "en"
    }

    @AfterEach
    fun restore() {
        KettuStrings.currentLocale = locale
    }

    private class Computer(ids: List<String>) : HostChannel {
        val sessions = ids.map {
            SessionSummary(
                id = it,
                agentId = "claude-code",
                projectPath = "/work/app",
                title = "Title $it",
                status = SessionStatus.READY,
                origin = SessionOrigin.USER,
                createdAt = 1_000.0,
                updatedAt = 1_000.0,
            )
        }
        val archived = mutableSetOf<String>()
        val refused = mutableSetOf<String>()
        val archiveCalls = mutableListOf<JsonObject>()
        var listsFail = false

        override val events: Flow<HostEvent> = MutableSharedFlow()

        override fun hasFeature(feature: String): Boolean = false

        override suspend fun request(method: String, params: JsonObject): JsonElement? {
            fun id() = params.getValue("sessionId").jsonPrimitive.content
            return when (method) {
                "sessions.list" -> {
                    if (listsFail) error("The disk is full")
                    KettuJson.encodeToJsonElement(
                        sessions.map { if (it.id in archived) it.copy(archivedAt = 2_000.0) else it },
                    )
                }
                "sessions.archive" -> {
                    archiveCalls += params
                    if (id() in refused) error("Could not archive")
                    archived += id()
                    JsonNull
                }
                "sessions.unarchive" -> {
                    archived -= id()
                    JsonNull
                }
                "projects.list" -> KettuJson.encodeToJsonElement(emptyList<Project>())
                "projects.noProject" -> KettuJson.encodeToJsonElement(NoProject())
                "agents.list" -> KettuJson.encodeToJsonElement(emptyList<AgentStatus>())
                "agents.options", "workflows.suggestions" -> buildJsonArray {}
                "tasks.list" -> KettuJson.encodeToJsonElement(emptyList<TaskSummary>())
                "bots.list" -> KettuJson.encodeToJsonElement(BotList.EMPTY)
                "providers.list" -> KettuJson.encodeToJsonElement(emptyList<HostModelProvider>())
                "agentProviders.listAll" -> buildJsonObject {}
                else -> JsonNull
            }
        }
    }

    private class Notes {
        val all = mutableListOf<KettuToast?>()
        var shown: KettuToast? = null
        val archiver = SessionArchiver(
            shown = { shown },
            show = {
                shown = it
                all += it
            },
        )
    }

    private fun TestScope.host(computer: Computer, key: Byte = 1) = HostModel(
        knownHost = KnownHost(name = "Studio", publicKey = ByteArray(32) { key }),
        channel = computer,
        deviceCache = null,
        dispatcher = StandardTestDispatcher(testScheduler),
    ).also { runCurrent() }

    private fun HostModel.open() = state.value.sessions.filter { it.archivedAt == null }.map { it.id }

    private fun HostModel.pick(vararg ids: String) = ids.map { this to state.value.session(it)!! }

    @Test
    fun `several archived together make one note, and its Undo brings all of them back`() = runTest {
        val first = Computer(listOf("a", "b", "c"))
        val second = Computer(listOf("d"))
        val one = host(first)
        val two = host(second, key = 2)
        try {
            val notes = Notes()
            notes.archiver.archive(one.pick("a", "b") + two.pick("d"))
            // At once, before a computer answered.
            assertEquals(listOf("c"), one.open())
            assertEquals(emptyList<String>(), two.open())
            assertEquals("Archived 3 sessions", notes.all.single()?.message)
            runCurrent()
            assertEquals(setOf("a", "b"), first.archived)
            assertEquals(setOf("d"), second.archived)
            assertEquals(1, notes.all.size)

            notes.shown!!.onAction!!()
            runCurrent()
            assertEquals(emptySet<String>(), first.archived)
            assertEquals(emptySet<String>(), second.archived)
            assertEquals(setOf("a", "b", "c"), one.open().toSet())
            assertEquals(listOf("d"), two.open())
        } finally {
            one.stop()
            two.stop()
        }
    }

    @Test
    fun `a session its computer would not archive comes back, and the note goes`() = runTest {
        val computer = Computer(listOf("a", "b")).apply { refused += "a" }
        val host = host(computer)
        try {
            val notes = Notes()
            notes.archiver.archive(host.pick("a"))
            assertEquals("Archived “Title a”", notes.shown?.message)
            runCurrent()
            assertNull(notes.shown)
            assertEquals(setOf("a", "b"), host.open().toSet())
            assertEquals("Could not archive", host.state.value.actionError)
        } finally {
            host.stop()
        }
    }

    @Test
    fun `the note counts only what was archived, and Undo leaves the others alone`() = runTest {
        val computer = Computer(listOf("a", "b", "c")).apply { refused += "b" }
        val host = host(computer)
        try {
            val notes = Notes()
            notes.archiver.archive(host.pick("a", "b", "c"))
            runCurrent()
            assertEquals("Archived 2 sessions", notes.shown?.message)
            assertEquals(1, notes.all.mapNotNull { it?.id }.distinct().size)
            assertEquals(listOf("b"), host.open())
            notes.shown!!.onAction!!()
            runCurrent()
            assertEquals(setOf("a", "b", "c"), host.open().toSet())
        } finally {
            host.stop()
        }
    }

    @Test
    fun `a failure leaves a newer note alone`() = runTest {
        val host = host(Computer(listOf("a")).apply { refused += "a" })
        try {
            val notes = Notes()
            notes.archiver.archive(host.pick("a"))
            val newer = KettuToast(message = "Copied")
            notes.shown = newer
            runCurrent()
            assertEquals(newer, notes.shown)
        } finally {
            host.stop()
        }
    }

    @Test
    fun `archiving only a session tells its computer to leave the sub-sessions`() = runTest {
        val computer = Computer(listOf("a", "b"))
        val host = host(computer)
        try {
            val notes = Notes()
            notes.archiver.archive(host.pick("a"), subSessions = false)
            notes.archiver.archive(host.pick("b"))
            runCurrent()
            assertEquals(listOf("false", null), computer.archiveCalls.map { it["subSessions"]?.jsonPrimitive?.content })
        } finally {
            host.stop()
        }
    }

    @Test
    fun `lists that fail say so until a retry brings them, and keep what was there`() = runTest {
        val computer = Computer(listOf("a"))
        val host = host(computer)
        try {
            assertNull(host.state.value.listError)
            computer.listsFail = true
            host.retryLists()
            runCurrent()
            assertEquals("The disk is full", host.state.value.listError)
            assertEquals(listOf("a"), host.open())
            assertTrue(host.state.value.copy(linkVisual = HostLinkVisual.Online).listFailed)
            assertFalse(host.state.value.copy(linkVisual = HostLinkVisual.Offline).listFailed)

            computer.listsFail = false
            host.retryLists()
            runCurrent()
            assertNull(host.state.value.listError)
        } finally {
            host.stop()
        }
    }

    @Test
    fun `a page that shows what is muted hears of a change`() = runTest {
        val host = host(Computer(listOf("a")))
        try {
            var reads = 0
            Snapshot.observe(readObserver = { reads++ }) { host.cachedNotificationChoices }
            assertTrue(reads > 0)
        } finally {
            host.stop()
        }
    }
}
