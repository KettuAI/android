package sh.kettu.kit.model

/**
 * Text that looks like a credential, as the computers tell one. The address of a picture in a
 * reply that holds one is not asked for by itself.
 */
internal object SecretShapes {
    private class Shape(
        pattern: String,
        ignoreCase: Boolean = false,
        /** Real keys and tokens mix letters and digits; words joined by dashes do not. */
        val mixed: Boolean = false,
    ) {
        val regex = if (ignoreCase) Regex(pattern, RegexOption.IGNORE_CASE) else Regex(pattern)
    }

    /**
     * Word edges of ASCII words: Android's `\b` takes the letters of every script for a word's, so a
     * key right behind a Chinese character would have none.
     */
    private const val START = "(?<![A-Za-z0-9_])"
    private const val END = "(?![A-Za-z0-9_])"

    private val shapes = listOf(
        Shape("-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----"),
        Shape("${START}sk-[A-Za-z0-9_-]{20,}", mixed = true),
        Shape("$START(?:gh[opsur]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{30,})"),
        Shape("${START}xox[abpr]-[A-Za-z0-9-]{10,}"),
        Shape("$START(?:AKIA|ASIA)[0-9A-Z]{16}$END"),
        Shape("${START}AIza[0-9A-Za-z_-]{35}"),
        Shape("${START}glpat-[A-Za-z0-9_-]{20,}"),
        // The header's bound keeps a long run of `eyJ` without a dot from taking quadratic time.
        Shape("${START}eyJ[A-Za-z0-9_-]{8,1024}\\.eyJ[A-Za-z0-9_-]{8,}\\."),
        Shape("${START}Bearer\\s+([A-Za-z0-9._~+/-]{20,})", mixed = true),
        Shape(
            START + "[A-Za-z_]*(?:password|passwd|secret|token|api[_-]?key)[\"']?\\s*[:=]\\s*[\"'`]?" +
                "([A-Za-z0-9._~+/-]{12,})",
            ignoreCase = true,
            mixed = true,
        ),
    )

    /** Whether [text] seems to hold a key, a token or a password. */
    fun foundIn(text: String): Boolean = shapes.any { shape ->
        shape.regex.findAll(text).any { match ->
            val said = match.groupValues.last()
            !shape.mixed ||
                (said.any { it in '0'..'9' } && said.any { it in 'a'..'z' || it in 'A'..'Z' })
        }
    }
}
