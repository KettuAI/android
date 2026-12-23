package sh.kettu.android.ui.home

import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.foundation.background
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import sh.kettu.android.ui.common.BarSpec
import sh.kettu.android.ui.common.HomeSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.AppUiState
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.LocalLanguageVersion
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.KeptPart
import sh.kettu.android.ui.common.LocalTopBarOverlayPadding
import sh.kettu.android.ui.common.LocalTopBarScrollReporter
import sh.kettu.android.ui.common.collectSliceAsState
import sh.kettu.android.ui.common.keepsClosingTap
import sh.kettu.android.ui.common.rememberKept
import sh.kettu.android.ui.common.rememberLazyListScrolledState
import sh.kettu.android.ui.hosts.PendingPairingBanner
import sh.kettu.android.ui.main.pickerConnection
import sh.kettu.android.ui.main.rememberBottomBarRoom
import sh.kettu.kit.model.HomeProjectLayout
import sh.kettu.kit.model.HomeProjectSort
import sh.kettu.kit.model.resolveHomeTreeExpanded

/** What Home reads of the app; anything else that changes does not draw it again. */
private data class HomeSettings(
    val hosts: List<HostModel>,
    val hostFilter: String?,
    val online: Boolean,
    val only: HomeOnly,
    val layout: HomeProjectLayout,
    val sort: HomeProjectSort,
    val showEmpty: Boolean,
    val flatOrder: List<String>,
    val botOrder: List<String>,
    val folds: Map<String, Boolean>,
    val selecting: Boolean,
    val cleaning: Boolean,
) {
    fun open(key: String, byDefault: Boolean) = folds[key] ?: byDefault

    companion object {
        fun of(state: AppUiState) = HomeSettings(
            state.hosts, state.hostFilter, state.online, state.homeOnly, state.homeProjectLayout, state.homeProjectSort,
            state.homeShowEmptyProjects, state.homeFlatProjectOrder, state.homeBotOrder, state.homeFolds,
            state.selectingSessions, state.cleaningBots,
        )
    }
}

/**
 * The computers as Home draws them. While a list scrolls or a row is moved it keeps still, and
 * otherwise it follows what they send a few times a second at most.
 */
@Stable
internal class HomeBoard(private val hosts: List<HostModel>) {
    var states by mutableStateOf(read())
        private set

    private fun read() = hosts.associate { it.id to it.state.value }

    fun refresh() {
        states = read()
    }

    suspend fun follow(moving: () -> Boolean) {
        merge(*hosts.map { it.state }.toTypedArray()).conflate().collect {
            snapshotFlow(moving).first { !it }
            refresh()
            delay(400)
        }
    }
}

/** One item of the list. A [head] stays at the top while what it heads passes under it. */
private class Entry(val key: String, val type: String, val head: Boolean = false, val content: @Composable () -> Unit)

/**
 * Home: the Bots and the projects of every computer in one list, grouped by computer when there are
 * several. A Bot opens its main chat, a project unfolds its sessions, and the bar over the list
 * picks the computer and leads to usage and search.
 */
@Composable
fun HomeScreen(
    app: AppModel,
    onNavigate: (AppRoute) -> Unit,
    transparentBackground: Boolean = false,
    /** What is open beside the list, whose row is marked. */
    beside: AppRoute? = null,
    topHeaderContent: (@Composable () -> Unit)? = null,
) {
    LocalLanguageVersion.current
    val colors = Palette.colors
    val settings by app.state.collectSliceAsState { HomeSettings.of(it) }
    val all = settings.hosts
    val filtered = all.firstOrNull { it.id == settings.hostFilter }
    // The page's own, so it is at the same row when another layout draws it.
    val listState = rememberKept(
        name = "list",
        save = { list: LazyListState -> buildJsonArray { add(list.firstVisibleItemIndex); add(list.firstVisibleItemScrollOffset) } },
        restore = { saved -> saved.jsonArray.map { it.jsonPrimitive.int }.let { (row, offset) -> LazyListState(row, offset) } },
    ) { LazyListState() }
    // The list keeps its first row where it is. At the top that would hide the tabs the sidebar puts over it.
    DisposableEffect(listState) {
        if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) listState.requestScrollToItem(0)
        onDispose { }
    }
    val reorder = rememberVerticalDragReorderState(listState)
    val board = remember(all) { HomeBoard(all) }
    LaunchedEffect(board) { board.follow { listState.isScrollInProgress || reorder.draggingItemKey != null } }
    val states = board.states
    val actions = rememberHomeActions(app, onNavigate)
    val hostsById = remember(all) { all.associateBy { it.id } }
    val pairs = remember(states, filtered) {
        (filtered?.let(::listOf) ?: all).mapNotNull { host -> states[host.id]?.let { host to it } }
    }
    val shownBotIds = remember(states) { shownProjectBotIds(states.values) }
    LaunchedEffect(settings.hostFilter, settings.layout, listState.isScrollInProgress) { actions.swiped = null }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            nowMs = System.currentTimeMillis()
        }
    }
    LaunchedEffect(states) { nowMs = System.currentTimeMillis() }

    ReportDrawnWhen { all.isEmpty() || states.values.any { it.loaded || it.listError != null } }

    val scrolled by rememberLazyListScrolledState(listState)
    val reportScrolled by rememberUpdatedState(LocalTopBarScrollReporter.current)
    LaunchedEffect(scrolled) { reportScrolled?.invoke(scrolled) }

    val topPad = LocalTopBarOverlayPadding.current
    Box(Modifier.fillMaxSize().then(if (transparentBackground) Modifier else Modifier.background(colors.app))) {
        val unread by app.knownHostStore.unread.collectAsState()
        if (all.isEmpty() && unread.any) {
            HomeUnreadComputers(
                onRetry = { app.readComputersAgain() },
                onPair = { onNavigate(AppRoute.AddComputer) },
                onSettings = { onNavigate(AppRoute.You) },
            )
        } else if (all.isEmpty()) {
            HomeNoComputer(
                onScan = { onNavigate(AppRoute.Pairing()) },
                onOther = { onNavigate(AppRoute.AddComputer) },
            )
        } else {
            val content = remember(pairs, settings, shownBotIds) {
                HomeContent.build(
                    hostPairs = pairs,
                    pairedCount = all.size,
                    layout = settings.layout,
                    sort = settings.sort,
                    showEmpty = settings.showEmpty,
                    flatOrder = settings.flatOrder,
                    botOrder = settings.botOrder,
                    only = settings.only,
                    shownBotIds = shownBotIds,
                )
            }
            val open = remember(content, settings.folds) {
                resolveHomeTreeExpanded(content.allProjects.map { it.treeMeta }, savedFolds = settings.folds)
            }
            val entries = HomeEntries(
                app = app,
                actions = actions,
                board = board,
                settings = settings,
                filtered = filtered,
                pairs = pairs,
                content = content,
                open = open,
                reorder = reorder,
                beside = beside,
                nowMs = nowMs,
            ).build(topHeaderContent)
            CompositionLocalProvider(LocalHomeStates provides states, LocalHomeHosts provides hostsById) {
                LazyColumn(
                    state = listState,
                    userScrollEnabled = reorder.draggingItemKey == null,
                    modifier = Modifier.fillMaxSize().keepsClosingTap(),
                    contentPadding = PaddingValues(top = topPad, bottom = rememberBottomBarRoom(app) + 24.dp),
                ) {
                    items(entries, key = { it.key }, contentType = { it.type }) { entry ->
                        val moved = reorder.draggingItemKey == entry.key
                        Box(
                            Modifier
                                .then(if (moved) Modifier else Modifier.animateItem())
                                .fillMaxWidth()
                                .liftedWhileMoved(reorder, entry.key),
                        ) { entry.content() }
                    }
                }
                HeldHead(listState, entries, Modifier.padding(top = topPad))
            }
        }
    }

    HomeActionsHost(actions)
    KeptPart("clean-bots", open = settings.cleaning) {
        if (settings.cleaning) {
            val routines by app.requests.state.collectSliceAsState { it.routinesByHost }
            val idle = remember(pairs, routines) { idleBots(pairs, routines) }
            if (idle.isEmpty()) {
                LaunchedEffect(Unit) { app.setCleaningBots(false) }
            } else {
                IdleBotsCleanupSheet(items = idle, onDismiss = { app.setCleaningBots(false) })
            }
        }
    }
}

/** The heading of what is at the top of the list, held there until the next one pushes it out. */
@Composable
private fun HeldHead(listState: LazyListState, entries: List<Entry>, modifier: Modifier) {
    val latest by rememberUpdatedState(entries)
    var height by remember { mutableIntStateOf(0) }
    val held by remember(listState) {
        derivedStateOf {
            val visible = listState.layoutInfo.visibleItemsInfo
            val top = visible.lastOrNull { it.offset <= 0 } ?: return@derivedStateOf null
            val rows = latest
            val index = (minOf(top.index, rows.lastIndex) downTo 0).firstOrNull { rows[it].head } ?: return@derivedStateOf null
            // At its own place it is drawn by the list.
            if (index == top.index && top.offset == 0) null else rows[index].key
        }
    }
    val key = held ?: return
    val entry = entries.firstOrNull { it.key == key } ?: return
    val ground = Palette.colors.app
    val line = Palette.colors.line
    Box(
        modifier
            .fillMaxWidth()
            .offset {
                val next = listState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
                    item.offset > 0 && latest.getOrNull(item.index)?.head == true
                }
                IntOffset(0, if (next != null && next.offset < height) next.offset - height else 0)
            }
            .onSizeChanged { height = it.height }
            // The ground reaches up under the bar, so nothing shows between the two.
            .drawBehind {
                val over = BarSpec.TopBarFeather.toPx()
                drawRect(ground, Offset(0f, -over), Size(size.width, size.height + over))
                val side = HomeSize.Edge.toPx()
                val hair = 0.5.dp.toPx()
                drawRect(line, Offset(side, size.height - hair), Size(size.width - 2 * side, hair))
            },
    ) { entry.content() }
}

/** Puts Home's list together. */
private class HomeEntries(
    private val app: AppModel,
    private val actions: HomeActions,
    private val board: HomeBoard,
    private val settings: HomeSettings,
    private val filtered: HostModel?,
    private val pairs: List<Pair<HostModel, HostUiState>>,
    private val content: HomeContent,
    private val open: Map<String, Boolean>,
    private val reorder: VerticalDragReorderState,
    private val beside: AppRoute?,
    private val nowMs: Long,
) {
    private val out = ArrayList<Entry>()
    private val several = settings.hosts.size > 1
    private val moving = reorder.draggingItemKey != null

    private fun row(key: String, type: String, content: @Composable () -> Unit) {
        out += Entry(key, type, content = content)
    }

    private fun head(key: String, content: @Composable () -> Unit) {
        out += Entry("head:$key", "head", head = true, content = content)
    }

    fun build(top: (@Composable () -> Unit)?): List<Entry> {
        if (top != null) row("top", "top", top)
        notices()
        when {
            pairs.none { it.second.loaded || it.second.listFailed } -> row("loading", "loading") { HomeLoading() }
            // What is there is not known, so nothing offers a first Bot or project.
            content.isEmpty && pairs.any { it.second.listFailed } -> Unit
            content.isEmpty && settings.only == HomeOnly.All -> fresh()
            else -> {
                if (content.isEmpty) {
                    row("nothing", "note") {
                        HomeRowFrame {
                            LineText(KettuStrings.t("Nothing here right now"), listText(16f), Palette.colors.ink3)
                        }
                    }
                }
                pinned()
                if (content.parts) parts() else content.groups.forEach(::computer)
            }
        }
        return out.distinctBy { it.key }
    }

    // MARK: What stands above the list

    private fun notices() {
        row("pairing", "pairing") {
            val waiting by app.pairingRequests.state.collectSliceAsState { it.dismissedCards.isNotEmpty() }
            if (waiting) PendingPairingBanner(app, Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        }
        val away = filtered?.let { host -> pairs.firstOrNull { it.first === host }?.second }?.takeIf { it.isAway }
        if (!settings.online) {
            row("notice:network", "notice") {
                val at = pairs.mapNotNull { it.second.lastOnlineMs }.maxOrNull()
                HomeNotice(
                    KettuIcon.WifiOff,
                    KettuStrings.tf("Your %@ is offline", KettuStrings.t("phone")),
                    note = at?.let { KettuStrings.tf("As of %@", formatRelativeClock(it.toDouble(), nowMs)) },
                )
            }
        } else if (away != null) {
            row("notice:away", "notice") {
                val regions by app.regionSnapshot.collectAsState()
                HomeNotice(
                    KettuIcon.WifiOff,
                    away.pickerConnection(regions, app.regions.main, nowMs),
                    button = KettuStrings.t("Retry"),
                    onButton = { filtered.remote?.retry() },
                )
            }
        }
        pairs.filter { it.second.listFailed }.forEach { (host, state) ->
            row("notice:lists:${host.id}", "notice") {
                HomeNotice(
                    KettuIcon.Alert,
                    if (pairs.size > 1) KettuStrings.tf("Couldn't load the sessions on %@", state.name) else KettuStrings.t("Couldn't load the sessions"),
                    reason = state.listError,
                    button = KettuStrings.t("Retry"),
                    onButton = host::retryLists,
                )
            }
        }
        if (settings.only != HomeOnly.All) {
            row("notice:filter", "notice") {
                HomeNotice(
                    KettuIcon.Filter,
                    KettuStrings.tf("Filter: %@", settings.only.label),
                    button = KettuStrings.t("Clear"),
                    onButton = { app.setHomeOnly(HomeOnly.All) },
                )
            }
        }
    }

    // MARK: The list

    private fun pinned() {
        if (content.pinned.isEmpty()) return
        head("pinned") { HomePinnedHeader() }
        content.pinned.forEach { node ->
            node(node, HomeNodePlace.Top, if (several && filtered == null) node.hostState.name else null)
        }
    }

    private fun node(node: HomeNode, place: HomeNodePlace, computer: String? = null) =
        row("node:${node.stableListKey}", "node") {
            HomeNodeRow(actions, node, nowMs, place, computer = computer, selected = isOpen(node))
        }

    private fun computer(group: HomeContent.Group) {
        val key = homeHostFoldKey(group.host.id)
        val unfolded = settings.open(key, true)
        val first = group === content.groups.first() && content.pinned.isEmpty()
        head(key) {
            HomeComputerHeader(
                actions, group.host, group.hostState,
                connection = group.hostState.compactHeaderConnection(nowMs),
                folded = !unfolded, first = first, waiting = group.waiting, running = group.running,
            ) { app.setHomeFold(key, !unfolded) }
        }
        if (!unfolded) return
        bots(group.bots, group.host.id)
        projects(group.projects, across = false, scope = group.host.id)
        if (group.bots.isEmpty() && group.projects.isEmpty() && group.hostState.isLive && !group.hostState.listFailed) {
            row("first-project:${group.host.id}", "first") { HomeFirstProjectRow(actions, group.host) }
        }
    }

    private fun parts() {
        val online = pairs.filter { it.second.isLive }
        val everything = settings.only == HomeOnly.All
        val shown = content.bots
        if (shown.isNotEmpty() || (everything && online.isNotEmpty())) {
            head("bots") {
                HomePartHeader(KettuStrings.t("Bots"), online, KettuStrings.t("New Bot")) { host ->
                    actions.open(AppRoute.NewBot(hostId = host.id))
                }
            }
            if (shown.isEmpty()) row("first-bot", "first") { HomeFirstBotRow(actions, online.first().first) }
            bots(shown, "all")
        }
        if (content.projects.isNotEmpty() || everything) {
            head("projects") {
                HomePartHeader(KettuStrings.t("Projects"), online, KettuStrings.t("Open project")) { host ->
                    actions.asks.openingProjectOn = host
                }
            }
            projects(content.projects, across = pairs.size > 1, scope = "all")
            if (content.projects.isEmpty() && online.isNotEmpty()) {
                row("first-project", "first") { HomeFirstProjectRow(actions, online.first().first) }
            }
        }
    }

    private fun bots(items: List<HomeBotItem>, scope: String) {
        val group = "bots:$scope"
        val ordered = reorder.orderedForGroup(group, items) { "bot:${it.key}" }
        val keys = ordered.map { "bot:${it.key}" }
        val names = pairs.size > 1 && settings.layout == HomeProjectLayout.FLAT
        ordered.forEach { item ->
            val chatsOpen = !moving && settings.open(item.chatsFoldKey, false) && item.openChats.size > 1
            row("bot:${item.key}", "bot") {
                HomeBotRow(
                    actions, item, nowMs,
                    place = if (names) item.hostState.name else null,
                    open = chatsOpen,
                    selected = isOpen(item),
                    drag = HomeDrag(reorder, "bot:${item.key}", group, keys, enabled = keys.size > 1) { from, to, before, _ ->
                        HomeBotOrder.move(
                            movingKey = before[from].removePrefix("bot:"),
                            targetKey = before[to].removePrefix("bot:"),
                            shownKeys = before.map { it.removePrefix("bot:") },
                            savedOrder = settings.botOrder,
                        )?.let(app::setHomeBotOrder)
                    },
                    onToggleChats = { app.setHomeFold(item.chatsFoldKey, !chatsOpen) },
                )
            }
            if (chatsOpen) {
                item.openChats.forEachIndexed { index, chat ->
                    row("chat:${item.key}/${chat.id}", "chat") {
                        HomeBotChatRow(actions, item, chat, main = index == 0, selected = isOpen(item, chat.id), nowMs = nowMs)
                    }
                }
            }
        }
    }

    private fun projects(items: List<HomeProject>, across: Boolean, scope: String) {
        val own = settings.sort == HomeProjectSort.CUSTOM
        val (named, loose) = items.partition { it.project != null }
        val shown = if (own) {
            val (pinned, others) = named.partition { it.isPinned }
            placed(pinned, "$scope:pin") + placed(others, "$scope:unpin") + loose.map { it to null }
        } else {
            items.map { it to null }
        }
        shown.forEach { (item, place) -> project(item, across, place) }
    }

    private class Place(val group: String, val keys: List<String>)

    private fun placed(items: List<HomeProject>, group: String): List<Pair<HomeProject, Place?>> {
        val ordered = reorder.orderedForGroup(group, items) { "project:${it.id}" }
        val place = Place(group, ordered.map { "project:${it.id}" })
        return ordered.map { it to place }
    }

    private fun project(item: HomeProject, across: Boolean, place: Place?) {
        val key = "project:${item.id}"
        val unfolded = open[item.foldKey] == true && !moving
        val movable = place != null && place.keys.size > 1 && settings.only == HomeOnly.All && item.project != null &&
            (across || (item.hostState.isLive && item.project.canMove))
        row(key, "project") {
            HomeProjectRow(
                actions, item, nowMs,
                open = unfolded,
                place = if (across) item.hostState.name else null,
                drag = HomeDrag(reorder, key, place?.group.orEmpty(), place?.keys.orEmpty(), movable) { from, to, before, after ->
                    fun ids(keys: List<String>) = keys.map { it.removePrefix("project:") }
                    actions.moveProject(across, item.isPinned, item.host, ids(before), ids(after), from, to)
                    board.refresh()
                },
                onToggle = { app.setHomeFold(item.foldKey, !unfolded) },
            )
        }
        if (!unfolded) return
        val rows = item.visibleRows
        rows.forEach { row -> if (row.botId == null) row.nodes.forEach { node(it, HomeNodePlace.Project) } else botWork(row) }
        if (item.nodes.size > rows.sumOf { it.nodes.size }) {
            row("more:${item.id}", "more") {
                HomeMoreRow(actions, item.nodes.size, item.hostState.isAway) { actions.openProject(item) }
            }
        }
    }

    /** A Bot's work sessions in a project, folded until the user opens them. */
    private fun botWork(work: HomeRow) {
        val unfolded = settings.open(work.id, false)
        row("work:${work.id}", "work") {
            HomeBotWorkRow(actions, work, unfolded, selected = !unfolded && work.nodes.any(::isOpen), nowMs = nowMs, onToggle = {
                app.setHomeFold(work.id, !unfolded)
            })
        }
        if (unfolded) work.nodes.forEach { node(it, HomeNodePlace.UnderBot) }
    }

    /** Nothing on any computer shown yet. */
    private fun fresh() {
        val host = pairs.firstOrNull { it.second.isLive }?.first
        if (host == null) {
            pairs.forEachIndexed { index, (away, state) ->
                row("away:${away.id}", "head") {
                    HomeComputerHeader(
                        actions, away, state, state.compactHeaderConnection(nowMs),
                        folded = false, first = index == 0, waiting = 0, running = 0,
                    ) {}
                }
            }
            return
        }
        head("bots") { HomePartTitle(KettuStrings.t("Bots")) }
        row("first-bot", "first") { HomeFirstBotRow(actions, host) }
        head("projects") { HomePartTitle(KettuStrings.t("Projects")) }
        row("first-project", "first") { HomeFirstProjectRow(actions, host) }
    }

    // MARK: What is open beside the list

    private fun isOpen(node: HomeNode): Boolean = when (beside) {
        is AppRoute.Session -> beside.ref.hostId == node.host.id && beside.ref.sessionId == node.session?.id
        is AppRoute.Task -> beside.ref.hostId == node.host.id && beside.ref.taskId == node.task?.id
        else -> false
    }

    private fun isOpen(item: HomeBotItem): Boolean =
        beside is AppRoute.BotChat && beside.hostId == item.host.id && beside.botId == item.bot.id &&
            (beside.chatId == item.openChats.firstOrNull()?.id || !settings.open(item.chatsFoldKey, false))

    private fun isOpen(item: HomeBotItem, chatId: String): Boolean =
        beside is AppRoute.BotChat && beside.hostId == item.host.id && beside.botId == item.bot.id && beside.chatId == chatId
}

/** The Bots, on any computer, whose work sessions show in their projects. */
internal fun shownProjectBotIds(states: Collection<HostUiState>): Set<String> =
    states.flatMapTo(HashSet()) { state -> state.bots.filter { it.showsWorkInProjects }.map { it.id } }
