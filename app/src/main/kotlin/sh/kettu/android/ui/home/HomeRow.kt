package sh.kettu.android.ui.home

import androidx.compose.runtime.Immutable
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.kit.model.BotSessionRef
import sh.kettu.kit.model.BotView
import sh.kettu.kit.model.ProjectOrderItem
import sh.kettu.kit.model.ProjectSessionGroup
import sh.kettu.kit.model.ProjectSessionOrder
import sh.kettu.kit.model.SessionAttention
import sh.kettu.kit.model.SessionSort
import sh.kettu.kit.model.SessionSummary

/**
 * A row under a project: one session or task, or all the work sessions a Bot has there as one row
 * that opens. Home and the project's page fold them alike.
 */
@Immutable
internal data class HomeRow(
    /** The computer's id and the row's, which is also where a fold keeps whether it is open. */
    val id: String,
    /** The Bot whose work sessions these are; null for a session or a task on its own. */
    val botId: String?,
    /** One session or task, or the Bot's sessions, the latest first. */
    val nodes: List<HomeNode>,
    override val itemId: String,
) : ProjectOrderItem {
    override val sortTitle: String
        get() = if (botId == null) nodes.first().sortTitle else botRef?.botName ?: nodes.first().sortTitle
    override val createdAt: Double get() = nodes.maxOf { it.createdAt }
    override val updatedAt: Double get() = nodes.maxOf { it.updatedAt }
    override val pinnedAt: Double? get() = if (botId == null) nodes.first().pinnedAt else null
    override val orderAliasId: String? get() = nodes.first().orderAliasId

    val host: HostModel get() = nodes.first().host
    val hostState: HostUiState get() = nodes.first().hostState

    /** What the Bot's work sessions say of it, which names it while its computer is not paired. */
    val botRef: BotSessionRef? get() = nodes.firstOrNull()?.session?.bot

    val unread: List<SessionSummary>
        get() = nodes.mapNotNull { it.session }.filter { it.attention == SessionAttention.UNREAD }

    /** The one state that matters most of all its sessions, else when the last was active. */
    fun end(nowMs: Long = System.currentTimeMillis()): HomeRowEnd {
        if (nodes.any { it.needsYou }) return HomeRowEnd.Waits
        nodes.forEachIndexed { index, node ->
            // A failure the user has seen stays on its own row, unless nothing came after it.
            val summary = node.session ?: return@forEachIndexed
            if (index != 0 && summary.attention == SessionAttention.NONE) return@forEachIndexed
            RowEnding.of(summary)?.let { ending ->
                if (ending != RowEnding.Cancelled) return HomeRowEnd.Failed(ending == RowEnding.Limit)
            }
        }
        nodes.firstOrNull { it.group == HomeGroup.Running }?.let { return HomeRowEnd.Runs(it.hostState.isLive, null) }
        if (unread.isNotEmpty()) return HomeRowEnd.Unread
        return HomeRowEnd.time(updatedAt, nowMs)
    }

    /**
     * Its sessions that are done, which can be archived together: none that runs, waits or left
     * something running, and none whose Bot still holds the work open.
     */
    fun finished(states: Map<String, HostUiState>): List<SessionSummary> = nodes.mapNotNull { node ->
        val summary = node.session ?: return@mapNotNull null
        if (summary.parentId != null || summary.pinnedAt != null || node.needsYou || node.running) return@mapNotNull null
        val under = listOf(summary) + node.subagents + node.children.mapNotNull { it.session } +
            node.children.flatMap { it.subagents }
        if (under.any { it.backgroundWork == true }) return@mapNotNull null
        val home = summary.bot?.let { resolveBot(it, node.host.id, states)?.first }?.let { states[it] }
        val request = home?.botRequestOf(summary.id) ?: node.hostState.botRequestOf(summary.id)
        summary.takeIf { request == null || request.status.isTerminal }
    }
}

private fun HostUiState.botRequestOf(sessionId: String) = botRequests.firstOrNull { it.sessionId == sessionId }

/** A project's rows in their groups: its Bots' work sessions folded, but the pinned ones. */
internal fun homeRowGroups(
    hostId: String,
    projectPath: String?,
    nodes: List<HomeNode>,
    sort: SessionSort,
    order: List<String>?,
    pinnedSort: SessionSort,
    pinnedOrder: List<String>?,
): List<ProjectSessionGroup<HomeRow>> = ProjectSessionOrder.groups(
    items = homeRows(hostId, projectPath, nodes),
    sort = sort,
    order = order,
    pinnedSort = pinnedSort,
    pinnedOrder = pinnedOrder,
)

private fun homeRows(hostId: String, projectPath: String?, nodes: List<HomeNode>): List<HomeRow> {
    fun single(node: HomeNode) = HomeRow(id = "$hostId/${node.parentId}", botId = null, nodes = listOf(node), itemId = node.parentId)
    if (projectPath == null) return nodes.map(::single)
    val byBot = nodes.filter { it.pinnedAt == null && it.workBotId != null }.groupBy { it.workBotId }
    val made = HashSet<String>()
    return nodes.mapNotNull { node ->
        val botId = node.workBotId
        val group = if (node.pinnedAt == null && botId != null) byBot[botId].orEmpty() else emptyList()
        when {
            botId == null || group.size < 2 -> single(node)
            !made.add(botId) -> null
            else -> {
                val item = "bot-work:$botId:$projectPath"
                HomeRow(
                    id = "$hostId/$item",
                    botId = botId,
                    nodes = group.sortedWith(compareByDescending<HomeNode> { it.updatedAt }.thenBy { it.parentId }),
                    itemId = item,
                )
            }
        }
    }
}

/**
 * The Bot a session names, with the id of the computer it lives on: its home computer first, then
 * the one the session is on, then any other that has it.
 */
internal fun resolveBot(ref: BotSessionRef, fallbackHostId: String, states: Map<String, HostUiState>): Pair<String, BotView>? {
    val order = listOfNotNull(ref.homeHostId, fallbackHostId) + states.keys
    for (id in order.distinct()) states[id]?.bot(ref.botId)?.let { return id to it }
    return null
}

/** How a session's last turn ended, when a row says so. */
internal enum class RowEnding {
    Limit, Failed, Cancelled;

    companion object {
        fun of(summary: SessionSummary): RowEnding? {
            if (summary.isWorking) return null
            return when (summary.lastTurn?.reason) {
                sh.kettu.kit.model.LastTurn.Reason.LIMIT -> Limit
                sh.kettu.kit.model.LastTurn.Reason.FAILED -> Failed
                sh.kettu.kit.model.LastTurn.Reason.CANCELLED -> Cancelled
                null -> if (
                    summary.attention == SessionAttention.ERROR ||
                    summary.status == sh.kettu.kit.model.SessionStatus.FAILED
                ) {
                    Failed
                } else {
                    null
                }
                else -> null
            }
        }
    }
}
