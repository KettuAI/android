package sh.kettu.android.system

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import sh.kettu.android.R
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.MainActivity
import sh.kettu.kit.model.PlanItem
import java.util.concurrent.ConcurrentHashMap

/**
 * Android 16+ (API 36) Promoted Live Updates controller.
 *
 * Uses standard Android 16 Promoted Ongoing notifications (`POST_PROMOTED_NOTIFICATIONS` +
 * `android.requestPromotedOngoing` + `shortCriticalText`) paired with:
 * - [Notification.ProgressStyle] for all active sessions (colored per-Todo segments when 2–12 real
 *   steps exist, per-session colored segments when 2–6 concurrent agents run, or official
 *   `setProgressIndeterminate(true)` when no discrete steps exist — never fabricating fake percentages),
 * - [Notification.BigTextStyle] with `setOngoing(true)` + `setTimeoutAfter(...)` for transient
 *   completion/error summaries.
 *
 * Integrates cleanly with [KettuKeepAliveService] via [currentForegroundNotificationPair] and
 * `STOP_FOREGROUND_DETACH` so background keep-alive and Live Updates share a single unified capsule
 * without duplicate banners or notification ID collisions.
 *
 * Keeps the promoted channel completely silent (`setSound(null, null)`, `enableVibration(false)`) so
 * sound, vibration, and DND remain exclusively governed by `CHANNEL_ATTENTION` and `CHANNEL_UPDATES`.
 */
class LiveUpdatesController(private val context: Context) {

    companion object {
        const val CHANNEL_LIVE_PROMOTED = "kettu_live_promoted"
        const val LIVE_PROMOTED_NOTIFICATION_ID = 90011
        const val ACTION_DISMISS_LIVE_UPDATE = "sh.kettu.android.action.DISMISS_LIVE_UPDATE"
        private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"

        private const val COLOR_RUNNING = 0xFF2563EB.toInt()
        private const val COLOR_WAITING = 0xFFF59E0B.toInt()
        private const val COLOR_DONE = 0xFF10B981.toInt()
        private const val COLOR_ERROR = 0xFFEF4444.toInt()
        private const val COLOR_PENDING = 0xFFCBD5E1.toInt()
    }

    private data class RenderKey(
        val kind: LiveUpdateReducer.Kind,
        val shortChip: String,
        val title: String,
        val subtitle: String,
        val showDetails: Boolean,
        val hostId: String,
        val sessionId: String,
        val agentId: String?,
        val progressDone: Int?,
        val progressTotal: Int?,
        val currentStepText: String?,
        val todoSignature: String,
        val concurrentSignature: String,
        val openOverviewOnTap: Boolean,
        val userPrompt: String?,
        val replySummary: String?,
        val isDark: Boolean,
    )

    private val reducer = LiveUpdateReducer()
    private val icons = LiveUpdateIconRasterizer(context)
    private val digests = ConcurrentHashMap<String, LiveSessionDigest>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastRenderKey: RenderKey? = null
    private var autoDismissRunnable: Runnable? = null

    @Volatile
    private var lastPostedNotification: Notification? = null

    /** Exposes `(LIVE_PROMOTED_NOTIFICATION_ID, Notification)` so [KettuKeepAliveService] shares one unified island. */
    fun currentForegroundNotificationPair(): Pair<Int, Notification>? {
        val notif = lastPostedNotification ?: return null
        return LIVE_PROMOTED_NOTIFICATION_ID to notif
    }

    /** Returns whether the OS currently allows Kettu to post promoted Live Update notifications. */
    fun canPostPromoted(): Boolean {
        if (Build.VERSION.SDK_INT < 36) return false
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        return runCatching { nm.canPostPromotedNotifications() }.getOrDefault(false)
    }

    /** Creates the silent Android 16+ promoted Live Updates channel (no-op below API 36). */
    fun ensureChannel() {
        if (Build.VERSION.SDK_INT < 36) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val ch = NotificationChannel(
            CHANNEL_LIVE_PROMOTED,
            KettuStrings.t("Live updates"),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = KettuStrings.t("Live session progress and approvals in status bar and Lock Screen")
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(ch)
    }

    fun currentDigest(hostId: String, sessionId: String): LiveSessionDigest? = digests["$hostId:$sessionId"]

    fun updateDigest(
        hostId: String,
        sessionId: String,
        updater: (LiveSessionDigest) -> LiveSessionDigest,
    ): Boolean {
        val key = "$hostId:$sessionId"
        val prev = digests[key] ?: LiveSessionDigest()
        val next = updater(prev)
        if (next == prev) return false
        digests[key] = next
        return true
    }

    fun pruneToKnownKeys(knownKeys: Set<String>) {
        digests.keys.retainAll(knownKeys)
        reducer.pruneToKnownKeys(knownKeys)
    }

    fun removeHost(hostId: String) {
        val prefix = "$hostId:"
        digests.keys.removeAll { it.startsWith(prefix) }
        reducer.removeHost(hostId)
    }

    fun dismissTransient() {
        reducer.dismissTransient()
        cancel()
    }

    fun cancel() {
        autoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        autoDismissRunnable = null
        lastRenderKey = null
        lastPostedNotification = null
        KettuKeepAliveService.detachIfUsing(LIVE_PROMOTED_NOTIFICATION_ID)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.cancel(LIVE_PROMOTED_NOTIFICATION_ID)
    }

    /**
     * Re-evaluates all eligible sessions and posts, updates, or clears the promoted Live Update.
     * Returns the selected [LiveUpdateReducer.Snapshot] (if active) so callers can drive
     * single-session on-demand digest fetches without polling.
     */
    fun sync(
        enabled: Boolean,
        liveUpdatesEnabled: Boolean,
        hasPermission: Boolean,
        showLockScreenDetails: Boolean,
        allSessions: List<LiveSessionRef>,
    ): LiveUpdateReducer.Snapshot? {
        if (Build.VERSION.SDK_INT < 36 || !enabled || !liveUpdatesEnabled || !hasPermission) {
            cancel()
            return null
        }

        val snapshot = reducer.reduce(
            allSessions = allSessions,
            digestsByKey = digests,
            showLockScreenDetails = showLockScreenDetails,
        )
        if (snapshot == null) {
            cancel()
            return null
        }

        postSnapshot(snapshot)
        return snapshot
    }

    @RequiresApi(36)
    private fun postSnapshot(snap: LiveUpdateReducer.Snapshot) {
        ensureChannel()
        val isDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val todoSig = snap.todoItems.joinToString(",") { "${it.status.name}:${it.content.take(16)}" }
        val concurrentSig = snap.concurrentSessions.joinToString(",") {
            "${it.hostId}:${it.sessionId}:${it.isWaiting}:${it.progressDone}/${it.progressTotal}"
        }
        val renderKey = RenderKey(
            kind = snap.kind,
            shortChip = snap.shortChip,
            title = snap.title,
            subtitle = snap.subtitle,
            showDetails = snap.showDetails,
            hostId = snap.hostId,
            sessionId = snap.sessionId,
            agentId = snap.agentId,
            progressDone = snap.progressDone,
            progressTotal = snap.progressTotal,
            currentStepText = snap.currentStepText,
            todoSignature = todoSig,
            concurrentSignature = concurrentSig,
            openOverviewOnTap = snap.openOverviewOnTap,
            userPrompt = snap.userPrompt,
            replySummary = snap.replySummary,
            isDark = isDark,
        )
        if (renderKey == lastRenderKey) return

        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val notif = buildNotification(snap, isDark)
        lastPostedNotification = notif
        runCatching { nm.notify(LIVE_PROMOTED_NOTIFICATION_ID, notif) }
            .onSuccess {
                lastRenderKey = renderKey
                scheduleAutoDismissIfTransient(snap.kind)
            }
    }

    private fun scheduleAutoDismissIfTransient(kind: LiveUpdateReducer.Kind) {
        autoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        autoDismissRunnable = null
        val delayMs = when (kind) {
            LiveUpdateReducer.Kind.DONE -> LiveUpdateReducer.DONE_KEEP_MS
            LiveUpdateReducer.Kind.ERROR -> LiveUpdateReducer.ERROR_KEEP_MS
            else -> return
        }
        val task = Runnable {
            reducer.dismissTransient()
            cancel()
        }
        autoDismissRunnable = task
        mainHandler.postDelayed(task, delayMs)
    }

    @RequiresApi(36)
    private fun buildNotification(snap: LiveUpdateReducer.Snapshot, isDark: Boolean): Notification {
        val accent = when (snap.kind) {
            LiveUpdateReducer.Kind.WAITING -> COLOR_WAITING
            LiveUpdateReducer.Kind.RUNNING -> COLOR_RUNNING
            LiveUpdateReducer.Kind.DONE -> COLOR_DONE
            LiveUpdateReducer.Kind.ERROR -> COLOR_ERROR
        }
        val openIntent = when {
            snap.openOverviewOnTap -> KettuNotificationManager.overviewIntent(context)
            snap.hostId.isNotBlank() && snap.sessionId.isNotBlank() ->
                KettuNotificationManager.sessionIntent(context, snap.hostId, snap.sessionId)
            else -> Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        }
        val contentPi = PendingIntent.getActivity(
            context,
            LIVE_PROMOTED_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val dismissPi = PendingIntent.getBroadcast(
            context,
            LIVE_PROMOTED_NOTIFICATION_ID + 2,
            Intent(context, NotificationActionReceiver::class.java).apply { action = ACTION_DISMISS_LIVE_UPDATE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val isActive = snap.kind == LiveUpdateReducer.Kind.RUNNING || snap.kind == LiveUpdateReducer.Kind.WAITING
        val useBrandFoxIcons = !snap.showDetails || (snap.isMultiSession && snap.isHeterogeneousAgents)

        val builder = Notification.Builder(context, CHANNEL_LIVE_PROMOTED)
            .setSmallIcon(
                if (useBrandFoxIcons) {
                    Icon.createWithResource(context, R.drawable.ic_notification_icon)
                } else {
                    icons.harnessSmallIcon(snap.agentId)
                },
            )
            .setContentTitle(buildContentTitle(snap))
            .setContentText(snap.subtitle)
            .setSubText(if (snap.showDetails) snap.hostName.ifBlank { snap.agentLabel } else "Kettu")
            .setColor(accent)
            .setColorized(false)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setCategory(if (snap.kind == LiveUpdateReducer.Kind.RUNNING) Notification.CATEGORY_PROGRESS else Notification.CATEGORY_STATUS)
            .setContentIntent(contentPi)
            .setDeleteIntent(dismissPi)
            .setVisibility(if (snap.showDetails) Notification.VISIBILITY_PUBLIC else Notification.VISIBILITY_PRIVATE)

        if (snap.showDetails) {
            builder.setLargeIcon(
                if (useBrandFoxIcons) {
                    Icon.createWithResource(context, R.mipmap.ic_launcher)
                } else {
                    icons.harnessBadgeIcon(snap.agentId, snap.agentLabel, isDark)
                },
            )
        } else {
            builder.setPublicVersion(buildRedactedPublicVersion(snap, accent, contentPi))
        }

        when (snap.kind) {
            LiveUpdateReducer.Kind.DONE -> builder.setTimeoutAfter(LiveUpdateReducer.DONE_KEEP_MS)
            LiveUpdateReducer.Kind.ERROR -> builder.setTimeoutAfter(LiveUpdateReducer.ERROR_KEEP_MS)
            else -> Unit
        }

        val startMs = snap.startedAtMs
        if (startMs != null && startMs > 0L && isActive) {
            builder.setWhen(startMs).setShowWhen(true).setUsesChronometer(true)
        } else {
            builder.setShowWhen(true)
        }

        if (snap.shortChip.isNotBlank()) {
            builder.setShortCriticalText(snap.shortChip)
        }
        builder.addExtras(Bundle().apply { putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true) })

        if (isActive) {
            builder.setStyle(buildProgressStyle(snap, isDark))
        } else {
            builder.setStyle(
                Notification.BigTextStyle()
                    .setBigContentTitle(buildContentTitle(snap))
                    .setSummaryText(if (snap.showDetails) snap.hostName.ifBlank { snap.agentLabel } else "Kettu")
                    .bigText(buildDetailBigText(snap)),
            )
        }

        return builder.build()
    }

    @RequiresApi(36)
    private fun buildProgressStyle(snap: LiveUpdateReducer.Snapshot, isDark: Boolean): Notification.ProgressStyle {
        val style = Notification.ProgressStyle()
            .setProgressStartIcon(Icon.createWithResource(context, R.drawable.ic_notification_icon))

        if (!snap.showDetails) {
            style.setStyledByProgress(true)
            style.setProgressIndeterminate(true)
            return style
        }

        // Multi-agent concurrent mode: color each segment by an active session's state (Amber=waiting, Blue=running).
        if (snap.isMultiSession && snap.concurrentSessions.size in 2..6) {
            style.setStyledByProgress(false)
            val slices = snap.concurrentSessions
            val total = slices.size
            val baseLen = 100 / total
            var cursor = 0
            slices.forEachIndexed { i, slice ->
                val segLen = if (i == total - 1) 100 - cursor else baseLen
                val color = if (slice.isWaiting) COLOR_WAITING else COLOR_RUNNING
                style.addProgressSegment(Notification.ProgressStyle.Segment(segLen).setColor(color))
                cursor += segLen
                if (i < total - 1 && cursor in 1..99) {
                    style.addProgressPoint(Notification.ProgressStyle.Point(cursor).setColor(color))
                }
            }
            style.setProgress(100)
            return style
        }

        style.setStyledByProgress(true)
        style.setProgressTrackerIcon(icons.harnessTrackerIcon(snap.agentId, snap.agentLabel, isDark))

        val todos = snap.todoItems
        if (todos.size in 2..12) {
            val total = todos.size
            val baseLen = 100 / total
            var cursor = 0
            todos.forEachIndexed { i, item ->
                val segLen = if (i == total - 1) 100 - cursor else baseLen
                val color = when {
                    item.status == PlanItem.Status.COMPLETED -> COLOR_DONE
                    item.status == PlanItem.Status.IN_PROGRESS && snap.kind == LiveUpdateReducer.Kind.WAITING -> COLOR_WAITING
                    item.status == PlanItem.Status.IN_PROGRESS -> COLOR_RUNNING
                    else -> COLOR_PENDING
                }
                style.addProgressSegment(Notification.ProgressStyle.Segment(segLen).setColor(color))
                cursor += segLen
                if (i < total - 1 && cursor in 1..99) {
                    val ptColor = when {
                        item.status == PlanItem.Status.COMPLETED -> COLOR_DONE
                        snap.kind == LiveUpdateReducer.Kind.WAITING -> COLOR_WAITING
                        else -> COLOR_RUNNING
                    }
                    style.addProgressPoint(Notification.ProgressStyle.Point(cursor).setColor(ptColor))
                }
            }
            val done = todos.count { it.status == PlanItem.Status.COMPLETED }
            val inProgBoost = if (todos.any { it.status == PlanItem.Status.IN_PROGRESS }) (50 / total) else 0
            style.setProgress(((done * 100) / total + inProgBoost).coerceIn(6, 100))
            return style
        }

        val done = snap.progressDone
        val total = snap.progressTotal
        if (done != null && total != null && total in 2..12) {
            val baseLen = 100 / total
            var cursor = 0
            for (i in 0 until total) {
                val segLen = if (i == total - 1) 100 - cursor else baseLen
                val color = when {
                    i < done -> COLOR_DONE
                    i == done && snap.kind == LiveUpdateReducer.Kind.WAITING -> COLOR_WAITING
                    i == done -> COLOR_RUNNING
                    else -> COLOR_PENDING
                }
                style.addProgressSegment(Notification.ProgressStyle.Segment(segLen).setColor(color))
                cursor += segLen
                if (i < total - 1 && cursor in 1..99) {
                    val ptColor = if (i < done) COLOR_DONE else COLOR_RUNNING
                    style.addProgressPoint(Notification.ProgressStyle.Point(cursor).setColor(ptColor))
                }
            }
            style.setProgress(((done * 100) / total + (50 / total)).coerceIn(8, 100))
        } else {
            style.setProgressIndeterminate(true)
        }
        return style
    }

    private fun buildContentTitle(snap: LiveUpdateReducer.Snapshot): String {
        if (!snap.showDetails || snap.isMultiSession) return snap.title
        val prompt = snap.userPrompt?.takeIf { it.isNotBlank() }
        return if (prompt != null) {
            val trimmed = if (prompt.length > 30) prompt.take(29) + "…" else prompt
            "${snap.agentLabel} · $trimmed"
        } else {
            snap.title
        }
    }

    private fun buildDetailBigText(snap: LiveUpdateReducer.Snapshot): String {
        if (!snap.showDetails) return snap.subtitle
        val sb = StringBuilder()
        if (snap.kind == LiveUpdateReducer.Kind.WAITING || snap.kind == LiveUpdateReducer.Kind.ERROR) {
            sb.append(snap.subtitle)
        }

        snap.userPrompt?.takeIf { it.isNotBlank() }?.let { prompt ->
            val titleAlreadyHasPrompt = snap.title.contains(prompt.take(12), ignoreCase = true)
            if (!titleAlreadyHasPrompt) {
                if (sb.isNotEmpty()) sb.append("\n")
                sb.append(KettuStrings.tf("Prompt: %@", prompt.take(90)))
            }
        }

        snap.replySummary?.takeIf { it.isNotBlank() }?.let { summary ->
            if (sb.isNotEmpty()) sb.append("\n")
            sb.append(summary.take(180))
            if (snap.kind == LiveUpdateReducer.Kind.DONE && snap.lastTurnMs != null && snap.lastTurnMs > 0L) {
                sb.append(" (").append(LiveUpdateMarkdown.formatDuration(snap.lastTurnMs)).append(")")
            }
        }

        val items = snap.todoItems
        if (items.isNotEmpty()) {
            if (sb.isNotEmpty()) sb.append("\n")
            val doneCount = items.count { it.status == PlanItem.Status.COMPLETED }
            sb.append("Todo ($doneCount/${items.size})\n")
            items.take(5).forEachIndexed { idx, item ->
                val glyph = when (item.status) {
                    PlanItem.Status.COMPLETED -> "✓ "
                    PlanItem.Status.IN_PROGRESS -> "▸ "
                    PlanItem.Status.PENDING -> "○ "
                }
                sb.append(glyph).append(item.content.take(40))
                if (idx < minOf(items.size, 5) - 1) sb.append("\n")
            }
            if (items.size > 5) {
                sb.append("\n").append(KettuStrings.tf("… %@ more", items.size - 5))
            }
        } else if (snap.progressDone != null && snap.progressTotal != null && snap.progressTotal > 0) {
            if (sb.isNotEmpty()) sb.append("\n")
            sb.append("Todo (${snap.progressDone}/${snap.progressTotal})")
            snap.currentStepText?.takeIf { it.isNotBlank() }?.let { sb.append("\n▸ ").append(it) }
        }

        if (snap.activeCount > 1) {
            if (sb.isNotEmpty()) sb.append("\n")
            sb.append(KettuStrings.tf("%@ active sessions", snap.activeCount))
        }
        return if (sb.isNotEmpty()) sb.toString() else snap.subtitle
    }

    @RequiresApi(36)
    private fun buildRedactedPublicVersion(
        snap: LiveUpdateReducer.Snapshot,
        accent: Int,
        contentPi: PendingIntent,
    ): Notification {
        val text = when (snap.kind) {
            LiveUpdateReducer.Kind.WAITING -> KettuStrings.t("Waiting for your approval")
            LiveUpdateReducer.Kind.RUNNING -> KettuStrings.t("Session running")
            LiveUpdateReducer.Kind.DONE -> KettuStrings.t("Turn finished, open Kettu for details")
            LiveUpdateReducer.Kind.ERROR -> KettuStrings.t("Turn failed, open Kettu for details")
        }
        val b = Notification.Builder(context, CHANNEL_LIVE_PROMOTED)
            .setSmallIcon(R.drawable.ic_notification_icon)
            .setContentTitle(snap.hostName.ifBlank { "Kettu" })
            .setContentText(text)
            .setColor(accent)
            .setColorized(false)
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(contentPi)
        if (snap.shortChip.isNotBlank()) {
            b.setShortCriticalText(snap.shortChip)
            b.addExtras(Bundle().apply { putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true) })
        }
        return b.build()
    }
}
