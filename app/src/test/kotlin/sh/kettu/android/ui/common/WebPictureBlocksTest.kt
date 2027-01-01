package sh.kettu.android.ui.common

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class WebPictureBlocksTest {
    private val a = "https://a.example.com/1.png"
    private val b = "https://a.example.com/2.png"

    private fun said(markdown: String): List<String> = withWebPictures(parseMarkdownBlocks(markdown)).map { block ->
        when (block) {
            is MdBlock.Paragraph -> block.text
            is MdBlock.Quote -> "> " + block.lines.joinToString("\n")
            is MdBlock.BulletList -> block.entries.joinToString(" ") { "${it.ordinal}.${it.text}" }
            is MdBlock.WebPictures ->
                (if (block.quoted) "> " else "") + block.pictures.joinToString(", ", "[", "]") { "${it.alt}|${it.address}" }
            else -> block::class.simpleName.orEmpty()
        }
    }

    @Test
    fun `cuts a passage at the lines that hold only pictures`() {
        assertEquals(listOf("[|$a]"), said("![]($a)"))
        assertEquals(listOf("[one|$a, two|$b]"), said("![one]($a) ![two](<$b> \"A title\")"))
        assertEquals(
            listOf("First", "[one|$a, two|$b]", "last\nline"),
            said("First\n![one]($a)\\\n![two]($b)\nlast\nline"),
        )
        assertEquals(listOf("> Words", "> [one|$a]"), said("> Words\n> ![one]($a)"))
    }

    @Test
    fun `shows a list's and a table's pictures under them`() {
        assertEquals(
            listOf("1.Words 2.one", "[|$a]", "3.More"),
            said("1. Words\n2. ![one]($a)\n3. More"),
        )
        assertEquals(listOf("Table", "[one|$a]"), said("| Shot | Note |\n|---|---|\n| ![one]($a) | Words |"))
    }

    @Test
    fun `leaves a picture among words, in a heading, in code or off the web as it is`() {
        for (markdown in listOf(
            "Words ![one]($a) here",
            "[![one]($a)](https://example.com)",
            "![build](https://img.shields.io/b/p.png)",
            "![local](shots/p.png)",
            "`code\n![one]($a)\ncode`",
        )) {
            assertEquals(listOf(markdown), said(markdown))
        }
        assertEquals(listOf("Heading"), said("# ![one]($a)"))
        assertEquals(listOf("CodeBlock"), said("```\n![one]($a)\n```"))
    }

    @Test
    fun `names a picture among words as a link`() {
        fun links(text: String) = parseInlineMarkdown(text)
        assertEquals(
            listOf(InlineMdNode.Text("See "), InlineMdNode.Link("one", a), InlineMdNode.Text(" here")),
            links("See ![one]($a) here"),
        )
        assertEquals(listOf(InlineMdNode.Link("1.png", a)), links("![]($a)"))
        assertEquals(listOf(InlineMdNode.Link("one", "https://example.com")), links("[![one]($a)](https://example.com)"))
        assertEquals(listOf(InlineMdNode.Text("Stop![1]")), links("Stop![1]"))
    }
}
