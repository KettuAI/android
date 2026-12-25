package sh.kettu.android.share

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.SharedAttachmentUpload
import sh.kettu.android.ui.composer.MAX_ATTACHMENTS_PER_MESSAGE
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.model.Attachment
import sh.kettu.kit.model.DraftStore
import sh.kettu.kit.remote.KnownHost
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class SharedFilesLimitTest {

    private lateinit var prevLocale: String

    @BeforeEach
    fun setUp() {
        prevLocale = KettuStrings.currentLocale
        KettuStrings.currentLocale = "en"
    }

    @AfterEach
    fun tearDown() {
        KettuStrings.currentLocale = prevLocale
    }

    @Test
    fun `copySharedSources stops at 20 files without opening excess items`(@TempDir tempDir: File) {
        val opened = AtomicInteger(0)
        val sources = (1..25).map { idx ->
            {
                opened.incrementAndGet()
                SharedFileSource(
                    displayName = "file-$idx.txt",
                    reportedSize = 5L,
                    mimeType = "text/plain",
                    openStream = { ByteArrayInputStream("hello".toByteArray()) },
                )
            }
        }

        val copies = copySharedSources(root = tempDir, sources = sources)

        assertEquals(MAX_ATTACHMENTS_PER_MESSAGE, copies.files.size)
        assertEquals(5, copies.skippedOverLimit)
        assertEquals(MAX_ATTACHMENTS_PER_MESSAGE, opened.get())
        assertEquals(MAX_ATTACHMENTS_PER_MESSAGE, tempDir.listFiles()?.size ?: 0)
        assertTrue(copies.tooLarge.isEmpty())
        assertTrue(copies.unreadable.isEmpty())

        val summary = sharedFileSummaryLines(copies)
        assertTrue(summary.any { it.contains("Up to 20 attachments per message.") }, summary.toString())
    }

    @Test
    fun `SessionModel attachShared discards copies dropped by attachment limit`(@TempDir tempDir: File) = runBlocking {
        val uploaded = AtomicInteger(0)
        val channel = FixtureChannel(fallback = { _, _ -> JsonNull })
            .handle("attachments.add") {
                val id = "att-${uploaded.incrementAndGet()}"
                buildJsonObject {
                    put("id", id)
                    put("type", "file")
                    put("mimeType", "text/plain")
                    put("name", "$id.txt")
                    put("size", 3)
                }
            }
        val host = HostModel(
            knownHost = KnownHost(name = "Mac", publicKey = ByteArray(32) { 5 }),
            channel = channel,
            deviceCache = null,
            dispatcher = Dispatchers.Unconfined,
            drafts = DraftStore(tempDir, delayMillis = 0L),
        )
        try {
            val session = host.sessionModel("sess-share-limit")
            val existing = (1..18).map { i ->
                Attachment(id = "pre-$i", type = "file", mimeType = "text/plain", name = "pre-$i.txt", size = 1)
            }
            session.adoptPreSessionDraft(text = "", attachments = existing)

            val discarded = mutableListOf<Int>()
            val loaded = mutableListOf<Int>()
            val uploads = (1..5).map { i ->
                SharedAttachmentUpload(
                    load = {
                        loaded += i
                        discarded += i
                        Triple("abc".toByteArray(), "text/plain", "shared-$i.txt")
                    },
                    discard = { discarded += i },
                )
            }

            session.attachShared(uploads)

            assertEquals(listOf(1, 2), loaded)
            assertEquals(setOf(1, 2, 3, 4, 5), discarded.toSet())
            assertEquals(MAX_ATTACHMENTS_PER_MESSAGE, session.state.value.attachments.size)
        } finally {
            host.stop()
        }
    }
}
