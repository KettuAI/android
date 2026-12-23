package sh.kettu.android.ui.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.AgentMark
import sh.kettu.android.theme.HostSystemIcon
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.LocalIconsGrow
import sh.kettu.android.theme.Palette
import sh.kettu.android.theme.tabular
import sh.kettu.android.ui.bots.BotAvatarView
import sh.kettu.android.ui.common.DustKey
import sh.kettu.android.ui.common.DustPart
import sh.kettu.android.ui.common.HomeSize
import sh.kettu.android.ui.common.ActionButton
import sh.kettu.android.ui.common.ActionKind
import sh.kettu.android.ui.common.ActionSize
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.common.Motion
import sh.kettu.android.ui.common.PopAnchor
import sh.kettu.android.ui.common.liftedForMenu
import sh.kettu.android.ui.common.PopButton
import sh.kettu.android.ui.common.PopItem
import sh.kettu.android.ui.common.ProjectIconMark
import sh.kettu.android.ui.common.SwipeRevealRow
import sh.kettu.android.ui.common.SwipeRowAction
import sh.kettu.android.ui.common.WorkflowSegmentedRing
import sh.kettu.android.ui.common.dustAnchor
import sh.kettu.android.ui.common.popAnchor
import sh.kettu.android.ui.common.rememberKettuHaptics
import sh.kettu.android.ui.main.ComputerDot
import sh.kettu.android.ui.swarm.SwarmSidebarMemberRows
import sh.kettu.android.ui.swarm.SwarmUiCoordinator
import sh.kettu.kit.model.BotAvatar
import sh.kettu.kit.model.BotChat
import sh.kettu.kit.model.BotChatKind
import sh.kettu.kit.model.BotSessionRef
import sh.kettu.kit.model.BotStatus
import sh.kettu.kit.model.SessionAttention
import sh.kettu.kit.model.SessionOrigin
import sh.kettu.kit.model.TaskStatus
import sh.kettu.kit.model.deriveSwarmSidebarMembers

/** Every paired computer as it is now, for the rows that name a Bot living on another one. */
internal val LocalHomeStates = compositionLocalOf<Map<String, HostUiState>> { emptyMap() }

/** How a row is held and moved among the others of its group. */
@Immutable
internal class HomeDrag(
    val state: VerticalDragReorderState,
    val key: String,
    val group: String,
    val keys: List<String>,
    val enabled: Boolean,
    val commit: (from: Int, to: Int, before: List<String>, after: List<String>) -> Unit,
)

/** A row that is tapped, or held for its menu, and moved when [drag] lets it. */
@Composable
private fun Modifier.homeHeld(
    actions: HomeActions,
    press: MutableInteractionSource,
    hint: String? = null,
    /** The row's name among those of the page, by which its menu finds it again in another layout. */
    key: String = "",
    menu: (() -> List<PopItem>)? = null,
    drag: HomeDrag? = null,
    /** Given by a row with more over it than this holds, which then carries [liftedForMenu] itself. */
    row: PopAnchor? = null,
    onTap: () -> Unit,
): Modifier {
    val haptics = rememberKettuHaptics()
    val spot = row ?: remember { PopAnchor() }
    val tap = { if (actions.swiped != null) actions.swiped = null else onTap() }
    val hold = { if (menu != null) actions.showMenu(key, spot) { menu() } }
    if (menu != null) LaunchedEffect(actions, key) { actions.keepMenu(key, spot) { menu() } }
    val anchored = popAnchor(spot).then(if (row == null && menu != null) Modifier.liftedForMenu(spot) else Modifier)
    if (drag == null) {
        return anchored.combinedClickable(
            interactionSource = press,
            indication = null,
            role = Role.Button,
            onClickLabel = hint,
            onLongClickLabel = if (menu != null) KettuStrings.t("Show menu") else null,
            onLongClick = if (menu != null) {
                {
                    haptics.longPress()
                    hold()
                }
            } else {
                null
            },
            onClick = tap,
        )
    }
    return anchored
        .inPlaceHoldDragProject(
            itemKey = drag.key,
            groupKey = drag.group,
            groupItemKeys = drag.keys,
            dragEnabled = drag.enabled,
            reorderState = drag.state,
            onTap = tap,
            onLongPressMenu = hold,
            onMenuCancel = actions.menu::close,
            press = press,
            onCommit = drag.commit,
            onAccessibilityStep = { step ->
                val from = drag.keys.indexOf(drag.key)
                val to = from + step
                if (from >= 0 && to in drag.keys.indices) {
                    drag.commit(from, to, drag.keys, drag.keys.toMutableList().apply { add(to, removeAt(from)) })
                }
            },
        )
        .semantics(mergeDescendants = true) {
            role = Role.Button
            onClick(hint) {
                tap()
                true
            }
            onLongClick(KettuStrings.t("Show menu")) {
                hold()
                true
            }
        }
}

@Composable
private fun foldHint(open: Boolean): String = KettuStrings.t(if (open) "Collapse" else "Expand")

@Composable
private fun chevronTurn(open: Boolean): Float {
    val turn by animateFloatAsState(if (open) 90f else 0f, Motion.snappy(0.22f), label = "chevron")
    return turn
}

@Composable
private fun HomeSwipe(
    actions: HomeActions,
    key: String,
    leading: List<SwipeRowAction>,
    trailing: List<SwipeRowAction>,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) = SwipeRevealRow(
    itemKey = key,
    openedKey = actions.swiped,
    onOpenedKeyChange = { actions.swiped = it },
    leadingActions = leading,
    trailingActions = trailing,
    contentBackground = Palette.colors.app,
    idleBackground = androidx.compose.ui.graphics.Color.Transparent,
    fullSwipe = true,
    modifier = modifier,
) { _, _ -> content() }

@Composable
private fun readAction(run: () -> Unit) =
    SwipeRowAction(KettuIcon.CheckDouble, KettuStrings.t("Mark as read"), Palette.colors.control, onClick = run)

// MARK: Bots

/** A Bot on Home. A tap opens its main chat; its chats, when it has several, open under it. */
@Composable
internal fun HomeBotRow(
    actions: HomeActions,
    item: HomeBotItem,
    nowMs: Long,
    /** In the flat list, the computer it lives on. */
    place: String?,
    open: Boolean,
    selected: Boolean,
    drag: HomeDrag,
    onToggleChats: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    val bot = item.bot
    val line = item.line
    val chats = item.openChats.size
    val away = item.hostState.isAway
    val press = remember { MutableInteractionSource() }
    val word = when (line.state) {
        HomeBotLine.State.Waits -> KettuStrings.t("Needs you")
        HomeBotLine.State.Runs -> KettuStrings.t("Working")
        HomeBotLine.State.Done -> KettuStrings.t("Done")
        HomeBotLine.State.Paused -> KettuStrings.t("Paused")
        HomeBotLine.State.Quiet -> null
    }
    HomeSwipe(
        actions,
        key = "bot:${item.key}",
        leading = if (bot.unread) listOf(readAction { item.host.markBotSeen(bot.id) }) else emptyList(),
        trailing = emptyList(),
        modifier = modifier,
    ) {
        val spot = remember { PopAnchor() }
        // Where the middle of the words that count the chats lies, for the button over them.
        val chatsMiddle = remember { mutableIntStateOf(-1) }
        var row by remember { mutableStateOf<LayoutCoordinates?>(null) }
        Box(Modifier.liftedForMenu(spot).onPlaced { row = it }) {
            HomeRowFrame(
                Modifier.homeHeld(actions, press, key = "bot:${item.key}", menu = { actions.botMenu(item) }, drag = drag, row = spot) {
                    actions.openBot(item.host.id, bot)
                },
                height = HomeSize.Bot,
                dim = away,
                selected = selected,
                press = press,
                spacing = 12.dp,
            ) {
                BotAvatarView(
                    avatar = bot.avatar,
                    name = bot.name,
                    size = HomeSize.Face,
                    botId = bot.id,
                    host = item.host,
                    status = when (line.state) {
                        HomeBotLine.State.Waits -> BotStatus.NEEDS_YOU
                        HomeBotLine.State.Runs -> BotStatus.RUNNING
                        HomeBotLine.State.Paused -> BotStatus.PAUSED
                        HomeBotLine.State.Done, HomeBotLine.State.Quiet -> BotStatus.IDLE
                    },
                    unread = bot.unread,
                    offline = away,
                    isPrivate = bot.isPrivate,
                )
                Column(Modifier.weight(1f).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LineText(
                                bot.name,
                                listText(17f, FontWeight.SemiBold),
                                colors.ink,
                                Modifier.weight(1f, fill = false),
                            )
                            AgentMark(bot.agentId, size = 15.dp)
                            if (place != null) LineText(place, KettuType.facts, colors.faint, Modifier.widthIn(max = PlaceMaxWidth))
                        }
                        HomeRowEndView(
                            when (line.state) {
                                HomeBotLine.State.Waits -> HomeRowEnd.Waits
                                HomeBotLine.State.Runs -> HomeRowEnd.Runs(item.hostState.isLive, null)
                                HomeBotLine.State.Done -> HomeRowEnd.Unread
                                else -> HomeRowEnd.time(line.at ?: 0.0, nowMs)
                            },
                        )
                    }
                    if (word != null || line.text.isNotEmpty() || chats > 1) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            if (word != null) {
                                Text(
                                    word,
                                    Modifier.alignByBaseline(),
                                    style = listText(15f, FontWeight.SemiBold),
                                    color = if (line.state == HomeBotLine.State.Waits) colors.att else colors.ink,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            LineText(line.text.lineSequence().first(), listText(15f), colors.ink2, Modifier.weight(1f).alignByBaseline())
                            // The same words again, unseen, keep the room the button over them takes.
                            if (chats > 1) {
                                ChatsLabel(
                                    chats,
                                    0f,
                                    Modifier.alignByBaseline().clearAndSetSemantics { }.onPlaced { label ->
                                        row?.takeIf { it.isAttached }?.let {
                                            chatsMiddle.intValue =
                                                (it.localPositionOf(label, Offset.Zero).y + label.size.height / 2f).roundToInt()
                                        }
                                    },
                                    shown = false,
                                )
                            }
                        }
                    }
                }
            }
            if (chats > 1) ChatsButton(chats, open, away, chatsMiddle, onToggleChats)
        }
    }
}

@Composable
private fun BoxScope.ChatsButton(count: Int, open: Boolean, away: Boolean, middle: IntState, onToggle: () -> Unit) {
    Box(
        Modifier
            .align(Alignment.TopEnd)
            .layout { measurable, constraints ->
                val button = measurable.measure(constraints)
                // Not laid out taller than the row, whose height is the text's to decide.
                layout(button.width, 0) { button.place(0, middle.intValue - button.height / 2) }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClickLabel = foldHint(open),
                onClick = onToggle,
            )
            .dimmed(away)
            .heightIn(min = 46.dp)
            .padding(start = 12.dp, end = HomeSize.Edge),
        contentAlignment = Alignment.CenterEnd,
    ) {
        ChatsLabel(count, chevronTurn(open))
    }
}

@Composable
private fun ChatsLabel(count: Int, turn: Float, modifier: Modifier = Modifier, shown: Boolean = true) {
    val tint = if (shown) Palette.colors.ink3 else androidx.compose.ui.graphics.Color.Transparent
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(1.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            KettuStrings.tf("%lld chats", count),
            style = listText(15f).tabular,
            color = tint,
            maxLines = 1,
            softWrap = false,
        )
        Box(Modifier.width(16.dp), Alignment.Center) { TurnedIcon(KettuIcon.ChevronRight, 12.dp, turn, tint) }
    }
}

/** One of a Bot's chats, under it. */
@Composable
internal fun HomeBotChatRow(
    actions: HomeActions,
    item: HomeBotItem,
    chat: BotChat,
    main: Boolean,
    selected: Boolean,
    nowMs: Long,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    val summary = chat.sessionId?.let { item.hostState.session(it) }
    val press = remember { MutableInteractionSource() }
    val title = when {
        main -> KettuStrings.t("Main chat")
        chat.title.isNotEmpty() -> chat.title
        else -> summary?.title?.takeIf { it.isNotBlank() } ?: KettuStrings.t("New chat")
    }
    HomeRowFrame(
        modifier.homeHeld(actions, press) {
            if (main) {
                actions.openBot(item.host.id, item.bot)
            } else {
                actions.open(AppRoute.BotChat(item.host.id, item.bot.id, chatId = chat.id))
            }
        },
        leading = HomeSize.Chat,
        dim = item.hostState.isAway,
        selected = selected,
        press = press,
        spacing = 9.dp,
    ) {
        Box(Modifier.width(20.dp), Alignment.Center) {
            KettuIconView(if (main) KettuIcon.Home else chat.icon, size = 17.dp, tint = colors.ink2)
        }
        LineText(title, listText(16f), colors.ink, Modifier.weight(1f))
        HomeRowEndView(
            when {
                summary?.isWaitingUser == true -> HomeRowEnd.Waits
                summary?.isWorking == true -> HomeRowEnd.Runs(item.hostState.isLive, null)
                summary?.attention == SessionAttention.UNREAD -> HomeRowEnd.Unread
                else -> HomeRowEnd.time(summary?.updatedAt ?: chat.updatedAt, nowMs)
            },
        )
    }
}

/** The channel a chat comes from, or a chat. */
internal val BotChat.icon: KettuIcon
    get() {
        val key = channel?.channelKey?.lowercase().orEmpty()
        return when {
            kind != BotChatKind.CHANNEL || key.isEmpty() -> KettuIcon.Chat
            "telegram" in key -> KettuIcon.Telegram
            "discord" in key -> KettuIcon.Discord
            "slack" in key -> KettuIcon.Slack
            "wechat" in key || "weixin" in key -> KettuIcon.Wechat
            else -> KettuIcon.Message
        }
    }

// MARK: Projects and what is in them

@Composable
internal fun HomeProjectMark(item: HomeProject) {
    Box(Modifier.size(HomeSize.Mark), Alignment.Center) {
        if (item.project != null) {
            CompositionLocalProvider(LocalIconsGrow provides false) {
                ProjectIconMark(icon = item.project.icon, size = 23.dp, isRepository = item.project.isRepository)
            }
        } else {
            KettuIconView(KettuIcon.Folder, size = 20.dp, tint = Palette.colors.ink2)
        }
    }
}

/**
 * A project on Home: its folder, its name, what goes on in it while it is folded, and the chevron.
 * A tap unfolds its sessions; one without any opens its page.
 */
@Composable
internal fun HomeProjectRow(
    actions: HomeActions,
    item: HomeProject,
    nowMs: Long,
    open: Boolean,
    place: String?,
    drag: HomeDrag,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    val press = remember { MutableInteractionSource() }
    val empty = item.nodes.isEmpty()
    HomeSwipe(
        actions,
        key = "project:${item.id}",
        leading = if (item.hasUnread) listOf(readAction { actions.markRead(item) }) else emptyList(),
        trailing = emptyList(),
        modifier = modifier,
    ) {
        HomeRowFrame(
            Modifier.homeHeld(
                actions,
                press,
                hint = if (empty) null else foldHint(open),
                key = "project:${item.id}",
                menu = { actions.projectMenu(item) },
                drag = drag,
            ) { if (empty) actions.openProject(item) else onToggle() },
            dim = item.hostState.isAway,
            press = press,
        ) {
            HomeProjectMark(item)
            Row(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LineText(item.displayName, listText(17f), colors.ink, Modifier.weight(1f, fill = false))
                if (item.isPinned) {
                    KettuIconView(
                        KettuIcon.Pin,
                        size = 12.dp,
                        tint = colors.faint,
                        contentDescription = KettuStrings.t("Pinned"),
                    )
                }
                if (place != null) LineText(place, listText(15f), colors.faint, Modifier.widthIn(max = PlaceMaxWidth))
            }
            if (!open) {
                HomeRowEndView(
                    when {
                        item.waitingCount > 0 -> HomeRowEnd.Waits
                        item.runningCount > 0 -> HomeRowEnd.Runs(item.hostState.isLive, null)
                        item.hasUnread -> HomeRowEnd.Unread
                        empty -> HomeRowEnd.None
                        else -> HomeRowEnd.time(item.updatedAt, nowMs)
                    },
                )
            }
            HomeChevron(chevronTurn(open))
        }
    }
}

/** What a session's or a task's row stands under. */
internal enum class HomeNodePlace(val leading: Dp) {
    /** Nothing, such as in Pinned, so it starts where a project does. */
    Top(HomeSize.Edge),
    Project(HomeSize.Session),

    /** The row of the Bot whose work session it is. */
    UnderBot(HomeSize.Work),
}

/** A session or a workflow task on Home, one line: its mark, its title and where it stands. */
@Composable
internal fun HomeNodeRow(
    actions: HomeActions,
    node: HomeNode,
    nowMs: Long,
    place: HomeNodePlace,
    modifier: Modifier = Modifier,
    /** In a list of several computers' rows, the one it is on. */
    computer: String? = null,
    selected: Boolean = false,
) {
    val colors = Palette.colors
    val host = node.host
    val session = node.session
    val task = node.task
    val press = remember { MutableInteractionSource() }
    val key = when {
        session != null -> DustKey.session(host.id, session.id)
        else -> DustKey.task(host.id, task?.id.orEmpty())
    }
    val leading = buildList {
        val botWork = session?.origin == SessionOrigin.BOT_WORK
        if (session == null || (session.parentId == null && !botWork)) {
            val pinned = if (session != null) session.isPinned else task?.pinnedAt != null
            add(
                SwipeRowAction(
                    if (pinned) KettuIcon.Unpin else KettuIcon.Pin,
                    KettuStrings.t(if (pinned) "Unpin" else "Pin"),
                    colors.usageOrange,
                ) { if (session != null) host.togglePinSession(session.id, !pinned) else task?.let { host.togglePinTask(it.id, !pinned) } },
            )
        }
        val unread = if (session != null) session.isUnread else task?.unread == true
        add(
            SwipeRowAction(
                if (unread) KettuIcon.Circle else KettuIcon.Inbox,
                KettuStrings.t(if (unread) "Mark as read" else "Mark as unread"),
                colors.control,
            ) { if (session != null) host.markSessionUnread(session.id, !unread) else task?.let { host.markTaskUnread(it.id, !unread) } },
        )
    }
    val trailing = buildList {
        if (task != null && task.status == TaskStatus.RUNNING) return@buildList
        // The computer archives only top-level sessions; a sub-session goes with its parent.
        if (session == null || session.parentId == null) {
            add(
                SwipeRowAction(KettuIcon.Archive, KettuStrings.t("Archive"), colors.violet) {
                    if (session != null) actions.archive(host, session) else task?.let { host.archiveTask(it.id, true) }
                },
            )
        }
        add(
            SwipeRowAction(KettuIcon.Trash, KettuStrings.t("Delete"), colors.dangerStrong) {
                if (session != null) {
                    actions.asks.deletingSession = host to session
                } else if (task != null) {
                    actions.asks.deletingTask = host to task
                }
            },
        )
    }
    Column(modifier) {
        HomeSwipe(
            actions,
            key = "node:${node.stableListKey}",
            leading = leading,
            trailing = trailing,
            modifier = Modifier.dustAnchor(key = key, part = DustPart.Primary, background = colors.app),
        ) {
            HomeRowFrame(
                Modifier.homeHeld(
                    actions,
                    press,
                    key = "node:${node.stableListKey}",
                    menu = { if (session != null) actions.sessionMenu(node) else actions.taskMenu(node) },
                ) { if (session != null) actions.openSession(host, session.id) else task?.let { actions.openTask(host, it.id) } },
                leading = place.leading,
                dim = node.hostState.isAway,
                selected = selected,
                press = press,
                spacing = if (place == HomeNodePlace.Top) 10.dp else 9.dp,
            ) { HomeNodeLabel(node, nowMs, place, computer) }
        }
        if (session != null) SwarmMembers(actions, node, place)
    }
}

@Composable
private fun SwarmMembers(actions: HomeActions, node: HomeNode, place: HomeNodePlace) {
    val session = node.session ?: return
    val snapshot = SwarmUiCoordinator.cachedSnapshot(node.host.id, session.id)
    val members = remember(session, snapshot, node.subagents) {
        deriveSwarmSidebarMembers(session.swarm != null || snapshot != null, snapshot, node.subagents)
    }
    if (members.isEmpty()) return
    SwarmSidebarMemberRows(
        members = members,
        indentStart = place.leading + 27.dp,
        onSelectMember = { member ->
            val own = member.sessionId
            if (own == null) SwarmUiCoordinator.setFocus(snapshot?.id ?: session.id, member.name)
            actions.openSession(node.host, own ?: session.id)
        },
    )
}

/** What a session's or a task's row says. */
@Composable
internal fun androidx.compose.foundation.layout.RowScope.HomeNodeLabel(
    node: HomeNode,
    nowMs: Long,
    place: HomeNodePlace = HomeNodePlace.Project,
    computer: String? = null,
) {
    val colors = Palette.colors
    val session = node.session
    val top = place == HomeNodePlace.Top
    Box(Modifier.width(if (top) HomeSize.Mark else 18.dp), Alignment.Center) {
        val ref = session?.bot
        when {
            node.task != null -> WorkflowSegmentedRing(node.task.toSegmentStates(), size = 17.dp, strokeWidth = 2.2.dp)
            session == null -> Unit
            // A Bot's work session that stands alone says whose it is; under the Bot's row, its agent.
            session.origin == SessionOrigin.BOT_WORK && ref != null && place != HomeNodePlace.UnderBot -> {
                val from = KettuStrings.tf("From %@", ref.botName ?: KettuStrings.t("a Bot"))
                Box(Modifier.clearAndSetSemantics { contentDescription = from }) { BotWorkMark(ref, node.host) }
            }
            else -> AgentMark(session.agentId, size = if (top) 18.dp else 17.dp)
        }
    }
    Row(
        Modifier.weight(1f),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineText(node.title, listText(16f), colors.ink, Modifier.weight(1f, fill = false))
        if (computer != null) LineText(computer, listText(15f), colors.faint, Modifier.widthIn(max = PlaceMaxWidth))
        if (session != null && session.id in node.host.cachedNotificationChoices.muted) {
            KettuIconView(
                KettuIcon.BellOff,
                size = 13.dp,
                tint = colors.faint,
                contentDescription = KettuStrings.t("Notifications muted"),
            )
        }
    }
    HomeRowEndView(HomeRowEnd.of(node, nowMs))
}

/** A Bot's avatar where a session's agent has its mark, or the Bot symbol while its computer is not paired. */
@Composable
internal fun BotWorkMark(ref: BotSessionRef, host: HostModel, size: Dp = 20.dp) {
    val states = LocalHomeStates.current
    val found = resolveBot(ref, host.id, states)
    if (found == null) {
        KettuIconView(KettuIcon.Bot, size = size * 0.85f, tint = Palette.colors.ink3)
        return
    }
    val (home, bot) = found
    BotAvatarView(bot.avatar, bot.name, size, botId = bot.id, host = if (home == host.id) host else LocalHomeHosts.current[home])
}

internal val LocalHomeHosts = compositionLocalOf<Map<String, HostModel>> { emptyMap() }

/**
 * A Bot's work sessions in a project as one row: the Bot, how many there are and, while it is
 * folded, the state that matters most. A tap shows them under it.
 */
@Composable
internal fun HomeBotWorkRow(
    actions: HomeActions,
    work: HomeRow,
    open: Boolean,
    selected: Boolean,
    nowMs: Long,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    leading: Dp = HomeSize.Session,
) {
    val colors = Palette.colors
    val ref = work.botRef ?: return
    val press = remember { MutableInteractionSource() }
    val unread = work.unread
    val name = resolveBot(ref, work.host.id, LocalHomeStates.current)?.second?.name ?: ref.botName ?: KettuStrings.t("Bot")
    HomeSwipe(
        actions,
        key = "work:${work.id}",
        leading = if (unread.isEmpty()) emptyList() else listOf(readAction { actions.markRead(work.host, unread) }),
        trailing = emptyList(),
        modifier = modifier,
    ) {
        HomeRowFrame(
            Modifier.homeHeld(
                actions,
                press,
                hint = foldHint(open),
                key = "work:${work.id}",
                menu = { actions.botWorkMenu(work) },
                onTap = onToggle,
            ),
            leading = leading,
            dim = work.hostState.isAway,
            selected = selected,
            press = press,
            spacing = 9.dp,
        ) {
            Box(Modifier.width(18.dp), Alignment.Center) { BotWorkMark(ref, work.host) }
            Row(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LineText(name, listText(16f), colors.ink, Modifier.weight(1f, fill = false))
                val said = KettuStrings.tf("%lld sessions", work.nodes.size)
                Text(
                    work.nodes.size.toString(),
                    Modifier.clearAndSetSemantics { contentDescription = said },
                    style = listText(15f).tabular,
                    color = colors.ink3,
                )
            }
            if (!open) HomeRowEndView(work.end(nowMs))
            HomeChevron(chevronTurn(open))
        }
    }
}

/** The way to the sessions a long project leaves out here. */
@Composable
internal fun HomeMoreRow(actions: HomeActions, count: Int, dim: Boolean, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val colors = Palette.colors
    val press = remember { MutableInteractionSource() }
    HomeRowFrame(
        modifier.homeHeld(actions, press, onTap = onOpen),
        leading = HomeSize.Session,
        dim = dim,
        press = press,
        spacing = 9.dp,
    ) {
        Box(Modifier.width(18.dp), Alignment.Center) { KettuIconView(KettuIcon.More, size = 17.dp, tint = colors.ink3) }
        LineText(KettuStrings.tf("All %lld", count), listText(16f).tabular, colors.ink3, Modifier.weight(1f))
        HomeChevron(0f)
    }
}

// MARK: Headings

/** The heading of the pinned sessions. */
@Composable
internal fun HomePinnedHeader() {
    HomeRowFrame(Modifier.semantics { heading() }) {
        Box(Modifier.width(HomeSize.Mark), Alignment.Center) {
            KettuIconView(KettuIcon.Pin, size = 18.dp, tint = Palette.colors.ink)
        }
        LineText(KettuStrings.t("Pinned"), listText(16f, FontWeight.SemiBold), Palette.colors.ink, Modifier.weight(1f))
    }
}

/** A plus at a heading's end, which adds on the one computer there is or asks on which. */
@Composable
internal fun HomePartHeader(title: String, hosts: List<Pair<HostModel, HostUiState>>, label: String, onAdd: (HostModel) -> Unit) {
    HomePartTitle(title) {
        when (hosts.size) {
            0 -> Unit
            1 -> PlusButton(label) { onAdd(hosts.first().first) }
            else -> PopButton(
                items = {
                    hosts.map { (host, state) ->
                        PopItem(
                            name = state.name,
                            art = { HostSystemIcon(state.platform, size = 16.dp, tint = Palette.colors.ink) },
                        ) { onAdd(host) }
                    }
                },
                label = label,
                kept = "add:$title",
                modifier = PlusRoom.size(44.dp, 36.dp),
            ) { Plus() }
        }
    }
}

/** A plus takes 44 to tap and still ends where the rows' marks end. */
/** What a computer's name may take of a row, so the row's own name keeps the rest. */
private val PlaceMaxWidth = 180.dp

private val PlusRoom = Modifier.offset(x = 13.dp)

/** The same after a heading's words, which it follows without the gap between a row's parts. */
private val HeaderPlusRoom = Modifier
    .layout { measurable, constraints ->
        val plus = measurable.measure(constraints)
        val gap = 10.dp.roundToPx()
        layout(plus.width - gap - 13.dp.roundToPx(), plus.height) { plus.place(-gap, 0) }
    }
    .size(44.dp)

@Composable
private fun PlusButton(label: String, onClick: () -> Unit) {
    Box(
        PlusRoom
            .size(44.dp, 36.dp)
            .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        Alignment.Center,
    ) { Plus() }
}

@Composable
private fun Plus() = KettuIconView(KettuIcon.Plus, size = 17.dp, tint = Palette.colors.ink3)

/**
 * A computer's heading: its name, how it is connected, and what is added on it. Folded, it counts
 * what waits and runs there instead.
 */
@Composable
internal fun HomeComputerHeader(
    actions: HomeActions,
    host: HostModel,
    state: HostUiState,
    connection: String,
    folded: Boolean,
    first: Boolean,
    waiting: Int,
    running: Int,
    onToggle: () -> Unit,
) {
    val colors = Palette.colors
    val press = remember { MutableInteractionSource() }
    val only = {
        listOf(
            PopItem(name = KettuStrings.tf("Show only %@", state.name), icon = KettuIcon.Filter) { actions.app.pickComputer(host.id) },
            PopItem(name = KettuStrings.tf("Open %@", state.name), icon = KettuIcon.Laptop) { actions.open(AppRoute.Host(host.id)) },
        )
    }
    HomeRowFrame(
        Modifier
            .then(
                if (first) {
                    Modifier
                } else {
                    Modifier.padding(top = 6.dp).drawBehind {
                        val edge = HomeSize.Edge.toPx()
                        drawLine(colors.line, Offset(edge, 0f), Offset(size.width - edge, 0f), 0.5.dp.toPx())
                    }
                },
            )
            .homeHeld(actions, press, hint = foldHint(!folded), key = "computer:${host.id}", menu = only, onTap = onToggle)
            .semantics { heading() },
    ) {
        val ink = if (state.isAway) colors.ink3 else colors.ink
        Box(Modifier.width(HomeSize.Mark), Alignment.Center) { HostSystemIcon(state.platform, size = 18.dp, tint = ink) }
        LineText(state.name, listText(16f, FontWeight.SemiBold), ink, Modifier.weight(1f))
        if (folded) {
            Box(Modifier.padding(end = 6.dp)) { HomeCounts(waiting, running, state.isLive) }
            HomeChevron(0f)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                val busy = state.effectiveLinkVisual().let { it == HostLinkVisual.Connecting || it == HostLinkVisual.Reconnecting }
                if (busy && !state.needsKettuUpdate) {
                    CircularProgressIndicator(Modifier.size(13.dp), color = colors.ink3, strokeWidth = 1.5.dp)
                } else if (!state.isAway || state.needsKettuUpdate) {
                    ComputerDot(state, size = 6.dp)
                }
                Text(
                    connection,
                    style = listText(15f),
                    color = if (state.needsKettuUpdate) colors.warning else colors.ink3,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (state.isLive) {
                PopButton(
                    kept = "add:${host.id}",
                    items = {
                        listOf(
                            PopItem.head(KettuStrings.tf("On %@", state.name)),
                            PopItem(name = KettuStrings.t("New Bot…"), icon = KettuIcon.Bot) {
                                actions.open(AppRoute.NewBot(hostId = host.id))
                            },
                            PopItem(name = KettuStrings.t("Open project…"), icon = KettuIcon.FolderAdd) {
                                actions.asks.openingProjectOn = host
                            },
                        )
                    },
                    label = KettuStrings.tf("Add to %@", state.name),
                    modifier = HeaderPlusRoom,
                ) { Plus() }
            }
        }
    }
}

// MARK: Nothing there yet

/** Where the first Bot of a computer is made. */
@Composable
internal fun HomeFirstBotRow(actions: HomeActions, host: HostModel) {
    val colors = Palette.colors
    val press = remember { MutableInteractionSource() }
    HomeRowFrame(
        Modifier.homeHeld(actions, press) { actions.open(AppRoute.NewBot(hostId = host.id)) },
        height = HomeSize.Bot,
        press = press,
        spacing = 12.dp,
    ) {
        BotAvatarView(BotAvatar.Preset(), "", HomeSize.Face)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            LineText(KettuStrings.t("Create your first Bot"), listText(17f, FontWeight.SemiBold), colors.ink)
            LineText(KettuStrings.t("A role and a memory of its own"), listText(15f), colors.ink2)
        }
        KettuIconView(KettuIcon.Plus, size = 17.dp, tint = colors.control)
    }
}

/** Where the first project of a computer is opened. */
@Composable
internal fun HomeFirstProjectRow(actions: HomeActions, host: HostModel) {
    val colors = Palette.colors
    val press = remember { MutableInteractionSource() }
    HomeRowFrame(Modifier.homeHeld(actions, press) { actions.asks.openingProjectOn = host }, press = press) {
        Box(Modifier.width(HomeSize.Mark), Alignment.Center) {
            KettuIconView(KettuIcon.FolderAdd, size = 20.dp, tint = colors.ink2)
        }
        LineText(KettuStrings.t("Open a project on this computer"), listText(17f), colors.ink, Modifier.weight(1f))
        KettuIconView(KettuIcon.Plus, size = 17.dp, tint = colors.control)
    }
}

/** Home before any computer is paired: the one thing to do. */
@Composable
internal fun HomeNoComputer(onScan: () -> Unit, onOther: () -> Unit) {
    val colors = Palette.colors
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Column(
            Modifier.widthIn(max = 480.dp).verticalScroll(rememberScrollState()).padding(horizontal = 44.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HomeFox()
            Text(
                KettuStrings.t("Connect your computer"),
                Modifier.padding(top = 16.dp).semantics { heading() },
                style = listText(20f, FontWeight.SemiBold),
                color = colors.ink,
                textAlign = TextAlign.Center,
            )
            Text(
                KettuStrings.t("Agents run on your computer. Open Kettu there, then scan the code it shows."),
                Modifier.padding(top = 4.dp),
                style = KettuType.body.copy(fontSize = listText(15f).fontSize),
                color = colors.ink3,
                textAlign = TextAlign.Center,
            )
            ActionButton(
                KettuStrings.t("Scan the code"),
                onScan,
                Modifier.padding(top = 20.dp),
                kind = ActionKind.Primary,
                size = ActionSize.Large,
                icon = KettuIcon.Scan,
                fill = true,
            )
            Box(
                Modifier.padding(top = 6.dp).heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onOther).padding(horizontal = 12.dp),
                Alignment.Center,
            ) { Text(KettuStrings.t("Other ways to connect"), style = listText(16f), color = colors.control) }
        }
    }
}
