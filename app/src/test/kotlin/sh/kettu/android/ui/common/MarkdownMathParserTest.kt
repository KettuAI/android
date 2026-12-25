package sh.kettu.android.ui.common

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MarkdownMathParserTest {

    private fun extractInlineMath(nodes: List<InlineMdNode>): List<String> {
        val out = ArrayList<String>()
        fun walk(list: List<InlineMdNode>) {
            for (node in list) {
                when (node) {
                    is InlineMdNode.Math -> out.add(node.latex)
                    is InlineMdNode.Bold -> walk(node.children)
                    is InlineMdNode.Italic -> walk(node.children)
                    is InlineMdNode.Strike -> walk(node.children)
                    else -> Unit
                }
            }
        }
        walk(nodes)
        return out
    }

    @Test
    fun `parses both issue 644 Markdown examples into exact inline LaTeX spans`() {
        val example1 = listOf(
            "- **答案**：**\$(n-1)!/2\$**",
            "- **两步去重口诀**：",
            "  - 固定起点：剩下 \$n-1\$ 个城市全排列，有 \$(n-1)!\$ 种；",
            "  - 无向图：顺时针（\$A\\to B\\to C\\to D\\to A\$）和逆时针（\$A\\to D\\to C\\to B\\to A\$）是同一条回路，除以 2 得 \$(n-1)!/2\$。",
            "- **区分**：问**回路数**写精确公式 \$(n-1)!/2\$；问**时间复杂度**才写 \$O(n!)\$。",
        ).joinToString("\n")

        val blocks1 = parseMarkdownBlocks(example1)
        assertEquals(1, blocks1.size)
        val list1 = blocks1.single() as MdBlock.BulletList
        assertEquals(5, list1.entries.size)
        assertEquals(0, list1.entries[0].depth)
        assertEquals(1, list1.entries[2].depth)
        assertEquals(1, list1.entries[3].depth)

        val allMath1 = list1.entries.flatMap { extractInlineMath(parseInlineMarkdown(it.text)) }
        assertEquals(
            listOf(
                "(n-1)!/2",
                "n-1",
                "(n-1)!",
                "A\\to B\\to C\\to D\\to A",
                "A\\to D\\to C\\to B\\to A",
                "(n-1)!/2",
                "(n-1)!/2",
                "O(n!)",
            ),
            allMath1,
        )

        val example2 = listOf(
            "1. \$T(n) = 4T(n/2) + n\$ 的时间复杂度是多少？",
            "2. \$T(n) = 2T(n/2) + n/3\$ 的时间复杂度是多少？",
        ).joinToString("\n")

        val blocks2 = parseMarkdownBlocks(example2)
        assertEquals(1, blocks2.size)
        val list2 = blocks2.single() as MdBlock.BulletList
        assertTrue(list2.ordered)
        val allMath2 = list2.entries.flatMap { extractInlineMath(parseInlineMarkdown(it.text)) }
        assertEquals(
            listOf(
                "T(n) = 4T(n/2) + n",
                "T(n) = 2T(n/2) + n/3",
            ),
            allMath2,
        )
    }

    @Test
    fun `streaming incremental parser matches full parse and keeps unclosed math as plain text`() {
        val full = listOf(
            "- **答案**：**\$(n-1)!/2\$**",
            "",
            "$$",
            "T(n) = 4T(n/2) + n \\implies T(n) = \\Theta(n^2)",
            "$$",
            "",
            "\\[",
            "\\frac{(n-1)!}{2}",
            "\\]",
            "",
            "1. \$T(n) = 2T(n/2) + n/3\$ 的时间复杂度是多少？",
        ).joinToString("\n")

        val parser = IncrementalMarkdownParser()
        var prefix = ""
        for (chunk in full.chunked(9)) {
            prefix += chunk
            val inc = parser.parse(prefix, streaming = true)
            val whole = parseMarkdownBlocks(prefix, streaming = true)
            assertEquals(whole, inc, "mismatch at streaming prefix length ${prefix.length}")
        }
        val finalBlocks = parser.parse(full, streaming = false)
        assertEquals(parseMarkdownBlocks(full, streaming = false), finalBlocks)
        assertEquals(2, finalBlocks.count { it is MdBlock.MathBlock })

        // Unclosed inline $ and display $$ while streaming must stay readable text, never drop content.
        val unclosedInline = parseInlineMarkdown("计算 \$T(n) = 4T(n/2")
        assertEquals(listOf(InlineMdNode.Text("计算 \$T(n) = 4T(n/2")), unclosedInline)

        val unclosedDisplay = parseMarkdownBlocks("$$\n\\sqrt{1 + \\frac{2}{", streaming = true)
        assertTrue(unclosedDisplay.none { it is MdBlock.MathBlock })
    }

    @Test
    fun `protects currency amounts, escaped dollars, and code spans while splitting syntax errors`() {
        val currency = parseInlineMarkdown("Cost is \$10 and \$20, range \$10-\$20, escaped \\\$x\\\$, code `\$O(m)\$`.")
        assertEquals(emptyList<String>(), extractInlineMath(currency))

        val (validPrefix, errorTail) = splitMathErrorSource("\\frac{1}{", errorStart = 8)
        assertEquals("\\frac{1}", validPrefix)
        assertEquals("{", errorTail)

        val (emptyPrefix, wholeTail) = splitMathErrorSource("\\unknowncmd{x}", errorStart = -1)
        assertEquals("", emptyPrefix)
        assertEquals("\\unknowncmd{x}", wholeTail)
    }
}
