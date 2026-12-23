package sh.kettu.android.ui.search

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.HostManagePage
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.YouSubPage
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.ui.home.displayTitle
import sh.kettu.kit.model.ArtifactSummary
import sh.kettu.kit.model.BotView
import sh.kettu.kit.model.DeviceCache
import sh.kettu.kit.model.Project
import sh.kettu.kit.model.Routine
import sh.kettu.kit.model.SessionSummary
import sh.kettu.kit.model.TaskSummary
import java.text.Normalizer
import kotlin.coroutines.coroutineContext

/** What Search looks through, one chip each, what is found most first. */
@Serializable
internal enum class SearchScope(val title: String) {
    All("All"),
    Sessions("Sessions"),
    Bots("Bots"),
    Projects("Projects"),
    Library("Library"),
    Settings("Settings"),
}

internal typealias HostPair = Pair<HostModel, HostUiState>

internal class BotHit(
    val host: HostPair,
    val bot: BotView,
    /** The chat that holds the words, and what it says; none when the name matched. */
    val chatId: String? = null,
    val said: String? = null,
) {
    val key get() = "b/${host.first.id}/${bot.id}"
    val at: Double get() = bot.lastWorkAt ?: bot.updatedAt
}

/** A session, or a workflow's task, with what it says when its title is not what matched. */
internal class WorkHit(
    val host: HostPair,
    val session: SessionSummary? = null,
    val task: TaskSummary? = null,
    val said: String? = null,
) {
    val key get() = "${if (task != null) "t" else "s"}/${host.first.id}/${session?.id ?: task?.id}"
    val title: String get() = session?.displayTitle ?: task?.title.orEmpty()
    val at: Double get() = session?.updatedAt ?: task?.updatedAt ?: 0.0
}

internal class ProjectHit(val host: HostPair, val project: Project) {
    val key get() = "p/${host.first.id}/${project.path}"
}

internal class LibraryHit(val host: HostPair, val artifact: ArtifactSummary? = null, val routine: Routine? = null) {
    val key get() = if (artifact != null) "a/${host.first.id}/${artifact.id}" else "r/${host.first.id}/${routine?.id}"
}

/** Everything a search found. */
internal class SearchResults(
    val bots: List<BotHit> = emptyList(),
    val sessions: List<WorkHit> = emptyList(),
    val projects: List<ProjectHit> = emptyList(),
    val library: List<LibraryHit> = emptyList(),
    val settings: List<SettingsEntry> = emptyList(),
) {
    fun count(scope: SearchScope): Int = when (scope) {
        SearchScope.All -> bots.size + sessions.size + projects.size + library.size + settings.size
        SearchScope.Bots -> bots.size
        SearchScope.Sessions -> sessions.size
        SearchScope.Projects -> projects.size
        SearchScope.Library -> library.size
        SearchScope.Settings -> settings.size
    }
}

/** Case and accents aside, one character for one, so that a place found is a place in the text. */
internal fun fold(text: String): String = buildString(text.length) {
    for (c in text) {
        append(
            when {
                c.code < 0x80 || c.code >= 0x2E80 -> c.lowercaseChar()
                else -> Normalizer.normalize(c.toString(), Normalizer.Form.NFD).first().lowercaseChar()
            },
        )
    }
}

internal fun searchWords(text: String): List<String> = text.split(Regex("\\s+")).filter { it.isNotEmpty() }.map(::fold)

internal fun matches(text: String, words: List<String>): Boolean = fold(text).let { folded -> words.all { it in folded } }

internal fun findEverything(
    words: List<String>,
    hosts: List<HostPair>,
    artifacts: Map<String, List<ArtifactSummary>>,
    routines: Map<String, List<Routine>>,
    /** What was said, by computer and session. */
    said: Map<String, String>,
    /** This device is signed in to a Kettu account. */
    signedIn: Boolean = false,
): SearchResults {
    if (words.isEmpty()) return SearchResults()
    val bots = mutableListOf<BotHit>()
    val work = mutableListOf<WorkHit>()
    val projects = mutableListOf<ProjectHit>()
    val library = mutableListOf<LibraryHit>()
    for (pair in hosts) {
        val (host, state) = pair
        for (bot in state.bots) {
            if (matches(bot.name, words) || matches(bot.handle, words)) {
                bots += BotHit(pair, bot)
                continue
            }
            val chats = bot.chats.orEmpty().map { it.id to it.sessionId } + ("main" to bot.mainSessionId)
            chats.firstNotNullOfOrNull { (chat, session) ->
                session?.let { said["${host.id}/$it"] }?.let { BotHit(pair, bot, chat, it) }
            }?.let(bots::add)
        }
        for (session in state.activeUserSessions) {
            if (matches(session.displayTitle, words)) {
                work += WorkHit(pair, session)
            } else {
                said["${host.id}/${session.id}"]?.let { work += WorkHit(pair, session, said = it) }
            }
        }
        state.tasks.filter { it.archivedAt == null && matches(it.title, words) }.mapTo(work) { WorkHit(pair, task = it) }
        state.projects.filter { matches(it.name, words) }.mapTo(projects) { ProjectHit(pair, it) }
    }
    val states = hosts.associateBy { it.first.id }
    artifacts.flatMap { (id, list) -> list.mapNotNull { artifact -> states[id]?.let { LibraryHit(it, artifact) } } }
        .filter { it.artifact!!.deletedAt == null && matches(it.artifact.title, words) }
        .sortedByDescending { it.artifact!!.updatedAt }
        .let(library::addAll)
    for (pair in hosts) {
        routines[pair.first.id].orEmpty().filter { matches(it.name, words) }.mapTo(library) { LibraryHit(pair, routine = it) }
    }
    // A name that matches says more than a line in a conversation; the newest first in each.
    return SearchResults(
        bots = bots.distinctBy { it.key }.sortedWith(compareBy<BotHit> { it.said != null }.thenByDescending { it.at }),
        sessions = work.distinctBy { it.key }.sortedWith(compareBy<WorkHit> { it.said != null }.thenByDescending { it.at }),
        projects = projects.distinctBy { it.key },
        library = library.distinctBy { it.key },
        settings = settingsIndex(hosts, signedIn).filter { matches(it.title, words) || matches(it.detail, words) },
    )
}

/**
 * Looks through the conversations this device kept of computers that have no search of their own.
 * Reading and matching happen off the main thread.
 */
internal suspend fun savedMatches(words: List<String>, hosts: List<HostPair>, cache: DeviceCache): Map<String, String> =
    withContext(Dispatchers.IO) {
        val found = LinkedHashMap<String, String>()
        for ((host, state) in hosts) {
            for (session in state.activeUserSessions.sortedByDescending { it.updatedAt }.take(300)) {
                coroutineContext.ensureActive()
                val line = cache.thread(session.id, host.id)?.entries?.firstNotNullOfOrNull { snippet(it, words) } ?: continue
                found["${host.id}/${session.id}"] = line
                if (found.size >= 30) return@withContext found
            }
        }
        found
    }

/** The words around the first match in a message that holds every word. */
private fun snippet(entry: JsonObject, words: List<String>): String? {
    val text = when (entry.string("kind")) {
        "agent" -> entry.string("markdown").orEmpty()
        "user" -> (entry["content"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.string("text") }?.joinToString(" ").orEmpty()
        else -> return null
    }
    val folded = fold(text)
    if (!words.all { it in folded }) return null
    val at = folded.indexOf(words.first())
    val start = (at - 40).coerceAtLeast(0)
    val end = (at + words.first().length + 80).coerceAtMost(text.length)
    return (if (start > 0) "…" else "") + text.substring(start, end).replace('\n', ' ') + (if (end < text.length) "…" else "")
}

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

@Serializable
internal enum class OpenedKind { Session, Artifact, Routine }

/** Something opened from Search. */
@Serializable
internal data class OpenedItem(val kind: OpenedKind, val hostId: String, val id: String)

/** What was searched and what was opened from it, kept on this device, newest first. */
internal object SearchHistory {
    private const val FILE = "kettu_search_history"
    private const val QUERIES = "recent_queries"
    private const val OPENED = "opened"
    private const val SEPARATOR = "\u001F"
    private val items = ListSerializer(OpenedItem.serializer())

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun searches(context: Context): List<String> =
        prefs(context).getString(QUERIES, null).orEmpty().split(SEPARATOR).filter { it.isNotBlank() }.take(8)

    fun add(context: Context, text: String): List<String> =
        keep(context, (listOf(text) + searches(context).filter { it != text }).take(8))

    fun remove(context: Context, text: String): List<String> = keep(context, searches(context) - text)

    fun clear(context: Context): List<String> = keep(context, emptyList())

    private fun keep(context: Context, list: List<String>): List<String> {
        prefs(context).edit().putString(QUERIES, list.joinToString(SEPARATOR)).apply()
        return list
    }

    fun opened(context: Context): List<OpenedItem> = prefs(context).getString(OPENED, null)
        ?.let { runCatching { Json.decodeFromString(items, it) }.getOrNull() }.orEmpty()

    fun addOpened(context: Context, item: OpenedItem): List<OpenedItem> {
        val list = (listOf(item) + opened(context).filter { it != item }).take(12)
        prefs(context).edit().putString(OPENED, Json.encodeToString(items, list)).apply()
        return list
    }
}

/**
 * A settings page Search can find: this device's own pages, and the parts of each computer's
 * settings the app shows. No computer lists its settings to a device, so the app keeps this index.
 */
internal class SettingsEntry(
    val id: String,
    val title: String,
    /** What it is about, or the computer it belongs to. */
    val detail: String,
    val icon: KettuIcon,
    val route: AppRoute,
    /** The computer it belongs to; none for this device's own. */
    val host: HostUiState? = null,
)

internal fun settingsIndex(hosts: List<HostPair>, signedIn: Boolean): List<SettingsEntry> = buildList {
    val device = Build.MODEL
    fun own(id: String, title: String, detail: String, icon: KettuIcon, route: AppRoute) =
        add(SettingsEntry(id, KettuStrings.t(title), detail, icon, route))
    fun page(page: YouSubPage) = AppRoute.YouPage(page)
    own("settings", "You", KettuStrings.tf("Account, computers, this %@ and the connection", device), KettuIcon.User, AppRoute.You)
    if (signedIn) own("account", "Account", KettuStrings.t("Your Kettu account, its plan and where it is signed in"), KettuIcon.User, page(YouSubPage.Account))
    own("name", "Name", KettuStrings.tf("What your computers call this %@", device), KettuIcon.Phone, page(YouSubPage.Name))
    own("notifications", "Notifications", KettuStrings.t("What Kettu tells you about, and how"), KettuIcon.Bell, page(YouSubPage.Notifications))
    own("notification-sounds", "Notification sounds", KettuStrings.t("Alert tones by kind of notice"), KettuIcon.Volume, page(YouSubPage.Notifications))
    own("lock", "App lock", KettuStrings.t("Fingerprint, face or screen lock to open Kettu"), KettuIcon.Lock, page(YouSubPage.Security))
    own("input", "Input", KettuStrings.t("Return key and sending while a turn runs"), KettuIcon.Keyboard, page(YouSubPage.Input))
    own("appearance", "Appearance", KettuStrings.t("Theme, color mode and text size"), KettuIcon.Appearance, page(YouSubPage.Appearance))
    own("app-icon", "App icon", KettuStrings.t("Kettu's icon on the Home Screen"), KettuIcon.Apps, page(YouSubPage.AppIcon))
    own("language", "Language", KettuStrings.t("The language Kettu speaks"), KettuIcon.Language, AppRoute.Language)
    own("storage", "Storage", KettuStrings.tf("What this %@ keeps, and clearing it", device), KettuIcon.Database, page(YouSubPage.Storage))
    own("computers", "Computers", KettuStrings.t("Add, manage and remove your computers"), KettuIcon.Computer, AppRoute.Hosts)
    own("routines", "Routines", KettuStrings.t("Prompts your computers run on a schedule"), KettuIcon.Routines, AppRoute.Routines())
    own("relay", "Relay", KettuStrings.t("Reach your computers from any network, or keep to your own"), KettuIcon.Relay, page(YouSubPage.Connection))
    own("help", "Help", KettuStrings.t("Docs, reporting a problem and GitHub"), KettuIcon.Help, page(YouSubPage.Help))
    own("whats-new", "What's new", KettuStrings.t("What each version of the app brought"), KettuIcon.Sparkles, page(YouSubPage.WhatsNew))
    own("about", "About Kettu", KettuStrings.t("The version, the source and privacy"), KettuIcon.Info, page(YouSubPage.About))
    own("acknowledgements", "Acknowledgements", KettuStrings.t("The open source Kettu uses"), KettuIcon.Doc, page(YouSubPage.Acknowledgements))

    for ((host, state) in hosts) {
        val id = host.id
        fun of(key: String, title: String, icon: KettuIcon, route: AppRoute) =
            add(SettingsEntry("$id/$key", KettuStrings.t(title), state.name, icon, route, state))
        fun manage(page: HostManagePage) = AppRoute.HostManage(id, page)
        of("settings", "Computer settings", KettuIcon.Settings, AppRoute.Host(id))
        of("agents", "Agents", KettuIcon.Robot, manage(HostManagePage.Agents))
        of("providers", "Model providers", KettuIcon.Plug, AppRoute.ModelProviders(id))
        of("new-sessions", "New sessions", KettuIcon.NewSession, AppRoute.HostSettings(id))
        of("remote", "Remote control", KettuIcon.Devices, manage(HostManagePage.RemoteAccess))
        of("relay", "Relay", KettuIcon.Relay, manage(HostManagePage.RemoteAccess))
        of("notify", "Notifications from this computer", KettuIcon.Bell, AppRoute.HostNotifications(id))
        of("updates", "Updates", KettuIcon.Download, manage(HostManagePage.Updates))
        of("report", "Report a problem", KettuIcon.Flag, manage(HostManagePage.ReportProblem))
        of("memory", "Memory", KettuIcon.Memory, manage(HostManagePage.Memory))
        of("ssh", "SSH servers", KettuIcon.Server, AppRoute.SshServers(id))
        of("cloud-sync", "Cloud sync", KettuIcon.Cloud, manage(HostManagePage.CloudSync))
        of("git", "Git", KettuIcon.Branch, AppRoute.HostSettings(id))
        of("archived", "Archived sessions", KettuIcon.Archive, AppRoute.ArchivedSessions(id))
        of("sharing", "Sharing", KettuIcon.Share, manage(HostManagePage.Sharing))
        of("advanced", "Advanced", KettuIcon.Wrench, AppRoute.HostSettings(id))
        of("files", "Files", KettuIcon.Folder, manage(HostManagePage.HostFiles))
        of("load", "Computer load", KettuIcon.Cpu, AppRoute.HostLoad(id))
        of("marketplace", "Marketplace", KettuIcon.Marketplace, AppRoute.Marketplace(id))
    }
}
