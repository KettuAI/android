package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.Locale

/** 首页展示偏好、本机顺序编排及项目/主机排序算法单元测试。 */
class HomeDisplayTest {

    @Test
    fun `存储键名与枚举原始值与三端规格保持严格一致`() {
        assertEquals("homeHostOrder", HomeDisplayStorageKeys.HOST_ORDER)
        assertEquals("homeProjectLayout", HomeDisplayStorageKeys.PROJECT_LAYOUT)
        assertEquals("homeProjectSort", HomeDisplayStorageKeys.PROJECT_SORT)
        assertEquals("homeShowEmptyProjects", HomeDisplayStorageKeys.SHOW_EMPTY_PROJECTS)
        assertEquals("homeFlatProjectOrder", HomeDisplayStorageKeys.FLAT_PROJECT_ORDER)

        assertEquals(HomeProjectLayout.COMPUTER, HomeProjectLayout.fromRawValue(null))
        assertEquals(HomeProjectLayout.COMPUTER, HomeProjectLayout.fromRawValue("unknown"))
        assertEquals(HomeProjectLayout.COMPUTER, HomeProjectLayout.fromRawValue("computer"))
        assertEquals(HomeProjectLayout.FLAT, HomeProjectLayout.fromRawValue("flat"))

        assertEquals(HomeProjectSort.CUSTOM, HomeProjectSort.fromRawValue(null))
        assertEquals(HomeProjectSort.CUSTOM, HomeProjectSort.fromRawValue("unknown"))
        assertEquals(HomeProjectSort.CUSTOM, HomeProjectSort.fromRawValue("custom"))
        assertEquals(HomeProjectSort.RECENT, HomeProjectSort.fromRawValue("recent"))
        assertEquals(HomeProjectSort.NAME, HomeProjectSort.fromRawValue("name"))
    }

    @Test
    fun `HomeSequenceOrder 保留已存顺序并将新出现项按原相对顺序追加在末尾`() {
        val items = listOf("h1", "h2", "h3", "h4")
        val ordered = HomeSequenceOrder.ordered(
            items = items,
            savedOrder = listOf("h3", "h1", "deleted", "h3"),
            id = { it },
        )
        assertEquals(listOf("h3", "h1", "h2", "h4"), ordered)

        // 空已存序列或单项输入保持原样
        assertEquals(items, HomeSequenceOrder.ordered(items, emptyList()) { it })
        assertEquals(listOf("only"), HomeSequenceOrder.ordered(listOf("only"), listOf("a", "only")) { it })
    }

    @Test
    fun `HomeSequenceOrder 索引拖拽移动不丢失其他账号或隐藏项槽位`() {
        val saved = listOf("otherAccount", "mason", "friendMac", "buildBox")
        val shown = listOf("mason", "friendMac", "buildBox")

        // 将 buildBox（index 2）拖到首位（index 0）
        val movedUp = HomeSequenceOrder.move(
            fromIndex = 2,
            toIndex = 0,
            shownIds = shown,
            savedOrder = saved,
        )
        assertEquals(listOf("otherAccount", "buildBox", "mason", "friendMac"), movedUp)

        // 将 mason（index 0）拖到末尾（index 2）
        val movedDown = HomeSequenceOrder.move(
            fromIndex = 0,
            toIndex = 2,
            shownIds = shown,
            savedOrder = saved,
        )
        assertEquals(listOf("otherAccount", "friendMac", "buildBox", "mason"), movedDown)

        // 越界或同位移动原样返回
        assertEquals(saved, HomeSequenceOrder.move(0, 0, shown, saved))
        assertEquals(saved, HomeSequenceOrder.move(-1, 1, shown, saved))
        assertEquals(saved, HomeSequenceOrder.move(0, 99, shown, saved))
    }

    @Test
    fun `HomeSequenceOrder 偏移量批量移动准确处理向下拖动与隐藏槽位`() {
        val saved = listOf("otherAccount", "mason", "friendMac", "buildBox")
        val shown = listOf("mason", "friendMac", "buildBox")
        // 将 buildBox（offset 2）移动到首位（toOffset 0）
        val nextUp = HomeSequenceOrder.move(
            fromOffsets = listOf(2),
            toOffset = 0,
            shownIds = shown,
            savedOrder = saved,
        )
        assertEquals(listOf("otherAccount", "buildBox", "mason", "friendMac"), nextUp)

        // 将 index 0 拖到 index 2 之后（toOffset = 3）
        val allShown = listOf("a", "b", "c", "d")
        val nextDown = HomeSequenceOrder.move(
            fromOffsets = listOf(0),
            toOffset = 3,
            shownIds = allShown,
            savedOrder = allShown,
        )
        assertEquals(listOf("b", "c", "a", "d"), nextDown)
    }

    @Test
    fun `HomeSequenceOrder 种子写入与删除清理准确保留其他条目`() {
        val saved = listOf("hiddenHost/p1", "mason/a", "mason/b")
        val shown = listOf("mason/b", "friend/x", "mason/a")
        val seeded = HomeSequenceOrder.seed(shownIds = shown, savedOrder = saved)
        assertEquals(listOf("hiddenHost/p1", "mason/b", "friend/x", "mason/a"), seeded)

        val afterRemove = HomeSequenceOrder.removing("mason/b", seeded)
        assertEquals(listOf("hiddenHost/p1", "friend/x", "mason/a"), afterRemove)

        val afterRemoveHost = HomeSequenceOrder.removingPrefix("mason/", seeded)
        assertEquals(listOf("hiddenHost/p1", "friend/x"), afterRemoveHost)
    }

    @Test
    fun `HomeProjectSorter 在自定义、最近活跃与按名称模式下排序准确`() {
        val samples = listOf(
            HomeSortableProject(id = "m/kettu", isNoProject = false, name = "KettuAI", updatedAt = 500.0),
            HomeSortableProject(id = "m/:none", isNoProject = true, name = "No project", updatedAt = 200.0),
            HomeSortableProject(id = "m/alpha", isNoProject = false, name = "alpha", updatedAt = 100.0),
        )

        val groupedCustom = HomeProjectSorter.sortProjects(
            items = samples,
            sort = HomeProjectSort.CUSTOM,
            keepNoProjectFirstInCustom = true,
            locale = Locale.US,
            descriptor = { it },
        )
        assertEquals(listOf("m/:none", "m/kettu", "m/alpha"), groupedCustom.map { it.id })

        val flatCustom = HomeProjectSorter.sortProjects(
            items = samples,
            sort = HomeProjectSort.CUSTOM,
            keepNoProjectFirstInCustom = false,
            locale = Locale.US,
            descriptor = { it },
        )
        assertEquals(listOf("m/kettu", "m/:none", "m/alpha"), flatCustom.map { it.id })

        val recent = HomeProjectSorter.sortProjects(
            items = samples,
            sort = HomeProjectSort.RECENT,
            keepNoProjectFirstInCustom = true,
            locale = Locale.US,
            descriptor = { it },
        )
        assertEquals(listOf("m/kettu", "m/:none", "m/alpha"), recent.map { it.id })

        val byName = HomeProjectSorter.sortProjects(
            items = samples,
            sort = HomeProjectSort.NAME,
            keepNoProjectFirstInCustom = true,
            locale = Locale.US,
            descriptor = { it },
        )
        assertEquals(listOf("m/:none", "m/alpha", "m/kettu"), byName.map { it.id })
    }

    @Test
    fun `HomeProjectSorter 按名称排序支持自然数字序且保持同值稳定`() {
        val samples = listOf(
            HomeSortableProject(id = "p10", isNoProject = false, name = "project 10", updatedAt = 10.0),
            HomeSortableProject(id = "p2", isNoProject = false, name = "Project 2", updatedAt = 10.0),
            HomeSortableProject(id = "p1", isNoProject = false, name = "project 1", updatedAt = 10.0),
        )

        val byName = HomeProjectSorter.sortProjects(
            items = samples,
            sort = HomeProjectSort.NAME,
            keepNoProjectFirstInCustom = true,
            locale = Locale.US,
            descriptor = { it },
        )
        assertEquals(listOf("p1", "p2", "p10"), byName.map { it.id })

        // 最近活跃时间完全相同时保持原顺序稳定
        val recentTie = HomeProjectSorter.sortProjects(
            items = samples,
            sort = HomeProjectSort.RECENT,
            keepNoProjectFirstInCustom = true,
            locale = Locale.US,
            descriptor = { it },
        )
        assertEquals(listOf("p10", "p2", "p1"), recentTie.map { it.id })
    }

    @Test
    fun `HomeProjectSorter 主机排序在三种策略下结果准确`() {
        data class StubHost(val id: String, val name: String, val latest: Double)

        val hosts = listOf(
            StubHost(id = "1", name = "Mason", latest = 100.0),
            StubHost(id = "2", name = "build-box", latest = 900.0),
            StubHost(id = "3", name = "friendMac", latest = 400.0),
        )

        val custom = HomeProjectSorter.sortHosts(
            hosts = hosts,
            sort = HomeProjectSort.CUSTOM,
            name = { it.name },
            latestActivity = { it.latest },
            locale = Locale.US,
        )
        assertEquals(listOf("1", "2", "3"), custom.map { it.id })

        val recent = HomeProjectSorter.sortHosts(
            hosts = hosts,
            sort = HomeProjectSort.RECENT,
            name = { it.name },
            latestActivity = { it.latest },
            locale = Locale.US,
        )
        assertEquals(listOf("2", "3", "1"), recent.map { it.id })

        val byName = HomeProjectSorter.sortHosts(
            hosts = hosts,
            sort = HomeProjectSort.NAME,
            name = { it.name },
            latestActivity = { it.latest },
            locale = Locale.US,
        )
        assertEquals(listOf("2", "3", "1"), byName.map { it.id })
    }
}
