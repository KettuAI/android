package sh.kettu.kit.remote

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import sh.kettu.kit.core.KettuJson
import sh.kettu.kit.core.arrOrNull
import sh.kettu.kit.core.str
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Base64

/** 标准 Base64 字节数组序列化器，与 iOS `JSONEncoder`/`JSONDecoder` 的 `Data` 编码格式兼容。 */
object Base64ByteArraySerializer : KSerializer<ByteArray> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("Base64ByteArray", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: ByteArray) {
        encoder.encodeString(Base64.getEncoder().encodeToString(value))
    }

    override fun deserialize(decoder: Decoder): ByteArray =
        Base64.getDecoder().decode(decoder.decodeString())
}

/**
 * Per-host relay route override controlling how this device chooses among the host's relays:
 * - [FOLLOW] (default): follow the host's advertised routing policy (or auto for legacy hosts);
 * - [AUTO]: pick the best reachable relay automatically by RTT + stability score;
 * - [PREFER_OFFICIAL]: prioritize paid Official Relay nodes (with failover to remaining tiers);
 * - [PREFER_COMMUNITY]: prioritize Community Sponsored Pool nodes (with failover);
 * - [PreferOwn]: prioritize a specific self-hosted relay origin (with failover);
 * - [OWN] / [OFFICIAL]: legacy aliases preserved cleanly for backward compatibility.
 */
@Serializable(with = HostRelayPreferenceSerializer::class)
sealed class HostRelayPreference {
    abstract val rawValue: String

    data object FOLLOW : HostRelayPreference() {
        override val rawValue: String = "follow"
    }

    data object AUTO : HostRelayPreference() {
        override val rawValue: String = "auto"
    }

    data object PREFER_OFFICIAL : HostRelayPreference() {
        override val rawValue: String = "prefer:official"
    }

    data object PREFER_COMMUNITY : HostRelayPreference() {
        override val rawValue: String = "prefer:community"
    }

    data class PreferOwn(val origin: String) : HostRelayPreference() {
        override val rawValue: String = "prefer:own:$origin"
    }

    /** Legacy preference preferring self-hosted relays over cloud relays. */
    data object OWN : HostRelayPreference() {
        override val rawValue: String = "own"
    }

    /** Legacy preference preferring cloud relays over self-hosted relays. */
    data object OFFICIAL : HostRelayPreference() {
        override val rawValue: String = "official"
    }

    /** True when this preference explicitly targets a preferred tier/origin rather than follow/auto. */
    val isPreferOverride: Boolean
        get() = this == PREFER_OFFICIAL ||
            this == PREFER_COMMUNITY ||
            this is PreferOwn ||
            this == OWN ||
            this == OFFICIAL

    companion object {
        fun fromRawValue(value: String?): HostRelayPreference {
            val trimmed = value?.trim() ?: return FOLLOW
            return when {
                trimmed == "follow" -> FOLLOW
                trimmed == "auto" -> AUTO
                trimmed == "prefer:official" -> PREFER_OFFICIAL
                trimmed == "prefer:community" -> PREFER_COMMUNITY
                trimmed == "own" -> OWN
                trimmed == "official" -> OFFICIAL
                trimmed.startsWith("prefer:own:") -> {
                    val origin = Relay.origin(trimmed.removePrefix("prefer:own:"))
                    if (origin != null) PreferOwn(origin) else FOLLOW
                }
                else -> FOLLOW
            }
        }
    }
}

object HostRelayPreferenceSerializer : KSerializer<HostRelayPreference> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("HostRelayPreference", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: HostRelayPreference) {
        encoder.encodeString(value.rawValue)
    }

    override fun deserialize(decoder: Decoder): HostRelayPreference =
        HostRelayPreference.fromRawValue(decoder.decodeString())
}

/**
 * Known Kettu host record storing identity, reachability addresses, relay routing,
 * push verification key, account scope, and per-host relay route preference.
 */
@Serializable
data class KnownHost(
    val name: String,
    /** Host X25519 static public key (32 bytes). */
    @Serializable(with = Base64ByteArraySerializer::class)
    val publicKey: ByteArray,
    /** Direct LAN/VPN addresses announced by the latest welcome. */
    val addresses: List<DirectAddress> = emptyList(),
    /** Host OS platform identifier (e.g. darwin, linux, win32). */
    val platform: String? = null,
    /** Host Kettu version string. */
    val version: String? = null,
    /** Name assigned by the host to this device. */
    val deviceName: String? = null,
    /** True when the host removed this device; stops automatic reconnects until re-paired. */
    val wasRemoved: Boolean = false,
    /** Host relay routing metadata; null for direct-only hosts. */
    val relay: HostRelay? = null,
    /** Most recent relay origin that successfully connected. */
    val lastRelay: String? = null,
    /** Host Ed25519 signing public key used to verify end-to-end push notices. */
    @Serializable(with = Base64ByteArraySerializer::class)
    val signingKey: ByteArray? = null,
    /** Associated Kettu account ID; null for local/own-relay hosts not bound to an account. */
    val accountId: String? = null,
    /** Per-host relay route override (`follow`, `auto`, `prefer:*`, or legacy `own`/`official`); defaults to `follow`. */
    val relayRoutePreference: HostRelayPreference = HostRelayPreference.FOLLOW,
    /** Optional device-local display name (alias) overriding [name] in UI and surviving reconnects/re-pairing. */
    val displayName: String? = null,
) {
    /** 主机唯一标识：公钥 SHA-256 前 16 字节小写十六进制（与主机端设备 ID 算法一致）。 */
    val id: String
        get() = deviceId(publicKey)

    /** Effective display name: user-chosen local [displayName] alias if non-blank, otherwise canonical [name]. */
    val effectiveName: String
        get() = normalizeHostDisplayName(displayName) ?: name

    /** 推送通知中标识该主机的 ID（Ed25519 签名公钥的 Relay hostId）。 */
    val signingId: String?
        get() = signingKey?.let { Relay.hostId(it) }

    /**
     * Merges device-local metadata from [existing] (custom [displayName], [relayRoutePreference],
     * push [signingKey], fallback [deviceName], and optionally self-hosted relay endpoints) so
     * re-pairing or signing in never wipes prior local configuration for the same host.
     */
    fun preservingLocalStateFrom(
        existing: KnownHost,
        preserveExistingOwnRelays: Boolean = false,
        mainOrigin: String = Relay.MAIN,
        isOfficialOrigin: (String) -> Boolean = { Relay.isTrusted(it, mainOrigin) },
    ): KnownHost {
        val mergedDisplayName = normalizeHostDisplayName(displayName)
            ?: normalizeHostDisplayName(existing.displayName)
        val mergedPreference = if (relayRoutePreference != HostRelayPreference.FOLLOW) {
            relayRoutePreference
        } else {
            existing.relayRoutePreference
        }
        val mergedRelay = if (preserveExistingOwnRelays) {
            mergeOwnRelays(
                incoming = relay,
                existing = existing.relay,
                mainOrigin = mainOrigin,
                isOfficialOrigin = isOfficialOrigin,
            )
        } else {
            relay
        }
        return copy(
            displayName = mergedDisplayName,
            deviceName = deviceName ?: existing.deviceName,
            relay = mergedRelay,
            signingKey = signingKey ?: existing.signingKey,
            relayRoutePreference = mergedPreference,
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is KnownHost) return false
        return name == other.name &&
            displayName == other.displayName &&
            publicKey.contentEquals(other.publicKey) &&
            addresses == other.addresses &&
            platform == other.platform &&
            version == other.version &&
            deviceName == other.deviceName &&
            wasRemoved == other.wasRemoved &&
            relay == other.relay &&
            lastRelay == other.lastRelay &&
            ((signingKey == null && other.signingKey == null) ||
                (signingKey != null && other.signingKey != null && signingKey.contentEquals(other.signingKey))) &&
            accountId == other.accountId &&
            relayRoutePreference == other.relayRoutePreference
    }

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + (displayName?.hashCode() ?: 0)
        result = 31 * result + publicKey.contentHashCode()
        result = 31 * result + addresses.hashCode()
        result = 31 * result + (platform?.hashCode() ?: 0)
        result = 31 * result + (version?.hashCode() ?: 0)
        result = 31 * result + (deviceName?.hashCode() ?: 0)
        result = 31 * result + wasRemoved.hashCode()
        result = 31 * result + (relay?.hashCode() ?: 0)
        result = 31 * result + (lastRelay?.hashCode() ?: 0)
        result = 31 * result + (signingKey?.contentHashCode() ?: 0)
        result = 31 * result + (accountId?.hashCode() ?: 0)
        result = 31 * result + relayRoutePreference.hashCode()
        return result
    }

    companion object {
        /** 派生密钥对应的主机/设备 ID（SHA-256 前 16 字节小写 hex）。 */
        fun deviceId(publicKey: ByteArray): String =
            HexCodec.encode(CryptoPrimitives.sha256(publicKey).copyOfRange(0, 16))

        /** Normalizes a device-local custom host alias (trimmed, control chars stripped, max 64 code points). */
        fun normalizeHostDisplayName(raw: String?): String? =
            raw?.let { normalizedDeviceName(it) }

        /**
         * Preserves self-hosted relay endpoints (including SPKI pins) from [existing] when
         * [incoming] is null or omits them (e.g., fallback relay construction on re-pair/reconnect).
         */
        internal fun mergeOwnRelays(
            incoming: HostRelay?,
            existing: HostRelay?,
            mainOrigin: String = Relay.MAIN,
            isOfficialOrigin: (String) -> Boolean = { Relay.isTrusted(it, mainOrigin) },
        ): HostRelay? {
            if (existing == null) return incoming
            val existingOwns = existing.ownEndpoints(mainOrigin, isOfficialOrigin)
            if (existingOwns.isEmpty()) return incoming
            if (incoming == null) return existing

            val incomingOwns = incoming.ownEndpoints(mainOrigin, isOfficialOrigin)
            val existingPinByUrl = existingOwns.associate { it.url to it.pin }
            val merged = LinkedHashMap<String, OwnRelayEndpoint>()
            for (ep in incomingOwns) {
                merged[ep.url] = if (ep.pin == null) ep.copy(pin = existingPinByUrl[ep.url]) else ep
            }
            for (ep in existingOwns) {
                merged.putIfAbsent(ep.url, ep)
            }
            val list = merged.values.toList()
            return incoming.copy(
                own = list.firstOrNull(),
                owns = list.takeIf { it.isNotEmpty() },
            )
        }
    }
}

/** 按当前账号折叠隔离后的主机分组视图。 */
data class AccountHostGroups(
    /** 当前登录账号可见的主机列表（含属于当前账号的主机及未绑定账号的本地/自建中继主机）。 */
    val current: List<KnownHost>,
    /** 其他账号下的主机（按账号 ID 折叠隔离，切换回对应账号前默认收起且不混入当前视图）。 */
    val otherAccounts: Map<String, List<KnownHost>>,
)

/**
 * 已知主机持久化仓库：线程安全、原子落盘、支持 [StateFlow] 观察以及按账号折叠隔离。
 *
 * No save writes over what can't be read. A bad record costs its own computer only and stays in the
 * file as it is, until that computer is paired again. A file that can't be read at all is copied
 * aside first, and the copy goes once the computers in it are paired again, or with [removeUnread].
 */
class KnownHostStore(val file: File) {
    @Serializable
    private data class StoredFile(
        val version: Int = 1,
        val hosts: List<JsonElement> = emptyList(),
    )

    /** What is stored and can't be read: single [records], and whether a whole [file] couldn't be. */
    data class Unread(val records: Int = 0, val file: Boolean = false) {
        val any: Boolean get() = records > 0 || file
    }

    private class Loaded(val hosts: List<KnownHost>, val badRecords: List<JsonElement>)

    /** The records that can't be read, written back as they were. */
    private var badRecords: List<JsonElement> = emptyList()

    /** The file is there and can't be read, and no copy of it could be made yet. */
    private var uncopied = false

    /** The file on the disk can't be read, copied or not. */
    private var unreadable = false
    private val _unread = MutableStateFlow(Unread())
    val unread: StateFlow<Unread> = _unread.asStateFlow()

    private val lock = Any()
    private val _hostsFlow: MutableStateFlow<List<KnownHost>>

    /** 当前全部已知主机列表（实时响应变更）。 */
    val hostsFlow: StateFlow<List<KnownHost>>
        get() = _hostsFlow.asStateFlow()

    /** 当前全部已知主机快照。 */
    val hosts: List<KnownHost>
        get() = synchronized(lock) { _hostsFlow.value }

    init {
        _hostsFlow = MutableStateFlow(load())
    }

    /** Reads the file again, for when it couldn't be read. */
    fun reload() {
        synchronized(lock) { _hostsFlow.value = load() }
    }

    /** Returns the stored [KnownHost] matching [id], or null if not found. */
    fun find(id: String): KnownHost? = synchronized(lock) {
        _hostsFlow.value.firstOrNull { it.id == id }
    }

    /** Updates the device-local [KnownHost.displayName] alias for [id], or clears it when null/blank. */
    fun setDisplayName(id: String, displayName: String?): KnownHost? {
        var updated: KnownHost? = null
        val normalized = KnownHost.normalizeHostDisplayName(displayName)
        update { list ->
            val index = list.indexOfFirst { it.id == id }
            if (index >= 0) {
                val next = list[index].copy(displayName = normalized)
                list[index] = next
                updated = next
            }
        }
        return updated
    }

    /** 新增或按公钥 ID 覆盖已有主机。 */
    fun save(host: KnownHost) {
        update { list ->
            val index = list.indexOfFirst { it.id == host.id }
            if (index >= 0) {
                list[index] = host
            } else {
                list.add(host)
            }
        }
    }

    /**
     * Saves a computer that has just been paired, in place of its record that couldn't be read.
     * [save] leaves that one: a connection saves before the pairing is through.
     */
    fun savePaired(host: KnownHost) {
        synchronized(lock) {
            save(host)
            val left = badRecords.filterNot { it.isRecordOf(host) }
            if (left.size != badRecords.size) {
                writeToDisk(_hostsFlow.value, left)
                badRecords = left
            }
            settleUnread(_hostsFlow.value)
        }
    }

    /** 按主机 ID 删除已知主机。 */
    fun remove(id: String) {
        update { list ->
            list.removeAll { it.id == id }
        }
    }

    /**
     * Removes what can't be read, for good: the bad records and the copies of a file that couldn't
     * be. The computers that can be read stay as they are. Throws when that couldn't be saved, with
     * what is left still [unread].
     */
    fun removeUnread() {
        synchronized(lock) {
            // It may read by now, and then its computers are not to go.
            if (unreadable) _hostsFlow.value = load()
            if (unreadable || badRecords.isNotEmpty()) {
                replaceFile(_hostsFlow.value, emptyList())
                badRecords = emptyList()
            }
            val left = copies().filterNot { it.delete() }
            _unread.value = Unread(file = left.isNotEmpty())
            if (left.isNotEmpty()) throw IOException("Could not delete a kept file")
        }
    }

    /** 移除某个账号下的全部主机（例如清除旧账号本地缓存时使用）。 */
    fun removeAccount(accountId: String) {
        update { list ->
            list.removeAll { it.accountId == accountId }
        }
    }

    /** 返回属于指定账号（或无账号绑定）的可见主机列表。 */
    fun hostsForAccount(accountId: String?): List<KnownHost> = hosts.filter { host ->
        host.accountId == null || (accountId != null && host.accountId == accountId)
    }

    /** 将全部主机按 `accountId` 分组（`null` 键表示本地/无账号绑定主机）。 */
    fun groupedByAccount(): Map<String?, List<KnownHost>> = hosts.groupBy { it.accountId }

    /**
     * 按当前登录账号生成折叠隔离分组：
     * - [AccountHostGroups.current]：当前账号主机 + 本地直连/自建中继主机（`accountId == null`）
     * - [AccountHostGroups.otherAccounts]：其他非当前账号的主机，按账号 ID 折叠隔离
     */
    fun accountGroups(currentAccountId: String?): AccountHostGroups {
        val current = ArrayList<KnownHost>()
        val others = LinkedHashMap<String, MutableList<KnownHost>>()
        for (host in hosts) {
            val owner = host.accountId
            if (owner == null || owner == currentAccountId) {
                current.add(host)
            } else {
                others.getOrPut(owner) { ArrayList() }.add(host)
            }
        }
        return AccountHostGroups(current = current, otherAccounts = others)
    }

    private fun update(change: (MutableList<KnownHost>) -> Unit) {
        synchronized(lock) {
            val next = _hostsFlow.value.toMutableList()
            change(next)
            if (next == _hostsFlow.value) return
            writeToDisk(next, badRecords)
            _hostsFlow.value = next.toList()
        }
    }

    private fun load(): List<KnownHost> {
        val loaded = if (file.exists()) read() else Loaded(emptyList(), emptyList())
        unreadable = loaded == null
        uncopied = unreadable && !copyAside()
        // Both a good and a bad record of one computer: it was paired again.
        badRecords = loaded?.badRecords.orEmpty().filterNot { bad -> loaded?.hosts.orEmpty().any { bad.isRecordOf(it) } }
        return loaded?.hosts.orEmpty().also(::settleUnread)
    }

    /**
     * Null when the file can't be read. Nothing of an error is logged: its message quotes the file,
     * which holds keys.
     */
    private fun read(): Loaded? = try {
        val stored = KettuJson.decodeFromString(StoredFile.serializer(), file.readText(Charsets.UTF_8))
        val hosts = ArrayList<KnownHost>()
        val bad = ArrayList<JsonElement>()
        for (record in stored.hosts) {
            val host = runCatching { KettuJson.decodeFromJsonElement(KnownHost.serializer(), record) }.getOrNull()
            if (host != null && host.publicKey.size == KEY_BYTES) hosts.add(host) else bad.add(record)
        }
        Loaded(hosts, bad)
    } catch (_: Exception) {
        null
    }

    /** Drops the copies whose computers are all among [hosts], and says what is left. */
    private fun settleUnread(hosts: List<KnownHost>) {
        val ids = hosts.mapTo(HashSet()) { it.id }
        val left = copies().filterNot { copy ->
            val named = runCatching { keysIn(copy.readText(Charsets.UTF_8)) }.getOrNull() ?: return@filterNot false
            val again = if (named.isEmpty()) ids.isNotEmpty() else ids.containsAll(named)
            again && copy.delete()
        }
        _unread.value = Unread(records = badRecords.size, file = uncopied || left.isNotEmpty())
    }

    /** The ids of the computers whose public key can still be found in [text]. */
    private fun keysIn(text: String): Set<String> =
        PUBLIC_KEY.findAll(text).mapNotNullTo(HashSet()) { found ->
            publicKeyOf(found.groupValues[1].replace("\\/", "/"))?.let(KnownHost::deviceId)
        }

    private fun copies(): List<File> =
        file.absoluteFile.parentFile?.listFiles { it -> it.name.startsWith("${file.name}$COPY_SUFFIX") }.orEmpty().sorted()

    /** Keeps the file as it is under another name, in the same folder and with the same access. */
    private fun copyAside(): Boolean {
        val copies = copies()
        val tmp = File(file.absoluteFile.parentFile, "${file.name}.tmp")
        return try {
            val bytes = file.readBytes()
            if (copies.any { it.readBytes().contentEquals(bytes) }) return true
            Files.copy(
                file.toPath(),
                tmp.toPath(),
                StandardCopyOption.COPY_ATTRIBUTES,
                StandardCopyOption.REPLACE_EXISTING,
            )
            Files.move(tmp.toPath(), nextCopy(copies).toPath())
            true
        } catch (_: Exception) {
            tmp.delete()
            false
        }
    }

    private fun nextCopy(copies: List<File>): File {
        val taken = copies.mapTo(HashSet()) { it.name }
        val number = generateSequence(1) { it + 1 }.first { "${file.name}$COPY_SUFFIX$it" !in taken }
        return File(file.absoluteFile.parentFile, "${file.name}$COPY_SUFFIX$number")
    }

    private fun writeToDisk(list: List<KnownHost>, bad: List<JsonElement>) {
        // A file that can't even be copied is moved aside; when that fails too, nothing is saved.
        if (uncopied) {
            if (!copyAside()) Files.move(file.toPath(), nextCopy(copies()).toPath())
            uncopied = false
        }
        replaceFile(list, bad)
    }

    private fun replaceFile(list: List<KnownHost>, bad: List<JsonElement>) {
        file.parentFile?.mkdirs()
        val records = list.map { KettuJson.encodeToJsonElement(KnownHost.serializer(), it) } + bad
        val encoded = KettuJson.encodeToString(StoredFile.serializer(), StoredFile(version = 1, hosts = records))
        val tmp = File(file.parentFile, "${file.name}.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(encoded.toByteArray(Charsets.UTF_8))
            // On the disk before it takes the old one's place, or a power cut leaves half a file.
            out.fd.sync()
        }
        try {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        unreadable = false
        uncopied = false
    }

    private companion object {
        const val COPY_SUFFIX = ".unread-"
        const val KEY_BYTES = 32
        val PUBLIC_KEY = Regex("\"publicKey\"\\s*:\\s*\"([A-Za-z0-9+/=\\\\]+)\"")

        fun publicKeyOf(text: String?): ByteArray? =
            text?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }?.takeIf { it.size == KEY_BYTES }

        /**
         * Whether a record that can't be read is [host]'s, by the surest thing still readable in it:
         * its public key, its signing key, its relay id, or else its name with one of its addresses.
         */
        fun JsonElement.isRecordOf(host: KnownHost): Boolean {
            val record = this as? JsonObject ?: return false
            publicKeyOf(record.str("publicKey"))?.let { return it.contentEquals(host.publicKey) }
            val signingKey = host.signingKey
            if (signingKey != null) {
                publicKeyOf(record.str("signingKey"))?.let { return it.contentEquals(signingKey) }
            }
            val relayIds = listOfNotNull(host.signingId, host.relay?.id)
            if (relayIds.isNotEmpty()) record["relay"].str("id")?.let { return it in relayIds }
            val addresses = record["addresses"].arrOrNull().orEmpty().mapNotNull { DirectAddress.fromJson(it)?.key }
            return record.str("name") == host.name && host.addresses.any { it.key in addresses }
        }
    }
}
