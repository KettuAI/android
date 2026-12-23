package sh.kettu.android.ui.main

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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

/** How much of the bottom of a tab's page the bars over it take. */
@Composable
internal fun rememberBottomBarRoom(app: AppModel): Dp {
    val request by app.requests.state.collectSliceAsState { it.barHeightDp }
    val safe = rememberClosedBottomSafeClearanceDp(minBottomWhenNoNavBar = 10.dp)
    val tabs = if (LocalTabBarShown.current) BarSpec.TabBarHeight + 2.dp else 0.dp
    return safe + tabs + request.dp
}

/**
 * The tabs as icons without names and New session as a round button of its own, with what waits for
 * the user over them.
 */
@Composable
internal fun RootTabs(
    app: AppModel,
    section: AppSection,
    onSelect: (AppSection) -> Unit,
    onNewSession: () -> Unit,
    onOpenOverview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ground = Palette.colors.app
    val fade = remember(ground) {
        Brush.verticalGradient(
            0f to ground.copy(alpha = 0f),
            0.55f to ground.copy(alpha = 0.28f),
            1f to ground.copy(alpha = 0.65f),
        )
    }
    Box(modifier.fillMaxWidth(), Alignment.BottomCenter) {
        Spacer(Modifier.fillMaxWidth().height(BarSpec.BottomFade).background(fade))
        Column(
            Modifier.fillMaxWidth().bottomSafeInsetPadding(minBottomWhenNoNavBar = 10.dp).padding(bottom = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            FloatingRequestBar(
                app = app,
                visible = true,
                onOpenOverview = onOpenOverview,
                modifier = Modifier.padding(horizontal = BarSpec.TabBarSide).widthIn(max = BarSpec.TabBarMaxWidth),
            )
            Row(
                Modifier
                    .padding(horizontal = BarSpec.TabBarSide)
                    .widthIn(max = BarSpec.TabBarMaxWidth)
                    .fillMaxWidth()
                    .height(BarSpec.TabBarHeight),
                horizontalArrangement = Arrangement.spacedBy(BarSpec.TabBarGap),
            ) {
                Tabs(app, section, onSelect, Modifier.weight(1f))
                NewSessionButton(onNewSession)
            }
        }
    }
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
private fun NewSessionButton(onClick: () -> Unit) {
    val label = KettuStrings.t("New session")
    val press = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(BarSpec.TabBarHeight)
            .kettuPressScale(pressedScale = 0.94f, interactionSource = press)
            .kettuGlass(CircleShape, shadowElevation = 10.dp)
            .clickable(press, null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        Alignment.Center,
    ) { KettuIconView(KettuIcon.NewSession, size = BarSpec.TabIcon, tint = Palette.colors.ink) }
}
