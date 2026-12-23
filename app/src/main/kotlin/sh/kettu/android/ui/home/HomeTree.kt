package sh.kettu.android.ui.home

import androidx.compose.runtime.Immutable
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.ui.common.LazyListKeyUtils
import sh.kettu.android.ui.projects.ProjectRpcActions
import sh.kettu.kit.model.BotStatus
import sh.kettu.kit.model.LastTurn
import sh.kettu.kit.model.ProjectOrderItem
import sh.kettu.kit.model.SessionAttention
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.StepState
import sh.kettu.kit.model.TaskStatus
import sh.kettu.kit.model.TaskStepSummary
import sh.kettu.kit.model.TaskSummary
import java.util.Locale

// ============================================================================
// Home & Project tree model (1:1 with iOS HomeTree.swift, reused by Home,
// ProjectPage, Overview, and global RequestStore).
// ============================================================================

/** A child row beneath a top-level session or workflow task: a sub-session or a started step. */
@Immutable
internal data class HomeChild(
    val session: SessionSummary? = null,
    val step: TaskStepSummary? = null,
    val level: Int = 1,
    val subagents: List<SessionSummary> = emptyList(),
    val startedHere: Boolean = false,
) {
    val id: String
        get() = when {
            step != null -> "step/${step.id}"
            session != null -> session.id
            else -> ""
        }

    val sessionId: String?
        get() = step?.sessionId ?: session?.id

    val agentId: String?
        get() = session?.agentId ?: step?.agentId

    val asking: SessionSummary? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (session != null && session.isWaitingUser) {
            session
        } else {
            subagents.firstOrNull { it.isWaitingUser }
        }
    }

    val waits: Boolean get() = asking != null

    val running: Boolean by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val own = when {
            step != null -> step.state == StepState.RUNNING
            session != null -> session.isWorking
            else -> false
        }
        own || subagents.any { it.isWorking }
    }

    val isUnread: Boolean
        get() = session?.attention == SessionAttention.UNREAD

    /** Whether this child row should render the unread indicator (Waiting > Running > Unread). */
    val showsUnreadDot: Boolean
        get() = isUnread && !waits && !running
}

/** Priority bucket: NeedsYou > Running > Recent. */
internal enum class HomeGroup { NeedsYou, Running, Recent }

/** Top-level tree node: a user session or workflow task with its child rows and sub-agents. */
@Immutable
internal data class HomeNode(
    val host: HostModel,
    val hostState: HostUiState,
    val session: SessionSummary? = null,
    val task: TaskSummary? = null,
    val children: List<HomeChild> = emptyList(),
    val subagents: List<SessionSummary> = emptyList(),
    /** A task that belongs to No project: started from a session without one, or in a scratch folder. */
    val taskScratch: Boolean = false,
) : ProjectOrderItem {
    /** The conversation whose suggestion card started the task, which hangs first under it. */
    val startedHereSession: SessionSummary? get() = children.firstOrNull { it.startedHere }?.session

    /** The Bot whose work session it is; null for any other session and for a task. */
    val workBotId: String?
        get() = session?.takeIf { it.origin == SessionOrigin.BOT_WORK }?.bot?.botId?.takeIf { it.isNotEmpty() }

    override val orderAliasId: String? get() = startedHereSession?.id

    val parentId: String get() = session?.id ?: task?.id ?: ""
    val id: String get() = "${host.id}/$parentId"
    val isTask: Boolean get() = task != null
    /** Collision-free LazyList discriminator separating sessions and workflow tasks with identical raw IDs. */
    val stableListKey: String get() = "${host.id}/${if (isTask) "task" else "session"}/$parentId"

    val title: String
        get() = when {
            session != null -> session.displayTitle
            task != null -> task.title.ifBlank { task.workflowName }
            else -> ""
        }

    override val itemId: String get() = parentId
    override val sortTitle: String get() = title

    override val createdAt: Double
        get() = when {
            session != null -> session.createdAt
            task != null -> task.createdAt
            else -> 0.0
        }

    override val updatedAt: Double by lazy(LazyThreadSafetyMode.PUBLICATION) {
        when {
            session != null -> session.updatedAt
            task != null -> maxOf(task.updatedAt, children.firstOrNull { it.startedHere }?.session?.updatedAt ?: 0.0)
            else -> 0.0
        }
    }

    override val pinnedAt: Double?
        get() = session?.pinnedAt ?: task?.pinnedAt ?: startedHereSession?.pinnedAt

    val projectPath: String
        get() = session?.projectPath ?: task?.projectPath ?: ""

    val scratch: Boolean
        get() = session?.scratch ?: taskScratch

    /** What a Bot's work session asks, its Bot handles, so the session itself never waits for you. */
    private val isBotWork: Boolean get() = session?.origin == SessionOrigin.BOT_WORK

    val ownWaits: Boolean
        get() = when {
            session != null -> !isBotWork && session.isWaitingUser
            task != null -> task.status == TaskStatus.RUNNING && task.needsYou
            else -> false
        }

    val ownRuns: Boolean
        get() = when {
            session != null -> session.isWorking ||
                (isBotWork && (session.isWaitingUser || session.status == SessionStatus.AWAITING_PERMISSION))
            task != null -> task.status == TaskStatus.RUNNING && task.running
            else -> false
        }

    val askingSubagent: SessionSummary? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        subagents.firstOrNull { it.isWaitingUser }
    }

    val needsYou: Boolean by lazy(LazyThreadSafetyMode.PUBLICATION) {
        ownWaits || askingSubagent != null || children.any { it.waits }
    }

    val running: Boolean by lazy(LazyThreadSafetyMode.PUBLICATION) {
        ownRuns || subagents.any { it.isWorking } || children.any { it.running }
    }

    val ownUnread: Boolean
        get() = (session?.attention == SessionAttention.UNREAD) || (task?.unread == true)

    val hasUnreadChild: Boolean by lazy(LazyThreadSafetyMode.PUBLICATION) {
        children.any { it.isUnread }
    }

    val isUnread: Boolean by lazy(LazyThreadSafetyMode.PUBLICATION) {
        ownUnread || hasUnreadChild
    }

    /**
     * Unread state applicable to this parent row given whether its child list is [expanded].
     * Unread children roll up to the parent row only while collapsed; when expanded, each child row
     * renders its own unread indicator and the parent row reflects only [ownUnread].
     */
    fun isUnreadForRow(expanded: Boolean): Boolean =
        if (expanded) ownUnread else isUnread

    /**
     * Whether this row should render the unread indicator (dot and unread title emphasis),
     * preserving the tree status priority: Waiting > Running > Limit/Failed > Unread.
     */
    fun showsUnreadIndicator(expanded: Boolean): Boolean =
        isUnreadForRow(expanded) && !needsYou && !running && stoppedReason == null

    val stoppedReason: LastTurn.Reason?
        get() = when {
            session != null -> session.lastTurn?.reason?.takeIf {
                it == LastTurn.Reason.LIMIT || it == LastTurn.Reason.FAILED
            }
            task != null && task.error -> LastTurn.Reason.FAILED
            else -> null
        }

    val group: HomeGroup by lazy(LazyThreadSafetyMode.PUBLICATION) {
        when {
            needsYou -> HomeGroup.NeedsYou
            running || task?.status == TaskStatus.RUNNING -> HomeGroup.Running
            else -> HomeGroup.Recent
        }
    }

    /** Total count of waiting user requests across this node and its descendants. */
    val requestsCount: Int by lazy(LazyThreadSafetyMode.PUBLICATION) {
        var count = 0
        for (child in children) {
            val childWaits = if (child.step != null) {
                child.session?.isWaitingUser == false && child.waits
            } else {
                child.waits
            }
            if (childWaits) count++
        }
        for (sub in subagents) {
            if (sub.isWaitingUser) count++
        }
        when {
            session != null && !isBotWork && session.isWaitingUser -> count += 1
            task != null && task.status == TaskStatus.RUNNING && task.needsYou -> {
                count += maxOf(1, task.steps.count { it.state == StepState.NEEDS_YOU })
            }
        }
        count
    }

    val requestAgents: List<String>
        get() = buildList {
            if (session != null && !isBotWork && session.isWaitingUser) add(session.agentId)
            if (task != null && task.status == TaskStatus.RUNNING) {
                addAll(task.steps.filter { it.state == StepState.NEEDS_YOU }.mapNotNull { it.agentId })
            }
            addAll(subagents.filter { it.isWaitingUser }.map { it.agentId })
            addAll(children.mapNotNull { it.asking?.agentId })
        }

    val runningAgents: List<String>
        get() = buildList {
            if (session != null && ownRuns) add(session.agentId)
            if (task != null && task.status == TaskStatus.RUNNING) {
                addAll(task.steps.filter { it.state == StepState.RUNNING || it.state == StepState.NEEDS_YOU }.mapNotNull { it.agentId })
            }
            addAll(subagents.filter { it.isWorking }.map { it.agentId })
            addAll(children.filter { it.running }.mapNotNull { it.agentId })
        }

    /** Sessions expand automatically when a sub-session is running or waiting; tasks default collapsed. */
    val defaultOpen: Boolean by lazy(LazyThreadSafetyMode.PUBLICATION) {
        !isTask && children.any { it.running || it.waits }
    }

    /** True when this node's title, branch, or any child row contains [query] (case-insensitive). */
    fun matches(query: String): Boolean {
        val needle = query.trim().lowercase(Locale.ROOT)
        if (needle.isEmpty()) return true
        if (title.lowercase(Locale.ROOT).contains(needle)) return true
        if (session?.branch?.lowercase(Locale.ROOT)?.contains(needle) == true) return true
        if (task?.branch?.lowercase(Locale.ROOT)?.contains(needle) == true) return true
        return children.any { child ->
            child.session?.displayTitle?.lowercase(Locale.ROOT)?.contains(needle) == true ||
                child.session?.branch?.lowercase(Locale.ROOT)?.contains(needle) == true ||
                child.step?.name?.lowercase(Locale.ROOT)?.contains(needle) == true
        }
    }
}

internal val SessionSummary.isWaitingUser: Boolean
    get() = permissionCount > 0 || attention == SessionAttention.PERMISSION

internal val SessionSummary.isWorking: Boolean
    get() = status.isRunning || status == SessionStatus.STARTING

internal val SessionSummary.displayTitle: String
    get() = title?.takeIf { it.isNotBlank() } ?: KettuStrings.t("Untitled session")

/**
 * 单台主机在某一 [HostUiState] 引用下的不可变派生缓存：
 * 首页列表、总览角标、电脑切换胶囊与项目详情共享同一棵树与项目行快照，
 * 将单次主机刷新引起的 5~6 遍重复全量建树归并为 1 次。
 */
internal class HostHomeDerivedCache(
    val host: HostModel,
    val state: HostUiState,
    val tree: List<HomeNode>,
) {
    /** The rows last made, with the Bots whose work sessions showed in them. */
    @Volatile
    private var madeProjects: Pair<Set<String>, List<HomeProject>>? = null

    /** The computer's projects, with the work sessions of [shownBotIds] and those moved there. */
    fun projects(shownBotIds: Set<String>): List<HomeProject> {
        madeProjects?.let { (ids, rows) -> if (ids == shownBotIds) return rows }
        val rows = HomeProject.computeRowsForHost(host, state, tree + projectBotWorkNodes(host, state, shownBotIds))
        madeProjects = shownBotIds to rows
        return rows
    }

    val overviewAttentionCount: Int by lazy(LazyThreadSafetyMode.PUBLICATION) {
        tree.count { it.needsYou }
    }

    val runningCount: Int by lazy(LazyThreadSafetyMode.PUBLICATION) {
        tree.count { it.running && !it.needsYou }
    }

    val needsCount: Int by lazy(LazyThreadSafetyMode.PUBLICATION) {
        var total = state.waitingBotWorkSessions.size
        val workCountByBot = HashMap<String, Int>()
        for (ws in state.waitingBotWorkSessions) {
            ws.bot?.botId?.let { bid -> workCountByBot[bid] = (workCountByBot[bid] ?: 0) + 1 }
        }
        val coveredBotMainIds = HashSet<String>()
        for (ms in state.waitingBotMainSessions) {
            val matchedBot = ms.bot?.botId?.let { state.bot(it) }
                ?: state.bots.firstOrNull { b -> b.mainSessionId == ms.id || b.chatForSessionId(ms.id) != null }
            if (matchedBot?.chatForSessionId(ms.id)?.archived == true) continue
            total += 1
            (ms.bot?.botId ?: matchedBot?.id)?.let { coveredBotMainIds.add(it) }
        }
        for (bot in state.bots) {
            if (bot.needsYouCount <= 0 && bot.effectiveStatus != BotStatus.NEEDS_YOU) continue
            if (bot.id in coveredBotMainIds) continue
            if (bot.defaultChat?.archived == true) continue
            val workCovered = workCountByBot[bot.id] ?: 0
            if (workCovered > 0 && workCovered >= bot.needsYouCount) continue
            total += 1
        }
        for (node in tree) {
            total += node.requestsCount
        }
        total
    }
}

/** 读取或构建与 `(host, state)` 精确绑定的单槽首页派生缓存（按引用相等 `===` 命中）。 */
internal fun hostHomeDerivedCache(host: HostModel, state: HostUiState): HostHomeDerivedCache {
    val existing = host.homeDerivedCache as? HostHomeDerivedCache
    if (existing != null && existing.state === state) {
        return existing
    }
    val fresh = HostHomeDerivedCache(
        host = host,
        state = state,
        tree = computeHostHomeTree(host, state),
    )
    host.homeDerivedCache = fresh
    return fresh
}

/** Builds the Home/Project tree for one host (excluding archived, prepared, and Bot sessions). */
internal fun buildHostHomeTree(host: HostModel, state: HostUiState): List<HomeNode> =
    hostHomeDerivedCache(host, state).tree

/** The Bot work sessions that show in their projects here, running or done, but the archived ones. */
private fun projectBotWorkNodes(host: HostModel, state: HostUiState, shownBotIds: Set<String>): List<HomeNode> {
    val work = state.sessions.filter {
        it.origin == SessionOrigin.BOT_WORK && it.prepared == null && it.isProjectListed(shownBotIds) &&
            !state.isSessionArchived(it.id)
    }
    if (work.isEmpty()) return emptyList()
    val live = state.sessions.filter { !state.isSessionArchived(it.id) }.associateBy { it.id }
    val under = live.values.filter { it.parentId != null }.groupBy { it.parentId }
    val oldest = compareBy<SessionSummary> { it.createdAt }.thenBy { it.id }
    fun agents(id: String) = under[id].orEmpty().filter { it.origin == SessionOrigin.SUBAGENT }.sortedWith(oldest)
    return work.distinctBy { it.id }.filter { it.parentId == null || it.parentId !in live }.map { summary ->
        val seen = mutableSetOf(summary.id)
        val children = mutableListOf<HomeChild>()
        fun collect(id: String, level: Int) {
            for (kid in under[id].orEmpty().filter { it.origin == SessionOrigin.USER }.sortedWith(oldest)) {
                if (!seen.add(kid.id)) continue
                children += HomeChild(session = kid, level = level, subagents = agents(kid.id))
                collect(kid.id, 2)
            }
        }
        collect(summary.id, 1)
        HomeNode(host = host, hostState = state, session = summary, children = children, subagents = agents(summary.id))
    }
}

private val GeneratedScratchFolder = Regex("scratch-\\d{4}-\\d{2}-\\d{2}-[0-9a-f]{6}", RegexOption.IGNORE_CASE)

/** Whether [path] looks like a folder Kettu makes for a session without a project. */
private fun isScratchDirectoryPath(path: String): Boolean {
    val segments = path.split('/', '\\').filter { it.isNotEmpty() }
    if (segments.any { GeneratedScratchFolder.matches(it) }) return true
    return segments.indices.any { at ->
        val parent = segments.getOrNull(at - 1)?.lowercase(Locale.ROOT)
        segments[at].equals("scratch", ignoreCase = true) && at + 1 < segments.size && parent != null &&
            (parent == "kettu" || parent == ".kettu" || parent.startsWith("kettu-") || parent.startsWith("kettu "))
    }
}

/** Whether a task belongs to No project: what its sessions say first, then where it runs. */
private fun isTaskScratch(
    task: TaskSummary,
    origin: SessionSummary?,
    byId: Map<String, SessionSummary>,
    registered: Set<String>,
    scratchPaths: Set<String>,
): Boolean {
    origin?.let { return it.scratch }
    task.from?.sessionId?.let { byId[it] }?.let { return it.scratch }
    val path = ProjectRpcActions.normalizePath(task.projectPath)
    if (path.isNotEmpty() && path in registered) return false
    if (task.steps.any { step -> step.sessionId?.let { byId[it] }?.scratch == true }) return true
    return path.isNotEmpty() && (path in scratchPaths || isScratchDirectoryPath(path))
}

private fun computeHostHomeTree(host: HostModel, state: HostUiState): List<HomeNode> {
    val liveSessions = LazyListKeyUtils.deduplicateByKey(
        state.sessions.filter {
            it.prepared == null && !state.isSessionArchived(it.id) && !it.isHiddenFromNormalProjectList
        },
    ) { it.id }
    val byId = liveSessions.associateBy { it.id }

    val kids = mutableMapOf<String, MutableList<SessionSummary>>()
    val agents = mutableMapOf<String, MutableList<SessionSummary>>()

    for (s in liveSessions) {
        val parent = s.parentId ?: continue
        when (s.origin) {
            SessionOrigin.USER -> kids.getOrPut(parent) { mutableListOf() }.add(s)
            SessionOrigin.SUBAGENT -> agents.getOrPut(parent) { mutableListOf() }.add(s)
            else -> Unit
        }
    }
    kids.values.forEach { list -> list.sortWith(compareBy<SessionSummary> { it.createdAt }.thenBy { it.id }) }
    agents.values.forEach { list -> list.sortWith(compareBy<SessionSummary> { it.createdAt }.thenBy { it.id }) }

    fun collectChildren(parentId: String, level: Int, seen: MutableSet<String>): List<HomeChild> {
        val out = mutableListOf<HomeChild>()
        for (child in kids[parentId].orEmpty()) {
            if (!seen.add(child.id)) continue
            out.add(HomeChild(session = child, level = level, subagents = agents[child.id].orEmpty()))
            out.addAll(collectChildren(child.id, 2, seen))
        }
        for (sub in agents[parentId].orEmpty()) {
            if (!seen.add(sub.id)) continue
            out.addAll(collectChildren(sub.id, level, seen))
        }
        return out
    }

    val liveTasks = LazyListKeyUtils.deduplicateByKey(
        state.tasks.filter { it.archivedAt == null },
    ) { it.id }
    val stepSessionIds = state.tasks.flatMap { it.steps.mapNotNull { st -> st.sessionId } }.toSet()

    val startedFrom = mutableMapOf<String, String>()
    for (task in liveTasks.sortedByDescending { it.createdAt }) {
        val originId = task.from?.sessionId ?: continue
        if (originId in startedFrom) continue
        val originSession = byId[originId] ?: continue
        if (originSession.origin == SessionOrigin.USER && originSession.parentId == null) {
            startedFrom[originId] = task.id
        }
    }
    val taskOrigins = startedFrom.entries.associate { (sid, tid) -> tid to sid }

    val nodes = mutableListOf<HomeNode>()
    for (s in liveSessions) {
        if (s.origin != SessionOrigin.USER) continue
        val parent = s.parentId
        if (parent != null && (parent in byId || parent in stepSessionIds)) continue
        if (s.id in startedFrom) continue
        val seen = mutableSetOf(s.id)
        val childRows = collectChildren(s.id, 1, seen)
        nodes.add(
            HomeNode(
                host = host,
                hostState = state,
                session = s,
                children = childRows,
                subagents = agents[s.id].orEmpty(),
            ),
        )
    }

    val registered = state.projects.flatMapTo(HashSet()) { project ->
        (listOf(project.path) + project.folders.orEmpty()).map(ProjectRpcActions::normalizePath).filter { it.isNotEmpty() }
    }
    val everySession = state.sessions.associateBy { it.id }
    val scratchPaths = state.sessions.filter { it.scratch }.mapTo(HashSet()) { ProjectRpcActions.normalizePath(it.projectPath) }

    for (task in liveTasks) {
        val seen = mutableSetOf<String>()
        val childRows = mutableListOf<HomeChild>()
        val originId = taskOrigins[task.id]
        val originSummary = originId?.let { byId[it] }
        if (originSummary != null) {
            seen.add(originSummary.id)
            childRows.add(
                HomeChild(
                    session = originSummary,
                    level = 1,
                    subagents = agents[originSummary.id].orEmpty(),
                    startedHere = true,
                ),
            )
            childRows.addAll(collectChildren(originSummary.id, 2, seen))
        }
        val startedSteps = task.steps
            .filter { it.rounds > 0 && it.startedAt != null }
            .sortedWith(compareBy<TaskStepSummary> { it.startedAt ?: 0.0 }.thenBy { it.id })
        for (step in startedSteps) {
            val stepSession = step.sessionId?.let { byId[it] }
            val stepSubagents = step.sessionId?.let { agents[it].orEmpty() } ?: emptyList()
            childRows.add(HomeChild(session = stepSession, step = step, level = 1, subagents = stepSubagents))
            val sid = step.sessionId
            if (sid != null && seen.add(sid)) {
                childRows.addAll(collectChildren(sid, 2, seen))
            }
        }
        nodes.add(
            HomeNode(
                host = host,
                hostState = state,
                task = task,
                children = childRows,
                taskScratch = isTaskScratch(task, originSummary, everySession, registered, scratchPaths),
            ),
        )
    }

    return nodes.sortedByDescending { it.updatedAt }
}

/** Resolves a project's display name on this host. */
internal fun HostUiState.projectDisplayName(path: String): String {
    if (path.isBlank()) return KettuStrings.t("No project")
    return projects.firstOrNull { it.path == path }?.name
        ?: path.trimEnd('/').substringAfterLast('/').ifBlank { path }
}
