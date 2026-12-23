package sh.kettu.android.ui.main

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.util.lerp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppSection
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.NeedItem
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.BarSpec
import sh.kettu.android.ui.common.Motion
import sh.kettu.android.ui.common.bottomSafeInsetPadding
import sh.kettu.android.ui.common.collectSliceAsState
import sh.kettu.android.ui.common.kettuGlass
import sh.kettu.android.ui.common.kettuPressScale
import sh.kettu.android.ui.common.rememberClosedBottomSafeClearanceDp
import sh.kettu.android.ui.common.rememberKettuHaptics
import sh.kettu.android.ui.requests.FloatingRequestBar
import sh.kettu.android.ui.requests.rememberGlobalWaitingEntries

internal val AppSection.icon: KettuIcon
    get() = when (this) {
        AppSection.Home -> KettuIcon.Home
        AppSection.Library -> KettuIcon.Library
        AppSection.Routines -> KettuIcon.Routines
        AppSection.Computers -> KettuIcon.Laptop
    }

internal val AppSection.label: String
    get() = KettuStrings.t(
        when (this) {
            AppSection.Home -> "Home"
            AppSection.Library -> "Library"
            AppSection.Routines -> "Routines"
            AppSection.Computers -> "Computers"
        },
    )

/** The tabs with something in them that waits for the user: tasks in Library, runs in Routines. */
@Composable
internal fun rememberWaitingTabs(app: AppModel): Set<AppSection> {
    val (entries, _) = rememberGlobalWaitingEntries(app)
    return remember(entries) {
        entries.mapNotNullTo(HashSet()) {
            when (it.needItem.kind) {
                is NeedItem.Kind.Task -> AppSection.Library
                is NeedItem.Kind.Run -> AppSection.Routines
                else -> null
            }
        }
    }
}

/** Whether the tabs stand at the bottom of this page. Beside a list they stand in it. */
internal val LocalTabBarShown = staticCompositionLocalOf { false }

/** Whether this window is narrow enough for the tabs to stand at its bottom, for what lies over all pages. */
@Composable
internal fun rememberTabsAtBottom(): Boolean {
    val width = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    return resolveTabletLayoutMode(width) == TabletLayoutMode.Compact
}

/** How much of the bottom of a tab's page the bars over it take. */
@Composable
internal fun rememberBottomBarRoom(app: AppModel, tabsShown: Boolean = LocalTabBarShown.current): Dp {
    val request by app.requests.state.collectSliceAsState { it.barHeightDp }
    val safe = rememberClosedBottomSafeClearanceDp(minBottomWhenNoNavBar = 10.dp)
    val tabs = if (tabsShown) BarSpec.TabBarHeight + 2.dp else 0.dp
    return safe + tabs + request.dp
}

/**
 * Whether the bar at the bottom is small: scrolling down a page makes it so, scrolling up, the top
 * of the page and another tab bring it back.
 */
@Stable
internal class BarScroll(private val slack: Float) : NestedScrollConnection {
    var small by mutableStateOf(false)
        private set
    private var run = 0f

    fun open() {
        small = false
        run = 0f
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        val moved = consumed.y
        if (moved != 0f) {
            run = if (run * moved < 0) moved else run + moved
            if (run < -slack) small = true
            if (run > slack) small = false
        }
        // Pulled past its top.
        if (available.y > 0f) open()
        return Offset.Zero
    }
}

@Composable
internal fun rememberBarScroll(section: AppSection): BarScroll {
    val slack = with(LocalDensity.current) { 16.dp.toPx() }
    val scroll = remember(slack) { BarScroll(slack) }
    LaunchedEffect(section) { scroll.open() }
    return scroll
}

/**
 * The tabs as icons without names and New session as a round button of its own, with what waits for
 * the user over them. While [scroll] is small only the open tab's icon is left, which brings the
 * tabs back, and what waits stands beside it.
 */
@Composable
internal fun RootTabs(
    app: AppModel,
    section: AppSection,
    scroll: BarScroll,
    ground: Color,
    onSelect: (AppSection) -> Unit,
    onNewSession: () -> Unit,
    onOpenOverview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val small by animateFloatAsState(if (scroll.small) 1f else 0f, Motion.snappy(0.3f), label = "small bar")
    val inline by remember { derivedStateOf { small > 0.5f } }
    val fadeRoom = rememberBottomBarRoom(app) + BarSpec.BottomFade
    val fadeEdge = with(LocalDensity.current) { BarSpec.BottomFade.toPx() }
    Box(modifier.fillMaxWidth(), Alignment.BottomCenter) {
        Spacer(
            Modifier.fillMaxWidth().height(fadeRoom).drawBehind {
                val step = (fadeEdge / size.height).coerceAtMost(0.5f)
                drawRect(
                    Brush.verticalGradient(
                        0f to ground.copy(alpha = 0f),
                        step * 0.5f to ground.copy(alpha = 0.2f),
                        step to ground.copy(alpha = 0.6f),
                        step * 2 to ground.copy(alpha = 0.92f),
                        1f to ground.copy(alpha = 0.96f),
                    ),
                )
            },
        )
        BarLayout(
            small = { small },
            modifier = Modifier.bottomSafeInsetPadding(minBottomWhenNoNavBar = 10.dp).padding(bottom = 2.dp),
            requests = {
                FloatingRequestBar(app = app, visible = true, onOpenOverview = onOpenOverview, inline = inline)
            },
            tabs = {
                if (inline) SmallTab(app, section, scroll::open) else Tabs(app, section, onSelect, Modifier.fillMaxSize())
            },
            new = { NewSessionButton(onNewSession, Modifier.fillMaxSize()) },
        )
    }
}

/** Moves the three parts of the bar between their places in the whole bar and in the small one. */
@Composable
private fun BarLayout(
    small: () -> Float,
    modifier: Modifier,
    requests: @Composable () -> Unit,
    tabs: @Composable () -> Unit,
    new: @Composable () -> Unit,
) {
    Layout(contents = listOf(requests, { Box { tabs() } }, { Box { new() } }), modifier = modifier) { (over, left, right), limits ->
        val t = small()
        val full = BarSpec.TabBarHeight.roundToPx()
        val button = lerp(full, BarSpec.SmallBar.roundToPx(), t)
        val most = BarSpec.TabBarMaxWidth.roundToPx()
        val wide = (limits.maxWidth - 2 * BarSpec.TabBarSide.roundToPx()).coerceAtMost(most)
        val narrow = (limits.maxWidth - 2 * BarSpec.SmallBarSide.roundToPx()).coerceAtMost(most)
        val width = lerp(wide, narrow, t)
        val start = (limits.maxWidth - width) / 2
        val tabsWidth = lerp(wide - full - BarSpec.TabBarGap.roundToPx(), button, t)
        val beside = button + BarSpec.SmallBarGap.roundToPx()

        val requestWidth = lerp(wide, narrow - 2 * beside, t).coerceAtLeast(0)
        val request = over.map { it.measure(Constraints(minWidth = requestWidth, maxWidth = requestWidth)) }
        val tab = left.map { it.measure(Constraints.fixed(tabsWidth, button)) }
        val add = right.map { it.measure(Constraints.fixed(button, button)) }
        val requestHeight = request.maxOfOrNull { it.height } ?: 0
        val height = requestHeight + full
        layout(limits.maxWidth, height) {
            val top = requestHeight + (full - button) / 2
            tab.forEach { it.place(start, top) }
            add.forEach { it.place(start + width - button, top) }
            // The request bar keeps its gap to the tabs under it.
            val capsule = requestHeight - 8.dp.roundToPx()
            val row = requestHeight + (full - capsule) / 2
            request.forEach { it.place((limits.maxWidth - requestWidth) / 2, lerp(0, row, t)) }
        }
    }
}

/** The open tab alone, in the small bar. */
@Composable
private fun SmallTab(app: AppModel, section: AppSection, onOpen: () -> Unit) {
    val waiting = rememberWaitingTabs(app)
    val press = remember { MutableInteractionSource() }
    val label = section.label
    val hint = KettuStrings.t("Show the tabs")
    Box(
        Modifier
            .fillMaxSize()
            .kettuPressScale(pressedScale = 0.94f, interactionSource = press)
            .kettuGlass(CircleShape, shadowElevation = 10.dp)
            .clickable(press, null, onClickLabel = hint, role = Role.Button, onClick = onOpen)
            .semantics { contentDescription = label },
        Alignment.Center,
    ) { MarkedIcon(section.icon, section in waiting) }
}

@Composable
private fun Tabs(app: AppModel, section: AppSection, onSelect: (AppSection) -> Unit, modifier: Modifier) {
    val waiting = rememberWaitingTabs(app)
    val haptics = rememberKettuHaptics()
    val chosen = AppSection.entries.indexOf(section)
    val place = remember { Animatable(chosen.toFloat()) }
    LaunchedEffect(chosen) { place.animateTo(chosen.toFloat(), Motion.snappy(0.26f)) }
    val wash = Palette.colors.selected
    Row(
        modifier
            .fillMaxHeight()
            .kettuGlass(CircleShape, shadowElevation = 10.dp)
            .padding(BarSpec.TabBarInset)
            .drawBehind {
                val cell = size.width / AppSection.entries.size
                drawRoundRect(wash, Offset(cell * place.value, 0f), Size(cell, size.height), CornerRadius(size.height / 2))
            },
    ) {
        AppSection.entries.forEach { tab ->
            val label = tab.label
            val marked = tab in waiting
            val words = KettuStrings.t("Something needs you")
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) {
                        if (tab != section) haptics.segmentTick()
                        onSelect(tab)
                    }
                    .semantics {
                        contentDescription = label
                        selected = tab == section
                        if (marked) stateDescription = words
                    },
                Alignment.Center,
            ) { MarkedIcon(tab.icon, marked) }
        }
    }
}

/** An icon with the orange dot at its corner, cut out of the lines under it. */
@Composable
internal fun MarkedIcon(icon: KettuIcon, marked: Boolean, size: Dp = BarSpec.TabIcon) {
    val dot = Palette.colors.attDot
    Box(
        Modifier
            .size(width = size + 8.dp, height = size)
            .graphicsLayer { if (marked) compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (marked) {
                    val radius = BarSpec.TabDot.toPx() / 2
                    val center = Offset(this.size.width - 5.dp.toPx(), radius)
                    drawCircle(Color.Black, radius + BarSpec.TabDotCut.toPx(), center, blendMode = BlendMode.Clear)
                    drawCircle(dot, radius, center)
                }
            },
        Alignment.Center,
    ) { KettuIconView(icon, size = size, tint = Palette.colors.ink) }
}

@Composable
private fun NewSessionButton(onClick: () -> Unit, modifier: Modifier) {
    val label = KettuStrings.t("New session")
    val press = remember { MutableInteractionSource() }
    Box(
        modifier
            .kettuPressScale(pressedScale = 0.94f, interactionSource = press)
            .kettuGlass(CircleShape, shadowElevation = 10.dp)
            .clickable(press, null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        Alignment.Center,
    ) { KettuIconView(KettuIcon.NewSession, size = BarSpec.TabIcon, tint = Palette.colors.ink) }
}
