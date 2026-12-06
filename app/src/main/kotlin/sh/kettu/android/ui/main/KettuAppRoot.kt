package sh.kettu.android.ui.main

import androidx.activity.BackEventCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppPhase
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.AppSection
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.NewSessionTarget
import sh.kettu.android.app.SessionRef
import sh.kettu.android.system.BiometricHelper
import sh.kettu.android.theme.KettuBrandIcon
import sh.kettu.android.theme.HostSystemIcon
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.LocalLanguageVersion
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.AlertDialog
import sh.kettu.android.ui.common.AttentionCountBadge
import sh.kettu.android.ui.common.AppUpdateDialogHost
import sh.kettu.android.ui.common.ConnectionStatusDot
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.common.KettuCard
import sh.kettu.android.ui.common.KettuGlassStyle
import sh.kettu.android.ui.common.KettuToastBar
import sh.kettu.android.ui.common.LocalDustCoordinator
import sh.kettu.android.ui.common.LocalKettuHazeState
import sh.kettu.android.ui.common.RowDustHostOverlay
import sh.kettu.android.ui.common.bottomSafeInsetPadding
import sh.kettu.android.ui.common.kettuGlass
import sh.kettu.android.ui.common.kettuHazeSource
import sh.kettu.android.ui.common.kettuPressScale
import sh.kettu.android.ui.common.rememberDustCoordinator
import sh.kettu.android.ui.common.rememberKettuHazeState
import sh.kettu.android.ui.home.HomeScreen
import sh.kettu.android.ui.hosts.PairingRequestSheetHost
import sh.kettu.android.ui.requests.FloatingRequestBar
import sh.kettu.android.ui.requests.RequestSheetHost
import sh.kettu.android.ui.requests.RequestStoreObserver
import sh.kettu.android.ui.newsession.NewSessionScreen
import sh.kettu.android.ui.overview.OverviewDetailScreen
import sh.kettu.android.ui.overview.OverviewScreen
import sh.kettu.android.ui.overview.computeOverviewAttentionCount
import sh.kettu.android.ui.search.SearchScreen
import sh.kettu.android.ui.session.SessionScreen
import sh.kettu.android.ui.welcome.WelcomeScreen
import sh.kettu.kit.account.AccountProfile
import sh.kettu.kit.core.KettuJson

private fun emptyBackStacks(): SnapshotStateMap<AppSection, List<AppRoute>> =
    mutableStateMapOf<AppSection, List<AppRoute>>().apply { AppSection.entries.forEach { put(it, emptyList()) } }

/** Each tab's pages, kept for a recreated activity, as after a font size change, and a process death. */
private val BackStacksSaver = Saver<SnapshotStateMap<AppSection, List<AppRoute>>, String>(
    save = { KettuJson.encodeToString<Map<AppSection, List<AppRoute>>>(it.toMap()) },
    restore = { saved ->
        // Pages another build saved and this one can't read start over at each tab's first page.
        val stacks = runCatching { KettuJson.decodeFromString<Map<AppSection, List<AppRoute>>>(saved) }.getOrNull()
        emptyBackStacks().apply { stacks?.let(::putAll) }
    },
)

/**
 * Kettu Android 全局根入口与外壳（1:1 复刻 iOS MainView.swift + TabTopBar.swift + ComputerMenu.swift）。
 * - 统一管理 4-Tab 独立返回栈、`BackHandler` 返回手势与 `app.pendingRoute` 深链路由
 * - 窄屏（Phone < 720dp）：顶部用户头像/电脑胶囊/总览/搜索顶栏 + 底部悬浮毛玻璃 4-Tab 胶囊栏与独立圆形新建按钮
 * - 宽屏（Tablet >= 720dp）：左侧持久化导航列（4-Tab + 电脑列表 + 新建）+ 右侧内容/分屏详情
 * - 全局覆盖层：实色 ComputerMenuCard 菜单、崩溃报告提示横幅、主机操作错误弹窗、悬浮 KettuToastBar、生物识别锁屏遮罩
 */
@Composable
fun KettuAppRoot(
    app: AppModel,
    activity: AppCompatActivity,
) {
    val langVersion = LocalLanguageVersion.current
    val _langGuard = langVersion
    val ui by app.state.collectAsState()
    val accountStatus by app.account.status.collectAsState()
    val regionSnapshot by app.regionSnapshot.collectAsState()
    val locked by app.lock.locked.collectAsState()
    val crashNotice by app.crashReports.notice.collectAsState()
    val pendingRoute by app.pendingRoute.collectAsState()
    val pendingExternalNav by app.pendingExternalNav.collectAsState()
    val requestState by app.requests.state.collectAsState()
    val dustCoordinator = rememberDustCoordinator()
    val colors = Palette.colors

    // 为 4 个主 Tab 各自维护独立的返回栈
    val backStacks = rememberSaveable(saver = BackStacksSaver) { emptyBackStacks() }

    val currentStack = backStacks[ui.section].orEmpty()
    val activeRoute = currentStack.lastOrNull()
    val tabRootInFront = ui.phase == AppPhase.Main && activeRoute == null

    // Keep AppModel synchronized with current back stacks for ExternalNavigationPlanner warm-launch preservation.
    LaunchedEffect(
        ui.section,
        backStacks[AppSection.Sessions],
        backStacks[AppSection.Artifacts],
        backStacks[AppSection.Routines],
        backStacks[AppSection.Usage],
    ) {
        app.updateActiveNavigationSnapshot(backStacks.toMap())
    }

    // Observe all paired hosts for global RequestStore (routines, pending requests, waiting task views).
    val readingRequests = ui.phase == AppPhase.Main && (
        tabRootInFront ||
            requestState.sheetOpen ||
            activeRoute is AppRoute.Project ||
            activeRoute is AppRoute.NoProject
        )
    RequestStoreObserver(app = app, readingRequests = readingRequests)

    fun pushRoute(route: AppRoute) {
        app.setComputerMenuOpen(false)
        val stack = backStacks[ui.section].orEmpty()
        if (stack.lastOrNull() == route) return
        backStacks[ui.section] = stack + route
    }

    fun popRoute() {
        val stack = backStacks[ui.section].orEmpty()
        if (stack.isNotEmpty()) {
            backStacks[ui.section] = stack.dropLast(1)
        }
    }

    fun selectSection(targetSection: AppSection) {
        app.setComputerMenuOpen(false)
        if (ui.section == targetSection) {
            // 再次点击当前 Tab 返回该 Tab 根目录
            backStacks[targetSection] = emptyList()
        } else {
            app.setSection(targetSection)
        }
    }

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

    // 顶部悬浮 Toast 自动消失（带操作按钮停留 4.5 秒，普通提示停留 2.6 秒）
    LaunchedEffect(ui.toast?.id) {
        val t = ui.toast ?: return@LaunchedEffect
        val durationMs = if (t.actionLabel != null && t.onAction != null) 4500L else 2600L
        delay(durationMs)
        if (app.state.value.toast?.id == t.id) {
            app.dismissToast()
        }
    }

    // Android 14+ 预测性返回手势进度（二级页栈跟手缩放预览；根页自动交还系统展示返回桌面动效）
    var backProgress by remember { mutableFloatStateOf(0f) }
    var backSwipeEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }

    PredictiveBackHandler(
        enabled = ui.phase == AppPhase.Main && currentStack.isNotEmpty(),
    ) { progressFlow ->
        try {
            progressFlow.collect { event ->
                backProgress = event.progress.coerceIn(0f, 1f)
                backSwipeEdge = event.swipeEdge
            }
            backProgress = 0f
            popRoute()
        } catch (e: CancellationException) {
            backProgress = 0f
            throw e
        }
    }

    // 非首页根 Tab 的常规返回键处理
    BackHandler(enabled = ui.phase == AppPhase.Main && currentStack.isEmpty() && ui.section != AppSection.Sessions) {
        app.setSection(AppSection.Sessions)
    }

    // 采集全部主机状态，供顶栏、平板侧栏与错误弹窗复用
    val hostPairs: List<Pair<HostModel, HostUiState>> = ui.hosts.map { it to it.state.collectAsState().value }
    val overviewAttention = remember(hostPairs) { computeOverviewAttentionCount(hostPairs) }
    val firstActionError = remember(hostPairs) {
        hostPairs.firstOrNull { !it.second.actionError.isNullOrBlank() }
    }

    CompositionLocalProvider(LocalDustCoordinator provides dustCoordinator) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.app),
    ) {
        if (ui.phase == AppPhase.Welcome) {
            WelcomeScreen(app = app, activity = activity)
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isTablet = maxWidth >= 720.dp
                val isWideSplit = maxWidth >= 1040.dp

                if (isTablet) {
                    TabletMainShell(
                        app = app,
                        activity = activity,
                        section = ui.section,
                        hostFilter = ui.hostFilter,
                        hostPairs = hostPairs,
                        profile = accountStatus.accountOrNull?.profile,
                        overviewAttention = overviewAttention,
                        activeRoute = activeRoute,
                        wideSplit = isWideSplit,
                        onSelectSection = ::selectSection,
                        onSelectHost = { app.pickComputer(it) },
                        onNavigate = ::pushRoute,
                        onBack = ::popRoute,
                    )
                } else {
                    PhoneMainShell(
                        app = app,
                        activity = activity,
                        section = ui.section,
                        hostFilter = ui.hostFilter,
                        showTabBarLabels = ui.showTabBarLabels,
                        profile = accountStatus.accountOrNull?.profile,
                        overviewAttention = overviewAttention,
                        activeRoute = activeRoute,
                        predictiveBackProgress = backProgress,
                        predictiveBackSwipeEdge = backSwipeEdge,
                        onSelectSection = ::selectSection,
                        onNavigate = ::pushRoute,
                        onBack = ::popRoute,
                    )
                }
            }
        }

        // Global swipeable RequestSheet pager answering pending requests from every paired computer.
        if (ui.phase == AppPhase.Main) {
            RequestSheetHost(
                app = app,
                tabRootInFront = tabRootInFront,
                onNavigate = ::pushRoute,
            )
        }

        // 全局悬浮 Toast：固定在顶部状态栏下方居中弹出，避免遮挡引导页/配对页底部按钮与软键盘
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 10.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            AnimatedVisibility(
                visible = ui.toast != null,
                enter = slideInVertically { -it } + fadeIn(),
                exit = slideOutVertically { -it } + fadeOut(),
            ) {
                ui.toast?.let { toast ->
                    KettuToastBar(
                        toast = toast,
                        onDismiss = { app.dismissToast() },
                        modifier = Modifier.widthIn(max = 520.dp),
                    )
                }
            }
        }

        // 崩溃报告提示横幅（自动上浮在 RequestBar 与底部胶囊栏之上，避免互相遮挡）
        val requestBarLift = if (tabRootInFront) requestState.barHeightDp.dp else 0.dp
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 86.dp + requestBarLift),
            contentAlignment = Alignment.BottomCenter,
        ) {
            AnimatedVisibility(
                visible = ui.phase == AppPhase.Main && activeRoute == null && crashNotice,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
            ) {
                CrashReportBanner(
                    onSend = { pushRoute(AppRoute.PhoneReport(includeCrash = true)) },
                    onDismiss = { app.crashReports.closeNotice() },
                )
            }
        }

        // 全局应用内在线更新对话框（支持下载进度、SHA-256 校验与系统安装权限引导）
        AppUpdateDialogHost(updater = app.updater)

        // Global same-account discovery pairing approval sheet above all tabs and overlays.
        PairingRequestSheetHost(app = app, activity = activity)

        // 主机操作错误统一提示弹窗
        if (firstActionError != null) {
            val (errHost, errState) = firstActionError
            AlertDialog(
                onDismissRequest = { errHost.clearActionError() },
                containerColor = colors.card,
                title = {
                    Text(
                        text = errState.name,
                        style = KettuType.navTitle,
                        color = colors.ink,
                    )
                },
                text = {
                    SelectionContainer {
                        Text(
                            text = errState.actionError.orEmpty(),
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

        // Full-screen touch-passthrough dust particle dissolve overlay.
        RowDustHostOverlay(coordinator = dustCoordinator)
    }
    }
}

// ============================================================================
// 窄屏 Phone 主外壳（统一顶栏 + 内容区 + 底部毛玻璃胶囊栏与圆形新建按钮）
// ============================================================================

@Composable
private fun PhoneMainShell(
    app: AppModel,
    activity: AppCompatActivity,
    section: AppSection,
    hostFilter: String?,
    showTabBarLabels: Boolean,
    profile: AccountProfile?,
    overviewAttention: Int,
    activeRoute: AppRoute?,
    predictiveBackProgress: Float,
    predictiveBackSwipeEdge: Int,
    onSelectSection: (AppSection) -> Unit,
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
) {
    val colors = Palette.colors

    if (activeRoute != null) {
        val progress = predictiveBackProgress.coerceIn(0f, 1f)
        val scale = 1f - progress * 0.06f
        val corner = (progress * 24f).dp
        val edgeSign = if (predictiveBackSwipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.desk)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = edgeSign * progress * 24.dp.toPx()
                    shape = RoundedCornerShape(corner)
                    clip = progress > 0.001f
                },
        ) {
            RouteDispatcher(
                app = app,
                route = activeRoute,
                activity = activity,
                onBack = onBack,
                onNavigate = onNavigate,
            )
        }
        return
    }

    val hazeState = rememberKettuHazeState()

    CompositionLocalProvider(LocalKettuHazeState provides hazeState) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.app),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                PhoneUnifiedTopBar(
                    app = app,
                    section = section,
                    profile = profile,
                    overviewAttention = overviewAttention,
                    onOpenYou = { onNavigate(AppRoute.You) },
                    onOpenOverview = { onNavigate(AppRoute.Overview) },
                    onOpenSearch = { onNavigate(AppRoute.Search) },
                    onNavigate = onNavigate,
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .kettuHazeSource(hazeState),
                ) {
                    PrimarySectionContent(
                        section = section,
                        app = app,
                        onNavigate = onNavigate,
                    )
                }
            }

            // Bottom overlay stack: floating RequestBar directly above the 4-Tab capsule + Compose button
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .bottomSafeInsetPadding(minBottomWhenNoNavBar = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FloatingRequestBar(
                    app = app,
                    visible = true,
                )
                PhoneFloatingBottomBar(
                    section = section,
                    showLabels = showTabBarLabels,
                    onSelectSection = onSelectSection,
                    onNewSession = { onNavigate(AppRoute.NewSession(NewSessionTarget(hostId = hostFilter))) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun PhoneUnifiedTopBar(
    app: AppModel,
    section: AppSection,
    profile: AccountProfile?,
    overviewAttention: Int,
    onOpenYou: () -> Unit,
    onOpenOverview: () -> Unit,
    onOpenSearch: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val colors = Palette.colors

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.app)
            .statusBarsPadding()
            .height(54.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 左侧用户头像按钮（进 AppRoute.You）
        UserAvatarButton(profile = profile, onClick = onOpenYou)

        // 紧邻头像的电脑范围选择胶囊（轻点弹 ModalBottomSheet，长按弹原生快捷切换菜单）
        ComputerScopeCapsule(
            app = app,
            onNavigate = onNavigate,
        )

        Spacer(Modifier.weight(1f))

        // 右侧 Overview 总览圆钮（仅 Sessions 展示，或按 Tab 展示专属动作）+ Search 搜索圆钮
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (section == AppSection.Sessions) {
                val overviewLabel = KettuStrings.t("Overview")
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .semantics {
                            contentDescription = overviewLabel
                            role = Role.Button
                        }
                        .clip(CircleShape)
                        .clickable(onClick = onOpenOverview),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .kettuPressScale()
                            .kettuGlass(
                                shape = CircleShape,
                                style = KettuGlassStyle.Surface,
                                hazeState = null,
                                shadowElevation = 3.dp,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        KettuIconView(icon = KettuIcon.Overview, size = 17.dp, tint = colors.ink)
                        if (overviewAttention > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 6.dp, end = 6.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(colors.attDot),
                            )
                        }
                    }
                }
            } else if (section == AppSection.Routines) {
                val newRoutineLabel = KettuStrings.t("New routine")
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .semantics {
                            contentDescription = newRoutineLabel
                            role = Role.Button
                        }
                        .clip(CircleShape)
                        .clickable { onNavigate(AppRoute.NewRoutine(app.state.value.hostFilter)) },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .kettuPressScale()
                            .kettuGlass(
                                shape = CircleShape,
                                style = KettuGlassStyle.Surface,
                                hazeState = null,
                                shadowElevation = 3.dp,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        KettuIconView(icon = KettuIcon.Plus, size = 17.dp, tint = colors.ink)
                    }
                }
            }
            val searchLabel = KettuStrings.t("Search")
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .semantics {
                        contentDescription = searchLabel
                        role = Role.Button
                    }
                    .clip(CircleShape)
                    .clickable(onClick = onOpenSearch),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .kettuPressScale()
                        .kettuGlass(
                            shape = CircleShape,
                            style = KettuGlassStyle.Surface,
                            hazeState = null,
                            shadowElevation = 3.dp,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    KettuIconView(icon = KettuIcon.Search, size = 17.dp, tint = colors.ink)
                }
            }
        }
    }
}

@Composable
private fun UserAvatarButton(
    profile: AccountProfile?,
    onClick: () -> Unit,
) {
    val colors = Palette.colors
    val accountLabel = KettuStrings.t("Account")
    Box(
        modifier = Modifier
            .size(48.dp)
            .semantics {
                contentDescription = accountLabel
                role = Role.Button
            }
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(colors.subtle)
                .border(0.5.dp, colors.line, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            val avatar = profile?.avatarUrl
            if (!avatar.isNullOrBlank()) {
                AsyncImage(
                    model = avatar,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (profile != null) {
                val initial = profile.displayName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "K"
                Text(
                    text = initial,
                    style = KettuType.buttonSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.ink,
                )
            } else {
                KettuIconView(icon = KettuIcon.User, size = 18.dp, tint = colors.ink2)
            }
        }
    }
}

/** 底部悬浮毛玻璃 4-Tab 胶囊栏（Sessions / Artifacts / Routines / Usage，去角标点由 RequestBar 统一承接）+ 右侧同材质圆形 `+` 新建按钮。 */
@Composable
private fun PhoneFloatingBottomBar(
    section: AppSection,
    showLabels: Boolean,
    onSelectSection: (AppSection) -> Unit,
    onNewSession: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    val tabs = listOf(
        Triple(AppSection.Sessions, KettuStrings.t("Sessions"), KettuIcon.Sessions),
        Triple(AppSection.Artifacts, KettuStrings.t("Artifacts"), KettuIcon.Artifacts),
        Triple(AppSection.Routines, KettuStrings.t("Routines"), KettuIcon.Routines),
        Triple(AppSection.Usage, KettuStrings.t("Usage"), KettuIcon.Usage),
    )
    val dockHeight = if (showLabels) 58.dp else 54.dp

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Floating frosted-glass 4-tab dock capsule
        Box(
            modifier = Modifier
                .weight(1f)
                .height(dockHeight)
                .kettuGlass(
                    shape = CircleShape,
                    style = KettuGlassStyle.Surface,
                    shadowElevation = 10.dp,
                ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                tabs.forEach { (tabSection, label, icon) ->
                    val selected = section == tabSection
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .semantics {
                                contentDescription = label
                                role = Role.Tab
                                this.selected = selected
                            }
                            .clip(CircleShape)
                            .background(if (selected) colors.subtle.copy(alpha = 0.85f) else Color.Transparent)
                            .clickable { onSelectSection(tabSection) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            KettuIconView(
                                icon = icon,
                                size = if (showLabels) 19.dp else 21.dp,
                                tint = if (selected) colors.ink else colors.ink3,
                            )
                            if (showLabels) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = label,
                                    style = KettuType.tag.copy(
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    ),
                                    color = if (selected) colors.ink else colors.ink3,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Detached frosted-glass circular "+" compose button
        val newSessionLabel = KettuStrings.t("New session")
        Box(
            modifier = Modifier
                .size(dockHeight)
                .semantics {
                    contentDescription = newSessionLabel
                    role = Role.Button
                }
                .kettuPressScale()
                .kettuGlass(
                    shape = CircleShape,
                    style = KettuGlassStyle.Surface,
                    shadowElevation = 10.dp,
                )
                .clickable(onClick = onNewSession),
            contentAlignment = Alignment.Center,
        ) {
            KettuIconView(icon = KettuIcon.Plus, size = 23.dp, tint = colors.ink)
        }
    }
}

// ============================================================================
// 宽屏 Tablet 持久化左侧导航列 + 右侧分屏内容外壳
// ============================================================================

@Composable
private fun TabletMainShell(
    app: AppModel,
    activity: AppCompatActivity,
    section: AppSection,
    hostFilter: String?,
    hostPairs: List<Pair<HostModel, HostUiState>>,
    profile: AccountProfile?,
    overviewAttention: Int,
    activeRoute: AppRoute?,
    wideSplit: Boolean,
    onSelectSection: (AppSection) -> Unit,
    onSelectHost: (String?) -> Unit,
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
) {
    val colors = Palette.colors
    val isDetailRoute = activeRoute is AppRoute.Session ||
        activeRoute is AppRoute.RoutineRun ||
        activeRoute is AppRoute.BotPage ||
        activeRoute is AppRoute.BotChat ||
        activeRoute is AppRoute.BotPanel ||
        activeRoute is AppRoute.BotWorkRecord ||
        activeRoute is AppRoute.BotDoneIssues ||
        activeRoute is AppRoute.BotTaskDetail ||
        activeRoute is AppRoute.BotSettings ||
        activeRoute is AppRoute.BotChannelEntry ||
        activeRoute is AppRoute.BotWebhookDetail ||
        activeRoute is AppRoute.NewBot ||
        activeRoute is AppRoute.Task ||
        activeRoute is AppRoute.OverviewDetail ||
        activeRoute is AppRoute.Artifact ||
        activeRoute is AppRoute.RoutineDetail ||
        activeRoute is AppRoute.FileViewer ||
        activeRoute is AppRoute.DiffViewer

    Row(modifier = Modifier.fillMaxSize()) {
        // 左侧持久化导航列（264dp）
        Column(
            modifier = Modifier
                .width(264.dp)
                .fillMaxHeight()
                .background(colors.desk)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 品牌头 + 头像按钮
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KettuBrandIcon(size = 28.dp, elevated = false)
                Text(
                    text = "Kettu",
                    style = KettuType.navTitle,
                    color = colors.ink,
                    modifier = Modifier.weight(1f),
                )
                UserAvatarButton(profile = profile, onClick = { onNavigate(AppRoute.You) })
            }

            // 快捷新建会话按钮
            KettuButton(
                text = KettuStrings.t("New session"),
                icon = KettuIcon.Plus,
                style = KettuButtonStyle.InkFill,
                onClick = { onNavigate(AppRoute.NewSession(NewSessionTarget(hostId = hostFilter))) },
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(4.dp))

            // 4 个主 Tab + Overview / Search
            val navItems = listOf(
                Triple(AppSection.Sessions, KettuStrings.t("Sessions"), KettuIcon.Sessions),
                Triple(AppSection.Artifacts, KettuStrings.t("Artifacts"), KettuIcon.Artifacts),
                Triple(AppSection.Routines, KettuStrings.t("Routines"), KettuIcon.Routines),
                Triple(AppSection.Usage, KettuStrings.t("Usage"), KettuIcon.Usage),
            )
            navItems.forEach { (tabSection, label, icon) ->
                val selected = section == tabSection && activeRoute == null
                TabletNavRow(
                    label = label,
                    icon = icon,
                    selected = selected,
                    badge = 0,
                    onClick = { onSelectSection(tabSection) },
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = colors.line)

            TabletNavRow(
                label = KettuStrings.t("Overview"),
                icon = KettuIcon.Overview,
                selected = activeRoute is AppRoute.Overview,
                badge = overviewAttention,
                onClick = { onNavigate(AppRoute.Overview) },
            )
            TabletNavRow(
                label = KettuStrings.t("Search"),
                icon = KettuIcon.Search,
                selected = activeRoute is AppRoute.Search,
                badge = 0,
                onClick = { onNavigate(AppRoute.Search) },
            )

            HorizontalDivider(thickness = 0.5.dp, color = colors.line)

            // 电脑范围列表
            Text(
                text = KettuStrings.t("Computers"),
                style = KettuType.tag,
                color = colors.ink3,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (hostPairs.size > 1) {
                    item(key = "tablet_all_hosts") {
                        val selected = hostFilter == null
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) colors.selected else Color.Transparent)
                                .clickable { onSelectHost(null) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            KettuIconView(icon = KettuIcon.Devices, size = 16.dp, tint = colors.ink2)
                            Text(
                                text = KettuStrings.t("All computers"),
                                style = KettuType.buttonSmall,
                                color = colors.ink,
                                modifier = Modifier.weight(1f),
                            )
                            if (selected) {
                                KettuIconView(icon = KettuIcon.Check, size = 14.dp, tint = colors.control)
                            }
                        }
                    }
                }
                items(hostPairs, key = { it.first.id }) { (host, st) ->
                    val selected = hostFilter == host.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) colors.selected else Color.Transparent)
                            .clickable { onSelectHost(host.id) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HostSystemIcon(system = st.platform, size = 15.dp, tint = colors.ink2)
                        Text(
                            text = st.name,
                            style = KettuType.buttonSmall,
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (st.waitingCount > 0) {
                            AttentionCountBadge(count = st.waitingCount)
                        }
                        ComputerDot(hostState = st, size = 6.5.dp)
                    }
                }
            }

            // 底部添加电脑入口
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onNavigate(AppRoute.AddComputer) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KettuIconView(icon = KettuIcon.Plus, size = 16.dp, tint = colors.control)
                Text(
                    text = KettuStrings.t("Add a computer"),
                    style = KettuType.buttonSmall,
                    color = colors.control,
                )
            }
        }

        VerticalDivider(thickness = 0.5.dp, color = colors.line)

        // 右侧主内容 / 分屏详情区
        if (wideSplit && activeRoute != null && isDetailRoute) {
            Box(
                modifier = Modifier
                    .width(360.dp)
                    .fillMaxHeight()
                    .statusBarsPadding(),
            ) {
                PrimarySectionContent(section = section, app = app, onNavigate = onNavigate)
            }
            VerticalDivider(thickness = 0.5.dp, color = colors.line)
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                RouteDispatcher(
                    app = app,
                    route = activeRoute,
                    activity = activity,
                    onBack = onBack,
                    onNavigate = onNavigate,
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .then(if (activeRoute == null) Modifier.statusBarsPadding() else Modifier),
            ) {
                if (activeRoute != null) {
                    RouteDispatcher(
                        app = app,
                        route = activeRoute,
                        activity = activity,
                        onBack = onBack,
                        onNavigate = onNavigate,
                    )
                } else {
                    PrimarySectionContent(section = section, app = app, onNavigate = onNavigate)
                    FloatingRequestBar(
                        app = app,
                        visible = true,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 14.dp)
                            .widthIn(max = 520.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TabletNavRow(
    label: String,
    icon: KettuIcon,
    selected: Boolean,
    badge: Int,
    onClick: () -> Unit,
) {
    val colors = Palette.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) colors.selected else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        KettuIconView(
            icon = icon,
            size = 18.dp,
            tint = if (selected) colors.ink else colors.ink2,
        )
        Text(
            text = label,
            style = KettuType.buttonSmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) colors.ink else colors.ink2,
            modifier = Modifier.weight(1f),
        )
        if (badge > 0) {
            AttentionCountBadge(count = badge)
        }
    }
}

// ============================================================================
// 主内容区与全量路由分发
// ============================================================================

@Composable
private fun PrimarySectionContent(
    section: AppSection,
    app: AppModel,
    onNavigate: (AppRoute) -> Unit,
) {
    when (section) {
        AppSection.Sessions -> HomeScreen(app = app, onNavigate = onNavigate)
        AppSection.Artifacts,
        AppSection.Routines,
        AppSection.Usage -> SecondaryTabPlaceholder(
            section = section,
            app = app,
            onNavigate = onNavigate,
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
                SessionScreen(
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
                SessionScreen(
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
