package sh.kettu.android.ui.main

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.AppSection
import sh.kettu.android.app.NewSessionTarget
import sh.kettu.android.app.SessionPanelKind
import sh.kettu.android.app.SessionRef
import sh.kettu.android.app.YouSubPage
import sh.kettu.android.ui.bots.BotPanelSection

class TabletLayoutLogicTest {

    @Test
    fun `resolveTabletLayoutMode matches Compact, Medium, and Wide boundary widths`() {
        assertEquals(TabletLayoutMode.Compact, resolveTabletLayoutMode(599.dp))
        assertEquals(TabletLayoutMode.Medium, resolveTabletLayoutMode(600.dp))
        assertEquals(TabletLayoutMode.Medium, resolveTabletLayoutMode(800.dp))
        assertEquals(TabletLayoutMode.Medium, resolveTabletLayoutMode(1039.dp))
        assertEquals(TabletLayoutMode.Wide, resolveTabletLayoutMode(1040.dp))
        assertEquals(TabletLayoutMode.Wide, resolveTabletLayoutMode(1280.dp))

        assertEquals(TABLET_SIDEBAR_WIDTH, resolveTabletSidebarWidth(showingYou = false))
        assertEquals(TABLET_YOU_SIDEBAR_WIDTH, resolveTabletSidebarWidth(showingYou = true))

        assertTrue(shouldDockTabletColumn3(TabletLayoutMode.Wide, isFullScreenArtifact = false))
        assertFalse(shouldDockTabletColumn3(TabletLayoutMode.Wide, isFullScreenArtifact = true))
        assertFalse(shouldDockTabletColumn3(TabletLayoutMode.Medium, isFullScreenArtifact = false))

        assertEquals(TABLET_SIDEBAR_WIDTH, resolveMediumSidebarWidth(800.dp, showingYou = false))
        assertEquals(TABLET_SIDEBAR_WIDTH, resolveMediumSidebarWidth(600.dp, showingYou = false))
        assertEquals(280.dp, resolveMediumSidebarWidth(400.dp, showingYou = false))
        assertEquals(TABLET_WORKBENCH_WIDTH, resolveFloatingColumn3Width(800.dp))
        assertEquals(412.dp, resolveFloatingColumn3Width(600.dp))
        assertEquals(300.dp, resolveFloatingColumn3Width(400.dp))
    }

    @Test
    fun `adaptive sidebar docking, primary detail routing, and rail toggle cover Medium and Wide modes`() {
        // Medium (600..<1040dp, e.g. unfolded foldables & portrait tablets): never docks Column 1,
        // renders every primary section directly at root, and exposes the rail drawer toggle on detail routes.
        for (section in AppSection.entries) {
            assertFalse(
                shouldDockTabletSidebar(
                    mode = TabletLayoutMode.Medium,
                    sidebarOpenWide = true,
                    selectedSection = section,
                    showingYouSidebar = false,
                ),
            )
            assertTrue(
                shouldShowPrimaryInDetail(
                    hasDetailRoute = false,
                    showsDockedSidebar = false,
                    selectedSection = section,
                ),
            )
            assertFalse(
                shouldShowTabletSidebarToggle(
                    mode = TabletLayoutMode.Medium,
                    hasDetailRoute = false,
                    selectedSection = section,
                    showingYouSidebar = false,
                ),
            )
            assertTrue(
                shouldShowTabletSidebarToggle(
                    mode = TabletLayoutMode.Medium,
                    hasDetailRoute = true,
                    selectedSection = section,
                    showingYouSidebar = false,
                ),
            )
        }

        // Wide (>= 1040dp): docks Column 1 for Sessions and You, while Artifacts/Routines/Usage render full-width.
        assertTrue(
            shouldDockTabletSidebar(
                mode = TabletLayoutMode.Wide,
                sidebarOpenWide = true,
                selectedSection = AppSection.Sessions,
                showingYouSidebar = false,
            ),
        )
        assertFalse(
            shouldShowPrimaryInDetail(
                hasDetailRoute = false,
                showsDockedSidebar = true,
                selectedSection = AppSection.Sessions,
            ),
        )
        // Collapsing the Wide sidebar on Sessions falls back to rendering Home directly instead of an empty dead-end.
        assertTrue(
            shouldShowPrimaryInDetail(
                hasDetailRoute = false,
                showsDockedSidebar = false,
                selectedSection = AppSection.Sessions,
            ),
        )
        assertTrue(
            shouldShowTabletSidebarToggle(
                mode = TabletLayoutMode.Wide,
                hasDetailRoute = false,
                selectedSection = AppSection.Sessions,
                showingYouSidebar = false,
            ),
        )
        for (fullWidthSection in listOf(AppSection.Artifacts, AppSection.Routines, AppSection.Usage)) {
            assertFalse(
                shouldDockTabletSidebar(
                    mode = TabletLayoutMode.Wide,
                    sidebarOpenWide = true,
                    selectedSection = fullWidthSection,
                    showingYouSidebar = false,
                ),
            )
            assertTrue(
                shouldShowPrimaryInDetail(
                    hasDetailRoute = false,
                    showsDockedSidebar = false,
                    selectedSection = fullWidthSection,
                ),
            )
            assertFalse(
                shouldShowTabletSidebarToggle(
                    mode = TabletLayoutMode.Wide,
                    hasDetailRoute = false,
                    selectedSection = fullWidthSection,
                    showingYouSidebar = false,
                ),
            )
            // Opening You settings from any tab docks the You sidebar in Wide mode.
            assertTrue(
                shouldDockTabletSidebar(
                    mode = TabletLayoutMode.Wide,
                    sidebarOpenWide = true,
                    selectedSection = fullWidthSection,
                    showingYouSidebar = true,
                ),
            )
        }
    }

    @Test
    fun `resolveTabletSidebarNavigationStack replaces session roots while preserving modal and You bases`() {
        val s1 = AppRoute.Session(SessionRef("h1", "s1"))
        val s2 = AppRoute.Session(SessionRef("h1", "s2"))
        val newSession = AppRoute.NewSession(NewSessionTarget(hostId = "h1"))

        assertEquals(
            listOf(s2),
            resolveTabletSidebarNavigationStack(listOf(s1), s2, sidebarShowsYou = false),
        )
        assertEquals(
            listOf(s1, newSession),
            resolveTabletSidebarNavigationStack(listOf(s1), newSession, sidebarShowsYou = false),
        )
        assertEquals(
            listOf(s1, AppRoute.You),
            resolveTabletSidebarNavigationStack(listOf(s1), AppRoute.You, sidebarShowsYou = false),
        )

        val appearance = AppRoute.YouPage(YouSubPage.Appearance)
        val notifications = AppRoute.YouPage(YouSubPage.Notifications)
        assertEquals(
            listOf(s1, AppRoute.You, appearance),
            resolveTabletSidebarNavigationStack(listOf(s1, AppRoute.You), appearance, sidebarShowsYou = true),
        )
        assertEquals(
            listOf(s1, AppRoute.You, notifications),
            resolveTabletSidebarNavigationStack(
                listOf(s1, AppRoute.You, appearance),
                notifications,
                sidebarShowsYou = true,
            ),
        )
    }

    @Test
    fun `TabletWorkbenchState manages panel navigation, sidebar modes, and context switches`() {
        val state = TabletWorkbenchState()
        assertFalse(state.isOpen)
        assertTrue(state.isSidebarVisible(TabletLayoutMode.Wide))
        assertFalse(state.isSidebarVisible(TabletLayoutMode.Medium))

        state.toggleSidebar(TabletLayoutMode.Medium)
        assertTrue(state.isSidebarVisible(TabletLayoutMode.Medium))
        state.closeSidebarIfMedium(TabletLayoutMode.Medium)
        assertFalse(state.isSidebarVisible(TabletLayoutMode.Medium))

        state.open(SessionPanelKind.Changes)
        assertTrue(state.isOpen)
        assertEquals(SessionPanelKind.Changes, state.selectedPanel)

        state.backToGrid()
        assertTrue(state.isOpen)
        assertNull(state.selectedPanel)

        // Switching to a different session resets selectedPanel back to the Workbench grid.
        state.open(SessionPanelKind.Terminal)
        val s1 = TabletColumn3Context.Session(SessionRef("h1", "s1"), "One")
        val s2 = TabletColumn3Context.Session(SessionRef("h1", "s2"), "Two")
        state.onContextChanged(s1, s2)
        assertTrue(state.isOpen)
        assertNull(state.selectedPanel)

        // Selecting an Overview detail opens Column 3 and stores the selection; leaving Overview clears it.
        state.selectOverviewDetail("h1", "p1")
        assertEquals(TabletOverviewSelection("h1", "p1"), state.overviewDetail)
        state.onContextChanged(TabletColumn3Context.Overview, TabletColumn3Context.Bot("h1", "b1", "Dev"))
        assertNull(state.overviewDetail)
        assertEquals(BotPanelSection.Tasks, state.selectedBotTab)

        // Switching to None closes Column 3 cleanly.
        state.selectedBotTab = BotPanelSection.Memory
        state.onContextChanged(TabletColumn3Context.Bot("h1", "b1", "Dev"), TabletColumn3Context.None)
        assertFalse(state.isOpen)
        assertNull(state.selectedPanel)
    }

    @Test
    fun `matchTabletKeyStroke resolves Android Ctrl, Shift, Alt chords and gates digit keys on text input`() {
        assertEquals(
            TabletShortcutAction.NewSession,
            matchTabletKeyStroke(Key.N, isCtrl = true, isShift = false, isAlt = false),
        )
        assertEquals(
            TabletShortcutAction.GoBack,
            matchTabletKeyStroke(Key.DirectionLeft, isCtrl = false, isShift = false, isAlt = true),
        )
        assertEquals(
            TabletShortcutAction.ToggleHelp,
            matchTabletKeyStroke(Key.Slash, isCtrl = true, isShift = false, isAlt = false),
        )
        assertEquals(
            TabletShortcutAction.PreviousSession,
            matchTabletKeyStroke(Key.LeftBracket, isCtrl = true, isShift = true, isAlt = false),
        )
        assertEquals(
            TabletShortcutAction.NextSession,
            matchTabletKeyStroke(Key.RightBracket, isCtrl = true, isShift = true, isAlt = false),
        )
        assertEquals(
            TabletShortcutAction.ToggleTerminal,
            matchTabletKeyStroke(Key.Grave, isCtrl = true, isShift = false, isAlt = false),
        )
        assertEquals(
            TabletShortcutAction.NewTerminal,
            matchTabletKeyStroke(Key.Grave, isCtrl = true, isShift = true, isAlt = false),
        )
        assertEquals(
            TabletShortcutAction.StopActiveSession,
            matchTabletKeyStroke(Key.Escape, isCtrl = false, isShift = false, isAlt = false),
        )
        assertEquals(
            TabletShortcutAction.AnswerRequest(3),
            matchTabletKeyStroke(Key.Three, isCtrl = false, isShift = false, isAlt = false, textInputActive = false),
        )
        assertNull(
            matchTabletKeyStroke(Key.Three, isCtrl = false, isShift = false, isAlt = false, textInputActive = true),
        )
    }

    @Test
    fun `filterTabletShortcuts filters by category and search query`() {
        val all = filterTabletShortcuts(query = "", selectedCategory = null, labelResolver = { it })
        assertEquals(4, all.size)

        val terminalOnly = filterTabletShortcuts(
            query = "",
            selectedCategory = TabletShortcutCategory.Terminal,
            labelResolver = { it },
        )
        assertEquals(setOf(TabletShortcutCategory.Terminal), terminalOnly.keys)
        assertEquals(3, terminalOnly[TabletShortcutCategory.Terminal]?.size)

        val byKey = filterTabletShortcuts(query = "ctrl+k", selectedCategory = null, labelResolver = { it })
        assertEquals(1, byKey[TabletShortcutCategory.General]?.size)
        assertEquals("Search", byKey[TabletShortcutCategory.General]?.first()?.labelKey)
    }
}
