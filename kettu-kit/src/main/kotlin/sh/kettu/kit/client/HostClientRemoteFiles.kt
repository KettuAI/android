package sh.kettu.kit.client

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.core.bytes
import sh.kettu.kit.core.double
import sh.kettu.kit.core.int
import sh.kettu.kit.core.long
import sh.kettu.kit.core.str
import sh.kettu.kit.model.DiscoveredLoopbackPort
import sh.kettu.kit.model.FileArchiveResult
import sh.kettu.kit.model.FileContent
import sh.kettu.kit.model.HostConfigSyncState
import sh.kettu.kit.model.HostFsListDirResult
import sh.kettu.kit.model.HostFsRootsResult
import sh.kettu.kit.model.HostFsWriteResult
import sh.kettu.kit.model.HostInboxStatus
import sh.kettu.kit.model.ModelJson
import sh.kettu.kit.model.RawFileRead
import sh.kettu.kit.model.UserForwardsStatus
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.coroutines.coroutineContext

// ============================================================================
// 远程原始文件下载 (`file.read` / `file.archive`)、主机文件浏览 (`fs.*`)、
// 端口转发与收件箱 (`forwards.*` / `inbox.status`) 及云同步 (`sync.*`) RPC
// ============================================================================

private const val DEFAULT_RAW_CHUNK_BYTES = 2 * 1024 * 1024

/** 分片读取任意远程文件原始字节（`file.read`）。 */
suspend fun HostClient.readRawFile(
    path: String,
    projectPath: String? = null,
    offset: Long = 0L,
    length: Int = DEFAULT_RAW_CHUNK_BYTES,
): RawFileRead {
    val result = channel.request(
        "file.read",
        buildJsonObject {
            put("path", path)
            if (projectPath != null) put("projectPath", projectPath)
            put("offset", offset)
            put("length", length)
        },
    ) as? JsonObject ?: throw HostRpcException("internal", "Invalid file.read response")
    val bytes = result.bytes("bytes") ?: ByteArray(0)
    return RawFileRead(
        name = result.str("name") ?: path.substringAfterLast('/').ifEmpty { "file" },
        size = result.long("size") ?: bytes.size.toLong(),
        mimeType = result.str("mimeType") ?: "application/octet-stream",
        offset = result.long("offset") ?: offset,
        length = result.int("length") ?: bytes.size,
        bytes = bytes,
        mtimeMs = result.double("mtimeMs"),
    )
}

/** 流式分片下载远程文件至本地目标目录并返回落盘文件、文件名与 MIME 类型。 */
suspend fun HostClient.downloadFileToDir(
    cacheRoot: File,
    path: String,
    projectPath: String? = null,
    chunkSize: Int = DEFAULT_RAW_CHUNK_BYTES,
    onProgress: ((received: Long, total: Long) -> Unit)? = null,
): Triple<File, String, String> {
    val first = readRawFile(path = path, projectPath = projectPath, offset = 0L, length = chunkSize)
    val safeName = first.name.replace('/', '_').replace('\\', '_').ifBlank { "file" }
    val outFile = withContext(Dispatchers.IO) {
        val dir = File(cacheRoot, "kettu-dl-${UUID.randomUUID()}").apply { mkdirs() }
        File(dir, safeName)
    }
    var received = first.bytes.size.toLong()
    withContext(Dispatchers.IO) {
        FileOutputStream(outFile).use { fos ->
            if (first.bytes.isNotEmpty()) fos.write(first.bytes)
            onProgress?.invoke(received, first.size)
            while (received < first.size) {
                coroutineContext.ensureActive()
                val next = readRawFile(
                    path = path,
                    projectPath = projectPath,
                    offset = received,
                    length = chunkSize,
                )
                if (next.bytes.isEmpty()) break
                fos.write(next.bytes)
                received += next.bytes.size.toLong()
                onProgress?.invoke(received, first.size)
            }
        }
    }
    return Triple(outFile, safeName, first.mimeType)
}

/** 打包并流式下载远程文件/目录为 ZIP（`file.archive`）。 */
suspend fun HostClient.archiveFiles(
    paths: List<String>,
    projectPath: String? = null,
    filename: String? = null,
): FileArchiveResult {
    val result = channel.request(
        "file.archive",
        buildJsonObject {
            put("paths", JsonArray(paths.map { JsonPrimitive(it) }))
            if (projectPath != null) put("projectPath", projectPath)
            if (filename != null) put("filename", filename)
        },
    ) as? JsonObject ?: throw HostRpcException("internal", "Invalid file.archive response")
    val bytes = result.bytes("bytes") ?: throw HostRpcException("internal", "Missing archive bytes")
    return FileArchiveResult(
        filename = result.str("filename") ?: filename ?: "archive.zip",
        bytes = bytes,
    )
}

// ----------------------------------------------------------------------------
// Host-wide filesystem browsing (`fs.*`)
// ----------------------------------------------------------------------------

suspend fun HostClient.fsRoots(): HostFsRootsResult = call("fs.roots")

suspend fun HostClient.fsListDir(
    path: String,
    includeHidden: Boolean = false,
): HostFsListDirResult = call(
    "fs.listDir",
    buildJsonObject {
        put("path", path)
        put("includeHidden", includeHidden)
    },
)

suspend fun HostClient.fsRead(path: String): FileContent =
    call("fs.read", buildJsonObject { put("path", path) })

suspend fun HostClient.fsWrite(
    path: String,
    text: String,
    expectedVersion: String? = null,
): HostFsWriteResult = call(
    "fs.write",
    buildJsonObject {
        put("path", path)
        put("text", text)
        if (expectedVersion != null) put("expectedVersion", expectedVersion)
    },
)

suspend fun HostClient.fsMkdir(path: String) {
    send("fs.mkdir", buildJsonObject { put("path", path) })
}

suspend fun HostClient.fsRename(from: String, to: String) {
    send("fs.rename", buildJsonObject {
        put("from", from)
        put("to", to)
    })
}

suspend fun HostClient.fsDelete(path: String, trash: Boolean = true) {
    send("fs.delete", buildJsonObject {
        put("path", path)
        put("trash", trash)
    })
}

// ----------------------------------------------------------------------------
// Remote port tunnels & file inbox (`forwards.*`, `inbox.status`)
// ----------------------------------------------------------------------------

suspend fun HostClient.forwardsStatus(): UserForwardsStatus = call("forwards.status")

suspend fun HostClient.forwardsDiscover(): List<DiscoveredLoopbackPort> {
    val result = channel.request("forwards.discover")
    val array = when (result) {
        is JsonArray -> result
        is JsonObject -> result["ports"] as? JsonArray
        else -> null
    } ?: return emptyList()
    return ModelJson.decodeFromJsonElement(array)
}

suspend fun HostClient.forwardsCloseAll() {
    send("forwards.closeAll")
}

suspend fun HostClient.inboxStatus(): HostInboxStatus = call("inbox.status")

// ----------------------------------------------------------------------------
// Remote E2EE Cloud Sync management (`sync.*`)
// ----------------------------------------------------------------------------

suspend fun HostClient.syncState(): HostConfigSyncState = call("sync.state")

suspend fun HostClient.syncSetEnabled(enabled: Boolean): HostConfigSyncState =
    call("sync.setEnabled", buildJsonObject { put("enabled", enabled) })

suspend fun HostClient.syncSetDomains(domains: List<String>): HostConfigSyncState =
    call("sync.setDomains", buildJsonObject { put("domains", JsonArray(domains.map { JsonPrimitive(it) })) })

suspend fun HostClient.syncSetBackend(backend: String): HostConfigSyncState =
    call("sync.setBackend", buildJsonObject { put("backend", backend) })

suspend fun HostClient.syncSetAutoTrustPairedKeyHandoff(enabled: Boolean): HostConfigSyncState =
    call("sync.setAutoTrustPairedKeyHandoff", buildJsonObject { put("enabled", enabled) })

suspend fun HostClient.syncSetRequireExecutableGate(enabled: Boolean): HostConfigSyncState =
    call("sync.setRequireExecutableGate", buildJsonObject { put("enabled", enabled) })

suspend fun HostClient.syncTrigger(): HostConfigSyncState = call("sync.trigger")

suspend fun HostClient.syncRequestKeyHandoff(peerDeviceId: String? = null) {
    send("sync.requestKeyHandoff", buildJsonObject {
        if (peerDeviceId != null) put("peerDeviceId", peerDeviceId)
    })
}
