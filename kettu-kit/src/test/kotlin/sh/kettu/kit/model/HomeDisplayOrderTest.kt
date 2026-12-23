package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class HomeDisplayOrderTest {

    private val items = listOf(
        HomeSortableProject(id = "u1", isNoProject = false, name = "Unpinned A", updatedAt = 10.0),
        HomeSortableProject(id = "p1", isNoProject = false, name = "Pinned B", updatedAt = 20.0, isPinned = true),
        HomeSortableProject(id = "none", isNoProject = true, name = "", updatedAt = 5.0),
        HomeSortableProject(id = "u2", isNoProject = false, name = "Unpinned C", updatedAt = 30.0),
        HomeSortableProject(id = "p2", isNoProject = false, name = "Pinned A", updatedAt = 15.0, isPinned = true),
    )

    private fun order(sort: HomeProjectSort, noProjectFirst: Boolean = true) =
        HomeProjectSorter.sortProjects(items, sort, keepNoProjectFirstInCustom = noProjectFirst) { it }.map { it.id }

    @Test
    fun `custom keeps the order given, with No project first when asked`() {
        assertEquals(listOf("none", "u1", "p1", "u2", "p2"), order(HomeProjectSort.CUSTOM))
        assertEquals(listOf("u1", "p1", "none", "u2", "p2"), order(HomeProjectSort.CUSTOM, noProjectFirst = false))
    }

    @Test
    fun `recent goes by activity alone, whatever is pinned`() {
        assertEquals(listOf("u2", "p1", "p2", "u1", "none"), order(HomeProjectSort.RECENT))
    }

    @Test
    fun `name puts No project first and does not look at pins`() {
        assertEquals(listOf("none", "p2", "p1", "u1", "u2"), order(HomeProjectSort.NAME))
    }

    @Test
    fun `default Home display preferences match Project list + By computer + Custom`() {
        assertEquals(HomeProjectStyle.DRILLDOWN, HomeProjectStyle.fromRawValue(null))
        assertEquals(HomeProjectLayout.COMPUTER, HomeProjectLayout.fromRawValue(null))
        assertEquals(HomeProjectSort.CUSTOM, HomeProjectSort.fromRawValue(null))
        assertEquals("section:bots", HOME_BOTS_FOLD_KEY)
    }
}
