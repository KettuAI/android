package sh.kettu.android.app

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.push.NotificationChoices
import sh.kettu.kit.push.NotificationsUpdate
import java.io.IOException

class HostNotificationChoicesTest {
    /** A computer that answers after a moment, or fails. */
    private class Computer(var choices: NotificationChoices) {
        var readable = true
        var writable = true
        val writes = ArrayList<NotificationsUpdate>()
        val seen = HostNotificationChoices(
            read = {
                delay(10)
                if (!readable) throw IOException("no answer")
                choices
            },
            write = {
                delay(10)
                writes += it
                if (!writable) throw IOException("disk is full")
                choices = choices.with(it)
                choices
            },
        )
    }

    private val some = NotificationChoices(errors = false, routines = true, muted = listOf("a", "b"))

    @Test
    fun `nothing is known until the computer has said it`() = runTest {
        val computer = Computer(some)
        assertNull(computer.seen.known)
        assertEquals(some, computer.seen.get())
        assertEquals(some, computer.seen.known)
    }

    @Test
    fun `muting one session keeps the others muted`() = runTest {
        val computer = Computer(some)
        computer.seen.setMuted("c", true)
        assertEquals(listOf("a", "b", "c"), computer.choices.muted)
        computer.seen.setMuted("a", false)
        assertEquals(listOf("b", "c"), computer.choices.muted)
        assertEquals(computer.choices, computer.seen.known)
    }

    @Test
    fun `nothing is muted while the computer's list can't be read`() = runTest {
        val computer = Computer(some).apply { readable = false }
        assertTrue(runCatching { computer.seen.setMuted("c", true) }.isFailure)
        assertEquals(emptyList<NotificationsUpdate>(), computer.writes)
        assertNull(computer.seen.known)
    }

    @Test
    fun `a change that fails leaves everything as it was`() = runTest {
        val computer = Computer(some)
        computer.seen.get()
        computer.writable = false
        assertTrue(runCatching { computer.seen.setMuted("c", true) }.isFailure)
        assertTrue(runCatching { computer.seen.change(NotificationsUpdate(errors = true)) }.isFailure)
        assertEquals(some, computer.seen.known)
    }

    @Test
    fun `two sessions muted at once are both muted`() = runTest {
        val computer = Computer(some)
        listOf("c", "d").map { async { computer.seen.setMuted(it, true) } }.awaitAll()
        assertEquals(setOf("a", "b", "c", "d"), computer.choices.muted.toSet())
    }

    @Test
    fun `a switch for several computers is on only when it is on for each`() {
        val on = NotificationChoices()
        assertNull(NotificationKind.Errors.onAll(emptyList()))
        assertEquals(true, NotificationKind.Errors.onAll(listOf(on, on)))
        assertEquals(false, NotificationKind.Errors.onAll(listOf(on, some)))
        assertEquals(true, NotificationKind.TurnEnded.onAll(listOf(on, some)))
        assertEquals(NotificationsUpdate(permission = false), NotificationKind.Permission.update(false))
    }

    @Test
    fun `a muted session isn't counted as waiting`() {
        assertFalse(countsAsWaiting("a", some))
        assertTrue(countsAsWaiting("c", some))
    }
}
