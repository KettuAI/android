package sh.kettu.android.ui.common

import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.system.AppLockController
import sh.kettu.android.system.AppLockCover
import java.io.File
import java.lang.reflect.Proxy

/** Nothing open under the lock may be seen or reached, and all of it is there again afterwards. */
@OptIn(ExperimentalCoroutinesApi::class)
class LockedWindowsTest {
    private var cover by mutableStateOf(AppLockCover.CLEAR)
    private var wanted by mutableStateOf(false)
    private var typed: String? = null
    private var closed = 0

    private fun window(block: (settle: () -> Unit) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(coroutineContext + clock)
        val running = launch(clock, CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
        val composition = Composition(NoNodes, recomposer)
        composition.setContent {
            CompositionLocalProvider(LocalAppCover provides cover) {
                if (rememberWindowOpen(wanted)) {
                    var text by remember { mutableStateOf("") }
                    if (typed != null) text = typed!!
                    typed = text
                    DisposableEffect(Unit) { onDispose { closed++ } }
                }
            }
        }
        try {
            block {
                repeat(3) {
                    Snapshot.sendApplyNotifications()
                    clock.sendFrame(it.toLong())
                }
            }
        } finally {
            composition.dispose()
            recomposer.cancel()
            running.cancel()
        }
    }

    @Test
    fun `a window open before the lock is still there after it`() = window { settle ->
        wanted = true
        settle()
        typed = "New name"
        for (state in listOf(AppLockCover.BLURRED, AppLockCover.LOCKED, AppLockCover.CLEAR)) {
            cover = state
            settle()
            assertEquals(0, closed)
        }
        assertEquals("New name", typed)
    }

    @Test
    fun `a window asked for under the lock waits until it is gone`() = window { settle ->
        cover = AppLockCover.LOCKED
        settle()
        wanted = true
        settle()
        assertEquals(null, typed)
        cover = AppLockCover.CLEAR
        settle()
        assertEquals("", typed)
    }

    @Test
    fun `every cover hides the windows above it and only the lock takes the input`() {
        assertEquals(listOf(false, true, true), AppLockCover.entries.map { it.hidesWindows })
        assertEquals(listOf(false, false, true), AppLockCover.entries.map { it.takesInput })
        assertEquals(AppLockCover.LOCKED, AppLockCover.of(locked = true, obscured = true))
    }

    @Test
    fun `nothing shows between the app switcher and the lock`() = runTest(UnconfinedTestDispatcher()) {
        val lock = AppLockController(LockedAtOnce())
        lock.setLockApp(true)
        val seen = mutableListOf<AppLockCover>()
        val watching = launch { combine(lock.locked, lock.obscured, AppLockCover::of).collect { seen += it } }
        lock.onInactive()
        assertEquals(AppLockCover.BLURRED, lock.cover)
        lock.onEnterBackground()
        lock.onEnterForeground()
        lock.onActive()
        assertEquals(AppLockCover.LOCKED, lock.cover)
        assertFalse(AppLockCover.CLEAR in seen.dropWhile { it == AppLockCover.CLEAR }, "$seen")
        watching.cancel()
    }

    @Test
    fun `the app switcher shows Kettu covered and a split screen shows it`() {
        val lock = AppLockController(LockedAtOnce())
        lock.onTopChanged(onTop = false, besideAnotherApp = false)
        assertEquals(AppLockCover.CLEAR, lock.cover)
        lock.onTopChanged(onTop = true, besideAnotherApp = false)
        lock.setLockApp(true)
        lock.onTopChanged(onTop = false, besideAnotherApp = true)
        assertEquals(AppLockCover.CLEAR, lock.cover)
        lock.onTopChanged(onTop = false, besideAnotherApp = false)
        assertEquals(AppLockCover.BLURRED, lock.cover)
        lock.onTopChanged(onTop = true, besideAnotherApp = false)
        assertEquals(AppLockCover.CLEAR, lock.cover)
    }

    @Test
    fun `the keyboard is put away at once and once each time Kettu is covered`() {
        val lock = AppLockController(LockedAtOnce())
        var times = 0
        lock.onObscured += { times++ }
        lock.onInactive()
        assertEquals(0, times)
        lock.onActive()
        lock.setLockApp(true)
        lock.onTopChanged(onTop = false, besideAnotherApp = false)
        assertEquals(1, times)
        lock.onInactive()
        assertEquals(1, times)
        lock.onActive()
        lock.onInactive()
        assertEquals(2, times)
    }

    /** A window made with Material's or Compose's own function would stand over the lock cover. */
    @Test
    fun `no page opens a window the lock does not hide`() {
        val raw = Regex(
            """androidx\.compose\.(ui\.window\.(Dialog|Popup)|material3\.(\w*AlertDialog|ModalBottomSheet|DropdownMenu|""" +
                """ExposedDropdownMenu\w*|DatePickerDialog|TimePickerDialog|TooltipBox))\b(?!\w)""",
        )
        val own = setOf("LockAwareWindows.kt", "AppLockCoverOverlay.kt")
        val found = File("src/main/kotlin").walkTopDown()
            .filter { it.extension == "kt" && it.name !in own }
            .flatMap { file ->
                file.readLines().filter { !it.trimStart().startsWith("*") && raw.containsMatchIn(it) }.map { "${file.name}: ${it.trim()}" }
            }.toList()
        assertEquals(emptyList<String>(), found)
        assertTrue(File("src/main/kotlin").isDirectory)
    }

    /** The lock's preferences with "at once" for how long Kettu may be away. */
    private class LockedAtOnce : ContextWrapper(null) {
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
            val loader = SharedPreferences::class.java.classLoader
            val editor = arrayOfNulls<Any>(1)
            editor[0] = Proxy.newProxyInstance(loader, arrayOf(SharedPreferences.Editor::class.java)) { _, method, _ ->
                if (method.returnType == SharedPreferences.Editor::class.java) editor[0] else null
            }
            return Proxy.newProxyInstance(loader, arrayOf(SharedPreferences::class.java)) { _, method, args ->
                when (method.name) {
                    "edit" -> editor[0]
                    "getInt" -> if (args[0] == "lockDelaySeconds") 0 else args[1]
                    else -> args?.getOrNull(1)
                }
            } as SharedPreferences
        }
    }
}
