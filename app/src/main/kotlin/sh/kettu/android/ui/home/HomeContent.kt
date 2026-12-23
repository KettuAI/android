package sh.kettu.android.ui.home

import androidx.compose.runtime.Immutable
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.model.BotRequest
import sh.kettu.kit.model.BotRequestStatus
import sh.kettu.kit.model.BotStatus
import sh.kettu.kit.model.HomeProjectLayout
import sh.kettu.kit.model.HomeProjectSort

/** What Home's list is narrowed to. */
enum class HomeOnly {
    All, Waiting, Running, Unread;

    val label: String
        get() = KettuStrings.t(
            when (this) {
                All -> "All"
                Waiting -> "Needs you"
                Running -> "Running"
                Unread -> "Unread"
            },
        )

    internal fun holds(node: HomeNode): Boolean = when (this) {
        All -> true
        Waiting -> node.needsYou
        Running -> node.group == HomeGroup.Running
        Unread -> node.unseen
    }

    internal fun holds(item: HomeBotItem): Boolean = when (this) {
        All -> true
        Waiting -> item.line.state == HomeBotLine.State.Waits
        Running -> item.line.state == HomeBotLine.State.Runs
        Unread -> item.bot.unread
    }
}

/**
 * What a Bot does now, as its row says it: a word in front when there is one to say, then the
 * thing it is about.
 */
@Immutable
internal data class HomeBotLine(
    val state: State,
    val text: String,
    /** When it was last at it, for the row's end while nothing is going on. */
    val at: Double?,
) {
    enum class State { Waits, Runs, Done, Paused, Quiet }

    companion object {
        fun of(item: HomeBotItem): HomeBotLine {
            val bot = item.bot
            val host = item.hostState
            val requests = host.botRequests.filter { it.botId == bot.id }
            val latest = requests.filter { it.endedAt != null }.maxByOrNull { it.endedAt ?: 0.0 }
            val chatTitle = bot.mainSessionId?.let { host.session(it) }?.title?.takeIf { it.isNotBlank() }
            fun titled(status: BotRequestStatus) =
                requests.firstOrNull { it.status == status }?.title?.takeIf { it.isNotBlank() } ?: chatTitle ?: bot.description
            val (state, text) = when {
                bot.needsYouCount > 0 || bot.status == BotStatus.NEEDS_YOU || host.waitingBotWorkCount(bot.id) > 0 ->
                    State.Waits to titled(BotRequestStatus.WaitingUser)
                bot.paused -> State.Paused to bot.description
                bot.activeCount > 0 || bot.status == BotStatus.RUNNING -> State.Runs to titled(BotRequestStatus.Running)
                bot.unread -> State.Done to (said(latest) ?: chatTitle ?: bot.description)
                else -> State.Quiet to (said(latest) ?: bot.description)
            }
            return HomeBotLine(state, text, bot.lastActivityAt ?: latest?.endedAt)
        }

        private fun said(request: BotRequest?): String? {
            if (request == null) return null
            val summary = request.summary?.lineSequence()?.firstOrNull { it.isNotBlank() }.orEmpty()
            return plainLine(summary.ifEmpty { request.title }).takeIf { it.isNotEmpty() }
        }
    }
}

private val LineStart = Regex("^\\s*(#{1,6}\\s+|>\\s+|[-*+]\\s+|\\d+\\.\\s+)")
private val Link = Regex("!?\\[([^\\]]*)]\\([^)]*\\)")
private val Emphasis = Regex("(\\*\\*|__|~~|`)")

/** A line of Markdown as it reads, without its marks. */
internal fun plainLine(text: String): String =
    text.replace(LineStart, "").replace(Link, "$1").replace(Emphasis, "").trim()

/**
 * Home's list as it is drawn: the pinned sessions, then either one part for each computer with its
 * Bots and projects, or the Bots and the projects of all computers shown.
 */
@Immutable
internal data class HomeContent(
    val pinned: List<HomeNode>,
    val groups: List<Group>,
    /** Drawn as one list of Bots and one of projects: a single computer, or the flat list of all. */
    val parts: Boolean,
    /** The projects of a flat list, which keeps an order of its own across computers. */
    val projects: List<HomeProject>,
) {
    @Immutable
    data class Group(
        val host: HostModel,
        val hostState: HostUiState,
        val bots: List<HomeBotItem>,
        val projects: List<HomeProject>,
    ) {
        val waiting: Int by lazy(LazyThreadSafetyMode.PUBLICATION) {
            projects.sumOf { it.waitingCount } + bots.count { it.line.state == HomeBotLine.State.Waits }
        }
        val running: Int by lazy(LazyThreadSafetyMode.PUBLICATION) {
            projects.sumOf { it.runningCount } + bots.count { it.line.state == HomeBotLine.State.Runs }
        }
    }

    val bots: List<HomeBotItem> get() = groups.flatMap { it.bots }

    val isEmpty: Boolean
        get() = pinned.isEmpty() && projects.isEmpty() && groups.all { it.bots.isEmpty() && it.projects.isEmpty() }

    /** Every project drawn, in either arrangement. */
    val allProjects: List<HomeProject> get() = if (parts) projects else groups.flatMap { it.projects }

    companion object {
        fun build(
            hostPairs: List<Pair<HostModel, HostUiState>>,
            pairedCount: Int,
            layout: HomeProjectLayout,
            sort: HomeProjectSort,
            showEmpty: Boolean,
            flatOrder: List<String>,
            botOrder: List<String>,
            only: HomeOnly,
            shownBotIds: Set<String>,
        ): HomeContent {
            val several = pairedCount > 1 && hostPairs.size > 1
            val snapshot = HomeProjectsSnapshot.build(
                hostPairs = hostPairs,
                several = several,
                layout = layout,
                sort = sort,
                showEmpty = showEmpty && only == HomeOnly.All,
                flatOrder = flatOrder,
                shownBotIds = shownBotIds,
            )
            val all = hostPairs.flatMap { (host, state) -> state.bots.map { HomeBotItem(host, state, it) } }
            val bots = HomeBotOrder.ordered(all, botOrder, { it.key }, { it.bot.createdAt }).filter(only::holds)

            // The pinned sessions stand in a part of their own, and No project comes last.
            fun rows(items: List<HomeProject>): List<HomeProject> {
                val shown = items.mapNotNull { item ->
                    val nodes = item.nodes.filter { it.pinnedAt == null && only.holds(it) }
                    if (nodes.isEmpty() && (item.project == null || only != HomeOnly.All)) null else item.copy(nodes = nodes)
                }
                return shown.filter { it.project != null } + shown.filter { it.project == null }
            }

            val parts = !(several && layout == HomeProjectLayout.COMPUTER)
            return HomeContent(
                pinned = snapshot.allFlatEditableItems.flatMap { it.nodes }
                    .filter { it.pinnedAt != null && only.holds(it) }
                    .distinctBy { it.stableListKey }
                    .sortedWith(compareBy({ it.pinnedAt ?: 0.0 }, { it.id })),
                groups = if (parts) {
                    hostPairs.map { (host, state) -> Group(host, state, bots.filter { it.host === host }, emptyList()) }
                } else {
                    snapshot.groups.mapNotNull { group ->
                        Group(group.host, group.hostState, bots.filter { it.host === group.host }, rows(group.items))
                            .takeUnless { only != HomeOnly.All && it.bots.isEmpty() && it.projects.isEmpty() }
                    }
                },
                parts = parts,
                projects = if (parts) rows(snapshot.flatItems) else emptyList(),
            )
        }
    }
}
