package sh.kettu.kit.model

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.KettuJson

class ArchivedSessionsModelTest {

    private fun archivedSession(
        id: String,
        projectPath: String,
        projectOwner: String? = null,
        title: String? = null,
        scratch: Boolean = false,
        archivedAt: Double = 1_000.0,
    ): SessionSummary = KettuJson.decodeFromJsonElement(
        buildJsonObject {
            put("id", id)
            put("agentId", "codex")
            put("projectPath", projectPath)
            if (projectOwner != null) put("projectOwner", projectOwner)
            if (title != null) put("title", title)
            put("scratch", scratch)
            put("status", "ready")
            put("archivedAt", archivedAt)
            put("createdAt", 500.0)
            put("updatedAt", archivedAt)
        },
    )

    @Test
    fun `countForProject, projectFacets, and filter agree 1 to 1 across nested projects and collisions`() {
        val activeParent = Project(
            path = "/work/app",
            name = "Custom Monorepo",
            folders = listOf("/work/app", "/work/app-extra"),
            repositories = listOf(
                ProjectRepository(path = "/work/app/sub", name = "sub", source = "discovered", git = true),
                ProjectRepository(path = "/work/app/child", name = "child", source = "discovered", git = true),
            ),
        )
        val activeChild = Project(path = "/work/app/child", name = "Nested Child")
        val archivedColliding = Project(
            path = "/work/app/sub",
            name = "Archived Sub",
            folders = listOf("/work/app/sub", "/work/shared"),
            archivedAt = 1_000.0,
        )
        val archivedLegacy = Project(path = "/work/legacy", name = "Legacy", archivedAt = 1_500.0)
        val projects = listOf(activeParent, activeChild, archivedColliding, archivedLegacy)

        val sessions = listOf(
            archivedSession("s-parent-extra", "/work/app-extra", title = "Fix build"),
            archivedSession("s-promoted", "/work/shared", title = "Shared folder"),
            archivedSession("s-active-owner", "/work/legacy", projectOwner = "/work/app"),
            archivedSession("s-child", "/work/app/child"),
            archivedSession("s-legacy", "/work/legacy"),
            archivedSession("s-gone-1", "/work/gone"),
            archivedSession("s-gone-2", "/work/gone/"),
            archivedSession("s-gone-sub", "/work/gone/sub", projectOwner = "/work/gone/"),
            archivedSession("s-scratch", "/tmp/scratch", scratch = true),
        )
        val nameByPath = projects.associate { it.path to it.name }
        val projectName: (String) -> String = { p -> nameByPath[p] ?: p.substringAfterLast('/') }

        val facets = ArchivedSessionsModel.projectFacets(
            sessions = sessions,
            projectName = projectName,
            projects = projects,
        )

        // Every facet count matches both countForProject and filter().size.
        for (facet in facets) {
            val counted = ArchivedSessionsModel.countForProject(sessions, facet.filter, projects = projects)
            val filtered = ArchivedSessionsModel.filter(
                sessions = sessions,
                project = facet.filter,
                agentId = null,
                query = "",
                projectName = projectName,
                agentName = { it ?: "" },
                projects = projects,
            )
            assertEquals(facet.count, counted, "countForProject disagreed for ${facet.filter}")
            assertEquals(facet.count, filtered.size, "filter() disagreed for ${facet.filter}")
        }

        // Parent owns app-extra, promoted /work/shared, and s-active-owner — NOT activeChild.
        assertEquals(
            setOf("s-parent-extra", "s-promoted", "s-active-owner"),
            ArchivedSessionsModel.filter(
                sessions = sessions,
                project = ArchivedProjectFilter.Project("/work/app"),
                agentId = null,
                query = "",
                projectName = projectName,
                agentName = { it ?: "" },
                projects = projects,
            ).map { it.id }.toSet(),
        )
        assertEquals(
            0,
            ArchivedSessionsModel.countForProject(
                sessions = sessions,
                project = ArchivedProjectFilter.Project("/work/gone/sub"),
                projects = projects,
            ),
        )
        assertEquals(
            3,
            ArchivedSessionsModel.countForProject(
                sessions = sessions,
                project = ArchivedProjectFilter.Project("/work/gone"),
                projects = projects,
            ),
        )

        // Search query matches canonical parent project's custom name for secondary-folder sessions.
        val searchByParentName = ArchivedSessionsModel.filter(
            sessions = sessions,
            project = ArchivedProjectFilter.All,
            agentId = null,
            query = "Custom Monorepo",
            projectName = projectName,
            agentName = { it ?: "" },
            projects = projects,
        )
        assertEquals(
            setOf("s-parent-extra", "s-promoted", "s-active-owner"),
            searchByParentName.map { it.id }.toSet(),
        )

        // matchesProjectFilter aligns normalized and secondary-folder filters.
        assertTrue(
            ArchivedSessionsModel.matchesProjectFilter(
                active = ArchivedProjectFilter.Project("/work/app-extra/"),
                candidate = ArchivedProjectFilter.Project("/work/app"),
                projects = projects,
            ),
        )
        assertFalse(
            ArchivedSessionsModel.matchesProjectFilter(
                active = ArchivedProjectFilter.Project("/work/app/child"),
                candidate = ArchivedProjectFilter.Project("/work/app"),
                projects = projects,
            ),
        )
    }

    @Test
    fun `cross-archived primary path collision keeps facet counts and filter results 1 to 1`() {
        val activeA = Project(
            path = "/work/a",
            name = "Active A",
            repositories = listOf(
                ProjectRepository(path = "/work/b", name = "b", source = "discovered", git = true),
            ),
        )
        val archivedB = Project(
            path = "/work/b",
            name = "Archived B",
            folders = listOf("/work/b", "/work/c", "/work/b-extra"),
            repositories = listOf(
                ProjectRepository(path = "/work/d", name = "d", source = "discovered", git = true),
            ),
            archivedAt = 1_000.0,
        )
        val archivedC = Project(
            path = "/work/c",
            name = "Archived C",
            folders = listOf("/work/c", "/work/c-extra"),
            archivedAt = 1_100.0,
        )
        val archivedD = Project(
            path = "/work/d",
            name = "Archived D",
            folders = listOf("/work/d", "/work/d-extra"),
            archivedAt = 1_200.0,
        )
        val projects = listOf(activeA, archivedB, archivedC, archivedD)
        val sessions = listOf(
            archivedSession("s-c-extra", "/work/c-extra"),
            archivedSession("s-d-extra", "/work/d-extra"),
            archivedSession("s-b-extra", "/work/b-extra"),
        )
        val nameByPath = projects.associate { it.path to it.name }
        val projectName: (String) -> String = { p -> nameByPath[p] ?: p.substringAfterLast('/') }

        val facets = ArchivedSessionsModel.projectFacets(
            sessions = sessions,
            projectName = projectName,
            projects = projects,
        )
        assertEquals(3, facets.size)
        for (facet in facets) {
            val counted = ArchivedSessionsModel.countForProject(sessions, facet.filter, projects = projects)
            val filtered = ArchivedSessionsModel.filter(
                sessions = sessions,
                project = facet.filter,
                agentId = null,
                query = "",
                projectName = projectName,
                agentName = { it ?: "" },
                projects = projects,
            )
            assertEquals(1, facet.count)
            assertEquals(facet.count, counted)
            assertEquals(facet.count, filtered.size)
        }
        assertEquals(
            listOf("s-c-extra"),
            ArchivedSessionsModel.filter(
                sessions = sessions,
                project = ArchivedProjectFilter.Project("/work/c"),
                agentId = null,
                query = "",
                projectName = projectName,
                agentName = { it ?: "" },
                projects = projects,
            ).map { it.id },
        )
        assertEquals(
            listOf("s-d-extra"),
            ArchivedSessionsModel.filter(
                sessions = sessions,
                project = ArchivedProjectFilter.Project("/work/d"),
                agentId = null,
                query = "",
                projectName = projectName,
                agentName = { it ?: "" },
                projects = projects,
            ).map { it.id },
        )
        assertEquals(
            listOf("s-b-extra"),
            ArchivedSessionsModel.filter(
                sessions = sessions,
                project = ArchivedProjectFilter.Project("/work/a"),
                agentId = null,
                query = "",
                projectName = projectName,
                agentName = { it ?: "" },
                projects = projects,
            ).map { it.id },
        )
    }
}
