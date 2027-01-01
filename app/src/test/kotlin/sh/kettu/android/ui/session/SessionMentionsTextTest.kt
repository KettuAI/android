package sh.kettu.android.ui.session

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.buildAnnotatedString
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.ui.common.ThreadRefLook
import sh.kettu.android.ui.common.appendThreadRef
import sh.kettu.kit.model.HOST_MENTION_PLURAL_HEADER
import sh.kettu.kit.model.HostMentionRef
import sh.kettu.kit.model.ThreadRefTarget
import sh.kettu.kit.model.splitHostMentionsPrompt

class SessionMentionsTextTest {

    @Test
    fun `appendTextWithHostChips renders computer mention chips with non-empty inline alternateText`() {
        val raw = buildString {
            appendLine("Deploy on [@Mac Studio] and check https://kettu.sh with [@Build Box].")
            appendLine()
            appendLine(HOST_MENTION_PLURAL_HEADER)
            appendLine("- [@Mac Studio] (`host`: `host-mac`, `name`: `Mac Studio`, `platform`: `darwin`, `status`: `online`)")
            append("- [@Build Box] (`host`: `host-linux`, `name`: `Build Box`, `platform`: `linux`, `status`: `online`)")
        }
        val parsed = splitHostMentionsPrompt(raw)!!

        val annotated = buildAnnotatedString {
            appendTextWithHostChips(
                text = parsed.text,
                hostsById = parsed.hostsById,
                inkColor = Color.Black,
                linkColor = Color.Blue,
                onLinkClick = {},
                iconDescription = "Computer",
            )
            markMatches("kettu.sh", Color.Yellow)
        }

        val inlineSlots = annotated.getStringAnnotations(
            tag = "androidx.compose.foundation.text.inlineContent",
            start = 0,
            end = annotated.length,
        )
        assertEquals(listOf("host:darwin", "host:linux"), inlineSlots.map { it.item })
        assertTrue(inlineSlots.all { it.end > it.start })

        val chips = annotated.chipRanges()
        assertEquals(2, chips.size)
        assertTrue(annotated.text.substring(chips[0].start, chips[0].end).contains("Mac Studio"))
        assertTrue(annotated.text.substring(chips[1].start, chips[1].end).contains("Build Box"))
        assertTrue(
            annotated.spanStyles.any {
                it.item.background == Color.Yellow &&
                    annotated.text.substring(it.start, it.end) == "kettu.sh"
            },
        )
    }

    @Test
    fun `appendTextWithHostChips and appendThreadRef fall back when icon description is empty`() {
        val hosts = mapOf(
            "h1" to HostMentionRef(
                id = "h1",
                hostId = "host-1",
                name = "Workstation",
                platform = "darwin",
            ),
        )
        val annotated = buildAnnotatedString {
            appendTextWithHostChips(
                text = "Run on [[host:h1]]",
                hostsById = hosts,
                inkColor = Color.Black,
                linkColor = Color.Blue,
                onLinkClick = null,
                iconDescription = "",
            )
            append(" ")
            appendThreadRef(
                id = "session",
                target = ThreadRefTarget(ThreadRefTarget.Kind.SESSION, "s1", "host-1"),
                label = "Fix crash",
                suffix = null,
                look = ThreadRefLook(
                    color = Color.Black,
                    suffixColor = Color.Gray,
                    decoration = null,
                    weight = null,
                ),
                iconDescription = "",
                onOpen = {},
            )
        }

        val inlineSlots = annotated.getStringAnnotations(
            tag = "androidx.compose.foundation.text.inlineContent",
            start = 0,
            end = annotated.length,
        )
        assertEquals(listOf("host:darwin", "session"), inlineSlots.map { it.item })
        assertTrue(inlineSlots.all { annotated.text.substring(it.start, it.end) == "\u00A0" })
    }
}
