package sh.kettu.android.ui.files

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class FileEditorDraftStoreTest {

    @Test
    fun `persists and restores draft across store instances without losing unsaved state`(@TempDir tempDir: File) {
        val draftDir = File(tempDir, "file_editor_drafts")
        val storeA = FileEditorDraftStore(draftDir)
        val id = FileEditorDraftStore.newDraftId()
        val now = 1_800_000_000_000L

        assertTrue(
            storeA.save(
                id,
                FileEditorDraft(
                    hostId = "host-1",
                    projectPath = "/work/app",
                    filePath = "src/Main.kt",
                    text = "fun main() = println(\"edited\")",
                    baseVersion = "sha256-v1",
                    selectionStart = 12,
                    selectionEnd = 18,
                    updatedAtMs = now,
                ),
            ),
        )

        // Simulate process death by constructing a fresh store over the same private directory.
        val storeB = FileEditorDraftStore(draftDir)
        val restored = storeB.readMatching(
            draftId = id,
            hostId = "host-1",
            projectPath = "/work/app",
            filePath = "src/Main.kt",
            nowMs = now + 60_000L,
        )
        assertNotNull(restored)
        assertEquals("fun main() = println(\"edited\")", restored!!.text)
        assertEquals("sha256-v1", restored.baseVersion)

        val initial = resolveFileEditorInitialState(
            initialText = "fun main() = println(\"original\")",
            initialVersion = "sha256-v1",
            restoredDraft = restored,
            hostLoaded = true,
        )
        assertEquals("fun main() = println(\"original\")", initial.baseText)
        assertEquals("sha256-v1", initial.fileVersion)
        assertEquals("fun main() = println(\"edited\")", initial.editorText)
        assertEquals(12, initial.selectionStart)
        assertEquals(18, initial.selectionEnd)
        assertTrue(initial.editorText != initial.baseText)

        // Draft must not restore into a different file, project, or host.
        assertNull(storeB.readMatching(id, "host-1", "/work/app", "src/Other.kt", nowMs = now + 60_000L))
        assertNull(storeB.readMatching(id, "host-2", "/work/app", "src/Main.kt", nowMs = now + 60_000L))

        // Delete removes the draft immediately (as on save or discard).
        storeB.delete(id)
        assertNull(storeB.readMatching(id, "host-1", "/work/app", "src/Main.kt", nowMs = now + 60_000L))
        assertEquals(0, draftDir.listFiles().orEmpty().size)
    }

    @Test
    fun `restoring against a file that changed on the computer keeps old baseVersion for conflict detection`() {
        val draft = FileEditorDraft(
            hostId = "host-1",
            projectPath = "/work/app",
            filePath = "README.md",
            text = "phone edit",
            baseVersion = "sha256-v1",
            selectionStart = 5,
            selectionEnd = 5,
            updatedAtMs = 1_000L,
        )
        val initial = resolveFileEditorInitialState(
            initialText = "computer changed this file",
            initialVersion = "sha256-v2",
            restoredDraft = draft,
            hostLoaded = true,
        )

        // Keeps original baseVersion so saving sends v1 and triggers host conflict dialog.
        assertEquals("sha256-v1", initial.fileVersion)
        assertEquals("phone edit", initial.editorText)
        assertTrue(initial.restoredNeedsResolution)

        // Even if the computer's new text happens to equal the draft text, version drift still marks unsaved.
        val identicalTextDrift = resolveFileEditorInitialState(
            initialText = "phone edit",
            initialVersion = "sha256-v2",
            restoredDraft = draft,
            hostLoaded = true,
        )
        assertEquals("sha256-v1", identicalTextDrift.fileVersion)
        assertTrue(identicalTextDrift.restoredNeedsResolution)
    }

    @Test
    fun `prunes expired drafts, corrupt files, stale temps, and rejects invalid draft ids`(@TempDir tempDir: File) {
        val draftDir = File(tempDir, "file_editor_drafts")
        val store = FileEditorDraftStore(draftDir)
        val now = 2_000_000_000_000L
        val oldId = "draft-old"
        val freshId = "draft-fresh"

        assertTrue(
            store.save(
                oldId,
                FileEditorDraft(
                    hostId = "h",
                    projectPath = "/p",
                    filePath = "a.txt",
                    text = "old",
                    baseVersion = "v1",
                    updatedAtMs = now - FileEditorDraftStore.DEFAULT_TTL_MS - 1_000L,
                ),
            ),
        )
        assertTrue(
            store.save(
                freshId,
                FileEditorDraft(
                    hostId = "h",
                    projectPath = "/p",
                    filePath = "b.txt",
                    text = "fresh",
                    baseVersion = "v1",
                    updatedAtMs = now - 5_000L,
                ),
            ),
        )
        File(draftDir, "corrupt.json").writeText("{not-json")
        val staleTmp = File(draftDir, "stale.tmp").apply {
            writeText("partial")
            setLastModified(now - 2L * 60L * 60L * 1000L)
        }

        store.pruneExpired(nowMs = now)

        assertNull(store.readMatching(oldId, "h", "/p", "a.txt", nowMs = now))
        assertNotNull(store.readMatching(freshId, "h", "/p", "b.txt", nowMs = now))
        assertFalse(File(draftDir, "corrupt.json").exists())
        assertFalse(staleTmp.exists())

        // Path traversal / invalid IDs are rejected without touching parent directories.
        assertFalse(FileEditorDraftStore.isValidDraftId("../escape"))
        assertFalse(
            store.save(
                "../escape",
                FileEditorDraft(
                    hostId = "h",
                    projectPath = "/p",
                    filePath = "a.txt",
                    text = "x",
                    updatedAtMs = now,
                ),
            ),
        )
        assertNull(store.readMatching("../escape", "h", "/p", "a.txt", nowMs = now))
    }

    @Test
    fun `stores multi-megabyte file draft on disk cleanly outside Bundle limits`(@TempDir tempDir: File) {
        val store = FileEditorDraftStore(File(tempDir, "drafts"))
        val id = FileEditorDraftStore.newDraftId()
        val largeContent = "line of code 1234567890\n".repeat(100_000) // ~2.4 MB (> Android 1 MB Binder limit)
        val now = 3_000_000_000_000L

        assertTrue(
            store.save(
                id,
                FileEditorDraft(
                    hostId = "h",
                    projectPath = "/p",
                    filePath = "big.html",
                    text = largeContent,
                    baseVersion = "v-big",
                    updatedAtMs = now,
                ),
            ),
        )

        val restored = store.readMatching(id, "h", "/p", "big.html", nowMs = now + 1000L)
        assertNotNull(restored)
        assertEquals(largeContent.length, restored!!.text.length)
        assertEquals(largeContent, restored.text)
    }
}
