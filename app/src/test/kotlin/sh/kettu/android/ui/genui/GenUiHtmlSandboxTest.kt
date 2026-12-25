package sh.kettu.android.ui.genui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.answerAllows
import sh.kettu.android.app.answerCall
import sh.kettu.android.theme.DarkKettuColors
import sh.kettu.android.theme.LightKettuColors
import sh.kettu.android.theme.ThemeFontPreference
import sh.kettu.android.theme.toCssFontFamily
import sh.kettu.kit.model.GenUiEntry
import sh.kettu.kit.model.GenUiMode
import sh.kettu.kit.model.GenUiStatus
import sh.kettu.kit.model.ThreadRequest

class GenUiHtmlSandboxTest {

    @Test
    fun `sandbox document injects strict CSP, theme CSS tokens, and window kettuGenUi bridge`() {
        val lightDoc = buildSandboxedGenUiDocument(
            rawHtml = "<div id='app'>Hi</div>",
            colors = LightKettuColors,
            initialStateJson = """{"step":1}""",
            readOnly = false,
        )
        assertTrue(lightDoc.contains("Content-Security-Policy"))
        assertTrue(lightDoc.contains("default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data: blob:; font-src data:; connect-src 'none'; form-action 'none'; base-uri 'none'"))
        assertTrue(lightDoc.contains("color-scheme: light"))
        assertTrue(lightDoc.contains("window.kettuGenUi = bridge"))
        assertTrue(lightDoc.contains("KettuGenUiBridge.saveState"))
        assertTrue(lightDoc.contains("KettuGenUiBridge.submit"))
        assertTrue(lightDoc.contains("KettuGenUiBridge.dismiss"))
        assertTrue(lightDoc.contains("KettuGenUiBridge.resize"))
        assertTrue(lightDoc.contains("readOnly: false"))

        val darkDoc = buildSandboxedGenUiDocument(
            rawHtml = "<!doctype html><html><head><title>App</title></head><body><main/></body></html>",
            colors = DarkKettuColors,
            initialStateJson = "{}",
            readOnly = true,
        )
        assertTrue(darkDoc.contains("color-scheme: dark"))
        assertTrue(darkDoc.contains("readOnly: true"))
        assertTrue(darkDoc.contains("<title>App</title>"))
        assertTrue(darkDoc.contains("font-family: ${ThemeFontPreference.Default.toCssFontFamily()};"))

        val serifDoc = buildSandboxedGenUiDocument(
            rawHtml = "<div>Serif preview</div>",
            colors = LightKettuColors,
            initialStateJson = "{}",
            readOnly = false,
            fontPreference = ThemeFontPreference.Serif,
        )
        assertTrue(serifDoc.contains("font-family: ${ThemeFontPreference.Serif.toCssFontFamily()};"))
        assertTrue(serifDoc.contains("serif"))

        val monoDoc = buildSandboxedGenUiDocument(
            rawHtml = "<div>Mono preview</div>",
            colors = LightKettuColors,
            initialStateJson = "{}",
            readOnly = false,
            fontPreference = ThemeFontPreference.Monospace,
        )
        assertTrue(monoDoc.contains("font-family: ${ThemeFontPreference.Monospace.toCssFontFamily()};"))
    }

    @Test
    fun `sandbox document places CSP and bridge outside leading HTML comments`() {
        val commented = "<!-- <head> -->\n<html><head><title>Card</title></head><body><button>OK</button></body></html>"
        val doc = buildSandboxedGenUiDocument(
            rawHtml = commented,
            colors = LightKettuColors,
            initialStateJson = """{"v":1}""",
            readOnly = false,
        )
        val commentEnd = doc.indexOf("-->")
        val cspIndex = doc.indexOf("Content-Security-Policy")
        val bridgeIndex = doc.indexOf("window.kettuGenUi = bridge")
        assertTrue(commentEnd >= 0)
        assertTrue(cspIndex > commentEnd, "CSP meta must not be placed inside a leading HTML comment")
        assertTrue(bridgeIndex > commentEnd, "Bridge script must not be placed inside a leading HTML comment")
        assertTrue(doc.contains("frame-src 'none'"))
        assertTrue(doc.contains("object-src 'none'"))
    }

    @Test
    fun `GenUI interception serves only the card root document and inline schemes`() {
        val host = buildGenUiSandboxHost("entry-1")
        assertEquals(
            GenUiInterceptDecision.SERVE_DOCUMENT,
            planGenUiIntercept("https", host, -1, "/", host),
        )
        assertEquals(
            GenUiInterceptDecision.PASS_THROUGH,
            planGenUiIntercept("data", null, -1, null, host),
        )
        assertEquals(
            GenUiInterceptDecision.PASS_THROUGH,
            planGenUiIntercept("blob", null, -1, null, host),
        )
        assertEquals(
            GenUiInterceptDecision.BLOCK,
            planGenUiIntercept("https", host, -1, "/other", host),
        )
        assertEquals(
            GenUiInterceptDecision.BLOCK,
            planGenUiIntercept("https", buildGenUiSandboxHost("entry-2"), -1, "/", host),
        )
        assertEquals(
            GenUiInterceptDecision.BLOCK,
            planGenUiIntercept("https", "example.com", -1, "/x.png", host),
        )
        assertEquals(
            GenUiInterceptDecision.BLOCK,
            planGenUiIntercept("file", "", -1, "/etc/hosts", host),
        )
    }

    @Test
    fun `user gesture gate requires genuine tap, allows script-processed clicks, and rejects scrolls or unprompted calls`() {
        var now = 1_000L
        val gate = GenUiUserGestureGate(activationWindowMs = 5_000L, nowMs = { now })

        // Unprompted submit/dismiss on load is blocked.
        assertFalse(gate.isActive())
        assertFalse(gate.consumeIfActive())

        // Vertical scroll drag exceeding touchSlop does not arm the gate.
        gate.onTouchDown(100f, 100f)
        gate.onTouchMove(100f, 160f, touchSlopPx = 24f)
        gate.onTouchUp(100f, 160f, touchSlopPx = 24f)
        assertFalse(gate.consumeIfActive())

        // Cancelled touch (parent list intercepted scroll) does not arm the gate.
        gate.onTouchDown(100f, 100f)
        gate.onTouchCancel()
        gate.onTouchUp(100f, 100f, touchSlopPx = 24f)
        assertFalse(gate.consumeIfActive())

        // Multi-touch gesture does not arm the gate.
        gate.onTouchDown(100f, 100f)
        gate.onPointerDown()
        gate.onTouchUp(100f, 100f, touchSlopPx = 24f)
        assertFalse(gate.consumeIfActive())

        // Genuine tap with minor finger jitter arms the gate and succeeds after async script handling.
        gate.onTouchDown(120f, 200f)
        gate.onTouchMove(124f, 205f, touchSlopPx = 24f)
        gate.onTouchUp(124f, 205f, touchSlopPx = 24f)
        assertTrue(gate.isActive())
        now += 350L // Script validates / animates before calling kettuGenUi.submit(...)
        assertTrue(gate.consumeIfActive())
        // Single tap is consumed after one submit/dismiss.
        assertFalse(gate.consumeIfActive())

        // Stale tap past the activation window expires.
        gate.onTouchDown(120f, 200f)
        gate.onTouchUp(120f, 200f, touchSlopPx = 24f)
        now += 5_001L
        assertFalse(gate.consumeIfActive())

        // Explicit keyboard / accessibility activation arms the gate, and reset() clears it on reload.
        gate.recordExplicitActivation()
        assertTrue(gate.isActive())
        gate.reset()
        assertFalse(gate.consumeIfActive())
        gate.recordExplicitActivation()
        assertTrue(gate.consumeIfActive())
    }

    @Test
    fun `waiting GenUi ThreadRequest supports dismiss without biometric allow prompt`() {
        val entry = GenUiEntry(
            id = "g-wait",
            mode = GenUiMode.SPEC,
            title = "Deploy Check",
            status = GenUiStatus.WAITING,
        )
        val req = ThreadRequest.GenUi(entry)
        assertNotNull(answerCall("sess-1", req, "dismiss", emptyMap()))
        assertNull(answerCall("sess-1", req, "unknown", emptyMap()))
        assertFalse(answerAllows(req, "dismiss", emptyMap()))
    }

    @Test
    fun `all GenUI UI labels translate cleanly in Simplified Chinese and English`() {
        val prev = KettuStrings.currentLocale
        try {
            KettuStrings.currentLocale = "zh-CN"
            assertEquals("交互界面", KettuStrings.t("Interactive UI"))
            assertEquals("等待中", KettuStrings.t("Waiting"))
            assertEquals("已提交", KettuStrings.t("Submitted"))
            assertEquals("已忽略", KettuStrings.t("Dismissed"))
            assertEquals("查看参数", KettuStrings.t("View params"))
            assertEquals("隐藏参数", KettuStrings.t("Hide params"))
            assertEquals("存为产物", KettuStrings.t("Save as Artifact"))
            assertEquals("打开产物", KettuStrings.t("Open Artifact"))
            assertEquals("定位到卡片", KettuStrings.t("Jump to card"))

            KettuStrings.currentLocale = "en"
            assertEquals("Interactive UI", KettuStrings.t("Interactive UI"))
            assertEquals("Save as Artifact", KettuStrings.t("Save as Artifact"))
        } finally {
            KettuStrings.currentLocale = prev
        }
    }
}
