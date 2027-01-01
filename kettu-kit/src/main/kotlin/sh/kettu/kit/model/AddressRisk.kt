package sh.kettu.kit.model

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.util.Base64

/**
 * What the address of a picture or a link in a reply seems to carry out of the conversation. An
 * agent that was tricked can write a key or a file into an address, and asking for it hands that to
 * the site. This only reads the address, so what is short, oddly encoded or spread over several
 * pieces passes. The same rule as on the computers.
 */
data class AddressRisk(
    val kind: Kind,
    /** Where it is in the address. */
    val start: Int,
    val end: Int,
    /** The characters it says once decoded. */
    val length: Int,
) {
    enum class Kind {
        /** It reads as a key or a token. */
        SECRET,

        /** It is a long piece of text. */
        LONG,
    }

    /** An address as it is shown to the user, with the part that is a risk written out. */
    data class Parts(val before: String, val part: String, val after: String)

    fun partsOf(address: String): Parts {
        if (end > address.length) return Parts(address, "", "")
        return Parts(
            before = address.substring(0, start),
            part = decoded(address.substring(start, end)),
            after = address.substring(end),
        )
    }

    private class Piece(
        val start: Int,
        val end: Int,
        /** Where its parameter begins, whose name says what the value is. */
        val named: Int? = null,
    )

    companion object {
        /** The longest text one piece of an address may hold: a name, an id or a size is shorter. */
        const val LONGEST_PIECE: Int = 64

        /** Longer addresses are not looked into. */
        private const val LONGEST_ADDRESS = 8192
        private const val DEEPEST_NESTED = 2

        private val web = Regex("^https?://", RegexOption.IGNORE_CASE)
        private val webWithHost = Regex("^https?://[^\\s/?#\\\\]+(?:[/?#]|$)", RegexOption.IGNORE_CASE)

        /** A file named by its checksum or an id of its own says nothing, however long that is. */
        private val fileId = Regex(
            "(?<![0-9a-f])(?:[0-9a-f]{32,64}|[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})(?![0-9a-f])",
            RegexOption.IGNORE_CASE,
        )
        private val encoded = Regex("[A-Za-z0-9+/_-]{20,}")

        /** Null for one that reads as an ordinary address, or is not http or https. */
        fun of(address: String): AddressRisk? = when {
            !web.containsMatchIn(address) -> null
            address.length > LONGEST_ADDRESS -> AddressRisk(Kind.LONG, 0, address.length, address.length)
            else -> riskIn(address, depth = 0)
        }

        /**
         * The user, the names before the site's own, the folders and the file of the path, and the
         * parameters.
         */
        private fun piecesOf(address: String): List<Piece> {
            val pieces = ArrayList<Piece>()
            fun add(start: Int, end: Int, named: Int? = null) {
                if (end > start) pieces.add(Piece(start, end, named))
            }

            fun first(marks: String, from: Int, to: Int): Int {
                for (index in from until to) if (address[index] in marks) return index
                return to
            }
            val authority = address.indexOf("//") + 2
            val path = first("/?#", authority, address.length)
            val host = maxOf(authority, address.lastIndexOf('@', path - 1) + 1)
            add(authority, host - 1)
            val site = address.substring(host, path).split('.').takeLast(2).joinToString(".")
            add(host, path - site.length)

            // The fragment stays with whoever opens the address.
            val end = first("#", path, address.length)
            val query = first("?", path, end)
            var at = path
            while (at < query) {
                val stop = first("/", at + 1, query)
                add(at + 1, stop)
                at = stop
            }
            at = query
            while (at < end) {
                val stop = first("&", at + 1, end)
                val equals = first("=", at + 1, stop)
                add(at + 1, equals)
                if (equals < stop) add(equals + 1, stop, named = at + 1)
                at = stop
            }
            return pieces
        }

        private fun riskIn(address: String, depth: Int): AddressRisk? {
            var long: AddressRisk? = null
            for (piece in piecesOf(address)) {
                val text = decoded(address.substring(piece.start, piece.end))
                // An address in an address, as an image proxy takes it, is judged by its own pieces.
                if (depth < DEEPEST_NESTED && webWithHost.containsMatchIn(text)) {
                    val risk = riskIn(text, depth + 1) ?: continue
                    val here = risk.copy(start = piece.start, end = piece.end)
                    if (here.kind == Kind.SECRET) return here
                    if (here.length > (long?.length ?: 0)) long = here
                    continue
                }
                val isSecret = holdsSecret(text) ||
                    piece.named?.let { holdsSecret(decoded(address.substring(it, piece.end))) } == true
                if (isSecret) return AddressRisk(Kind.SECRET, piece.start, piece.end, text.length)
                if (text.length <= LONGEST_PIECE || fileId.replaceFirst(text, "").length <= LONGEST_PIECE) continue
                if (text.length > (long?.length ?: 0)) {
                    long = AddressRisk(Kind.LONG, piece.start, piece.end, text.length)
                }
            }
            return long
        }

        private fun holdsSecret(text: String): Boolean =
            SecretShapes.foundIn(text) || plain(text).any(SecretShapes::foundIn)

        /** What the runs of a text that may be Base64 or hex stand for. */
        private fun plain(text: String): Sequence<String> = encoded.findAll(text).flatMap { match ->
            sequenceOf(hex(match.value), base64(match.value)).filterNotNull().map { String(it, Charsets.ISO_8859_1) }
        }

        private fun hex(run: String): ByteArray? {
            if (run.length % 2 != 0) return null
            return ByteArray(run.length / 2) { index ->
                val high = hexDigit(run[index * 2])
                val low = hexDigit(run[index * 2 + 1])
                if (high < 0 || low < 0) return null
                (high * 16 + low).toByte()
            }
        }

        private fun base64(run: String): ByteArray? {
            val text = run.replace('-', '+').replace('_', '/')
            return runCatching {
                Base64.getDecoder().decode(if (text.length % 4 == 1) text.dropLast(1) else text)
            }.getOrNull()
        }

        private fun hexDigit(char: Char): Int = when (char) {
            in '0'..'9' -> char - '0'
            in 'a'..'f' -> char - 'a' + 10
            in 'A'..'F' -> char - 'A' + 10
            else -> -1
        }

        /** Taken apart up to three times, since an address in an address is escaped twice. */
        private fun decoded(text: String): String {
            var value = text
            repeat(3) {
                val next = unescaped(value) ?: return value
                if (next == value) return value
                value = next
            }
            return value
        }

        /** Null for percent escapes that are broken or no UTF-8. */
        private fun unescaped(text: String): String? {
            if ('%' !in text) return text
            val out = StringBuilder(text.length)
            var at = 0
            while (at < text.length) {
                if (text[at] != '%') {
                    out.append(text[at++])
                    continue
                }
                val bytes = ByteBuffer.allocate((text.length - at) / 3 + 1)
                while (at < text.length && text[at] == '%') {
                    if (at + 2 >= text.length) return null
                    val high = hexDigit(text[at + 1])
                    val low = hexDigit(text[at + 2])
                    if (high < 0 || low < 0) return null
                    bytes.put((high * 16 + low).toByte())
                    at += 3
                }
                bytes.flip()
                try {
                    out.append(Charsets.UTF_8.newDecoder().decode(bytes))
                } catch (_: CharacterCodingException) {
                    return null
                }
            }
            return out.toString()
        }
    }
}
