package sh.kettu.kit.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.client.drives
import sh.kettu.kit.client.listDrives
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.core.HostEvent
import sh.kettu.kit.core.KettuJson

class HostFolderPathTest {

    private class StubChannel(private val response: JsonElement) : HostChannel {
        val methods = mutableListOf<String>()
        override val events: Flow<HostEvent> = emptyFlow()
        override suspend fun request(method: String, params: JsonObject): JsonElement {
            methods.add(method)
            return response
        }
    }

    @Test
    fun `detects platform from host system string and fallback sample path`() {
        assertEquals(HostFolderPlatform.MACOS, HostFolderPlatform.detect("macOS 26.1 (arm64)"))
        assertEquals(HostFolderPlatform.MACOS, HostFolderPlatform.detect("darwin"))
        assertEquals(HostFolderPlatform.WINDOWS, HostFolderPlatform.detect("Windows 11"))
        assertEquals(HostFolderPlatform.WINDOWS, HostFolderPlatform.detect("win32"))
        assertEquals(HostFolderPlatform.LINUX, HostFolderPlatform.detect("Ubuntu 24.04.1 LTS"))
        assertEquals(HostFolderPlatform.WINDOWS, HostFolderPlatform.detect(null, samplePath = """C:\Users\sam"""))
        assertEquals(HostFolderPlatform.LINUX, HostFolderPlatform.detect(null, samplePath = "/Users/sam"))
    }

    @Test
    fun `macOS parent navigation and breadcrumbs cover root and mounted volumes`() {
        assertEquals("/Users/sam", HostFolderPath.parent("/Users/sam/Dev", HostFolderPlatform.MACOS))
        assertEquals("/", HostFolderPath.parent("/Users", HostFolderPlatform.MACOS))
        assertNull(HostFolderPath.parent("/", HostFolderPlatform.MACOS))

        assertEquals("/Volumes", HostFolderPath.parent("/Volumes/ExternalSSD", HostFolderPlatform.MACOS))
        val trail = HostFolderPath.crumbs("/Volumes/ExternalSSD/Repo", HostFolderPlatform.MACOS)
        assertEquals(listOf("/", "/Volumes", "/Volumes/ExternalSSD", "/Volumes/ExternalSSD/Repo"), trail.map { it.path })

        assertTrue(HostFolderPath.isMountedVolumePath("/Volumes", HostFolderPlatform.MACOS))
        assertTrue(HostFolderPath.isMountedVolumePath("/Volumes/ExternalSSD", HostFolderPlatform.MACOS))
        assertFalse(HostFolderPath.isMountedVolumePath("/Users/sam", HostFolderPlatform.MACOS))
        assertFalse(HostFolderPath.isMountedVolumePath("/Volumes/ExternalSSD", HostFolderPlatform.LINUX))
    }

    @Test
    fun `windows navigation climbs past drive root into drives sentinel when supported`() {
        assertEquals(
            HostFolderPath.DRIVES_SENTINEL,
            HostFolderPath.parent("""C:\""", HostFolderPlatform.WINDOWS, supportsDrives = true),
        )
        assertNull(
            HostFolderPath.parent(HostFolderPath.DRIVES_SENTINEL, HostFolderPlatform.WINDOWS, supportsDrives = true),
        )
        assertNull(
            HostFolderPath.parent("""C:\""", HostFolderPlatform.WINDOWS, supportsDrives = false),
        )

        val trail = HostFolderPath.crumbs("""D:\Work\app""", HostFolderPlatform.WINDOWS, supportsDrives = true)
        assertEquals(listOf(HostFolderPath.DRIVES_SENTINEL, """D:\""", """D:\Work""", """D:\Work\app"""), trail.map { it.path })
        assertTrue(trail.first().isDrivesPlace)

        assertEquals(
            """\\nas\projects\""",
            HostFolderPath.parent("""\\nas\projects\repo""", HostFolderPlatform.WINDOWS, supportsDrives = true),
        )
        assertNull(
            HostFolderPath.parent("""\\nas\projects\""", HostFolderPlatform.WINDOWS, supportsDrives = true),
        )
    }

    @Test
    fun `shortcuts expose platform-specific volumes and drive entries`() {
        val mac = HostFolderPath.shortcuts(HostFolderPlatform.MACOS, "/Users/sam", "/Users/sam/Dev", null, false)
        assertEquals(
            listOf(
                HostFolderShortcut("/Users/sam", HostFolderShortcut.Kind.Home),
                HostFolderShortcut("/Volumes", HostFolderShortcut.Kind.Volumes),
                HostFolderShortcut("/", HostFolderShortcut.Kind.Root),
            ),
            mac,
        )

        val win = HostFolderPath.shortcuts(
            HostFolderPlatform.WINDOWS,
            """C:\Users\sam""",
            """C:\Users\sam""",
            listOf("""C:\""", """D:\"""),
            supportsDrives = true,
        )
        assertEquals(
            listOf(
                HostFolderShortcut("""C:\Users\sam""", HostFolderShortcut.Kind.Home),
                HostFolderShortcut(HostFolderPath.DRIVES_SENTINEL, HostFolderShortcut.Kind.Drives),
                HostFolderShortcut("""C:\""", HostFolderShortcut.Kind.Drive("""C:\""")),
                HostFolderShortcut("""D:\""", HostFolderShortcut.Kind.Drive("""D:\""")),
            ),
            win,
        )

        val legacyWin = HostFolderPath.shortcuts(
            HostFolderPlatform.WINDOWS,
            """C:\Users\sam""",
            """C:\Users\sam""",
            null,
            supportsDrives = false,
        )
        assertEquals(
            listOf(
                HostFolderShortcut("""C:\Users\sam""", HostFolderShortcut.Kind.Home),
                HostFolderShortcut("""C:\""", HostFolderShortcut.Kind.Drive("""C:\""")),
            ),
            legacyWin,
        )
    }

    @Test
    fun `listDrives and drives call paths drives RPC and HostDetails decodes drives capability`() = runTest {
        val channel = StubChannel(JsonArray(listOf(JsonPrimitive("""C:\"""), JsonPrimitive("""D:\"""))))
        val client = HostClient(channel)

        assertEquals(listOf("""C:\""", """D:\"""), client.listDrives())
        assertEquals(listOf(HostDrive("""C:\"""), HostDrive("""D:\""")), client.drives())
        assertEquals(listOf("paths.drives", "paths.drives"), channel.methods)

        val details = KettuJson.decodeFromJsonElement<HostDetails>(
            KettuJson.parseToJsonElement(
                """{"name":"Workstation","version":"0.1.39","system":"Windows 11","sharing":true,"updates":true,"remoteSwitch":true,"remoteReset":true,"drives":true}""",
            ),
        )
        assertEquals(true, details.drives)
    }

    @Test
    fun `normalizeProjectPathKey handles POSIX, ASCII drive, backslash UNC, and forward UNC consistently`() {
        // POSIX preserves case and collapses trailing slashes to root.
        assertEquals("", HostFolderPath.normalizeProjectPathKey("   "))
        assertEquals("/", HostFolderPath.normalizeProjectPathKey("/"))
        assertEquals("/", HostFolderPath.normalizeProjectPathKey("///"))
        assertEquals("/Work/App", HostFolderPath.normalizeProjectPathKey("/Work/App/"))

        // Windows ASCII drive letters lowercase and normalize separators.
        assertEquals("c:/", HostFolderPath.normalizeProjectPathKey("C:"))
        assertEquals("c:/", HostFolderPath.normalizeProjectPathKey("""C:\"""))
        assertEquals("c:/users/dev/app", HostFolderPath.normalizeProjectPathKey("""C:\Users\Dev\App\"""))
        assertEquals("c:/users/dev/app", HostFolderPath.normalizeProjectPathKey("c:/users/dev/app/"))

        // Non-ASCII leading letter with colon is not treated as a Windows drive.
        assertEquals("é:/Work/App", HostFolderPath.normalizeProjectPathKey("é:/Work/App/"))

        // Both backslash and forward-slash UNC normalize identically and bare \\ does not collide with /.
        assertEquals("//server/share/repo", HostFolderPath.normalizeProjectPathKey("""\\Server\Share\Repo\"""))
        assertEquals("//server/share/repo", HostFolderPath.normalizeProjectPathKey("//Server/Share/Repo/"))
        assertEquals("//", HostFolderPath.normalizeProjectPathKey("""\\"""))
        assertFalse(HostFolderPath.normalizeProjectPathKey("""\\""") == HostFolderPath.normalizeProjectPathKey("/"))
    }

    @Test
    fun `ProjectOwnerIndex enforces active-first precedence and idempotent canonical promotion`() {
        val activeParent = Project(
            path = "/work/app",
            name = "App",
            folders = listOf("/work/app", "/work/app-extra"),
            repositories = listOf(
                ProjectRepository(path = "/work/app/sub", name = "sub", source = "discovered", git = true),
                ProjectRepository(path = "/work/app/child", name = "child", source = "discovered", git = true),
            ),
        )
        val activeChild = Project(path = "/work/app/child", name = "Child")
        val archivedColliding = Project(
            path = "/work/app/sub",
            name = "Archived Sub",
            folders = listOf("/work/app/sub", "/work/shared-from-archived"),
            archivedAt = 1_000.0,
        )
        val archivedStandalone = Project(
            path = "/work/legacy",
            name = "Legacy",
            repositories = listOf(
                ProjectRepository(path = "/work/legacy/repo", name = "repo", source = "discovered", git = true),
            ),
            archivedAt = 2_000.0,
        )

        val index = HostFolderPath.ProjectOwnerIndex.from(
            listOf(archivedStandalone, archivedColliding, activeParent, activeChild),
        )

        // Active primary beats parent's discovered repo.
        val childBucket = index.resolveSessionBucket("/work/app/child", null)
        assertEquals("/work/app/child", childBucket.key)
        assertFalse(childBucket.isArchivedOwner)

        // Active projectOwner beats archived projectPath.
        val activeOwnerOverArchivedPath = index.resolveSessionBucket("/work/legacy", "/work/app")
        assertEquals("/work/app", activeOwnerOverArchivedPath.key)
        assertFalse(activeOwnerOverArchivedPath.isArchivedOwner)

        // Archived project whose primary path is owned by active parent promotes unclaimed folders to active parent.
        val promoted = index.resolveSessionBucket("/work/shared-from-archived", null)
        assertEquals("/work/app", promoted.key)
        assertEquals("/work/app", promoted.representativePath)
        assertFalse(promoted.isArchivedOwner)
        assertEquals(promoted.key, index.resolveTargetKey(promoted.representativePath))

        // Standalone archived project still owns its own repos and stays archived.
        val legacyRepo = index.resolveSessionBucket("/work/legacy/repo", null)
        assertEquals("/work/legacy", legacyRepo.key)
        assertTrue(legacyRepo.isArchivedOwner)
        assertEquals(legacyRepo.key, index.resolveTargetKey(legacyRepo.representativePath))

        // Unmatched path falls back to projectOwner before projectPath.
        val unmatched = index.resolveSessionBucket("/work/gone/sub", "/work/gone/")
        assertEquals("/work/gone", unmatched.key)
        assertFalse(unmatched.isCanonicalOwner)
        assertEquals(unmatched.key, index.resolveTargetKey(unmatched.representativePath))
    }

    @Test
    fun `ProjectOwnerIndex keeps archived primary paths disjoint during active-alias promotion and skips blank primaries`() {
        val activeA = Project(
            path = "/work/a",
            name = "Active A",
            repositories = listOf(
                ProjectRepository(path = "/work/b", name = "b", source = "discovered", git = true),
            ),
        )
        val archivedB = Project(
            path = "/work/b",
            name = "Archived B",
            folders = listOf("/work/b", "/work/c", "/work/b-unclaimed"),
            repositories = listOf(
                ProjectRepository(path = "/work/d", name = "d", source = "discovered", git = true),
            ),
            archivedAt = 1_000.0,
        )
        val archivedC = Project(
            path = "/work/c",
            name = "Archived C",
            folders = listOf("/work/c", "/work/c-extra"),
            archivedAt = 1_100.0,
        )
        val archivedD = Project(
            path = "/work/d",
            name = "Archived D",
            folders = listOf("/work/d", "/work/d-extra"),
            archivedAt = 1_200.0,
        )
        val malformedActive = Project(
            path = "   ",
            name = "Malformed Active",
            folders = listOf("/work/orphan"),
        )
        val malformedArchived = Project(
            path = "",
            name = "Malformed Archived",
            repositories = listOf(
                ProjectRepository(path = "/work/orphan-repo", name = "orphan-repo", source = "discovered", git = true),
            ),
            archivedAt = 1_300.0,
        )

        val index = HostFolderPath.ProjectOwnerIndex.from(
            listOf(activeA, archivedB, archivedC, archivedD, malformedActive, malformedArchived),
        )

        // Archived C and D retain their own primary paths and stay fixed points (never overwritten by B's activeAlias).
        val cExtra = index.resolveSessionBucket("/work/c-extra", null)
        assertEquals("/work/c", cExtra.key)
        assertEquals("/work/c", cExtra.representativePath)
        assertTrue(cExtra.isArchivedOwner)
        assertEquals(cExtra.key, index.resolveTargetKey(cExtra.representativePath))

        val dExtra = index.resolveSessionBucket("/work/d-extra", null)
        assertEquals("/work/d", dExtra.key)
        assertEquals("/work/d", dExtra.representativePath)
        assertTrue(dExtra.isArchivedOwner)
        assertEquals(dExtra.key, index.resolveTargetKey(dExtra.representativePath))

        // Unclaimed folder of B still promotes cleanly to active A.
        val bUnclaimed = index.resolveSessionBucket("/work/b-unclaimed", null)
        assertEquals("/work/a", bUnclaimed.key)
        assertFalse(bUnclaimed.isArchivedOwner)
        assertEquals(bUnclaimed.key, index.resolveTargetKey(bUnclaimed.representativePath))

        // Malformed projects with blank primary paths do not pollute ownership.
        val orphan = index.resolveSessionBucket("/work/orphan", null)
        assertEquals("/work/orphan", orphan.key)
        assertFalse(orphan.isCanonicalOwner)
        val orphanRepo = index.resolveSessionBucket("/work/orphan-repo", null)
        assertEquals("/work/orphan-repo", orphanRepo.key)
        assertFalse(orphanRepo.isCanonicalOwner)
    }
}
