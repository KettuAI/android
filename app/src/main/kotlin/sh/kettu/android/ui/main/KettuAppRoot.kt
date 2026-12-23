package sh.kettu.android.ui.main
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset
import sh.kettu.android.ui.common.KeptPage
import sh.kettu.android.ui.common.LocalKeptPages
import sh.kettu.android.ui.common.rememberKeptPages
import sh.kettu.android.ui.common.ProvideThreadRefs
import sh.kettu.android.ui.common.rememberLast
import sh.kettu.android.ui.common.rememberTopSafeInsetDp
import sh.kettu.android.ui.common.takesStrayKeys
import sh.kettu.android.ui.common.topSafeInsetPadding
import androidx.activity.BackEventCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppPhase
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.AppSection
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.NewSessionTarget
import sh.kettu.android.app.SessionPanelKind
import sh.kettu.android.app.SessionRef
import sh.kettu.android.app.YouSubPage
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuProtectedSurface
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.LocalLanguageVersion
import sh.kettu.android.theme.Palette
import sh.kettu.android.theme.ThemeBackgroundLayer
import sh.kettu.kit.model.KettuThemeBackgroundRegion
import sh.kettu.android.ui.board.BoardPanelScreen
import sh.kettu.android.ui.board.ModelRequestsPanelScreen
import sh.kettu.android.ui.board.SubSessionsPanelScreen
import sh.kettu.android.ui.bots.BotPanelScreen
import sh.kettu.android.ui.changes.ChangesPanelScreen
import sh.kettu.android.ui.common.GlassButton
import sh.kettu.android.ui.common.BarSpec
import sh.kettu.android.ui.common.KettuOverlayHost
import sh.kettu.android.ui.common.Motion
import sh.kettu.android.ui.common.bottomSafeWithImePadding
import sh.kettu.android.ui.common.LocalSplitLayout
import sh.kettu.android.ui.home.SelectSessionsPage
import sh.kettu.android.ui.home.shownProjectBotIds
import sh.kettu.android.ui.common.AlertDialog
import sh.kettu.android.ui.common.ApkInstallDialogHost
import sh.kettu.android.ui.common.AppUpdateDialogHost
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuCard
import sh.kettu.android.ui.common.KettuToastBar
import sh.kettu.android.ui.common.LocalDustCoordinator
import sh.kettu.android.ui.common.LocalKettuHazeState
import sh.kettu.android.ui.common.LocalTopBarOverlayPadding
import sh.kettu.android.ui.common.LocalTopBarScrollReporter
import sh.kettu.android.ui.common.ModalBottomSheet
import sh.kettu.android.ui.common.PHONE_TOP_BAR_HEIGHT_DP
import sh.kettu.android.ui.common.RowDustHostOverlay
import sh.kettu.android.ui.common.bottomSafeInsetPadding
import sh.kettu.android.ui.common.closesOpenSwipe
import sh.kettu.android.ui.common.collectSliceAsState
import sh.kettu.android.ui.common.kettuHazeSource
import sh.kettu.android.ui.common.rememberDustCoordinator
import sh.kettu.android.ui.common.rememberKettuHazeState
import sh.kettu.android.ui.files.FilesPanelScreen
import sh.kettu.android.ui.home.HomeScreen
import sh.kettu.android.ui.hosts.PairingRequestSheetHost
import sh.kettu.android.ui.live.BrowserLiveScreen
import sh.kettu.android.ui.live.ComputerLiveScreen
import sh.kettu.android.ui.live.SurfaceInitialFocus
import sh.kettu.android.ui.live.SurfacesPanelScreen
import sh.kettu.android.ui.newsession.NewSessionScreen
import sh.kettu.android.ui.overview.OverviewDetailScreen
import sh.kettu.android.ui.overview.OverviewScreen
import sh.kettu.android.ui.plugins.PluginPanelScreen
import sh.kettu.android.ui.requests.FloatingRequestBar
import sh.kettu.android.ui.requests.RequestSheetHost
import sh.kettu.android.ui.requests.RequestStoreObserver
import sh.kettu.android.ui.search.SearchScreen
import sh.kettu.android.ui.session.LocalSessionActionBridge
import sh.kettu.android.ui.session.SessionActionBridge
import sh.kettu.android.ui.session.SessionScreen
import sh.kettu.android.ui.settings.YouScreen
import sh.kettu.android.ui.settings.YouSubPageScreen
import sh.kettu.android.ui.swarm.SwarmPanelScreen
import sh.kettu.android.ui.welcome.WelcomeScreen
import sh.kettu.android.ui.workbench.SessionWorkbenchArtifactsPane
import sh.kettu.android.ui.workbench.SessionWorkbenchContent
import sh.kettu.android.ui.workbench.SessionWorkbenchSheet
import sh.kettu.android.ui.workbench.WorkbenchPanel
import sh.kettu.android.ui.workbench.WorkbenchSessionAction
import sh.kettu.android.ui.workbench.toSessionPanelKind
import sh.kettu.kit.core.KettuJson

private fun emptyBackStacks(): SnapshotStateMap<AppSection, List<AppRoute>> =
    mutableStateMapOf<AppSection, List<AppRoute>>().apply { AppSection.entries.forEach { put(it, emptyList()) } }

/** Each tab's pages, kept for a recreated activity, as after a font size change, and a process death. */
private val BackStacksSaver = Saver<SnapshotStateMap<AppSection, List<AppRoute>>, String>(
    save = { KettuJson.encodeToString<Map<AppSection, List<AppRoute>>>(it.toMap()) },
    restore = { saved ->
        // Pages another build saved and this one can't read start over at each tab's first page.
        val stacks = runCatching { KettuJson.decodeFromString<Map<String, List<AppRoute>>>(saved) }.getOrNull().orEmpty()
        emptyBackStacks().apply {
            stacks.forEach { (name, stack) -> AppSection.saved(name)?.let { if (stack.isNotEmpty()) put(it, stack) } }
        }
    },
)

/**
 * The window's root: each tab's back stack, system back, links from outside, and what stands over
 * every page, such as toasts, drawers and the request sheet. Narrow windows get the tabs at the
 * bottom, wide ones the list beside the page.
 */
@Composable
fun KettuAppRoot(
    app: AppModel,
    activity: AppCompatActivity,
) {
    val langVersion = LocalLanguageVersion.current
    val _langGuard = langVersion
    val ui by app.state.collectAsState()
    val crashNotice by app.crashReports.notice.collectAsState()
    val pendingRoute by app.pendingRoute.collectAsState()
    val pendingExternalNav by app.pendingExternalNav.collectAsState()
    val dustCoordinator = rememberDustCoordinator()
    val sessionActionBridge = remember { SessionActionBridge() }
    val colors = Palette.colors

    // 为 4 个主 Tab 各自维护独立的返回栈
    val backStacks = rememberSaveable(saver = BackStacksSaver) { emptyBackStacks() }

    // What the pages hold stands above both layouts, which share nothing themselves.
    val kept = rememberKeptPages(activity)
    val openPages = openPages(backStacks)
    kept.open(openPages)
    SideEffect { kept.closeOthers(openPages) }

    val currentStack = backStacks[ui.section].orEmpty()
    val activeRoute = currentStack.lastOrNull()
    val tabRootInFront = ui.phase == AppPhase.Main && activeRoute == null

    // Keep AppModel synchronized with current back stacks for ExternalNavigationPlanner warm-launch preservation.
    LaunchedEffect(
        ui.section,
        backStacks[AppSection.Home],
        backStacks[AppSection.Library],
        backStacks[AppSection.Routines],
        backStacks[AppSection.Computers],
    ) {
        app.updateActiveNavigationSnapshot(backStacks.toMap())
    }

    val routeReadsRequests = ui.phase == AppPhase.Main && (
        tabRootInFront ||
            activeRoute is AppRoute.Project ||
            activeRoute is AppRoute.NoProject ||
            activeRoute is AppRoute.Overview
        )
    RequestStoreObserver(
        app = app,
        isMainPhase = ui.phase == AppPhase.Main,
        readingRequests = routeReadsRequests,
    )

    // 使用 remember 稳定顶层导航回调，避免每次 AppUiState 刷新都生成新 lambda 引发子树重组
    val pushRoute: (AppRoute) -> Unit = remember(app, backStacks) {
        { route: AppRoute ->
            val sec = app.state.value.section
            val stack = backStacks[sec].orEmpty()
            if (stack.lastOrNull() != route) {
                backStacks[sec] = stack + route
            }
        }
    }

    val popRouteIfNonEmpty: () -> Boolean = remember(app, backStacks) {
        {
            val sec = app.state.value.section
            val stack = backStacks[sec].orEmpty()
            if (stack.isEmpty()) {
                false
            } else {
                backStacks[sec] = stack.dropLast(1)
                true
            }
        }
    }

    val popRoute: () -> Unit = remember(popRouteIfNonEmpty) {
        {
            popRouteIfNonEmpty()
        }
    }

    val selectSection: (AppSection) -> Unit = remember(app, backStacks) {
        { targetSection: AppSection ->
            if (app.state.value.section == targetSection) {
                // 再次点击当前 Tab 返回该 Tab 根目录
                backStacks[targetSection] = emptyList()
            } else {
                app.setSection(targetSection)
            }
        }
    }

    val clearStack: () -> Unit = remember(app, backStacks) {
        {
            val sec = app.state.value.section
            backStacks[sec] = emptyList()
        }
    }

    val replaceStack: (AppSection, List<AppRoute>) -> Unit = remember(app, backStacks) {
        { targetSection: AppSection, stack: List<AppRoute> ->
            if (app.state.value.section != targetSection) {
                app.setSection(targetSection)
            }
            backStacks[targetSection] = stack
        }
    }

    var tabletRequestBarVisible by remember { mutableStateOf(false) }

    // Handle contextual external navigation stacks planned by ExternalNavigationPlanner.
    LaunchedEffect(pendingExternalNav?.id) {
        val cmd = pendingExternalNav ?: return@LaunchedEffect
        if (ui.phase == AppPhase.Welcome) {
            app.finishWelcome()
        }
        app.setSection(cmd.section)
        backStacks[cmd.section] = cmd.stack
        app.consumePendingExternalNav()
    }

    // 响应外部深链或通知快捷跳转
    LaunchedEffect(pendingRoute) {
        val target = pendingRoute ?: return@LaunchedEffect
        if (ui.phase == AppPhase.Welcome && target !is AppRoute.Pairing) {
            app.finishWelcome()
        }
        if (target is AppRoute.Session) {
            app.consumePendingRoute()
            app.openExternalSession(target.ref.hostId, target.ref.sessionId)
            return@LaunchedEffect
        }
        if (target is AppRoute.Task) {
            app.consumePendingRoute()
            app.openExternalTask(target.ref.hostId, target.ref.taskId)
            return@LaunchedEffect
        }
        pushRoute(target)
        app.consumePendingRoute()
    }

    // A note with something to undo stays 5 seconds, any other 2.6.
    LaunchedEffect(ui.toast?.id) {
        val t = ui.toast ?: return@LaunchedEffect
        val durationMs = if (t.actionLabel != null && t.onAction != null) 5000L else 2600L
        delay(durationMs)
        if (app.state.value.toast?.id == t.id) {
            app.dismissToast()
        }
    }

    // Android 14+ 预测性返回手势状态容器：120Hz 拖拽直接写入状态供 graphicsLayer 零重组读取；
    // 松手提交后保留进度直到 PhoneMainShell 重组接管为 Pop 转场并在 SideEffect 中按手势 ID 清理，
    // 防止提前清零在提交当帧触发单帧回弹闪屏。
    val predictiveBackState = remember { PredictiveBackGestureState() }
    val backCancelScope = rememberCoroutineScope()
    var backCancelJob by remember { mutableStateOf<Job?>(null) }

    PredictiveBackHandler(
        enabled = ui.phase == AppPhase.Main && currentStack.isNotEmpty(),
    ) { progressFlow ->
        backCancelJob?.cancel()
        backCancelJob = null
        val gestureId = predictiveBackState.onGestureStart()
        try {
            progressFlow.collect { event ->
                predictiveBackState.onGestureProgress(
                    progress = event.progress,
                    swipeEdge = event.swipeEdge,
                )
            }
            predictiveBackState.onGestureCommit()
            if (!popRouteIfNonEmpty()) {
                predictiveBackState.finishGestureCleanup(gestureId)
            }
        } catch (e: CancellationException) {
            val startProgress = predictiveBackState.progressState.floatValue
            val edge = predictiveBackState.swipeEdgeState.intValue
            if (startProgress > 0.02f && edge != BackEventCompat.EDGE_RIGHT) {
                backCancelJob = backCancelScope.launch {
                    try {
                        animate(
                            initialValue = startProgress,
                            targetValue = 0f,
                            animationSpec = PushPopTransitionSpring,
                        ) { value, _ ->
                            if (predictiveBackState.activeGestureId == gestureId) {
                                predictiveBackState.progressState.floatValue = value.coerceIn(0f, 1f)
                            }
                        }
                    } finally {
                        predictiveBackState.finishGestureCleanup(gestureId)
                    }
                }
            } else {
                predictiveBackState.finishGestureCleanup(gestureId)
            }
            throw e
        }
    }

    LaunchedEffect(ui.section, currentStack) {
        if (backCancelJob?.isActive == true) {
            backCancelJob?.cancel()
            backCancelJob = null
        }
    }

    // Standard back handling on non-home root tabs.
    BackHandler(enabled = ui.phase == AppPhase.Main && currentStack.isEmpty() && ui.section != AppSection.Home) {
        app.setSection(AppSection.Home)
    }

    CompositionLocalProvider(
        LocalDustCoordinator provides dustCoordinator,
        LocalSessionActionBridge provides sessionActionBridge,
        LocalKeptPages provides kept,
    ) {
    KettuOverlayHost {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.app)
            .closesOpenSwipe(),
    ) {
        if (ui.phase == AppPhase.Welcome) {
            KettuProtectedSurface {
                WelcomeScreen(app = app, activity = activity)
            }
        } else {
            ThemeBackgroundLayer(region = KettuThemeBackgroundRegion.WINDOW)
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isTablet = resolveTabletLayoutMode(maxWidth) != TabletLayoutMode.Compact
                kept.layout = isTablet

                if (isTablet) {
                    SideEffect { predictiveBackState.resetImmediate() }
                    TabletMainShell(
                        app = app,
                        activity = activity,
                        availableWidth = maxWidth,
                        section = ui.section,
                        hostFilter = ui.hostFilter,
                        hosts = ui.hosts,
                        currentStack = currentStack,
                        sessionActionBridge = sessionActionBridge,
                        onSelectSection = selectSection,
                        onNavigate = pushRoute,
                        onReplaceStack = replaceStack,
                        onBack = popRoute,
                        onClearStack = clearStack,
                        onRequestBarVisibleChanged = { tabletRequestBarVisible = it },
                    )
                } else {
                    SideEffect { tabletRequestBarVisible = false }
                    PhoneMainShell(
                        app = app,
                        activity = activity,
                        section = ui.section,
                        hostFilter = ui.hostFilter,
                        hosts = ui.hosts,
                        currentStack = currentStack,
                        predictiveBackState = predictiveBackState,
                        onSelectSection = selectSection,
                        onNavigate = pushRoute,
                        onBack = popRoute,
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = ui.phase == AppPhase.Main && ui.selectingSessions,
            enter = slideInVertically(Motion.drawerOpen()) { it },
            exit = slideOutVertically(Motion.drawerClose()) { it },
        ) {
            val pairs = ui.hosts.map { it to it.state.collectAsState().value }
            SelectSessionsPage(
                app = app,
                hosts = pairs.filter { it.first.id == ui.hostFilter }.ifEmpty { pairs },
                shownBotIds = shownProjectBotIds(pairs.map { it.second }),
                onClose = { app.setSelectingSessions(false) },
            )
        }

        // Global swipeable RequestSheet pager answering pending requests from every paired computer.
        if (ui.phase == AppPhase.Main) {
            RequestSheetHost(
                app = app,
                canStayOpen = tabRootInFront || activeRoute is AppRoute.Overview || tabletRequestBarVisible,
                onNavigate = pushRoute,
            )
        }

        // Over the bars at the bottom of a tab's first page, and over the keyboard anywhere.
        val toastRoom = if (tabRootInFront) rememberBottomBarRoom(app, rememberTabsAtBottom()) else 0.dp
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .then(if (tabRootInFront) Modifier else Modifier.bottomSafeWithImePadding(minBottomWhenNoNavBar = 10.dp))
                .padding(start = 16.dp, end = 16.dp, bottom = toastRoom + 12.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            // While it fades it is drawn as one picture, which has to be large enough for the shadow.
            val room = with(LocalDensity.current) { TOAST_SHADOW_ROOM.roundToPx() }
            AnimatedVisibility(
                visible = ui.toast != null,
                modifier = Modifier.reachingOut(TOAST_SHADOW_ROOM),
                enter = slideInVertically { (it - room * 2) / 2 } + fadeIn(),
                exit = slideOutVertically { (it - room * 2) / 2 } + fadeOut(),
            ) {
                // Still drawn while it leaves, when there is none any more.
                rememberLast(ui.toast)?.let { toast ->
                    KettuToastBar(
                        toast = toast,
                        onDismiss = { app.dismissToast() },
                        modifier = Modifier.padding(TOAST_SHADOW_ROOM).widthIn(max = 520.dp),
                    )
                }
            }
        }

        // 崩溃报告提示横幅（隔离 barHeightDp 订阅，常态无崩溃提示时零监听、零根部重组）
        CrashReportBannerOverlay(
            app = app,
            visible = ui.phase == AppPhase.Main && activeRoute == null && crashNotice,
            onSend = remember(pushRoute) { { pushRoute(AppRoute.PhoneReport(includeCrash = true)) } },
            onDismiss = remember(app) { { app.crashReports.closeNotice() } },
            modifier = Modifier.align(Alignment.BottomCenter),
        )

        // 全局应用内在线更新对话框（支持下载进度、SHA-256 校验与系统安装权限引导）
        AppUpdateDialogHost(updater = app.updater)

        // Global downloaded APK install action / permission guidance / error dialog host.
        ApkInstallDialogHost(apkInstaller = app.apkInstaller)

        // Global same-account discovery pairing approval sheet above all tabs and overlays.
        PairingRequestSheetHost(app = app, activity = activity)

        // Global host action error alert isolated so host streaming updates never recompose KettuAppRoot.
        HostActionErrorDialogHost(hosts = ui.hosts)

        // Full-screen touch-passthrough dust particle dissolve overlay.
        RowDustHostOverlay(coordinator = dustCoordinator)
    }
    }
    }
}

/** How far a note's shadow reaches: its blur and its offset. */
private val TOAST_SHADOW_ROOM = 44.dp

/** Lets the content be [by] larger on every side than the place it takes. */
private fun Modifier.reachingOut(by: Dp): Modifier = layout { measurable, constraints ->
    val extra = by.roundToPx() * 2
    val placeable = measurable.measure(constraints.offset(extra, extra))
    val width = constraints.constrainWidth(placeable.width - extra)
    val height = constraints.constrainHeight(placeable.height - extra)
    layout(width, height) { placeable.place((width - placeable.width) / 2, (height - placeable.height) / 2) }
}

@Composable
private fun CrashReportBannerOverlay(
    app: AppModel,
    visible: Boolean,
    onSend: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = rememberBottomBarRoom(app, rememberTabsAtBottom()) + 12.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) {
            CrashReportBanner(
                onSend = onSend,
                onDismiss = onDismiss,
            )
        }
    }
}

@Composable
private fun HostActionErrorDialogHost(hosts: List<HostModel>) {
    val colors = Palette.colors
    // 仅订阅每台主机的 actionError 切片，避免流式会话刷新触发此弹窗宿主重组
    val hostErrors = hosts.map { host ->
        val slice by host.state.collectSliceAsState { it.actionError }
        host to slice
    }
    val firstActionError = remember(hostErrors) {
        hostErrors.firstOrNull { !it.second.isNullOrBlank() }
    }
    if (firstActionError != null) {
        val (errHost, errMessage) = firstActionError
        AlertDialog(
            onDismissRequest = { errHost.clearActionError() },
            containerColor = colors.card,
            title = {
                Text(
                    text = KettuStrings.t("Something went wrong"),
                    style = KettuType.navTitle,
                    color = colors.ink,
                )
            },
            text = {
                SelectionContainer {
                    Text(
                        text = errMessage.orEmpty(),
                        style = KettuType.body,
                        color = colors.ink2,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { errHost.clearActionError() }) {
                    Text(KettuStrings.t("OK"), color = colors.control)
                }
            },
        )
    }
}

// ============================================================================
// Phone main shell: real 2-layer push/pop parallax + Android 14+ predictive back
// + overlaid scroll-glass top bar + spring-animated sliding tab dock
// ============================================================================

/** 单次手机端 2 层导航转场实例，独占独立 [anim] 与 [visualSource] 防止结束置空时发生单帧回弹闪屏。 */
private class ActivePhoneTransition(
    val id: Int,
    val kind: PhoneTransitionKind,
    val underlay: PhoneNavEntry,
    val overlay: PhoneNavEntry,
    val initialProgress: Float,
) {
    val anim = Animatable(initialProgress)
    val visualSource = PhoneLayerVisualSource.Transition(progressProvider = { anim.value })
}

/** 跨组合保存已稳定导航栈与待提交清理信息，避免在组合体中写入多余 MutableState 触发二次重组。 */
private class PhoneNavSettledState(
    var section: AppSection,
    var stack: List<AppRoute>,
) {
    var transitionCounter: Int = 0
    var pendingCleanupGestureId: Int? = null
    var pendingResetImmediate: Boolean = false
}

private val PushPopTransitionSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 560f,
)

@Composable
private fun PhoneMainShell(
    app: AppModel,
    activity: AppCompatActivity,
    section: AppSection,
    hostFilter: String?,
    hosts: List<HostModel>,
    currentStack: List<AppRoute>,
    predictiveBackState: PredictiveBackGestureState,
    onSelectSection: (AppSection) -> Unit,
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
) {
    val colors = Palette.colors
    val saveableStateHolder = rememberSaveableStateHolder()

    val settledState = remember { PhoneNavSettledState(section = section, stack = currentStack) }
    var activeTransition by remember { mutableStateOf<ActivePhoneTransition?>(null) }

    // 在 currentStack 变化的同一组合帧同步启动 Push/Pop 转场，避免等待 LaunchedEffect 产生 1 帧闪烁。
    if (section != settledState.section) {
        settledState.section = section
        settledState.stack = currentStack
        settledState.pendingCleanupGestureId = null
        settledState.pendingResetImmediate = true
        activeTransition = null
    } else if (currentStack != settledState.stack) {
        val prevTop = phoneTopNavEntry(section, settledState.stack)
        val nextTop = phoneTopNavEntry(section, currentStack)
        val committedBack = predictiveBackState.pendingCommit
        if (committedBack != null) {
            settledState.pendingCleanupGestureId = committedBack.gestureId
        }
        val transition = if (currentStack.size < settledState.stack.size) {
            val initialProgress = if (committedBack != null) {
                predictiveCommitStartProgress(committedBack.progress, committedBack.swipeEdge)
            } else {
                1f
            }
            ActivePhoneTransition(
                id = ++settledState.transitionCounter,
                kind = PhoneTransitionKind.Pop,
                underlay = nextTop,
                overlay = prevTop,
                initialProgress = initialProgress,
            )
        } else {
            ActivePhoneTransition(
                id = ++settledState.transitionCounter,
                kind = PhoneTransitionKind.Push,
                underlay = prevTop,
                overlay = nextTop,
                initialProgress = 0f,
            )
        }
        // 一次弹出多层路由时，清理中间被跳过页面的已保存状态。
        if (currentStack.size + 1 < settledState.stack.size) {
            for (idx in currentStack.size until settledState.stack.lastIndex) {
                saveableStateHolder.removeState(
                    PhoneNavEntry.Route(section, idx, settledState.stack[idx]).stateKey,
                )
            }
        }
        settledState.stack = currentStack
        activeTransition = transition
    }

    // 组合提交生效后再清理预测性返回手势进度：此时新转场层已绑定 tr.visualSource，不再读取手势进度。
    SideEffect {
        if (settledState.pendingResetImmediate) {
            settledState.pendingResetImmediate = false
            settledState.pendingCleanupGestureId = null
            predictiveBackState.resetImmediate()
        } else {
            val cleanupId = settledState.pendingCleanupGestureId
            if (cleanupId != null) {
                settledState.pendingCleanupGestureId = null
                predictiveBackState.finishGestureCleanup(cleanupId)
            }
        }
    }

    LaunchedEffect(activeTransition?.id) {
        val tr = activeTransition ?: return@LaunchedEffect
        try {
            when (tr.kind) {
                PhoneTransitionKind.Push -> tr.anim.animateTo(
                    targetValue = 1f,
                    animationSpec = PushPopTransitionSpring,
                )
                PhoneTransitionKind.Pop -> tr.anim.animateTo(
                    targetValue = 0f,
                    animationSpec = PushPopTransitionSpring,
                )
            }
            if (tr.kind == PhoneTransitionKind.Pop) {
                saveableStateHolder.removeState(tr.overlay.stateKey)
            }
            // tr.anim.value 已定格在目标端点（Pop 为 0f、Push 为 1f）；即便 Draw 先于下一帧重组执行，
            // 旧图层直接读取 tr.visualSource 也不会再回弹到 progress = 1f 引发闪屏。
            if (activeTransition?.id == tr.id) {
                activeTransition = null
            }
        } catch (e: CancellationException) {
            // 若 Pop 动画被后续导航打断，仍清理已离栈页面的保存状态避免状态滞留。
            if (tr.kind == PhoneTransitionKind.Pop && tr.overlay.stateKey != TAB_ROOT_STATE_KEY) {
                val stillInStack = settledState.stack.indices.any { idx ->
                    PhoneNavEntry.Route(settledState.section, idx, settledState.stack[idx]).stateKey == tr.overlay.stateKey
                }
                if (!stillInStack) {
                    saveableStateHolder.removeState(tr.overlay.stateKey)
                }
            }
            throw e
        }
    }

    val isPredictiveDragging by remember(currentStack, predictiveBackState) {
        derivedStateOf {
            currentStack.isNotEmpty() && shouldShowPredictiveBackLayer(
                progress = predictiveBackState.progressState.floatValue,
                swipeEdge = predictiveBackState.swipeEdgeState.intValue,
            )
        }
    }

    val layers = remember(activeTransition, isPredictiveDragging, section, currentStack, predictiveBackState) {
        val tr = activeTransition
        buildPhoneRenderLayers(
            transitionUnderlay = tr?.underlay,
            transitionOverlay = tr?.overlay,
            transitionVisualSource = tr?.visualSource,
            isPredictiveDragging = isPredictiveDragging,
            section = section,
            currentStack = currentStack,
            predictiveVisualSource = predictiveBackState.visualSource,
        )
    }

    val isDark = colors.isDark
    // 用普通 Box + onSizeChanged 取代全屏 BoxWithConstraints（SubcomposeLayout），
    // 容器宽度仅在 graphicsLayer 阶段读取，实现零重组测量。
    val containerWidthPxState = remember { mutableFloatStateOf(1f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.app)
            .takesStrayKeys()
            .onSizeChanged { size ->
                val w = size.width.toFloat().coerceAtLeast(1f)
                if (containerWidthPxState.floatValue != w) {
                    containerWidthPxState.floatValue = w
                }
            },
    ) {
        layers.forEach { layer ->
            // 在滑动覆盖层左侧边缘绘制羽化投影，显式绑定独立 key 与该层专属 visualSource。
            if (layer.role == PhoneLayerRole.Overlay) {
                key("edge_shadow:${layer.entry.stateKey}") {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(14.dp)
                            .graphicsLayer {
                                val v = resolvePhoneLayerVisuals(layer.visualSource, isDark)
                                alpha = v.edgeShadowAlpha
                                translationX = v.overlayOffsetFraction * containerWidthPxState.floatValue - size.width
                            }
                            .background(PhoneTransitionEdgeShadowBrush),
                    )
                }
            }

            key(layer.entry.stateKey) {
                // 所有角色保持统一的 graphicsLayer + background 修饰链，避免转场起止瞬间
                // 频繁增删 RenderNode 引发硬件图层与 Haze 背景模糊重绘闪烁。
                val layerModifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        when (layer.role) {
                            PhoneLayerRole.Active -> {
                                translationX = 0f
                                scaleX = 1f
                                scaleY = 1f
                                alpha = 1f
                            }
                            PhoneLayerRole.Underlay -> {
                                val v = resolvePhoneLayerVisuals(layer.visualSource, isDark)
                                translationX = v.underlayOffsetFraction * size.width
                                scaleX = 1f
                                scaleY = 1f
                                alpha = 1f
                            }
                            PhoneLayerRole.Overlay -> {
                                val v = resolvePhoneLayerVisuals(layer.visualSource, isDark)
                                translationX = v.overlayOffsetFraction * size.width + v.overlayOffsetDp.dp.toPx()
                                scaleX = v.overlayScale
                                scaleY = v.overlayScale
                                alpha = v.overlayAlpha
                            }
                        }
                    }
                    .background(colors.app)

                Box(modifier = layerModifier) {
                    saveableStateHolder.SaveableStateProvider(layer.entry.stateKey) {
                        when (val entry = layer.entry) {
                            is PhoneNavEntry.TabRoot -> PhoneTabRootContent(
                                app = app,
                                section = entry.section,
                                hostFilter = hostFilter,
                                saveableStateHolder = saveableStateHolder,
                                onSelectSection = onSelectSection,
                                onNavigate = onNavigate,
                            )
                            is PhoneNavEntry.Route -> KeptPage(entry.stateKey) {
                                RouteDispatcher(
                                    app = app,
                                    route = entry.route,
                                    activity = activity,
                                    onBack = onBack,
                                    onNavigate = onNavigate,
                                )
                            }
                        }
                    }

                    // 转场或侧滑拖拽期间压暗底层页面并屏蔽误触，同样只读取该层专属 visualSource。
                    if (layer.role == PhoneLayerRole.Underlay) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .drawBehind {
                                    val scrimAlpha = resolvePhoneLayerVisuals(layer.visualSource, isDark).underlayScrimAlpha
                                    if (scrimAlpha > 0.001f) {
                                        drawRect(color = Color.Black.copy(alpha = scrimAlpha))
                                    }
                                }
                                .pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            awaitPointerEvent().changes.forEach { it.consume() }
                                        }
                                    }
                                },
                        )
                    }
                }
            }
        }
    }
}

private val PhoneTransitionEdgeShadowBrush = Brush.horizontalGradient(
    0f to Color.Transparent,
    0.45f to Color.Black.copy(alpha = 0.14f),
    0.78f to Color.Black.copy(alpha = 0.48f),
    1f to Color.Black,
)

@Composable
private fun PhoneTabRootContent(
    app: AppModel,
    section: AppSection,
    hostFilter: String?,
    saveableStateHolder: SaveableStateHolder,
    onSelectSection: (AppSection) -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val colors = Palette.colors
    val hazeState = rememberKettuHazeState()
    val topBarScrolledBySection = remember { mutableStateMapOf<AppSection, Boolean>() }
    // 为每个 Tab 记忆化独立的滚动上报回调，避免每次重组新建 lambda 导致子页面 LaunchedEffect 反复取消重启
    val scrollReportersBySection = remember(topBarScrolledBySection) {
        AppSection.entries.associateWith { targetSection ->
            { scrolled: Boolean ->
                if (topBarScrolledBySection[targetSection] != scrolled) {
                    topBarScrolledBySection[targetSection] = scrolled
                }
            }
        }
    }
    val currentScrollReporter = scrollReportersBySection.getValue(section)
    val onNewSession = remember(onNavigate, hostFilter) {
        { onNavigate(AppRoute.NewSession(NewSessionTarget(hostId = hostFilter))) }
    }

    val barScroll = rememberBarScroll(section)
    val ground = if (section == AppSection.Computers) colors.desk else colors.app
    val statusBarTop = rememberTopSafeInsetDp()
    val topBarOverlayPadding = statusBarTop + PHONE_TOP_BAR_HEIGHT_DP.dp

    CompositionLocalProvider(
        LocalKettuHazeState provides hazeState,
        LocalTopBarOverlayPadding provides topBarOverlayPadding,
        LocalTopBarScrollReporter provides currentScrollReporter,
        LocalTabBarShown provides true,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.app),
        ) {
            // Scrollable primary tab body: sibling to top bar and bottom dock so Haze samples live blur.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(barScroll)
                    .kettuHazeSource(hazeState),
            ) {
                AnimatedContent(
                    targetState = section,
                    transitionSpec = {
                        val forward = targetState >= initialState
                        val direction = if (forward) 1 else -1
                        val enter = fadeIn(
                            animationSpec = tween(durationMillis = 190, easing = FastOutSlowInEasing),
                        ) + slideInHorizontally(
                            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                            initialOffsetX = { (it * 0.045f * direction).roundToInt() },
                        )
                        val exit = fadeOut(
                            animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
                        ) + slideOutHorizontally(
                            animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
                            targetOffsetX = { (-it * 0.03f * direction).roundToInt() },
                        )
                        enter togetherWith exit using SizeTransform(clip = false)
                    },
                    label = "primaryTabTransition",
                ) { activeSection ->
                    CompositionLocalProvider(
                        LocalTopBarScrollReporter provides scrollReportersBySection.getValue(activeSection),
                    ) {
                        saveableStateHolder.SaveableStateProvider("tab_content:${activeSection.name}") {
                            KeptPage(tabPage(activeSection)) {
                                TabRootPage(
                                    app = app,
                                    section = activeSection,
                                    onNavigate = onNavigate,
                                )
                            }
                        }
                    }
                }
            }

            Box(Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
                TabTopBarMask(
                    scrolled = { topBarScrolledBySection[section] == true },
                    ground = ground,
                )
                KeptPage(BAR_PAGE) {
                    TabTopBar(app = app, home = section == AppSection.Home, onNavigate = onNavigate)
                }
            }

            RootTabs(
                app = app,
                section = section,
                scroll = barScroll,
                ground = ground,
                onSelect = onSelectSection,
                onNewSession = onNewSession,
                onOpenOverview = { onNavigate(AppRoute.Overview) },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

// ============================================================================
// Tablet adaptive 3-column shell (W1 TabletAdaptiveShell + W3 SessionWorkbenchPane)
// ============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TabletMainShell(
    app: AppModel,
    activity: AppCompatActivity,
    availableWidth: Dp,
    section: AppSection,
    hostFilter: String?,
    hosts: List<HostModel>,
    currentStack: List<AppRoute>,
    sessionActionBridge: SessionActionBridge,
    onSelectSection: (AppSection) -> Unit,
    onNavigate: (AppRoute) -> Unit,
    onReplaceStack: (AppSection, List<AppRoute>) -> Unit,
    onBack: () -> Unit,
    onClearStack: () -> Unit,
    onRequestBarVisibleChanged: (Boolean) -> Unit,
) {
    val colors = Palette.colors
    val mode = resolveTabletLayoutMode(availableWidth)
    val workbenchState = rememberTabletWorkbenchState()
    val saveableStateHolder = rememberSaveableStateHolder()

    val topRoute = currentStack.lastOrNull()
    val newSessionRoute = topRoute as? AppRoute.NewSession
    val detailRoute = if (newSessionRoute != null) {
        currentStack.dropLast(1).lastOrNull()
    } else {
        topRoute
    }

    val showingYouSidebar = detailRoute is AppRoute.You ||
        detailRoute is AppRoute.YouPage ||
        detailRoute is AppRoute.Language ||
        detailRoute is AppRoute.ThemeLibrary

    val isFullScreenArtifact = detailRoute is AppRoute.Artifact || detailRoute is AppRoute.RemoteDesktop
    val hasDetailRoute = detailRoute != null

    val activeSessionRef = when (detailRoute) {
        is AppRoute.Session -> detailRoute.ref
        is AppRoute.RoutineRun -> SessionRef(detailRoute.runRef.hostId, detailRoute.runRef.sessionId)
        else -> null
    }

    val column3Context: TabletColumn3Context = when (detailRoute) {
        is AppRoute.Session -> {
            val host = app.hostById(detailRoute.ref.hostId)
            val summary = host?.sessionSummary(detailRoute.ref.sessionId)
            TabletColumn3Context.Session(
                ref = detailRoute.ref,
                title = summary?.title,
                waitingRequestCount = summary?.permissionCount ?: 0,
            )
        }
        is AppRoute.RoutineRun -> {
            val ref = SessionRef(detailRoute.runRef.hostId, detailRoute.runRef.sessionId)
            val host = app.hostById(ref.hostId)
            val summary = host?.sessionSummary(ref.sessionId)
            TabletColumn3Context.Session(
                ref = ref,
                title = detailRoute.runRef.routineName.ifBlank { summary?.title.orEmpty() },
                waitingRequestCount = summary?.permissionCount ?: 0,
            )
        }
        is AppRoute.BotPage -> {
            val hostState = app.hostById(detailRoute.hostId)?.state?.value
            val botName = hostState?.bot(detailRoute.botId)?.name
            TabletColumn3Context.Bot(
                hostId = detailRoute.hostId,
                botId = detailRoute.botId,
                name = botName,
                hostName = hostState?.name,
            )
        }
        is AppRoute.BotChat -> {
            val hostState = app.hostById(detailRoute.hostId)?.state?.value
            val botName = hostState?.bot(detailRoute.botId)?.name
            TabletColumn3Context.Bot(
                hostId = detailRoute.hostId,
                botId = detailRoute.botId,
                name = botName,
                hostName = hostState?.name,
            )
        }
        is AppRoute.Overview -> TabletColumn3Context.None
        else -> TabletColumn3Context.None
    }

    val showDockedColumn3 = shouldDockTabletColumn3(mode, isFullScreenArtifact) &&
        workbenchState.isOpen &&
        column3Context !is TabletColumn3Context.None
    val showsDockedSidebar = shouldDockTabletSidebar(
        mode = mode,
        sidebarOpenWide = workbenchState.sidebarOpenWide,
        column3DockedOpen = showDockedColumn3,
        isFullScreenArtifact = isFullScreenArtifact,
    )
    val showsPrimaryInDetail = shouldShowPrimaryInDetail(
        hasDetailRoute = hasDetailRoute,
        showsDockedSidebar = showsDockedSidebar,
        selectedSection = section,
    )
    val sidebarShowsYou = showingYouSidebar && showsDockedSidebar
    val showMediumDrawer = mode == TabletLayoutMode.Medium && workbenchState.sidebarOpenMedium
    val effectiveDetailStack = if (newSessionRoute != null) currentStack.dropLast(1) else currentStack
    val detailPage = detailRoute?.let { PhoneNavEntry.Route(section, effectiveDetailStack.lastIndex, it).stateKey }.orEmpty()
    val detailHasBack = if (sidebarShowsYou) {
        detailRoute is AppRoute.Language || detailRoute is AppRoute.ThemeLibrary
    } else {
        effectiveDetailStack.size > 1
    }

    SideEffect {
        val requestBarShown = !isFullScreenArtifact && (
            (showsDockedSidebar && !sidebarShowsYou) ||
                showsPrimaryInDetail ||
                (showMediumDrawer && hasDetailRoute)
            )
        onRequestBarVisibleChanged(requestBarShown)
    }

    val closeYouFlow: () -> Unit = remember(section, currentStack, onReplaceStack, onClearStack) {
        {
            val youIndex = currentStack.indexOfLast { it is AppRoute.You }
            if (youIndex >= 0) {
                onReplaceStack(section, currentStack.take(youIndex))
            } else {
                onClearStack()
            }
        }
    }

    val selectSectionFromSidebar: (AppSection) -> Unit = remember(
        section,
        onSelectSection,
        onReplaceStack,
        workbenchState,
        mode,
    ) {
        { targetSection ->
            if (targetSection == section) {
                onReplaceStack(targetSection, emptyList())
            } else {
                onSelectSection(targetSection)
            }
            workbenchState.closeSidebarIfMedium(mode)
        }
    }

    val navigateFromSidebar: (AppRoute) -> Unit = remember(
        section,
        currentStack,
        sidebarShowsYou,
        onReplaceStack,
        workbenchState,
        mode,
    ) {
        { route ->
            val targetSection = if (sidebarShowsYou || route is AppRoute.You || route is AppRoute.NewSession) {
                section
            } else {
                AppSection.Home
            }
            val baseStack = if (targetSection == section) currentStack else emptyList()
            val nextStack = resolveTabletSidebarNavigationStack(
                currentStack = baseStack,
                route = route,
                sidebarShowsYou = sidebarShowsYou,
            )
            onReplaceStack(targetSection, nextStack)
            workbenchState.closeSidebarIfMedium(mode)
        }
    }

    val openNewSession: () -> Unit = remember(onNavigate, hostFilter) {
        { onNavigate(AppRoute.NewSession(NewSessionTarget(hostId = hostFilter))) }
    }

    val openNewSessionFromSidebar: () -> Unit = remember(openNewSession, workbenchState, mode) {
        {
            workbenchState.closeSidebarIfMedium(mode)
            openNewSession()
        }
    }

    // Intercept system back for tablet overlays (lowest to highest priority).
    BackHandler(enabled = mode == TabletLayoutMode.Medium && workbenchState.isOpen && column3Context !is TabletColumn3Context.None) {
        workbenchState.close()
    }
    BackHandler(enabled = showMediumDrawer) {
        workbenchState.sidebarOpenMedium = false
    }
    BackHandler(enabled = workbenchState.shortcutsSheetOpen) {
        workbenchState.closeShortcuts()
    }

    val shortcutHandlers = remember(
        openNewSession,
        onNavigate,
        onBack,
        workbenchState,
        mode,
        activeSessionRef,
        sessionActionBridge,
    ) {
        TabletKeyboardShortcutHandlers(
            newSession = openNewSession,
            search = { onNavigate(AppRoute.Search) },
            openYou = {
                if (canDockTwoColumns(mode)) {
                    workbenchState.setSidebarOpen(mode, true)
                }
                onNavigate(AppRoute.You)
            },
            goBack = onBack,
            closeOrLeave = {
                when {
                    workbenchState.shortcutsSheetOpen -> workbenchState.closeShortcuts()
                    mode == TabletLayoutMode.Medium && workbenchState.sidebarOpenMedium -> workbenchState.sidebarOpenMedium = false
                    workbenchState.isOpen -> workbenchState.close()
                    else -> onBack()
                }
            },
            stopActiveSession = {
                if (workbenchState.shortcutsSheetOpen) {
                    workbenchState.closeShortcuts()
                } else {
                    sessionActionBridge.stopTurn?.invoke()
                }
            },
            findInSession = { sessionActionBridge.openFind?.invoke() },
            jumpToMessage = { sessionActionBridge.openOutline?.invoke() },
            toggleSideChat = { sessionActionBridge.openSideChat?.invoke() },
            toggleTerminal = {
                if (activeSessionRef != null) {
                    if (workbenchState.isOpen && workbenchState.selectedPanel == SessionPanelKind.Terminal) {
                        workbenchState.close()
                    } else {
                        workbenchState.open(SessionPanelKind.Terminal)
                    }
                }
            },
            newTerminal = {
                if (activeSessionRef != null) {
                    workbenchState.open(SessionPanelKind.Terminal)
                }
            },
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalSplitLayout provides showsDockedSidebar) {
        TabletAdaptiveShell(
            availableWidth = availableWidth,
            selectedSection = section,
            hasDetailRoute = hasDetailRoute,
            detailHasBack = detailHasBack,
            onSelectSection = selectSectionFromSidebar,
            onNewSession = openNewSession,
            isFullScreenArtifact = isFullScreenArtifact,
            showingYouSidebar = showingYouSidebar,
            column3Context = column3Context,
            workbenchState = workbenchState,
            workbenchAttention = (column3Context as? TabletColumn3Context.Session)?.waitingRequestCount?.let { it > 0 } == true,
            shortcutHandlers = shortcutHandlers,
            onSideChat = { sessionActionBridge.openSideChat?.invoke() },
            onOutline = { sessionActionBridge.openOutline?.invoke() },
            onFindInSession = { sessionActionBridge.openFind?.invoke() },
            onSessionInfo = { sessionActionBridge.openSessionInfo?.invoke() },
            sidebarRequestBar = {
                FloatingRequestBar(app = app, visible = true, onOpenOverview = { navigateFromSidebar(AppRoute.Overview) })
            },
            sidebarContent = {
                if (sidebarShowsYou) {
                    YouScreen(
                        app = app,
                        activity = activity,
                        onBack = closeYouFlow,
                        onNavigate = navigateFromSidebar,
                    )
                } else {
                    TabletSidebarPane(
                        app = app,
                        selectedSection = section,
                        beside = detailRoute,
                        docked = showsDockedSidebar,
                        saveableStateHolder = saveableStateHolder,
                        onSelectSection = selectSectionFromSidebar,
                        onNewSession = openNewSessionFromSidebar,
                        onNavigate = navigateFromSidebar,
                    )
                }
            },
            primaryDetailContent = {
                TabletPrimarySectionPane(
                    app = app,
                    section = section,
                    saveableStateHolder = saveableStateHolder,
                    stateKeyPrefix = "tablet_primary",
                    showsDockedSidebar = showsDockedSidebar,
                    showRequestBar = !showsDockedSidebar,
                    onNewSession = openNewSession,
                    onNavigate = onNavigate,
                )
            },
            detailContent = {
                KeptPage(detailPage) {
                when (detailRoute) {
                    null -> Unit
                    is AppRoute.You -> if (showsDockedSidebar) {
                        YouSubPageScreen(
                            app = app,
                            activity = activity,
                            page = YouSubPage.Account,
                            onBack = closeYouFlow,
                            onNavigate = onNavigate,
                        )
                    } else {
                        YouScreen(
                            app = app,
                            activity = activity,
                            onBack = onBack,
                            onNavigate = onNavigate,
                        )
                    }
                    else -> RouteDispatcher(
                        app = app,
                        route = detailRoute,
                        activity = activity,
                        onBack = onBack,
                        onNavigate = onNavigate,
                    )
                }
                }
            },
            workbenchGridContent = { ref, onOpenPanel ->
                val host = app.hostById(ref.hostId)
                if (host != null) {
                    val summary = host.sessionSummary(ref.sessionId)
                    val title = summary?.title?.takeIf { it.isNotBlank() } ?: KettuStrings.t("Session")
                    SessionWorkbenchContent(
                        app = app,
                        host = host,
                        sessionRef = ref,
                        title = title,
                        showHeader = false,
                        onSelectPanel = { panel ->
                            when (panel) {
                                is WorkbenchPanel.PluginPanel -> workbenchState.openPluginPanel(panel.panelId)
                                else -> panel.toSessionPanelKind()?.let(onOpenPanel)
                            }
                        },
                        onSelectAction = { action -> dispatchWorkbenchSessionAction(action, sessionActionBridge) },
                        onOpenMarketplace = { onNavigate(AppRoute.Marketplace(host.id)) },
                        onClose = { workbenchState.close() },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            },
            workbenchPanelContent = { ref, panelKind ->
                val host = app.hostById(ref.hostId)
                if (host != null) {
                    val hostUi by host.state.collectAsState()
                    val summary = host.sessionSummary(ref.sessionId)
                    val sessionModel = remember(host.id, ref.sessionId) { host.sessionModel(ref.sessionId) }
                    val sessionUi by sessionModel.state.collectAsState()
                    val projectPath = summary?.folder
                        ?: sessionUi.sessionView?.projectPath
                        ?: hostUi.projects.firstOrNull()?.path
                        ?: ""
                    val backToGrid = { workbenchState.backToGrid() }
                    when (panelKind) {
                        SessionPanelKind.Files -> FilesPanelScreen(
                            app = app,
                            host = host,
                            projectPath = projectPath,
                            onBack = backToGrid,
                            onNavigate = onNavigate,
                            sessionRef = ref,
                            embedded = true,
                        )
                        SessionPanelKind.Changes -> ChangesPanelScreen(
                            app = app,
                            host = host,
                            projectPath = projectPath,
                            onBack = backToGrid,
                            onNavigate = onNavigate,
                            sessionRef = ref,
                            embedded = true,
                        )
                        SessionPanelKind.Terminal -> SurfacesPanelScreen(
                            app = app,
                            host = host,
                            sessionRef = ref,
                            onBack = backToGrid,
                            initialFocus = SurfaceInitialFocus.Terminal,
                            embedded = true,
                        )
                        SessionPanelKind.Browser -> BrowserLiveScreen(
                            app = app,
                            host = host,
                            sessionRef = ref,
                            onBack = backToGrid,
                            embedded = true,
                        )
                        SessionPanelKind.Devices -> SurfacesPanelScreen(
                            app = app,
                            host = host,
                            sessionRef = ref,
                            onBack = backToGrid,
                            initialFocus = SurfaceInitialFocus.Device,
                            embedded = true,
                        )
                        SessionPanelKind.Computer -> ComputerLiveScreen(
                            app = app,
                            host = host,
                            sessionRef = ref,
                            onBack = backToGrid,
                            embedded = true,
                        )
                        SessionPanelKind.Board -> BoardPanelScreen(
                            app = app,
                            host = host,
                            sessionRef = ref,
                            onBack = backToGrid,
                            onNavigate = onNavigate,
                            embedded = true,
                        )
                        SessionPanelKind.SubSessions -> SubSessionsPanelScreen(
                            app = app,
                            host = host,
                            sessionRef = ref,
                            onBack = backToGrid,
                            onNavigate = onNavigate,
                            embedded = true,
                        )
                        SessionPanelKind.Requests -> ModelRequestsPanelScreen(
                            app = app,
                            host = host,
                            sessionRef = ref,
                            onBack = backToGrid,
                            embedded = true,
                        )
                        SessionPanelKind.Artifacts -> SessionWorkbenchArtifactsPane(
                            app = app,
                            host = host,
                            sessionRef = ref,
                            projectPath = projectPath,
                            onBack = backToGrid,
                            onNavigate = onNavigate,
                            embedded = true,
                        )
                        SessionPanelKind.Swarm -> SwarmPanelScreen(
                            app = app,
                            host = host,
                            sessionRef = ref,
                            onBack = backToGrid,
                            onNavigate = onNavigate,
                            embedded = true,
                        )
                    }
                }
            },
            workbenchPluginPanelContent = { ref, panelId ->
                val host = app.hostById(ref.hostId)
                if (host != null) {
                    val hostUi by host.state.collectAsState()
                    val summary = host.sessionSummary(ref.sessionId)
                    val sessionModel = remember(host.id, ref.sessionId) { host.sessionModel(ref.sessionId) }
                    val sessionUi by sessionModel.state.collectAsState()
                    val projectPath = summary?.folder
                        ?: sessionUi.sessionView?.projectPath
                        ?: hostUi.projects.firstOrNull()?.path
                        ?: ""
                    val backToGrid = { workbenchState.backToGrid() }
                    PluginPanelScreen(
                        app = app,
                        host = host,
                        panelId = panelId,
                        onBack = backToGrid,
                        sessionRef = ref,
                        projectPath = projectPath,
                        onOpenPluginSettings = { pid -> onNavigate(AppRoute.PluginHome(host.id, pid)) },
                        onRemovedFromWorkbench = backToGrid,
                        embedded = true,
                    )
                }
            },
            botColumnContent = { hostId, botId, tab ->
                val host = app.hostById(hostId)
                if (host != null) {
                    BotPanelScreen(
                        app = app,
                        host = host,
                        botId = botId,
                        section = tab,
                        onNavigate = onNavigate,
                        onBack = { workbenchState.close() },
                        embedded = true,
                    )
                }
            },
            overviewDetailContent = { sel ->
                OverviewDetailScreen(
                    app = app,
                    hostId = sel.hostId,
                    parentId = sel.parentId,
                    onBack = { workbenchState.close() },
                    onNavigate = onNavigate,
                    embedded = true,
                )
            },
        )
        }

        // Centered 640dp New Session modal sheet on tablets (matching g14-tablet / TABLET_NEW_SESSION_SHEET_MAX_WIDTH).
        if (newSessionRoute != null) {
            ModalBottomSheet(
                onDismissRequest = onBack,
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                sheetMaxWidth = TABLET_NEW_SESSION_SHEET_MAX_WIDTH,
                containerColor = colors.app,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(680.dp),
                ) {
                    KeptPage(PhoneNavEntry.Route(section, currentStack.lastIndex, newSessionRoute).stateKey) {
                        NewSessionScreen(
                            app = app,
                            target = newSessionRoute.target,
                            onBack = onBack,
                            onNavigate = { next ->
                                onBack()
                                onNavigate(next)
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * The list beside the page on wide windows, and the drawer that holds it on narrower ones: the
 * same bar as on a phone with New session at its end, the tabs as rows, and Home's list.
 */
@Composable
private fun TabletSidebarPane(
    app: AppModel,
    selectedSection: AppSection,
    beside: AppRoute?,
    docked: Boolean,
    saveableStateHolder: SaveableStateHolder,
    onSelectSection: (AppSection) -> Unit,
    onNewSession: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val colors = Palette.colors
    val hazeState = rememberKettuHazeState()
    var scrolled by remember { mutableStateOf(false) }
    val scrollReporter = remember { { next: Boolean -> if (scrolled != next) scrolled = next } }
    val waiting = rememberWaitingTabs(app)

    CompositionLocalProvider(
        LocalKettuHazeState provides hazeState,
        LocalTopBarOverlayPadding provides rememberTopSafeInsetDp() + PHONE_TOP_BAR_HEIGHT_DP.dp,
        LocalTopBarScrollReporter provides scrollReporter,
    ) {
        Box(Modifier.fillMaxSize().background(colors.app)) {
            Box(Modifier.fillMaxSize().kettuHazeSource(hazeState)) {
                ThemeBackgroundLayer(
                    region = KettuThemeBackgroundRegion.SIDEBAR,
                    fallbackRegion = KettuThemeBackgroundRegion.WINDOW,
                )
                saveableStateHolder.SaveableStateProvider("tablet_sidebar:sessions") {
                    KeptPage(if (docked) tabPage(AppSection.Home) else DRAWER_PAGE) {
                        HomeScreen(
                            app = app,
                            onNavigate = onNavigate,
                            transparentBackground = true,
                            beside = beside,
                            topHeaderContent = {
                                TabletSidebarSectionRows(
                                    selectedSection = selectedSection,
                                    waiting = waiting,
                                    onSelectSection = onSelectSection,
                                )
                            },
                        )
                    }
                }
            }
            Box(Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
                TabTopBarMask(scrolled = { scrolled }, ground = colors.app)
                KeptPage(if (docked) BAR_PAGE else DRAWER_PAGE) {
                    TabTopBar(app = app, home = true, onNavigate = onNavigate) { NewSessionGlassButton(onNewSession) }
                }
            }
        }
    }
}

@Composable
private fun NewSessionGlassButton(onClick: () -> Unit) {
    GlassButton(KettuIcon.NewSession, KettuStrings.t("New session"), onClick = onClick)
}

/**
 * A tab's first page where no other page is open. Beside the list its bar has the sidebar button
 * alone; without the list it has all a phone's has, New session, and the request bar.
 */
@Composable
private fun TabletPrimarySectionPane(
    app: AppModel,
    section: AppSection,
    saveableStateHolder: SaveableStateHolder,
    stateKeyPrefix: String,
    showsDockedSidebar: Boolean,
    showRequestBar: Boolean,
    onNewSession: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val colors = Palette.colors
    val hazeState = rememberKettuHazeState()
    val scrolledTabs = remember { mutableStateMapOf<AppSection, Boolean>() }
    val reporters = remember(scrolledTabs) {
        AppSection.entries.associateWith { tab ->
            { scrolled: Boolean -> if (scrolledTabs[tab] != scrolled) scrolledTabs[tab] = scrolled }
        }
    }
    val toggle = LocalTabletSidebarToggle.current
    val sidebarOpen = LocalTabletSidebarOpen.current

    CompositionLocalProvider(
        LocalKettuHazeState provides hazeState,
        LocalTopBarOverlayPadding provides rememberTopSafeInsetDp() + PHONE_TOP_BAR_HEIGHT_DP.dp,
        LocalTopBarScrollReporter provides reporters.getValue(section),
    ) {
        Box(Modifier.fillMaxSize().background(colors.app)) {
            Box(Modifier.fillMaxSize().kettuHazeSource(hazeState)) {
                saveableStateHolder.SaveableStateProvider("$stateKeyPrefix:${section.name}") {
                    KeptPage(tabPage(section)) { TabRootPage(app = app, section = section, onNavigate = onNavigate) }
                }
            }
            Box(Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
                TabTopBarMask(
                    scrolled = { scrolledTabs[section] == true },
                    ground = if (section == AppSection.Computers) colors.desk else colors.app,
                )
                if (showsDockedSidebar) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .topSafeInsetPadding()
                            .height(PHONE_TOP_BAR_HEIGHT_DP.dp)
                            .padding(horizontal = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (toggle != null) TabletSidebarToggleButton(isOpen = sidebarOpen, onClick = toggle)
                    }
                } else {
                    KeptPage(BAR_PAGE) {
                        TabTopBar(
                            app = app,
                            home = section == AppSection.Home,
                            onNavigate = onNavigate,
                            leading = {
                                if (toggle != null) TabletSidebarToggleButton(isOpen = sidebarOpen, onClick = toggle)
                            },
                        ) { NewSessionGlassButton(onNewSession) }
                    }
                }
            }
            if (showRequestBar) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .bottomSafeInsetPadding(minBottomWhenNoNavBar = 10.dp)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    FloatingRequestBar(
                        app = app,
                        visible = true,
                        onOpenOverview = { onNavigate(AppRoute.Overview) },
                        modifier = Modifier.widthIn(max = BarSpec.RequestBarMaxWidth),
                    )
                }
            }
        }
    }
}

private fun dispatchWorkbenchSessionAction(
    action: WorkbenchSessionAction,
    bridge: SessionActionBridge?,
) {
    when (action) {
        WorkbenchSessionAction.SideChat -> bridge?.openSideChat?.invoke()
        WorkbenchSessionAction.Outline -> bridge?.openOutline?.invoke()
        WorkbenchSessionAction.FindInSession -> bridge?.openFind?.invoke()
        WorkbenchSessionAction.SessionInfo -> bridge?.openSessionInfo?.invoke()
    }
}

private fun navigateFromWorkbenchPanel(
    panel: WorkbenchPanel,
    hostId: String,
    sessionRef: SessionRef,
    projectPath: String,
    onNavigate: (AppRoute) -> Unit,
) {
    when (panel) {
        WorkbenchPanel.Swarm -> onNavigate(AppRoute.SessionPanel(sessionRef, SessionPanelKind.Swarm))
        WorkbenchPanel.Files -> onNavigate(AppRoute.SessionPanel(sessionRef, SessionPanelKind.Files))
        WorkbenchPanel.Changes -> onNavigate(AppRoute.SessionPanel(sessionRef, SessionPanelKind.Changes))
        WorkbenchPanel.Terminal -> onNavigate(AppRoute.SessionPanel(sessionRef, SessionPanelKind.Terminal))
        WorkbenchPanel.Browser -> onNavigate(AppRoute.SessionPanel(sessionRef, SessionPanelKind.Browser))
        WorkbenchPanel.Devices -> onNavigate(AppRoute.SessionPanel(sessionRef, SessionPanelKind.Devices))
        WorkbenchPanel.Computer -> onNavigate(AppRoute.SessionPanel(sessionRef, SessionPanelKind.Computer))
        WorkbenchPanel.Board -> onNavigate(AppRoute.SessionPanel(sessionRef, SessionPanelKind.Board))
        WorkbenchPanel.SubSessions -> onNavigate(AppRoute.SessionPanel(sessionRef, SessionPanelKind.SubSessions))
        WorkbenchPanel.Requests -> onNavigate(AppRoute.SessionPanel(sessionRef, SessionPanelKind.Requests))
        WorkbenchPanel.Artifacts -> onNavigate(AppRoute.SessionPanel(sessionRef, SessionPanelKind.Artifacts))
        is WorkbenchPanel.PluginPanel -> onNavigate(
            AppRoute.PluginPanel(
                hostId = hostId,
                pluginId = panel.panelId.pluginId,
                viewId = panel.panelId.viewId,
                sessionId = sessionRef.sessionId,
                projectPath = projectPath,
            ),
        )
    }
}

// ============================================================================
// 主内容区与全量路由分发
// ============================================================================

@Composable
private fun SessionRouteWithWorkbenchHost(
    app: AppModel,
    host: HostModel,
    sessionRef: SessionRef,
    routineRun: sh.kettu.android.app.RoutineRunRef? = null,
    onBack: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val tabletWorkbench = LocalTabletWorkbenchState.current
    val actionBridge = LocalSessionActionBridge.current
    var phoneWorkbenchOpen by remember(sessionRef) { mutableStateOf(false) }

    val openSwarm: () -> Unit = remember(tabletWorkbench, sessionRef, onNavigate) {
        {
            if (tabletWorkbench != null) {
                tabletWorkbench.open(SessionPanelKind.Swarm)
            } else {
                onNavigate(AppRoute.SessionPanel(sessionRef, SessionPanelKind.Swarm))
            }
        }
    }

    ProvideThreadRefs(app = app, host = host, onNavigate = onNavigate) {
        SessionScreen(
            app = app,
            host = host,
            sessionRef = sessionRef,
            routineRun = routineRun,
            onBack = onBack,
            onNavigate = onNavigate,
            onOpenWorkbench = {
                if (tabletWorkbench != null) {
                    tabletWorkbench.toggle()
                } else {
                    phoneWorkbenchOpen = true
                }
            },
            onOpenSwarm = openSwarm,
        )
    }

    if (phoneWorkbenchOpen && tabletWorkbench == null) {
        val hostUi by host.state.collectAsState()
        val summary = host.sessionSummary(sessionRef.sessionId)
        val sessionModel = remember(host.id, sessionRef.sessionId) { host.sessionModel(sessionRef.sessionId) }
        val sessionUi by sessionModel.state.collectAsState()
        val projectPath = summary?.folder
            ?: sessionUi.sessionView?.projectPath
            ?: hostUi.projects.firstOrNull()?.path
            ?: ""
        val sheetTitle = summary?.title?.takeIf { it.isNotBlank() }
            ?: routineRun?.routineName?.takeIf { it.isNotBlank() }
            ?: KettuStrings.t("Workbench")
        SessionWorkbenchSheet(
            app = app,
            host = host,
            sessionRef = sessionRef,
            title = sheetTitle,
            onSelectPanel = { panel ->
                navigateFromWorkbenchPanel(
                    panel = panel,
                    hostId = host.id,
                    sessionRef = sessionRef,
                    projectPath = projectPath,
                    onNavigate = onNavigate,
                )
            },
            onSelectAction = { action -> dispatchWorkbenchSessionAction(action, actionBridge) },
            onOpenMarketplace = { onNavigate(AppRoute.Marketplace(host.id)) },
            onDismiss = { phoneWorkbenchOpen = false },
        )
    }
}

@Composable
private fun RouteDispatcher(
    app: AppModel,
    route: AppRoute,
    activity: AppCompatActivity,
    onBack: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    when (route) {
        is AppRoute.Session -> {
            val host = remember(route.ref.hostId) { app.hostById(route.ref.hostId) }
            if (host != null) {
                SessionRouteWithWorkbenchHost(
                    app = app,
                    host = host,
                    sessionRef = route.ref,
                    onBack = onBack,
                    onNavigate = onNavigate,
                )
            } else {
                MissingHostFallback(onBack = onBack)
            }
        }
        is AppRoute.RoutineRun -> {
            val host = remember(route.runRef.hostId) { app.hostById(route.runRef.hostId) }
            if (host != null) {
                SessionRouteWithWorkbenchHost(
                    app = app,
                    host = host,
                    sessionRef = SessionRef(route.runRef.hostId, route.runRef.sessionId),
                    routineRun = route.runRef,
                    onBack = onBack,
                    onNavigate = onNavigate,
                )
            } else {
                MissingHostFallback(onBack = onBack)
            }
        }
        is AppRoute.Search -> SearchScreen(
            app = app,
            onBack = onBack,
            onNavigate = onNavigate,
        )
        is AppRoute.Overview -> OverviewScreen(
            app = app,
            onBack = onBack,
            onNavigate = onNavigate,
        )
        is AppRoute.OverviewDetail -> OverviewDetailScreen(
            app = app,
            hostId = route.hostId,
            parentId = route.parentId,
            onBack = onBack,
            onNavigate = onNavigate,
        )
        is AppRoute.NewSession -> NewSessionScreen(
            app = app,
            target = route.target,
            onBack = onBack,
            onNavigate = onNavigate,
        )
        else -> SecondaryRouteHost(
            app = app,
            route = route,
            activity = activity,
            onBack = onBack,
            onNavigate = onNavigate,
        )
    }
}

@Composable
private fun MissingHostFallback(onBack: () -> Unit) {
    val colors = Palette.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.desk)
            .navigationBarsPadding(),
    ) {
        SecondaryTopBar(title = KettuStrings.t("Session"), onBack = onBack)
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = KettuStrings.t("Computer is no longer paired"),
                style = KettuType.body,
                color = colors.ink3,
            )
        }
    }
}

// ============================================================================
// 崩溃报告横幅与生物识别锁屏遮罩
// ============================================================================

@Composable
private fun CrashReportBanner(
    onSend: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Palette.colors
    KettuCard(
        modifier = Modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        borderColor = colors.warning,
        padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KettuIconView(icon = KettuIcon.AlertCircle, size = 18.dp, tint = colors.warning)
            SelectionContainer(modifier = Modifier.weight(1f)) {
                Column {
                    Text(
                        text = KettuStrings.t("Kettu closed unexpectedly last time"),
                        style = KettuType.buttonSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.ink,
                    )
                    Text(
                        text = KettuStrings.t("Send the diagnostic log to help fix it."),
                        style = KettuType.tag,
                        color = colors.ink3,
                    )
                }
            }
            KettuButton(
                text = KettuStrings.t("Report"),
                compact = true,
                onClick = onSend,
            )
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                KettuIconView(icon = KettuIcon.Close, size = 14.dp, tint = colors.faint)
            }
        }
    }
}
