package sh.kettu.android.system

import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.model.LastTurn
import sh.kettu.kit.model.PlanItem
import sh.kettu.kit.model.PlanProgress
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.push.NotificationChoices
import java.util.Locale

/** Lightweight session reference passed into [LiveUpdateReducer] along with per-host notification preferences. */
data class LiveSessionRef(
    val hostId: String,
    val hostName: String,
    val session: SessionSummary,
    val choices: NotificationChoices = NotificationChoices(),
    val suppressedInForeground: Boolean = false,
)

/** Per-session rich digest populated on-demand from `sessions.outline` and `sessions.outputs`. */
data class LiveSessionDigest(
    val latestPrompt: String? = null,
    val latestReply: String? = null,
    val todoItems: List<PlanItem> = emptyList(),
    val lastTurnMs: Long? = null,
    /** Turn start timestamp (`session.turnStartedAt`) for which [latestReply] was observed. */
    val replyUpdatedForTurn: Long? = null,
)

/** Clean Markdown-to-plain-text summarizer for notification titles and summaries. */
object LiveUpdateMarkdown {
    private val codeFenceRegex = Regex("```[\\s\\S]*?```")
    private val inlineCodeRegex = Regex("`([^`]*)`")
    private val imageRegex = Regex("!\\[([^\\]]*)\\]\\([^)]*\\)")
    private val linkRegex = Regex("\\[([^\\]]+)\\]\\([^)]*\\)")
    private val headingRegex = Regex("(?m)^#{1,6}\\s*")
    private val bulletRegex = Regex("(?m)^\\s*([-*+]|\\d+\\.)\\s+")
    private val blockquoteRegex = Regex("(?m)^>\\s*")
    private val boldItalicRegex = Regex("\\*{1,3}([^*]+)\\*{1,3}|_{1,3}([^_]+)_{1,3}")
    private val multiSpaceRegex = Regex("\\s+")

    fun summarize(raw: String?, maxChars: Int = 140): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw
            .replace(codeFenceRegex, " [code] ")
            .replace(imageRegex) { it.groupValues[1].ifBlank { "[image]" } }
            .replace(linkRegex) { it.groupValues[1] }
            .replace(inlineCodeRegex) { it.groupValues[1] }
            .replace(headingRegex, "")
            .replace(blockquoteRegex, "")
            .replace(bulletRegex, "")
            .replace(boldItalicRegex) { it.groupValues[1].ifEmpty { it.groupValues[2] } }
            .replace(multiSpaceRegex, " ")
            .trim()
        if (cleaned.isEmpty()) return null
        return if (cleaned.length <= maxChars) cleaned else cleaned.take(maxChars - 1).trimEnd() + "…"
    }

    fun formatDuration(ms: Long): String {
        val sec = (ms / 1000L).coerceAtLeast(1L)
        return when {
            sec < 60L -> "${sec}s"
            sec < 3600L -> "${sec / 60L}m${sec % 60L}s"
            else -> "${sec / 3600L}h${(sec % 3600L) / 60L}m"
        }
    }
}

/** String lookup abstraction defaulting to [KettuStrings] so [LiveUpdateReducer] stays pure-JVM testable. */
fun interface LiveUpdateStringLookup {
    fun t(key: String): String
    fun tf(key: String, vararg args: Any): String {
        var result = t(key)
        for (arg in args) {
            result = result.replaceFirst("%@", arg.toString())
        }
        return result
    }

    companion object {
        val Default: LiveUpdateStringLookup = LiveUpdateStringLookup { key -> KettuStrings.t(key) }
    }
}

/**
 * Pure state reducer that selects the single highest-priority session for the Android 16+
 * Promoted Live Update notification.
 *
 * Priority:
 * 1. `WAITING` — sessions waiting on user approval (respecting `choices.permission`)
 * 2. `RUNNING` — active sessions executing a turn
 * 3. Recent `DONE` / `ERROR` — transient completion or failure kept for a short window
 *
 * Respects per-host [NotificationChoices] (`muted`, `permission`, `turnEnded`, `errors`, `details`),
 * global lock-screen redaction (`showLockScreenDetails`), and foreground suppression when the user
 * is actively viewing the session.
 */
class LiveUpdateReducer(
    private val strings: LiveUpdateStringLookup = LiveUpdateStringLookup.Default,
) {
    enum class Kind { WAITING, RUNNING, DONE, ERROR }

    data class Snapshot(
        val kind: Kind,
        val shortChip: String,
        val title: String,
        val subtitle: String,
        val showDetails: Boolean,
        val hostId: String,
        val hostName: String,
        val sessionId: String,
        val agentId: String? = null,
        val agentLabel: String = "Kettu",
        val startedAtMs: Long? = null,
        val activeCount: Int = 0,
        val waitingCount: Int = 0,
        val progressDone: Int? = null,
        val progressTotal: Int? = null,
        val currentStepText: String? = null,
        val lastCompletedText: String? = null,
        val todoItems: List<PlanItem> = emptyList(),
        val userPrompt: String? = null,
        val replySummary: String? = null,
        val lastTurnMs: Long? = null,
        val limitResetAtMs: Long? = null,
    )

    private data class RecentEvent(
        val ref: LiveSessionRef,
        val observedAtMs: Long,
        val isError: Boolean,
        val isLimit: Boolean,
        val showCompletedPlan: Boolean,
    )

    private val previouslyActiveIds = LinkedHashSet<String>()
    private val completedPlanAlreadyShown = HashMap<String, String>()
    private val incompletePlanSeenInTurn = HashSet<String>()
    private var recentEvent: RecentEvent? = null
    private var dismissedAtMs: Long = 0L

    fun dismissTransient(nowMs: Long = System.currentTimeMillis()) {
        dismissedAtMs = nowMs
        recentEvent = null
    }

    /** Drops cached tracking state for sessions that are no longer present on any host. */
    fun pruneToKnownKeys(knownKeys: Set<String>) {
        previouslyActiveIds.retainAll(knownKeys)
        completedPlanAlreadyShown.keys.retainAll(knownKeys)
        incompletePlanSeenInTurn.retainAll(knownKeys)
        recentEvent?.let { ev ->
            if (sessionKey(ev.ref) !in knownKeys) {
                recentEvent = null
            }
        }
    }

    /** Drops cached tracking state for a host that was disconnected or forgotten. */
    fun removeHost(hostId: String) {
        val prefix = "$hostId:"
        previouslyActiveIds.removeAll { it.startsWith(prefix) }
        completedPlanAlreadyShown.keys.removeAll { it.startsWith(prefix) }
        incompletePlanSeenInTurn.removeAll { it.startsWith(prefix) }
        if (recentEvent?.ref?.hostId == hostId) {
            recentEvent = null
        }
    }

    fun reduce(
        allSessions: List<LiveSessionRef>,
        digestsByKey: Map<String, LiveSessionDigest> = emptyMap(),
        showLockScreenDetails: Boolean = true,
        nowMs: Long = System.currentTimeMillis(),
    ): Snapshot? {
        val eligible = allSessions.filter { ref ->
            val s = ref.session
            s.origin != SessionOrigin.SUBAGENT &&
                !s.missing &&
                s.prepared == null &&
                s.id !in ref.choices.muted
        }

        val currentActive = LinkedHashSet<String>()
        for (ref in eligible) {
            val s = ref.session
            val sid = sessionKey(ref)
            val digest = digestsByKey[sid]
            val plan = s.plan?.takeIf { it.total > 0 }
            val todos = digest?.todoItems.orEmpty()
            val sig = planSignature(plan, todos)
            val allDone = isAllCompleted(plan, todos)
            val isWaiting = s.permissionCount > 0 || s.status == SessionStatus.AWAITING_PERMISSION
            val isRunning = s.status.isRunning || s.turnStartedAt != null

            if (sig == null) {
                incompletePlanSeenInTurn.remove(sid)
                completedPlanAlreadyShown.remove(sid)
            } else if (!allDone) {
                incompletePlanSeenInTurn.add(sid)
                completedPlanAlreadyShown.remove(sid)
            } else if ((isWaiting || isRunning) && sid !in incompletePlanSeenInTurn) {
                completedPlanAlreadyShown[sid] = sig
            }

            if (isWaiting || isRunning) {
                currentActive.add(sid)
            } else if (sid in previouslyActiveIds) {
                val hadIncomplete = incompletePlanSeenInTurn.remove(sid)
                if (sig != null && allDone) completedPlanAlreadyShown[sid] = sig
                // Never fire a transient completion/error banner if the user is viewing this session right now.
                if (!ref.suppressedInForeground) {
                    val reason = s.lastTurn?.reason
                    val isLimit = reason == LastTurn.Reason.LIMIT
                    val isErr = s.status == SessionStatus.FAILED || reason == LastTurn.Reason.FAILED || isLimit
                    val allowed = if (isErr) ref.choices.errors else ref.choices.turnEnded
                    if (allowed) {
                        recentEvent = RecentEvent(
                            ref = ref,
                            observedAtMs = nowMs,
                            isError = isErr,
                            isLimit = isLimit,
                            showCompletedPlan = !isErr && hadIncomplete,
                        )
                    }
                }
            }
        }
        previouslyActiveIds.clear()
        previouslyActiveIds.addAll(currentActive)

        recentEvent?.let { ev ->
            val keepMs = if (ev.isError) ERROR_KEEP_MS else DONE_KEEP_MS
            if (nowMs - ev.observedAtMs > keepMs) recentEvent = null
        }

        val waiting = eligible
            .filter { ref ->
                !ref.suppressedInForeground &&
                    ref.choices.permission &&
                    (ref.session.permissionCount > 0 || ref.session.status == SessionStatus.AWAITING_PERMISSION)
            }
            .sortedByDescending { it.session.updatedAt }

        val running = eligible
            .filter { ref ->
                !ref.suppressedInForeground &&
                    (ref.session.status.isRunning || ref.session.turnStartedAt != null) &&
                    ref.session.permissionCount <= 0 &&
                    ref.session.status != SessionStatus.AWAITING_PERMISSION
            }
            .sortedByDescending { it.session.updatedAt }

        if (waiting.isNotEmpty()) {
            return buildWaitingSnapshot(waiting, digestsByKey, showLockScreenDetails)
        }

        if (running.isNotEmpty()) {
            return buildRunningSnapshot(running, digestsByKey, showLockScreenDetails, nowMs)
        }

        recentEvent?.takeIf { it.observedAtMs > dismissedAtMs }?.let { ev ->
            // Re-check latest suppression/mute state if the session is still in the current list.
            val currentRef = eligible.firstOrNull { sessionKey(it) == sessionKey(ev.ref) } ?: ev.ref
            if (currentRef.suppressedInForeground || currentRef.session.id in currentRef.choices.muted) {
                return null
            }
            return if (ev.isError) {
                buildErrorSnapshot(ev, currentRef, digestsByKey, showLockScreenDetails, nowMs)
            } else {
                buildDoneSnapshot(ev, currentRef, digestsByKey, showLockScreenDetails)
            }
        }

        return null
    }

    private fun buildWaitingSnapshot(
        waiting: List<LiveSessionRef>,
        digestsByKey: Map<String, LiveSessionDigest>,
        showLockScreenDetails: Boolean,
    ): Snapshot {
        val lead = waiting.first()
        val s = lead.session
        val sid = sessionKey(lead)
        val showDetails = showLockScreenDetails && lead.choices.details
        val totalWaiting = waiting.sumOf { maxOf(1, it.session.permissionCount) }
        val agentLabel = displayAgent(s.agentId)
        val chip = if (totalWaiting > 1) {
            strings.tf("%@ wait", totalWaiting)
        } else {
            strings.t("Approve")
        }.take(7)

        if (!showDetails) {
            return Snapshot(
                kind = Kind.WAITING,
                shortChip = chip,
                title = lead.hostName,
                subtitle = strings.t("Waiting for your approval"),
                showDetails = false,
                hostId = lead.hostId,
                hostName = lead.hostName,
                sessionId = s.id,
                agentId = s.agentId,
                agentLabel = agentLabel,
                startedAtMs = s.turnStartedAt?.toLong(),
                activeCount = waiting.size,
                waitingCount = totalWaiting,
            )
        }

        val digest = digestsByKey[sid]
        val rawPlan = s.plan?.takeIf { it.total > 0 }
        val rawTodos = digest?.todoItems.orEmpty()
        val suppress = shouldSuppressPlan(sid, rawPlan, rawTodos)
        val plan = if (suppress) null else rawPlan
        val visibleTodos = if (suppress) emptyList() else rawTodos
        val doneCount = plan?.done ?: visibleTodos.count { it.status == PlanItem.Status.COMPLETED }.takeIf { visibleTodos.isNotEmpty() }
        val totalCount = plan?.total ?: visibleTodos.size.takeIf { it > 0 }
        val title = s.title?.takeIf { it.isNotBlank() } ?: strings.t("Needs your answer")
        val turnStartMs = s.turnStartedAt?.toLong()
        val freshReply = if (
            digest?.latestReply != null &&
            turnStartMs != null &&
            digest.replyUpdatedForTurn == turnStartMs
        ) {
            digest.latestReply
        } else {
            null
        }
        val userPrompt = digest?.latestPrompt?.takeIf { it.isNotBlank() }
        val sub = buildString {
            if (totalWaiting > 1) {
                append(strings.tf("%@ requests waiting", totalWaiting))
            } else {
                append(strings.t("Waiting for your approval"))
            }
            if (doneCount != null && totalCount != null) append(" · Todo $doneCount/$totalCount")
            append(" · ").append(lead.hostName)
        }
        return Snapshot(
            kind = Kind.WAITING,
            shortChip = chip,
            title = "$agentLabel · $title",
            subtitle = sub,
            showDetails = true,
            hostId = lead.hostId,
            hostName = lead.hostName,
            sessionId = s.id,
            agentId = s.agentId,
            agentLabel = agentLabel,
            startedAtMs = turnStartMs,
            activeCount = waiting.size,
            waitingCount = totalWaiting,
            progressDone = doneCount,
            progressTotal = totalCount,
            currentStepText = plan?.current?.text?.takeIf { it.isNotBlank() }
                ?: visibleTodos.firstOrNull { it.status == PlanItem.Status.IN_PROGRESS }?.content?.takeIf { it.isNotBlank() },
            lastCompletedText = visibleTodos.lastOrNull { it.status == PlanItem.Status.COMPLETED }?.content,
            todoItems = visibleTodos,
            userPrompt = userPrompt,
            replySummary = freshReply,
            lastTurnMs = digest?.lastTurnMs,
        )
    }

    private fun buildRunningSnapshot(
        running: List<LiveSessionRef>,
        digestsByKey: Map<String, LiveSessionDigest>,
        showLockScreenDetails: Boolean,
        nowMs: Long,
    ): Snapshot {
        val lead = running.first()
        val s = lead.session
        val sid = sessionKey(lead)
        val showDetails = showLockScreenDetails && lead.choices.details
        val agentLabel = displayAgent(s.agentId)
        val turnStartMs = s.turnStartedAt?.toLong()

        if (!showDetails) {
            val chip = if (running.size > 1) {
                strings.tf("%@ live", running.size)
            } else {
                strings.t("Running")
            }.take(7)
            val sub = if (running.size > 1) {
                strings.tf("%@ sessions running", running.size)
            } else {
                strings.t("Session running")
            }
            return Snapshot(
                kind = Kind.RUNNING,
                shortChip = chip,
                title = lead.hostName,
                subtitle = sub,
                showDetails = false,
                hostId = lead.hostId,
                hostName = lead.hostName,
                sessionId = s.id,
                agentId = s.agentId,
                agentLabel = agentLabel,
                startedAtMs = turnStartMs ?: s.updatedAt.toLong().takeIf { it > 0L } ?: nowMs,
                activeCount = running.size,
                waitingCount = 0,
            )
        }

        val digest = digestsByKey[sid]
        val rawPlan = s.plan?.takeIf { it.total > 0 }
        val rawTodos = digest?.todoItems.orEmpty()
        val suppress = shouldSuppressPlan(sid, rawPlan, rawTodos)
        val plan = if (suppress) null else rawPlan
        val visibleTodos = if (suppress) emptyList() else rawTodos
        val doneCount = plan?.done ?: visibleTodos.count { it.status == PlanItem.Status.COMPLETED }.takeIf { visibleTodos.isNotEmpty() }
        val totalCount = plan?.total ?: visibleTodos.size.takeIf { it > 0 }
        val activeStep = plan?.current?.text?.takeIf { it.isNotBlank() }
            ?: visibleTodos.firstOrNull { it.status == PlanItem.Status.IN_PROGRESS }?.content?.takeIf { it.isNotBlank() }
        val title = s.title?.takeIf { it.isNotBlank() } ?: strings.t("Running")
        val userPrompt = digest?.latestPrompt?.takeIf { it.isNotBlank() }
        // Strict turn isolation: only show a reply while RUNNING if it was produced in the current turn.
        val freshLiveReply = if (
            digest?.latestReply != null &&
            turnStartMs != null &&
            digest.replyUpdatedForTurn == turnStartMs
        ) {
            digest.latestReply
        } else {
            null
        }
        val chip = when {
            running.size > 1 -> strings.tf("%@ live", running.size)
            doneCount != null && totalCount != null -> "$doneCount/$totalCount"
            else -> strings.t("Running")
        }.take(7)

        val promptAlreadyInTitle = userPrompt != null && (
            title.contains(userPrompt.take(12), ignoreCase = true) ||
                userPrompt.contains(title.take(12), ignoreCase = true)
            )
        val sub = buildString {
            if (running.size > 1) append(strings.tf("%@ running · ", running.size))
            when {
                freshLiveReply != null -> append(freshLiveReply.take(64))
                doneCount != null && totalCount != null -> {
                    append("Todo $doneCount/$totalCount")
                    if (!activeStep.isNullOrBlank()) append(" · ▸ $activeStep")
                }
                userPrompt != null && !promptAlreadyInTitle -> append(userPrompt.take(56))
                else -> {
                    append(lead.hostName)
                    s.branch?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                }
            }
            if (length < 28 && !contains(lead.hostName)) {
                append(" · ").append(lead.hostName)
            }
        }
        return Snapshot(
            kind = Kind.RUNNING,
            shortChip = chip,
            title = "$agentLabel · $title",
            subtitle = sub,
            showDetails = true,
            hostId = lead.hostId,
            hostName = lead.hostName,
            sessionId = s.id,
            agentId = s.agentId,
            agentLabel = agentLabel,
            startedAtMs = turnStartMs ?: s.updatedAt.toLong().takeIf { it > 0L } ?: nowMs,
            activeCount = running.size,
            waitingCount = 0,
            progressDone = doneCount,
            progressTotal = totalCount,
            currentStepText = activeStep,
            lastCompletedText = visibleTodos.lastOrNull { it.status == PlanItem.Status.COMPLETED }?.content,
            todoItems = visibleTodos,
            userPrompt = userPrompt,
            replySummary = freshLiveReply,
            lastTurnMs = digest?.lastTurnMs,
        )
    }

    private fun buildErrorSnapshot(
        ev: RecentEvent,
        ref: LiveSessionRef,
        digestsByKey: Map<String, LiveSessionDigest>,
        showLockScreenDetails: Boolean,
        nowMs: Long,
    ): Snapshot {
        val s = ref.session
        val sid = sessionKey(ref)
        val showDetails = showLockScreenDetails && ref.choices.details
        val agentLabel = displayAgent(s.agentId)
        val chip = if (ev.isLimit) strings.t("Limit") else strings.t("Error")
        val resetMs = s.lastTurn?.limit?.resetsAt?.toLong()

        if (!showDetails) {
            return Snapshot(
                kind = Kind.ERROR,
                shortChip = chip.take(7),
                title = ref.hostName,
                subtitle = strings.t("Turn failed, open Kettu for details"),
                showDetails = false,
                hostId = ref.hostId,
                hostName = ref.hostName,
                sessionId = s.id,
                agentId = s.agentId,
                agentLabel = agentLabel,
                limitResetAtMs = resetMs?.takeIf { it > nowMs },
            )
        }

        val digest = digestsByKey[sid]
        val title = s.title?.takeIf { it.isNotBlank() } ?: ref.hostName
        val sub = when {
            ev.isLimit && resetMs != null && resetMs > nowMs -> {
                val mins = ((resetMs - nowMs + 59_999L) / 60_000L).coerceAtLeast(1L)
                val lbl = s.lastTurn?.limit?.label?.takeIf { it.isNotBlank() } ?: strings.t("Plan")
                strings.tf("%@ limit reached, resets in %@m", lbl, mins)
            }
            ev.isLimit -> strings.t("Plan limit reached")
            !s.lastTurn?.error.isNullOrBlank() -> s.lastTurn!!.error!!.take(72)
            else -> strings.t("Turn failed, tap to inspect")
        }
        return Snapshot(
            kind = Kind.ERROR,
            shortChip = chip.take(7),
            title = "$agentLabel · $title",
            subtitle = sub,
            showDetails = true,
            hostId = ref.hostId,
            hostName = ref.hostName,
            sessionId = s.id,
            agentId = s.agentId,
            agentLabel = agentLabel,
            userPrompt = digest?.latestPrompt?.takeIf { it.isNotBlank() },
            replySummary = digest?.latestReply?.takeIf { it.isNotBlank() },
            lastTurnMs = digest?.lastTurnMs,
            limitResetAtMs = resetMs?.takeIf { it > nowMs },
        )
    }

    private fun buildDoneSnapshot(
        ev: RecentEvent,
        ref: LiveSessionRef,
        digestsByKey: Map<String, LiveSessionDigest>,
        showLockScreenDetails: Boolean,
    ): Snapshot {
        val s = ref.session
        val sid = sessionKey(ref)
        val showDetails = showLockScreenDetails && ref.choices.details
        val agentLabel = displayAgent(s.agentId)
        val chip = strings.t("Done").take(7)

        if (!showDetails) {
            return Snapshot(
                kind = Kind.DONE,
                shortChip = chip,
                title = ref.hostName,
                subtitle = strings.t("Turn finished, open Kettu for details"),
                showDetails = false,
                hostId = ref.hostId,
                hostName = ref.hostName,
                sessionId = s.id,
                agentId = s.agentId,
                agentLabel = agentLabel,
            )
        }

        val digest = digestsByKey[sid]
        val title = s.title?.takeIf { it.isNotBlank() } ?: ref.hostName
        val rawPlan = s.plan?.takeIf { it.total > 0 }
        val rawTodos = digest?.todoItems.orEmpty()
        val suppress = shouldSuppressPlan(sid, rawPlan, rawTodos, allowJustCompleted = ev.showCompletedPlan)
        val plan = if (suppress) null else rawPlan
        val visibleTodos = if (suppress) emptyList() else rawTodos
        val doneCount = plan?.done ?: visibleTodos.count { it.status == PlanItem.Status.COMPLETED }.takeIf { visibleTodos.isNotEmpty() }
        val totalCount = plan?.total ?: visibleTodos.size.takeIf { it > 0 }
        val replySummary = digest?.latestReply?.takeIf { it.isNotBlank() }

        val sub = buildString {
            when {
                replySummary != null -> append(replySummary.take(72))
                doneCount != null && totalCount != null -> append(strings.tf("All %@ steps completed", totalCount))
                else -> append(strings.t("Turn finished"))
            }
            digest?.lastTurnMs?.takeIf { it > 0L }?.let {
                append(" · ").append(LiveUpdateMarkdown.formatDuration(it))
            }
        }
        return Snapshot(
            kind = Kind.DONE,
            shortChip = chip,
            title = "$agentLabel · $title",
            subtitle = sub,
            showDetails = true,
            hostId = ref.hostId,
            hostName = ref.hostName,
            sessionId = s.id,
            agentId = s.agentId,
            agentLabel = agentLabel,
            progressDone = doneCount,
            progressTotal = totalCount,
            todoItems = visibleTodos,
            userPrompt = digest?.latestPrompt?.takeIf { it.isNotBlank() },
            replySummary = replySummary,
            lastTurnMs = digest?.lastTurnMs,
        )
    }

    private fun shouldSuppressPlan(
        sid: String,
        plan: PlanProgress?,
        todos: List<PlanItem>,
        allowJustCompleted: Boolean = false,
    ): Boolean {
        val sig = planSignature(plan, todos) ?: return false
        if (!isAllCompleted(plan, todos)) return false
        if (allowJustCompleted) return false
        return completedPlanAlreadyShown[sid] == sig
    }

    companion object {
        const val DONE_KEEP_MS = 30_000L
        const val ERROR_KEEP_MS = 60_000L

        fun sessionKey(ref: LiveSessionRef): String = "${ref.hostId}:${ref.session.id}"

        fun planSignature(plan: PlanProgress?, todos: List<PlanItem>): String? {
            if (todos.isNotEmpty()) {
                return "t:${todos.size}:${todos.joinToString("|") { it.content.take(24) }}"
            }
            if (plan != null && plan.total > 0) {
                return "p:${plan.total}:${plan.current?.text.orEmpty().take(24)}"
            }
            return null
        }

        fun isAllCompleted(plan: PlanProgress?, todos: List<PlanItem>): Boolean {
            if (todos.isNotEmpty()) return todos.all { it.status == PlanItem.Status.COMPLETED }
            if (plan != null && plan.total > 0) return plan.done >= plan.total
            return false
        }

        fun displayAgent(agentId: String?): String {
            val raw = agentId?.substringBefore("~")?.trim().orEmpty()
            if (raw.isEmpty()) return "Kettu"
            return when (raw.lowercase(Locale.US)) {
                "claude-code", "claude" -> "Claude"
                "codex" -> "Codex"
                "antigravity" -> "Antigravity"
                "gemini", "gemini-cli" -> "Gemini"
                "opencode" -> "OpenCode"
                "pi" -> "Pi"
                "kimi", "kimi-code" -> "Kimi"
                "deepseek", "deepseek-harness" -> "DeepSeek"
                else -> raw.replaceFirstChar { it.uppercaseChar() }.take(14)
            }
        }
    }
}
