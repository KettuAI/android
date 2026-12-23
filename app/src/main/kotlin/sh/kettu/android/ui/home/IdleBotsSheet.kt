package sh.kettu.android.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.bots.BotAvatarView
import sh.kettu.android.ui.bots.BotV2Labels
import sh.kettu.android.ui.common.DotMatrix
import sh.kettu.android.ui.common.KettuButton
import sh.kettu.android.ui.common.KettuButtonStyle
import sh.kettu.android.ui.common.KettuCard
import sh.kettu.android.ui.common.LocalDustCoordinator
import sh.kettu.android.ui.common.ModalBottomSheet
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
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IdleBotsCleanupSheet(
    items: List<HomeBotItem>,
    onToast: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Palette.colors
    val context = LocalContext.current
    val dustCoordinator = LocalDustCoordinator.current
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
