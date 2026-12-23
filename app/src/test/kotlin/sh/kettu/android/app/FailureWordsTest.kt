package sh.kettu.android.app

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.SerializationException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import sh.kettu.kit.core.HostRpcException
import java.io.File
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CancellationException

class FailureWordsTest {
    private val before = KettuStrings.currentLocale

    @AfterEach
    fun restore() {
        KettuStrings.currentLocale = before
    }

    private fun english(error: Throwable, computer: String? = "Studio"): String? {
        KettuStrings.currentLocale = "en"
        return error.words(computer)
    }

    private fun chinese(error: Throwable, computer: String? = "Studio"): String? {
        KettuStrings.currentLocale = "zh-CN"
        return error.words(computer)
    }

    private fun host(code: String, message: String = "", key: String? = null) = HostRpcException(code, message, key = key)

    @Test
    fun `what this device meets on its own is said in the interface's language`() {
        val offline = host("offline", "主机当前离线")
        assertEquals("Studio isn't connected. Try again once it's back.", english(offline))
        assertEquals("The computer isn't connected. Try again once it's back.", english(offline, null))
        assertEquals("Studio 没有连上，连上后再试。", chinese(offline))
        val dropped = host("host_restarted", "与主机的连接已断开")
        assertEquals("The connection to Studio dropped. Try again once it's back.", english(dropped))
        assertEquals("The connection to the computer dropped. Try again once it's back.", english(dropped, null))
        assertEquals("Studio didn't answer in time. Try again in a moment.", english(host("timeout", "请求超时")))
        assertEquals("Studio 没有及时回应，请稍后再试。", chinese(host("timeout", "timed out")))
        assertEquals("Studio can't do this yet. Update Kettu on it, then try again.", english(host("unknown_method", "Unknown method x")))
        assertEquals("Studio is busy with this right now. Try again in a moment.", english(host("busy")))
        assertEquals("This is no longer on Studio. It may have changed on another device.", english(host("not_found")))
        assertEquals(
            "Studio sent an answer this phone can't read. Updating Kettu on both may fix it.",
            english(HostRpcException.unreadable("主机对 sessions.list 返回了空响应")),
        )
        assertEquals(
            "电脑发来的回应这台手机无法读取，把两边的 Kettu 都更新后也许能解决。",
            chinese(SerializationException("Unexpected JSON token at offset 3"), null),
        )
        assertEquals("No answer came in time. Check the connection, then try again.", english(SocketTimeoutException("timeout")))
        assertEquals("The server can't be reached. Check the connection, then try again.", english(UnknownHostException("api")))
    }

    @Test
    fun `a request without an answer in time is said, one given up is not`() {
        val late = assertThrows<TimeoutCancellationException> { runBlocking { withTimeout(1) { delay(1_000) } } }
        assertEquals("Studio didn't answer in time. Try again in a moment.", english(late))
        assertNull(english(CancellationException("Job was cancelled")))
    }

    @Test
    fun `a computer's or an agent's own reason keeps its words`() {
        assertEquals("The disk is full", english(host("internal", "The disk is full")))
        assertEquals("Another turn is running", english(host("busy", "Another turn is running")))
        assertEquals("No session s1", chinese(host("not_found", "No session s1")))
        assertEquals("Entry cannot be rewound", english(host("restricted", "Entry cannot be rewound")))
        assertEquals("claude: rate limited", english(IllegalStateException("claude: rate limited")))
    }

    @Test
    fun `Remote Desktop over an official relay has its own words`() {
        val refused = host("restricted", "no", key = HostRpcException.OFFICIAL_RELAY_RESTRICTED_KEY)
        assertEquals(true, english(refused)?.startsWith("Remote Desktop is not available"))
    }

    @Test
    fun `an error without words says that something went wrong here`() {
        KettuStrings.currentLocale = "en"
        assertNull(IllegalStateException().words("Studio"))
        assertEquals("Something went wrong on this phone. Try again.", failureWords(IllegalStateException(), "Studio"))
    }

    /** The message of an error is for the log: the kit's own are not in the interface's language. */
    @Test
    fun `no page shows the message of an error as it is`() {
        val raw = Regex("""reportActionError\(\w+\.message\)|\b(?:it|err|error|e)\??\.message(?:\?\.takeIf \{[^}]*\})?\s*\?:\s*KettuStrings|\{ \w*[eE]rror\w* = \w+\.message \}""")
        val found = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
            raw.findAll(file.readText()).map { "${file.name}: ${it.value}" }
        }.toList()
        assertEquals(emptyList<String>(), found)
    }
}
