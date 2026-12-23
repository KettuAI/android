package sh.kettu.android.ui.common

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.kettu.kit.core.KettuJson
import java.io.File

internal object NoNodes : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) = Unit
    override fun insertBottomUp(index: Int, instance: Unit) = Unit
    override fun remove(index: Int, count: Int) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun onClear() = Unit
}

/** What is typed on a page has to outlive the window turning into another layout, and the process. */
@OptIn(ExperimentalCoroutinesApi::class)
class KeptStateTest {
    private var pages = KeptPages()
    private var stack by mutableStateOf(listOf("search"))
    private var wide by mutableStateOf(false)
    private var renaming by mutableStateOf(false)
    private lateinit var typed: MutableState<String>
    private lateinit var title: MutableState<String>
    private lateinit var cursor: MutableState<Boolean>
    private lateinit var asked: MutableState<String?>
    private var note by mutableStateOf<String?>(null)
    private var leaving: String? = null
    private val closed = mutableListOf<String>()

    @Composable
    private fun Page(page: String) = KeptPage(page) {
        typed = rememberKeptState("query") { "" }
        cursor = rememberKeptFocus("query")
        asked = rememberKeptLive("asked") { null }
        leaving = rememberLast(note)
        rememberKept("work", forget = { closed += it }) { page }
        KeptPart("rename", open = renaming) {
            if (renaming) title = rememberKeptState("title") { "Old title" }
        }
    }

    /** The phone's pages and the split layout's, which share nothing but what stands above them. */
    @Composable
    private fun Window() {
        val open = stack.toSet()
        pages.open(open)
        pages.layout = wide
        SideEffect { pages.closeOthers(open) }
        CompositionLocalProvider(LocalKeptPages provides pages) {
            val holder = rememberSaveableStateHolder()
            val page = stack.lastOrNull() ?: return@CompositionLocalProvider
            if (wide) {
                holder.SaveableStateProvider("tablet_primary") { Page(page) }
            } else {
                holder.SaveableStateProvider("route:$page") { Page(page) }
            }
        }
    }

    private fun window(block: suspend TestScope.(settle: () -> Unit) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(coroutineContext + clock)
        val running = launch(clock, CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
        val composition = Composition(NoNodes, recomposer)
        val registry = SaveableStateRegistry(emptyMap()) { true }
        composition.setContent { CompositionLocalProvider(LocalSaveableStateRegistry provides registry) { Window() } }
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
    fun `text typed on a phone is still there unfolded and folded again`() = window { settle ->
        typed.value = "deploy"
        wide = true
        settle()
        assertEquals("deploy", typed.value)
        typed.value = "deploy staging"
        wide = false
        settle()
        assertEquals("deploy staging", typed.value)
        assertEquals(emptyList<String>(), closed)
    }

    @Test
    fun `a dialog keeps its text unfolded and starts over once closed`() = window { settle ->
        renaming = true
        settle()
        title.value = "New title"
        wide = true
        settle()
        assertEquals("New title", title.value)
        renaming = false
        settle()
        renaming = true
        settle()
        assertEquals("Old title", title.value)
    }

    @Test
    fun `text comes back after the system ended the process`() {
        window { settle ->
            typed.value = "deploy"
            renaming = true
            settle()
            title.value = "New title"
        }
        val saved = pages.save()
        pages = KeptPages().apply { restore(saved) }
        // Saved once more before the page is drawn again, it is still in there.
        assertEquals(KettuJson.parseToJsonElement(saved).jsonArray.toSet(), KettuJson.parseToJsonElement(pages.save()).jsonArray.toSet())
        window {
            assertEquals("deploy", typed.value)
            assertEquals("New title", title.value)
        }
    }

    @Test
    fun `a page that was closed lets go of everything and opens empty`() = window { settle ->
        typed.value = "deploy"
        stack = emptyList()
        settle()
        assertEquals(listOf("search"), closed)
        assertEquals("[]", pages.save())
        stack = listOf("search")
        settle()
        assertEquals("", typed.value)
    }

    @Test
    fun `a page under another one keeps its text`() = window { settle ->
        typed.value = "deploy"
        stack = listOf("search", "session")
        settle()
        assertEquals("", typed.value)
        wide = true
        stack = listOf("search")
        settle()
        assertEquals("deploy", typed.value)
    }

    @Test
    fun `a field keeps the cursor in the next layout and not under another page`() = window { settle ->
        cursor.value = true
        wide = true
        settle()
        assertTrue(cursor.value)
        stack = listOf("search", "session")
        settle()
        stack = listOf("search")
        settle()
        assertFalse(cursor.value)
    }

    @Test
    fun `a field keeps the cursor while the window is made anew`() {
        window { settle ->
            cursor.value = true
            settle()
            pages.remaking = { true }
        }
        pages.remaking = { false }
        window { assertTrue(cursor.value) }
    }

    @Test
    fun `a long text is kept in a file and not in the window's state`(@TempDir folder: File) {
        val file = File(folder, "kept.json")
        val note = KeptNote(file)
        val long = "x".repeat(400_000)
        val written = note.write(long)
        assertTrue(written.length < 100)
        assertEquals(long, note.read(written))
        assertEquals("short", note.read(note.write("short")))
        assertFalse(file.exists())
    }

    @Test
    fun `a question outlives the layout and not the process`() {
        window { settle ->
            asked.value = "Delete?"
            wide = true
            settle()
            assertEquals("Delete?", asked.value)
        }
        pages = KeptPages().apply { restore(pages.save()) }
        window { assertEquals(null, asked.value) }
    }

    @Test
    fun `what is gone is still there to leave with`() = window { settle ->
        note = "Archived"
        settle()
        assertEquals("Archived", leaving)
        note = null
        settle()
        assertEquals("Archived", leaving)
        note = "Restored"
        settle()
        assertEquals("Restored", leaving)
    }
}
