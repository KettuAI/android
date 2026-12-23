package sh.kettu.android.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.RelayDisplay
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.ClockText
import sh.kettu.android.ui.common.ConnectionStatusDot
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.home.hostHomeDerivedCache
import sh.kettu.kit.remote.ClosingReason
import sh.kettu.kit.remote.HostReach
import sh.kettu.kit.remote.Relay
import sh.kettu.kit.remote.RelayRegionService

/**
 * Formats how this device reaches the computer as the computer drawer says it:
 * `"Local network"`, `"Official relay · Tokyo"`, `"Your relay"`, `"Reconnecting · 2 min"`,
 * `"Offline since yesterday, 22:14"`, or `"Update Kettu to connect"`.
 */
fun HostUiState.pickerConnection(
    regionSnapshot: RelayRegionService.Snapshot = RelayRegionService.Snapshot(),
    main: String = Relay.MAIN,
    nowMs: Long = System.currentTimeMillis(),
): String {
    if (needsKettuUpdate) return KettuStrings.t("Update Kettu to connect")
    if (linkVisual != HostLinkVisual.Online && isActivelyRestartingForUpdate(nowMs)) {
        return KettuStrings.t("Restarting to install update…")
    }
    return when (effectiveLinkVisual(nowMs)) {
        HostLinkVisual.Online -> when (val r = reach) {
            is HostReach.Direct -> KettuStrings.t("Local network")
            is HostReach.Relay -> {
                if (RelayDisplay.isOwnRelayRoute(r, this, regionSnapshot, main)) {
                    KettuStrings.t("Your relay")
                } else {
                    val region = RelayDisplay.resolveOfficialRegionNameOrNull(
                        origin = r.origin,
                        snapshot = regionSnapshot,
                        main = main,
                        regionHint = r.region,
                        regionNames = r.regionNames,
                    )
                    if (region != null) {
                        KettuStrings.tf("Official relay · %@", region)
                    } else {
                        KettuStrings.t("Official relay")
                    }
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
                KettuStrings.t("Reconnecting")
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
    ClosingReason.UPDATE_HOST -> KettuStrings.t("Update Kettu to connect")
    ClosingReason.OTHER_ACCOUNT -> KettuStrings.t("Signed in to another account")
    ClosingReason.REMOTE_OFF -> KettuStrings.t("Remote access is off")
    ClosingReason.STOPPING -> KettuStrings.t("Kettu is restarting")
    ClosingReason.UNAVAILABLE -> KettuStrings.t("Computer is unavailable")
    ClosingReason.INVALID -> KettuStrings.t("Can’t connect")
    null -> null
}

/** "14:06" today, "yesterday, 22:14", else the day. */
internal fun formatOfflineSeen(
    epochMs: Long,
    nowMs: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    val seen = Instant.ofEpochMilli(epochMs).atZone(zoneId)
    val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
    return when (seen.toLocalDate()) {
        today -> ClockText.time(seen)
        today.minusDays(1) -> KettuStrings.tf("yesterday, %@", ClockText.time(seen))
        else -> ClockText.day(seen)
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
        // The dot draws its pulse outside its place, so its edge lines up with the text around it.
        Box(modifier.size(size), Alignment.Center) {
            ConnectionStatusDot(state = hostState.effectiveLinkVisual(), size = size, modifier = Modifier.requiredSize(size + 6.dp))
        }
    }
}

internal data class HostHomeCounts(
    val running: Int,
    val needs: Int,
)

internal fun computeHostHomeCounts(host: HostModel, st: HostUiState): HostHomeCounts {
    val cached = hostHomeDerivedCache(host, st)
    return HostHomeCounts(running = cached.runningCount, needs = cached.needsCount)
}
