package sh.kettu.android.ui.home

import android.content.Context
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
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
import sh.kettu.android.ui.common.collectSliceAsState
import sh.kettu.android.ui.common.rememberKept
import sh.kettu.android.ui.projects.ProjectRpcActions
import sh.kettu.kit.client.setBotWorkVisibility
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.model.BotSessionRef
import sh.kettu.kit.model.BotView
import sh.kettu.kit.model.BotWorkVisibility
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.SessionAttention
import sh.kettu.kit.model.SessionSort
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.TaskSummary

/** A question something is typed into, by what it is about. */
@Serializable
internal data class SavedAsk(val kind: Kind, val hostId: String, val id: String = "") {
    enum class Kind { RenameSession, EditProject, OpenProject }
}

/** What the rows of a list ask the user before they do it, or show in a sheet. */
@Stable
internal class HomeAsks(
    /** What an ended process was asking, until the computer it is about is back. */
    private var waiting: SavedAsk? = null,
) {
    var archivingSession by mutableStateOf<ArchiveSessionAsk?>(null)
    var renamingSession by mutableStateOf<Pair<HostModel, SessionSummary>?>(null)
    var deletingSession by mutableStateOf<Pair<HostModel, SessionSummary>?>(null)
    var deletingTask by mutableStateOf<Pair<HostModel, TaskSummary>?>(null)
    var editingProject by mutableStateOf<Pair<HostModel, Project>?>(null)
    var importingInto by mutableStateOf<Pair<HostModel, Project>?>(null)
    var archivingProject by mutableStateOf<Pair<HostModel, Project>?>(null)
    var removingProject by mutableStateOf<Pair<HostModel, Project>?>(null)

    /** The computer a project is being opened on, while its folders are shown. */
    var openingProjectOn by mutableStateOf<HostModel?>(null)

    fun saved(): SavedAsk? =
        renamingSession?.let { (host, session) -> SavedAsk(SavedAsk.Kind.RenameSession, host.id, session.id) }
            ?: editingProject?.let { (host, project) -> SavedAsk(SavedAsk.Kind.EditProject, host.id, project.path) }
            ?: openingProjectOn?.let { SavedAsk(SavedAsk.Kind.OpenProject, it.id) }
            ?: waiting

    /** Asks again what an ended process was asking, once [hosts] have what it is about. */
    suspend fun resume(hosts: List<HostModel>) {
        val ask = waiting ?: return
        val host = hosts.firstOrNull { it.id == ask.hostId } ?: return
        val state = host.state
        when (ask.kind) {
            SavedAsk.Kind.RenameSession -> {
                val session = state.mapNotNull { host.sessionSummary(ask.id) }.first()
                if (saved() == ask) renamingSession = host to session
            }
            SavedAsk.Kind.EditProject -> {
                val project = state.mapNotNull { now -> now.projects.firstOrNull { it.path == ask.id } }.first()
                if (saved() == ask) editingProject = host to project
            }
            SavedAsk.Kind.OpenProject -> openingProjectOn = host
        }
        waiting = null
    }
}

/** The one menu the rows share, and which of them it is open at. */
@Stable
internal class HomeRowMenu {
    val anchor = PopAnchor()
    var row: String? = null
}

/** What the rows of Home and of a project do, and the one menu they open at the row held. */
@Stable
internal class HomeActions(
    val app: AppModel,
    private val scope: CoroutineScope,
    private val context: Context,
    val asks: HomeAsks,
    private val rowMenu: HomeRowMenu,
    private val navigate: () -> (AppRoute) -> Unit,
) {
    val menu: PopAnchor get() = rowMenu.anchor
    var menuItems by mutableStateOf<@Composable () -> List<PopItem>>({ emptyList() })
        private set

    /** The row whose buttons a swipe has shown. */
    var swiped by mutableStateOf<String?>(null)

    /** Opens the menu at [row], which is called [key]. */
    fun showMenu(key: String, row: PopAnchor, items: @Composable () -> List<PopItem>) {
        swiped = null
        menuItems = items
        rowMenu.row = key
        menu.showHeld(row)
    }

    /** Keeps the menu open that was open at the row called [key] before this layout drew it as [row]. */
    fun keepMenu(key: String, row: PopAnchor, items: @Composable () -> List<PopItem>) {
        if (!menu.open || rowMenu.row != key) return
        menuItems = items
        menu.moveTo(row)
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
        host.setSessionMuted(id, muted)
            .onSuccess { app.showToast(KettuStrings.t(if (muted) "Notifications muted" else "Notifications unmuted")) }
            .onFailure { host.reportActionError(it) }
    }

    fun fork(host: HostModel, id: String) = launch {
        runCatching { host.client.fork(id) }
            .onSuccess {
                host.refreshAll()
                openSession(host, it.id)
            }
            .onFailure { host.reportActionError(it) }
    }

    fun openUrl(url: String) {
        runCatching { CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url)) }
    }

    /** Archives the session with what hangs under it, asking first while a sub-session still runs. */
    fun archive(host: HostModel, summary: SessionSummary) =
        handleArchiveSessionRequest(app, host, summary) { asks.archivingSession = it }

    fun archiveOnly(host: HostModel, summary: SessionSummary) =
        app.archive(host, summary, subSessions = false)

    /** Archives several sessions of a computer at once, with one Undo for all. */
    fun archive(host: HostModel, summaries: List<SessionSummary>) = app.archive(summaries.map { host to it })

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
        failure?.let { host.reportActionError(it) }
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
        block().onFailure { host.reportActionError(it) }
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
    val asks = rememberKept(
        name = "asks",
        save = { asks: HomeAsks -> asks.saved()?.let { KettuJson.encodeToJsonElement(it) } },
        restore = { HomeAsks(KettuJson.decodeFromJsonElement<SavedAsk>(it)) },
    ) { HomeAsks() }
    val hosts by app.state.collectSliceAsState { it.hosts }
    LaunchedEffect(asks, hosts) { asks.resume(hosts) }
    val menu = rememberKept("row-menu") { HomeRowMenu() }
    return remember(app, scope, context, asks, menu) { HomeActions(app, scope, context, asks, menu) { latest } }
}

/** The menu and the questions of [actions]; put it once in the page that has the rows. */
@Composable
internal fun HomeActionsHost(actions: HomeActions) {
    PopMenu(actions.menu) { actions.menuItems() }
    HomeAskSheets(actions.app, actions.asks)
}
