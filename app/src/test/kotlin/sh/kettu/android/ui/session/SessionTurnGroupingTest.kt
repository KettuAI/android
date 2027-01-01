package sh.kettu.android.ui.session

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.model.AgentEntry
import sh.kettu.kit.model.FromKettuEvent
import sh.kettu.kit.model.StopReason
import sh.kettu.kit.model.ThreadEntry
import sh.kettu.kit.model.ToolContent
import sh.kettu.kit.model.ToolEntry
import sh.kettu.kit.model.TurnEndEntry
import sh.kettu.kit.model.TurnRunState
import sh.kettu.kit.model.UserContent
import sh.kettu.kit.model.UserEntry

class SessionTurnGroupingTest {
    private val prompt = ThreadEntry.User(UserEntry("prompt", listOf(UserContent.Text("Edit the files"))))
    private val resumed = ThreadEntry.User(
        UserEntry("resume", emptyList(), kettuEvent = FromKettuEvent.Resumed(reason = "restart")),
    )
    private val steer = ThreadEntry.User(UserEntry("steer", listOf(UserContent.Text("Also edit B")), steered = true))
    private val reply = ThreadEntry.Agent(AgentEntry("reply", "Updated A"))
    private val end = ThreadEntry.TurnEnd(TurnEndEntry("end", StopReason.END_TURN, 200.0))
    private val firstEnd = ThreadEntry.TurnEnd(TurnEndEntry("first", StopReason.END_TURN, 100.0))

    private fun edit(path: String) = ThreadEntry.Tool(
        ToolEntry(
            id = "edit-$path",
            title = "Edit",
            toolKind = ToolEntry.Kind.EDIT,
            status = ToolEntry.Status.COMPLETED,
            content = listOf(ToolContent.Diff(path = path, oldText = "old", newText = "new")),
        ),
    )

    private fun changesAcross(entry: ThreadEntry.User): List<String> {
        val entries = listOf(prompt, edit("A.kt"), entry, edit("B.kt"), end)
        val items = groupSessionTimeline(entries, emptyList())
        return items.filterIsInstance<SessionTimelineItem.Changes>().single().files.map { it.path }
    }

    @Test
    fun `a resume divider keeps both edits in the same turn`() {
        assertEquals(listOf("A.kt", "B.kt"), changesAcross(resumed))
    }

    @Test
    fun `a steered message keeps both edits in the same turn`() {
        assertEquals(listOf("A.kt", "B.kt"), changesAcross(steer))
    }

    @Test
    fun `an approval keeps both edits in the same turn`() {
        val approval = ThreadEntry.User(UserEntry("approval", emptyList(), approval = true))
        assertEquals(listOf("A.kt", "B.kt"), changesAcross(approval))
    }

    @Test
    fun `a new prompt separates edits and does not inherit the preceding reply`() {
        val next = ThreadEntry.User(UserEntry("next", listOf(UserContent.Text("Edit B"))))
        val entries = listOf(prompt, edit("A.kt"), reply, firstEnd, next, edit("B.kt"), end)
        val items = groupSessionTimeline(entries, emptyList())
        val changes = items.filterIsInstance<SessionTimelineItem.Changes>()
        assertEquals(listOf(listOf("A.kt"), listOf("B.kt")), changes.map { it.files.map { file -> file.path } })
        assertEquals(firstEnd.id, items.filterIsInstance<SessionTimelineItem.TurnFooter>().single().id)
    }

    @Test
    fun `visible in-turn messages preserve the preceding reply for the footer`() {
        for (message in listOf(resumed, steer)) {
            val items = groupSessionTimeline(listOf(prompt, reply, message, end), emptyList())
            assertTrue(SessionTimelineItem.Entry(message) in items)
            assertEquals(reply.entry, items.filterIsInstance<SessionTimelineItem.TurnFooter>().single().reply)
        }
    }

    @Test
    fun `a running turn settles only once after an intermediate end and a continuation`() {
        val entries = listOf(prompt, edit("A.kt"), reply, firstEnd, resumed, steer, edit("B.kt"), end)
        val grouper = IncrementalTimelineGrouper()
        for (size in 1..entries.size) {
            val running = grouper.group(entries.take(size), emptyList(), TurnRunState.RUNNING)
            assertTrue(running.items.none { it is SessionTimelineItem.Changes || it is SessionTimelineItem.TurnFooter })
        }

        val settled = grouper.group(entries, emptyList())
        assertEquals(IncrementalTimelineGrouper().group(entries, emptyList()), settled)
        val changes = settled.items.filterIsInstance<SessionTimelineItem.Changes>().single()
        assertEquals(end.id, changes.id)
        assertEquals(listOf("A.kt", "B.kt"), changes.files.map { it.path })
        val footer = settled.items.filterIsInstance<SessionTimelineItem.TurnFooter>().single()
        assertEquals(end.id, footer.id)
        assertEquals(300.0, footer.durationMs)
    }
}
