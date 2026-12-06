package sh.kettu.android.ui.home

import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.NewSessionTarget
import sh.kettu.android.app.SessionPanelKind
import sh.kettu.android.app.SessionRef
import sh.kettu.android.theme.AgentMark
import sh.kettu.android.theme.HostSystemIcon
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.LocalLanguageVersion
import sh.kettu.android.theme.Palette
import sh.kettu.android.theme.tabular
import sh.kettu.android.ui.bots.BotAvatarView
import sh.kettu.android.ui.bots.BotPanelSection
import sh.kettu.android.ui.bots.BotSettingsTab
import sh.kettu.android.ui.bots.BotV2Labels
import sh.kettu.android.ui.common.AlertDialog
import sh.kettu.android.ui.common.AttentionDot
import sh.kettu.android.ui.common.ConnectionStatusDot
import sh.kettu.android.ui.common.DotMatrix
import sh.kettu.android.ui.common.DropdownMenu
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.common.KettuCard
import sh.kettu.android.ui.common.LocalTopBarOverlayPadding
import sh.kettu.android.ui.common.LocalTopBarScrollReporter
import sh.kettu.android.ui.common.ModalBottomSheet
import sh.kettu.android.ui.common.ProjectIconPickerSheet
import sh.kettu.android.ui.common.SwipeRevealRow
import sh.kettu.android.ui.common.SwipeRowAction
import sh.kettu.android.ui.common.TypingDotsCapsule
import sh.kettu.android.ui.common.WorkflowSegmentedRing
import sh.kettu.android.ui.common.rememberLazyListScrolledState
import sh.kettu.android.ui.hosts.PendingPairingBanner
import sh.kettu.android.ui.main.ComputerDot
import sh.kettu.android.ui.main.pickerConnection
import sh.kettu.android.ui.overview.OverviewBucket
import sh.kettu.android.ui.overview.classifyOverviewBucket
import sh.kettu.android.ui.projects.ProjectRemovalDialog
import sh.kettu.android.ui.requests.rememberGlobalNeedItems
import sh.kettu.kit.account.AccountStatus
import sh.kettu.kit.model.BotRequestStatus
import sh.kettu.kit.model.BotStatus
import sh.kettu.kit.model.LastTurn
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.SessionAttention
import sh.kettu.kit.model.StepState

/**
 * Home — the Sessions tab root (1:1 parity with iOS `HomeView.swift`, `HomeGreeting.swift`,
 * `HomeBotsSection.swift`, and `HomeProjects.swift`):
 * 1. Greeting header with live status line & scoped offline retry banner.
 * 2. Horizontal scrolling Bots strip in per-device persisted order (`HomeBotOrder`).
 * 3. Stable 2-line Projects list (`No project` first, then each computer's non-archived projects
 *    in desktop sidebar order) with swipe-to-read, context menus, `Edit order` mode, and
 *    `Archived sessions` menu.
 */
@Composable
fun HomeScreen(
    app: AppModel,
    onNavigate: (AppRoute) -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val langVersion = LocalLanguageVersion.current
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    val appState by app.state.collectAsState()
    val accountStatus by app.account.status.collectAsState()
    val regionSnapshot by app.regionSnapshot.collectAsState()
    val requestState by app.requests.state.collectAsState()
    val (globalNeeds, _) = rememberGlobalNeedItems(app)
    val pairingState by app.pairingRequests.state.collectAsState()
    val dismissedPairings = pairingState.dismissedCards

    val allHosts = appState.hosts
    val allHostStates = allHosts.associate { it.id to it.state.collectAsState().value }
    val filteredHost = appState.hostFilter?.let { id -> allHosts.firstOrNull { it.id == id } }
    val filteredState = filteredHost?.let { allHostStates[it.id] }
    val visibleHosts = remember(allHosts, filteredHost) {
        if (filteredHost != null) listOf(filteredHost) else allHosts
    }
    val visiblePairs = visibleHosts.mapNotNull { h -> allHostStates[h.id]?.let { h to it } }
    val several = allHosts.size > 1 && filteredHost == null

    val allTreesByHost = remember(visiblePairs) {
        visiblePairs.associate { (h, st) -> h.id to buildHostHomeTree(h, st) }
    }
    val visibleNodes = remember(allTreesByHost) { allTreesByHost.values.flatten() }
    val homeProjects = remember(visiblePairs) { HomeProject.rows(visiblePairs) }

    val visibleBots = remember(visiblePairs, appState.homeBotOrder) {
        val raw = visiblePairs.flatMap { (h, st) ->
            st.bots.map { bot -> HomeBotItem(host = h, hostState = st, bot = bot) }
        }
        HomeBotOrder.ordered(
            items = raw,
            savedOrder = appState.homeBotOrder,
            keyOf = { it.key },
            createdAtOf = { it.bot.createdAt },
        )
    }

    val isEmpty = remember(allHosts, allHostStates) {
        val anyLoaded = allHosts.isEmpty() || allHostStates.values.any { it.loaded }
        val nothingAnywhere = allHosts.all { h ->
            val st = allHostStates[h.id] ?: return@all true
            buildHostHomeTree(h, st).isEmpty() &&
                st.bots.isEmpty() &&
                st.waitingBotWorkSessions.isEmpty() &&
                st.projects.none { it.archivedAt == null }
        }
        anyLoaded && nothingAnywhere
    }

    ReportDrawnWhen { allHosts.isEmpty() || allHostStates.values.any { it.loaded } }

    var editing by remember { mutableStateOf(false) }
    var projectsMenuOpen by remember { mutableStateOf(false) }
    var archivedPickerOpen by remember { mutableStateOf(false) }
    var openedSwipeKey by remember { mutableStateOf<String?>(null) }
    var idleCleanupOpen by remember { mutableStateOf(false) }
    var customizingProject by remember { mutableStateOf<Pair<HostModel, Project>?>(null) }
    var removingProject by remember { mutableStateOf<Pair<HostModel, Project>?>(null) }

    LaunchedEffect(appState.hostFilter) {
        editing = false
    }

    // Periodic 30s ticker for live waiting/running project clocks.
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val anyLiveActivity = remember(homeProjects) {
        homeProjects.any { p ->
            val l = p.line
            (l is HomeProject.Line.Waiting || l is HomeProject.Line.Running) &&
                p.hostState.effectiveLinkVisual() == HostLinkVisual.Online
        }
    }
    LaunchedEffect(anyLiveActivity) {
        while (anyLiveActivity) {
            delay(30_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    val scopedHostIds = remember(visibleHosts) { visibleHosts.map { it.id }.toSet() }
    val scopedNeeds = remember(globalNeeds, scopedHostIds) {
        globalNeeds.filter { it.host.id in scopedHostIds }
    }
    val runningNodes = remember(visibleNodes) { visibleNodes.filter { it.group == HomeGroup.Running } }
    val readyCount = remember(visibleNodes) {
        visibleNodes.count { classifyOverviewBucket(it) == OverviewBucket.Ready }
    }

    val reachingPairs = remember(visiblePairs) {
        if (visiblePairs.any { it.second.effectiveLinkVisual() == HostLinkVisual.Online }) {
            emptyList()
        } else {
            val busy = visiblePairs.filter {
                val v = it.second.effectiveLinkVisual()
                v == HostLinkVisual.Connecting || v == HostLinkVisual.Reconnecting
            }
            busy.ifEmpty { visiblePairs }
        }
    }

    val listState = rememberLazyListState()
    val topBarOverlayPad = LocalTopBarOverlayPadding.current
    val reportTopBarScrolled = LocalTopBarScrollReporter.current
    val topBarScrolled by rememberLazyListScrolledState(listState)
    LaunchedEffect(topBarScrolled, reportTopBarScrolled) {
        reportTopBarScrolled?.invoke(topBarScrolled)
    }
    val bottomPad = 110.dp + requestState.barHeightDp.dp
    val idleBots = remember(visibleBots, requestState.routinesByHost, nowMs) {
        visibleBots.filter { item ->
            if (item.hostState.effectiveLinkVisual(nowMs) != HostLinkVisual.Online) return@filter false
            val isChannelDefault = item.hostState.botChannels.any {
                it.config.defaultBotId == item.bot.id || it.connection(item.bot.id) != null
            }
            val hostRoutines = requestState.routinesByHost[item.host.id].orEmpty()
            val hasRoutine = hostRoutines.any {
                it.enabled && (it.agentId == item.bot.id || it.agentId == "bot:${item.bot.id}")
            }
            item.bot.isIdleEligible(
                now = nowMs.toDouble(),
                hasRoutine = hasRoutine,
                isChannelDefault = isChannelDefault,
            )
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(colors.app),
        contentPadding = PaddingValues(top = topBarOverlayPad + 6.dp, bottom = bottomPad),
    ) {
        if (dismissedPairings.isNotEmpty()) {
            item(key = "home_pairing_banner") {
                PendingPairingBanner(
                    app = app,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
        }

        // 1. Greeting header + live status line
        item(key = "home_greeting") {
            val profileName = (accountStatus as? AccountStatus.SignedIn)?.account?.profile?.name
            HomeGreetingHeader(
                chosenState = filteredState,
                profileName = profileName,
                isEmpty = isEmpty,
                reachingPairs = reachingPairs,
                requestsCount = scopedNeeds.size,
                requestAgents = scopedNeeds.flatMap { it.agentIds },
                runningCount = runningNodes.size,
                runningAgents = runningNodes.flatMap { it.runningAgents },
                readyCount = readyCount,
                regionSnapshot = regionSnapshot,
                relayMain = app.regions.main,
                nowMs = nowMs,
            )
        }

        // Scoped restarting / offline banner
        if (filteredHost != null && filteredState != null) {
            if (filteredState.linkVisual != HostLinkVisual.Online &&
                filteredState.isActivelyRestartingForUpdate(nowMs)
            ) {
                item(key = "home_restarting_banner") {
                    RestartingHostBanner(
                        hostName = filteredState.name,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            } else if (filteredState.effectiveLinkVisual(nowMs) == HostLinkVisual.Offline) {
                item(key = "home_offline_banner") {
                    OfflineHostBanner(
                        onRetry = { filteredHost.remote?.retry() },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // 2. Horizontal scrolling Bots strip + 30-day idle Bots banner
        val onlineCreator = visiblePairs.firstOrNull {
            it.second.effectiveLinkVisual() == HostLinkVisual.Online
        }?.first
        if (visibleBots.isNotEmpty() || onlineCreator != null) {
            item(key = "home_bots_strip") {
                HomeBotsStrip(
                    bots = visibleBots,
                    idleBots = idleBots,
                    allHostStates = allHostStates,
                    onlineCreator = onlineCreator,
                    editing = editing,
                    onOpenBot = { hostId, botId -> onNavigate(AppRoute.BotPage(hostId, botId)) },
                    onNewBot = { host -> onNavigate(AppRoute.NewBot(hostId = host.id)) },
                    onNewBotChat = { item ->
                        scope.launch {
                            val result = item.host.newBotChat(item.bot.id).getOrNull()
                            if (result != null) {
                                onNavigate(AppRoute.BotChat(item.host.id, item.bot.id, chatId = result.chatId))
                            } else {
                                onNavigate(AppRoute.BotPage(item.host.id, item.bot.id))
                            }
                        }
                    },
                    onOpenBotTasks = { hostId, botId ->
                        onNavigate(AppRoute.BotPanel(hostId, botId, BotPanelSection.Tasks))
                    },
                    onOpenBotSettings = { hostId, botId ->
                        onNavigate(AppRoute.BotSettings(hostId, botId, BotSettingsTab.Role))
                    },
                    onTogglePause = { item -> item.host.setBotPaused(item.bot.id, !item.bot.paused) },
                    onMoveBot = { movingKey, targetKey ->
                        val next = HomeBotOrder.move(
                            movingKey = movingKey,
                            targetKey = targetKey,
                            shownKeys = visibleBots.map { it.key },
                            savedOrder = appState.homeBotOrder,
                        )
                        if (next != null) app.setHomeBotOrder(next)
                    },
                    onReviewIdleBots = { idleCleanupOpen = true },
                    onDismissIdleBots = { items ->
                        val grouped = items.groupBy { it.host.id }
                        grouped.values.forEach { group ->
                            val targetHost = group.firstOrNull()?.host ?: return@forEach
                            val ids = group.map { it.bot.id }
                            scope.launch { targetHost.dismissIdleBots(ids) }
                        }
                    },
                )
            }
        }

        if (isEmpty) {
            item(key = "home_empty_state") {
                HomeEmptyCard(
                    hasHosts = allHosts.isNotEmpty(),
                    onNewSession = { onNavigate(AppRoute.NewSession(NewSessionTarget(hostId = appState.hostFilter))) },
                    onAddComputer = { onNavigate(AppRoute.AddComputer) },
                )
            }
        } else {
            // 3. Projects section header with `…` menu / Done toggle
            item(key = "home_projects_header") {
                val realProjectCount = homeProjects.count { it.project != null }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = KettuStrings.t("Projects"),
                        style = KettuType.section.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.ink2,
                    )
                    if (realProjectCount > 0) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = realProjectCount.toString(),
                            style = KettuType.facts.tabular,
                            color = colors.ink3,
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    if (editing) {
                        Text(
                            text = KettuStrings.t("Done"),
                            style = KettuType.buttonSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.primaryInk,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { editing = false }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    } else {
                        Box {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .clickable { projectsMenuOpen = true },
                                contentAlignment = Alignment.Center,
                            ) {
                                KettuIconView(icon = KettuIcon.More, size = 17.dp, tint = colors.ink3)
                            }
                            DropdownMenu(
                                expanded = projectsMenuOpen,
                                onDismissRequest = { projectsMenuOpen = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(KettuStrings.t("Edit order"), style = KettuType.rowTitle.copy(fontSize = 14.5.sp), color = colors.ink) },
                                    leadingIcon = { KettuIconView(icon = KettuIcon.Sort, size = 16.dp, tint = colors.ink) },
                                    onClick = {
                                        projectsMenuOpen = false
                                        editing = true
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(KettuStrings.t("Archived sessions"), style = KettuType.rowTitle.copy(fontSize = 14.5.sp), color = colors.ink) },
                                    leadingIcon = { KettuIconView(icon = KettuIcon.Archive, size = 16.dp, tint = colors.ink) },
                                    onClick = {
                                        projectsMenuOpen = false
                                        if (visibleHosts.size == 1) {
                                            onNavigate(AppRoute.ArchivedSessions(visibleHosts.first().id))
                                        } else if (visibleHosts.size > 1) {
                                            archivedPickerOpen = true
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            if (homeProjects.isEmpty() && filteredState != null) {
                item(key = "home_projects_empty_scoped") {
                    Text(
                        text = if (filteredState.effectiveLinkVisual(nowMs) == HostLinkVisual.Online) {
                            KettuStrings.tf("No projects on %@ yet.", filteredState.name)
                        } else {
                            KettuStrings.tf("%@ is offline. Its projects show here once it is back.", filteredState.name)
                        },
                        style = KettuType.facts,
                        color = colors.ink3,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                }
            } else if (editing) {
                // Edit order mode: No project fixed first, then per-host reorderable projects
                val loose = homeProjects.filter { it.project == null }
                items(loose, key = { "edit_${it.id}" }) { item ->
                    HomeProjectEditRow(
                        item = item,
                        canMoveUp = false,
                        canMoveDown = false,
                        hint = KettuStrings.t("Always first"),
                        onMoveUp = {},
                        onMoveDown = {},
                    )
                }
                for ((host, st) in visiblePairs) {
                    val hostProjects = homeProjects.filter { it.host.id == host.id && it.project != null }
                    if (hostProjects.isEmpty()) continue
                    val online = st.effectiveLinkVisual(nowMs) == HostLinkVisual.Online
                    val movable = online && hostProjects.all { it.project?.canMove == true }
                    if (several || !movable) {
                        item(key = "edit_hdr_${host.id}") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                HostSystemIcon(system = st.platform, size = 13.dp, tint = colors.ink3)
                                Text(
                                    text = st.name,
                                    style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
                                    color = colors.ink2,
                                )
                                if (!movable) {
                                    Text(
                                        text = "· " + if (!online) {
                                            KettuStrings.t("Offline")
                                        } else {
                                            KettuStrings.t("Update Kettu to reorder")
                                        },
                                        style = KettuType.facts,
                                        color = colors.ink3,
                                    )
                                }
                            }
                        }
                    }
                    items(hostProjects.size, key = { idx -> "edit_${hostProjects[idx].id}" }) { idx ->
                        val item = hostProjects[idx]
                        val proj = item.project!!
                        HomeProjectEditRow(
                            item = item,
                            canMoveUp = movable && idx > 0,
                            canMoveDown = movable && idx < hostProjects.lastIndex,
                            hint = null,
                            onMoveUp = {
                                val targetBefore = hostProjects[idx - 1].project?.path
                                host.moveProject(proj.path, before = targetBefore)
                            },
                            onMoveDown = {
                                val targetBefore = hostProjects.getOrNull(idx + 2)?.project?.path
                                host.moveProject(proj.path, before = targetBefore)
                            },
                        )
                    }
                }
            } else {
                // Normal mode: stable 2-line HomeProjectRow items
                items(homeProjects, key = { it.id }) { item ->
                    HomeProjectRowItem(
                        item = item,
                        several = several,
                        nowMs = nowMs,
                        openedSwipeKey = openedSwipeKey,
                        onOpenedSwipeKeyChange = { openedSwipeKey = it },
                        onOpen = {
                            if (item.project != null) {
                                onNavigate(AppRoute.Project(item.host.id, item.project.path))
                            } else {
                                onNavigate(AppRoute.NoProject(item.host.id))
                            }
                        },
                        onNewSession = {
                            onNavigate(
                                AppRoute.NewSession(
                                    NewSessionTarget(
                                        hostId = item.host.id,
                                        projectPath = item.project?.path,
                                        noProject = item.project == null,
                                    ),
                                ),
                            )
                        },
                        onMarkAllRead = {
                            item.host.markProjectAllRead(
                                projectPath = item.project?.path,
                                scratchOnly = item.project == null,
                            )
                        },
                        onOpenPanel = { kind ->
                            val sid = item.panelSession?.id
                            if (sid != null) {
                                onNavigate(AppRoute.SessionPanel(SessionRef(item.host.id, sid), kind))
                            } else if (item.project != null) {
                                onNavigate(AppRoute.Project(item.host.id, item.project.path))
                            }
                        },
                        onCustomizeIcon = {
                            item.project?.let { customizingProject = item.host to it }
                        },
                        onRemoveProject = {
                            item.project?.let { removingProject = item.host to it }
                        },
                    )
                }
            }
        }
    }

    // Per-host picker when opening "Archived sessions" across multiple computers
    if (archivedPickerOpen) {
        AlertDialog(
            onDismissRequest = { archivedPickerOpen = false },
            containerColor = colors.card,
            title = {
                Text(
                    text = KettuStrings.t("Archived sessions"),
                    style = KettuType.navTitle,
                    color = colors.ink,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    visiblePairs.forEach { (host, st) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    archivedPickerOpen = false
                                    onNavigate(AppRoute.ArchivedSessions(host.id))
                                }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            HostSystemIcon(system = st.platform, size = 18.dp, tint = colors.ink)
                            Text(
                                text = st.name,
                                style = KettuType.rowTitle,
                                color = colors.ink,
                                modifier = Modifier.weight(1f),
                            )
                            val archivedCount = st.archivedSessions.size
                            if (archivedCount > 0) {
                                Text(
                                    text = archivedCount.toString(),
                                    style = KettuType.facts.tabular,
                                    color = colors.ink3,
                                )
                            }
                            KettuIconView(icon = KettuIcon.ChevronRight, size = 13.dp, tint = colors.faint)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { archivedPickerOpen = false }) {
                    Text(KettuStrings.t("Cancel"), color = colors.ink2)
                }
            },
        )
    }

    // 30-day idle Bots cleanup sheet
    if (idleCleanupOpen) {
        val liveIdleBots = visibleBots.filter { item ->
            if (item.hostState.effectiveLinkVisual(nowMs) != HostLinkVisual.Online) return@filter false
            val isChannelDefault = item.hostState.botChannels.any {
                it.config.defaultBotId == item.bot.id || it.connection(item.bot.id) != null
            }
            val hostRoutines = requestState.routinesByHost[item.host.id].orEmpty()
            val hasRoutine = hostRoutines.any {
                it.enabled && (it.agentId == item.bot.id || it.agentId == "bot:${item.bot.id}")
            }
            item.bot.isIdleEligible(
                now = nowMs.toDouble(),
                hasRoutine = hasRoutine,
                isChannelDefault = isChannelDefault,
            )
        }
        if (liveIdleBots.isEmpty()) {
            idleCleanupOpen = false
        } else {
            IdleBotsCleanupSheet(
                items = liveIdleBots,
                onToast = { app.showToast(it) },
                onDismiss = { idleCleanupOpen = false },
            )
        }
    }

    // Customize project icon sheet
    customizingProject?.let { (host, project) ->
        val hostSt by host.state.collectAsState()
        ProjectIconPickerSheet(
            project = project,
            online = hostSt.effectiveLinkVisual() == HostLinkVisual.Online,
            onDismiss = { customizingProject = null },
            onSave = { icon -> host.updateProjectIcon(project.path, icon) },
            onSaved = { customizingProject = null },
        )
    }

    // Remove project confirmation dialog
    removingProject?.let { (host, project) ->
        ProjectRemovalDialog(
            host = host,
            project = project,
            onDismiss = { removingProject = null },
        )
    }
}

// ============================================================================
// 1. Greeting header with live status line
// ============================================================================

@Composable
private fun HomeGreetingHeader(
    chosenState: HostUiState?,
    profileName: String?,
    isEmpty: Boolean,
    reachingPairs: List<Pair<HostModel, HostUiState>>,
    requestsCount: Int,
    requestAgents: List<String>,
    runningCount: Int,
    runningAgents: List<String>,
    readyCount: Int,
    regionSnapshot: sh.kettu.kit.remote.RelayRegionService.Snapshot,
    relayMain: String,
    nowMs: Long,
) {
    val colors = Palette.colors
    val titleText = if (chosenState != null) {
        KettuStrings.tf("On %@", chosenState.name)
    } else {
        greetingForNow(profileName)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = titleText,
            style = KettuType.hello,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            when {
                isEmpty -> {
                    Text(
                        text = KettuStrings.t("No sessions yet"),
                        style = KettuType.facts,
                        color = colors.ink3,
                    )
                }
                reachingPairs.isNotEmpty() && chosenState == null -> {
                    val first = reachingPairs.first().second
                    val firstVisual = first.effectiveLinkVisual(nowMs)
                    ConnectionStatusDot(state = firstVisual, size = 8.dp)
                    val reachingText = when {
                        reachingPairs.size == 1 -> {
                            if (firstVisual == HostLinkVisual.Connecting || firstVisual == HostLinkVisual.Reconnecting) {
                                KettuStrings.tf("Connecting to %@…", first.name)
                            } else {
                                "${first.name} · ${first.pickerConnection(regionSnapshot, relayMain, nowMs)}"
                            }
                        }
                        reachingPairs.any {
                            val v = it.second.effectiveLinkVisual(nowMs)
                            v != HostLinkVisual.Connecting && v != HostLinkVisual.Reconnecting
                        } -> KettuStrings.t("None of your computers is connected")
                        else -> KettuStrings.tf("Connecting to %d computers…", reachingPairs.size)
                    }
                    Text(
                        text = reachingText,
                        style = KettuType.facts,
                        color = colors.ink2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                else -> {
                    val hasCounts = requestsCount > 0 || runningCount > 0 || readyCount > 0
                    if (!hasCounts && chosenState == null) {
                        Text(
                            text = KettuStrings.t("Nothing needs you here"),
                            style = KettuType.facts,
                            color = colors.ink3,
                        )
                    }
                    if (requestsCount > 0) {
                        CompactHarnessMarks(requestAgents)
                        Text(
                            text = KettuStrings.tf("%d need you", requestsCount),
                            style = KettuType.facts.copy(fontWeight = FontWeight.Medium).tabular,
                            color = colors.ink,
                        )
                    }
                    if (runningCount > 0) {
                        if (requestsCount > 0) Text("·", style = KettuType.facts, color = colors.ink3)
                        CompactHarnessMarks(runningAgents)
                        Text(
                            text = KettuStrings.tf("%d running", runningCount),
                            style = KettuType.facts.copy(fontWeight = FontWeight.Medium).tabular,
                            color = colors.ink,
                        )
                    }
                    if (readyCount > 0) {
                        if (requestsCount > 0 || runningCount > 0) {
                            Text("·", style = KettuType.facts, color = colors.ink3)
                        }
                        Text(
                            text = KettuStrings.tf("%d ready", readyCount),
                            style = KettuType.facts.tabular,
                            color = colors.ink2,
                        )
                    }
                    if (chosenState != null) {
                        if (hasCounts) Text("·", style = KettuType.facts, color = colors.ink3)
                        ComputerDot(hostState = chosenState, size = 8.dp)
                        Text(
                            text = chosenState.pickerConnection(regionSnapshot, relayMain, nowMs),
                            style = KettuType.facts,
                            color = if (chosenState.needsKettuUpdate) colors.warning else colors.ink2,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactHarnessMarks(agentIds: List<String>) {
    val distinct = remember(agentIds) {
        val seen = LinkedHashSet<String>()
        agentIds.filter { seen.add(it.substringBefore("~")) }.take(3)
    }
    if (distinct.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        distinct.forEach { agentId ->
            AgentMark(agentId = agentId, size = 15.dp)
        }
    }
}

@Composable
private fun OfflineHostBanner(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = colors.warningTint,
        border = BorderStroke(0.5.dp, colors.warning.copy(alpha = 0.25f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KettuIconView(icon = KettuIcon.WifiOff, size = 16.dp, tint = colors.warning)
            SelectionContainer(modifier = Modifier.weight(1f)) {
                Text(
                    text = KettuStrings.t("Showing what it last synced. New sessions and requests appear once it’s back."),
                    style = KettuType.facts,
                    color = colors.ink,
                )
            }
            KettuButton(
                text = KettuStrings.t("Retry"),
                style = KettuButtonStyle.Subtle,
                compact = true,
                onClick = onRetry,
            )
        }
    }
}

@Composable
private fun RestartingHostBanner(
    hostName: String,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = colors.controlTint,
        border = BorderStroke(0.5.dp, colors.control.copy(alpha = 0.22f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DotMatrix(size = 14.dp, color = colors.control, animated = true)
            SelectionContainer(modifier = Modifier.weight(1f)) {
                Text(
                    text = KettuStrings.tf("%@ is restarting to install an update.", hostName),
                    style = KettuType.facts,
                    color = colors.ink,
                )
            }
        }
    }
}

// ============================================================================
// 2. Horizontal scrolling Bots strip (HomeBotOrder)
// ============================================================================

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeBotsStrip(
    bots: List<HomeBotItem>,
    idleBots: List<HomeBotItem>,
    allHostStates: Map<String, HostUiState>,
    onlineCreator: HostModel?,
    editing: Boolean,
    onOpenBot: (hostId: String, botId: String) -> Unit,
    onNewBot: (HostModel) -> Unit,
    onNewBotChat: (HomeBotItem) -> Unit,
    onOpenBotTasks: (hostId: String, botId: String) -> Unit,
    onOpenBotSettings: (hostId: String, botId: String) -> Unit,
    onTogglePause: (HomeBotItem) -> Unit,
    onMoveBot: (movingKey: String, targetKey: String) -> Unit,
    onReviewIdleBots: () -> Unit,
    onDismissIdleBots: (List<HomeBotItem>) -> Unit,
) {
    val colors = Palette.colors
    val haptic = LocalHapticFeedback.current

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 14.dp, top = 10.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = KettuStrings.t("Bots"),
                style = KettuType.section.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                color = colors.ink2,
            )
            if (bots.isNotEmpty()) {
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = bots.size.toString(),
                    style = KettuType.facts.tabular,
                    color = colors.ink3,
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            if (bots.isNotEmpty() && onlineCreator != null && !editing) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable { onNewBot(onlineCreator) },
                    contentAlignment = Alignment.Center,
                ) {
                    KettuIconView(icon = KettuIcon.Plus, size = 16.dp, tint = colors.ink2)
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Top,
        ) {
            bots.forEachIndexed { idx, item ->
                var menuOpen by remember(item.key) { mutableStateOf(false) }
                val bot = item.bot
                val hostState = item.hostState
                val offline = hostState.effectiveLinkVisual() == HostLinkVisual.Offline
                val online = hostState.effectiveLinkVisual() == HostLinkVisual.Online
                val asks = bot.totalWaitingCount > 0 ||
                    bot.effectiveStatus == BotStatus.NEEDS_YOU ||
                    hostState.waitingBotWorkCount(bot.id) > 0
                val runs = bot.activeCount > 0 || bot.effectiveStatus == BotStatus.RUNNING
                val waitingHostId = remember(hostState.botRequests, bot.id) {
                    hostState.botRequests.firstOrNull {
                        it.botId == bot.id && it.status == BotRequestStatus.WaitingHost
                    }?.targetHostId
                }
                val waitingHostPlatform = waitingHostId?.let { allHostStates[it]?.platform }
                val hasWaitingHost = bot.pendingHostCount > 0
                val faded = bot.paused || offline || (hasWaitingHost && !runs)
                val botUnread = bot.unread ||
                    bot.allChats.any { chat ->
                        chat.unread == true ||
                            chat.sessionId?.let { sid ->
                                item.hostState.sessions.firstOrNull { it.id == sid }?.attention == SessionAttention.UNREAD
                            } == true
                    } ||
                    bot.mainSessionId?.let { mid ->
                        item.hostState.sessions.firstOrNull { it.id == mid }?.attention == SessionAttention.UNREAD
                    } == true

                Box {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .width(70.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .combinedClickable(
                                onClick = {
                                    if (!editing) onOpenBot(item.host.id, bot.id)
                                },
                                onLongClick = {
                                    if (!editing) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        menuOpen = true
                                    }
                                },
                            )
                            .padding(vertical = 4.dp),
                    ) {
                        Box {
                            Box(modifier = Modifier.alpha(if (faded) 0.5f else 1f)) {
                                BotAvatarView(
                                    avatar = bot.avatar,
                                    name = bot.name,
                                    size = 54.dp,
                                    botId = bot.id,
                                    host = item.host,
                                    status = bot.effectiveStatus,
                                    unread = botUnread,
                                    isPrivate = bot.isPrivate,
                                    offline = offline,
                                    ground = colors.app,
                                )
                            }
                            if (asks) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 4.dp, y = (-4).dp)
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(colors.app),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AttentionDot(size = 10.dp)
                                }
                            }
                            if (runs) {
                                TypingDotsCapsule(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .offset(x = 5.dp, y = 4.dp),
                                )
                            } else if (botUnread) {
                                Surface(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .offset(x = 4.dp, y = 4.dp)
                                        .size(20.dp),
                                    shape = CircleShape,
                                    color = colors.card,
                                    border = BorderStroke(0.5.dp, colors.line),
                                    shadowElevation = 2.dp,
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        KettuIconView(icon = KettuIcon.Check, size = 11.dp, tint = colors.success)
                                    }
                                }
                            } else if (hasWaitingHost) {
                                Surface(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .offset(x = 4.dp, y = 4.dp)
                                        .size(20.dp),
                                    shape = CircleShape,
                                    color = colors.card,
                                    border = BorderStroke(0.5.dp, colors.line),
                                    shadowElevation = 2.dp,
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        if (waitingHostPlatform != null) {
                                            HostSystemIcon(system = waitingHostPlatform, size = 11.dp, tint = colors.ink2)
                                        } else {
                                            KettuIconView(icon = KettuIcon.Computer, size = 11.dp, tint = colors.ink2)
                                        }
                                    }
                                }
                            }
                        }

                        Text(
                            text = bot.name,
                            style = KettuType.tag.copy(fontSize = 12.sp),
                            color = colors.ink2,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 2.dp),
                        )

                        if (editing && bots.size > 1) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(colors.subtle)
                                        .alpha(if (idx > 0) 1f else 0.3f)
                                        .clickable(enabled = idx > 0) {
                                            onMoveBot(item.key, bots[idx - 1].key)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    KettuIconView(icon = KettuIcon.ChevronLeft, size = 11.dp, tint = colors.ink)
                                }
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(colors.subtle)
                                        .alpha(if (idx < bots.lastIndex) 1f else 0.3f)
                                        .clickable(enabled = idx < bots.lastIndex) {
                                            onMoveBot(item.key, bots[idx + 1].key)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    KettuIconView(icon = KettuIcon.ChevronRight, size = 11.dp, tint = colors.ink)
                                }
                            }
                        }
                    }

                    // Long-press quick menu matching iOS HomeBotsSection
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(KettuStrings.t("Open Bot"), style = KettuType.rowTitle.copy(fontSize = 14.5.sp), color = colors.ink) },
                            leadingIcon = { KettuIconView(icon = KettuIcon.Chat, size = 16.dp, tint = colors.ink) },
                            onClick = {
                                menuOpen = false
                                onOpenBot(item.host.id, bot.id)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(KettuStrings.t("New chat"), style = KettuType.rowTitle.copy(fontSize = 14.5.sp), color = colors.ink) },
                            leadingIcon = { KettuIconView(icon = KettuIcon.NewSession, size = 16.dp, tint = colors.ink) },
                            enabled = online,
                            onClick = {
                                menuOpen = false
                                onNewBotChat(item)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(KettuStrings.t("Tasks"), style = KettuType.rowTitle.copy(fontSize = 14.5.sp), color = colors.ink) },
                            leadingIcon = { KettuIconView(icon = KettuIcon.TaskDaily, size = 16.dp, tint = colors.ink) },
                            onClick = {
                                menuOpen = false
                                onOpenBotTasks(item.host.id, bot.id)
                            },
                        )
                        HorizontalDivider(thickness = 0.5.dp, color = colors.line)
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (bot.paused) KettuStrings.t("Resume") else KettuStrings.t("Pause"),
                                    style = KettuType.rowTitle.copy(fontSize = 14.5.sp),
                                    color = colors.ink,
                                )
                            },
                            leadingIcon = {
                                KettuIconView(
                                    icon = if (bot.paused) KettuIcon.Play else KettuIcon.Pause,
                                    size = 16.dp,
                                    tint = colors.ink,
                                )
                            },
                            enabled = online,
                            onClick = {
                                menuOpen = false
                                onTogglePause(item)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(KettuStrings.t("Bot settings"), style = KettuType.rowTitle.copy(fontSize = 14.5.sp), color = colors.ink) },
                            leadingIcon = { KettuIconView(icon = KettuIcon.Settings, size = 16.dp, tint = colors.ink) },
                            enabled = online,
                            onClick = {
                                menuOpen = false
                                onOpenBotSettings(item.host.id, bot.id)
                            },
                        )
                    }
                }
            }

            // "+ New Bot" dashed tile when no Bots exist yet
            if (bots.isEmpty() && onlineCreator != null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .width(70.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onNewBot(onlineCreator) }
                        .padding(vertical = 4.dp),
                ) {
                    Box(
                        modifier = Modifier.size(54.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val lineColor = colors.line
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawRoundRect(
                                color = lineColor,
                                cornerRadius = CornerRadius(15.dp.toPx(), 15.dp.toPx()),
                                style = Stroke(
                                    width = 1.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())),
                                ),
                            )
                        }
                        KettuIconView(icon = KettuIcon.Plus, size = 20.dp, tint = colors.ink3)
                    }
                    Text(
                        text = KettuStrings.t("New Bot"),
                        style = KettuType.tag.copy(fontSize = 12.sp),
                        color = colors.ink2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // 30-day idle Bots suggestion banner
        if (idleBots.isNotEmpty() && !editing) {
            val idleLabel = if (idleBots.size == 1) {
                KettuStrings.t("1 Bot idle for 30+ days")
            } else {
                KettuStrings.tf("%d Bots idle for 30+ days", idleBots.size)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.subtle)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KettuIconView(icon = KettuIcon.Clock, size = 14.dp, tint = colors.ink3)
                Text(
                    text = idleLabel,
                    style = KettuType.facts,
                    color = colors.ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = KettuStrings.t("Review"),
                    style = KettuType.facts.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.primaryInk,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onReviewIdleBots)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .clickable { onDismissIdleBots(idleBots) },
                    contentAlignment = Alignment.Center,
                ) {
                    KettuIconView(icon = KettuIcon.Close, size = 13.dp, tint = colors.ink3)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IdleBotsCleanupSheet(
    items: List<HomeBotItem>,
    onToast: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    var selectedKeys by remember(items) { mutableStateOf(items.map { it.key }.toSet()) }
    var working by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = { if (!working) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.desk,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = KettuStrings.t("Clean up idle Bots"),
                    style = KettuType.navTitle,
                    color = colors.ink,
                    modifier = Modifier.weight(1f),
                )
                TextButton(enabled = !working, onClick = onDismiss) {
                    Text(KettuStrings.t("Close"), color = colors.ink2)
                }
            }

            Text(
                text = KettuStrings.t("Idle for 30+ days"),
                style = KettuType.section,
                color = colors.ink3,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            KettuCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                padding = PaddingValues(0.dp),
            ) {
                items.forEachIndexed { idx, item ->
                    if (idx > 0) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = colors.lineSubtle,
                            modifier = Modifier.padding(start = 52.dp),
                        )
                    }
                    val picked = item.key in selectedKeys
                    val lastActive = item.bot.lastWorkTimestamp?.let { ts ->
                        KettuStrings.tf("Last active %@", BotV2Labels.formatRelativeTime(ts))
                    } ?: KettuStrings.t("Never active")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !working) {
                                selectedKeys = if (picked) selectedKeys - item.key else selectedKeys + item.key
                            }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        KettuIconView(
                            icon = if (picked) KettuIcon.CheckCircle else KettuIcon.Circle,
                            size = 19.dp,
                            tint = if (picked) colors.danger else colors.ink3,
                        )
                        BotAvatarView(
                            avatar = item.bot.avatar,
                            name = item.bot.name,
                            size = 36.dp,
                            botId = item.bot.id,
                            host = item.host,
                            isPrivate = item.bot.isPrivate,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = item.bot.name,
                                style = KettuType.rowTitle.copy(fontWeight = FontWeight.Medium),
                                color = colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${item.hostState.name} · $lastActive",
                                style = KettuType.facts,
                                color = colors.ink3,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Text(
                text = KettuStrings.t("Deleting removes the Bot and its Space files while keeping historical work sessions."),
                style = KettuType.facts,
                color = colors.ink3,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            val deleteCount = selectedKeys.size
            val deleteLabel = if (deleteCount == 1) {
                KettuStrings.t("Delete 1 selected Bot")
            } else {
                KettuStrings.tf("Delete %d selected Bots", deleteCount)
            }
            val deleteInteractive = deleteCount > 0 && !working
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = deleteInteractive) {
                        val targets = items.filter { it.key in selectedKeys }
                        if (targets.isEmpty()) return@clickable
                        working = true
                        scope.launch {
                            try {
                                for (target in targets) {
                                    val res = target.host.deleteBot(target.bot.id, keepSessions = true)
                                    if (res.isFailure) {
                                        onToast(res.exceptionOrNull()?.message ?: KettuStrings.t("Couldn’t clean up Bots"))
                                        return@launch
                                    }
                                }
                                onDismiss()
                            } finally {
                                working = false
                            }
                        }
                    },
                shape = RoundedCornerShape(12.dp),
                color = colors.danger.copy(alpha = if (deleteInteractive || working) 1f else 0.42f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (working) {
                        DotMatrix(size = 14.dp, color = Color.White, animated = true)
                    } else {
                        Text(
                            text = deleteLabel,
                            style = KettuType.button.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                        )
                    }
                }
            }

            KettuButton(
                text = KettuStrings.t("Keep all & dismiss reminder"),
                style = KettuButtonStyle.Subtle,
                enabled = !working,
                onClick = {
                    working = true
                    scope.launch {
                        try {
                            val grouped = items.groupBy { it.host.id }
                            grouped.values.forEach { group ->
                                val host = group.firstOrNull()?.host ?: return@forEach
                                host.dismissIdleBots(group.map { it.bot.id })
                            }
                            onDismiss()
                        } finally {
                            working = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
        }
    }
}

// ============================================================================
// 3. Stable 2-line HomeProjectRow & Edit-order row
// ============================================================================

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeProjectRowItem(
    item: HomeProject,
    several: Boolean,
    nowMs: Long,
    openedSwipeKey: String?,
    onOpenedSwipeKeyChange: (String?) -> Unit,
    onOpen: () -> Unit,
    onNewSession: () -> Unit,
    onMarkAllRead: () -> Unit,
    onOpenPanel: (SessionPanelKind) -> Unit,
    onCustomizeIcon: () -> Unit,
    onRemoveProject: () -> Unit,
) {
    val colors = Palette.colors
    val haptic = LocalHapticFeedback.current
    val hostState = item.hostState
    val visual = hostState.effectiveLinkVisual(nowMs)
    val online = visual == HostLinkVisual.Online
    val offline = visual == HostLinkVisual.Offline
    val line = item.line
    val waits = line is HomeProject.Line.Waiting
    val runs = line is HomeProject.Line.Running
    val unread = line is HomeProject.Line.Unread

    var contextMenuOpen by remember(item.id) { mutableStateOf(false) }

    val trailingSwipe = if (item.hasUnread) {
        listOf(
            SwipeRowAction(
                icon = KettuIcon.CheckDouble,
                label = KettuStrings.t("Mark as read"),
                backgroundColor = colors.control,
                onClick = onMarkAllRead,
            ),
        )
    } else {
        emptyList()
    }

    SwipeRevealRow(
        itemKey = "proj_${item.id}",
        openedKey = openedSwipeKey,
        onOpenedKeyChange = onOpenedSwipeKeyChange,
        trailingActions = trailingSwipe,
        contentBackground = colors.app,
        idleBackground = colors.app,
    ) { isRevealed, close ->
        Box {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = {
                            if (isRevealed || openedSwipeKey != null) {
                                close()
                                onOpenedSwipeKeyChange(null)
                            } else {
                                onOpen()
                            }
                        },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            contextMenuOpen = true
                        },
                    )
                    .alpha(if (offline) 0.48f else 1f)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // ProjectTile with corner AskDot / TypingDotsCapsule
                Box {
                    ProjectTile(project = item.project, size = 38.dp)
                    if (waits) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 3.dp, y = (-3).dp)
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(colors.app),
                            contentAlignment = Alignment.Center,
                        ) {
                            AttentionDot(size = 8.dp)
                        }
                    }
                    if (runs) {
                        TypingDotsCapsule(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .offset(x = 6.dp, y = 4.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    // Line 1: Project name + relative time + unread dot
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = item.displayName,
                            style = KettuType.rowTitle.copy(
                                fontWeight = if (unread || waits) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (item.updatedAt > 0.0) {
                            val clockText = if (waits || runs) {
                                formatShortAgo(item.updatedAt, nowMs)
                            } else {
                                formatRelativeClock(item.updatedAt, nowMs)
                            }
                            Text(
                                text = clockText,
                                style = KettuType.facts.tabular,
                                color = colors.ink3,
                            )
                        }
                        if (unread) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(colors.control),
                            )
                        }
                    }

                    // Line 2: Priority state line + trailing host name when viewing All hosts
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            HomeProjectSecondLine(
                                item = item,
                                line = line,
                                visual = visual,
                                several = several,
                                nowMs = nowMs,
                            )
                        }
                        if (several) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                HostSystemIcon(
                                    system = hostState.platform,
                                    size = 11.dp,
                                    tint = colors.ink3,
                                )
                                Text(
                                    text = hostState.name,
                                    style = KettuType.facts,
                                    color = colors.ink3,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // Long-press project context menu
            DropdownMenu(
                expanded = contextMenuOpen,
                onDismissRequest = { contextMenuOpen = false },
            ) {
                DropdownMenuItem(
                    text = { Text(KettuStrings.t("New session"), style = KettuType.rowTitle.copy(fontSize = 14.5.sp), color = colors.ink) },
                    leadingIcon = { KettuIconView(icon = KettuIcon.NewSession, size = 16.dp, tint = colors.ink) },
                    enabled = online && item.project?.missing != true,
                    onClick = {
                        contextMenuOpen = false
                        onNewSession()
                    },
                )
                DropdownMenuItem(
                    text = { Text(KettuStrings.t("Mark all as read"), style = KettuType.rowTitle.copy(fontSize = 14.5.sp), color = colors.ink) },
                    leadingIcon = { KettuIconView(icon = KettuIcon.CheckDouble, size = 16.dp, tint = colors.ink) },
                    enabled = item.hasUnread,
                    onClick = {
                        contextMenuOpen = false
                        onMarkAllRead()
                    },
                )
                if (item.project != null) {
                    HorizontalDivider(thickness = 0.5.dp, color = colors.line)
                    if (item.panelSession != null) {
                        DropdownMenuItem(
                            text = { Text(KettuStrings.t("Files"), style = KettuType.rowTitle.copy(fontSize = 14.5.sp), color = colors.ink) },
                            leadingIcon = { KettuIconView(icon = KettuIcon.Folder, size = 16.dp, tint = colors.ink) },
                            enabled = online,
                            onClick = {
                                contextMenuOpen = false
                                onOpenPanel(SessionPanelKind.Files)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(KettuStrings.t("Changes"), style = KettuType.rowTitle.copy(fontSize = 14.5.sp), color = colors.ink) },
                            leadingIcon = { KettuIconView(icon = KettuIcon.Branch, size = 16.dp, tint = colors.ink) },
                            enabled = online,
                            onClick = {
                                contextMenuOpen = false
                                onOpenPanel(SessionPanelKind.Changes)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(KettuStrings.t("Artifacts"), style = KettuType.rowTitle.copy(fontSize = 14.5.sp), color = colors.ink) },
                            leadingIcon = { KettuIconView(icon = KettuIcon.Artifacts, size = 16.dp, tint = colors.ink) },
                            enabled = online,
                            onClick = {
                                contextMenuOpen = false
                                onOpenPanel(SessionPanelKind.Artifacts)
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(KettuStrings.t("Customize icon…"), style = KettuType.rowTitle.copy(fontSize = 14.5.sp), color = colors.ink) },
                        leadingIcon = { KettuIconView(icon = KettuIcon.Paint, size = 16.dp, tint = colors.ink) },
                        enabled = online,
                        onClick = {
                            contextMenuOpen = false
                            onCustomizeIcon()
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = colors.line)
                    DropdownMenuItem(
                        text = { Text(KettuStrings.t("Remove project…"), style = KettuType.rowTitle.copy(fontSize = 14.5.sp), color = colors.danger) },
                        leadingIcon = { KettuIconView(icon = KettuIcon.Trash, size = 16.dp, tint = colors.danger) },
                        enabled = online,
                        onClick = {
                            contextMenuOpen = false
                            onRemoveProject()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeProjectSecondLine(
    item: HomeProject,
    line: HomeProject.Line,
    visual: HostLinkVisual,
    several: Boolean,
    nowMs: Long,
) {
    val colors = Palette.colors
    when {
        visual == HostLinkVisual.Connecting -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                ConnectionStatusDot(state = visual, size = 7.dp)
                Text(
                    text = KettuStrings.tf("Connecting to %@…", item.hostState.name),
                    style = KettuType.facts,
                    color = colors.ink3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        several && visual == HostLinkVisual.Offline -> {
            Text(
                text = KettuStrings.tf("%@ is offline", item.hostState.name),
                style = KettuType.facts,
                color = colors.ink3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        else -> when (line) {
            is HomeProject.Line.Waiting -> {
                val count = line.nodes.sumOf { maxOf(1, it.requestsCount) }
                val title = line.nodes.first().waitingTitle
                Text(
                    text = if (count == 1) {
                        KettuStrings.tf("Waiting · %@", title)
                    } else {
                        KettuStrings.tf("%d waiting · %@", count, title)
                    },
                    style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
                    color = colors.att,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            is HomeProject.Line.Running -> {
                if (line.nodes.size == 1) {
                    val node = line.nodes.first()
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (node.task != null) {
                            WorkflowSegmentedRing(
                                steps = node.task.toSegmentStates(),
                                size = 13.dp,
                                strokeWidth = 2.dp,
                            )
                            val activeStep = node.task.steps.firstOrNull { it.state == StepState.RUNNING }?.name
                            val text = if (!activeStep.isNullOrBlank()) {
                                "${node.title} · $activeStep"
                            } else {
                                node.title
                            }
                            Text(
                                text = text,
                                style = KettuType.facts,
                                color = colors.ink2,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            val summary = node.runningSession
                            if (summary != null) {
                                AgentMark(agentId = summary.agentId, size = 14.dp)
                                val plan = summary.activeRunPlan()
                                val text = if (plan != null) {
                                    "${summary.displayTitle} · ${plan.number}/${plan.total}"
                                } else {
                                    summary.displayTitle
                                }
                                Text(
                                    text = text,
                                    style = KettuType.facts,
                                    color = colors.ink2,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                } else {
                    val titles = line.nodes.joinToString(", ") { it.runningSession?.displayTitle ?: it.title }
                    Text(
                        text = KettuStrings.tf("%d running · %@", line.nodes.size, titles),
                        style = KettuType.facts,
                        color = colors.ink2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            is HomeProject.Line.Stopped -> {
                val summary = line.summary
                val limit = summary.lastTurn?.limit
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    KettuIconView(icon = KettuIcon.Alert, size = 13.dp, tint = colors.danger)
                    val text = if (summary.lastTurn?.reason == LastTurn.Reason.LIMIT) {
                        val label = limit?.label?.takeIf { it.isNotBlank() } ?: KettuStrings.t("Subscription plan")
                        val reset = limit?.resetsAt?.let { formatLimitResetShort(it, nowMs) }
                        if (reset != null) {
                            "${KettuStrings.tf("%@ limit", label)} · $reset"
                        } else {
                            KettuStrings.tf("%@ limit reached", label)
                        }
                    } else {
                        KettuStrings.tf("Failed · %@", summary.displayTitle)
                    }
                    Text(
                        text = text,
                        style = KettuType.facts,
                        color = colors.danger,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            is HomeProject.Line.Unread -> {
                HomeProjectNodeLine(node = line.node, color = colors.ink2)
            }
            is HomeProject.Line.Latest -> {
                HomeProjectNodeLine(node = line.node, color = colors.ink3)
            }
            HomeProject.Line.Empty -> {
                Text(
                    text = KettuStrings.t("No sessions yet"),
                    style = KettuType.facts,
                    color = colors.faint,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun HomeProjectNodeLine(
    node: HomeNode,
    color: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (node.task != null) {
            WorkflowSegmentedRing(
                steps = node.task.toSegmentStates(),
                size = 13.dp,
                strokeWidth = 2.dp,
            )
        } else if (node.session != null) {
            AgentMark(agentId = node.session.agentId, size = 14.dp)
        }
        Text(
            text = node.title,
            style = KettuType.facts,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HomeProjectEditRow(
    item: HomeProject,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    hint: String?,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    val colors = Palette.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ProjectTile(project = item.project, size = 36.dp)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = item.displayName,
                style = KettuType.rowTitle,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (hint != null) {
                Text(text = hint, style = KettuType.facts, color = colors.ink3)
            }
        }
        if (hint == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(colors.subtle)
                        .alpha(if (canMoveUp) 1f else 0.3f)
                        .clickable(enabled = canMoveUp, onClick = onMoveUp),
                    contentAlignment = Alignment.Center,
                ) {
                    KettuIconView(icon = KettuIcon.ChevronUp, size = 14.dp, tint = colors.ink)
                }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(colors.subtle)
                        .alpha(if (canMoveDown) 1f else 0.3f)
                        .clickable(enabled = canMoveDown, onClick = onMoveDown),
                    contentAlignment = Alignment.Center,
                ) {
                    KettuIconView(icon = KettuIcon.ChevronDown, size = 14.dp, tint = colors.ink)
                }
            }
        }
    }
}

@Composable
private fun HomeEmptyCard(
    hasHosts: Boolean,
    onNewSession: () -> Unit,
    onAddComputer: () -> Unit,
) {
    val colors = Palette.colors
    KettuCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KettuIconView(icon = KettuIcon.Sessions, size = 28.dp, tint = colors.ink3)
            Text(
                text = if (hasHosts) KettuStrings.t("Start your first session") else KettuStrings.t("No computers paired yet"),
                style = KettuType.rowTitle,
                color = colors.ink,
                textAlign = TextAlign.Center,
            )
            Text(
                text = if (hasHosts) {
                    KettuStrings.t("Pick a project or start a scratch session to get going.")
                } else {
                    KettuStrings.t("Pair a Mac, Linux, or Windows computer running Kettu to control its sessions here.")
                },
                style = KettuType.facts,
                color = colors.ink3,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(4.dp))
            KettuButton(
                text = if (hasHosts) KettuStrings.t("New session") else KettuStrings.t("Add a computer"),
                icon = KettuIcon.Plus,
                style = KettuButtonStyle.Primary,
                onClick = if (hasHosts) onNewSession else onAddComputer,
            )
        }
    }
}
