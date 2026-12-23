package sh.kettu.android.app

import android.os.Build
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.remote.KnownHost

/**
 * Home's states on made-up computers, for a Debug build started with
 * `--ez kettu_demo true --es kettu_demo_home <mode>`. Nothing here reaches a real computer.
 */
private enum class HomeDemo {
    /** Two computers with every kind of row. */
    Full,

    /** One computer with one request. */
    One,

    /** Many work sessions of two Bots beside the user's own. */
    Bots,

    /** Long names and hundreds of sessions. */
    Long,

    /** One computer without a Bot, a project or a session. */
    Empty,

    /** No computer at all. */
    None,

    /** Two computers, one of them away. */
    Away,

    /** One computer, away. */
    AllAway,

    /** A computer on its way that has not sent its lists. */
    Connecting,

    /** A computer that answers every list with an error. */
    Error,

    /** A computer that only knows what an old version did. */
    Old,

    /** A computer that needs an update before it can connect. */
    Outdated,

    /** Two computers where archiving, pinning, renaming and deleting take a moment and then hold. */
    Live,

    /**
     * One computer that cannot archive, nor be reached to rename or pin, with notes of agents
     * and no request, beside one that is away.
     */
    Quiet,

    /** One computer that reconnects beside one that failed to. */
    Reconnecting,
    ;

    fun computers(now: Double): List<DemoComputer> {
        val mac = known(1, "MacBook Pro", "macOS")
        val box = known(2, "build-box", "linux")
        return when (this) {
            Full -> listOf(DemoComputer(mac, macChannel(now), null), DemoComputer(box, boxChannel(now), null))
            One -> listOf(DemoComputer(mac, macChannel(now) { it.id == "g-command" || !it.asks }, null))
            Bots -> listOf(DemoComputer(mac, macChannel(now, botSessions), null))
            Long -> listOf(DemoComputer(mac, macChannel(now, longSessions), null), DemoComputer(box, boxChannel(now), null))
            Empty -> listOf(DemoComputer(mac, emptyChannel(), null))
            None -> emptyList()
            Away -> listOf(DemoComputer(mac, macChannel(now), null), DemoComputer(box, boxChannel(now), HostLinkVisual.Offline))
            AllAway -> listOf(DemoComputer(mac, macChannel(now), HostLinkVisual.Offline))
            Connecting -> listOf(DemoComputer(mac, FixtureChannel(fallback = { _, _ -> awaitCancellation() }), HostLinkVisual.Connecting))
            Error -> listOf(
                DemoComputer(
                    mac,
                    FixtureChannel(fallback = { _, _ -> throw HostRpcException("internal", "The list could not be read") }),
                    null,
                ),
            )
            Old -> listOf(DemoComputer(mac, oldChannel(now), null))
            Outdated -> listOf(DemoComputer(mac, macChannel(now), HostLinkVisual.Failed))
            Live -> listOf(DemoComputer(mac, liveChannel(now), null), DemoComputer(box, boxChannel(now), null))
            Quiet -> listOf(DemoComputer(mac, quietChannel(now), null), DemoComputer(box, boxChannel(now), HostLinkVisual.Offline))
            Reconnecting -> listOf(
                DemoComputer(mac, macChannel(now), HostLinkVisual.Reconnecting),
                DemoComputer(box, boxChannel(now), HostLinkVisual.Failed),
            )
        }
    }
}

/** The computers of the state called [name], or null when there is none of that name. */
internal fun homeDemo(name: String?): List<DemoComputer>? =
    HomeDemo.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }?.computers(System.currentTimeMillis().toDouble())

private fun known(seed: Int, name: String, system: String) = KnownHost(
    name = name,
    publicKey = ByteArray(32) { (it + seed * 40).toByte() },
    platform = system,
    version = "0.2.4",
    deviceName = Build.MODEL ?: "Phone",
)

private const val TRACKER = "/Users/me/Dev/habit-tracker"
private const val WEB = "/Users/me/Dev/habits-web"
private const val API = "/Users/me/Dev/notes-api"

/** A session that waits, runs, failed or ended [minutes] ago. */
private class DemoSession(
    val id: String,
    val title: String?,
    val project: String? = TRACKER,
    val agent: String = "claude-code",
    val minutes: Double,
    val asks: Boolean = false,
    val running: Boolean = false,
    val failed: Boolean = false,
    val limited: Boolean = false,
    val seen: Boolean = false,
    val pinned: Boolean = false,
    val parent: String? = null,
    val branch: String? = null,
    val pull: Int? = null,
    val step: Pair<Int, Int>? = null,
    val bot: Pair<String, String>? = null,
    val visibility: String = "project",
    val command: String = "pnpm test",
) {
    fun summary(now: Double): JsonObject = buildJsonObject {
        val at = if (running) now - 10_000 else now - minutes * 60_000
        put("id", id)
        put("agentId", agent)
        put("projectPath", project ?: "/Users/me/.kettu/scratch/$id")
        put("scratch", project == null)
        put("title", title)
        put("status", if (asks) "awaiting_permission" else if (running) "running" else "closed")
        put("attention", if (asks) "permission" else if (failed) "error" else if (running || seen || parent != null) "none" else "unread")
        put("permissionCount", if (asks) 1 else 0)
        put("createdAt", at - 600_000)
        put("updatedAt", at)
        put("parentId", parent)
        put("origin", if (bot == null) "user" else "bot_work")
        if (bot != null) {
            putJsonObject("bot") {
                put("botId", bot.first)
                put("role", "work")
                put("homeHostId", null as String?)
                put("botName", bot.second)
                put("botHandle", bot.second.lowercase())
                put("visibility", visibility)
            }
        }
        put("branch", branch)
        if (pull != null) {
            putJsonObject("pr") {
                put("number", pull)
                put("state", "open")
                put("url", "https://github.com/acme/app/pull/$pull")
            }
        }
        if (pinned) put("pinnedAt", at - 86_400_000)
        if (step != null) {
            putJsonObject("plan") {
                put("done", step.first)
                put("total", step.second)
                putJsonObject("current") {
                    put("index", step.first)
                    put("text", "Batch the writes")
                }
            }
        }
        if (asks || running) put("turnStartedAt", now - (minutes + 4) * 60_000)
        if (!asks && !running) {
            putJsonObject("lastTurn") {
                put("reason", if (limited) "limit" else if (failed) "failed" else "end_turn")
                put("endedAt", at)
                if (limited) {
                    putJsonObject("limit") {
                        put("window", "5h")
                        put("label", "5-hour")
                        put("account", "Personal")
                        put("resetsAt", now + 95 * 60_000)
                    }
                }
            }
        }
    }

    fun requests(now: Double): JsonObject = buildJsonObject {
        putJsonArray("entries") {
            if (asks) {
                addJsonObject {
                    put("kind", "tool")
                    put("id", "t-$id")
                    put("title", "Run $command")
                    put("toolKind", "execute")
                    put("status", "pending")
                    putJsonArray("content") {}
                    putJsonArray("locations") {}
                    putJsonObject("permission") {
                        put("requestId", "r-$id")
                        put("risk", "safe")
                        putJsonArray("options") {
                            option("allow-once", "Allow once", "allow_once")
                            option("allow-always", "Always allow", "allow_always")
                            option("reject-once", "Deny", "reject_once")
                        }
                    }
                    put("rawInput", command)
                    put("description", "Runs the tests with the midnight case.")
                }
            }
        }
        putJsonObject("askedAt") { if (asks) put("t-$id", now - minutes * 60_000) }
        putJsonArray("suggestions") {}
    }
}

private fun JsonArrayBuilder.option(id: String, name: String, kind: String) = addJsonObject {
    put("id", id)
    put("name", name)
    put("kind", kind)
}

private val macSessions = listOf(
    DemoSession("g-command", "Fix midnight streak reset", minutes = 2.0, asks = true, branch = "fix/streak-reset"),
    DemoSession("g-clean", "Clean up merged worktrees", minutes = 1.0, asks = true, command = "git worktree prune"),
    DemoSession("g-question", "Weekly habit grid view", WEB, "codex", minutes = 6.0, asks = true, branch = "feat/grid"),
    DemoSession("g-settings", "Quiet hours for notifications", null, minutes = 1.0, asks = true),
    DemoSession("g-ready", "JSON flag for habits report", minutes = 3.0, branch = "feat/report-json", pull = 208),
    DemoSession("g-review", "Review the --json flag", agent = "codex", minutes = 5.0, parent = "g-ready"),
    DemoSession("g-changelog", "Draft the changelog entry", minutes = 4.0, parent = "g-ready"),
    DemoSession("g-ship", "Ship the 0.0.11 build", minutes = 4.0, asks = true, bot = "b-dev" to "Dev", command = "fastlane beta"),
    DemoSession("g-grid", "Paginate GET /notes", WEB, "codex", minutes = 4.0, running = true),
    DemoSession("g-sync", "Benchmark the batch writer", API, minutes = 12.0, running = true, step = 2 to 5),
    DemoSession("g-failed", "Nightly dependency check", minutes = 41.0, failed = true),
)

private val botSessions = listOf(
    DemoSession("g-w-1", "Fix the crash when a widget has no habits", minutes = 6.0, running = true, bot = "b-dev" to "Dev"),
    DemoSession("g-w-2", "Keep the streak over a time zone change", minutes = 21.0, bot = "b-dev" to "Dev"),
    DemoSession("g-w-3", "Remove the old onboarding strings", minutes = 34.0, bot = "b-dev" to "Dev"),
    DemoSession("g-w-4", "Speed up the first launch", minutes = 58.0, bot = "b-dev" to "Dev"),
    DemoSession("g-w-5", "Update the TestFlight notes", minutes = 95.0, seen = true, bot = "b-dev" to "Dev"),
    DemoSession("g-w-6", "Triage widget crash reports", minutes = 180.0, seen = true, bot = "b-dev" to "Dev"),
    DemoSession("g-w-7", "Notes to self", minutes = 3.0, bot = "b-dev" to "Dev", visibility = "bot_private"),
    DemoSession("g-w-8", "Check the grid in dark mode", WEB, minutes = 12.0, bot = "b-argus" to "Argus"),
    DemoSession("g-own-1", "JSON flag for habits report", minutes = 14.0, pull = 208),
    DemoSession("g-own-2", "Quiet hours for notifications", agent = "codex", minutes = 130.0, seen = true),
    DemoSession("g-own-3", "Weekly habit grid view", WEB, "codex", minutes = 40.0, seen = true),
)

private val longSessions = macSessions + (1..240).map { n ->
    DemoSession(
        "g-long-$n",
        if (n % 3 == 0) {
            "Rewrite the settings screen so that every switch, picker and note of it fits on the smallest phone, part $n"
        } else {
            "Session number $n"
        },
        listOf(TRACKER, WEB, API)[n % 3],
        if (n % 2 == 0) "codex" else "claude-code",
        minutes = 60.0 + n * 37,
        seen = n % 5 != 0,
    )
}

private val boxSessions = listOf(
    DemoSession("g-plan", "POST /notes endpoint", "/home/me/notes-api", minutes = 9.0, asks = true, pinned = true),
    DemoSession("g-terminal", "Speed up the sync job", "/home/me/notes-api", minutes = 12.0, asks = true, pull = 206),
    DemoSession("g-limit", "Region heartbeat retries", "/home/me/relay-node", minutes = 35.0, failed = true, limited = true),
    DemoSession("g-unread", "Pricing page copy", "/home/me/website", "codex", minutes = 50.0),
    DemoSession("g-cloud-a", "Speed up the sync job", "/home/me/kettu-cloud", minutes = 7.0, running = true),
    DemoSession("g-cloud-b", "Trim the cold start", "/home/me/kettu-cloud", "codex", minutes = 3.0, running = true),
    DemoSession("g-tls", "Rotate the TLS certificates", "/home/me/infra", minutes = 90.0, failed = true),
    DemoSession("g-scripts", "Clean up the backup script", "/home/me/scripts", minutes = 2_000.0, seen = true),
    DemoSession("g-csv", "Compare two CSV exports", null, minutes = 2.0, running = true),
)

private val macProjects = listOf(TRACKER, WEB, API, "/Users/me/Dev/habits-docs")
private val boxProjects = listOf("notes-api", "kettu-cloud", "relay-node", "website", "infra", "scripts").map { "/home/me/$it" }

private fun macChannel(now: Double, sessions: List<DemoSession> = macSessions, keep: (DemoSession) -> Boolean = { true }): FixtureChannel {
    val shown = sessions.filter(keep)
    return FixtureChannel.demo(nowMs = now).sessions(shown, now).projects(macProjects, now)
        .respond("tasks.list", JsonArray(if (shown.any { it.id == "g-clean" }) listOf(task(now)) else emptyList()))
        .respond("bots.list", bots(now))
}

private const val DAY = 86_400_000.0

private val liveSessions = macSessions + listOf(
    DemoSession("g-tests", "Run the midnight cases", agent = "codex", minutes = 2.0, running = true, parent = "g-ready"),
    DemoSession("g-untitled", null, minutes = 15.0),
    DemoSession(
        "g-wordy",
        "Rewrite the settings screen so that every switch, picker and note of it fits on the smallest phone",
        WEB,
        minutes = 18.0,
    ),
)

/** Keeps what is done to its sessions and Bots, each change after a moment as over a slow connection. */
private fun liveChannel(now: Double): FixtureChannel {
    val channel = macChannel(now, liveSessions)
    val sessions = LinkedHashMap(liveSessions.associate { it.id to it.summary(now) })
    val views = LinkedHashMap(
        bots(now, unused = true).getValue("bots").jsonArray.associate { it.jsonObject.getValue("id").jsonPrimitive.content to it },
    )

    fun JsonObject.id() = getValue("sessionId").jsonPrimitive.content
    fun JsonObject.on(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull != false
    fun tree(id: String): List<String> =
        listOf(id) + sessions.filter { (it.value["parentId"] as? JsonPrimitive)?.contentOrNull == id }.keys.flatMap(::tree)

    fun change(id: String, vararg fields: Pair<String, JsonElement>) = synchronized(sessions) {
        sessions[id]?.let { sessions[id] = JsonObject(it + fields) }
    }

    fun act(method: String, change: (JsonObject) -> Unit) = channel.handle(method) { params ->
        delay(700)
        synchronized(sessions) { change(params) }
        JsonNull
    }
    channel.handle("sessions.list") { synchronized(sessions) { JsonArray(sessions.values.toList()) } }
    act("sessions.archive") { params ->
        val id = params.id()
        val at = JsonPrimitive(System.currentTimeMillis().toDouble())
        if (params.on("subSessions")) {
            tree(id).forEach { change(it, "archivedAt" to at, "status" to JsonPrimitive("closed")) }
        } else {
            tree(id).drop(1).forEach { change(it, "parentId" to JsonNull) }
            change(id, "archivedAt" to at)
        }
    }
    act("sessions.unarchive") { params -> tree(params.id()).forEach { change(it, "archivedAt" to JsonNull) } }
    act("sessions.pin") { params ->
        val at = JsonPrimitive(System.currentTimeMillis().toDouble())
        change(params.id(), "pinnedAt" to if (params.on("pinned")) at else JsonNull)
    }
    act("sessions.markUnread") { params ->
        change(params.id(), "attention" to JsonPrimitive(if (params.on("unread")) "unread" else "none"))
    }
    act("sessions.rename") { params -> change(params.id(), "title" to (params["title"] ?: JsonNull)) }
    act("sessions.delete") { params -> tree(params.id()).forEach(sessions::remove) }
    channel.handle("bots.list") { synchronized(sessions) { JsonObject(bots(now) + ("bots" to JsonArray(views.values.toList()))) } }
    act("bots.delete") { params -> views.remove(params.getValue("botId").jsonPrimitive.content) }
    channel.handle("bots.dismissIdle") { params ->
        val ids = params.getValue("botIds").jsonArray.map { it.jsonPrimitive.content }
        val at = JsonPrimitive(System.currentTimeMillis().toDouble())
        synchronized(sessions) { for (id in ids) views[id]?.let { views[id] = JsonObject(it.jsonObject + ("idleDismissedAt" to at)) } }
        buildJsonObject { put("dismissed", ids.size) }
    }
    return channel
}

private fun quietChannel(now: Double): FixtureChannel = macChannel(now) { !it.asks }
    .fail("sessions.archive", "internal", "The disk is full")
    .fail("projects.archive", "internal", "The disk is full")
    .fail("sessions.search", "unknown_method")
    .fail("sessions.rename", "offline")
    .fail("sessions.pin", "timeout")
    .fail("bots.delete", "internal", "The disk is full")
    .respond("bots.list", bots(now, unused = true))
    .respond("tasks.list", JsonArray(emptyList()))
    .respond(
        "agentInbox.list",
        buildJsonObject {
            putJsonArray("items") {
                note("n-report", "g-ready", "The --json flag is ready for review", now - 240_000)
                note("n-nightly", "g-failed", "Two dependencies have a new major version", now - 2_400_000)
            }
        },
    )

private fun JsonArrayBuilder.note(id: String, session: String, title: String, at: Double) = addJsonObject {
    put("id", id)
    put("sessionId", session)
    put("projectPath", TRACKER)
    put("agentId", "claude-code")
    put("agentName", "Claude Code")
    put("kind", "report")
    put("renderKind", "report")
    put("title", title)
    put("createdAt", at)
    put("updatedAt", at)
    put("unread", true)
    put("status", "open")
}

private fun boxChannel(now: Double) = FixtureChannel.demoLinux(nowMs = now).sessions(boxSessions, now).projects(boxProjects, now)

private fun emptyChannel() = FixtureChannel.demo().sessions(emptyList(), 0.0).projects(emptyList(), 0.0)

/** Knows no Bots, no tasks and no load, and leaves out every field that came later. */
private fun oldChannel(now: Double): FixtureChannel = FixtureChannel(features = emptySet())
    .sessions(emptyList(), now)
    .projects(listOf(TRACKER), now)
    .respond(
        "sessions.list",
        buildJsonArray {
            for ((index, title) in listOf("Fix midnight streak reset", "Weekly habit grid view").withIndex()) {
                addJsonObject {
                    put("id", "g-old-$index")
                    put("agentId", "claude-code")
                    put("projectPath", TRACKER)
                    put("title", title)
                    put("status", "closed")
                    put("createdAt", now - 7_200_000)
                    put("updatedAt", now - 3_600_000 * (index + 1))
                }
            }
        },
    )

private fun FixtureChannel.sessions(list: List<DemoSession>, now: Double): FixtureChannel = apply {
    respond("sessions.list", JsonArray(list.map { it.summary(now) }))
    val byId = list.associateBy { it.id }
    handle("sessions.requests") { params ->
        (byId[(params["sessionId"] as? JsonPrimitive)?.content] ?: DemoSession("none", "", minutes = 0.0)).requests(now)
    }
    for (method in listOf(
        "permissions.respond", "sessions.archive", "sessions.unarchive", "sessions.markUnread", "sessions.pin",
        "sessions.setBotWorkVisibility", "projects.move", "projects.pin", "bots.markSeen",
    )) {
        respondOk(method)
    }
}

private fun FixtureChannel.projects(paths: List<String>, now: Double): FixtureChannel = apply {
    val projects = LinkedHashMap(paths.mapIndexed { index, path -> path to project(index, path, now) }.toMap())
    handle("projects.list") { synchronized(projects) { JsonArray(projects.values.toList()) } }
    for ((method, archived) in listOf("projects.archive" to true, "projects.unarchive" to false)) {
        handle(method) { params ->
            delay(700)
            val path = params.getValue("path").jsonPrimitive.content
            val at = if (archived) JsonPrimitive(System.currentTimeMillis().toDouble()) else JsonNull
            synchronized(projects) {
                JsonObject(projects.getValue(path) + ("archivedAt" to at)).also { projects[path] = it }
            }
        }
    }
    respond("projects.worktreeSettings", buildJsonObject { put("branchTemplate", "{type}/{slug}") })
    respondOk("projects.setWorktreeSettings")
    handle("paths.complete") { params ->
        val folder = params.getValue("path").jsonPrimitive.content.substringBeforeLast('/', "~") + "/"
        buildJsonObject {
            put("folder", folder)
            putJsonArray("entries") {
                for (name in listOf("Dev", "Documents", "Downloads")) {
                    addJsonObject {
                        put("name", name)
                        put("kind", "folder")
                    }
                }
            }
        }
    }
}

private fun project(index: Int, path: String, now: Double): JsonObject = buildJsonObject {
    put("path", path)
    put("name", path.substringAfterLast('/'))
    put("missing", false)
    put("lastOpenedAt", now - index * 60_000)
    put("order", index)
    putJsonArray("repositories") {
        addJsonObject {
            put("path", path)
            put("name", "root")
            put("source", "root")
            put("git", index != 1)
        }
    }
    if (path.endsWith("docs")) {
        putJsonObject("icon") {
            put("kind", "icon")
            put("value", "rocket")
            put("color", "orange")
        }
    }
}

private fun task(now: Double): JsonObject = buildJsonObject {
    put("id", "t-export")
    put("projectPath", TRACKER)
    put("title", "Export shortcut")
    put("workflowId", "feature-development")
    put("workflowName", "Feature development")
    put("status", "running")
    putJsonArray("steps") {
        listOf("Spec", "Design", "Build", "Code review", "Test", "Ship").forEachIndexed { index, name ->
            addJsonObject {
                put("id", name.lowercase())
                put("name", name)
                put("state", if (index == 0) "done" else if (index == 1) "needs_you" else "not_reached")
                put("rounds", if (index < 2) 1 else 0)
            }
        }
    }
    put("at", 2)
    put("needsYou", true)
    put("error", false)
    put("running", true)
    putJsonArray("agents") { add("claude-code") }
    put("unread", false)
    put("createdAt", now - 3_600_000)
    put("updatedAt", now - 480_000)
}

private fun bots(now: Double, unused: Boolean = false): JsonObject = buildJsonObject {
    putJsonArray("bots") {
        bot(0, "b-dev", "Dev", "architect", "fox", "running", now, active = 2)
        bot(1, "b-argus", "Argus", "owl", "indigo", "idle", now, unread = true)
        bot(2, "b-atlas", "Atlas", "sentinel", "cyan", "idle", now, chats = true)
        bot(3, "b-nova", "Nova", "spark", "amber", "needs_you", now, needs = 1)
        bot(4, "b-ops", "Ops", "anvil", "slate", "paused", now, paused = true)
        if (unused) bot(5, "b-scout", "Scout", "owl", "slate", "idle", now, usedAt = now - 50 * DAY)
    }
    putJsonArray("requests") {
        request("q-ship", "b-dev", "Ship the 0.0.11 build", "running", now)
        request("q-crash", "b-dev", "Triage widget crash reports", "delivered", now)
    }
    putJsonArray("channels") {}
}

private fun JsonArrayBuilder.bot(
    order: Int,
    id: String,
    name: String,
    preset: String,
    palette: String,
    status: String,
    now: Double,
    active: Int = 0,
    needs: Int = 0,
    unread: Boolean = false,
    paused: Boolean = false,
    chats: Boolean = false,
    usedAt: Double = now - 60_000,
) = addJsonObject {
    put("id", id)
    put("name", name)
    put("handle", name.lowercase())
    put("description", "Looks after the habit tracker")
    putJsonObject("avatar") {
        put("kind", "preset")
        put("preset", preset)
        put("palette", palette)
    }
    put("agentId", "claude-code")
    put("paused", paused)
    put("status", status)
    put("unread", unread)
    put("activeCount", active)
    put("needsYouCount", needs)
    put("createdAt", minOf(now - (900 - 100 * order) * 3_600_000.0, usedAt))
    put("updatedAt", usedAt)
    put("lastActivityAt", usedAt)
    if (chats) {
        putJsonArray("chats") {
            chat("main", "Main", now)
            chat("c-2", "Release notes", now - 7_200_000)
            chat("c-3", "Crash triage", now - 90_000_000)
        }
    }
}

private fun JsonArrayBuilder.chat(id: String, title: String, at: Double) = addJsonObject {
    put("id", id)
    put("title", title)
    put("createdAt", at - 60_000)
    put("updatedAt", at)
}

private fun JsonArrayBuilder.request(id: String, bot: String, title: String, status: String, now: Double) = addJsonObject {
    put("id", id)
    put("botId", bot)
    put("title", title)
    put("prompt", title)
    put("projectPath", TRACKER)
    put("projectName", "habit-tracker")
    put("agentId", "claude-code")
    put("status", status)
    put("createdAt", now - 3_600_000)
    put("updatedAt", now - 60_000)
}
