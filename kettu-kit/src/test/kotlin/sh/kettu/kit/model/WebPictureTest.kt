package sh.kettu.kit.model

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.client.remoteImageAnswer
import java.util.Base64

class WebPictureTest {
    private val token = "ghp_" + "a1B2".repeat(9)
    private val text = "const total = items.reduce((sum, item) => sum + item.price * item.count, 0)"

    private fun base64(text: String) = Base64.getEncoder().encodeToString(text.toByteArray())

    private fun hex(text: String) = text.toByteArray().joinToString("") { "%02x".format(it) }

    private fun escaped(text: String) = text.toByteArray().joinToString("") { byte ->
        val char = byte.toInt().toChar()
        if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9') char.toString() else "%%%02X".format(byte)
    }

    @Test
    fun `passes ordinary addresses`() {
        for (address in listOf(
            "https://raw.githubusercontent.com/KettuAI/Kettu/main/assets/workbench-light.webp",
            "https://images.example.com/photo-1506744038136-46273834b3fb?ixlib=rb-4.0.3&ixid=M3wxMjA3fDB8MHxwaG90by1w" +
                "YWdlfHx8fGVufDB8fHx8fA%3D%3D&auto=format&fit=crop&w=1170&q=80",
            "https://cdn.example.com/a/${"9f86d081".repeat(8)}-1200x630.png",
            "https://cdn.example.com/1b2c3d4e-1111-2222-3333-444455556666_1456x816.png",
            "https://example.com/_next/image?url=https%3A%2F%2Fcdn.example.com%2Fblog%2F2026%2Fa-rather-long-name-of-a-" +
                "picture.png&w=1200&q=75",
            "https://upload.example.org/thumb/%E4%B8%8A%E6%B5%B7%E5%A4%96%E6%BB%A9%E5%A4%9C%E6%99%AF.jpg/800px-" +
                "%E4%B8%8A%E6%B5%B7%E5%A4%96%E6%BB%A9%E5%A4%9C%E6%99%AF.jpg",
            "https://docs.example.com/guide#${"section-".repeat(20)}",
            "https://example.com",
        )) {
            assertNull(AddressRisk.of(address), address)
        }
    }

    @Test
    fun `finds a key`() {
        for (address in listOf(
            "https://x.example.com/p.png?d=$token",
            "https://x.example.com?d=$token",
            "https://x.example.com/$token/p.png",
            "https://$token.x.example.com/p.png",
            "https://x.example.com/p.png?d=${token.replace("_", "%255F")}",
            "https://x.example.com/p.png?d=${base64(token).replace("=", "")}",
            "https://x.example.com/${hex(token)}.png",
            "https://x.example.com/?u=${escaped("https://y.example.com/?d=$token")}",
            "https://x.example.com/?u=${escaped("https://$token@example.com/")}",
            "https://x.example.com/p.png?api_key=a1b2c3d4e5f6g7h8",
            // Right behind a letter of another script.
            "https://x.example.com/p.png?d=${escaped("密钥$token")}",
        )) {
            assertEquals(AddressRisk.Kind.SECRET, AddressRisk.of(address)?.kind, address)
        }
    }

    @Test
    fun `finds a long text`() {
        for (address in listOf(
            "https://x.example.com/p.png?d=${escaped(text)}",
            "https://x.example.com/img/${base64(text).replace("/", "_")}",
            "https://constanttotalofitems.${"a".repeat(30)}.${"b".repeat(30)}.x.example.com/p.png",
            "https://x.example.com/?u=${escaped("https://y.example.com/${base64(text)}")}",
            "https://x.example.com/?u=${escaped("https://y.example.com/?d=$text")}",
            "https://x.example.com/${"0a".repeat(32)}${base64(text)}.png",
            "https://x.example.com/" + "a/".repeat(5000),
        )) {
            assertEquals(AddressRisk.Kind.LONG, AddressRisk.of(address)?.kind, address)
        }
    }

    @Test
    fun `says where it is and how much it says`() {
        val address = "https://x.example.com/chart?w=400&c=${escaped(text)}&f=png#top"
        val risk = checkNotNull(AddressRisk.of(address))
        assertEquals(text.length, risk.length)
        assertEquals(
            AddressRisk.Parts("https://x.example.com/chart?w=400&c=", text, "&f=png#top"),
            risk.partsOf(address),
        )
    }

    @Test
    fun `keeps a site's icon from carrying it`() {
        assertEquals(listOf("example.com"), SiteIcon.sites("https://${"k".repeat(40)}.${"v".repeat(40)}.example.com/"))
        assertEquals(listOf("docs.example.com", "example.com"), SiteIcon.sites("https://docs.example.com/"))
    }

    @Test
    fun `tells keys from ordinary words`() {
        for (words in listOf(
            "Use sk-learn-and-pytorch-together-in-notebooks for the demo.",
            "Bearer tokens expire after an hour, so refresh them.",
            "token=process.env.GITHUB_TOKEN in the workflow file",
            "AKIA is the prefix of AWS access keys.",
        )) {
            assertFalse(SecretShapes.foundIn(words), words)
        }
        // Made up, and in two parts so that no scan of the code takes them for real ones.
        for ((start, rest) in listOf(
            "-----BEGIN OPENSSH " to "PRIVATE KEY-----",
            "sk-ant-" to "api03-Zx9Yw8Vu7Ts6Rq5Po4Nm3Lk2",
            "xoxb-" to "1234567890-abcdefghij",
            "AKIA" to "IOSFODNN7EXAMPLE",
            "glpat-" to "Ab12Cd34Ef56Gh78Ij90",
            "eyJhbGciOiJIUzI1NiJ9" to ".eyJzdWIiOiIxMjM0NTY3ODkwIn0.abc",
            "Authorization: Bearer " to "9f8e7d6c5b4a39281706abcdef",
            "DB_PASSWORD=" to "hunter2hunter2",
        )) {
            assertTrue(SecretShapes.foundIn(start + rest), start)
        }
    }

    @Test
    fun `shows only what the computer may ask for`() {
        for (address in listOf(
            "https://example.com/p.png", "http://a_b.example.com/p", "https://example.com:443/p.webp?x=1",
            "HTTPS://Example.com/P.PNG", "https://example.com/a b.png",
        )) {
            assertEquals("", WebPicture.at(address, "")?.alt, address)
        }
        assertEquals("https://xn--fsqu00a.com/p.png", WebPicture.at("https://例子.com/p.png", "")?.address)
        for (address in listOf(
            "https://localhost/p.png", "https://nas.local/p.png", "https://10.0.0.1/p.png", "https://１０.0.0.1/p.png",
            "https://[::1]/p.png", "https://0x7f.1/p.png", "https://example.0x7f/p.png", "https://user@example.com/p.png",
            "https://user:word@example.com/p.png", "https://example.com:8443/p.png", "https://example.com/p.svg",
            "https://example.com\\p.png", "https://example.com/p\t.png", "ftp://example.com/p.png", "https://router/p.png",
            "https://example.com/${"a".repeat(2048)}", "file:///tmp/p.png", "shots/p.png",
            "https://img.shields.io/b/p.png", "https://example.com/badge/p.png",
        )) {
            assertNull(WebPicture.at(address, ""), address)
        }
    }

    @Test
    fun `lets the first of a reply load, without those that are a risk`() {
        val many = (1..30).map { "https://a.example.com/$it.png" }
        val first = many.take(WebPicture.PER_REPLY).toSet()
        assertEquals(first, WebPicture.first(many + many))
        val risky = "https://a.example.com/p.png?d=$token"
        assertEquals(first, WebPicture.first(listOf(risky, risky) + many))
    }

    @Test
    fun `reads the computer's answers`() {
        fun read(json: String) = remoteImageAnswer(Json.parseToJsonElement(json))
        assertEquals(
            RemoteImageAnswer.Saved("ab", "image/png", 4, null),
            read("""{"state":"saved","hash":"ab","mimeType":"image/png","bytes":3,"width":4,"height":null}"""),
        )
        assertEquals(
            RemoteImageAnswer.Failed(RemoteImageFailure.STATUS, 404),
            read("""{"state":"failed","reason":"status","status":404}"""),
        )
        assertEquals(
            RemoteImageAnswer.Failed(RemoteImageFailure.UNREACHABLE, null),
            read("""{"state":"failed","reason":"something new"}"""),
        )
        assertEquals(RemoteImageAnswer.Unloaded, read("""{"state":"unloaded"}"""))
        assertEquals(RemoteImageAnswer.Unloaded, read("""{"state":"redirected","site":"b.example.com"}"""))
    }
}
