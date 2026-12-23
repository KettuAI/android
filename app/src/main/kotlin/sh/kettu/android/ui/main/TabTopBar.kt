package sh.kettu.android.ui.main

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.Palette
import sh.kettu.android.theme.tabular
import sh.kettu.android.ui.common.AccountAvatar
import sh.kettu.android.ui.common.BarSpec
import sh.kettu.android.ui.common.GlassButton
import sh.kettu.android.ui.common.GlassGroup
import sh.kettu.android.ui.common.Motion
import sh.kettu.android.ui.common.collectSliceAsState
import sh.kettu.android.ui.common.kettuGlass
import sh.kettu.android.ui.common.kettuPressScale
import sh.kettu.android.ui.common.rememberTopSafeInsetDp
import sh.kettu.android.ui.common.topSafeInsetPadding
import sh.kettu.android.ui.home.listText
import sh.kettu.kit.model.tightest

/**
 * A tab root's own top bar: the account at the left, which opens You, the computer switcher beside
 * it on Home, and at the right the usage ring and search. Other tabs name themselves with a
 * [TabTitle] at the top of their page.
 */
@Composable
internal fun TabTopBar(
    app: AppModel,
    /** The computer switcher and the usage ring, which only Home carries. */
    home: Boolean,
    onNavigate: (AppRoute) -> Unit,
    modifier: Modifier = Modifier,
    leading: @Composable RowScope.() -> Unit = {},
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().topSafeInsetPadding().height(BarSpec.TopBarHeight).padding(horizontal = BarSpec.Edge),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        YouButton(app) { onNavigate(AppRoute.You) }
        // Measured after the buttons at the end, so what they leave is known.
        Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            if (home) {
                ComputerAndUsage(
                    Modifier.weight(1f),
                    computer = { ComputerScope(app, onNavigate, room = computerRoom(maxWidth / LocalDensity.current.fontScale)) },
                    usage = { UsageAndSearch(app, onNavigate) },
                )
            } else {
                Spacer(Modifier.weight(1f))
                GlassButton(KettuIcon.Search, KettuStrings.t("Search")) { onNavigate(AppRoute.Search) }
            }
        }
        trailing()
    }
}

/** What of itself the computer button has room for. */
internal enum class ComputerRoom { Name, Arrow, Mark }

/** [width] at the normal font size, as the button's icons and name grow with the font. */
internal fun computerRoom(width: Dp): ComputerRoom = when {
    width >= BarSpec.NamedComputer -> ComputerRoom.Name
    width >= BarSpec.ArrowComputer -> ComputerRoom.Arrow
    else -> ComputerRoom.Mark
}

/** The computer button in what the usage leaves, which gives up its number before that is less than a round button. */
@Composable
private fun ComputerAndUsage(
    modifier: Modifier,
    computer: @Composable BoxWithConstraintsScope.() -> Unit,
    usage: @Composable () -> Unit,
) = Layout(
    contents = listOf({ BoxWithConstraints(contentAlignment = Alignment.CenterStart, content = computer) }, usage),
    modifier = modifier,
) { (first, last), constraints ->
    val gap = 8.dp.roundToPx()
    val end = last.first().measure(
        Constraints(maxWidth = (constraints.maxWidth - BarSpec.GroupCell.roundToPx() - gap).coerceAtLeast(0), maxHeight = constraints.maxHeight),
    )
    val start = first.first().measure(
        Constraints(maxWidth = (constraints.maxWidth - end.width - gap).coerceAtLeast(0), maxHeight = constraints.maxHeight),
    )
    val height = maxOf(start.height, end.height)
    layout(constraints.maxWidth, height) {
        start.placeRelative(0, (height - start.height) / 2)
        end.placeRelative(constraints.maxWidth - end.width, (height - end.height) / 2)
    }
}

@Composable
private fun YouButton(app: AppModel, onClick: () -> Unit) {
    val status by app.account.status.collectAsState()
    val profile = status.accountOrNull?.profile
    val label = KettuStrings.t("You")
    val press = remember { MutableInteractionSource() }
    Box(
        Modifier
            .offset(x = (-4).dp)
            .size(44.dp)
            .clickable(press, null, role = Role.Button, onClick = onClick)
            .kettuPressScale(pressedScale = 0.94f, interactionSource = press)
            .semantics { contentDescription = label },
        Alignment.Center,
    ) {
        AccountAvatar(name = profile?.displayName, avatarUrl = profile?.avatarUrl, size = 36.dp)
    }
}

/** The tightest plan window as a ring, which opens Usage, and search, in one capsule. */
@Composable
private fun UsageAndSearch(app: AppModel, onNavigate: (AppRoute) -> Unit) {
    GlassGroup {
        val usage = KettuStrings.t("Usage")
        val percent = tightestPlanPercent(app)
        Box(
            Modifier
                .weight(1f, fill = false)
                .clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { onNavigate(AppRoute.Usage()) }
                .semantics {
                    contentDescription = usage
                    if (percent != null) stateDescription = "$percent%"
                }
                .defaultMinSize(minWidth = BarSpec.GroupCell, minHeight = BarSpec.GroupCell)
                .padding(start = 14.dp, end = 6.dp),
            Alignment.Center,
        ) { UsageRing(percent) }
        GroupIcon(KettuIcon.Search, KettuStrings.t("Search")) { onNavigate(AppRoute.Search) }
    }
}

/** An icon button in a [GlassGroup]. */
@Composable
internal fun GroupIcon(icon: KettuIcon, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(BarSpec.GroupCell)
            .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        Alignment.Center,
    ) { KettuIconView(icon, size = BarSpec.GroupIcon, tint = Palette.colors.ink) }
}

/** How full the tightest plan window of the computers shown is; null while no plan reports one. */
@Composable
private fun tightestPlanPercent(app: AppModel): Int? {
    val (hosts, filter) = app.state.collectSliceAsState { it.hosts to it.hostFilter }.value
    val shown = hosts.filter { it.id == filter }.ifEmpty { hosts }
    val agents = shown.map { host -> host.state.collectSliceAsState { it.agents }.value }
    return remember(agents) {
        agents.flatten().flatMap { it.limits }.tightest(System.currentTimeMillis().toDouble())?.percent
    }
}

/** A ring and its number behind it, or the ring alone where the number has no room. */
@Composable
private fun RingAndNumber(gap: Dp, content: @Composable () -> Unit) = Layout(content) { (ring, number), constraints ->
    val mark = ring.measure(Constraints())
    val text = number.measure(Constraints())
    val whole = mark.width + gap.roundToPx() + text.width
    val fits = whole <= constraints.maxWidth
    val height = if (fits) maxOf(mark.height, text.height) else mark.height
    layout(if (fits) whole else mark.width, height) {
        mark.placeRelative(0, (height - mark.height) / 2)
        if (fits) text.placeRelative(whole - text.width, (height - text.height) / 2)
    }
}

/** Amber from 70 % and red from 90 %, with its number; the usage icon while there is none. */
@Composable
private fun UsageRing(percent: Int?) {
    val colors = Palette.colors
    if (percent == null) {
        KettuIconView(KettuIcon.Usage, size = BarSpec.GroupIcon, tint = colors.ink)
        return
    }
    val ink = if (percent >= 90) colors.limitBad else if (percent >= 70) colors.limitWarn else colors.limitOk
    val track = colors.ringTrack
    RingAndNumber(gap = 5.dp) {
        // The line runs along the ring's edge, half of it outside.
        Canvas(Modifier.padding(1.5.dp).size(15.dp)) {
            val line = 3.dp.toPx()
            drawCircle(track, style = Stroke(line))
            drawArc(
                ink,
                startAngle = -90f,
                sweepAngle = 360f * (percent / 100f).coerceIn(0.02f, 1f),
                useCenter = false,
                topLeft = Offset.Zero,
                size = Size(size.width, size.height),
                style = Stroke(line, cap = StrokeCap.Round),
            )
        }
        Text("$percent%", style = listText(15f, FontWeight.Medium).tabular, color = colors.ink, maxLines = 1, softWrap = false)
    }
}

/** The page's ground behind the bar once something scrolls under it, easing out below the bar. */
@Composable
internal fun TabTopBarMask(scrolled: () -> Boolean, ground: Color, modifier: Modifier = Modifier) {
    val shown by animateFloatAsState(if (scrolled()) 1f else 0f, Motion.barFade(), label = "top bar mask")
    if (shown <= 0.001f) return
    val fade = remember(ground) {
        Brush.verticalGradient(
            0f to ground,
            0.62f to ground,
            0.68f to ground.copy(alpha = 0.92f),
            0.75f to ground.copy(alpha = 0.70f),
            0.82f to ground.copy(alpha = 0.40f),
            0.91f to ground.copy(alpha = 0.13f),
            1f to ground.copy(alpha = 0f),
        )
    }
    Column(modifier.fillMaxWidth().graphicsLayer { alpha = shown }) {
        Spacer(Modifier.fillMaxWidth().height(rememberTopSafeInsetDp()).background(ground))
        Spacer(Modifier.fillMaxWidth().height(BarSpec.TopBarHeight + BarSpec.TopBarFeather).background(fade))
    }
}

/** A tab's name at the top of its page, with what the tab does most at the end. */
@Composable
internal fun TabTitle(title: String, modifier: Modifier = Modifier, trail: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            Modifier.weight(1f).semantics { heading() },
            style = listText(28f, FontWeight.Bold),
            color = Palette.colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        trail()
    }
}

/** The capsule at a tab title's end, such as Add; give it what it does through [modifier]. */
@Composable
internal fun TitlePill(
    title: String,
    modifier: Modifier = Modifier,
    icon: KettuIcon? = null,
    menu: Boolean = false,
    tint: Color = Palette.colors.control,
) {
    Row(
        modifier.kettuGlass(CircleShape, shadowElevation = 4.dp).heightIn(min = 36.dp).padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) KettuIconView(icon, size = 15.dp, tint = tint)
        Text(title, style = listText(15f, FontWeight.Medium), color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (menu) KettuIconView(KettuIcon.ChevronDown, size = 12.dp, tint = Palette.colors.ink3)
    }
}
