package sh.kettu.android.ui.overview

import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.NeedItem
import sh.kettu.android.app.RequestStore
import sh.kettu.android.app.SessionAnswers
import sh.kettu.android.app.WaitingRequestEntry
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.common.LazyListKeyUtils
import sh.kettu.android.ui.home.HomeNode
import sh.kettu.android.ui.home.buildHostHomeTree
import sh.kettu.android.ui.requests.buildPermissionRequestPresentation
import sh.kettu.android.ui.requests.requestHeadline
import sh.kettu.android.ui.requests.waitingEntrySummaryLine
import sh.kettu.kit.model.LastTurn
import sh.kettu.kit.model.PermissionRisk
import sh.kettu.kit.model.SessionOutputs
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.TaskStatus
import sh.kettu.kit.model.ThreadRequest
import sh.kettu.kit.model.ToolEntry
import sh.kettu.kit.model.isBatchSelectablePermission
import sh.kettu.kit.model.resolvePermissionRisk

internal const val OVERVIEW_OUTPUTS_PREFETCH_LIMIT = 24
internal const val OVERVIEW_RECENTLY_ACTIVE_WINDOW_MS = 24 * 3600_000L
internal const val OVERVIEW_OUTPUTS_CONCURRENCY = 4
internal const val OVERVIEW_SCREEN_OUTPUTS_FRESH_MS = 15_000L

/** Filter chips above Overview Inbox's Needs you list. */
internal enum class InboxRequestFilter {
    All,
    Permissions,
    Questions,
    Plans,
}

/** Counts shown inside Overview Inbox's filter chips. */
internal data class InboxFilterCounts(
    val all: Int,
    val permissions: Int,
    val questions: Int,
    val plans: Int,
) {
    fun countFor(filter: InboxRequestFilter): Int = when (filter) {
        InboxRequestFilter.All -> all
        InboxRequestFilter.Permissions -> permissions
        InboxRequestFilter.Questions -> questions
        InboxRequestFilter.Plans -> plans
    }
}

/** Semantic tone for the kind label on the second line of an Inbox request row. */
internal enum class InboxKindTone {
    Normal,
    Risky,
    Destructive,
}

/** Render-ready presentation for one waiting request row in Overview Inbox. */
internal data class OverviewInboxRowModel(
    val entryId: String,
    val title: String,
    val isTitleMono: Boolean,
    val kindLabel: String,
    val kindTone: InboxKindTone,
    val sessionName: String,
    val showHost: Boolean,
    val hostPlatform: String?,
    val hostName: String,
    val askedAt: Double,
    val batchEligible: Boolean,
    val failureMessage: String?,
)

/** Visual tone for the Overview entry badge in the top bar and tablet sidebar. */
internal enum class OverviewBadgeTone {
    None,
    Waiting,
    Ready,
}

/**
 * Badge state for the Overview navigation entry:
 * waiting requests win (solid `attDot` pill with white text), falling back to a muted gray count
 * of ready items when nothing waits, or hidden when neither exists.
 */
internal data class OverviewBadgeState(
    val count: Int,
    val tone: OverviewBadgeTone,
) {
    val visible: Boolean get() = tone != OverviewBadgeTone.None && count > 0
}

/** Computes the Overview top bar / sidebar badge state from waiting request and ready counts. */
internal fun computeOverviewBadgeState(
    waitingRequestCount: Int,
    readyItemCount: Int,
): OverviewBadgeState = when {
    waitingRequestCount > 0 -> OverviewBadgeState(count = waitingRequestCount, tone = OverviewBadgeTone.Waiting)
    readyItemCount > 0 -> OverviewBadgeState(count = readyItemCount, tone = OverviewBadgeTone.Ready)
    else -> OverviewBadgeState(count = 0, tone = OverviewBadgeTone.None)
}

/**
 * Resolves the effective hosts and effective filter id for [hostFilter].
 * When [hostFilter] matches a paired host, returns only that host; when null or stale
 * (e.g., after removing a computer), falls back consistently to all paired hosts and a null filter.
 */
internal fun <H> resolveScopedHosts(
    hosts: List<H>,
    hostFilter: String?,
    idOf: (H) -> String,
): Pair<List<H>, String?> {
    if (hostFilter == null) return hosts to null
    val chosen = hosts.firstOrNull { idOf(it) == hostFilter }
    return if (chosen != null) listOf(chosen) to hostFilter else hosts to null
}

/** Filters global waiting entries to [effectiveHostFilter] and deduplicates by entry id. */
internal fun scopeWaitingEntries(
    entries: List<WaitingRequestEntry>,
    effectiveHostFilter: String?,
): List<WaitingRequestEntry> {
    val scoped = if (effectiveHostFilter == null) {
        entries
    } else {
        entries.filter { it.host.id == effectiveHostFilter }
    }
    return LazyListKeyUtils.deduplicateByKey(scoped) { it.id }
}

/**
 * Builds the sorted, `stableListKey`-deduplicated list of top-level Overview nodes across
 * [hosts], matching the exact node set rendered in [OverviewScreen].
 */
internal fun buildOverviewNodes(
    hosts: List<Pair<HostModel, HostUiState>>,
): List<HomeNode> {
    val raw = hosts.flatMap { (host, state) ->
        buildHostHomeTree(host, state)
    }.sortedByDescending { it.updatedAt }
    return LazyListKeyUtils.deduplicateByKey(raw) { it.stableListKey }
}

/** Resolves cached [SessionOutputs] for a session [HomeNode] from a per-host cache map. */
internal fun sessionOutputsForNode(
    node: HomeNode,
    outputsByHost: Map<String, Map<String, SessionOutputs>>,
): SessionOutputs? {
    val sessionId = node.session?.id ?: return null
    return outputsByHost[node.host.id]?.get(sessionId)
}

internal fun SessionSummary.isOverviewFailed(): Boolean =
    status == SessionStatus.FAILED ||
        endedReason == LastTurn.Reason.FAILED ||
        endedReason == LastTurn.Reason.LIMIT ||
        endedReason == LastTurn.Reason.CANCELLED

internal fun SessionSummary.isOverviewPlanDone(): Boolean =
    plan != null && plan!!.total > 0 && plan!!.done >= plan!!.total

/**
 * Counts unique Ready-to-deliver items across [hosts] using the exact same bucket rules,
 * cached [SessionOutputs], timestamp [nowMs], and `stableListKey` deduplication as [OverviewScreen].
 */
internal fun computeOverviewReadyCount(
    hosts: List<Pair<HostModel, HostUiState>>,
    outputsByHost: Map<String, Map<String, SessionOutputs>> = emptyMap(),
    nowMs: Long = System.currentTimeMillis(),
): Int = computeOverviewReadyCountForNodes(
    nodes = buildOverviewNodes(hosts),
    outputsByHost = outputsByHost,
    nowMs = nowMs,
)

/**
 * Counts unique Ready-to-deliver items from [nodes] using [outputsByHost] and [nowMs],
 * deduplicating by `stableListKey` to match the rendered Overview list.
 */
internal fun computeOverviewReadyCountForNodes(
    nodes: List<HomeNode>,
    outputsByHost: Map<String, Map<String, SessionOutputs>> = emptyMap(),
    nowMs: Long = System.currentTimeMillis(),
): Int = LazyListKeyUtils.deduplicateByKey(nodes) { it.stableListKey }.count { node ->
    classifyOverviewBucket(
        node = node,
        outputs = sessionOutputsForNode(node, outputsByHost),
        nowMs = nowMs,
    ) == OverviewBucket.Ready
}

/**
 * Returns true when [node] would fall into [OverviewBucket.Stopped] without [SessionOutputs],
 * meaning non-empty `outputs.artifacts` can promote it to [OverviewBucket.Ready].
 */
internal fun needsOutputsForReadyClassification(
    node: HomeNode,
    nowMs: Long = System.currentTimeMillis(),
): Boolean {
    if (node.needsYou) return false
    if (node.running || node.task?.status == TaskStatus.RUNNING) return false
    if (node.task != null) return false
    val session = node.session ?: return false
    if (session.isOverviewFailed()) return false
    if (!session.prs.isNullOrEmpty() || session.pr != null) return false
    if (session.isOverviewPlanDone()) return false
    val recentlyActive = (nowMs - session.updatedAt.toLong()) <= OVERVIEW_RECENTLY_ACTIVE_WINDOW_MS
    if (session.endedReason == LastTurn.Reason.END_TURN && recentlyActive) return false
    return true
}

/**
 * Selects the online session nodes within [OverviewScreen]'s top-[limit] window whose
 * Ready-bucket status depends on `sessions.outputs` (artifacts).
 */
internal fun selectOverviewReadyOutputsCandidates(
    nodes: List<HomeNode>,
    nowMs: Long = System.currentTimeMillis(),
    limit: Int = OVERVIEW_OUTPUTS_PREFETCH_LIMIT,
): List<HomeNode> = nodes
    .filter { it.hostState.linkVisual == HostLinkVisual.Online }
    .take(limit)
    .filter { needsOutputsForReadyClassification(it, nowMs) }

/**
 * Returns the earliest epoch timestamp (ms) at which any currently-Ready node in [nodes]
 * drops out of [OverviewBucket.Ready] due to the 24-hour `END_TURN` recency window expiring,
 * or null when no Ready node relies solely on that recency window.
 */
internal fun nextOverviewReadyExpiryMs(
    nodes: List<HomeNode>,
    outputsByHost: Map<String, Map<String, SessionOutputs>> = emptyMap(),
    nowMs: Long = System.currentTimeMillis(),
): Long? {
    var earliest: Long? = null
    for (node in nodes) {
        if (node.needsYou || node.running || node.task != null) continue
        val session = node.session ?: continue
        if (session.endedReason != LastTurn.Reason.END_TURN) continue
        if (session.isOverviewFailed()) continue
        val outputs = sessionOutputsForNode(node, outputsByHost)
        val hasDeliverable = !session.prs.isNullOrEmpty() || session.pr != null ||
            (outputs?.artifacts?.isNotEmpty() == true)
        if (hasDeliverable || session.isOverviewPlanDone()) continue
        val expiryAt = session.updatedAt.toLong() + OVERVIEW_RECENTLY_ACTIVE_WINDOW_MS + 1L
        if (expiryAt > nowMs) {
            earliest = if (earliest == null) expiryAt else minOf(earliest, expiryAt)
        }
    }
    return earliest
}

/** Maps a waiting entry to its dedicated filter chip category, or null if shown only under All. */
internal fun inboxFilterCategory(entry: WaitingRequestEntry): InboxRequestFilter? = when (entry.request) {
    is ThreadRequest.Permission -> InboxRequestFilter.Permissions
    is ThreadRequest.Questions -> InboxRequestFilter.Questions
    is ThreadRequest.PlanApproval -> InboxRequestFilter.Plans
    else -> null
}

/** Filters waiting entries by the active Inbox chip. */
internal fun filterInboxEntries(
    entries: List<WaitingRequestEntry>,
    filter: InboxRequestFilter,
): List<WaitingRequestEntry> = if (filter == InboxRequestFilter.All) {
    entries
} else {
    entries.filter { inboxFilterCategory(it) == filter }
}

/** Tallies waiting entries for the All / Permissions / Questions / Plans filter chips. */
internal fun countInboxFilters(entries: List<WaitingRequestEntry>): InboxFilterCounts {
    var permissions = 0
    var questions = 0
    var plans = 0
    for (entry in entries) {
        when (inboxFilterCategory(entry)) {
            InboxRequestFilter.Permissions -> permissions++
            InboxRequestFilter.Questions -> questions++
            InboxRequestFilter.Plans -> plans++
            InboxRequestFilter.All, null -> Unit
        }
    }
    return InboxFilterCounts(
        all = entries.size,
        permissions = permissions,
        questions = questions,
        plans = plans,
    )
}

/**
 * Returns true when an Inbox row can be checked in batch Select mode:
 * only unflagged permissions (`host risk == safe`, else legacy `risky != true` and the local check
 * does not mark it Risky) that belong to a session and offer an allow action.
 */
internal fun isInboxEntryBatchEligible(entry: WaitingRequestEntry): Boolean {
    if (entry.sessionId == null) return false
    // bot_work 会话权限与 Bot 主会话提问不参与批量直提
    if (entry.needItem.kind is NeedItem.Kind.BotMain) return false
    if ((entry.needItem.kind as? NeedItem.Kind.Session)?.summary?.let { it.isBotWork || it.isBotMain } == true) return false
    val req = entry.request as? ThreadRequest.Permission ?: return false
    if (!isBatchSelectablePermission(req.permission, req.tool.toolKind)) return false
    val options = req.permission.options
    return options.isEmpty() || options.any { it.kind.allows }
}

/** Extracts the first heading or non-blank line from a plan's Markdown for single-line Inbox rows. */
internal fun extractPlanTitle(markdown: String): String? {
    val lines = markdown.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
    if (lines.isEmpty()) return null
    val heading = lines.firstOrNull { it.startsWith("#") }
        ?.trimStart('#')
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
    return heading ?: lines.first()
}

/** Maps a single [WaitingRequestEntry] to its Overview Inbox row presentation. */
internal fun buildInboxRowModel(
    entry: WaitingRequestEntry,
    hostStates: Map<String, HostUiState>,
    snapshot: RequestStore.Snapshot,
    sessionAnswers: SessionAnswers,
    showHost: Boolean,
): OverviewInboxRowModel {
    val req = entry.request
    val (title, isMono) = resolveInboxRowTitle(entry, snapshot)
    val (kindLabel, kindTone) = resolveInboxRowKind(entry)
    val failure = req?.let { sessionAnswers.failure(it) }
    return OverviewInboxRowModel(
        entryId = entry.id,
        title = title,
        isTitleMono = isMono,
        kindLabel = kindLabel,
        kindTone = kindTone,
        sessionName = entry.needItem.name(hostStates),
        showHost = showHost,
        hostPlatform = entry.hostState.platform,
        hostName = entry.hostState.name,
        askedAt = entry.askedAt,
        batchEligible = isInboxEntryBatchEligible(entry),
        failureMessage = failure,
    )
}

private fun resolveInboxRowTitle(
    entry: WaitingRequestEntry,
    snapshot: RequestStore.Snapshot,
): Pair<String, Boolean> {
    return when (val req = entry.request) {
        is ThreadRequest.Permission -> {
            val tool = req.tool
            if (tool.toolKind == ToolEntry.Kind.EXECUTE) {
                val cmd = tool.rawInput
                    ?.lineSequence()
                    ?.map { it.trim() }
                    ?.firstOrNull { it.isNotEmpty() }
                    ?: tool.title.trim().takeIf { it.isNotEmpty() }
                    ?: requestHeadline(req, entry.hostState.name)
                cmd to true
            } else {
                val presentation = buildPermissionRequestPresentation(tool)
                val targetLine = presentation.targetText
                    ?.lineSequence()
                    ?.map { it.trim() }
                    ?.firstOrNull { it.isNotEmpty() }
                (targetLine ?: presentation.headline) to false
            }
        }
        is ThreadRequest.Questions -> {
            val text = req.questions.firstOrNull()?.question?.trim()?.takeIf { it.isNotEmpty() }
                ?: req.tool.question?.trim()?.takeIf { it.isNotEmpty() }
                ?: requestHeadline(req, entry.hostState.name)
            text to false
        }
        is ThreadRequest.PlanApproval -> {
            val title = extractPlanTitle(req.plan.markdown)
                ?: requestHeadline(req, entry.hostState.name)
            title to false
        }
        is ThreadRequest.Decision -> {
            req.entry.title.ifBlank { requestHeadline(req, entry.hostState.name) } to false
        }
        is ThreadRequest.FileAccess -> {
            requestHeadline(req, entry.hostState.name) to false
        }
        else -> waitingEntrySummaryLine(entry, snapshot) to false
    }
}

private fun resolveInboxRowKind(entry: WaitingRequestEntry): Pair<String, InboxKindTone> {
    if (entry.suggestion != null) {
        return KettuStrings.t("Workflow") to InboxKindTone.Normal
    }
    return when (val req = entry.request) {
        is ThreadRequest.Permission -> {
            when (resolvePermissionRisk(req.permission, req.tool.toolKind)) {
                PermissionRisk.DESTRUCTIVE ->
                    "${KettuStrings.t("Permission (inbox)")} · ${KettuStrings.t("Destructive")}" to InboxKindTone.Destructive
                PermissionRisk.RISKY ->
                    "${KettuStrings.t("Permission (inbox)")} · ${KettuStrings.t("Risky")}" to InboxKindTone.Risky
                PermissionRisk.SAFE ->
                    KettuStrings.t("Permission (inbox)") to InboxKindTone.Normal
            }
        }
        is ThreadRequest.Questions -> KettuStrings.t("Question (inbox)") to InboxKindTone.Normal
        is ThreadRequest.Decision -> KettuStrings.t("Decision") to InboxKindTone.Normal
        is ThreadRequest.FileAccess -> KettuStrings.t("File access") to InboxKindTone.Normal
        is ThreadRequest.PlanApproval -> KettuStrings.t("Plan") to InboxKindTone.Normal
        is ThreadRequest.WorkflowProposal -> KettuStrings.t("Workflow") to InboxKindTone.Normal
        is ThreadRequest.BotWorkRequest -> {
            val risk = req.entry.permission?.let { resolvePermissionRisk(it, req.entry.toolKind) }
            if (risk == PermissionRisk.DESTRUCTIVE) {
                "${KettuStrings.t("Permission (inbox)")} · ${KettuStrings.t("Destructive")}" to InboxKindTone.Destructive
            } else {
                KettuStrings.t("Permission (inbox)") to InboxKindTone.Normal
            }
        }
        null -> when (entry.needItem.kind) {
            is NeedItem.Kind.Task -> KettuStrings.t("Task") to InboxKindTone.Normal
            is NeedItem.Kind.BotMain -> KettuStrings.t("Bot") to InboxKindTone.Normal
            else -> KettuStrings.t("Request") to InboxKindTone.Normal
        }
        else -> KettuStrings.t("Request") to InboxKindTone.Normal
    }
}
