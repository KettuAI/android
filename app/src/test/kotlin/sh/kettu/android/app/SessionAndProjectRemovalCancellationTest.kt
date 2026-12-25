package sh.kettu.android.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.ui.projects.ProjectRpcActions
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.remote.KnownHost

/**
 * Ensures composition cancellation (such as closing a confirmation dialog or context menu right
 * before an RPC settles) propagates [CancellationException] instead of surfacing
 * `"rememberCoroutineScope left the composition"` as an action error.
 */
class SessionAndProjectRemovalCancellationTest {

    private val hosts = mutableListOf<HostModel>()

    @AfterEach
    fun tearDown() {
        hosts.forEach { it.stop() }
        hosts.clear()
    }

    private fun newHost(channel: FixtureChannel): HostModel = HostModel(
        knownHost = KnownHost(name = "Test Mac", publicKey = ByteArray(32) { 7 }),
        channel = channel,
        deviceCache = null,
        dispatcher = Dispatchers.Unconfined,
    ).also { hosts += it }

    @Test
    fun `cancelling caller scope during removeProject propagates CancellationException without actionError`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val channel = FixtureChannel().handle("projects.remove") {
            started.complete(Unit)
            gate.await()
            buildJsonObject {}
        }
        val host = newHost(channel)

        val callerScope = CoroutineScope(Job() + Dispatchers.Unconfined)
        var failureReported: Throwable? = null
        val job = callerScope.async {
            host.removeProject("/work/demo")
                .onFailure { err ->
                    failureReported = err
                    host.reportActionError(err.message)
                }
        }
        started.await()
        callerScope.cancel(CancellationException("rememberCoroutineScope left the composition"))
        job.join()

        assertTrue(job.isCancelled, "removeProject must propagate caller cancellation")
        assertNull(failureReported, "onFailure must not receive CancellationException")
        assertNull(host.state.value.actionError, "actionError must stay null on composition cancellation")
    }

    @Test
    fun `cancelling caller scope during deleteBotChat propagates CancellationException`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val channel = FixtureChannel().handle("bots.deleteChat") {
            started.complete(Unit)
            gate.await()
            buildJsonObject {}
        }
        val host = newHost(channel)

        val callerScope = CoroutineScope(Job() + Dispatchers.Unconfined)
        var failureReported: Throwable? = null
        val job = callerScope.async {
            host.deleteBotChat("bot-1", "chat-1")
                .onFailure { err ->
                    failureReported = err
                    host.reportActionError(err.message)
                }
        }
        started.await()
        callerScope.cancel(CancellationException("rememberCoroutineScope left the composition"))
        job.join()

        assertTrue(job.isCancelled, "deleteBotChat must propagate caller cancellation")
        assertNull(failureReported, "onFailure must not receive CancellationException")
        assertNull(host.state.value.actionError)
    }

    @Test
    fun `cancelling caller scope during ProjectRpcActions archiveProject propagates CancellationException`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val channel = FixtureChannel().handle("projects.archive") {
            started.complete(Unit)
            gate.await()
            buildJsonObject {}
        }
        val host = newHost(channel)

        val callerScope = CoroutineScope(Job() + Dispatchers.Unconfined)
        var failureReported: Throwable? = null
        val job = callerScope.async {
            ProjectRpcActions.archiveProject(host, "/work/demo")
                .onFailure { err ->
                    failureReported = err
                    host.reportActionError(err.message)
                }
        }
        started.await()
        callerScope.cancel(CancellationException("rememberCoroutineScope left the composition"))
        job.join()

        assertTrue(job.isCancelled, "archiveProject must propagate caller cancellation")
        assertNull(failureReported, "onFailure must not receive CancellationException")
        assertNull(host.state.value.actionError)
    }

    @Test
    fun `removeProjectAsync completes on HostModel scope after dialog dismiss without actionError`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val removed = CompletableDeferred<Unit>()
        val channel = FixtureChannel()
            .handle("projects.remove") {
                gate.await()
                buildJsonObject {}
            }
            .handle("sessions.list") { buildJsonObject {} }
            .handle("projects.list") { buildJsonObject {} }
        val host = newHost(channel)

        host.removeProjectAsync("/work/demo", onRemoved = { removed.complete(Unit) })
        gate.complete(Unit)
        removed.await()

        assertEquals(1, channel.recorded.count { it.method == "projects.remove" })
        assertNull(host.state.value.actionError)
    }
}
