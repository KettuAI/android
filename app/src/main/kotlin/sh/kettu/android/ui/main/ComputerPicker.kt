package sh.kettu.android.ui.main

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.RelayDisplay
import sh.kettu.android.theme.HostSystemIcon
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.ConnectionStatusDot
import sh.kettu.android.ui.common.DropdownMenu
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.common.KettuCard
import sh.kettu.android.ui.common.KettuGlassStyle
import sh.kettu.android.ui.common.ModalBottomSheet
import sh.kettu.android.ui.common.kettuGlass
import sh.kettu.android.ui.common.kettuPressScale
import sh.kettu.android.ui.home.buildHostHomeTree
import sh.kettu.kit.remote.ClosingReason
import sh.kettu.kit.remote.HostReach
import sh.kettu.kit.remote.Relay
import sh.kettu.kit.remote.RelayRegionService
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Formats how this device reaches the computer for [ComputerPickerSheet] and quick menu:
 * `"Same network"`, `"Kettu relay · Tokyo"`, `"Your relay"`, `"Reconnecting · 2 min"`,
 * `"Offline since yesterday, 22:14"`, or `"Needs a Kettu update"`.
 */
fun HostUiState.pickerConnection(
    regionSnapshot: RelayRegionService.Snapshot = RelayRegionService.Snapshot(),
    main: String = Relay.MAIN,
    nowMs: Long = System.currentTimeMillis(),
): String {
    if (needsKettuUpdate) return KettuStrings.t("Needs a Kettu update")
    if (linkVisual != HostLinkVisual.Online && isActivelyRestartingForUpdate(nowMs)) {
        return KettuStrings.t("Restarting to install update…")
    }
    return when (effectiveLinkVisual(nowMs)) {
        HostLinkVisual.Online -> when (val r = reach) {
            is HostReach.Direct -> KettuStrings.t("Same network")
            is HostReach.Relay -> {
                if (RelayDisplay.isOwnRelayRoute(r, this, regionSnapshot, main)) {
                    KettuStrings.t("Your relay")
                } else {
                    val region = RelayDisplay.resolveOfficialRelayRegionName(
                        origin = r.origin,
                        snapshot = regionSnapshot,
                        main = main,
                        regionHint = r.region,
                    )
                    KettuStrings.tf("Kettu relay · %@", region)
                }
            }
            else -> KettuStrings.t("Online")
        }
        HostLinkVisual.Connecting -> KettuStrings.t("Connecting…")
        HostLinkVisual.Reconnecting -> {
            val since = disconnectedAtMs
            val elapsedSec = if (since != null) (nowMs - since) / 1000L else 0L
            if (elapsedSec >= 60L) {
                val mins = (elapsedSec / 60L).toInt()
                "${KettuStrings.t("Reconnecting")} · ${KettuStrings.tf("%d min", mins)}"
            } else {
                KettuStrings.t("Reconnecting…")
            }
        }
        HostLinkVisual.Failed -> closingReasonNotice(closingReason) ?: KettuStrings.t("Can’t connect")
        HostLinkVisual.Offline -> {
            val since = lastOnlineMs ?: disconnectedAtMs
            if (since != null && since > 0L) {
                KettuStrings.tf("Offline since %@", formatOfflineSeen(since, nowMs))
            } else {
                KettuStrings.t("Offline")
            }
        }
    }
}

private fun closingReasonNotice(reason: ClosingReason?): String? = when (reason) {
    ClosingReason.REMOVED -> KettuStrings.t("Removed from this computer")
    ClosingReason.REJECTED -> KettuStrings.t("Access refused")
    ClosingReason.UPDATE_CLIENT -> KettuStrings.t("Update Kettu on this device")
    ClosingReason.UPDATE_HOST -> KettuStrings.t("Needs a Kettu update")
    ClosingReason.OTHER_ACCOUNT -> KettuStrings.t("Signed in to another account")
    ClosingReason.REMOTE_OFF -> KettuStrings.t("Remote access is off")
    ClosingReason.STOPPING -> KettuStrings.t("Kettu is restarting")
    ClosingReason.UNAVAILABLE -> KettuStrings.t("Computer is unavailable")
    ClosingReason.INVALID -> KettuStrings.t("Can’t connect")
    null -> null
}

internal fun formatOfflineSeen(
    epochMs: Long,
    nowMs: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
): String {
    val dt = Instant.ofEpochMilli(epochMs).atZone(zoneId)
    val nowDate = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
    val date: LocalDate = dt.toLocalDate()
    val timeText = DateTimeFormatter.ofPattern("HH:mm", locale).format(dt)
    return when {
        date == nowDate -> timeText
        date == nowDate.minusDays(1) -> "${KettuStrings.t("yesterday")}, $timeText"
        else -> {
            val pattern = if (date.year == nowDate.year) "MMM d, HH:mm" else "yyyy/MM/dd HH:mm"
            DateTimeFormatter.ofPattern(pattern, locale).format(dt)
        }
    }
}

/** Subtitle builders for the computer picker sheet and quick menu. */
object ComputerLines {
    /** `"2 of 3 online · 1 needs you"`. */
    fun all(hostStates: List<HostUiState>, needs: Int): String {
        val online = hostStates.count { it.effectiveLinkVisual() == HostLinkVisual.Online }
        val parts = mutableListOf(KettuStrings.tf("%d of %d online", online, hostStates.size))
        if (needs > 0) parts.add(KettuStrings.tf("%d needs you", needs))
        return parts.joinToString(" · ")
    }

    /** `"Kettu relay · Tokyo · 2 running · 1 needs you"`. */
    fun host(
        hostState: HostUiState,
        running: Int,
        needs: Int,
        regionSnapshot: RelayRegionService.Snapshot = RelayRegionService.Snapshot(),
        main: String = Relay.MAIN,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        val parts = mutableListOf(hostState.pickerConnection(regionSnapshot, main, nowMs))
        if (running > 0) parts.add(KettuStrings.tf("%d running", running))
        if (needs > 0) parts.add(KettuStrings.tf("%d needs you", needs))
        return parts.joinToString(" · ")
    }
}

/** Computer state indicator: still amber dot while awaiting a Kettu update, else connection mark. */
@Composable
fun ComputerDot(
    hostState: HostUiState,
    size: Dp = 7.dp,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    if (hostState.needsKettuUpdate) {
        Box(
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(colors.limitWarn),
        )
    } else {
        ConnectionStatusDot(state = hostState.effectiveLinkVisual(), size = size, modifier = modifier)
    }
}

/**
 * Compact capsule beside the Account avatar showing either `"All"` or the picked computer's OS
 * mark, name, and state dot:
 * - **Tap** opens [ComputerPickerSheet] (native M3 [ModalBottomSheet])
 * - **Long-press** opens a native [DropdownMenu] (`ComputerMenuItems`) for quick inline switching.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ComputerScopeCapsule(
    app: AppModel,
    onNavigate: (AppRoute) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    val haptic = LocalHapticFeedback.current
    val appState by app.state.collectAsState()
    val regionSnapshot by app.regionSnapshot.collectAsState()
    val hosts = appState.hosts
    val hostStates = hosts.associate { it.id to it.state.collectAsState().value }
    val pickedId = appState.hostFilter?.takeIf { id -> hosts.any { it.id == id } }
    val pickedState = pickedId?.let { hostStates[it] }

    var sheetOpen by remember { mutableStateOf(false) }
    var quickMenuOpen by remember { mutableStateOf(false) }

    val countsByHost = remember(hosts, hostStates) {
        hosts.associate { h ->
            val st = hostStates[h.id]
            val counts = if (st != null) computeHostHomeCounts(h, st) else HostHomeCounts(0, 0)
            h.id to counts
        }
    }

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .kettuPressScale(pressedScale = 0.95f)
                .kettuGlass(
                    shape = CircleShape,
                    style = KettuGlassStyle.Surface,
                    shadowElevation = 4.dp,
                )
                .combinedClickable(
                    onClick = { sheetOpen = true },
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        quickMenuOpen = true
                    },
                ),
        ) {
            Row(
                modifier = Modifier
                    .height(38.dp)
                    .padding(start = 11.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (pickedState == null) {
                    KettuIconView(icon = KettuIcon.Layers, size = 16.dp, tint = colors.ink)
                    Text(
                        text = KettuStrings.t("All"),
                        style = KettuType.buttonSmall.copy(fontSize = 14.5.sp),
                        color = colors.ink,
                        maxLines = 1,
                    )
                } else {
                    HostSystemIcon(system = pickedState.platform, size = 15.dp, tint = colors.ink)
                    Text(
                        text = pickedState.name,
                        style = KettuType.buttonSmall.copy(fontSize = 14.5.sp),
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 132.dp),
                    )
                    ComputerDot(hostState = pickedState, size = 7.dp)
                }
                KettuIconView(icon = KettuIcon.ChevronDown, size = 13.dp, tint = colors.ink3)
            }
        }

        // Long-press quick switch DropdownMenu (ComputerMenuItems)
        DropdownMenu(
            expanded = quickMenuOpen,
            onDismissRequest = { quickMenuOpen = false },
        ) {
            if (hosts.isNotEmpty()) {
                val allStates = hosts.mapNotNull { hostStates[it.id] }
                val totalNeeds = countsByHost.values.sumOf { it.needs }
                DropdownMenuItem(
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = KettuStrings.t("All"),
                                style = KettuType.rowTitle.copy(fontSize = 14.5.sp),
                                color = colors.ink,
                            )
                            Text(
                                text = ComputerLines.all(allStates, needs = totalNeeds),
                                style = KettuType.facts,
                                color = colors.ink3,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    leadingIcon = { KettuIconView(icon = KettuIcon.Layers, size = 16.dp, tint = colors.ink) },
                    trailingIcon = if (pickedId == null) {
                        { KettuIconView(icon = KettuIcon.Check, size = 16.dp, tint = colors.control) }
                    } else null,
                    onClick = {
                        quickMenuOpen = false
                        app.pickComputer(null)
                    },
                )
                hosts.forEach { host ->
                    val st = hostStates[host.id] ?: return@forEach
                    val c = countsByHost[host.id] ?: HostHomeCounts(0, 0)
                    DropdownMenuItem(
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = st.name,
                                    style = KettuType.rowTitle.copy(fontSize = 14.5.sp),
                                    color = colors.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = ComputerLines.host(
                                        hostState = st,
                                        running = c.running,
                                        needs = c.needs,
                                        regionSnapshot = regionSnapshot,
                                        main = app.regions.main,
                                    ),
                                    style = KettuType.facts,
                                    color = if (st.needsKettuUpdate) colors.warning else colors.ink3,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                        leadingIcon = { HostSystemIcon(system = st.platform, size = 16.dp, tint = colors.ink) },
                        trailingIcon = if (pickedId == host.id) {
                            { KettuIconView(icon = KettuIcon.Check, size = 16.dp, tint = colors.control) }
                        } else null,
                        onClick = {
                            quickMenuOpen = false
                            app.pickComputer(host.id)
                        },
                    )
                }
                HorizontalDivider(thickness = 0.5.dp, color = colors.line)
            }
            DropdownMenuItem(
                text = { Text(KettuStrings.t("Add a computer…"), style = KettuType.rowTitle.copy(fontSize = 14.5.sp), color = colors.ink) },
                leadingIcon = { KettuIconView(icon = KettuIcon.Plus, size = 16.dp, tint = colors.ink) },
                onClick = {
                    quickMenuOpen = false
                    onNavigate(AppRoute.AddComputer)
                },
            )
            DropdownMenuItem(
                text = { Text(KettuStrings.t("Manage computers…"), style = KettuType.rowTitle.copy(fontSize = 14.5.sp), color = colors.ink) },
                leadingIcon = { KettuIconView(icon = KettuIcon.Computer, size = 16.dp, tint = colors.ink) },
                onClick = {
                    quickMenuOpen = false
                    onNavigate(AppRoute.Hosts)
                },
            )
        }
    }

    if (sheetOpen) {
        ComputerPickerSheet(
            app = app,
            hosts = hosts,
            hostStates = hostStates,
            countsByHost = countsByHost,
            pickedId = pickedId,
            regionSnapshot = regionSnapshot,
            onDismiss = { sheetOpen = false },
            onNavigate = { route ->
                sheetOpen = false
                onNavigate(route)
            },
        )
    }
}

internal data class HostHomeCounts(
    val running: Int,
    val needs: Int,
)

internal fun computeHostHomeCounts(host: HostModel, st: HostUiState): HostHomeCounts {
    val nodes = buildHostHomeTree(host, st)
    val needs = nodes.sumOf { it.requestsCount } + st.waitingBotWorkSessions.size
    val running = nodes.count { it.running && !it.needsYou }
    return HostHomeCounts(running = running, needs = needs)
}

/**
 * Native M3 [ModalBottomSheet] computer scope picker with live ticking reconnect minutes,
 * running/needs-you badges, checkmark, Add a computer, and Manage computers.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComputerPickerSheet(
    app: AppModel,
    hosts: List<HostModel>,
    hostStates: Map<String, HostUiState>,
    countsByHost: Map<String, HostHomeCounts>,
    pickedId: String?,
    regionSnapshot: RelayRegionService.Snapshot,
    onDismiss: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val colors = Palette.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // Tick every 30s while any host is reconnecting so "Reconnecting · X min" stays live.
    val anyReconnecting = hosts.any { hostStates[it.id]?.effectiveLinkVisual() == HostLinkVisual.Reconnecting }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(anyReconnecting) {
        while (anyReconnecting) {
            delay(30_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.app,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header: Close / "Computers" / + Add a computer
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(colors.subtle)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    KettuIconView(icon = KettuIcon.Close, size = 15.dp, tint = colors.ink2)
                }
                Text(
                    text = KettuStrings.t("Computers"),
                    style = KettuType.navTitle.copy(fontSize = 17.sp),
                    color = colors.ink,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                )
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(colors.subtle)
                        .clickable { onNavigate(AppRoute.AddComputer) },
                    contentAlignment = Alignment.Center,
                ) {
                    KettuIconView(icon = KettuIcon.Plus, size = 16.dp, tint = colors.ink)
                }
            }

            if (hosts.isNotEmpty()) {
                val allStates = hosts.mapNotNull { hostStates[it.id] }
                val totalNeeds = countsByHost.values.sumOf { it.needs }
                val onlineCount = allStates.count { it.effectiveLinkVisual(nowMs) == HostLinkVisual.Online }

                // All computers row
                KettuCard(modifier = Modifier.fillMaxWidth()) {
                    PickerChoiceRow(
                        selected = pickedId == null,
                        needs = totalNeeds,
                        onClick = {
                            onDismiss()
                            app.pickComputer(null)
                        },
                    ) {
                        KettuIconView(icon = KettuIcon.Layers, size = 20.dp, tint = colors.ink)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = KettuStrings.t("All"),
                                style = KettuType.rowTitle,
                                color = colors.ink,
                            )
                            Text(
                                text = KettuStrings.tf("%d of %d online", onlineCount, allStates.size),
                                style = KettuType.facts,
                                color = colors.ink3,
                            )
                        }
                    }
                }

                // Individual computers section
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    KettuCard(modifier = Modifier.fillMaxWidth()) {
                        hosts.forEachIndexed { idx, host ->
                            val st = hostStates[host.id] ?: return@forEachIndexed
                            val c = countsByHost[host.id] ?: HostHomeCounts(0, 0)
                            val visual = st.effectiveLinkVisual(nowMs)
                            val subtitle = ComputerLines.host(
                                hostState = st,
                                running = c.running,
                                needs = 0,
                                regionSnapshot = regionSnapshot,
                                main = app.regions.main,
                                nowMs = nowMs,
                            )
                            PickerChoiceRow(
                                selected = pickedId == host.id,
                                needs = c.needs,
                                modifier = Modifier.alpha(if (visual == HostLinkVisual.Offline) 0.55f else 1f),
                                onClick = {
                                    onDismiss()
                                    app.pickComputer(host.id)
                                },
                            ) {
                                HostSystemIcon(system = st.platform, size = 20.dp, tint = colors.ink)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = st.name,
                                        style = KettuType.rowTitle,
                                        color = colors.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        ComputerDot(hostState = st, size = 7.dp)
                                        Text(
                                            text = subtitle,
                                            style = KettuType.facts,
                                            color = if (st.needsKettuUpdate) colors.warning else colors.ink3,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            if (idx < hosts.lastIndex) {
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = colors.line,
                                    modifier = Modifier.padding(start = 46.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = if (hosts.size > 1) {
                            KettuStrings.t("Sessions, Artifacts, Routines and Usage show the computer you pick.")
                        } else {
                            KettuStrings.t("Add another computer to see its sessions here too.")
                        },
                        style = KettuType.facts,
                        color = colors.ink3,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }

            // Actions section
            KettuCard(modifier = Modifier.fillMaxWidth()) {
                if (hosts.size < 2) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onNavigate(AppRoute.AddComputer) }
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        KettuIconView(icon = KettuIcon.Plus, size = 19.dp, tint = colors.primaryInk)
                        Text(
                            text = KettuStrings.t("Add a computer"),
                            style = KettuType.rowTitle.copy(fontWeight = FontWeight.Medium),
                            color = colors.primaryInk,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = colors.line,
                        modifier = Modifier.padding(start = 46.dp),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onNavigate(AppRoute.Hosts) }
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    KettuIconView(icon = KettuIcon.Computer, size = 19.dp, tint = colors.ink)
                    Text(
                        text = KettuStrings.t("Manage computers"),
                        style = KettuType.rowTitle,
                        color = colors.ink,
                        modifier = Modifier.weight(1f),
                    )
                    KettuIconView(icon = KettuIcon.ChevronRight, size = 14.dp, tint = colors.faint)
                }
            }
        }
    }
}

@Composable
private fun PickerChoiceRow(
    selected: Boolean,
    needs: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingContent: @Composable () -> Unit,
) {
    val colors = Palette.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leadingContent()
        }
        if (needs > 0) {
            Text(
                text = KettuStrings.tf("%d needs you", needs),
                style = KettuType.facts.copy(fontWeight = FontWeight.Medium),
                color = colors.att,
                maxLines = 1,
            )
        }
        KettuIconView(
            icon = KettuIcon.Check,
            size = 17.dp,
            tint = colors.control,
            modifier = Modifier.alpha(if (selected) 1f else 0f),
        )
    }
}
