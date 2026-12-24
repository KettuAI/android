package sh.kettu.android.system

import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.SessionWork
import sh.kettu.kit.model.work

/** What stands where "Done" would while tasks that a reply left still run, as on the other apps. */
internal object BackgroundWords {
    /** [tasks] is null when the computer cannot count them. */
    fun replied(tasks: Int?): String = when (tasks) {
        null -> KettuStrings.t("Replied, still waiting on background tasks")
        1 -> KettuStrings.t("Replied, 1 background task still running")
        else -> KettuStrings.tf("Replied, %lld background tasks still running", tasks)
    }

    /** The same for a computer the app is not connected to now, where the tasks may have ended since. */
    fun lastKnown(tasks: Int?): String = when (tasks) {
        null -> KettuStrings.t("Replied, was waiting on background tasks when last connected")
        1 -> KettuStrings.t("Replied, 1 background task was running when last connected")
        else -> KettuStrings.tf("Replied, %lld background tasks were running when last connected", tasks)
    }

    /** The line of a card in [LiveUpdatePhase.BACKGROUND]. */
    fun card(state: LiveUpdateState): String =
        if (state.lastKnown) lastKnown(state.backgroundTasks) else replied(state.backgroundTasks)

    /** The line of a session that waits on background tasks; null for any other. */
    fun of(session: SessionSummary): String? =
        (session.work as? SessionWork.Background)?.let { replied(it.tasks) }

    /** A finished turn's notification, which first says that background tasks go on. */
    fun notification(tasks: Int, body: String): String = when {
        tasks <= 0 -> body
        body.isBlank() -> replied(tasks)
        else -> "${replied(tasks)} · $body"
    }
}
