package sh.kettu.android.ui.common

import sh.kettu.kit.model.WebPicture

/**
 * The blocks with the pictures on the web that have a line to themselves as blocks of their own, each
 * where the reply has it; a table's come under it. Among words, in a heading and in an alert they stay
 * links, so a badge does not push a sentence apart.
 */
internal fun withWebPictures(blocks: List<MdBlock>): List<MdBlock> = blocks.flatMap { block ->
    when (block) {
        is MdBlock.Paragraph -> cutAtPictures(block.text)?.map { part ->
            part.pictures?.let { MdBlock.WebPictures(it) } ?: MdBlock.Paragraph(part.text)
        }
        is MdBlock.Quote -> if (block.alertKind != null) {
            null
        } else {
            cutAtPictures(block.lines.joinToString("\n"))?.map { part ->
                part.pictures?.let { MdBlock.WebPictures(it, quoted = true) }
                    ?: MdBlock.Quote(part.text.split('\n'))
            }
        }
        is MdBlock.BulletList -> cutList(block)
        is MdBlock.Table -> (block.headers + block.rows.flatten()).flatMap { picturesOfLine(it).orEmpty() }
            .takeIf { it.isNotEmpty() }
            ?.let { listOf(block, MdBlock.WebPictures(it)) }
        else -> null
    } ?: listOf(block)
}

/** The pictures on the web that a reply draws, in its order. */
internal fun webPicturesOf(markdown: String): List<WebPicture> {
    if ("![" !in markdown) return emptyList()
    return withWebPictures(parseMarkdownBlocks(markdown))
        .flatMap { (it as? MdBlock.WebPictures)?.pictures.orEmpty() }
}

private fun cutList(list: MdBlock.BulletList): List<MdBlock>? {
    val out = ArrayList<MdBlock>()
    var items = ArrayList<MdListItem>()
    fun endItems() {
        if (items.isNotEmpty()) out.add(list.copy(items = items.map { it.text }, entries = items))
        items = ArrayList()
    }
    for (entry in list.entries) {
        val pictures = picturesOfLine(entry.text)
        if (pictures == null) {
            items.add(entry)
            continue
        }
        // The item says what its picture is beside its marker, so the picture's own line leaves it out.
        val first = pictures.first()
        items.add(entry.copy(text = first.alt.ifEmpty { first.host }))
        endItems()
        out.add(
            MdBlock.WebPictures(
                pictures = listOf(first.copy(alt = "")) + pictures.drop(1),
                indentDp = entry.depth * 16 + if (entry.ordered) 24 else 16,
            ),
        )
    }
    if (out.isEmpty()) return null
    endItems()
    return out
}

private class TextPart(val text: String, val pictures: List<WebPicture>?)

/** A passage cut at the lines that hold only pictures; null when it has none to draw. */
private fun cutAtPictures(text: String): List<TextPart>? {
    if ("![" !in text) return null
    val out = ArrayList<TextPart>()
    val words = ArrayList<String>()
    fun endWords() {
        if (words.any { it.isNotBlank() }) out.add(TextPart(words.joinToString("\n"), null))
        words.clear()
    }
    var at = 0
    var codeEnd = 0
    while (at <= text.length) {
        val end = text.indexOf('\n', at).let { if (it < 0) text.length else it }
        val line = text.substring(at, end)
        // A line within a code span that began above shows as it is written.
        val pictures = if (at < codeEnd) null else picturesOfLine(line)
        if (pictures == null) {
            words.add(line)
            codeEnd = maxOf(codeEnd, codeEndAfter(text, maxOf(at, codeEnd), end))
        } else {
            endWords()
            val above = out.lastOrNull()?.pictures
            if (above != null) out.removeAt(out.lastIndex)
            out.add(TextPart("", above.orEmpty() + pictures))
        }
        at = end + 1
    }
    if (out.none { it.pictures != null }) return null
    endWords()
    return out
}

/** Where the last code span that begins between [start] and [end] ends; 0 without one. */
private fun codeEndAfter(text: String, start: Int, end: Int): Int {
    var at = start
    var last = 0
    while (at < end) {
        if (text[at] != '`') {
            at++
            continue
        }
        val span = matchCodeSpan(text, at)
        if (span != null) {
            last = span.endExclusive
            at = last
        } else {
            while (at < end && text[at] == '`') at++
        }
    }
    return last
}

/** The pictures of a line that holds nothing else; null for any other. */
private fun picturesOfLine(line: String): List<WebPicture>? {
    if ("![" !in line) return null
    val pictures = ArrayList<WebPicture>()
    var at = 0
    while (at < line.length) {
        val lineBreak = matchInlineHtmlBreakEnd(line, at)
        when {
            line[at].isWhitespace() -> at++
            lineBreak > at -> at = lineBreak
            // A backslash at the end breaks the line.
            line[at] == '\\' && at == line.lastIndex -> at++
            else -> {
                val match = matchMarkdownPicture(line, at) ?: return null
                pictures.add(WebPicture.at(match.url, match.alt) ?: return null)
                at = match.endExclusive
            }
        }
    }
    return pictures.takeIf { it.isNotEmpty() }
}
