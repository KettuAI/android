package sh.kettu.android.app

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.serialization.SerializationException
import sh.kettu.kit.core.HostRpcException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CancellationException

/**
 * What went wrong, as the page that asked says it. The failures this device meets on its own (the
 * computer not connected, the connection dropped, no answer in time, a request the computer's Kettu
 * is too old for, an answer it can't read) say what happened and what to do next in the interface's
 * language, naming [computer] where it is known; a computer's or an agent's own reason keeps its
 * words. Null for a request given up because what asked for it went away, which needs no word, and
 * for an error with no words of its own.
 */
internal fun Throwable.words(computer: String? = null): String? = when (this) {
    is TimeoutCancellationException -> timeout(computer)
    is CancellationException -> null
    is HostRpcException -> hostWords(this, computer)
    is SerializationException -> unreadable(computer)
    is SocketTimeoutException -> KettuStrings.t("No answer came in time. Check the connection, then try again.")
    is UnknownHostException, is ConnectException, is NoRouteToHostException ->
        KettuStrings.t("The server can't be reached. Check the connection, then try again.")
    else -> message?.takeIf { it.isNotBlank() }
}

/** The [words] for [error], or that something went wrong here when it has none. */
internal fun failureWords(error: Throwable, computer: String?): String =
    error.words(computer) ?: KettuStrings.t("Something went wrong on this phone. Try again.")

/** What went wrong on this computer, in its [Throwable.words]. */
internal fun HostModel.words(error: Throwable): String? = error.words(state.value.name.ifBlank { null })

private fun hostWords(error: HostRpcException, computer: String?): String? {
    // Some computers send the code again as the message.
    val wordless = error.message.isBlank() || error.message.equals(error.code, ignoreCase = true)
    return when {
        error.code == "offline" ->
            computer?.let { KettuStrings.tf("%@ isn't connected. Try again once it's back.", it) }
                ?: KettuStrings.t("The computer isn't connected. Try again once it's back.")
        error.code == "host_restarted" ->
            computer?.let { KettuStrings.tf("The connection to %@ dropped. Try again once it's back.", it) }
                ?: KettuStrings.t("The connection to the computer dropped. Try again once it's back.")
        error.code == "timeout" -> timeout(computer)
        error.code == "restricted" && error.isOfficialRelayRestricted && !error.keepsItsWords ->
            KettuStrings.t("Remote Desktop is not available over the Community Sponsored Pool or main relay. Connect on the same network, via VPN, peer-to-peer, Official Relay (Pro), or a self-hosted relay.")
        error.code == "unknown_method" || error.code == "method_not_found" ->
            computer?.let { KettuStrings.tf("%@ can't do this yet. Update Kettu on it, then try again.", it) }
                ?: KettuStrings.t("The computer can't do this yet. Update Kettu on it, then try again.")
        error.code == "busy" && wordless ->
            computer?.let { KettuStrings.tf("%@ is busy with this right now. Try again in a moment.", it) }
                ?: KettuStrings.t("The computer is busy with this right now. Try again in a moment.")
        error.code == "not_found" && wordless ->
            computer?.let { KettuStrings.tf("This is no longer on %@. It may have changed on another device.", it) }
                ?: KettuStrings.t("This is no longer on the computer. It may have changed on another device.")
        error.isUnreadableAnswer -> unreadable(computer)
        else -> error.message.takeIf { it.isNotBlank() }
    }
}

/**
 * A computer's refusal outside Remote Desktop has the code `restricted` too, such as a message that
 * can't be rewound, and says itself what is not allowed.
 */
private val HostRpcException.keepsItsWords: Boolean
    get() = !officialRelayRestricted && message.isNotBlank()

private fun timeout(computer: String?): String =
    computer?.let { KettuStrings.tf("%@ didn't answer in time. Try again in a moment.", it) }
        ?: KettuStrings.t("The computer didn't answer in time. Try again in a moment.")

private fun unreadable(computer: String?): String =
    computer?.let { KettuStrings.tf("%@ sent an answer this phone can't read. Updating Kettu on both may fix it.", it) }
        ?: KettuStrings.t("The computer sent an answer this phone can't read. Updating Kettu on both may fix it.")
