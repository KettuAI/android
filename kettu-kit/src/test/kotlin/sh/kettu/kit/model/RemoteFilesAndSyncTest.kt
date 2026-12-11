package sh.kettu.kit.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.KettuJson

class RemoteFilesAndSyncTest {

    @Test
    fun `MediaKind decodes document and FilePath detects document extensions`() {
        val media = ModelJson.decodeFromJsonElement<MediaFile>(
            KettuJson.parseToJsonElement(
                """{"name":"spec.pdf","kind":"document","mimeType":"application/pdf","size":1024}""",
            ),
        )
        assertEquals(MediaKind.DOCUMENT, media.kind)
        assertTrue(FilePath.isDocument("docs/spec.pdf"))
        assertTrue(FilePath.isDocument("report.docx"))
        assertFalse(FilePath.isDocument("main.kt"))
    }

    @Test
    fun `HostDetails decodes remoteDataControl and configSync flags`() {
        val details = ModelJson.decodeFromJsonElement<HostDetails>(
            KettuJson.parseToJsonElement(
                """{"name":"Dev Mac","version":"0.1.60","system":"darwin","remoteDataControl":true,"configSync":true}""",
            ),
        )
        assertEquals(true, details.remoteDataControl)
        assertEquals(true, details.configSync)
    }

    @Test
    fun `HostAdminEvent decodes sync, forwards and inbox events`() {
        val syncEvent = HostAdminEvent.fromJson(
            KettuJson.parseToJsonElement(
                """{"type":"sync.changed","state":{"status":"idle","enabled":true,"hasKey":true,"backend":"own-relay","domains":["settings","memory"],"usedBytes":2048,"quotaBytes":1073741824,"autoTrustPairedKeyHandoff":true,"requireExecutableGate":false}}""",
            ) as JsonObject,
        )
        assertTrue(syncEvent is HostAdminEvent.SyncChanged)
        val state = (syncEvent as HostAdminEvent.SyncChanged).state
        assertTrue(state.enabled)
        assertEquals("own-relay", state.backend)
        assertTrue(state.autoTrustPairedKeyHandoff)
        assertFalse(state.requireExecutableGate)

        val forwardsEvent = HostAdminEvent.fromJson(
            KettuJson.parseToJsonElement(
                """{"type":"forwards.changed","status":{"allowUserForwards":true,"allowLanForwards":false,"active":[]}}""",
            ) as JsonObject,
        )
        assertTrue(forwardsEvent is HostAdminEvent.ForwardsChanged)

        val inboxEvent = HostAdminEvent.fromJson(
            KettuJson.parseToJsonElement(
                """{"type":"inbox.changed","status":{"dir":"/tmp/inbox","requireConfirm":false,"recent":[]}}""",
            ) as JsonObject,
        )
        assertTrue(inboxEvent is HostAdminEvent.InboxChanged)
    }

    @Test
    fun `HostSettingsPatch builds allowUserForwards, allowLanForwards and inbox patches`() {
        val patch = HostSettingsPatch()
            .allowUserForwards(true)
            .allowLanForwards(false)
            .inboxRequireConfirm(true)
        val remote = patch.json["remote"] as JsonObject
        assertEquals("true", remote["allowUserForwards"].toString())
        assertEquals("false", remote["allowLanForwards"].toString())
        val inbox = remote["inbox"] as JsonObject
        assertEquals("true", inbox["requireConfirm"].toString())
    }
}
