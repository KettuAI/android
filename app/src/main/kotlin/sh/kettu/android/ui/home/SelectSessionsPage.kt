package sh.kettu.android.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import sh.kettu.android.ui.common.kettuGlass
import sh.kettu.android.ui.common.BarSpec
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.HostSystemIcon
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.AlertDialog
import sh.kettu.android.ui.common.GlassButton
import sh.kettu.android.ui.common.HomeSize
import sh.kettu.android.ui.common.rememberKeptOpen
import sh.kettu.android.ui.common.rememberKeptState
import sh.kettu.android.ui.common.rememberKettuHaptics
import sh.kettu.kit.model.SessionAttention
import sh.kettu.kit.model.SessionSummary

private class SelectGroup(val host: HostModel, val state: HostUiState, val projects: List<HomeProject>)

/** Every project's own sessions, on the computers that can take a change now. */
private fun selectable(hosts: List<Pair<HostModel, HostUiState>>, shownBotIds: Set<String>): List<SelectGroup> =
    hosts.filter { it.second.isLive }.mapNotNull { (host, state) ->
        val projects = HomeProject.rowsForHost(host, state, shownBotIds).mapNotNull { item ->
            val nodes = item.rows.flatMap { it.nodes }.filter { it.session != null && it.workBotId == null }
            if (nodes.isEmpty()) null else item.copy(nodes = nodes)
        }
        val (named, loose) = projects.partition { it.project != null }
        if (projects.isEmpty()) null else SelectGroup(host, state, named + loose)
    }

/**
 * A bar whose buttons are as wide as their words. The title stands in the middle of the bar, or as
 * near to it as the buttons let it.
 */
@Composable
private fun TitleBetween(
    modifier: Modifier,
    leading: @Composable () -> Unit,
    title: @Composable () -> Unit,
    trailing: @Composable () -> Unit,
) = Layout(listOf(leading, title, trailing), modifier) { (lead, name, trail), constraints ->
    val gap = 8.dp.roundToPx()
    val width = constraints.maxWidth
    val loose = Constraints(maxWidth = width)
    val start = lead.first().measure(loose)
    val end = trail.first().measure(loose)
    val room = (width - start.width - end.width - gap * 2).coerceAtLeast(0)
    val middle = name.first().measure(Constraints(maxWidth = room))
    val height = maxOf(52.dp.roundToPx(), start.height, middle.height, end.height)
    layout(width, height) {
        val first = start.width + gap
        val last = (width - end.width - gap - middle.width).coerceAtLeast(first)
        start.placeRelative(0, (height - start.height) / 2)
        middle.placeRelative(((width - middle.width) / 2).coerceIn(first, last), (height - middle.height) / 2)
        end.placeRelative(width - end.width, (height - end.height) / 2)
    }
}

/** Home's sessions with a circle before each, to pin, mark, archive or delete many at once. */
@Composable
internal fun SelectSessionsPage(
    app: AppModel,
    hosts: List<Pair<HostModel, HostUiState>>,
    shownBotIds: Set<String>,
    onClose: () -> Unit,
) {
    val colors = Palette.colors
    val haptics = rememberKettuHaptics()
    val groups = remember(hosts, shownBotIds) { selectable(hosts, shownBotIds) }
    val all = remember(groups) { groups.flatMap { it.projects }.flatMap { it.nodes } }
    var chosen by rememberKeptState("chosen") { emptyList<String>() }
    var deleting by rememberKeptOpen("deleting")
    val nowMs = remember { System.currentTimeMillis() }
    val marked = chosen.toSet()
    val picked = all.filter { it.stableListKey in marked }.mapNotNull { node -> node.session?.let { node.host to it } }
    fun choose(next: Set<String>) {
        haptics.segmentTick()
        chosen = next.toList()
    }
    fun act(each: (HostModel, SessionSummary) -> Unit) {
        picked.forEach { (host, summary) -> each(host, summary) }
        onClose()
    }
    val bar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 60.dp
    BackHandler(onBack = onClose)
    Column(
        Modifier
            .fillMaxSize()
            .background(colors.app)
            .clickable(remember { MutableInteractionSource() }, null, enabled = false) {}
            .statusBarsPadding(),
    ) {
        val whole = all.isNotEmpty() && picked.size == all.size
        TitleBetween(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            leading = { GlassButton(KettuIcon.Close, KettuStrings.t("Close"), onClick = onClose) },
            title = {
                Text(
                    if (picked.isEmpty()) KettuStrings.t("Select sessions") else KettuStrings.tf("%lld selected", picked.size),
                    Modifier.semantics { heading() },
                    style = KettuType.navTitle,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            trailing = {
                Text(
                    KettuStrings.t(if (whole) "Select none" else "Select all"),
                    Modifier
                        .kettuGlass(CircleShape, shadowElevation = 4.dp)
                        .clickable(remember { MutableInteractionSource() }, null, role = Role.Button) {
                            choose(if (whole) emptySet() else all.mapTo(HashSet()) { it.stableListKey })
                        }
                        .heightIn(min = 42.dp)
                        .wrapContentHeight()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    style = listText(16f, FontWeight.Medium),
                    color = colors.ink,
                    maxLines = 1,
                )
            },
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bar + 24.dp)) {
            groups.forEach { group ->
                if (groups.size > 1) {
                    stickyHeader(key = "host:${group.host.id}") {
                        HomeRowFrame(Modifier.background(colors.app).semantics { heading() }) {
                            Box(Modifier.width(HomeSize.Mark), Alignment.Center) {
                                HostSystemIcon(group.state.platform, size = 18.dp, tint = colors.ink)
                            }
                            LineText(group.state.name, listText(16f, FontWeight.SemiBold), colors.ink, Modifier.weight(1f))
                        }
                    }
                }
                group.projects.forEach { item ->
                    item(key = "project:${item.id}") {
                        val ids = item.nodes.map { it.stableListKey }
                        val whole = marked.containsAll(ids)
                        val hint = KettuStrings.t(if (whole) "Select none" else "Select all")
                        val press = remember { MutableInteractionSource() }
                        HomeRowFrame(
                            Modifier.clickable(press, null, role = Role.Button, onClickLabel = hint) {
                                choose(if (whole) marked - ids.toSet() else marked + ids)
                            },
                            press = press,
                        ) {
                            HomeProjectMark(item)
                            LineText(item.displayName, listText(17f), colors.ink, Modifier.weight(1f))
                        }
                    }
                    items(item.nodes, key = { "node:${it.stableListKey}" }) { node ->
                        val on = node.stableListKey in marked
                        val press = remember { MutableInteractionSource() }
                        HomeRowFrame(
                            Modifier
                                .clickable(press, null, role = Role.Checkbox) {
                                    choose(if (on) marked - node.stableListKey else marked + node.stableListKey)
                                }
                                .semantics { selected = on },
                            press = press,
                            spacing = 12.dp,
                        ) {
                            ChoiceCircle(on)
                            HomeNodeLabel(node, nowMs)
                        }
                    }
                }
            }
        }
        Spacer(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(bar + BarSpec.BottomFade).background(
                Brush.verticalGradient(0f to colors.app.copy(alpha = 0f), 0.4f to colors.app.copy(alpha = 0.7f), 1f to colors.app),
            ),
        )
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val pinned = picked.isNotEmpty() && picked.all { it.second.pinnedAt != null }
            GlassButton(
                if (pinned) KettuIcon.Unpin else KettuIcon.Pin,
                KettuStrings.t(if (pinned) "Unpin" else "Pin"),
                enabled = picked.isNotEmpty(),
            ) { act { host, summary -> host.togglePinSession(summary.id, !pinned) } }
            val unread = picked.filter { it.second.attention == SessionAttention.UNREAD }
            GlassButton(KettuIcon.CheckDouble, KettuStrings.t("Mark as read"), enabled = unread.isNotEmpty()) {
                unread.forEach { (host, summary) -> host.markSessionUnread(summary.id, false) }
                onClose()
            }
            GlassButton(KettuIcon.Archive, KettuStrings.t("Archive"), enabled = picked.isNotEmpty()) {
                app.archive(picked)
                onClose()
            }
            GlassButton(
                KettuIcon.Trash,
                KettuStrings.t("Delete"),
                enabled = picked.isNotEmpty(),
                tint = if (picked.isEmpty()) Color.Unspecified else colors.danger,
            ) { deleting = true }
        }
        }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            containerColor = colors.card,
            title = {
                Text(KettuStrings.tf("Delete %lld sessions?", picked.size), style = KettuType.navTitle, color = colors.ink)
            },
            text = {
                Text(
                    KettuStrings.t(
                        "They are deleted from the computer with everything in them. This cannot be undone.",
                    ),
                    style = KettuType.body,
                    color = colors.ink2,
                )
            },
            dismissButton = {
                TextButton(onClick = { deleting = false }) { Text(KettuStrings.t("Cancel"), color = colors.ink2) }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleting = false
                        act { host, summary -> host.deleteSession(summary.id) }
                    },
                ) { Text(KettuStrings.t("Delete"), color = colors.danger) }
            },
        )
    }
}

@Composable
private fun ChoiceCircle(on: Boolean) {
    val colors = Palette.colors
    Box(
        Modifier
            .size(22.dp)
            .then(
                if (on) Modifier.background(colors.control, CircleShape) else Modifier.border(1.4.dp, colors.faint, CircleShape),
            ),
        Alignment.Center,
    ) {
        if (on) KettuIconView(KettuIcon.Check, size = 13.dp, tint = Color.White)
    }
}
