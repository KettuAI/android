package sh.kettu.android.ui.home

import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.SessionPanelKind
import sh.kettu.android.app.SessionRef
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.ui.bots.BotPanelSection
import sh.kettu.android.ui.bots.BotSettingsTab
import sh.kettu.android.ui.common.PopItem
import sh.kettu.android.ui.common.SessionIdCopyActions
import sh.kettu.android.ui.common.copyResumeCommandToClipboard
import sh.kettu.android.ui.common.copySessionIdToClipboard
import sh.kettu.kit.model.BotWorkVisibility
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.SessionSort
import sh.kettu.kit.model.TaskStatus

// What a long press on a row of Home or of a project opens, in the order the computer's own menus
// have it.

private fun row(
    name: String,
    icon: KettuIcon? = null,
    enabled: Boolean = true,
    danger: Boolean = false,
    value: String? = null,
    on: Boolean = false,
    more: List<PopItem>? = null,
    action: () -> Unit = {},
) = PopItem(name = name, icon = icon, enabled = enabled, danger = danger, value = value, on = on, more = more, action = action)

/** The groups that have rows, with a line between them. */
private fun menu(vararg groups: List<PopItem?>): List<PopItem> = buildList {
    for (group in groups) {
        val rows = group.filterNotNull()
        if (rows.isEmpty()) continue
        if (isNotEmpty()) add(PopItem.line)
        addAll(rows)
    }
}

/** A session's row: Stop while it runs, what marks it, what comes of it, and what puts it away. */
internal fun HomeActions.sessionMenu(node: HomeNode): List<PopItem> {
    val summary = node.session ?: return emptyList()
    val host = node.host
    val live = host.state.value.isLive
    val top = summary.parentId == null
    val botWork = summary.origin == SessionOrigin.BOT_WORK
    val bot = summary.bot?.takeIf { botWork }?.let { bot(it, host) }
    val muted = host.knownNotificationChoices?.let { summary.id in it.muted }
    val copies = SessionIdCopyActions.contextActionsFor(summary)
    return menu(
        listOf(bot?.let { (home, view) -> row(KettuStrings.t("Open Bot chat"), KettuIcon.Bot) { openBot(home, view) } }),
        listOf(
            if (summary.isWorking) row(KettuStrings.t("Stop"), KettuIcon.Stop, live) { stop(host, summary.id) } else null,
        ),
        listOf(
            if (!top || botWork) {
                null
            } else if (summary.isPinned) {
                row(KettuStrings.t("Unpin"), KettuIcon.Unpin, live) { host.togglePinSession(summary.id, false) }
            } else {
                row(KettuStrings.t("Pin"), KettuIcon.Pin, live) { host.togglePinSession(summary.id, true) }
            },
            if (summary.isUnread) {
                row(KettuStrings.t("Mark as read"), KettuIcon.Circle, live) { host.markSessionUnread(summary.id, false) }
            } else {
                row(KettuStrings.t("Mark as unread"), KettuIcon.Inbox, live) { host.markSessionUnread(summary.id, true) }
            },
            if (botWork) {
                null
            } else {
                row(KettuStrings.t("Rename…"), KettuIcon.Edit, live) { asks.renamingSession = host to summary }
            },
            // Not offered until the computer has said what is muted.
            muted?.let {
                row(
                    KettuStrings.t(if (it) "Unmute notifications" else "Mute notifications"),
                    if (it) KettuIcon.Bell else KettuIcon.BellOff,
                    live,
                ) { setMuted(host, summary.id, !it) }
            },
        ),
        listOf(
            row(KettuStrings.t("Fork"), KettuIcon.GitFork, live) { fork(host, summary.id) },
            if (botWork) {
                null
            } else {
                row(KettuStrings.t("New sub-session"), KettuIcon.Subsession, live) {
                    open(AppRoute.NewSubSession(SessionRef(host.id, summary.id)))
                }
            },
        ),
        listOf(
            copies.pullRequestUrl?.takeIf { copies.hasPullRequest }?.let { url ->
                row(KettuStrings.tf("Pull request #%@", copies.pullRequestNumber.toString()), KettuIcon.Pr) { openUrl(url) }
            },
            copies.resumeCommand?.takeIf { copies.hasCopyResumeCommand }?.let { command ->
                row(KettuStrings.t("Copy resume command"), KettuIcon.Terminal) {
                    copyResumeCommandToClipboard(clipboard, app, command)
                }
            },
            copies.sessionId?.takeIf { copies.hasCopySessionId }?.let { id ->
                row(KettuStrings.t("Copy session ID"), KettuIcon.Copy) { copySessionIdToClipboard(clipboard, app, id) }
            },
        ),
        buildList {
            if (top && node.children.isNotEmpty()) {
                add(row(KettuStrings.t("Archive all"), KettuIcon.Archive, live) { archive(host, summary) })
                add(row(KettuStrings.t("Archive only this session"), KettuIcon.Doc, live) { archiveOnly(host, summary) })
            } else if (top) {
                add(row(KettuStrings.t("Archive"), KettuIcon.Archive, live) { archive(host, summary) })
            }
            add(
                row(KettuStrings.t("Delete…"), KettuIcon.Trash, live, danger = true) { asks.deletingSession = host to summary },
            )
        },
    )
}

internal fun HomeActions.taskMenu(node: HomeNode): List<PopItem> {
    val task = node.task ?: return emptyList()
    val host = node.host
    val live = host.state.value.isLive
    return menu(
        listOf(
            if (task.pinnedAt == null) {
                row(KettuStrings.t("Pin"), KettuIcon.Pin, live) { host.togglePinTask(task.id, true) }
            } else {
                row(KettuStrings.t("Unpin"), KettuIcon.Unpin, live) { host.togglePinTask(task.id, false) }
            },
            if (task.unread) {
                row(KettuStrings.t("Mark as read"), KettuIcon.Circle, live) { host.markTaskUnread(task.id, false) }
            } else {
                row(KettuStrings.t("Mark as unread"), KettuIcon.Dot, live) { host.markTaskUnread(task.id, true) }
            },
        ),
        if (task.status == TaskStatus.RUNNING) {
            emptyList()
        } else {
            listOf(
                row(KettuStrings.t("Archive"), KettuIcon.Archive, live) { host.archiveTask(task.id, true) },
                row(KettuStrings.t("Delete…"), KettuIcon.Trash, live, danger = true) { asks.deletingTask = host to task },
            )
        },
    )
}

internal fun homeSessionSortLabel(sort: SessionSort): String = KettuStrings.t(
    when (sort) {
        SessionSort.ACTIVITY -> "Recent"
        SessionSort.CREATED -> "Created"
        SessionSort.NAME -> "Name"
        SessionSort.CUSTOM -> "Custom"
        SessionSort.PIN -> "Pin order"
    },
)

/** A project's row: what opens or starts in it, how it stands on Home, its folder, its end. */
internal fun HomeActions.projectMenu(item: HomeProject): List<PopItem> {
    val host = item.host
    val project = item.project
    val live = host.state.value.isLive
    val there = live && project?.missing != true
    val sort = item.currentSessionSort
    val archived = item.archivedCount
    return menu(
        listOf(
            row(KettuStrings.t("Open project"), KettuIcon.FolderOpen) { openProject(item) },
            row(KettuStrings.t("New session"), KettuIcon.NewSession, there) { newSession(item) },
            row(KettuStrings.t("Mark all as read"), KettuIcon.CheckDouble, item.hasUnread) { markRead(item) },
        ),
        listOf(
            project?.let {
                row(
                    KettuStrings.t(if (item.isPinned) "Unpin project" else "Pin project"),
                    if (item.isPinned) KettuIcon.Unpin else KettuIcon.Pin,
                    live,
                ) { pinProject(item) }
            },
            row(
                KettuStrings.t("Sort by"),
                KettuIcon.Sort,
                live,
                value = homeSessionSortLabel(sort),
                more = listOf(SessionSort.ACTIVITY, SessionSort.CREATED, SessionSort.NAME, SessionSort.CUSTOM).map { choice ->
                    row(homeSessionSortLabel(choice), on = choice == sort) { sortProject(item, choice) }
                },
            ),
            project?.let { row(KettuStrings.t("Edit project…"), KettuIcon.Edit, live) { asks.editingProject = host to it } },
            project?.takeIf { it.isRepository }?.let {
                row(KettuStrings.t("Worktree settings…"), KettuIcon.GitFork, there) {
                    open(AppRoute.ProjectWorktreeSettings(host.id, it.path))
                }
            },
            row(
                if (archived > 0) KettuStrings.tf("Show archived (%lld)", archived) else KettuStrings.t("Show archived"),
                KettuIcon.Archive,
            ) { open(AppRoute.ArchivedSessions(host.id, project?.path, noProject = project == null)) },
        ),
        if (project == null) {
            emptyList()
        } else {
            listOf(
                row(KettuStrings.t("Files"), KettuIcon.Folder) { openPanel(item, SessionPanelKind.Files) },
                row(KettuStrings.t("Changes"), KettuIcon.Branch) { openPanel(item, SessionPanelKind.Changes) },
                item.panelSession?.let {
                    row(KettuStrings.t("Artifacts"), KettuIcon.Artifacts) { openPanel(item, SessionPanelKind.Artifacts) }
                },
                row(KettuStrings.t("Import sessions…"), KettuIcon.Download, there) { asks.importingInto = host to project },
                if (host.state.value.terminalAllowed) {
                    row(KettuStrings.t("Open in terminal"), KettuIcon.Terminal, there) {
                        openPanel(item, SessionPanelKind.Terminal)
                    }
                } else {
                    null
                },
            )
        },
        if (project == null) {
            emptyList()
        } else {
            listOf(
                row(KettuStrings.t("Archive project…"), KettuIcon.Archive, live) { asks.archivingProject = host to project },
                row(KettuStrings.t("Remove project…"), KettuIcon.Trash, live, danger = true) {
                    asks.removingProject = host to project
                },
            )
        },
    )
}

/** A Bot's row: start something, look at it, then what changes it. */
internal fun HomeActions.botMenu(item: HomeBotItem): List<PopItem> {
    val bot = item.bot
    val host = item.host
    val live = host.state.value.isLive
    return menu(
        listOf(
            row(KettuStrings.t("New chat"), KettuIcon.NewSession, live) { newBotChat(item) },
            row(KettuStrings.t("Tasks"), KettuIcon.Plan) { open(AppRoute.BotPanel(host.id, bot.id, BotPanelSection.Tasks)) },
            row(KettuStrings.tf("About %@", bot.name), KettuIcon.Info) {
                open(AppRoute.BotSettings(host.id, bot.id, BotSettingsTab.Brain))
            },
        ),
        listOf(
            row(KettuStrings.t("Move to top"), KettuIcon.Pin) { leadBot(item.key) },
            if (bot.unread) {
                row(KettuStrings.t("Mark as read"), KettuIcon.CheckDouble) { host.markBotSeen(bot.id) }
            } else {
                null
            },
            row(
                KettuStrings.t(if (bot.paused) "Resume" else "Pause"),
                if (bot.paused) KettuIcon.Play else KettuIcon.Pause,
                live,
            ) { host.setBotPaused(bot.id, !bot.paused) },
        ),
    )
}

/** Puts a Bot before all others in the user's own order. */
private fun HomeActions.leadBot(key: String) {
    val state = app.state.value
    val all = HomeBotOrder.ordered(
        state.hosts.flatMap { host -> host.state.value.bots.map { HomeBotItem(host, host.state.value, it) } },
        state.homeBotOrder,
        { it.key },
        { it.bot.createdAt },
    ).map { it.key }
    val first = all.firstOrNull() ?: return
    HomeBotOrder.move(key, first, all, state.homeBotOrder)?.let(app::setHomeBotOrder)
}

/** A Bot's folded row: the Bot, then what is done to all its sessions here. */
internal fun HomeActions.botWorkMenu(work: HomeRow): List<PopItem> {
    val host = work.host
    val live = host.state.value.isLive
    val unread = work.unread
    val finished = work.finished(states())
    // A computer that does not say where a session shows cannot move it either.
    val shown = work.nodes.mapNotNull { it.session }.filter { it.bot?.visibility == BotWorkVisibility.PROJECT }.map { it.id }
    return menu(
        listOf(
            bot(work.botRef, host)?.let { (home, view) ->
                row(KettuStrings.t("Open Bot chat"), KettuIcon.Bot) { openBot(home, view) }
            },
        ),
        listOf(
            row(KettuStrings.t("Mark all as read"), KettuIcon.CheckDouble, unread.isNotEmpty()) { markRead(host, unread) },
            if (finished.isEmpty()) {
                null
            } else {
                row(KettuStrings.tf("Archive %lld finished", finished.size), KettuIcon.Archive, live) { archive(host, finished) }
            },
        ),
        listOf(
            if (shown.isEmpty()) {
                null
            } else {
                row(KettuStrings.t("Move all back to Bot private"), KettuIcon.Lock, live) { keepWithBot(host, shown) }
            },
        ),
    )
}
