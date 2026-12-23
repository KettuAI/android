package sh.kettu.android.ui.main

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.HostSystemIcon
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.theme.tabular
import sh.kettu.android.ui.common.BarSpec
import sh.kettu.android.ui.common.DrawerBar
import sh.kettu.android.ui.common.DrawerHeight
import sh.kettu.android.ui.common.GlassGroup
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.common.KettuDrawer
import sh.kettu.android.ui.common.LocalDrawerBottom
import sh.kettu.android.ui.common.LocalDrawerPulledUp
import sh.kettu.android.ui.common.LocalPutAway
import sh.kettu.android.ui.common.Motion
import sh.kettu.android.ui.common.PopAnchor
import sh.kettu.android.ui.common.PopButton
import sh.kettu.android.ui.common.PopItem
import sh.kettu.android.ui.common.PopMenu
import sh.kettu.android.ui.common.collectSliceAsState
import sh.kettu.android.ui.common.kettuGlass
import sh.kettu.android.ui.common.popAnchor
import sh.kettu.android.ui.common.rememberKept
import sh.kettu.android.ui.common.rememberKeptOpen
import sh.kettu.android.ui.common.rememberKettuHaptics
import sh.kettu.android.ui.common.rememberPopAnchor
import sh.kettu.android.ui.home.HomeOnly
import sh.kettu.android.ui.home.HomeProject
import sh.kettu.android.ui.home.LineText
import sh.kettu.android.ui.home.idleBots
import sh.kettu.android.ui.home.isAway
import sh.kettu.android.ui.home.isLive
import sh.kettu.android.ui.home.listText
import sh.kettu.android.ui.home.shownProjectBotIds
import sh.kettu.android.ui.hosts.formatMinutesLeft
import sh.kettu.android.ui.hosts.formatRate
import sh.kettu.android.ui.requests.rememberGlobalWaitingEntries
import sh.kettu.kit.model.HomeProjectLayout
import sh.kettu.kit.model.HomeProjectSort
import sh.kettu.kit.model.HostBattery
import sh.kettu.kit.model.HostLoad
import sh.kettu.kit.model.HostLoadProtocol
import sh.kettu.kit.model.HostPowerLoad
import sh.kettu.kit.model.LoadLevel
import java.util.Locale
import kotlin.math.roundToInt

/** How many things wait for the user on each computer, as the bar over the tabs counts them. */
@Composable
private fun waitingByComputer(app: AppModel): Map<String, Int> {
    val (entries, _) = rememberGlobalWaitingEntries(app)
    return remember(entries) { entries.groupingBy { it.host.id }.eachCount() }
}

private fun needs(count: Int) = KettuStrings.tf("%d need you", count)

/**
 * The computer whose lists Home shows, or all of them. A tap opens every computer with its load,
 * and holding it a short menu of their names.
 */
@Composable
internal fun ComputerScope(
    app: AppModel,
    onNavigate: (AppRoute) -> Unit,
    modifier: Modifier = Modifier,
    room: ComputerRoom = ComputerRoom.Name,
) {
    val colors = Palette.colors
    val (hosts, filter) = app.state.collectSliceAsState { it.hosts to it.hostFilter }.value
    val host = hosts.firstOrNull { it.id == filter } ?: hosts.singleOrNull()
    var picking by rememberKeptOpen("computers")
    val anchor = rememberPopAnchor()
    val label = KettuStrings.t("Computers")
    PopButton(
        items = { computerMenu(app, onNavigate) },
        modifier = modifier.popAnchor(anchor).semantics { contentDescription = label },
        primary = { picking = true },
        kept = "computers",
    ) {
        Row(
            Modifier
                .kettuGlass(CircleShape, shadowElevation = 4.dp)
                .height(BarSpec.GroupCell)
                .then(if (room == ComputerRoom.Mark) Modifier.width(BarSpec.GroupCell) else Modifier.padding(start = 13.dp, end = 11.dp)),
            horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val name = listText(16f, FontWeight.Medium)
            if (host == null) {
                KettuIconView(KettuIcon.Layers, size = 18.dp, tint = colors.ink)
                if (room == ComputerRoom.Name) Text(KettuStrings.t("All"), style = name, color = colors.ink, maxLines = 1)
            } else {
                val state by host.state.collectAsState()
                Box {
                    HostSystemIcon(
                        system = state.platform,
                        modifier = Modifier.alpha(if (state.isAway) 0.45f else 1f),
                        size = 16.dp,
                        tint = colors.ink,
                    )
                    // Without room beside it, the dot sits at the mark's corner.
                    if (room == ComputerRoom.Mark) {
                        ComputerDot(state, size = 7.dp, Modifier.align(Alignment.BottomEnd).offset(x = 5.dp, y = 3.dp))
                    }
                }
                if (room == ComputerRoom.Name) LineText(state.name, name, colors.ink, Modifier.weight(1f, fill = false))
                if (room != ComputerRoom.Mark) ComputerDot(state, size = 7.dp)
            }
            if (room != ComputerRoom.Mark) KettuIconView(KettuIcon.UnfoldMore, size = 14.dp, tint = colors.ink3)
        }
    }
    val several = hosts.size > 1
    val measured = hosts.count { it.state.collectSliceAsState { state -> state.isLive }.value && it.offersLoad }
    KettuDrawer(
        visible = picking,
        onClose = { picking = false },
        height = if (several) drawerHeight(measured, hosts.size - measured) else DrawerHeight.Fit,
        anchor = anchor,
        title = label,
    ) { ComputerDrawer(app, hosts, filter, onNavigate) }
}

private val HostModel.offersLoad: Boolean get() = client.channel.hasFeature(HostLoadProtocol.FEATURE)

/** Half shows every computer's meters, or as many as fit; pulled up it says more about each. */
private fun drawerHeight(measured: Int, plain: Int): DrawerHeight {
    val rest = 72 + 66 + plain * 59 + 46
    return DrawerHeight.Half(minOf(rest + measured * 93, 480).dp, (rest + measured * 133).dp)
}

@Composable
private fun computerMenu(app: AppModel, onNavigate: (AppRoute) -> Unit): List<PopItem> {
    val (hosts, filter) = app.state.collectSliceAsState { it.hosts to it.hostFilter }.value
    val waiting = waitingByComputer(app)
    val picked = filter?.takeIf { id -> hosts.any { it.id == id } }
    val rows = hosts.map { host ->
        val state by host.state.collectAsState()
        val count = waiting[host.id] ?: 0
        PopItem(
            name = state.name,
            art = { HostSystemIcon(system = state.platform, size = 17.dp, tint = Palette.colors.ink) },
            value = if (state.isAway) KettuStrings.t("Offline") else if (count > 0) needs(count) else null,
            warm = !state.isAway && count > 0,
            on = picked == host.id,
        ) { app.pickComputer(host.id) }
    }
    return buildList {
        if (hosts.size > 1) {
            add(PopItem(name = KettuStrings.t("All computers"), icon = KettuIcon.Layers, on = picked == null) { app.pickComputer(null) })
            add(PopItem.line)
        }
        addAll(rows)
        if (rows.isNotEmpty()) add(PopItem.line)
        add(PopItem(name = KettuStrings.t("Add a computer…"), icon = KettuIcon.Plus) { onNavigate(AppRoute.AddComputer) })
    }
}

/**
 * Every computer with how it is reached, what runs and waits there and how busy it is; pulled up it
 * says more. A tap shows that computer's lists. What Home's list shows and adding a computer stand
 * at the top.
 */
@Composable
private fun ComputerDrawer(app: AppModel, hosts: List<HostModel>, filter: String?, onNavigate: (AppRoute) -> Unit) {
    val colors = Palette.colors
    val putAway = LocalPutAway.current
    val pulledUp = LocalDrawerPulledUp.current
    val waiting = waitingByComputer(app)
    val several = hosts.size > 1
    val picked = filter?.takeIf { id -> hosts.any { it.id == id } }
    val full = pulledUp || !several
    fun go(route: AppRoute) {
        putAway()
        onNavigate(route)
    }
    fun pick(id: String?) {
        putAway()
        app.pickComputer(id)
    }
    Column {
        DrawerBar(KettuStrings.t("Computers")) {
            GlassGroup {
                PopButton(
                    items = { homeViewItems(app, onNavigate, putAway) },
                    modifier = Modifier.size(BarSpec.GroupCell),
                    label = KettuStrings.t("View options"),
                    kept = "view",
                ) { KettuIconView(KettuIcon.Sliders, size = BarSpec.GroupIcon, tint = colors.ink) }
                GroupIcon(KettuIcon.Plus, KettuStrings.t("Add a computer")) { go(AppRoute.AddComputer) }
            }
        }
        Column(
            Modifier
                .then(if (several) Modifier.verticalScroll(rememberScrollState(), enabled = pulledUp) else Modifier)
                .padding(horizontal = 16.dp)
                .padding(bottom = 12.dp + if (several) LocalDrawerBottom.current else 0.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (several) {
                DrawerCard {
                    PressRow(selected = picked == null, onClick = { pick(null) }) {
                        AllRow(hosts, waiting.values.sum(), on = picked == null)
                    }
                }
            }
            DrawerCard {
                hosts.forEachIndexed { index, host ->
                    if (index > 0) {
                        Spacer(Modifier.padding(start = 48.dp).fillMaxWidth().height(0.5.dp).background(colors.line))
                    }
                    val anchor = rememberKept("computer:${host.id}") { PopAnchor() }
                    val on = several && picked == host.id
                    PressRow(
                        selected = on,
                        modifier = Modifier.popAnchor(anchor),
                        onLongClick = { anchor.show() },
                        onClick = { pick(host.id) },
                    ) { ComputerRow(app, host, waiting[host.id] ?: 0, on, full) }
                    PopMenu(anchor) {
                        val name = host.state.collectSliceAsState { it.name }.value
                        buildList {
                            if (index > 0) {
                                add(PopItem(name = KettuStrings.t("Move up"), icon = KettuIcon.ArrowUp) { app.moveHost(index, index - 1) })
                            }
                            if (index < hosts.lastIndex) {
                                add(PopItem(name = KettuStrings.t("Move down"), icon = KettuIcon.ArrowDown) { app.moveHost(index, index + 1) })
                            }
                            add(PopItem(name = KettuStrings.tf("Open %@", name), icon = KettuIcon.Laptop) { go(AppRoute.Host(host.id)) })
                        }
                    }
                }
            }
            if (!several) {
                Text(
                    KettuStrings.t("Add another computer to see its sessions here too."),
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    style = KettuType.facts,
                    color = colors.ink3,
                )
                DrawerCard {
                    PressRow(selected = false, onClick = { go(AppRoute.AddComputer) }) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.width(20.dp), Alignment.Center) {
                                KettuIconView(KettuIcon.Plus, size = 18.dp, tint = colors.control)
                            }
                            Text(KettuStrings.t("Add a computer"), style = listText(16f), color = colors.control)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Palette.colors.card),
        content = content,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PressRow(
    selected: Boolean,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val haptics = rememberKettuHaptics()
    Box(
        modifier
            .fillMaxWidth()
            .then(if (pressed) Modifier.background(Palette.colors.hover) else Modifier)
            .combinedClickable(
                interactionSource = press,
                indication = null,
                role = Role.Button,
                onLongClick = onLongClick?.let { held ->
                    {
                        haptics.longPress()
                        held()
                    }
                },
                onClick = onClick,
            )
            .semantics { this.selected = selected },
    ) { content() }
}

@Composable
private fun AllRow(hosts: List<HostModel>, needs: Int, on: Boolean) {
    val colors = Palette.colors
    val online = hosts.count { it.state.collectSliceAsState { state -> state.isLive }.value }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(20.dp), Alignment.Center) { KettuIconView(KettuIcon.Layers, size = 19.dp, tint = colors.ink) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            LineText(KettuStrings.t("All computers"), listText(16f, FontWeight.Medium), colors.ink)
            LineText(KettuStrings.tf("%d of %d online", online, hosts.size), KettuType.facts, colors.ink3)
        }
        NeedsAndCheck(needs, on)
    }
}

/** How many wait there, and the check on the chosen one. */
@Composable
private fun NeedsAndCheck(count: Int, on: Boolean) {
    val colors = Palette.colors
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (count > 0) Text(needs(count), style = listText(15f), color = colors.att, maxLines = 1, softWrap = false)
        if (on) KettuIconView(KettuIcon.Check, size = 17.dp, tint = colors.control)
    }
}

/**
 * One computer: its name, how it is reached and what runs there, then its CPU, memory and disk
 * while it is connected.
 */
@Composable
private fun ComputerRow(app: AppModel, host: HostModel, needs: Int, on: Boolean, full: Boolean) {
    val colors = Palette.colors
    val state by host.state.collectAsState()
    val measured = state.isLive && host.offersLoad
    if (measured) {
        DisposableEffect(host) {
            host.startWatchingLoad()
            onDispose { host.stopWatchingLoad() }
        }
    }
    val load = if (measured) state.liveLoad?.load ?: state.load else null
    Row(
        Modifier.fillMaxWidth().alpha(if (state.isAway) 0.5f else 1f).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.padding(top = 1.dp).width(20.dp), Alignment.Center) {
            HostSystemIcon(system = state.platform, size = 20.dp, tint = colors.ink)
        }
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                LineText(state.name, listText(16f, FontWeight.Medium), colors.ink, Modifier.weight(1f))
                NeedsAndCheck(needs, on)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                ComputerDot(state, size = 7.dp)
                val way = way(app, host, state)
                ShortFirst(Modifier.weight(1f), gap = 8.dp) {
                    LineText(way, KettuType.facts, if (state.needsKettuUpdate) colors.warning else colors.ink3)
                    load?.battery?.let { BatteryMark(it, full) }
                }
            }
            if (measured) Meters(load, full)
        }
    }
}

/** "Official relay · Tokyo · 2 running". */
@Composable
private fun way(app: AppModel, host: HostModel, state: HostUiState): String {
    val regions by app.regionSnapshot.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    if (state.linkVisual == HostLinkVisual.Reconnecting) {
        LaunchedEffect(host) {
            while (true) {
                now = System.currentTimeMillis()
                delay(30_000)
            }
        }
    }
    val running = computeHostHomeCounts(host, state).running
    return listOfNotNull(
        state.pickerConnection(regions, app.regions.main, now),
        if (running > 0) KettuStrings.tf("%d running", running) else null,
    ).joinToString(" · ")
}

/** One or two parts of a line, the second at its end; see [shareLine] for when both don't fit. */
@Composable
private fun ShortFirst(modifier: Modifier, gap: Dp, content: @Composable () -> Unit) = Layout(content, modifier) { parts, constraints ->
    val room = constraints.maxWidth - if (parts.size > 1) gap.roundToPx() else 0
    val (first, second) = shareLine(
        parts.first().maxIntrinsicWidth(constraints.maxHeight),
        parts.getOrNull(1)?.maxIntrinsicWidth(constraints.maxHeight) ?: 0,
        room,
    )
    val placed = parts.zip(listOf(first, second)) { part, width -> part.measure(Constraints(maxWidth = width)) }
    val height = placed.maxOf { it.height }
    layout(constraints.maxWidth, height) {
        placed.forEachIndexed { index, part ->
            part.placeRelative(if (index == 0) 0 else constraints.maxWidth - part.width, (height - part.height) / 2)
        }
    }
}

/**
 * How wide two texts of a line are in [room]. When both don't fit, the shorter keeps all its words
 * up to half of the line and the longer is cut, as a line on iOS shares its width.
 */
internal fun shareLine(first: Int, second: Int, room: Int): Pair<Int, Int> {
    if (first + second <= room) return first to second
    val short = minOf(first, second, room / 2)
    return if (first <= second) short to room - short else room - short to short
}

@Composable
private fun BatteryMark(battery: HostBattery, full: Boolean) {
    val colors = Palette.colors
    val percent = battery.percent?.roundToInt()
    val icon = when {
        battery.charging -> KettuIcon.BatteryCharging
        percent != null && percent <= 5 -> KettuIcon.BatteryEmpty
        percent != null && percent <= 20 -> KettuIcon.BatteryLow
        else -> KettuIcon.BatteryFull
    }
    val tint = when (battery.level) {
        LoadLevel.CRITICAL -> colors.danger
        LoadLevel.WARN -> colors.warning
        LoadLevel.OK -> colors.ink3
    }
    val left = if (full && battery.onBattery) formatMinutesLeft(battery.minutesLeft) else null
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        KettuIconView(icon, size = 14.dp, tint = tint, contentDescription = KettuStrings.t("Battery"))
        val text = listOfNotNull(percent?.let { "$it%" }, left?.let { KettuStrings.tf("%@ left", it) }).joinToString(" · ")
        if (text.isNotEmpty()) LineText(text, KettuType.facts.tabular, tint, Modifier.weight(1f, fill = false))
    }
}

@Composable
private fun Meters(load: HostLoad?, full: Boolean) {
    val colors = Palette.colors
    val meters: @Composable (Modifier) -> Unit = { part ->
        LoadMeter(
            KettuStrings.t("CPU"),
            load?.let { loadPercent(it.cpu.percent) },
            (load?.cpu?.percent ?: 0.0) / 100,
            LoadLevel.OK,
            if (full) load?.let(::cores) else null,
            part,
        )
        LoadMeter(
            KettuStrings.t("Computer memory"),
            load?.let { loadPercent(it.memory.percent) },
            (load?.memory?.percent ?: 0.0) / 100,
            load?.memory?.level ?: LoadLevel.OK,
            if (full) load?.let { memoryOf(it.memory) } else null,
            part,
        )
        LoadMeter(
            KettuStrings.t("Disk"),
            load?.let { it.disk?.let { disk -> scaledBytes(disk.free, 1000.0) } ?: "–" },
            load?.disk?.usedShare ?: 0.0,
            load?.disk?.level ?: LoadLevel.OK,
            if (full) load?.disk?.let { KettuStrings.tf("free of %@", scaledBytes(it.total, 1000.0)) } else null,
            part,
        )
    }
    // The largest text sizes need the whole width for a name and its value.
    if (LocalDensity.current.fontScale >= 1.5f) {
        Column(Modifier.padding(top = 9.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { meters(Modifier.fillMaxWidth()) }
    } else {
        Row(Modifier.padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) { meters(Modifier.weight(1f)) }
    }
    val network = load?.network
    val power = load?.power?.primaryReading
    AnimatedVisibility(full && (network != null || power != null)) {
        val style = listText(12f).tabular
        Row(Modifier.fillMaxWidth().padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (network != null) {
                Text(KettuStrings.t("Network"), style = style, color = colors.ink3, maxLines = 1)
                Text("↓ ${formatRate(network.receivePerSecond)}", style = style, color = colors.ink, maxLines = 1)
                Text("↑ ${formatRate(network.sendPerSecond)}", style = style, color = colors.ink, maxLines = 1)
            }
            Spacer(Modifier.weight(1f))
            if (power != null) {
                Text(KettuStrings.t("Power"), style = style, color = colors.ink3, maxLines = 1)
                Text(
                    HostPowerLoad.formatWatts(power.watts),
                    style = style.copy(fontWeight = FontWeight.Medium),
                    color = colors.ink,
                    maxLines = 1,
                )
            }
        }
    }
}

/** A share as a short bar under its name and value; [value] is null until the first reading. */
@Composable
private fun LoadMeter(name: String, value: String?, share: Double, level: LoadLevel, note: String?, modifier: Modifier) {
    val colors = Palette.colors
    val ink = when (level) {
        LoadLevel.OK -> colors.ink
        LoadLevel.WARN -> colors.warning
        LoadLevel.CRITICAL -> colors.danger
    }
    val fill = when (level) {
        LoadLevel.OK -> colors.limitOk
        LoadLevel.WARN -> colors.limitWarn
        LoadLevel.CRITICAL -> colors.limitBad
    }
    val shown by animateFloatAsState(share.toFloat().coerceIn(0f, 1f), Motion.snappy(), label = "load")
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val style = listText(12f)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), style = style, color = colors.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (value != null) {
                Text(value, style = style.copy(fontWeight = FontWeight.Medium).tabular, color = ink, maxLines = 1, softWrap = false)
            } else {
                Box(Modifier.size(24.dp, 10.dp).clip(RoundedCornerShape(3.dp)).background(colors.subtle))
            }
        }
        Spacer(
            Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(colors.ringTrack).drawBehind {
                if (value != null) {
                    drawRoundRect(fill, size = Size(maxOf(size.height, size.width * shown), size.height), cornerRadius = CornerRadius(size.height / 2))
                }
            },
        )
        if (note != null) LineText(note, listText(11f).tabular, colors.ink3)
    }
}

/** "52%", or "<1%" for a share above nothing that rounds to it. */
private fun loadPercent(value: Double): String = if (value > 0 && value < 1) "<1%" else "${value.roundToInt()}%"

private val ByteUnits = listOf("B", "KB", "MB", "GB", "TB")

/** Disks count in steps of 1000 and memory in steps of 1024, as systems show them. */
private fun scaledBytes(bytes: Double, step: Double): String {
    var value = maxOf(0.0, bytes)
    var unit = 0
    while (unit < ByteUnits.lastIndex && (value * 10).roundToInt() / 10.0 >= 1000) {
        value /= step
        unit++
    }
    val whole = value >= 100 || (if (step == 1000.0) unit == 0 else unit < 2)
    val figure = String.format(Locale.US, if (whole) "%.0f" else "%.1f", value).removeSuffix(".0")
    return "$figure ${ByteUnits[unit]}"
}

/** "25.6 of 36 GB", the unit said once when both share it. */
private fun memoryOf(memory: HostLoad.Memory): String {
    val total = scaledBytes(memory.total, 1024.0)
    val used = scaledBytes(memory.used, 1024.0)
    val same = used.substringAfter(' ') == total.substringAfter(' ')
    return KettuStrings.tf("%@ of %@", if (same) used.substringBefore(' ') else used, total)
}

private fun cores(load: HostLoad): String {
    val count = String.format(Locale.US, "%.1f", load.cpu.cores).removeSuffix(".0")
    return KettuStrings.tf(if (load.container) "Limited to %@ cores" else "%@ cores", count)
}

// MARK: What Home's list shows

private fun sortName(sort: HomeProjectSort) = KettuStrings.t(
    when (sort) {
        HomeProjectSort.CUSTOM -> "Custom order"
        HomeProjectSort.RECENT -> "Recent"
        HomeProjectSort.NAME -> "Name"
    },
)

/**
 * What Home's list shows and how: by computer or flat, its order, what it is narrowed to, and what
 * acts on many sessions at once.
 */
@Composable
private fun homeViewItems(app: AppModel, onNavigate: (AppRoute) -> Unit, leave: () -> Unit): List<PopItem> {
    val state by app.state.collectAsState()
    val hosts = state.hosts.filter { it.id == state.hostFilter }.ifEmpty { state.hosts }
    val pairs = hosts.map { it to it.state.collectAsState().value }
    val routines by app.requests.state.collectSliceAsState { it.routinesByHost }
    val all = state.hosts.map { it.state.collectAsState().value }
    val folds = remember(pairs) {
        val shown = shownProjectBotIds(all)
        pairs.flatMap { (host, its) -> HomeProject.rowsForHost(host, its, shown) }.filter { it.nodes.isNotEmpty() }.map { it.foldKey }
    }
    val folded = folds.all { state.homeFolds[it] == false }
    val idle = remember(pairs, routines) { idleBots(pairs, routines).isNotEmpty() }
    fun archived(host: HostModel) {
        leave()
        onNavigate(AppRoute.ArchivedSessions(host.id))
    }
    return buildList {
        if (state.hosts.size > 1) {
            add(
                PopItem(
                    name = KettuStrings.t("By computer"),
                    icon = KettuIcon.Laptop,
                    on = state.homeProjectLayout == HomeProjectLayout.COMPUTER,
                ) { app.setHomeProjectLayout(HomeProjectLayout.COMPUTER) },
            )
            add(
                PopItem(name = KettuStrings.t("Flat"), icon = KettuIcon.List, on = state.homeProjectLayout == HomeProjectLayout.FLAT) {
                    app.setHomeProjectLayout(HomeProjectLayout.FLAT)
                },
            )
            add(PopItem.line)
        }
        add(
            PopItem(
                name = KettuStrings.t("Sort"),
                icon = KettuIcon.Sort,
                value = sortName(state.homeProjectSort),
                more = HomeProjectSort.entries.map { sort ->
                    PopItem(name = sortName(sort), on = state.homeProjectSort == sort) { app.setHomeProjectSort(sort) }
                },
            ),
        )
        add(
            PopItem(
                name = KettuStrings.t("Only show"),
                icon = KettuIcon.Filter,
                value = state.homeOnly.label,
                more = HomeOnly.entries.map { only ->
                    PopItem(name = only.label, on = state.homeOnly == only) { app.setHomeOnly(only) }
                } + PopItem.line + PopItem(
                    name = KettuStrings.t("Projects without sessions"),
                    on = state.homeShowEmptyProjects,
                    stays = true,
                ) { app.setHomeShowEmptyProjects(!state.homeShowEmptyProjects) },
            ),
        )
        add(
            PopItem(
                name = KettuStrings.t(if (folded) "Expand all" else "Collapse all"),
                icon = if (folded) KettuIcon.Expand else KettuIcon.Shrink,
            ) { app.setHomeFolds(folds.associateWith { folded }) },
        )
        add(PopItem.line)
        add(
            PopItem(name = KettuStrings.t("Select sessions"), icon = KettuIcon.CheckCircle) {
                leave()
                app.setSelectingSessions(true)
            },
        )
        val archivedName = KettuStrings.t("Archived sessions")
        if (hosts.size == 1) {
            add(PopItem(name = archivedName, icon = KettuIcon.ArchiveBox) { archived(hosts.first()) })
        } else if (hosts.size > 1) {
            add(
                PopItem(
                    name = archivedName,
                    icon = KettuIcon.ArchiveBox,
                    more = pairs.map { (host, its) ->
                        PopItem(
                            name = its.name,
                            art = { HostSystemIcon(system = its.platform, size = 17.dp, tint = Palette.colors.ink) },
                        ) { archived(host) }
                    },
                ),
            )
        }
        // The bar above the tabs opens it while something waits; what was handled is read from here.
        add(
            PopItem(name = KettuStrings.t("Overview"), icon = KettuIcon.Overview) {
                leave()
                onNavigate(AppRoute.Overview)
            },
        )
        if (idle) {
            add(
                PopItem(name = KettuStrings.t("Clean up unused Bots…"), icon = KettuIcon.Bot) {
                    leave()
                    app.setCleaningBots(true)
                },
            )
        }
    }
}
