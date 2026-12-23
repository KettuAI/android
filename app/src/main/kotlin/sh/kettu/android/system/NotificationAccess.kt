package sh.kettu.android.system

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import sh.kettu.android.app.AppModel

/** Whether Android lets Kettu notify, and the way to have it allowed. */
@Stable
class NotificationAccess internal constructor(granted: Boolean) {
    var granted by mutableStateOf(granted)
        internal set

    internal var onAsk: () -> Unit = {}

    /** Shows Android's question, or its settings when it no longer asks. */
    fun ask() = onAsk()
}

/**
 * The one way every page asks for notifications. [onAnswered] is told once Android's question was
 * answered; not after the settings, where [NotificationAccess.granted] changes on the way back.
 */
@Composable
fun rememberNotificationAccess(app: AppModel, onAnswered: (granted: Boolean) -> Unit = {}): NotificationAccess {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val answered by rememberUpdatedState(onAnswered)
    val access = remember { NotificationAccess(allowed(context)) }
    val asked = remember { Asked() }

    fun read() {
        val now = allowed(context)
        if (now == access.granted) return
        access.granted = now
        if (now) app.notifications.ensureChannels()
        app.syncWidgetsAndLiveNotifications()
    }

    fun wouldExplain() = activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)

    val question = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        read()
        val silent = !granted && refusedUnasked(asked.explained, wouldExplain(), SystemClock.elapsedRealtime() - asked.at)
        if (silent) openAppNotificationSettings(context) else answered(granted)
    }
    access.onAsk = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            asked.explained = wouldExplain()
            asked.at = SystemClock.elapsedRealtime()
            question.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openAppNotificationSettings(context)
        }
    }
    LifecycleResumeEffect(access) {
        read()
        onPauseOrDispose { }
    }
    return access
}

private class Asked(var explained: Boolean = false, var at: Long = 0)

/**
 * Whether Android turned the request down without showing its question. It never says so. It would
 * have the app explain itself after a first refusal, but neither before the question was ever shown
 * nor once it is no longer shown; what tells those two apart is that nobody answers this fast.
 */
internal fun refusedUnasked(explainedBefore: Boolean, explainedAfter: Boolean, tookMs: Long): Boolean =
    !explainedBefore && !explainedAfter && tookMs < 1_000

private fun allowed(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

/** Opens Android's per-app notification settings screen. */
internal fun openAppNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }.onFailure {
        val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(fallback) }
    }
}
