package sh.kettu.android.app

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

/** Kettu on Android notifies by itself, while it runs; nothing may promise more. */
class NotificationWordsTest {
    private val before = KettuStrings.currentLocale

    @AfterEach
    fun restore() {
        KettuStrings.currentLocale = before
    }

    @Test
    fun `no text promises push, or notifications for an account`() {
        val promises = Regex(
            "push notification|with Kettu closed|when the app is closed|encrypted alert|real-time alert|push service" +
                "|hear from them|gets? no notifications|there are no notifications|can't send notifications" +
                "|推送通知|加密推送|推送实时提醒|推送服务|开启远程推送|收不到通知|就没有通知|也能收到通知|发不了通知",
        )
        val found = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
            file.readLines().withIndex().filter { (_, line) -> '"' in line && promises.containsMatchIn(line) }
                .map { (index, line) -> "${file.name}:${index + 1} ${line.trim()}" }
        }
        assertEquals("", found.joinToString("\n"))
    }

    @Test
    fun `the Chinese word for the device stands close to other Chinese`() {
        KettuStrings.currentLocale = "zh"
        assertEquals("你的手机没有网络", KettuStrings.tf("Your %@ is offline", KettuStrings.t("phone")))
        assertEquals(
            "没有账号时，这台设备只能通过你自己的网络或 VPN 连到你的电脑。",
            KettuStrings.tf("Without an account this %@ reaches your computers on your own network or VPN only.", "设备"),
        )
        // Any other name keeps its spaces.
        assertEquals("移除 书房 的配对？", KettuStrings.formatAppleTemplate("移除 %@ 的配对？", java.util.Locale.CHINA, "书房"))
    }
}
