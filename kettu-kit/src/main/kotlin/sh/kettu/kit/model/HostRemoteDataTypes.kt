package sh.kettu.kit.model

import kotlinx.serialization.Serializable

// ============================================================================
// 远程原始文件下载、目录打包、全主机文件浏览、端口隧道、收件箱与 E2EE 云同步模型
// ============================================================================

@Serializable
data class RemoteInboxSettings(
    val dir: String? = null,
    val requireConfirm: Boolean = false,
)

@Serializable
data class ActiveUserForwardTunnel(
    val tunnelId: String,
    val peerId: String,
    val deviceName: String = "",
    val targetHost: String,
    val targetPort: Int,
    val openedAt: Double = 0.0,
    val bytesIn: Long = 0L,
    val bytesOut: Long = 0L,
)

@Serializable
data class DiscoveredLoopbackPort(
    val port: Int,
    val host: String = "127.0.0.1",
    val label: String? = null,
)

@Serializable
data class UserForwardsStatus(
    val allowUserForwards: Boolean = true,
    val allowLanForwards: Boolean = false,
    val active: List<ActiveUserForwardTunnel> = emptyList(),
)

@Serializable
data class InboxRecentItem(
    val name: String,
    val path: String,
    val size: Long = 0L,
    val fromDevice: String = "",
    val receivedAt: Double = 0.0,
)

@Serializable
data class HostInboxStatus(
    val dir: String = "",
    val requireConfirm: Boolean = false,
    val recent: List<InboxRecentItem> = emptyList(),
)

@Serializable
data class HostSyncBackendOption(
    val id: String,
    val label: String,
    val kind: String = "",
    val available: Boolean = true,
    val detail: String? = null,
)

@Serializable
data class HostSyncOnlinePeer(
    val deviceId: String,
    val name: String,
    val platform: String = "",
)

@Serializable
data class HostConfigSyncState(
    val status: String = "disabled",
    val enabled: Boolean = false,
    val hasKey: Boolean = false,
    val keyFingerprint: String? = null,
    val backend: String = "cloud",
    val domains: List<String> = emptyList(),
    val lastSyncedAt: Double? = null,
    val pendingChanges: Int = 0,
    val usedBytes: Long = 0L,
    val quotaBytes: Long? = null,
    val autoTrustPairedKeyHandoff: Boolean = true,
    val requireExecutableGate: Boolean = false,
    val error: String? = null,
    val backends: List<HostSyncBackendOption> = emptyList(),
    val onlinePeers: List<HostSyncOnlinePeer> = emptyList(),
)

/** `file.read` 分片结果。 */
data class RawFileRead(
    val name: String,
    val size: Long,
    val mimeType: String,
    val offset: Long,
    val length: Int,
    val bytes: ByteArray,
    val mtimeMs: Double? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RawFileRead) return false
        return name == other.name &&
            size == other.size &&
            mimeType == other.mimeType &&
            offset == other.offset &&
            length == other.length &&
            mtimeMs == other.mtimeMs &&
            bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + size.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + offset.hashCode()
        result = 31 * result + length
        result = 31 * result + bytes.contentHashCode()
        result = 31 * result + (mtimeMs?.hashCode() ?: 0)
        return result
    }
}

/** `file.archive` 流式 ZIP 结果。 */
data class FileArchiveResult(
    val filename: String,
    val bytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FileArchiveResult) return false
        return filename == other.filename && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int = 31 * filename.hashCode() + bytes.contentHashCode()
}

@Serializable
data class HostFsRoot(
    val id: String,
    val label: String,
    val path: String,
    val kind: String = "folder",
)

@Serializable
data class HostFsRootsResult(
    val roots: List<HostFsRoot> = emptyList(),
    val platform: String = "",
    val separator: String = "/",
)

@Serializable
data class HostFsEntry(
    val name: String,
    val path: String,
    val kind: String = "file",
    val size: Long = 0L,
    val mtimeMs: Double = 0.0,
    val hidden: Boolean = false,
) {
    val isDirectory: Boolean get() = kind == "dir"
}

@Serializable
data class HostFsListDirResult(
    val path: String,
    val parent: String? = null,
    val entries: List<HostFsEntry> = emptyList(),
    val truncated: Boolean = false,
)

@Serializable
data class HostFsWriteResult(
    val path: String,
    val size: Long = 0L,
    val version: String? = null,
)
