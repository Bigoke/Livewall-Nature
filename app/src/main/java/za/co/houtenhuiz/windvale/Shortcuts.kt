package za.co.houtenhuiz.windvale

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.sin

/** One app shortcut riding a balloon in the sky. */
data class Shortcut(
    val type: String = "party",      // party, hotair, bubble, lantern, heart
    val color: String = "red",
    val action: String = "app",      // app, dial, whatsapp
    val pkg: String = "",
    val label: String = "",
    val number: String = "",
    val size: String = "m",          // s, m, l
    val motion: String = "float",    // float, still
    val px: Float = -1f,             // custom position (fraction of width), -1 = automatic
    val py: Float = -1f              // custom position (fraction of height)
) {
    val letter: String
        get() {
            val name = label.ifBlank {
                when (action) {
                    "dial" -> "Phone"
                    "whatsapp" -> "WhatsApp"
                    else -> pkg.substringAfterLast('.')
                }
            }
            return name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
        }

    val key: String get() = "$action|$pkg|$number"

    fun toJson(): JSONObject = JSONObject()
        .put("type", type).put("color", color).put("action", action).put("pkg", pkg)
        .put("label", label).put("number", number).put("size", size).put("motion", motion)
        .put("px", px.toDouble()).put("py", py.toDouble())

    companion object {
        fun fromJson(o: JSONObject) = Shortcut(
            o.optString("type", "party"), o.optString("color", "red"), o.optString("action", "app"),
            o.optString("pkg", ""), o.optString("label", ""), o.optString("number", ""),
            o.optString("size", "m"), o.optString("motion", "float"),
            o.optDouble("px", -1.0).toFloat(), o.optDouble("py", -1.0).toFloat()
        )

        val TYPES = listOf("party" to "Party", "hotair" to "Hot-air", "bubble" to "Bubble", "lantern" to "Lantern", "heart" to "Heart")
        val COLORS = listOf(
            "red" to hex(0xFFD8463A), "blue" to hex(0xFF3C7DD9), "green" to hex(0xFF3FAE5A), "yellow" to hex(0xFFF2C230),
            "purple" to hex(0xFF8B5CD6), "teal" to hex(0xFF2FA8A0), "pink" to hex(0xFFE86AA0), "white" to hex(0xFFF2F0EA)
        )

        fun colorOf(name: String): Int = COLORS.firstOrNull { it.first == name }?.second ?: hex(0xFFD8463A)
    }
}

object ShortcutStore {
    const val KEY = "shortcuts"
    const val MAX = 4

    fun load(p: SharedPreferences): List<Shortcut> = try {
        val arr = JSONArray(p.getString(KEY, "[]") ?: "[]")
        (0 until arr.length()).map { Shortcut.fromJson(arr.getJSONObject(it)) }.take(MAX)
    } catch (_: Exception) {
        emptyList()
    }

    fun move(p: SharedPreferences, slot: Int, fx: Float, fy: Float) {
        val l = load(p).toMutableList()
        if (slot in l.indices) {
            l[slot] = l[slot].copy(px = fx, py = fy)
            save(p, l)
        }
    }

    fun save(p: SharedPreferences, list: List<Shortcut>) {
        val arr = JSONArray()
        for (s in list.take(MAX)) arr.put(s.toJson())
        p.edit().putString(KEY, arr.toString()).apply()
    }
}

/** Loads and caches app icons as bitmaps for the balloons. */
class ShortcutIcons(private val context: Context) {
    private val cache = HashMap<String, Bitmap?>()

    fun icon(s: Shortcut): Bitmap? {
        val pkg = when (s.action) {
            "app" -> s.pkg
            "whatsapp" -> if (isInstalled("com.whatsapp")) "com.whatsapp" else if (isInstalled("com.whatsapp.w4b")) "com.whatsapp.w4b" else ""
            else -> ""
        }
        if (pkg.isEmpty()) return null
        if (cache.containsKey(pkg)) return cache[pkg]
        val bmp = try {
            val d = context.packageManager.getApplicationIcon(pkg)
            val size = 144
            val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            d.setBounds(0, 0, size, size)
            d.draw(c)
            b
        } catch (_: Exception) {
            null
        }
        cache[pkg] = bmp
        return bmp
    }

    fun clear() = cache.clear()

    private fun isInstalled(pkg: String): Boolean = try {
        context.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (_: Exception) {
        false
    }
}

object ShortcutLauncher {

    fun canLaunch(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun intentFor(context: Context, s: Shortcut): Intent? = when (s.action) {
        "dial" -> Intent(Intent.ACTION_DIAL, if (s.number.isNotBlank()) Uri.parse("tel:" + s.number.trim()) else null)
        "whatsapp" -> {
            val digits = s.number.filter { it.isDigit() }.let { if (it.startsWith("0")) "27" + it.drop(1) else it }
            if (digits.isNotEmpty()) {
                Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits"))
            } else {
                context.packageManager.getLaunchIntentForPackage("com.whatsapp")
                    ?: context.packageManager.getLaunchIntentForPackage("com.whatsapp.w4b")
            }
        }
        else -> if (s.pkg.isNotBlank()) context.packageManager.getLaunchIntentForPackage(s.pkg) else null
    }

    /**
     * Opens the shortcut's target. Live wallpapers may only start activities when the user has
     * allowed "Display over other apps"; a tiny invisible overlay window is shown for a moment
     * so the launch counts as coming from a visible window.
     */
    fun launch(context: Context, s: Shortcut): Boolean {
        if (!canLaunch(context)) return false
        val intent = intentFor(context, s) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val main = Handler(Looper.getMainLooper())
        val wm = context.getSystemService(WindowManager::class.java)
        // Android lets an app with "Display over other apps" start activities while it shows
        // an overlay window. Show a tiny, invisible one, wait until it is on screen, then launch.
        var probe: View? = null
        try {
            val lp = WindowManager.LayoutParams(
                4, 4,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            )
            val v = View(context)
            v.setBackgroundColor(0x01000000)
            wm?.addView(v, lp)
            probe = v
        } catch (_: Exception) {
            probe = null
        }
        val start = Runnable {
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
            }
        }
        if (probe != null) main.postDelayed(start, 220L) else start.run()
        val view = probe
        if (view != null) {
            main.postDelayed({
                try {
                    wm?.removeView(view)
                } catch (_: Exception) {
                }
            }, 2500L)
        }
        return true
    }
}

/** A floating balloon carrying one shortcut. Screen-space, world units. */
class ShortcutBalloon(var shortcut: Shortcut, val slot: Int) {
    var x = 0f
    var y = 0f
    var anchorX = 0f
    var anchorY = 0f
    var phase = slot * 1.7f
    var squash = 0f
    var shake = 0f
    var rise = 0f
    var dragging = false
    val bounds = RectF()

    val size: Float
        get() = when (shortcut.size) {
            "s" -> 0.75f
            "l" -> 1.3f
            else -> 1f
        }

    fun update(dt: Float, t: Float) {
        phase += dt
        if (dragging) {
            x = anchorX
            y = anchorY
            squash = approach(squash, 0.4f, 6f, dt)
            return
        }
        val drift = if (shortcut.motion == "still") 0f else 55f
        x = anchorX + sin(phase * 0.23f + slot) * drift
        y = anchorY + sin(phase * 0.9f + slot * 2f) * 10f + cos(phase * 0.31f) * (drift * 0.2f) - rise
        squash = approach(squash, 0f, 6f, dt)
        shake = approach(shake, 0f, 4f, dt)
        rise = approach(rise, 0f, 1.2f, dt)
    }
}

/** Draws the balloon shapes. */
class BalloonPainter {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
    }
    private val path = Path()
    private val dst = RectF()

    fun draw(c: Canvas, b: ShortcutBalloon, showLabel: Boolean, t: Float, night: Float) {
        val s = b.size
        val col = Shortcut.colorOf(b.shortcut.color)
        c.save()
        c.translate(b.x + sin(t * 40f) * 8f * b.shake, b.y)
        c.scale(s * (1f + b.squash * 0.12f), s * (1f - b.squash * 0.1f))
        c.rotate(sin(b.phase * 0.7f + b.slot) * 4f)
        val iconCy: Float
        when (b.shortcut.type) {
            "hotair" -> iconCy = hotAir(c, col, t)
            "bubble" -> iconCy = bubble(c, t)
            "lantern" -> iconCy = lantern(c, col, t, night)
            "heart" -> iconCy = heart(c, col)
            else -> iconCy = party(c, col)
        }
        // The app's first letter in white
        val letter = b.shortcut.letter
        text.textSize = 76f
        text.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        text.color = withAlpha(hex(0xFF000000), if (b.shortcut.type == "bubble") 120 else 60)
        c.drawText(letter, 2f, iconCy + 28f, text)
        text.color = hex(0xFFFFFFFF)
        c.drawText(letter, 0f, iconCy + 26f, text)
        c.restore()
        b.bounds.set(b.x - 80f * s, b.y - 110f * s, b.x + 80f * s, b.y + 110f * s)
        if (showLabel) {
            val label = b.shortcut.label.ifBlank { defaultLabel(b.shortcut) }
            text.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            text.textSize = 30f
            text.color = withAlpha(hex(0xFF000000), 90)
            c.drawText(label, b.x + 2f, b.y + 150f * s + 2f, text)
            text.color = hex(0xFFFFFFFF)
            c.drawText(label, b.x, b.y + 150f * s, text)
        }
    }

    private fun defaultLabel(s: Shortcut) = when (s.action) {
        "dial" -> "Phone"
        "whatsapp" -> "WhatsApp"
        else -> "App"
    }

    private fun party(c: Canvas, col: Int): Float {
        line.color = withAlpha(hex(0xFFFFFFFF), 170)
        line.strokeWidth = 2.5f
        path.reset()
        path.moveTo(0f, 72f)
        path.cubicTo(-14f, 100f, 14f, 120f, -4f, 150f)
        c.drawPath(path, line)
        fill.color = col
        c.drawOval(-58f, -70f, 58f, 68f, fill)
        path.reset()
        path.moveTo(-7f, 74f); path.lineTo(7f, 74f); path.lineTo(0f, 64f); path.close()
        fill.color = lerpColor(col, hex(0xFF000000), 0.25f)
        c.drawPath(path, fill)
        fill.color = withAlpha(hex(0xFFFFFFFF), 90)
        c.drawOval(-40f, -54f, -14f, -16f, fill)
        return 0f
    }

    private fun heart(c: Canvas, col: Int): Float {
        line.color = withAlpha(hex(0xFFFFFFFF), 170)
        line.strokeWidth = 2.5f
        c.drawLine(0f, 62f, 4f, 150f, line)
        path.reset()
        path.moveTo(0f, 62f)
        path.cubicTo(-90f, 0f, -70f, -78f, 0f, -38f)
        path.cubicTo(70f, -78f, 90f, 0f, 0f, 62f)
        path.close()
        fill.color = col
        c.drawPath(path, fill)
        fill.color = withAlpha(hex(0xFFFFFFFF), 80)
        c.drawOval(-52f, -46f, -26f, -18f, fill)
        return -6f
    }

    private fun hotAir(c: Canvas, col: Int, t: Float): Float {
        // Ropes and basket
        line.color = hex(0xFF5A4636)
        line.strokeWidth = 2f
        c.drawLine(-26f, 52f, -16f, 86f, line)
        c.drawLine(26f, 52f, 16f, 86f, line)
        fill.color = hex(0xFF9A6A3E)
        c.drawRoundRect(-20f, 84f, 20f, 112f, 4f, 4f, fill)
        fill.color = hex(0xFF7A5230)
        c.drawRect(-20f, 84f, 20f, 90f, fill)
        // Envelope
        path.reset()
        path.moveTo(-28f, 54f)
        path.cubicTo(-90f, 0f, -82f, -96f, 0f, -98f)
        path.cubicTo(82f, -96f, 90f, 0f, 28f, 54f)
        path.close()
        fill.color = col
        c.drawPath(path, fill)
        c.save()
        c.clipPath(path)
        fill.color = withAlpha(hex(0xFFFFFFFF), 230)
        for (i in -2..2 step 2) {
            path.reset()
            val cx = i * 22f
            path.moveTo(cx - 9f, -100f)
            path.cubicTo(cx * 1.6f - 9f, -40f, cx * 1.4f - 6f, 20f, cx * 0.4f - 4f, 56f)
            path.lineTo(cx * 0.4f + 4f, 56f)
            path.cubicTo(cx * 1.4f + 6f, 20f, cx * 1.6f + 9f, -40f, cx + 9f, -100f)
            path.close()
            c.drawPath(path, fill)
        }
        c.restore()
        fill.color = lerpColor(col, hex(0xFF000000), 0.3f)
        c.drawRect(-28f, 50f, 28f, 58f, fill)
        return -26f
    }

    private fun bubble(c: Canvas, t: Float): Float {
        fill.color = withAlpha(hex(0xFFE8F4FF), 40)
        c.drawCircle(0f, 0f, 70f, fill)
        line.strokeWidth = 3f
        line.color = withAlpha(hex(0xFFFFFFFF), 150)
        c.drawCircle(0f, 0f, 70f, line)
        val hues = intArrayOf(hex(0xFFFF8FB1), hex(0xFFFFE27A), hex(0xFF8FE3B0), hex(0xFF8CC8FF), hex(0xFFC59BFF))
        line.strokeWidth = 4f
        for ((i, h) in hues.withIndex()) {
            line.color = withAlpha(h, 120)
            val a = t * 0.6f + i * 1.25f
            c.drawLine(cos(a) * 62f, sin(a) * 62f, cos(a + 0.35f) * 62f, sin(a + 0.35f) * 62f, line)
        }
        fill.color = withAlpha(hex(0xFFFFFFFF), 200)
        c.drawOval(-44f, -50f, -22f, -34f, fill)
        return 0f
    }

    private fun lantern(c: Canvas, col: Int, t: Float, night: Float): Float {
        val glow = lerpColor(col, hex(0xFFFFC46A), 0.55f)
        fill.color = withAlpha(glow, (25 + 70 * night).toInt())
        c.drawCircle(0f, 0f, 92f, fill)
        path.reset()
        path.moveTo(-38f, -70f); path.lineTo(38f, -70f); path.lineTo(52f, 62f); path.lineTo(-52f, 62f); path.close()
        fill.color = glow
        c.drawPath(path, fill)
        fill.color = withAlpha(hex(0xFFFFFFFF), 70)
        path.reset()
        path.moveTo(-30f, -64f); path.lineTo(-10f, -64f); path.lineTo(-14f, 56f); path.lineTo(-42f, 56f); path.close()
        c.drawPath(path, fill)
        fill.color = hex(0xFFFFF0B0)
        c.drawCircle(0f, 70f + sin(t * 12f) * 1.5f, 6f, fill)
        return -4f
    }

    private fun glyph(c: Canvas, action: String, cy: Float) {
        if (action == "dial") {
            fill.color = hex(0xFF2FA85A)
            c.drawCircle(0f, cy, 28f, fill)
            line.color = hex(0xFFFFFFFF)
            line.strokeWidth = 7f
            path.reset()
            path.moveTo(-13f, cy - 12f)
            path.cubicTo(-14f, cy + 2f, -2f, cy + 14f, 12f, cy + 13f)
            c.drawPath(path, line)
            fill.color = hex(0xFFFFFFFF)
            c.drawCircle(-13f, cy - 14f, 5f, fill)
            c.drawCircle(14f, cy + 13f, 5f, fill)
        } else {
            fill.color = hex(0xFF25D366)
            c.drawCircle(0f, cy, 28f, fill)
            fill.color = hex(0xFFFFFFFF)
            c.drawCircle(0f, cy - 2f, 15f, fill)
            path.reset()
            path.moveTo(-12f, cy + 6f); path.lineTo(-18f, cy + 18f); path.lineTo(-4f, cy + 12f); path.close()
            c.drawPath(path, fill)
        }
    }
}
