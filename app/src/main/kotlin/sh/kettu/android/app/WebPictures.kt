package sh.kettu.android.app

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.client.cancelRemoteImage
import sh.kettu.kit.client.remoteImage
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.model.RemoteImageAnswer
import sh.kettu.kit.model.RemoteImageFailure

/**
 * What is known of the pictures on the web that a session's replies show. The computer gets them and
 * keeps them with the session; the app asks the computer, never the site.
 */
@Stable
internal class WebPictures(
    private val client: HostClient,
    private val sessionId: String,
    private val scope: CoroutineScope,
) {
    sealed interface State {
        /** Not there. One that waits for the user does not load by itself. */
        data class Idle(val wait: Wait?) : State
        data object Loading : State

        /** The copy the computer keeps with the session; its size is null where its header does not tell. */
        data class Saved(val hash: String, val mimeType: String, val width: Int?, val height: Int?) : State
        data class Failed(val reason: RemoteImageFailure, val status: Int?) : State

        /** The computer runs a Kettu that cannot get pictures. */
        data object Unavailable : State
    }

    enum class Wait {
        /** The user stopped it, or its kept copy is gone. */
        USER,

        /** Its reply shows as many as load by themselves already. */
        MANY,
    }

    /** By address; one not looked for yet has none. */
    private val states = mutableStateMapOf<String, State>()

    /** The last question about each, so an answer that comes after a newer one is dropped. */
    private val asking = HashMap<String, Any>()

    operator fun get(address: String): State? = states[address]

    /** Looks for the kept copy, which asks no site. */
    fun find(address: String) {
        if (address !in asking) request(address, asks = false)
    }

    /** Gets a picture. */
    fun load(address: String) {
        when (states[address]) {
            State.Loading, is State.Saved -> Unit
            else -> request(address, asks = true)
        }
    }

    /** Leaves a picture to the user, as the reply already shows as many as load by themselves. */
    fun hold(address: String) {
        states[address] = State.Idle(Wait.MANY)
    }

    fun cancel(address: String) {
        asking.remove(address)
        states[address] = State.Idle(Wait.USER)
        scope.launch { runCatching { client.cancelRemoteImage(sessionId, address) } }
    }

    /** The kept copy could not be read, or is no picture this device can draw. */
    fun drop(address: String, broken: Boolean) {
        states[address] =
            if (broken) State.Failed(RemoteImageFailure.UNSUPPORTED, null) else State.Idle(Wait.USER)
    }

    private fun request(address: String, asks: Boolean) {
        val mine = Any()
        asking[address] = mine
        if (asks) states[address] = State.Loading
        scope.launch {
            val next = try {
                stateOf(client.remoteImage(sessionId, address, asking = asks), asks)
            } catch (error: CancellationException) {
                throw error
            } catch (error: HostRpcException) {
                when {
                    error.code == "unknown_method" -> State.Unavailable
                    // That says nothing of the picture, which is looked for again once the computer is back.
                    error.lostComputer -> null
                    asks -> State.Failed(RemoteImageFailure.UNREACHABLE, null)
                    else -> State.Idle(null)
                }
            } catch (_: Exception) {
                null
            }
            if (asking[address] !== mine) return@launch
            asking.remove(address)
            if (next == null) states.remove(address) else states[address] = next
        }
    }

    private fun stateOf(answer: RemoteImageAnswer, asked: Boolean): State = when (answer) {
        is RemoteImageAnswer.Saved -> State.Saved(answer.hash, answer.mimeType, answer.width, answer.height)
        is RemoteImageAnswer.Failed -> State.Failed(answer.reason, answer.status)
        RemoteImageAnswer.Unloaded -> State.Idle(if (asked) Wait.USER else null)
    }

    companion object {
        /** Whether pictures whose address is a risk load like any other, in the device's preferences. */
        const val SHOWS_RISKY_KEY = "showsRiskyPictures"
    }
}

/** The computer went out of reach before it answered. */
internal val HostRpcException.lostComputer: Boolean
    get() = code == "offline" || code == "host_restarted" || code == "timeout"
