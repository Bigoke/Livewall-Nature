package za.co.houtenhuiz.taxilive

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

enum class VType(val w: Float, val l: Float) {
    CAR(108f, 212f),
    MINIBUS(122f, 286f),
    TRUCK(138f, 470f),
    MOTORBIKE(46f, 118f),
    BICYCLE(36f, 100f),
    TAXI(112f, 226f)
}

/** Someone thrown off a bike or motorbike. Always cartoonish: they end up sitting dazed. */
class Rider(var x: Float, var wy: Double, var vx: Float, var vy: Float, val helmet: Int, val shirt: Int) {
    var angle = 0f
    var spin = 0f
    var dazed = 0f
    var stood = false
    var splat = false
    var trail = 0f
}

class Vehicle(val type: VType, var lane: Int, var x: Float, var wy: Double, var v: Float, val color: Int, val seed: Int) {
    var w = type.w
    var l = type.l
    var cruise = v
    var heading = if (v < 0f) 0f else PI.toFloat()
    var targetX = x
    var crashed = false
    var vx = 0f
    var spin = 0f
    var damage = 0f
    var dentX = 0f        // impact side in local space: -1 left, 1 right
    var dentY = 0f        // -1 front, 1 rear
    var smoke = 0f
    var hazardT = 0f
    var rider: Rider? = null
    var fallen = false
    var nearCd = 0f
    var dodge = 0f
    var laneChangeCd = 2f
    var honk = 0f
    var cargoSpilled = false
    var roll = 0f          // sideways roll after a big hit (radians)
    var rollV = 0f
    var rollTo = 0f
    val riderHelmet: Int
    val riderShirt: Int

    init {
        val r = Random(seed)
        riderHelmet = HELMETS[r.nextInt(HELMETS.size)]
        riderShirt = SHIRTS[r.nextInt(SHIRTS.size)]
    }

    val radius: Float get() = w * 0.48f
    val oncoming: Boolean get() = cruise > 0f

    /** Centres of the collision circles along the body. */
    fun circle(i: Int, out: FloatArray) {
        val n = circleCount()
        val k = if (n == 1) 0f else (i / (n - 1f)) * 2f - 1f
        val off = (l / 2f - w / 2f) * k
        out[0] = x + sin(heading) * off
        out[1] = (wy - cos(heading) * off).toFloat()
    }

    fun circleCount(): Int = when {
        l > w * 3f -> 5
        l > w * 1.5f -> 3
        else -> 1
    }

    companion object {
        val CAR_COLORS = intArrayOf(
            hex(0xFFC8352E), hex(0xFF2F6DB5), hex(0xFFEDEDEA), hex(0xFFA9ADB2), hex(0xFF2A2C30),
            hex(0xFF2E7D5B), hex(0xFF1F8A8A), hex(0xFFE07A2A), hex(0xFF7A2335), hex(0xFF5B6E8C)
        )
        val HELMETS = intArrayOf(hex(0xFFE53935), hex(0xFF1E88E5), hex(0xFF212121), hex(0xFFFDD835), hex(0xFFF5F5F5))
        val SHIRTS = intArrayOf(hex(0xFF3949AB), hex(0xFF00897B), hex(0xFF6D4C41), hex(0xFFD81B60), hex(0xFF546E7A))
    }
}

/** Top-down drawings of every vehicle type. Vehicles face up (negative y) in local space. */
class VehiclePainter {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }
    private val path = Path()

    fun shadow(c: Canvas, v: Vehicle, sx: Float, sy: Float) {
        c.save()
        c.translate(sx + 7f, sy + 11f)
        c.rotate(Math.toDegrees(v.heading.toDouble()).toFloat())
        fill.color = withAlpha(hex(0xFF000000), 70)
        val w = if (v.fallen) v.w * 2f else v.w
        c.drawRoundRect(-w / 2f, -v.l / 2f, w / 2f, v.l / 2f, w * 0.35f, w * 0.35f, fill)
        c.restore()
    }

    fun draw(c: Canvas, v: Vehicle, sx: Float, sy: Float, t: Float, wet: Float) {
        c.save()
        c.translate(sx, sy)
        c.rotate(Math.toDegrees(v.heading.toDouble()).toFloat())
        when (v.type) {
            VType.CAR -> car(c, v.w, v.l, v.color, v, t)
            VType.TAXI -> taxi(c, v.w, v.l, t, 0f)
            VType.MINIBUS -> minibus(c, v, t)
            VType.TRUCK -> truck(c, v, t)
            VType.MOTORBIKE -> bike(c, v, motor = true)
            VType.BICYCLE -> bike(c, v, motor = false)
        }
        c.restore()
    }

    private fun wheels(c: Canvas, w: Float, l: Float, k: Float = 0.3f) {
        fill.color = hex(0xFF151515)
        val tw = 16f
        val tl = l * 0.16f
        for (sx in floatArrayOf(-1f, 1f)) for (sy in floatArrayOf(-1f, 1f)) {
            val cx = sx * (w / 2f - 4f)
            val cy = sy * l * k
            c.drawRoundRect(cx - tw / 2f, cy - tl / 2f, cx + tw / 2f, cy + tl / 2f, 4f, 4f, fill)
        }
    }

    fun car(c: Canvas, w: Float, l: Float, color: Int, v: Vehicle?, t: Float) {
        wheels(c, w, l)
        val r = w * 0.32f
        fill.color = lerpColor(color, hex(0xFF000000), 0.25f)
        c.drawRoundRect(-w / 2f, -l / 2f, w / 2f, l / 2f, r, r, fill)
        fill.color = color
        c.drawRoundRect(-w / 2f + 3f, -l / 2f + 2f, w / 2f - 3f, l / 2f - 3f, r, r, fill)
        // Light from the upper left
        fill.color = withAlpha(hex(0xFFFFFFFF), 40)
        c.drawRoundRect(-w / 2f + 6f, -l / 2f + 8f, -w * 0.05f, l / 2f - 10f, r * 0.8f, r * 0.8f, fill)
        // Windscreens
        fill.color = hex(0xFF26323C)
        path.reset()
        path.moveTo(-w * 0.40f, -l * 0.18f); path.lineTo(w * 0.40f, -l * 0.18f)
        path.lineTo(w * 0.34f, -l * 0.04f); path.lineTo(-w * 0.34f, -l * 0.04f); path.close()
        c.drawPath(path, fill)
        path.reset()
        path.moveTo(-w * 0.34f, l * 0.26f); path.lineTo(w * 0.34f, l * 0.26f)
        path.lineTo(w * 0.38f, l * 0.36f); path.lineTo(-w * 0.38f, l * 0.36f); path.close()
        c.drawPath(path, fill)
        // Roof
        fill.color = lerpColor(color, hex(0xFFFFFFFF), 0.08f)
        c.drawRoundRect(-w * 0.36f, -l * 0.04f, w * 0.36f, l * 0.26f, 10f, 10f, fill)
        fill.color = withAlpha(hex(0xFFFFFFFF), 70)
        c.drawRect(-w * 0.30f, -l * 0.16f, -w * 0.1f, -l * 0.08f, fill)
        // Mirrors
        fill.color = lerpColor(color, hex(0xFF000000), 0.3f)
        c.drawOval(-w / 2f - 8f, -l * 0.13f, -w / 2f + 2f, -l * 0.08f, fill)
        c.drawOval(w / 2f - 2f, -l * 0.13f, w / 2f + 8f, -l * 0.08f, fill)
        // Lights
        fill.color = hex(0xFFFFF4C2)
        c.drawRoundRect(-w * 0.44f, -l / 2f + 2f, -w * 0.22f, -l / 2f + 10f, 3f, 3f, fill)
        c.drawRoundRect(w * 0.22f, -l / 2f + 2f, w * 0.44f, -l / 2f + 10f, 3f, 3f, fill)
        fill.color = hex(0xFFB3141B)
        c.drawRoundRect(-w * 0.44f, l / 2f - 10f, -w * 0.24f, l / 2f - 3f, 3f, 3f, fill)
        c.drawRoundRect(w * 0.24f, l / 2f - 10f, w * 0.44f, l / 2f - 3f, 3f, 3f, fill)
        if (v != null && v.damage > 0f) damage(c, v, w, l, t)
    }

    private fun damage(c: Canvas, v: Vehicle, w: Float, l: Float, t: Float) {
        val d = v.damage.coerceAtMost(1f)
        // Crumpled corner
        val cx = v.dentX * w / 2f
        val cy = v.dentY * l / 2f * 0.85f
        fill.color = withAlpha(hex(0xFF1A1A1A), (120 * d).toInt())
        path.reset()
        path.moveTo(cx, cy - 40f * d)
        path.lineTo(cx - v.dentX * 22f * d, cy - 18f * d)
        path.lineTo(cx - v.dentX * 34f * d, cy + 4f)
        path.lineTo(cx - v.dentX * 18f * d, cy + 26f * d)
        path.lineTo(cx, cy + 40f * d)
        path.close()
        c.drawPath(path, fill)
        line.color = withAlpha(hex(0xFF0E0E0E), (160 * d).toInt())
        line.strokeWidth = 2.5f
        c.drawLine(cx - v.dentX * 10f, cy - 30f * d, cx - v.dentX * 40f * d, cy + 10f, line)
        // Cracked windscreen
        line.color = withAlpha(hex(0xFFE8F4FF), 200)
        line.strokeWidth = 1.6f
        val wx = 0f
        val wy = -l * 0.11f
        for (k in 0 until 6) {
            val a = k * 1.05f + v.seed
            c.drawLine(wx, wy, wx + cos(a) * w * 0.3f, wy + sin(a) * l * 0.06f, line)
        }
        // Airbag
        fill.color = withAlpha(hex(0xFFF5F5F0), 230)
        c.drawCircle(-w * 0.16f, -l * 0.08f, 13f, fill)
        // Hazard lights
        if (sin(v.hazardT * 9f) > 0f) {
            fill.color = hex(0xFFFFA726)
            for (sx in floatArrayOf(-1f, 1f)) for (sy in floatArrayOf(-1f, 1f)) c.drawCircle(sx * w * 0.42f, sy * (l / 2f - 8f), 6f, fill)
        }
    }

    fun taxi(c: Canvas, w: Float, l: Float, t: Float, arm: Float) {
        car(c, w, l, hex(0xFFFFC21A), null, t)
        // Checker band along both sides
        val sq = 10f
        for (side in floatArrayOf(-1f, 1f)) {
            var y = -l * 0.14f
            var k = 0
            while (y < l * 0.24f) {
                fill.color = if (k % 2 == 0) hex(0xFF111111) else hex(0xFFF8F8F2)
                val x0 = side * (w / 2f - 3f) - (if (side > 0) sq else 0f)
                c.drawRect(x0, y, x0 + sq, y + sq, fill)
                fill.color = if (k % 2 == 0) hex(0xFFF8F8F2) else hex(0xFF111111)
                val x1 = x0 - side * sq
                c.drawRect(x1, y, x1 + sq, y + sq, fill)
                y += sq
                k++
            }
        }
        // Roof sign
        fill.color = hex(0xFF1A1A1A)
        c.drawRoundRect(-w * 0.26f, l * 0.03f, w * 0.26f, l * 0.14f, 5f, 5f, fill)
        text.textSize = 17f
        text.color = hex(0xFFFFE066)
        c.drawText("TAXI", 0f, l * 0.03f + 18f, text)
        // Driver's arm out of the window, waving
        if (arm > 0.02f) {
            fill.color = hex(0xFF5D3A26)
            val ax = -w / 2f - 6f - 18f * arm
            val ay = -l * 0.02f + sin(t * 22f) * 10f * arm
            line.color = hex(0xFF5D3A26)
            line.strokeWidth = 9f
            c.drawLine(-w / 2f + 4f, -l * 0.02f, ax, ay, line)
            c.drawCircle(ax - 4f, ay, 7f, fill)
        }
    }

    private fun minibus(c: Canvas, v: Vehicle, t: Float) {
        val w = v.w
        val l = v.l
        wheels(c, w, l, 0.33f)
        fill.color = hex(0xFFD8D8D2)
        c.drawRoundRect(-w / 2f, -l / 2f, w / 2f, l / 2f, 22f, 22f, fill)
        fill.color = hex(0xFFF2F2EE)
        c.drawRoundRect(-w / 2f + 3f, -l / 2f + 2f, w / 2f - 3f, l / 2f - 3f, 22f, 22f, fill)
        fill.color = hex(0xFF26323C)
        c.drawRoundRect(-w * 0.40f, -l / 2f + 18f, w * 0.40f, -l / 2f + 44f, 8f, 8f, fill)
        // Roof rack and luggage
        line.color = hex(0xFF8A8A8A)
        line.strokeWidth = 3f
        c.drawRoundRect(-w * 0.36f, -l * 0.2f, w * 0.36f, l * 0.38f, 6f, 6f, line)
        for (k in 0 until 6) c.drawLine(-w * 0.36f, -l * 0.2f + k * l * 0.1f, w * 0.36f, -l * 0.2f + k * l * 0.1f, line)
        fill.color = v.color
        c.drawRoundRect(-w * 0.28f, -l * 0.1f, w * 0.05f, l * 0.06f, 4f, 4f, fill)
        fill.color = hex(0xFF5D4037)
        c.drawRoundRect(w * 0.0f, l * 0.12f, w * 0.3f, l * 0.3f, 4f, 4f, fill)
        // Stripe
        fill.color = v.color
        c.drawRect(-w / 2f + 3f, l * 0.05f, -w / 2f + 9f, l * 0.45f, fill)
        c.drawRect(w / 2f - 9f, l * 0.05f, w / 2f - 3f, l * 0.45f, fill)
        fill.color = hex(0xFFFFF4C2)
        c.drawRoundRect(-w * 0.44f, -l / 2f + 2f, -w * 0.24f, -l / 2f + 9f, 3f, 3f, fill)
        c.drawRoundRect(w * 0.24f, -l / 2f + 2f, w * 0.44f, -l / 2f + 9f, 3f, 3f, fill)
        fill.color = hex(0xFFB3141B)
        c.drawRect(-w * 0.44f, l / 2f - 8f, -w * 0.26f, l / 2f - 3f, fill)
        c.drawRect(w * 0.26f, l / 2f - 8f, w * 0.44f, l / 2f - 3f, fill)
        if (v.damage > 0f) damage(c, v, w, l, t)
    }

    private fun truck(c: Canvas, v: Vehicle, t: Float) {
        val w = v.w
        val l = v.l
        fill.color = hex(0xFF151515)
        for (sy in floatArrayOf(-0.38f, 0.18f, 0.3f, 0.42f)) for (sx in floatArrayOf(-1f, 1f)) {
            c.drawRoundRect(sx * (w / 2f - 4f) - 9f, sy * l - 18f, sx * (w / 2f - 4f) + 9f, sy * l + 18f, 4f, 4f, fill)
        }
        // Cab
        fill.color = lerpColor(v.color, hex(0xFF000000), 0.2f)
        c.drawRoundRect(-w / 2f + 6f, -l / 2f, w / 2f - 6f, -l / 2f + 110f, 16f, 16f, fill)
        fill.color = v.color
        c.drawRoundRect(-w / 2f + 9f, -l / 2f + 2f, w / 2f - 9f, -l / 2f + 104f, 14f, 14f, fill)
        fill.color = hex(0xFF26323C)
        c.drawRoundRect(-w * 0.38f, -l / 2f + 10f, w * 0.38f, -l / 2f + 30f, 6f, 6f, fill)
        // Cargo box with roof ribs
        fill.color = hex(0xFFB9BCC0)
        c.drawRoundRect(-w / 2f, -l / 2f + 116f, w / 2f, l / 2f, 6f, 6f, fill)
        fill.color = hex(0xFFCED1D4)
        c.drawRect(-w / 2f + 4f, -l / 2f + 120f, w / 2f - 4f, l / 2f - 4f, fill)
        line.color = hex(0xFFA5A8AC)
        line.strokeWidth = 2f
        var y = -l / 2f + 140f
        while (y < l / 2f - 6f) {
            c.drawLine(-w / 2f + 4f, y, w / 2f - 4f, y, line)
            y += 26f
        }
        text.textSize = 22f
        text.color = hex(0xFF8A8D91)
        c.save()
        c.rotate(90f)
        c.drawText("HOUTENHUIZ FREIGHT", 60f, 8f, text)
        c.restore()
        if (v.cargoSpilled) {
            fill.color = hex(0xFF2A2A2A)
            c.drawRect(-w / 2f + 10f, l / 2f - 60f, w / 2f - 10f, l / 2f - 4f, fill)
        }
        if (v.damage > 0f) damage(c, v, w, l * 0.3f, t)
    }

    private fun bike(c: Canvas, v: Vehicle, motor: Boolean) {
        val l = v.l
        if (v.fallen) {
            // Lying on its side, sliding
            c.rotate(90f)
        }
        fill.color = hex(0xFF161616)
        c.drawRoundRect(-5f, -l / 2f, 5f, -l / 2f + 28f, 5f, 5f, fill)
        c.drawRoundRect(-5f, l / 2f - 28f, 5f, l / 2f, 5f, 5f, fill)
        if (motor) {
            fill.color = v.color
            c.drawRoundRect(-14f, -l * 0.24f, 14f, l * 0.26f, 10f, 10f, fill)
            fill.color = hex(0xFF333333)
            c.drawRoundRect(-10f, l * 0.02f, 10f, l * 0.26f, 6f, 6f, fill)
        } else {
            line.color = v.color
            line.strokeWidth = 4f
            c.drawLine(0f, -l / 2f + 14f, 0f, l / 2f - 14f, line)
        }
        // Handlebar
        line.color = hex(0xFF2A2A2A)
        line.strokeWidth = 4f
        c.drawLine(-22f, -l * 0.3f, 22f, -l * 0.3f, line)
        if (!v.fallen && v.rider == null) riderOnBike(c, v, l)
    }

    private fun riderOnBike(c: Canvas, v: Vehicle, l: Float) {
        // Shoulders, arms and helmet seen from above
        fill.color = v.riderShirt
        c.drawOval(-21f, -l * 0.06f, 21f, l * 0.14f, fill)
        line.color = v.riderShirt
        line.strokeWidth = 8f
        c.drawLine(-17f, -l * 0.02f, -21f, -l * 0.28f, line)
        c.drawLine(17f, -l * 0.02f, 21f, -l * 0.28f, line)
        fill.color = v.riderHelmet
        c.drawCircle(0f, -l * 0.05f, 13f, fill)
        fill.color = withAlpha(hex(0xFFFFFFFF), 80)
        c.drawCircle(-4f, -l * 0.08f, 5f, fill)
    }

    fun rider(c: Canvas, r: Rider, sx: Float, sy: Float, t: Float) {
        c.save()
        c.translate(sx, sy)
        c.rotate(Math.toDegrees(r.angle.toDouble()).toFloat())
        // Limbs out like a starfish, then sitting up
        line.color = hex(0xFF2E3440)
        line.strokeWidth = 9f
        val sit = if (r.stood) 1f else clamp01(r.dazed / 1.5f)
        val spread = lerp(1f, 0.35f, sit)
        c.drawLine(-6f, 14f, -22f * spread - 4f, 40f, line)
        c.drawLine(6f, 14f, 22f * spread + 4f, 40f, line)
        line.color = r.shirt
        line.strokeWidth = 8f
        c.drawLine(-14f, -4f, -34f * spread, -12f + 20f * sit, line)
        c.drawLine(14f, -4f, 34f * spread, -12f + 20f * sit, line)
        fill.color = r.shirt
        c.drawOval(-17f, -10f, 17f, 18f, fill)
        fill.color = r.helmet
        c.drawCircle(0f, -14f, 12f, fill)
        c.restore()
        // Dizzy stars
        if (r.dazed > 0.5f && !r.stood) {
            fill.color = hex(0xFFFFE066)
            for (k in 0 until 3) {
                val a = t * 4f + k * 2.1f
                star(c, sx + cos(a) * 26f, sy - 30f + sin(a) * 9f, 6f)
            }
        }
    }

    private fun star(c: Canvas, x: Float, y: Float, r: Float) {
        path.reset()
        for (i in 0 until 10) {
            val a = -PI.toFloat() / 2f + i * PI.toFloat() / 5f
            val rr = if (i % 2 == 0) r else r * 0.45f
            if (i == 0) path.moveTo(x + cos(a) * rr, y + sin(a) * rr) else path.lineTo(x + cos(a) * rr, y + sin(a) * rr)
        }
        path.close()
        c.drawPath(path, fill)
    }

    fun bubble(c: Canvas, msg: String, x: Float, y: Float, alpha: Float, accent: Int) {
        text.textSize = 30f
        text.typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        val w = text.measureText(msg) + 28f
        val a = (alpha * 255f).toInt()
        fill.color = withAlpha(hex(0xFFFFFFFF), (a * 0.95f).toInt())
        c.drawRoundRect(x - w / 2f, y - 26f, x + w / 2f, y + 16f, 18f, 18f, fill)
        path.reset()
        path.moveTo(x - 8f, y + 14f); path.lineTo(x + 2f, y + 30f); path.lineTo(x + 10f, y + 14f); path.close()
        c.drawPath(path, fill)
        line.color = withAlpha(hex(0xFF1A1A1A), a)
        line.strokeWidth = 3f
        c.drawRoundRect(x - w / 2f, y - 26f, x + w / 2f, y + 16f, 18f, 18f, line)
        text.color = withAlpha(accent, a)
        c.drawText(msg, x, y + 4f, text)
        text.typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }
}
