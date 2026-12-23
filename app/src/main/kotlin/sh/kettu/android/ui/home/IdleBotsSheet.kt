package sh.kettu.android.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.words
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.bots.BotAvatarView
import sh.kettu.android.ui.bots.BotV2Labels
import sh.kettu.android.ui.common.AlertDialog
import sh.kettu.android.ui.common.DotMatrix
import sh.kettu.android.ui.common.DrawerBar
import sh.kettu.android.ui.common.KettuCard
import sh.kettu.android.ui.common.KettuDrawer
import sh.kettu.android.ui.common.LastTouch
import sh.kettu.android.ui.common.LocalPutAway
import sh.kettu.android.ui.common.rememberKept
import sh.kettu.android.ui.common.rememberKeptLive
import sh.kettu.android.ui.common.rememberKeptOpen
import sh.kettu.android.ui.common.rememberKeptScope
import sh.kettu.android.ui.common.rememberKeptState
import sh.kettu.kit.model.Routine

/** The Bots of these computers nothing has asked for in 30 days, which can be cleaned up. */
internal fun idleBots(
    hosts: List<Pair<HostModel, HostUiState>>,
    routinesByHost: Map<String, List<Routine>>,
    nowMs: Long = System.currentTimeMillis(),
): List<HomeBotItem> = hosts.filter { it.second.isLive }.flatMap { (host, state) ->
    val routines = routinesByHost[host.id].orEmpty().filter { it.enabled }
    state.bots.filter { bot ->
        bot.isIdleEligible(
            now = nowMs.toDouble(),
            hasRoutine = routines.any { it.agentId == bot.id || it.agentId == "bot:${bot.id}" },
            isChannelDefault = state.botChannels.any { it.config.defaultBotId == bot.id || it.connection(bot.id) != null },
        )
    }.map { HomeBotItem(host, state, it) }
}

/** The Bots nobody has used for a month: delete some, or keep them all. */
@Composable
internal fun IdleBotsCleanupSheet(items: List<HomeBotItem>, onDismiss: () -> Unit) {
    var working by rememberKeptOpen("working")
    var failure by rememberKeptLive<String?>("failed") { null }
    val at = rememberKept("at") { LastTouch.anchor() }
    KettuDrawer(
        visible = true,
        onClose = { if (!working) onDismiss() },
        anchor = at,
        title = KettuStrings.t("Clean up idle Bots"),
    ) {
        IdleBots(items, working, onWorking = { working = it }, onFailure = { failure = it })
    }
    failure?.let { reason ->
        val colors = Palette.colors
        AlertDialog(
            onDismissRequest = { failure = null },
            containerColor = colors.card,
            title = { Text(KettuStrings.t("Couldn't clean up Bots"), style = KettuType.navTitle, color = colors.ink) },
            text = { Text(reason, style = KettuType.body, color = colors.ink2) },
            confirmButton = {
                TextButton(onClick = { failure = null }) { Text(KettuStrings.t("OK"), color = colors.control) }
            },
        )
    }
}

@Composable
private fun IdleBots(
    items: List<HomeBotItem>,
    working: Boolean,
    onWorking: (Boolean) -> Unit,
    onFailure: (String) -> Unit,
) {
    val colors = Palette.colors
    val scope = rememberKeptScope()
    val putAway = LocalPutAway.current
    var picked by rememberKeptState("picked") { items.mapTo(HashSet()) { it.key }.toSet() }
    val chosen = items.filter { it.key in picked }

    /** Runs [work] with the buttons off; what it says went wrong keeps the drawer open. */
    fun run(work: suspend () -> String?) {
        onWorking(true)
        scope.launch {
            val error = try {
                work()
            } finally {
                onWorking(false)
            }
            if (error != null) onFailure(error) else putAway()
        }
    }

    DrawerBar(KettuStrings.t("Clean up idle Bots"))
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
        Text(
            KettuStrings.t("Idle for 30+ days"),
            Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp).semantics { heading() },
            style = KettuType.section,
            color = colors.ink3,
        )
        KettuCard(Modifier.fillMaxWidth(), cornerRadius = 16.dp, padding = PaddingValues(0.dp)) {
            items.forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider(Modifier.padding(start = 47.dp), 0.5.dp, colors.lineSubtle)
                IdleBotRow(item, item.key in picked, enabled = !working) {
                    picked = if (item.key in picked) picked - item.key else picked + item.key
                }
            }
        }
        Text(
            KettuStrings.t("Deleting removes the Bot and its workspace files while keeping historical work sessions."),
            Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 22.dp),
            style = KettuType.facts,
            color = colors.ink3,
        )
        KettuCard(Modifier.fillMaxWidth(), cornerRadius = 16.dp, padding = PaddingValues(0.dp)) {
            AnswerRow(enabled = chosen.isNotEmpty() && !working, onClick = {
                run {
                    chosen.firstNotNullOfOrNull { item ->
                        item.host.deleteBot(item.bot.id, keepSessions = true).exceptionOrNull()
                            ?.let { item.host.words(it) ?: KettuStrings.t("Couldn't clean up Bots") }
                    }
                }
            }) {
                if (working) {
                    DotMatrix(size = 14.dp, color = colors.danger, animated = true)
                } else {
                    Text(
                        KettuStrings.tf("Delete ^[%lld selected Bot](inflect: true)", chosen.size),
                        style = listText(17f, FontWeight.SemiBold),
                        color = colors.danger,
                    )
                }
            }
            HorizontalDivider(Modifier.padding(start = 16.dp), 0.5.dp, colors.lineSubtle)
            AnswerRow(enabled = !working, onClick = {
                run {
                    items.groupBy { it.host }.forEach { (host, bots) -> host.dismissIdleBots(bots.map { it.bot.id }) }
                    null
                }
            }) {
                Text(KettuStrings.t("Keep all & dismiss reminder"), style = listText(17f), color = colors.control)
            }
        }
    }
}

@Composable
private fun IdleBotRow(item: HomeBotItem, picked: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = Palette.colors
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(picked, enabled = enabled, role = Role.Checkbox) { onClick() }
            .padding(horizontal = 16.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KettuIconView(
            if (picked) KettuIcon.CheckCircle else KettuIcon.Circle,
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
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.bot.name, style = listText(15f, FontWeight.Medium), color = colors.ink)
            val active = item.bot.lastWorkTimestamp?.let { KettuStrings.tf("Last active %@", BotV2Labels.formatRelativeTime(it)) }
            Text(
                "${item.hostState.name} · ${active ?: KettuStrings.t("Never active")}",
                style = KettuType.facts,
                color = colors.ink3,
            )
        }
    }
}

@Composable
private fun AnswerRow(enabled: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 50.dp)
            .alpha(if (enabled) 1f else 0.42f),
        contentAlignment = Alignment.Center,
    ) { content() }
}
