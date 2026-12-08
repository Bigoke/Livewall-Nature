package za.co.houtenhuiz.windvale

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/**
 * Built-in clock and calendar drawn on the wallpaper, in world units (1000 wide).
 * Styles: pill, large, analog, minimal. Calendars: week strip, month card.
 * Themes: auto (follows day and night in the scene), amber, light, dark, glass.
 */
class ClockFace {

    class Theme(
        val panel: Int,
        val panelText: Int,
        val accent: Int,
        val accentText: Int,
        val ink: Int,
        val sub: Int
    )

    private val amber = Theme(hex(0xEEE9E5DA), hex(0xFF2A2216), hex(0xFF8B6B22), hex(0xFFF3EEDF), hex(0xFFFFFFFF), hex(0xFF6E6250))
    private val light = Theme(hex(0xECF7F7F4), hex(0xFF1F2328), hex(0xFF4D6F7C), hex(0xFFFFFFFF), hex(0xFFFFFFFF), hex(0xFF5F6870))
    private val dark = Theme(hex(0xDA15181D), hex(0xFFF2EFE8), hex(0xFF2E3D48), hex(0xFFD2A64B), hex(0xFFF2EFE8), hex(0xFF9AA0A8))
    private val glass = Theme(hex(0x3CFFFFFF), hex(0xFFFFFFFF), hex(0x5AFFFFFF), hex(0xFFFFFFFF), hex(0xFFFFFFFF), hex(0xD9FFFFFF))

    val bounds = RectF()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val rect = RectF()

    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val bold = Typeface.create("sans-serif", Typeface.BOLD)
    private val thin = Typeface.create("sans-serif-light", Typeface.NORMAL)

    // Cached strings, refreshed once per minute
    private var cacheKey = -1L
    private var timeStr = ""
    private var dayStr = ""
    private var dateStr = ""
    private var monthTitle = ""
    private var weekLabels = Array(7) { "" }
    private var weekNums = IntArray(7)
    private var todayIndex = 0
    private var monthFirstOffset = 0
    private var monthDays = 30
    private var today = 1
    private var monthLetters = Array(7) { "" }

    private fun theme(name: String, daylight: Float): Theme = when (name) {
        "amber" -> amber
        "light" -> light
        "dark" -> dark
        "glass" -> glass
        else -> blend(dark, amber, smoothstep(0.25f, 0.75f, daylight))
    }

    private fun blend(a: Theme, b: Theme, t: Float) = Theme(
        lerpColor(a.panel, b.panel, t), lerpColor(a.panelText, b.panelText, t),
        lerpColor(a.accent, b.accent, t), lerpColor(a.accentText, b.accentText, t),
        lerpColor(a.ink, b.ink, t), lerpColor(a.sub, b.sub, t)
    )

    private fun refresh(is24: Boolean) {
        val now = System.currentTimeMillis()
        val key = now / 60_000L * 2 + (if (is24) 1 else 0)
        if (key == cacheKey) return
        cacheKey = key
        val loc = Locale.getDefault()
        val d = Date(now)
        timeStr = SimpleDateFormat(if (is24) "HH:mm" else "h:mm", loc).format(d)
        dayStr = SimpleDateFormat("EEEE", loc).format(d)
        dateStr = SimpleDateFormat("d MMMM", loc).format(d)
        monthTitle = SimpleDateFormat("MMMM yyyy", loc).format(d)

        // Week strip, Monday first
        val cal = Calendar.getInstance()
        cal.timeInMillis = now
        val dow = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 // Monday = 0
        todayIndex = dow
        today = cal.get(Calendar.DAY_OF_MONTH)
        monthDays = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val labelFmt = SimpleDateFormat("EEE", loc)
        val w = Calendar.getInstance()
        w.timeInMillis = now
        w.add(Calendar.DAY_OF_MONTH, -dow)
        for (i in 0 until 7) {
            weekLabels[i] = labelFmt.format(w.time).take(3)
            monthLetters[i] = weekLabels[i].take(1)
            weekNums[i] = w.get(Calendar.DAY_OF_MONTH)
            w.add(Calendar.DAY_OF_MONTH, 1)
        }
        val first = Calendar.getInstance()
        first.timeInMillis = now
        first.set(Calendar.DAY_OF_MONTH, 1)
        monthFirstOffset = (first.get(Calendar.DAY_OF_WEEK) + 5) % 7
    }

    /** Draws the clock and calendar; returns false when nothing was drawn. */
    fun draw(c: Canvas, worldH: Float, daylight: Float, s: SceneSettings, shift: Float): Boolean {
        bounds.setEmpty()
        if (s.clockStyle == "none" && s.calendarStyle == "none") return false
        refresh(s.clock24h)
        val th = theme(s.clockTheme, daylight)
        var y = if (s.clockPosition == "middle") worldH * 0.30f else worldH * 0.115f
        val x0 = shift
        val top = y
        y = when (s.clockStyle) {
            "pill" -> drawPill(c, x0, y, th)
            "large" -> drawLarge(c, x0, y, th)
            "analog" -> drawAnalog(c, x0, y, th)
            "minimal" -> drawMinimal(c, x0, y, th)
            else -> y
        }
        if (s.clockStyle != "none") y += 30f
        y = when (s.calendarStyle) {
            "week" -> drawWeek(c, x0, y, th)
            "month" -> drawMonth(c, x0, y, th)
            else -> y
        }
        bounds.set(20f + x0, top - 10f, 980f + x0, y + 10f)
        return true
    }

    private fun shadowText(on: Boolean) {
        if (on) text.setShadowLayer(10f, 0f, 3f, hex(0x66000000)) else text.clearShadowLayer()
    }

    private fun drawPill(c: Canvas, x0: Float, y: Float, th: Theme): Float {
        val h = 262f
        val l = 25f + x0
        val r = 975f + x0
        val split = l + (r - l) * 0.55f
        rect.set(l, y, r, y + h)
        fill.color = th.panel
        c.drawRoundRect(rect, h / 2f, h / 2f, fill)
        // Accent half
        c.save()
        c.clipRect(split, y, r + 1f, y + h)
        fill.color = th.accent
        c.drawRoundRect(rect, h / 2f, h / 2f, fill)
        c.restore()
        shadowText(false)
        text.textAlign = Paint.Align.CENTER
        text.typeface = bold
        text.color = th.panelText
        text.textSize = fitSize(timeStr, 190f, split - l - 70f, bold)
        c.drawText(timeStr, (l + split) / 2f + 6f, y + h / 2f + text.textSize * 0.36f, text)
        text.typeface = medium
        text.color = th.accentText
        text.textSize = fitSize(dayStr, 80f, r - split - 70f, medium)
        c.drawText(dayStr, (split + r) / 2f, y + h * 0.43f, text)
        text.textSize = fitSize(dateStr, 66f, r - split - 70f, medium)
        c.drawText(dateStr, (split + r) / 2f, y + h * 0.43f + 92f, text)
        return y + h
    }

    private fun drawLarge(c: Canvas, x0: Float, y: Float, th: Theme): Float {
        shadowText(true)
        text.textAlign = Paint.Align.CENTER
        text.typeface = thin
        text.color = th.ink
        text.textSize = fitSize(timeStr, 300f, 900f, thin)
        val base = y + text.textSize * 0.78f
        c.drawText(timeStr, 500f + x0, base, text)
        text.typeface = medium
        text.textSize = 58f
        c.drawText("$dayStr · $dateStr", 500f + x0, base + 86f, text)
        shadowText(false)
        return base + 100f
    }

    private fun drawMinimal(c: Canvas, x0: Float, y: Float, th: Theme): Float {
        shadowText(true)
        text.textAlign = Paint.Align.LEFT
        text.typeface = medium
        text.color = th.ink
        text.textSize = 56f
        c.drawText(dayStr.uppercase(Locale.getDefault()), 70f + x0, y + 50f, text)
        text.typeface = thin
        text.textSize = 190f
        c.drawText(timeStr, 62f + x0, y + 50f + 170f, text)
        text.typeface = medium
        text.textSize = 52f
        text.color = withAlpha(th.ink, 220)
        c.drawText(dateStr, 70f + x0, y + 50f + 170f + 70f, text)
        shadowText(false)
        return y + 300f
    }

    private fun drawAnalog(c: Canvas, x0: Float, y: Float, th: Theme): Float {
        val r = 150f
        val cx = 500f + x0
        val cy = y + r
        fill.color = th.panel
        c.drawCircle(cx, cy, r, fill)
        stroke.color = th.accent
        stroke.strokeWidth = 6f
        c.drawCircle(cx, cy, r - 3f, stroke)
        stroke.color = th.panelText
        for (i in 0 until 12) {
            val a = i * PI_F / 6f
            val inner = if (i % 3 == 0) r - 34f else r - 22f
            stroke.strokeWidth = if (i % 3 == 0) 7f else 4f
            c.drawLine(cx + sin(a) * inner, cy - cos(a) * inner, cx + sin(a) * (r - 12f), cy - cos(a) * (r - 12f), stroke)
        }
        val cal = Calendar.getInstance()
        val ms = System.currentTimeMillis() % 60_000L
        val sec = ms / 1000f
        val min = cal.get(Calendar.MINUTE) + sec / 60f
        val hour = (cal.get(Calendar.HOUR) + min / 60f)
        hand(c, cx, cy, hour / 12f * 2f * PI_F, r * 0.52f, 11f, th.panelText)
        hand(c, cx, cy, min / 60f * 2f * PI_F, r * 0.78f, 7f, th.panelText)
        hand(c, cx, cy, sec / 60f * 2f * PI_F, r * 0.84f, 3f, hex(0xFFD2A64B))
        fill.color = th.panelText
        c.drawCircle(cx, cy, 10f, fill)
        shadowText(true)
        text.textAlign = Paint.Align.CENTER
        text.typeface = medium
        text.color = th.ink
        text.textSize = 56f
        c.drawText("$dayStr · $dateStr", cx, cy + r + 80f, text)
        shadowText(false)
        return cy + r + 100f
    }

    private fun hand(c: Canvas, cx: Float, cy: Float, a: Float, len: Float, w: Float, color: Int) {
        stroke.color = color
        stroke.strokeWidth = w
        c.drawLine(cx - sin(a) * len * 0.14f, cy + cos(a) * len * 0.14f, cx + sin(a) * len, cy - cos(a) * len, stroke)
    }

    private fun drawWeek(c: Canvas, x0: Float, y: Float, th: Theme): Float {
        val h = 150f
        val l = 25f + x0
        val r = 975f + x0
        rect.set(l, y, r, y + h)
        fill.color = th.panel
        c.drawRoundRect(rect, 46f, 46f, fill)
        val cell = (r - l - 40f) / 7f
        text.textAlign = Paint.Align.CENTER
        shadowText(false)
        for (i in 0 until 7) {
            val cx = l + 20f + cell * i + cell / 2f
            if (i == todayIndex) {
                rect.set(cx - cell / 2f + 8f, y + 14f, cx + cell / 2f - 8f, y + h - 14f)
                fill.color = th.accent
                c.drawRoundRect(rect, 34f, 34f, fill)
            }
            val sel = i == todayIndex
            text.typeface = medium
            text.textSize = 34f
            text.color = if (sel) th.accentText else th.sub
            c.drawText(weekLabels[i], cx, y + 60f, text)
            text.typeface = bold
            text.textSize = 52f
            text.color = if (sel) th.accentText else th.panelText
            c.drawText(weekNums[i].toString(), cx, y + 118f, text)
        }
        return y + h
    }

    private fun drawMonth(c: Canvas, x0: Float, y: Float, th: Theme): Float {
        val rows = (monthFirstOffset + monthDays + 6) / 7
        val w = 640f
        val l = 500f - w / 2f + x0
        val cell = (w - 60f) / 7f
        val rowH = 62f
        val h = 150f + rows * rowH
        rect.set(l, y, l + w, y + h)
        fill.color = th.panel
        c.drawRoundRect(rect, 44f, 44f, fill)
        shadowText(false)
        text.textAlign = Paint.Align.LEFT
        text.typeface = bold
        text.textSize = 46f
        text.color = th.panelText
        c.drawText(monthTitle, l + 36f, y + 66f, text)
        text.textAlign = Paint.Align.CENTER
        text.typeface = medium
        text.textSize = 28f
        text.color = th.sub
        for (i in 0 until 7) c.drawText(monthLetters[i], l + 30f + cell * i + cell / 2f, y + 118f, text)
        text.textSize = 34f
        for (d in 1..monthDays) {
            val idx = monthFirstOffset + d - 1
            val cx = l + 30f + cell * (idx % 7) + cell / 2f
            val cy = y + 120f + rowH * (idx / 7) + rowH * 0.62f
            if (d == today) {
                fill.color = th.accent
                c.drawCircle(cx, cy - 11f, 27f, fill)
                text.color = th.accentText
                text.typeface = bold
            } else {
                text.color = th.panelText
                text.typeface = medium
            }
            c.drawText(d.toString(), cx, cy, text)
        }
        return y + h
    }

    private fun fitSize(s: String, size: Float, maxW: Float, tf: Typeface): Float {
        text.typeface = tf
        text.textSize = size
        val w = text.measureText(s)
        return if (w > maxW && w > 0f) size * maxW / w else size
    }
}
