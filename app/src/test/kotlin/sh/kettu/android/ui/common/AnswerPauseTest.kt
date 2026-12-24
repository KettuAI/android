package sh.kettu.android.ui.common

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonNull
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.RequestAnswerer
import sh.kettu.android.app.answerKey
import sh.kettu.android.ui.session.answerableCards
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.model.PendingPermission
import sh.kettu.kit.model.PermissionKind
import sh.kettu.kit.model.ThreadRequest
import sh.kettu.kit.model.ToolEntry

/** A tap meant for a request that was handled elsewhere never answers the one that took its place. */
class AnswerPauseTest {

    private var time = 1_000L
    private val pause = AnswerPause { time }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private var sent = 0
    private val answerer = RequestAnswerer(
        client = HostClient(
            FixtureChannel().handle("permissions.respond") {
                sent += 1
                JsonNull
            },
        ),
        scope = scope,
        mayAllow = { true },
        computerName = { "Studio" },
    )

    private val a = permission("a")
    private val b = permission("b")
    private val c = permission("c")

    @AfterEach
    fun stop() = scope.cancel()

    private fun permission(id: String): ThreadRequest.Permission {
        val pending = PendingPermission(
            requestId = id,
            options = listOf(PendingPermission.Option(id = "allow", name = "Allow", kind = PermissionKind.ALLOW_ONCE)),
        )
        return ThreadRequest.Permission(ToolEntry(id = "tool-$id", title = "Run", permission = pending), pending)
    }

    private fun show(request: ThreadRequest, vararg waiting: ThreadRequest) = pause.show(
        AnswerableItem(request.answerKey) { answerer.answeredHere("s", request) },
        waiting.map { it.answerKey },
    )

    private fun lift(press: AnswerPause.Press, request: ThreadRequest) {
        if (!press.dropped) answerer.answer("s", request, "allow_once", mapOf("optionId" to "allow"))
    }

    private fun tap(request: ThreadRequest) = lift(pause.press(), request)

    @Test
    fun `a tap after the page moved by itself is dropped, and not sent later`() {
        show(a, a, b)
        show(b, b)
        tap(b)
        time += ANSWER_PAUSE_MS - 1
        tap(b)
        time += 10_000
        show(b, b)
        assertEquals(0, sent)

        tap(b)
        assertEquals(1, sent)
    }

    @Test
    fun `a finger already down when the page moves answers nothing, however long it stays`() {
        show(a, a, b)
        val beforeTheMove = pause.press()
        show(b, b)
        val duringThePause = pause.press()
        time += ANSWER_PAUSE_MS * 3
        lift(beforeTheMove, b)
        lift(duringThePause, b)
        assertEquals(0, sent)
    }

    @Test
    fun `answering one after another is never held up`() {
        show(a, a, b, c)
        tap(a)
        show(b, b, c)
        assertFalse(pause.active)
        tap(b)
        show(c, c)
        assertFalse(pause.active)
        tap(c)
        assertEquals(3, sent)
        assertEquals(0, pause.count)
    }

    @Test
    fun `picking another item is never held up, and ends a pause`() {
        show(a, a, b, c)
        show(b, a, b, c)
        assertFalse(pause.active)
        show(c, a, c)
        assertTrue(pause.active)
        show(a, a, c)
        assertFalse(pause.active)
        tap(a)
        assertEquals(1, sent)
    }

    @Test
    fun `opening the page and new items behind the shown one hold nothing up`() {
        show(a, a)
        assertFalse(pause.active)
        show(a, a, b)
        assertFalse(pause.active)
        pause.show(null, listOf(a.answerKey, b.answerKey))
        show(b, a, b)
        assertFalse(pause.active)
    }

    @Test
    fun `one that comes after the last was handled elsewhere came by itself, unless it was answered here`() {
        show(a, a)
        pause.show(null, emptyList())
        assertFalse(pause.active)
        show(b, b)
        assertTrue(pause.active)
        time += ANSWER_PAUSE_MS

        tap(b)
        pause.show(null, emptyList())
        show(c, c)
        assertFalse(pause.active)
    }

    @Test
    fun `the page moving on while the shown item still waits is a move by itself`() {
        show(b, a, b, c)
        show(c, b, c)
        assertTrue(pause.active)
    }

    @Test
    fun `a request that loads after the page moved by itself gets the whole pause`() {
        fun placeholder(id: String) = AnswerableItem(id, group = "session", loading = true)
        show(a, a, b)
        pause.show(placeholder("pending"), listOf("pending"))
        time += ANSWER_PAUSE_MS
        assertFalse(pause.active)
        pause.show(AnswerableItem("b", group = "session"), listOf("b"))
        assertEquals(ANSWER_PAUSE_MS, pause.remainingMs)
    }

    @Test
    fun `a request that loads on an item the user opened is not held up`() {
        pause.show(AnswerableItem("pending", group = "session", loading = true), listOf("pending"))
        pause.show(AnswerableItem("b", group = "session"), listOf("b"))
        assertFalse(pause.active)
    }

    @Test
    fun `cards that stand together pause when one goes elsewhere, not when it is answered here`() {
        fun watch(vararg waiting: ThreadRequest) = pause.watch(answerableCards(waiting.toList(), answerer, "s"))
        watch(a, b, c)
        tap(a)
        watch(b, c)
        assertFalse(pause.active)
        watch(c)
        assertTrue(pause.active)
        tap(c)
        assertEquals(1, sent)
        time += ANSWER_PAUSE_MS
        tap(c)
        assertEquals(2, sent)
    }
}
