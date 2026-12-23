package sh.kettu.android.ui.home

import android.content.Context
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.NewSessionTarget
import sh.kettu.android.app.SessionPanelKind
import sh.kettu.android.app.SessionRef
import sh.kettu.android.app.TaskRef
import sh.kettu.android.ui.common.PopAnchor
import sh.kettu.android.ui.common.PopItem
import sh.kettu.android.ui.common.PopMenu
import sh.kettu.android.ui.projects.ProjectRpcActions
import sh.kettu.kit.client.setBotWorkVisibility
import sh.kettu.kit.model.BotSessionRef
import sh.kettu.kit.model.BotView
import sh.kettu.kit.model.BotWorkVisibility
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.SessionAttention
import sh.kettu.kit.model.SessionSort
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.TaskSummary

/** What the rows of a list ask the user before they do it, or show in a sheet. */
@Stable
internal class HomeAsks {
    var archivingSession by mutableStateOf<ArchiveSessionAsk?>(null)
    var renamingSession by mutableStateOf<Pair<HostModel, SessionSummary>?>(null)
    var deletingSession by mutableStateOf<Pair<HostModel, SessionSummary>?>(null)
    var deletingTask by mutableStateOf<Pair<HostModel, TaskSummary>?>(null)
    var editingProject by mutableStateOf<Pair<HostModel, Project>?>(null)
    var importingInto by mutableStateOf<Pair<HostModel, Project>?>(null)
    var archivingProject by mutableStateOf<Pair<HostModel, Project>?>(null)
    var removingProject by mutableStateOf<Pair<HostModel, Project>?>(null)
}

/** What the rows of Home and of a project do, and the one menu they open at the row held. */
@Stable
internal class HomeActions(
    val app: AppModel,
    private val scope: CoroutineScope,
    private val context: Context,
    private val navigate: () -> (AppRoute) -> Unit,
) {
    val asks = HomeAsks()
    val menu = PopAnchor()
    var menuItems by mutableStateOf<@Composable () -> List<PopItem>>({ emptyList() })
        private set

    /** The row whose buttons a swipe has shown. */
    var swiped by mutableStateOf<String?>(null)

    fun showMenu(at: Rect?, items: @Composable () -> List<PopItem>) {
        swiped = null
        menuItems = items
        menu.show(at ?: return)
    }

    fun open(route: AppRoute) = navigate()(route)

    fun openSession(host: HostModel, id: String) = open(AppRoute.Session(SessionRef(host.id, id)))
    fun openTask(host: HostModel, id: String) = open(AppRoute.Task(TaskRef(host.id, id)))

    /** A Bot opens in its main chat. */
    fun openBot(hostId: String, bot: BotView) = open(botRoute(hostId, bot))

    fun openProject(item: HomeProject) = open(
        item.project?.let { AppRoute.Project(item.host.id, it.path) } ?: AppRoute.NoProject(item.host.id),
    )

    fun newSession(item: HomeProject) = open(
        AppRoute.NewSession(NewSessionTarget(item.host.id, item.project?.path, noProject = item.project == null)),
    )

    fun openPanel(item: HomeProject, kind: SessionPanelKind) {
        val session = item.panelSession
        val project = item.project
        when {
            session != null -> open(AppRoute.SessionPanel(SessionRef(item.host.id, session.id), kind))
            project != null && (kind == SessionPanelKind.Files || kind == SessionPanelKind.Changes) ->
                open(AppRoute.ProjectPanel(item.host.id, project.path, kind))
            else -> openProject(item)
        }
    }

    fun newBotChat(item: HomeBotItem) = launch {
        val chat = item.host.newBotChat(item.bot.id).getOrNull()
        if (chat != null) open(AppRoute.BotChat(item.host.id, item.bot.id, chatId = chat.chatId)) else openBot(item.host.id, item.bot)
    }

    fun bot(ref: BotSessionRef?, host: HostModel): Pair<String, BotView>? =
        ref?.let { resolveBot(it, host.id, states()) }

    fun states(): Map<String, HostUiState> = app.state.value.hosts.associate { it.id to it.state.value }

    fun stop(host: HostModel, id: String) = attempt(host) { runCatching { host.client.cancel(id) } }

    fun setMuted(host: HostModel, id: String, muted: Boolean) = launch {
        ProjectRpcActions.setSessionMuted(host, id, muted)
            .onSuccess { app.showToast(KettuStrings.t(if (it) "Notifications muted" else "Notifications unmuted")) }
            .onFailure { host.reportActionError(it.message) }
    }

    fun fork(host: HostModel, id: String) = launch {
        runCatching { host.client.fork(id) }
            .onSuccess {
                host.refreshAll()
                openSession(host, it.id)
            }
            .onFailure { host.reportActionError(it.message) }
    }

    fun openUrl(url: String) {
        runCatching { CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url)) }
    }

    /** Archives the session with what hangs under it, asking first while a sub-session still runs. */
    fun archive(host: HostModel, summary: SessionSummary) =
        handleArchiveSessionRequest(app, host, summary) { asks.archivingSession = it }

    fun archiveOnly(host: HostModel, summary: SessionSummary) =
        archiveSessionWithUndo(app, host, summary, cascadeChildren = false)

    /** Archives several sessions of a computer at once, with one Undo for all. */
    fun archive(host: HostModel, summaries: List<SessionSummary>) {
        summaries.forEach { host.archiveSession(it.id) }
        app.showToast(KettuStrings.tf("Archived %lld sessions", summaries.size), KettuStrings.t("Undo")) {
            summaries.forEach { host.unarchiveSession(it.id) }
        }
    }

    fun markRead(host: HostModel, summaries: List<SessionSummary>) =
        summaries.filter { it.attention == SessionAttention.UNREAD }.forEach { host.markSessionUnread(it.id, false) }

    fun markRead(item: HomeProject) =
        item.host.markProjectAllRead(projectPath = item.project?.path, scratchOnly = item.project == null)

    /**
     * Takes a Bot's work sessions out of their project, so they show with the Bot alone; Undo puts
     * back those that moved.
     */
    fun keepWithBot(host: HostModel, ids: List<String>) = launch {
        val moved = showBotWork(host, ids, BotWorkVisibility.BOT_PRIVATE)
        if (moved.isEmpty()) return@launch
        app.showToast(KettuStrings.tf("Moved %lld sessions back to Bot private", moved.size), KettuStrings.t("Undo")) {
            launch { showBotWork(host, moved, BotWorkVisibility.PROJECT) }
        }
    }

    /** Changes where Bot work sessions show and returns those that changed; a failure is said once. */
    private suspend fun showBotWork(host: HostModel, ids: List<String>, visibility: BotWorkVisibility): List<String> {
        var failure: Throwable? = null
        val moved = ids.filter { id ->
            runCatching { host.client.setBotWorkVisibility(id, visibility) }.onFailure { failure = it }.isSuccess
        }
        failure?.let { host.reportActionError(it.message) }
        return moved
    }

    fun pinProject(item: HomeProject) {
        val project = item.project ?: return
        attempt(item.host) { ProjectRpcActions.pinProject(item.host, project.path, !item.isPinned) }
    }

    fun sortProject(item: HomeProject, sort: SessionSort) =
        attempt(item.host) { ProjectRpcActions.setProjectSessionSort(item.host, item.project?.path, sort) }

    /** The rows' place after a drag: a computer keeps the order of its own, the flat list's is kept here. */
    fun moveProject(across: Boolean, pinned: Boolean, host: HostModel, before: List<String>, after: List<String>, from: Int, to: Int) {
        if (across) {
            app.moveFlatProject(before, from, to)
            return
        }
        fun path(id: String?) = id?.removePrefix("${host.id}/")?.takeIf { it.isNotEmpty() && it != ":none" }
        if (pinned) {
            val paths = after.mapNotNull(::path)
            if (paths.isNotEmpty()) attempt(host) { ProjectRpcActions.setPinnedProjectOrder(host, paths) }
        } else {
            host.moveProject(path(before.getOrNull(from)) ?: return, before = path(after.getOrNull(to + 1)))
        }
    }

    fun launch(block: suspend CoroutineScope.() -> Unit) {
        scope.launch(block = block)
    }

    private fun attempt(host: HostModel, block: suspend () -> Result<*>) = launch {
        block().onFailure { host.reportActionError(it.message) }
    }

    internal val clipboard: Context get() = context
}

/** Where a Bot opens: its main chat. */
internal fun botRoute(hostId: String, bot: BotView): AppRoute =
    AppRoute.BotChat(hostId, bot.id, chatId = bot.defaultChat?.id ?: "main")

@Composable
internal fun rememberHomeActions(app: AppModel, navigate: (AppRoute) -> Unit): HomeActions {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val latest by rememberUpdatedState(navigate)
    return remember(app, scope, context) { HomeActions(app, scope, context) { latest } }
}

/** The menu and the questions of [actions]; put it once in the page that has the rows. */
@Composable
internal fun HomeActionsHost(actions: HomeActions) {
    PopMenu(actions.menu) { actions.menuItems() }
    HomeAskSheets(actions.app, actions.asks)
}
