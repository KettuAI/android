package sh.kettu.android.ui.common

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.serializer
import sh.kettu.kit.core.KettuJson
import java.io.File

// What is typed, picked or open on a page belongs to the page, not to the layout that draws it. The
// phone's pages and the split layout's are different trees, so unfolding a phone would start every
// `remember` over. This stands above both, holds each page's state until the page leaves its stack,
// and is saved with the window for when the system ends the process.

/** Whose state it is: a tab's first page or a page of its stack, and the sheet or dialog on it. */
@Immutable
internal data class KeptPlace(val page: String, val part: String = "") {
    fun part(name: String) = KeptPlace(page, if (part.isEmpty()) name else "$part/$name")

    /** Whether [other] is this place or in it. */
    fun holds(other: KeptPlace) =
        page == other.page && (part.isEmpty() || part == other.part || other.part.startsWith("$part/"))
}

internal val LocalKeptPlace = compositionLocalOf { KeptPlace("") }

/** Without one, as in the share window, or outside a [KeptPage], what is kept is only remembered. */
internal val LocalKeptPages = staticCompositionLocalOf<KeptPages?> { null }

@Stable
internal class KeptPages {
    private class Slot(val value: Any, val save: () -> JsonElement?, val forget: () -> Unit)

    private val slots = HashMap<KeptPlace, HashMap<String, Slot>>()

    /** What an ended process left for pages that have not been shown again yet. */
    private val left = HashMap<KeptPlace, HashMap<String, JsonElement>>()

    /** Pages that were closed, and how often each came back: one that did starts over. */
    private val closed = HashSet<String>()
    private val rounds = mutableStateMapOf<String, Int>()

    fun round(page: String): Int = rounds[page] ?: 0

    /** Which layout draws the pages. A page that goes away with its layout is drawn again by the next. */
    var layout: Any? = null

    /** Whether the window itself is being made anew, by which its pages go away too. */
    var remaking: () -> Boolean = { false }

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> slot(
        place: KeptPlace,
        name: String,
        save: (T) -> JsonElement?,
        forget: (T) -> Unit,
        init: (JsonElement?) -> T,
    ): T {
        val held = slots.getOrPut(place) { HashMap() }
        held[name]?.let { return it.value as T }
        val value = init(left[place]?.remove(name))
        held[name] = Slot(value, { save(value) }, { forget(value) })
        return value
    }

    /** Lets go of what [place] and the parts in it hold. */
    fun forget(place: KeptPlace) {
        left.keys.removeAll(place::holds)
        val gone = slots.filterKeys(place::holds)
        slots.keys.removeAll(gone.keys)
        gone.values.forEach { held -> held.values.forEach { it.forget() } }
    }

    /** Called before pages are drawn, with every page that is open. */
    fun open(pages: Set<String>) {
        pages.filter { it in closed }.forEach { page ->
            closed -= page
            rounds[page] = round(page) + 1
        }
    }

    /** Called after pages are drawn: forgets those no longer among [pages]. */
    fun closeOthers(pages: Set<String>) {
        (slots.keys + left.keys).mapTo(HashSet()) { it.page }.filter { it !in pages }.forEach { page ->
            closed += page
            forget(KeptPlace(page))
        }
    }

    fun save(): String {
        val all = left.mapValuesTo(HashMap()) { HashMap(it.value) }
        for ((place, held) in slots) {
            for ((name, slot) in held) {
                runCatching { slot.save() }.getOrNull()?.let { all.getOrPut(place) { HashMap() }[name] = it }
            }
        }
        return KettuJson.encodeToString(
            all.flatMap { (place, held) -> held.map { (name, value) -> SavedSlot(place.page, place.part, name, value) } },
        )
    }

    /** Takes up what [save] wrote, unless the pages themselves are still here. */
    fun restore(saved: String) {
        if (slots.isNotEmpty()) return
        // Another build may have written what this one can't read.
        val read = runCatching { KettuJson.decodeFromString<List<SavedSlot>>(saved) }.getOrNull().orEmpty()
        read.forEach { left.getOrPut(KeptPlace(it.page, it.part)) { HashMap() }[it.name] = it.value }
    }

    fun clear() {
        slots.keys.mapTo(HashSet()) { it.page }.forEach { forget(KeptPlace(it)) }
    }
}

@Serializable
private data class SavedSlot(val page: String, val part: String, val name: String, val value: JsonElement)

/** The system carries about a megabyte for all of an app's windows and ends it over more. */
private const val LONGEST_IN_BUNDLE = 100_000

/** Keeps the window's state small: what is long goes to [file], and the note says so. */
internal class KeptNote(private val file: File) {
    fun write(saved: String): String {
        if (saved.length <= LONGEST_IN_BUNDLE) {
            file.delete()
            return saved
        }
        return runCatching { file.writeText(saved) }.fold({ IN_FILE }, { "" })
    }

    fun read(note: String): String = if (note == IN_FILE) runCatching { file.readText() }.getOrDefault("") else note

    private companion object {
        const val IN_FILE = "file"
    }
}

/** Holds the pages while the activity is made anew, as after a density change. */
internal class KeptPagesModel : ViewModel() {
    val pages = KeptPages()

    override fun onCleared() = pages.clear()
}

@Composable
internal fun rememberKeptPages(activity: ComponentActivity): KeptPages {
    val pages = remember(activity) { ViewModelProvider(activity)[KeptPagesModel::class.java].pages }
    val note = remember(activity) { KeptNote(File(activity.noBackupFilesDir, "kept-pages.json")) }
    pages.remaking = { activity.isChangingConfigurations }
    return rememberSaveable(
        saver = Saver<KeptPages, String>(
            save = { note.write(it.save()) },
            restore = { saved -> pages.also { it.restore(note.read(saved)) } },
        ),
    ) { pages }
}

/** Draws [content] as the page [page], which keeps its state while it is among [KeptPages.open]'s. */
@Composable
internal fun KeptPage(page: String, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalKeptPlace provides KeptPlace(page), content = content)

/**
 * A sheet or dialog of the page. What it holds lasts until [open] turns false, and opened again it
 * starts over. [name] says what it is about too, such as the session it renames.
 */
@Composable
internal fun KeptPart(name: String, open: Boolean, content: @Composable () -> Unit) {
    val pages = LocalKeptPages.current
    val place = LocalKeptPlace.current.part(name)
    val was = remember(place) { booleanArrayOf(open) }
    var times by remember(place) { mutableIntStateOf(0) }
    SideEffect {
        if (was[0] && !open) {
            pages?.forget(place)
            times++
        }
        was[0] = open
    }
    key(place, times) { CompositionLocalProvider(LocalKeptPlace provides place, content = content) }
}

/**
 * An object the page holds, whatever layout draws it. [save] and [restore] carry it over the end of
 * the process; without them it starts over then. [forget] is called when the page lets go of it.
 */
@Composable
internal fun <T : Any> rememberKept(
    name: String,
    save: (T) -> JsonElement? = { null },
    restore: (JsonElement) -> T? = { null },
    forget: (T) -> Unit = {},
    init: () -> T,
): T {
    val place = LocalKeptPlace.current
    val pages = LocalKeptPages.current.takeIf { place.page.isNotEmpty() }
    return remember(pages, place, name, pages?.round(place.page)) {
        pages?.slot(place, name, save, forget) { saved ->
            saved?.let { runCatching { restore(it) }.getOrNull() } ?: init()
        } ?: init()
    }
}

/** What the user typed or picked on the page; as [rememberSaveable], but the page's own. */
@Composable
internal inline fun <reified T> rememberKeptState(name: String, noinline init: () -> T): MutableState<T> =
    rememberKept(
        name = name,
        save = { state: MutableState<T> -> KettuJson.encodeToJsonElement(serializer<T>(), state.value) },
        restore = { mutableStateOf(KettuJson.decodeFromJsonElement(serializer<T>(), it)) },
    ) { mutableStateOf(init()) }

/** What the page says or asks for now, such as a failure or whom to delete; gone once the process ended. */
@Composable
internal fun <T> rememberKeptLive(name: String, init: () -> T): MutableState<T> = rememberKept(name) { mutableStateOf(init()) }

/** Whether a menu, sheet or question of the page is open; after the process ended it is not. */
@Composable
internal fun rememberKeptOpen(name: String): MutableState<Boolean> = rememberKeptLive(name) { false }

/**
 * Whether the field [name] of the page has the cursor. It stays true while another layout takes the
 * page over, and not when the page only goes under another one.
 */
@Composable
internal fun rememberKeptFocus(name: String): MutableState<Boolean> {
    val pages = LocalKeptPages.current
    val focused = rememberKeptState("focus:$name") { false }
    DisposableEffect(pages, focused) {
        val layout = pages?.layout
        onDispose { if (pages == null || pages.layout == layout && !pages.remaking()) focused.value = false }
    }
    return focused
}

/**
 * Gives the field [name] the cursor back once another layout draws it. Without a field to type in,
 * the next key would go to a button, and Space could close the page with all that was typed.
 */
@Composable
internal fun Modifier.keepsFocus(name: String): Modifier {
    val kept = rememberKeptFocus(name)
    val field = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val now = remember { booleanArrayOf(false) }
    val had = remember { kept.value }
    LaunchedEffect(Unit) {
        if (!had) return@LaunchedEffect
        withFrameNanos { }
        runCatching { field.requestFocus() }
    }
    return focusRequester(field).onFocusChanged {
        now[0] = it.isFocused
        // A field also loses the cursor by going away, and then there is no next frame here.
        scope.launch {
            withFrameNanos { }
            kept.value = now[0]
        }
    }
}

/** Where the page's own work runs, such as sending what it holds, until the page is closed. */
@Composable
internal fun rememberKeptScope(): CoroutineScope =
    rememberKept("scope", forget = { it.cancel() }) { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
