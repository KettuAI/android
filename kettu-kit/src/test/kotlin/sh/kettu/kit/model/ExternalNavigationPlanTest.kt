package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ExternalNavigationPlanTest {

    @Test
    fun `cold start synthesizes project, noProject, task, bot, and routine parent stacks`() {
        val projAction = ExternalNavigationPlanner.planSession(
            currentTab = ExternalNavTab.USAGE,
            currentStacks = emptyMap(),
            hostId = "h1",
            sessionId = "s1",
            context = ExternalSessionContext(
                hostId = "h1",
                sessionId = "s1",
                origin = SessionOrigin.USER,
                projectPath = "/work/app",
                projectKnown = true,
            ),
        )
        assertEquals(
            ExternalNavigationAction.Replace(
                tab = ExternalNavTab.SESSIONS,
                stack = listOf(ExternalNavRoute.Project("h1", "/work/app"), ExternalNavRoute.Session("h1", "s1")),
                needsBackfill = false,
            ),
            projAction,
        )

        val scratchAction = ExternalNavigationPlanner.planSession(
            currentTab = ExternalNavTab.SESSIONS,
            currentStacks = emptyMap(),
            hostId = "h1",
            sessionId = "s2",
            context = ExternalSessionContext(
                hostId = "h1",
                sessionId = "s2",
                origin = SessionOrigin.USER,
                scratch = true,
            ),
        )
        assertEquals(
            ExternalNavigationAction.Replace(
                tab = ExternalNavTab.SESSIONS,
                stack = listOf(ExternalNavRoute.NoProject("h1"), ExternalNavRoute.Session("h1", "s2")),
                needsBackfill = false,
            ),
            scratchAction,
        )

        val botWorkAction = ExternalNavigationPlanner.planSession(
            currentTab = ExternalNavTab.SESSIONS,
            currentStacks = emptyMap(),
            hostId = "h-worker",
            sessionId = "s-work",
            context = ExternalSessionContext(
                hostId = "h-worker",
                sessionId = "s-work",
                origin = SessionOrigin.BOT_WORK,
                botId = "bot-1",
                botHomeHostId = "h-home",
                botKnown = true,
            ),
        )
        assertEquals(
            ExternalNavigationAction.Replace(
                tab = ExternalNavTab.SESSIONS,
                stack = listOf(ExternalNavRoute.Bot("h-home", "bot-1"), ExternalNavRoute.Session("h-worker", "s-work")),
                needsBackfill = false,
            ),
            botWorkAction,
        )

        val routineAction = ExternalNavigationPlanner.planSession(
            currentTab = ExternalNavTab.SESSIONS,
            currentStacks = emptyMap(),
            hostId = "h1",
            sessionId = "s-run",
            context = ExternalSessionContext(
                hostId = "h1",
                sessionId = "s-run",
                origin = SessionOrigin.ROUTINE,
                routineId = "r-1",
            ),
        )
        assertEquals(
            ExternalNavigationAction.Replace(
                tab = ExternalNavTab.ROUTINES,
                stack = listOf(ExternalNavRoute.Routine("h1", "r-1"), ExternalNavRoute.RoutineRun("h1", "s-run")),
                needsBackfill = false,
            ),
            routineAction,
        )
    }

    @Test
    fun `warm launch keeps current stack when viewing same session and preserves parent session for sub-session`() {
        val current = mapOf(
            ExternalNavTab.SESSIONS to listOf(
                ExternalNavRoute.Project("h1", "/work/app"),
                ExternalNavRoute.Session("h1", "parent"),
            ),
        )
        assertEquals(
            ExternalNavigationAction.KeepCurrent,
            ExternalNavigationPlanner.planSession(
                currentTab = ExternalNavTab.SESSIONS,
                currentStacks = current,
                hostId = "h1",
                sessionId = "parent",
                context = null,
            ),
        )

        val childAction = ExternalNavigationPlanner.planSession(
            currentTab = ExternalNavTab.SESSIONS,
            currentStacks = current,
            hostId = "h1",
            sessionId = "child",
            context = ExternalSessionContext(
                hostId = "h1",
                sessionId = "child",
                origin = SessionOrigin.USER,
                projectPath = "/work/app",
                parentId = "parent",
                projectKnown = true,
            ),
        )
        assertEquals(
            ExternalNavigationAction.Replace(
                tab = ExternalNavTab.SESSIONS,
                stack = listOf(
                    ExternalNavRoute.Project("h1", "/work/app"),
                    ExternalNavRoute.Session("h1", "parent"),
                    ExternalNavRoute.Session("h1", "child"),
                ),
                needsBackfill = false,
            ),
            childAction,
        )
    }

    @Test
    fun `backfillSession inserts parent silently only on single-item matching stack in same tab`() {
        val backfilled = ExternalNavigationPlanner.backfillSession(
            tab = ExternalNavTab.SESSIONS,
            currentStack = listOf(ExternalNavRoute.Session("h1", "s1")),
            context = ExternalSessionContext(
                hostId = "h1",
                sessionId = "s1",
                origin = SessionOrigin.USER,
                projectPath = "/work/app",
                projectKnown = true,
            ),
        )
        assertEquals(
            listOf(ExternalNavRoute.Project("h1", "/work/app"), ExternalNavRoute.Session("h1", "s1")),
            backfilled,
        )

        // Never switches tabs during backfill
        val crossTab = ExternalNavigationPlanner.backfillSession(
            tab = ExternalNavTab.SESSIONS,
            currentStack = listOf(ExternalNavRoute.Session("h1", "s-run")),
            context = ExternalSessionContext(
                hostId = "h1",
                sessionId = "s-run",
                origin = SessionOrigin.ROUTINE,
                routineId = "r-1",
            ),
        )
        assertNull(crossTab)
    }

    @Test
    fun `needsHostScopedPush and waitingPermissionCountElsewhere enforce invariants`() {
        assertFalse(ExternalNavigationPlanner.needsHostScopedPush(targetHostId = "h1", currentHostFilter = null))
        assertFalse(ExternalNavigationPlanner.needsHostScopedPush(targetHostId = "h1", currentHostFilter = "h1"))
        assertTrue(ExternalNavigationPlanner.needsHostScopedPush(targetHostId = "h2", currentHostFilter = "h1"))
        assertEquals(2, ExternalNavigationPlanner.waitingPermissionCountElsewhere(5, 3))
        assertEquals(0, ExternalNavigationPlanner.waitingPermissionCountElsewhere(2, 10))
    }
}
