package sh.kettu.android.system

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Icon
import androidx.core.graphics.createBitmap
import sh.kettu.android.R
import sh.kettu.android.theme.normalizeHarnessMarkId
import sh.kettu.android.theme.renderAgentMarkBitmap
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Rasterizes and caches official bundled Kettu harness vector marks from `BrandMarks.kt`
 * into Android [Icon] instances for Live Update status bar pills, expanded cards, and progress trackers.
 */
internal class LiveUpdateIconRasterizer(private val context: Context) {

    private val smallIconCache = ConcurrentHashMap<String, Icon>()
    private val badgeCache = ConcurrentHashMap<String, Icon>()
    private val trackerIconCache = ConcurrentHashMap<String, Icon>()

    /** Status bar capsule small icon: monochrome bundled harness glyph, falling back to Kettu's fox icon. */
    fun harnessSmallIcon(agentId: String?): Icon {
        val norm = normalizeHarnessMarkId(agentId)
        if (norm.isEmpty()) return Icon.createWithResource(context, R.drawable.ic_notification_icon)
        smallIconCache[norm]?.let { return it }

        val markBmp = runCatching {
            renderAgentMarkBitmap(
                agentId = norm,
                pxSize = 68,
                isDark = true,
                mono = true,
                inkArgb = Color.WHITE,
            )
        }.getOrNull() ?: return Icon.createWithResource(context, R.drawable.ic_notification_icon)

        val size = 96
        val padded = createBitmap(size, size)
        val canvas = Canvas(padded)
        val offset = (size - markBmp.width) / 2f
        canvas.drawBitmap(markBmp, offset, offset, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        val icon = Icon.createWithBitmap(padded)
        smallIconCache[norm] = icon
        return icon
    }

    /** Expanded Live Update card large icon: full-color bundled harness mark on an adaptive circular badge. */
    fun harnessBadgeIcon(agentId: String?, agentName: String, isDark: Boolean): Icon {
        val norm = normalizeHarnessMarkId(agentId).ifEmpty { agentName.lowercase(Locale.US) }
        val cacheKey = "$norm|$isDark"
        badgeCache[cacheKey]?.let { return it }

        val markBmp = runCatching {
            renderAgentMarkBitmap(
                agentId = agentId ?: agentName,
                pxSize = 84,
                isDark = isDark,
                mono = false,
                inkArgb = if (isDark) Color.WHITE else 0xFF111827.toInt(),
            )
        }.getOrNull()

        if (markBmp != null) {
            val icon = renderFramedCircleIcon(markBmp, size = 128, isDark = isDark, strokeWidth = 2.5f)
            badgeCache[cacheKey] = icon
            return icon
        }

        return fallbackMonogramBadge(cacheKey, agentName)
    }

    /** ProgressStyle tracker icon: compact circular full-color harness badge gliding along the track. */
    fun harnessTrackerIcon(agentId: String?, agentName: String, isDark: Boolean): Icon {
        val norm = normalizeHarnessMarkId(agentId).ifEmpty { agentName.lowercase(Locale.US) }
        val cacheKey = "$norm|$isDark"
        trackerIconCache[cacheKey]?.let { return it }

        val markBmp = runCatching {
            renderAgentMarkBitmap(
                agentId = agentId ?: agentName,
                pxSize = 44,
                isDark = isDark,
                mono = false,
                inkArgb = if (isDark) Color.WHITE else 0xFF111827.toInt(),
            )
        }.getOrNull()

        if (markBmp != null) {
            val icon = renderFramedCircleIcon(markBmp, size = 64, isDark = isDark, strokeWidth = 2f)
            trackerIconCache[cacheKey] = icon
            return icon
        }

        return harnessBadgeIcon(agentId, agentName, isDark)
    }

    private fun renderFramedCircleIcon(
        markBmp: android.graphics.Bitmap,
        size: Int,
        isDark: Boolean,
        strokeWidth: Float,
    ): Icon {
        val bmp = createBitmap(size, size)
        val canvas = Canvas(bmp)
        val r = size / 2f
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = if (isDark) 0xFF1E2430.toInt() else Color.WHITE
        }
        canvas.drawCircle(r, r, r - 1f, bgPaint)
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            this.strokeWidth = strokeWidth
            color = if (isDark) 0x33FFFFFF.toInt() else 0x1A0F172A.toInt()
        }
        canvas.drawCircle(r, r, r - 2f, ringPaint)
        val left = (size - markBmp.width) / 2f
        val top = (size - markBmp.height) / 2f
        canvas.drawBitmap(markBmp, left, top, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        return Icon.createWithBitmap(bmp)
    }

    private fun fallbackMonogramBadge(cacheKey: String, agentName: String): Icon {
        val key = agentName.lowercase(Locale.US)
        val (mono, c1, c2) = when {
            key.contains("antigravity") || key.contains("agy") -> Triple("AG", 0xFF4F46E5.toInt(), 0xFF7C3AED.toInt())
            key.contains("claude") -> Triple("CL", 0xFFD97706.toInt(), 0xFFEA580C.toInt())
            key.contains("codex") -> Triple("CX", 0xFF059669.toInt(), 0xFF10B981.toInt())
            key.contains("gemini") -> Triple("GM", 0xFF2563EB.toInt(), 0xFF06B6D4.toInt())
            key.contains("deepseek") -> Triple("DS", 0xFF0284C7.toInt(), 0xFF3B82F6.toInt())
            key.contains("opencode") -> Triple("OC", 0xFF7C3AED.toInt(), 0xFFC026D3.toInt())
            key.contains("kimi") -> Triple("KM", 0xFF0F766E.toInt(), 0xFF14B8A6.toInt())
            key.contains("pi") -> Triple("π", 0xFFDB2777.toInt(), 0xFFF43F5E.toInt())
            else -> Triple(
                agentName.filter { it.isLetterOrDigit() }.take(2).uppercase(Locale.US).ifEmpty { "KT" },
                0xFF334155.toInt(),
                0xFF0F172A.toInt(),
            )
        }
        val size = 128
        val bmp = createBitmap(size, size)
        val canvas = Canvas(bmp)
        val r = size / 2f
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), c1, c2, Shader.TileMode.CLAMP)
        }
        canvas.drawCircle(r, r, r, bg)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = size * 0.42f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val fm = tp.fontMetrics
        canvas.drawText(mono, r, r - (fm.ascent + fm.descent) / 2f, tp)
        val icon = Icon.createWithBitmap(bmp)
        badgeCache[cacheKey] = icon
        return icon
    }
}
