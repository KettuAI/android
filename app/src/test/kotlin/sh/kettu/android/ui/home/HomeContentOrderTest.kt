package sh.kettu.android.ui.home

import kotlinx.coroutines.Dispatchers
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.model.HomeProjectLayout
import sh.kettu.kit.model.HomeProjectSort
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.resolveHomeTreeExpanded
import sh.kettu.kit.remote.KnownHost

/** What Home lists and in which order, for each sort and arrangement, and what it unfolds. */
class HomeContentOrderTest {

    private val mac = host(1, "Mac")
    private val box = host(2, "Box")

    @AfterEach
    fun close() {
        mac.stop()
        box.stop()
    }

    private fun host(key: Byte, name: String) = HostModel(
        knownHost = KnownHost(name = name, publicKey = ByteArray(32) { key }),
        channel = FixtureChannel(),
        deviceCache = null,
        dispatcher = Dispatchers.Unconfined,
    )

    private fun session(
        id: String,
        path: String,
        at: Double,
        scratch: Boolean = false,
        status: SessionStatus = SessionStatus.READY,
        pinnedAt: Double? = null,
    ) = SessionSummary(
        id = id,
        agentId = "codex",
        projectPath = path,
        title = id,
        status = status,
        origin = SessionOrigin.USER,
        scratch = scratch,
        pinnedAt = pinnedAt,
        createdAt = at,
        updatedAt = at,
    )

    private fun project(path: String, name: String, pinnedAt: Double? = null) =
        Project(path = path, name = name, lastOpenedAt = 1.0, pinnedAt = pinnedAt)

    // On its computer: web, api, docs (pinned) and an empty one. By activity: api, No project, web, docs.
    private val macState = HostUiState(
        id = mac.id,
        name = "Mac",
        linkVisual = HostLinkVisual.Online,
        projects = listOf(
            project("/web", "web"),
            project("/api", "api"),
            project("/docs", "docs", pinnedAt = 5.0),
            project("/empty", "empty"),
        ),
        sessions = listOf(
            session("m-web", "/web", 200.0),
            session("m-api", "/api", 400.0),
            session("m-docs", "/docs", 100.0),
            session("m-none", "", 300.0, scratch = true),
        ),
        loaded = true,
    )

    private val boxState = HostUiState(
        id = box.id,
        name = "Box",
        linkVisual = HostLinkVisual.Online,
        projects = listOf(project("/zed", "zed"), project("/cli", "cli", pinnedAt = 6.0)),
        sessions = listOf(session("b-zed", "/zed", 500.0), session("b-cli", "/cli", 350.0)),
        loaded = true,
    )

    private fun content(
        sort: HomeProjectSort,
        layout: HomeProjectLayout = HomeProjectLayout.FLAT,
        hosts: List<Pair<HostModel, HostUiState>> = listOf(mac to macState, box to boxState),
        flatOrder: List<String> = emptyList(),
        showEmpty: Boolean = false,
    ) = HomeContent.build(
        hostPairs = hosts,
        pairedCount = hosts.size,
        layout = layout,
        sort = sort,
        showEmpty = showEmpty,
        flatOrder = flatOrder,
        botOrder = emptyList(),
        only = HomeOnly.All,
        shownBotIds = emptySet(),
    )

    private fun List<HomeProject>.names() = map { it.project?.name ?: "-" }

    private fun HomeContent.byComputer() = groups.map { it.hostState.name to it.projects.names() }

    @Test
    fun `flat custom order puts the pinned projects first and No project last`() {
        assertEquals(listOf("docs", "cli", "web", "api", "zed", "-"), content(HomeProjectSort.CUSTOM).projects.names())
    }

    @Test
    fun `the user's own flat order holds within the pinned and the other projects`() {
        val saved = listOf("${box.id}/zed", "${box.id}/cli", "${mac.id}/api", "${mac.id}/docs", "${mac.id}/web").map {
            it.replaceFirst("/", "//")
        }
        assertEquals(
            listOf("cli", "docs", "zed", "api", "web", "-"),
            content(HomeProjectSort.CUSTOM, flatOrder = saved).projects.names(),
        )
    }

    @Test
    fun `flat recent goes by activity and leaves pins alone`() {
        assertEquals(listOf("zed", "api", "cli", "web", "docs", "-"), content(HomeProjectSort.RECENT).projects.names())
    }

    @Test
    fun `flat name goes by name and leaves pins alone`() {
        assertEquals(listOf("api", "cli", "docs", "web", "zed", "-"), content(HomeProjectSort.NAME).projects.names())
    }

    @Test
    fun `by computer, custom keeps each computer's own order`() {
        assertEquals(
            listOf("Mac" to listOf("docs", "web", "api", "-"), "Box" to listOf("cli", "zed")),
            content(HomeProjectSort.CUSTOM, HomeProjectLayout.COMPUTER).byComputer(),
        )
    }

    @Test
    fun `by computer, recent sorts the computers and their projects by activity`() {
        assertEquals(
            listOf("Box" to listOf("zed", "cli"), "Mac" to listOf("api", "web", "docs", "-")),
            content(HomeProjectSort.RECENT, HomeProjectLayout.COMPUTER).byComputer(),
        )
    }

    @Test
    fun `by computer, name sorts the computers and their projects by name`() {
        assertEquals(
            listOf("Box" to listOf("cli", "zed"), "Mac" to listOf("api", "docs", "web", "-")),
            content(HomeProjectSort.NAME, HomeProjectLayout.COMPUTER).byComputer(),
        )
    }

    @Test
    fun `one computer alone is drawn without its heading, in the same orders`() {
        val alone = listOf(mac to macState)
        for (layout in HomeProjectLayout.entries) {
            val custom = content(HomeProjectSort.CUSTOM, layout, alone)
            assertTrue(custom.parts)
            assertEquals(listOf("docs", "web", "api", "-"), custom.projects.names())
            assertEquals(listOf("api", "web", "docs", "-"), content(HomeProjectSort.RECENT, layout, alone).projects.names())
            assertEquals(listOf("api", "docs", "web", "-"), content(HomeProjectSort.NAME, layout, alone).projects.names())
        }
    }

    @Test
    fun `empty projects show only when asked for`() {
        assertFalse("empty" in content(HomeProjectSort.NAME).projects.names())
        assertTrue("empty" in content(HomeProjectSort.NAME, showEmpty = true).projects.names())
    }

    @Test
    fun `pinned sessions leave their project for the part at the top, oldest pin first`() {
        val state = macState.copy(
            sessions = macState.sessions + session("late", "/web", 900.0, pinnedAt = 9.0) + session("early", "/api", 10.0, pinnedAt = 3.0),
        )
        for (layout in HomeProjectLayout.entries) {
            val content = content(HomeProjectSort.CUSTOM, layout, listOf(mac to state, box to boxState))
            assertEquals(listOf("early", "late"), content.pinned.map { it.session?.id })
            val listed = content.allProjects.flatMap { it.nodes }.map { it.session?.id }
            assertFalse("early" in listed || "late" in listed)
            assertTrue("m-web" in listed && "m-api" in listed)
        }
    }

    private fun unfolded(content: HomeContent, saved: Map<String, Boolean> = emptyMap()): List<String> {
        val open = resolveHomeTreeExpanded(content.allProjects.map { it.treeMeta }, saved)
        return content.allProjects.filter { open[it.foldKey] == true }.names()
    }

    @Test
    fun `with nothing going on the first two projects are open`() {
        assertEquals(listOf("docs", "cli"), unfolded(content(HomeProjectSort.CUSTOM)))
        assertEquals(listOf("zed", "api"), unfolded(content(HomeProjectSort.RECENT)))
    }

    @Test
    fun `with work going on only its projects are open`() {
        val busy = macState.copy(sessions = macState.sessions + session("run", "/api", 450.0, status = SessionStatus.RUNNING))
        assertEquals(listOf("api"), unfolded(content(HomeProjectSort.CUSTOM, hosts = listOf(mac to busy, box to boxState))))
    }

    @Test
    fun `what the user folded or opened stays so in every sort and arrangement`() {
        val saved = content(HomeProjectSort.CUSTOM).allProjects.associate { it.foldKey to (it.project?.name == "web") }
        for (sort in HomeProjectSort.entries) {
            for (layout in HomeProjectLayout.entries) {
                assertEquals(listOf("web"), unfolded(content(sort, layout), saved), "$sort $layout")
            }
        }
    }

    @Test
    fun `an open project shows five rows and any other that runs`() {
        val many = (1..8).map { session("s$it", "/web", 1_000.0 - it) } + session("old", "/web", 1.0, status = SessionStatus.RUNNING)
        val state = macState.copy(sessions = many)
        val web = content(HomeProjectSort.CUSTOM, hosts = listOf(mac to state)).projects.first { it.project?.name == "web" }
        assertEquals(listOf("s1", "s2", "s3", "s4", "s5", "old"), web.visibleRows.flatMap { it.nodes }.map { it.session?.id })
    }
}
