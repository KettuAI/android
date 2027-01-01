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
}
