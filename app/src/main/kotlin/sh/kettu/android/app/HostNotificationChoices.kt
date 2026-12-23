package sh.kettu.android.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import sh.kettu.kit.push.NotificationChoices
import sh.kettu.kit.push.NotificationsUpdate

/**
 * What one computer notifies this device about. The computer keeps the choices: they change here
 * only as it answers, so a change that fails leaves them as they were.
 */
internal class HostNotificationChoices(
    private val read: suspend () -> NotificationChoices,
    private val write: suspend (NotificationsUpdate) -> NotificationChoices,
) {
    /** Null until read. Read while drawing too, so a session muted shows it at once. */
    var known by mutableStateOf<NotificationChoices?>(null)
        private set

    /** One change at a time: the muted sessions are sent as a whole list. */
    private val changing = Mutex()

    /** The choices, read the first time. */
    suspend fun get(): NotificationChoices {
        known?.let { return it }
        val answer = read()
        // One changed meanwhile is newer.
        return known ?: answer.also { known = it }
    }

    fun remember(choices: NotificationChoices) {
        known = choices
    }

    suspend fun change(update: NotificationsUpdate): NotificationChoices = changing.withLock { send(update) }

    /** Fails when the choices can't be read, as writing the list then would unmute the others. */
    suspend fun setMuted(sessionId: String, muted: Boolean) {
        changing.withLock {
            val others = get().muted.filter { it != sessionId }
            send(NotificationsUpdate(muted = if (muted) others + sessionId else others))
        }
    }

    private suspend fun send(update: NotificationsUpdate) = write(update).also { known = it }
}

/** One of the kinds a switch stands for. */
internal enum class NotificationKind(
    val isOn: (NotificationChoices) -> Boolean,
    val update: (Boolean) -> NotificationsUpdate,
) {
    Permission({ it.permission }, { NotificationsUpdate(permission = it) }),
    TurnEnded({ it.turnEnded }, { NotificationsUpdate(turnEnded = it) }),
    Errors({ it.errors }, { NotificationsUpdate(errors = it) }),
    ;

    /** On while every computer whose choices are read has it on; null while none are, when nothing can be changed. */
    fun onAll(read: List<NotificationChoices>): Boolean? = if (read.isEmpty()) null else read.all(isOn)
}

/** Whether a session that waits is counted among what waits for the user: a muted one isn't. */
internal fun countsAsWaiting(sessionId: String, choices: NotificationChoices): Boolean = sessionId !in choices.muted

/** The choices as an [update] leaves them, for a computer that isn't there to say. */
internal fun NotificationChoices.with(update: NotificationsUpdate): NotificationChoices = copy(
    permission = update.permission ?: permission,
    turnEnded = update.turnEnded ?: turnEnded,
    errors = update.errors ?: errors,
    routines = update.routines ?: routines,
    onlyAway = update.onlyAway ?: onlyAway,
    details = update.details ?: details,
    muted = update.muted ?: muted,
    updates = update.updates ?: updates,
    planLimits = update.planLimits ?: planLimits,
    tasks = update.tasks ?: tasks,
)
