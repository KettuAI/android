package sh.kettu.kit.model

import java.net.IDN

/**
 * A picture on the web that a reply shows. The computer gets it and keeps it with the session; this
 * device asks the computer, never the site, and only for one the user may see by itself
 * ([AddressRisk]).
 */
data class WebPicture(
    /** As it goes to the computer. */
    val address: String,
    /** What the reply calls it; empty when it does not say. */
    val alt: String,
) {
    /** The name of its host. */
    val host: String get() = partsOf(address)?.host.orEmpty()

    /** The file its address names, still escaped; empty when it names none. */
    val file: String get() = partsOf(address)?.path.orEmpty().substringAfterLast('/')

    private class Address(val scheme: String, val host: String, val port: String, val path: String)

    companion object {
        /**
         * The most pictures of one reply that load by themselves. Many of them can spell a text with
         * what is asked for, one character each, which no single address shows.
         */
        const val PER_REPLY: Int = 20

        private const val LONGEST_ADDRESS = 2048

        /** A host with a user or an address in brackets does not match, as neither is ever shown. */
        private val address = Regex("^(https?)://([^/?#\\\\@:\\[\\]]+)(?::(\\d*))?([^?#]*)", RegexOption.IGNORE_CASE)

        /**
         * Names that never lead to the public web: those of a home or an office network, and those
         * with a use of their own.
         */
        private val privateSuffixes = setOf(
            "localhost", "local", "internal", "localdomain", "lan", "home", "corp", "intranet", "private",
            "localnet", "test", "arpa", "onion", "invalid", "alt",
        )
        private val badgeHosts = setOf("img.shields.io", "badgen.net", "flat.badgen.net", "badge.fury.io")
        private val badgePath = Regex("/badges?(?:[/.]|$)", RegexOption.IGNORE_CASE)

        private fun partsOf(text: String): Address? {
            val match = address.find(text) ?: return null
            val (scheme, host, port, path) = match.destructured
            // After a port comes the path, never more of the host.
            if (path.isNotEmpty() && path[0] != '/') return null
            return Address(scheme.lowercase(), host.lowercase(), port, path)
        }

        /**
         * The picture at [destination], as a reply writes it; null for one to leave as a link, which
         * the computer would refuse, or which is a badge.
         */
        fun at(destination: String, alt: String): WebPicture? {
            val written = destination.trim().replace(" ", "%20")
            if (written.any { it < ' ' || it == '\u007f' }) return null
            val parts = partsOf(written) ?: return null
            val host = asciiHost(parts.host) ?: return null
            val address = written.replaceRange(parts.scheme.length + 3, parts.scheme.length + 3 + parts.host.length, host)
            return if (canShow(address) && !isBadge(address)) WebPicture(address, alt) else null
        }

        private fun asciiHost(host: String): String? =
            if (host.all { it.code < 128 }) host else runCatching { IDN.toASCII(host).lowercase() }.getOrNull()

        /**
         * Whether the computer may ask for an address: http or https at its own port, by the name of
         * a host on the public web, without a user. SVG is left out by its name, since it is refused.
         */
        fun canShow(address: String): Boolean {
            if (address.length > LONGEST_ADDRESS) return false
            val parts = partsOf(address) ?: return false
            val ownPort = if (parts.scheme == "https") "443" else "80"
            if (parts.port.isNotEmpty() && parts.port != ownPort) return false
            val path = parts.path.lowercase()
            return isPublicName(parts.host) && !path.endsWith(".svg") && !path.endsWith(".svgz")
        }

        private fun isPublicName(host: String): Boolean {
            val name = host.removeSuffix(".")
            val labels = name.split('.')
            val last = labels.last()
            // An IPv4 address ends in a number, also written in hex, and an IPv6 one has colons.
            if (labels.size < 2 || name.length > 253 || last in privateSuffixes) return false
            if (last.all { it in '0'..'9' } || last.startsWith("0x")) return false
            return labels.all { label ->
                label.length in 1..63 &&
                    label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_' }
            }
        }

        private fun isBadge(address: String): Boolean {
            val parts = partsOf(address) ?: return false
            return parts.host in badgeHosts || parts.host.startsWith("badges.") || badgePath.containsMatchIn(parts.path)
        }

        /**
         * The pictures of a reply that load by themselves as far as their number goes: the first
         * [PER_REPLY] of those whose address is no risk, each address once.
         */
        fun first(addresses: List<String>): Set<String> {
            val kept = LinkedHashSet<String>()
            for (address in addresses) {
                if (kept.size >= PER_REPLY) break
                if (address !in kept && AddressRisk.of(address) == null) kept.add(address)
            }
            return kept
        }
    }
}

/** Why a picture did not come. */
enum class RemoteImageFailure(val code: String) {
    /** The site answered with an error. */
    STATUS("status"),
    TIMEOUT("timeout"),
    TOO_LARGE("too_large"),

    /** What came is no picture Kettu shows. */
    UNSUPPORTED("unsupported"),
    UNREACHABLE("unreachable"),

    /** The address, or one it leads to, is not on the public web. */
    REFUSED("refused"),

    /** It came, but could not be written to the computer's disk. */
    STORAGE("storage"),
}

/** What the computer says of a picture. */
sealed interface RemoteImageAnswer {
    /** Kept with the session under [hash]; the size is null for a format whose header does not tell. */
    data class Saved(
        val hash: String,
        val mimeType: String,
        val width: Int?,
        val height: Int?,
    ) : RemoteImageAnswer

    /** No kept copy and nothing more was asked for, or the user stopped it. */
    data object Unloaded : RemoteImageAnswer

    data class Failed(val reason: RemoteImageFailure, val status: Int?) : RemoteImageAnswer
}
