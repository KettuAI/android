package sh.kettu.kit.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.core.str
import java.util.concurrent.atomic.AtomicInteger

// Independent client Data Lane (`Noise_IK` + `hello.role = "data"` + `StreamMux`) with strict
// relay policy enforcement (`NO_OFFICIAL` for Remote Desktop), automatic direct LAN/VPN &
// self-hosted relay dialing, WebRTC P2P (`kettu-data`) fallback, keepalive, and 60s idle close.

/**
 * Thread-safe Noise-encrypted transport adapter for [StreamMux].
 * Seals and writes frames atomically under a lock so Noise send nonces stay strictly ordered
 * across concurrent streams while the receive loop decrypts independently using its own [NoiseChannel].
 */
class NoiseStreamMuxTransport(
    private val transport: Transport,
    private val sendChannel: NoiseChannel,
) : StreamMuxTransport {
    private val sendLock = Any()
    private var closed: Boolean = false

    override fun sendJson(message: DataLaneControlMessage) {
        sendRawJson(message.toJson())
    }

    fun sendRawJson(value: JsonElement) {
        send(NoiseChannel.Message.Json(value))
    }

    override fun sendBytes(stream: UInt, data: ByteArray) {
        send(NoiseChannel.Message.Bytes(stream, data))
    }

    override fun bufferedBytes(): Int =
        (transport as? DataChannelTransport)?.bufferedBytes ?: 0

    override suspend fun drained(below: Int) {
        transport.drained(below)
    }

    internal fun markClosed() {
        synchronized(sendLock) { closed = true }
    }

    private fun send(message: NoiseChannel.Message) {
        synchronized(sendLock) {
            if (closed) throw TransportException(TransportException.Reason.CLOSED, "Data lane transport closed")
            val frames = sendChannel.seal(message)
            for (frame in frames) {
                transport.send(frame)
            }
        }
    }
}

/** Active client-side independent Data Lane (`role: "data"`). */
class ClientDataLane(
    private val transport: Transport,
    sendChannel: NoiseChannel,
    receiveChannel: NoiseChannel,
    val routeKind: DataLaneRouteKind,
    val welcomeVersion: Int,
    val welcomeFeatures: Set<String>,
    private val idleTimeoutMs: Long = DataLaneConstants.IDLE_TIMEOUT_MS,
    private val quietIntervalMs: Long = 10_000L,
    private val answerTimeoutMs: Long = 5_000L,
    private val nowMonotonicMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val onEnded: (() -> Unit)? = null,
) {
    /** Stage reported while dialing a new Data Lane. */
    enum class DialStage {
        DIALING_DIRECT,
        PUNCHING_P2P,
    }

    private val lock = Any()
    private val muxTransport = NoiseStreamMuxTransport(transport = transport, sendChannel = sendChannel)
    private var _closed: Boolean = false
    private var _closingReason: ClosingReason? = null
    private var heardAtMs: Long = nowMonotonicMs()
    private var pingedAtMs: Long? = null
    private var idleTimerJob: Job? = null
    private var keepaliveJob: Job? = null
    private var readJob: Job? = null

    val mux: StreamMux = StreamMux(
        role = StreamMuxRole.INITIATOR,
        transport = muxTransport,
        onActiveCountChange = { count -> handleActiveCountChange(count) },
    )

    init {
        val reader = dataLaneScope.launch {
            readLoop(receiveChannel)
        }
        synchronized(lock) { readJob = reader }

        if (welcomeVersion >= KEEPALIVE_VERSION) {
            startKeepalive()
        }
        armIdleTimerIfNeeded()
    }

    val isClosed: Boolean
        get() = synchronized(lock) { _closed }

    val activeStreams: Int
        get() = mux.activeCount

    val closingReason: ClosingReason?
        get() = synchronized(lock) { _closingReason }

    /** Opens a logical stream over this Data Lane. */
    suspend fun openStream(
        target: LaneTarget,
        initWindow: Int? = null,
        meta: JsonObject? = null,
        timeoutMs: Long = DataLaneConstants.DEFAULT_OPEN_TIMEOUT_MS,
    ): MuxStream {
        if (isClosed) {
            throw HostRpcException("unavailable", "Data lane is closed")
        }
        return mux.openStream(target = target, initWindow = initWindow, meta = meta, timeoutMs = timeoutMs)
    }

    /** Closes the Data Lane, cancelling all streams and tearing down the underlying transport. */
    fun close() {
        end()
    }

    // ==================== Read loop, Keepalive & Idle Cleanup ====================

    private suspend fun readLoop(receiveChannel: NoiseChannel) {
        while (!isClosed) {
            val frame = try {
                transport.receive()
            } catch (_: Throwable) {
                break
            }
            synchronized(lock) {
                heardAtMs = nowMonotonicMs()
                pingedAtMs = null
            }
            val message = try {
                receiveChannel.open(frame)
            } catch (_: Throwable) {
                break
            }
            when (message) {
                is NoiseChannel.Message.Bytes -> mux.handleBytes(message.stream, message.data)
                is NoiseChannel.Message.Json -> handleInboundJson(message.value)
                null -> continue
            }
        }
        end()
    }

    private fun handleInboundJson(value: JsonElement) {
        when (value.str("type")) {
            "ping" -> runCatching { muxTransport.sendRawJson(pongMessage()) }
            "pong" -> Unit
            "closing" -> {
                val reason = ClosingReason.fromRawValue(value.str("reason"))
                synchronized(lock) { _closingReason = reason }
                end()
            }
            else -> mux.handleJson(value)
        }
    }

    private fun startKeepalive() {
        val job = dataLaneScope.launch {
            while (true) {
                delay(1_000L)
                if (isClosed) return@launch
                val now = nowMonotonicMs()
                val action = synchronized(lock) {
                    if (_closed) return@synchronized 0
                    val pinged = pingedAtMs
                    when {
                        pinged != null && heardAtMs < pinged ->
                            if ((now - pinged) >= answerTimeoutMs) 2 else 0
                        (now - heardAtMs) >= quietIntervalMs -> {
                            pingedAtMs = now
                            1
                        }
                        else -> 0
                    }
                }
                when (action) {
                    1 -> {
                        val ok = runCatching { muxTransport.sendRawJson(pingMessage()) }.isSuccess
                        if (!ok) {
                            end()
                            return@launch
                        }
                    }
                    2 -> {
                        end()
                        return@launch
                    }
                }
            }
        }
        val cancelNow = synchronized(lock) {
            if (_closed) true else {
                keepaliveJob = job
                false
            }
        }
        if (cancelNow) job.cancel()
    }

    private fun handleActiveCountChange(count: Int) {
        if (isClosed) return
        if (count > 0) {
            cancelIdleTimer()
        } else {
            armIdleTimerIfNeeded()
        }
    }

    private fun armIdleTimerIfNeeded() {
        val timer = dataLaneScope.launch {
            delay(idleTimeoutMs)
            if (!isClosed && mux.activeCount == 0) {
                end()
            }
        }
        val replaced = synchronized(lock) {
            if (_closed || idleTimerJob != null || mux.activeCount != 0) {
                timer
            } else {
                idleTimerJob = timer
                null
            }
        }
        replaced?.cancel()
    }

    private fun cancelIdleTimer() {
        val timer = synchronized(lock) {
            val t = idleTimerJob
            idleTimerJob = null
            t
        }
        timer?.cancel()
    }

    private fun end() {
        val teardown = synchronized(lock) {
            if (_closed) return@synchronized null
            _closed = true
            val info = Teardown(_closingReason, idleTimerJob, keepaliveJob, readJob)
            idleTimerJob = null
            keepaliveJob = null
            readJob = null
            info
        } ?: return

        teardown.idle?.cancel()
        teardown.keepalive?.cancel()
        teardown.read?.cancel()
        muxTransport.markClosed()
        val code = if (teardown.reason == ClosingReason.REMOVED || teardown.reason == ClosingReason.OTHER_ACCOUNT) {
            "forbidden"
        } else {
            "unavailable"
        }
        val msg = teardown.reason?.let { "Data lane closed by host (${it.rawValue})" } ?: "Data lane closed"
        mux.close(HostRpcException(code, msg))
        runCatching { transport.close() }
        runCatching { onEnded?.invoke() }
    }

    private data class Teardown(
        val reason: ClosingReason?,
        val idle: Job?,
        val keepalive: Job?,
        val read: Job?,
    )

    companion object {
        /**
         * Runs a `Noise_IK` handshake + `hello { role: "data" }` + `welcome` over an already-connected [transport].
         */
        suspend fun handshake(
            transport: Transport,
            hostKey: ByteArray,
            deviceKey: NoiseKeyPair,
            client: ClientInfo,
            routeKind: DataLaneRouteKind,
            p2pFeature: Boolean = true,
            welcomeTimeoutMs: Long = DataLaneConstants.WELCOME_TIMEOUT_MS,
            idleTimeoutMs: Long = DataLaneConstants.IDLE_TIMEOUT_MS,
            onEnded: (() -> Unit)? = null,
        ): ClientDataLane {
            val deadline = dataLaneScope.launch {
                delay(welcomeTimeoutMs)
                runCatching { transport.close() }
            }
            try {
                val handshake = NoiseHandshake(
                    pattern = NoisePattern.IK,
                    role = NoiseHandshake.Role.Initiator(hostKey),
                    staticKey = deviceKey,
                )
                transport.send(handshake.writeMessage())
                val reply = transport.receive()
                handshake.readMessage(reply)
                val ciphers = handshake.split()

                // Independent NoiseChannel wrappers sharing separate send/receive cipher states.
                val sendChannel = NoiseChannel(ciphers)
                val receiveChannel = NoiseChannel(ciphers)
                val hello = helloMessage(
                    client = client,
                    role = HelloRole.DATA,
                    p2p = p2pFeature,
                )
                for (frame in sendChannel.seal(NoiseChannel.Message.Json(hello))) {
                    transport.send(frame)
                }

                while (true) {
                    currentCoroutineContext().ensureActive()
                    val msg = receiveChannel.open(transport.receive()) as? NoiseChannel.Message.Json ?: continue
                    val value = msg.value
                    val welcome = Welcome.fromJson(value)
                    if (welcome != null) {
                        if (DATA_LANE_FEATURE !in welcome.features) {
                            transport.close()
                            throw HostRpcException("unavailable", "Host does not support binary data lanes")
                        }
                        return ClientDataLane(
                            transport = transport,
                            sendChannel = sendChannel,
                            receiveChannel = receiveChannel,
                            routeKind = routeKind,
                            welcomeVersion = welcome.version,
                            welcomeFeatures = welcome.features,
                            idleTimeoutMs = idleTimeoutMs,
                            onEnded = onEnded,
                        )
                    }
                    when (value.str("type")) {
                        "closing" -> {
                            val reason = ClosingReason.fromRawValue(value.str("reason"))
                            transport.close()
                            val code = if (reason == ClosingReason.REMOVED || reason == ClosingReason.OTHER_ACCOUNT) {
                                "forbidden"
                            } else {
                                "host_offline"
                            }
                            val text = reason?.let { "Host closed data lane (${it.rawValue})" } ?: "Host closed data lane"
                            throw HostRpcException(code, text)
                        }
                        "ping" -> {
                            for (frame in sendChannel.seal(NoiseChannel.Message.Json(pongMessage()))) {
                                transport.send(frame)
                            }
                        }
                        "pong" -> continue
                        else -> {
                            transport.close()
                            throw HostRpcException("unavailable", "Unexpected message before data lane welcome")
                        }
                    }
                }
            } catch (e: Throwable) {
                runCatching { transport.close() }
                throw e
            } finally {
                deadline.cancel()
            }
        }

        /**
         * Dials an independent `role: "data"` lane to the host of [via], strictly enforcing [policy].
         * Under [DataLaneRelayPolicy.NO_OFFICIAL] (Remote Desktop), official relays (primary and regional)
         * are NEVER dialed; only direct LAN/VPN addresses, an owner-hosted self-hosted relay
         * (`sendsToken == false`), or WebRTC P2P (`kettu-data`) are allowed.
         */
        suspend fun dial(
            via: RemoteChannel,
            policy: DataLaneRelayPolicy = DataLaneRelayPolicy.NO_OFFICIAL,
            bypassP2pBackoff: Boolean = false,
            timeoutMs: Long = 10_000L,
            onStage: ((DialStage) -> Unit)? = null,
            onEnded: (() -> Unit)? = null,
        ): ClientDataLane {
            val ctx = via.dataLaneContext()
            val key = ctx.deviceKey()
            val hostKey = ctx.host.publicKey

            val mainOrigin = ctx.relay?.main ?: Relay.MAIN
            val hasOfficialHostRelay = ctx.isOnOfficialRelay ||
                (ctx.host.relay?.urls?.any { Relay.isTrusted(it, mainOrigin) } == true)

            val ownRelayEndpoint = ctx.ownRelay?.takeIf { !it.sendsToken }
            val ownRelayHostId = ctx.host.relay?.id
            val canTryOwnRelay = ownRelayEndpoint != null && ownRelayHostId != null && ctx.relay != null

            // Under NO_OFFICIAL, NEVER dial any official relay (primary or regional).
            if (policy == DataLaneRelayPolicy.NO_OFFICIAL && ctx.addresses.isEmpty() && !canTryOwnRelay) {
                return dialP2p(
                    via = via,
                    ctx = ctx,
                    hostKey = hostKey,
                    deviceKey = key,
                    bypassBackoff = bypassP2pBackoff,
                    onStage = onStage,
                    onEnded = onEnded,
                )
            }

            if (ctx.addresses.isNotEmpty() || canTryOwnRelay) {
                onStage?.invoke(DialStage.DIALING_DIRECT)
                // When Control Lane is on an official relay and P2P is ready without an own relay,
                // cap direct probing to 1.5 s so remote devices pivot quickly to WebRTC P2P.
                val directProbeTimeoutMs = if (
                    policy == DataLaneRelayPolicy.NO_OFFICIAL &&
                    !canTryOwnRelay &&
                    ctx.isOnOfficialRelay &&
                    ctx.supportsP2p
                ) {
                    minOf(timeoutMs, DataLaneConstants.OFFICIAL_RELAY_DIRECT_TIMEOUT_MS)
                } else {
                    timeoutMs
                }

                try {
                    val (transport, routeKind) = dialNonOfficialTransport(
                        addresses = ctx.addresses,
                        connect = ctx.connect,
                        ownRelay = if (canTryOwnRelay) ownRelayEndpoint else null,
                        hostRelayId = ownRelayHostId,
                        relayOpen = ctx.relay?.open,
                        timeoutMs = directProbeTimeoutMs,
                    )
                    // Defense-in-depth fail-closed policy assertion.
                    if (!routeKind.satisfies(policy)) {
                        transport.close()
                        throw officialRelayRestrictedError(p2pReason = P2pFailureReason.UNSUPPORTED)
                    }
                    return handshake(
                        transport = transport,
                        hostKey = hostKey,
                        deviceKey = key,
                        client = ctx.client,
                        routeKind = routeKind,
                        p2pFeature = ctx.hasLocalPeers,
                        onEnded = onEnded,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: HostRpcException) {
                    if (e.code == "unavailable" || e.code == "forbidden" || e.isOfficialRelayRestricted) {
                        throw e
                    }
                } catch (_: Throwable) {
                    // Direct / own-relay attempt did not reach host; continue to P2P if NO_OFFICIAL.
                }
            }

            if (policy == DataLaneRelayPolicy.NO_OFFICIAL) {
                if (ctx.supportsP2p || hasOfficialHostRelay || ctx.isOnOfficialRelay) {
                    return dialP2p(
                        via = via,
                        ctx = ctx,
                        hostKey = hostKey,
                        deviceKey = key,
                        bypassBackoff = bypassP2pBackoff,
                        onStage = onStage,
                        onEnded = onEnded,
                    )
                }
                throw HostRpcException("host_offline", "The host is unreachable.")
            }

            throw HostRpcException("host_offline", "The host is unreachable.")
        }

        /** Builds the canonical fail-closed official-relay restriction error with optional NAT diagnostics. */
        fun officialRelayRestrictedError(
            p2pReason: P2pFailureReason? = null,
            retryAfterMs: Int? = null,
        ): HostRpcException = HostRpcException(
            code = "restricted",
            message = "Remote Desktop is not available over official relays. Connect on the same network, via VPN, a self-hosted relay, or peer-to-peer.",
            key = HostRpcException.OFFICIAL_RELAY_RESTRICTED_KEY,
            officialRelayRestricted = true,
            p2pReason = p2pReason,
            retryAfterMs = retryAfterMs,
        )

        private suspend fun dialP2p(
            via: RemoteChannel,
            ctx: RemoteChannel.DataLaneContext,
            hostKey: ByteArray,
            deviceKey: NoiseKeyPair,
            bypassBackoff: Boolean,
            onStage: ((DialStage) -> Unit)?,
            onEnded: (() -> Unit)?,
        ): ClientDataLane {
            if (!ctx.isConnected) {
                throw officialRelayRestrictedError(p2pReason = P2pFailureReason.CLOSED)
            }
            if (!ctx.supportsP2p) {
                throw officialRelayRestrictedError(p2pReason = P2pFailureReason.UNSUPPORTED)
            }
            onStage?.invoke(DialStage.PUNCHING_P2P)

            val transport = try {
                via.openP2pDataTransport(bypassBackoff = bypassBackoff)
            } catch (e: CancellationException) {
                throw e
            } catch (e: P2pPunchException) {
                throw officialRelayRestrictedError(p2pReason = e.reason, retryAfterMs = e.retryAfterMs)
            } catch (_: Throwable) {
                throw officialRelayRestrictedError(p2pReason = P2pFailureReason.ICE_FAILED)
            }

            return try {
                handshake(
                    transport = transport,
                    hostKey = hostKey,
                    deviceKey = deviceKey,
                    client = ctx.client,
                    routeKind = DataLaneRouteKind.P2P,
                    p2pFeature = ctx.hasLocalPeers,
                    onEnded = onEnded,
                )
            } catch (e: CancellationException) {
                transport.close()
                throw e
            } catch (e: HostRpcException) {
                transport.close()
                if (e.code == "unavailable" || e.code == "forbidden" || e.isOfficialRelayRestricted) {
                    throw e
                }
                throw officialRelayRestrictedError(p2pReason = P2pFailureReason.CLOSED)
            } catch (_: Throwable) {
                transport.close()
                throw officialRelayRestrictedError(p2pReason = P2pFailureReason.ICE_FAILED)
            }
        }

        /**
         * Races direct LAN/VPN TCP addresses and (after a 300ms direct head-start) an owner-hosted
         * self-hosted relay (`sendsToken == false`). Never touches any official relay.
         */
        private suspend fun dialNonOfficialTransport(
            addresses: List<DirectAddress>,
            connect: suspend (DirectAddress) -> Transport,
            ownRelay: RelayEndpoint?,
            hostRelayId: String?,
            relayOpen: ((url: String, pin: String?) -> RelaySocket)?,
            timeoutMs: Long,
        ): Pair<Transport, DataLaneRouteKind> {
            val canOwn = ownRelay != null && !ownRelay.sendsToken && hostRelayId != null && relayOpen != null
            val directCount = addresses.size
            val total = directCount + if (canOwn) 1 else 0
            if (total <= 0) {
                throw TransportException(TransportException.Reason.CLOSED, "No non-official transport routes available")
            }

            val headStartMs = if (directCount > 0 && canOwn) DataLaneConstants.DIRECT_HEAD_START_MS else 0L
            val allDirectFailed = CompletableDeferred<Unit>()
            val remainingDirect = AtomicInteger(directCount)

            val results = Channel<Pair<Transport, DataLaneRouteKind>?>(Channel.UNLIMITED) { undelivered ->
                undelivered?.first?.close()
            }
            val raceJob = SupervisorJob(currentCoroutineContext()[Job])
            val raceScope = CoroutineScope(raceJob + Dispatchers.IO)

            for (address in addresses) {
                raceScope.launch {
                    val outcome: Pair<Transport, DataLaneRouteKind>? = try {
                        val tr = connect(address)
                        if (!raceJob.isActive) {
                            tr.close()
                            null
                        } else {
                            val kind = if (isPrivateDirectHost(address.host)) {
                                DataLaneRouteKind.LAN_DIRECT
                            } else {
                                DataLaneRouteKind.DIRECT
                            }
                            tr to kind
                        }
                    } catch (_: Throwable) {
                        if (remainingDirect.decrementAndGet() <= 0) {
                            allDirectFailed.complete(Unit)
                        }
                        null
                    }
                    if (!results.trySend(outcome).isSuccess) {
                        outcome?.first?.close()
                    }
                }
            }

            if (canOwn) {
                val own = ownRelay!!
                val hostId = hostRelayId!!
                val openFn = relayOpen!!
                raceScope.launch {
                    if (headStartMs > 0L) {
                        withTimeoutOrNull(headStartMs) { allDirectFailed.await() }
                    }
                    if (!raceJob.isActive) return@launch
                    val outcome: Pair<Transport, DataLaneRouteKind>? = try {
                        val res = RelayDial.dial(
                            relays = listOf(own),
                            id = hostId,
                            token = null,
                            timeoutMs = timeoutMs,
                            open = openFn,
                        )
                        if (res is RelayDialResult.Joined) {
                            val tr = RelayTransport(res.socket)
                            if (!raceJob.isActive) {
                                tr.close()
                                null
                            } else {
                                tr to DataLaneRouteKind.OWN_RELAY
                            }
                        } else {
                            null
                        }
                    } catch (_: Throwable) {
                        null
                    }
                    if (!results.trySend(outcome).isSuccess) {
                        outcome?.first?.close()
                    }
                }
            }

            var winner: Pair<Transport, DataLaneRouteKind>? = null
            var handedOff = false
            try {
                winner = withTimeoutOrNull(timeoutMs) {
                    var pending = total
                    while (pending > 0) {
                        val next = results.receive()
                        pending -= 1
                        if (next != null) return@withTimeoutOrNull next
                    }
                    null
                }
                val chosen = winner
                    ?: throw TransportException(TransportException.Reason.CLOSED, "Direct/own-relay Data Lane timed out")
                currentCoroutineContext().ensureActive()
                handedOff = true
                return chosen
            } finally {
                raceJob.cancel()
                results.close()
                while (true) {
                    val late = results.tryReceive().getOrNull() ?: break
                    late.first.close()
                }
                if (!handedOff) {
                    winner?.first?.close()
                }
            }
        }
    }
}

private val dataLaneScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
