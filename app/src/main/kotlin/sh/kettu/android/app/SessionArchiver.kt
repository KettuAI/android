package sh.kettu.android.app

import sh.kettu.android.ui.common.KettuToast
import sh.kettu.android.ui.home.displayTitle
import sh.kettu.kit.model.SessionSummary

/**
 * Archives sessions and says so in one note, whose Undo brings back every one of them. A session
 * its computer could not archive leaves the note, and the note goes once none is left in it.
 */
internal class SessionArchiver(
    private val shown: () -> KettuToast?,
    private val show: (KettuToast?) -> Unit,
) {
    fun archive(sessions: List<Pair<HostModel, SessionSummary>>, subSessions: Boolean = true) {
        if (sessions.isEmpty()) return
        val left = sessions.toMutableList()
        val first = note(left)
        show(first)
        for (session in sessions) {
            val (host, summary) = session
            host.archiveSession(summary.id, subSessions) {
                left.remove(session)
                if (shown()?.id == first.id) show(if (left.isEmpty()) null else note(left, first.id))
            }
        }
    }

    private fun note(left: List<Pair<HostModel, SessionSummary>>, id: Long = System.nanoTime()) = KettuToast(
        id = id,
        message = left.singleOrNull()?.let { KettuStrings.tf("Archived “%@”", it.second.displayTitle) }
            ?: KettuStrings.tf("Archived %lld sessions", left.size),
        actionLabel = KettuStrings.t("Undo"),
        onAction = { left.toList().forEach { (host, summary) -> host.unarchiveSession(summary.id) } },
    )
}
