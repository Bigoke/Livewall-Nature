package za.co.houtenhuiz.windvale

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
}
private val path = Path()

// ====================================================================== Old man on a bicycle

/** An old man pedalling an old bicycle across the meadow. Push him and he speeds up; push too much and he topples. */
class Cyclist {
    var active = false
    var x = 0.0
    var y = 0f
    var dir = 1f
    var speed = 0f
    private val cruise = 68f
    var pedal = 0f
    var wheel = 0f
    var wobble = 0f
    var pushes = 0
    private var pushTimer = 0f
    var fallTimer = 0f
    var cooldown = 12f
    val bounds = RectF()
    private val rnd = Random(77)

    fun start(screenX: Float, worldX: Double, direction: Float) {
        active = true
        dir = direction
        x = worldX + screenX
        speed = cruise
        pushes = 0
        fallTimer = 0f
    }

    /** Returns true when this push knocks him over. */
    fun push(fromScreenX: Float, screenX: Float): Boolean {
        if (fallTimer > 0f) return false
        val shove = if (fromScreenX < screenX) 1f else -1f
        // Pushed from behind he speeds up; from the front he brakes hard and wobbles
        speed += if (shove == dir) 150f else -60f
        wobble = 1f
        pushes++
        pushTimer = 2.5f
        if (pushes >= 3) {
            fallTimer = 3f
            pushes = 0
            return true
        }
        return false
    }

    fun update(dt: Float) {
        if (!active) {
            cooldown -= dt
            return
        }
        pushTimer -= dt
        if (pushTimer <= 0f) pushes = 0
        if (fallTimer > 0f) {
            fallTimer -= dt
            speed = approach(speed, 0f, 5f, dt)
        } else {
            speed = approach(speed, cruise, 0.7f, dt)
        }
        speed = speed.coerceIn(-30f, 320f)
        x += (dir * speed * dt).toDouble()
        pedal += speed * dt * 0.07f
        wheel += speed * dt / 30f
        wobble = approach(wobble, 0f, 1.4f, dt)
    }

    /** Lean angle in degrees while falling over and getting back up. */
    private fun fallAngle(): Float {
        if (fallTimer <= 0f) return 0f
        val e = 3f - fallTimer // elapsed
        return when {
            e < 0.45f -> 78f * smoothstep(0f, 0.45f, e)
            e < 2.1f -> 78f
            else -> 78f * (1f - smoothstep(2.1f, 3f, e))
        }
    }

    fun draw(c: Canvas, sx: Float, t: Float, s: Float) {
        c.save()
        c.translate(sx, y)
        c.scale(dir * s, s)
        val lean = sin(t * 13f) * wobble * 7f + fallAngle()
        c.rotate(lean, 40f, 0f)
        val trousers = hex(0xFF3B3D47)
        val jacket = hex(0xFF7A6447)
        val skin = hex(0xFFE2B48C)
        val frame = hex(0xFF7A2E26)

        val bbx = 0f; val bby = -30f
        val crank = 11f
        val pa = pedal
        val nearPx = bbx + cos(pa) * crank; val nearPy = bby + sin(pa) * crank
        val farPx = bbx + cos(pa + PI_F) * crank; val farPy = bby + sin(pa + PI_F) * crank
        val hipX = -12f; val hipY = -84f

        // Far leg
        leg(c, hipX, hipY, farPx, farPy, lerpColor(trousers, hex(0xFF000000), 0.3f))
        // Wheels
        wheelAt(c, -42f, -30f)
        wheelAt(c, 44f, -30f)
        // Frame
        line.color = frame
        line.strokeWidth = 4.5f
        c.drawLine(-42f, -30f, bbx, bby, line)
        c.drawLine(bbx, bby, -14f, -76f, line)
        c.drawLine(-42f, -30f, -14f, -76f, line)
        c.drawLine(-14f, -76f, 32f, -72f, line)
        c.drawLine(bbx, bby, 32f, -72f, line)
        c.drawLine(32f, -72f, 44f, -30f, line)
        // Mudguards
        line.color = hex(0xFF2E2E2E)
        line.strokeWidth = 2.5f
        c.drawArc(-76f, -64f, -8f, 4f, 190f, 110f, false, line)
        // Handlebar
        line.color = hex(0xFF3A3A3A)
        line.strokeWidth = 3.5f
        path.reset()
        path.moveTo(32f, -72f); path.lineTo(31f, -86f); path.quadTo(26f, -92f, 18f, -90f)
        c.drawPath(path, line)
        // Basket with bread and flowers
        fill.color = hex(0xFFB08850)
        c.drawRoundRect(38f, -86f, 64f, -68f, 3f, 3f, fill)
        line.color = hex(0xFF8C6838)
        line.strokeWidth = 1.5f
        for (k in 0 until 4) c.drawLine(40f + k * 7f, -86f, 40f + k * 7f, -68f, line)
        fill.color = hex(0xFFD9A55A)
        c.drawRoundRect(40f, -96f, 58f, -86f, 5f, 5f, fill)
        fill.color = hex(0xFFE86A8A)
        c.drawCircle(60f, -92f, 3.5f, fill)
        fill.color = hex(0xFFF2D34A)
        c.drawCircle(56f, -97f, 3f, fill)
        // Seat
        fill.color = hex(0xFF3E2A1C)
        c.drawRoundRect(-24f, -82f, -4f, -76f, 3f, 3f, fill)
        // Crank
        line.color = hex(0xFF555555)
        line.strokeWidth = 3f
        c.drawLine(farPx, farPy, nearPx, nearPy, line)
        fill.color = hex(0xFF444444)
        c.drawCircle(bbx, bby, 6f, fill)

        // Body
        line.color = jacket
        line.strokeWidth = 18f
        c.drawLine(hipX, hipY, 4f, -120f, line)
        // Near leg
        leg(c, hipX, hipY, nearPx, nearPy, trousers)
        // Arm
        line.color = lerpColor(jacket, hex(0xFF000000), 0.12f)
        line.strokeWidth = 7.5f
        path.reset()
        path.moveTo(6f, -116f); path.lineTo(18f, -100f); path.lineTo(20f, -90f)
        c.drawPath(path, line)
        fill.color = skin
        c.drawCircle(20f, -89f, 3.8f, fill)
        // Head, white beard, flat cap
        fill.color = skin
        c.drawCircle(10f, -134f, 10.5f, fill)
        fill.color = hex(0xFFEDEAE3)
        path.reset()
        path.moveTo(2f, -132f); path.quadTo(8f, -116f, 20f, -128f); path.lineTo(16f, -132f); path.close()
        c.drawPath(path, fill)
        fill.color = hex(0xFFC48A6A)
        c.drawCircle(20f, -136f, 2.6f, fill)
        fill.color = hex(0xFF2A2A2A)
        c.drawCircle(14f, -138f, 1.6f, fill)
        fill.color = hex(0xFF4A4A52)
        path.reset()
        path.moveTo(-2f, -138f); path.quadTo(6f, -152f, 18f, -142f); path.lineTo(26f, -140f); path.lineTo(18f, -139f); path.close()
        c.drawPath(path, fill)
        c.restore()
        bounds.set(sx - 80f * s, y - 160f * s, sx + 80f * s, y + 6f)
    }

    private fun wheelAt(c: Canvas, cx: Float, cy: Float) {
        line.color = hex(0xFF262626)
        line.strokeWidth = 4f
        c.drawCircle(cx, cy, 28f, line)
        line.color = hex(0xFFB9B9B4)
        line.strokeWidth = 1.2f
        for (k in 0 until 8) {
            val a = wheel + k * PI_F / 4f
            c.drawLine(cx, cy, cx + cos(a) * 26f, cy + sin(a) * 26f, line)
        }
        fill.color = hex(0xFF555555)
        c.drawCircle(cx, cy, 3f, fill)
    }

    private fun leg(c: Canvas, hx: Float, hy: Float, fx: Float, fy: Float, color: Int) {
        val l = 32f
        var dx = fx - hx
        var dy = fy - hy
        var d = hypot(dx, dy)
        if (d > 2f * l - 0.5f) {
            dx *= (2f * l - 0.5f) / d; dy *= (2f * l - 0.5f) / d; d = 2f * l - 0.5f
        }
        val base = atan2(dy, dx)
        val a = acos((d / (2f * l)).coerceIn(-1f, 1f))
        val k1x = hx + cos(base - a) * l; val k1y = hy + sin(base - a) * l
        val k2x = hx + cos(base + a) * l; val k2y = hy + sin(base + a) * l
        val (kx, ky) = if (k1x > k2x) k1x to k1y else k2x to k2y
        line.color = color
        line.strokeWidth = 9f
        c.drawLine(hx, hy, kx, ky, line)
        line.strokeWidth = 7.5f
        c.drawLine(kx, ky, hx + dx, hy + dy, line)
        fill.color = hex(0xFF2B1D14)
        c.drawRoundRect(hx + dx - 5f, hy + dy - 3f, hx + dx + 9f, hy + dy + 3f, 2f, 2f, fill)
    }
}

// ====================================================================== Crocodile

class Crocodile {
    enum class State { HIDDEN, LURK, STALK, LUNGE, SINK, DIVE }

    var state = State.HIDDEN
    var timer = 25f
    var x = 0.0
    var y = 0f
    var dir = 1f
    var rise = 0f      // 0 submerged, 1 eyes and back showing, >1 head out of the water
    var jaw = 0f       // 0 closed, 1 wide open
    var swim = 0f
    var prey: Animal? = null
    var caught: Animal? = null
    val bounds = RectF()

    val visible: Boolean get() = state != State.HIDDEN && rise > 0.05f

    fun draw(c: Canvas, sx: Float, k: Float, t: Float) {
        if (state == State.HIDDEN && rise < 0.02f) {
            bounds.setEmpty()
            return
        }
        val back = hex(0xFF4A5A34)
        val dark = hex(0xFF36432A)
        val belly = hex(0xFF9A9660)
        val headUp = clamp01(rise - 1f)
        val lift = min(rise, 1f) * 13f + headUp * 22f
        val water = y
        // Faint body under the water
        c.save()
        c.clipRect(sx - 400f * k, water + 1f, sx + 400f * k, water + 200f)
        c.translate(sx, water + 16f - lift * 0.3f)
        c.scale(dir * k, k)
        fill.color = withAlpha(dark, 55)
        c.drawOval(-70f, -14f, 70f, 14f, fill)
        c.drawOval(50f, -8f, 150f, 6f, fill)
        path.reset(); path.moveTo(-70f, -8f); path.lineTo(-180f, sin(t * 2f) * 6f); path.lineTo(-70f, 8f); path.close()
        c.drawPath(path, fill)
        c.restore()

        // Above the water
        c.save()
        c.clipRect(sx - 400f * k, water - 300f, sx + 400f * k, water + 1.5f)
        c.translate(sx, water + 14f - lift)
        c.scale(dir * k, k)
        c.rotate(-24f * headUp, 60f, 0f)
        // Tail with ridge
        val wag = sin(swim * 2.4f) * 8f
        path.reset()
        path.moveTo(-60f, -10f); path.quadTo(-120f, -6f + wag * 0.5f, -185f, wag); path.quadTo(-120f, 4f + wag * 0.5f, -60f, 8f); path.close()
        fill.color = back
        c.drawPath(path, fill)
        // Body
        fill.color = back
        c.drawOval(-72f, -16f, 70f, 14f, fill)
        fill.color = belly
        c.drawOval(-50f, 4f, 60f, 16f, fill)
        // Scutes
        fill.color = dark
        var sxp = -170f
        while (sxp < 56f) {
            val by = if (sxp < -60f) -3f + wag * ((-60f - sxp) / 125f) - (sxp + 185f) * 0.03f else -15f + abs(sxp) * 0.02f
            path.reset(); path.moveTo(sxp - 5f, by + 2f); path.lineTo(sxp, by - 6f); path.lineTo(sxp + 5f, by + 2f); path.close()
            c.drawPath(path, fill)
            sxp += 13f
        }
        // Lower jaw
        fill.color = belly
        path.reset(); path.moveTo(56f, 2f); path.lineTo(150f, 0f); path.lineTo(150f, 6f); path.lineTo(58f, 10f); path.close()
        c.drawPath(path, fill)
        // Upper jaw, opens on a hinge
        c.save()
        c.rotate(-34f * jaw, 60f, 0f)
        if (jaw > 0.08f) {
            fill.color = hex(0xFFC9655A)
            path.reset(); path.moveTo(62f, 0f); path.lineTo(146f, 0f); path.lineTo(62f, 6f); path.close()
            c.drawPath(path, fill)
            fill.color = hex(0xFFF4F1E6)
            var tx = 70f
            while (tx < 144f) {
                path.reset(); path.moveTo(tx, 0f); path.lineTo(tx + 3f, 6f); path.lineTo(tx + 6f, 0f); path.close()
                c.drawPath(path, fill)
                tx += 10f
            }
        }
        fill.color = back
        path.reset(); path.moveTo(56f, -12f); path.quadTo(110f, -12f, 152f, -4f); path.lineTo(152f, 1f); path.lineTo(56f, 2f); path.close()
        c.drawPath(path, fill)
        // Eyes and nostrils
        fill.color = back
        c.drawCircle(72f, -14f, 7f, fill)
        fill.color = hex(0xFFE0C54A)
        c.drawCircle(73f, -16f, 3f, fill)
        fill.color = hex(0xFF1A1A1A)
        c.drawRect(72.5f, -18f, 73.5f, -14f, fill)
        fill.color = back
        c.drawCircle(146f, -5f, 3.5f, fill)
        c.restore()
        c.restore()

        // Ripple line where it meets the water
        line.color = withAlpha(hex(0xFFFFFFFF), (110 * min(rise, 1f)).toInt())
        line.strokeWidth = 2.2f
        c.drawLine(sx - 180f * k, water + 2f, sx + 160f * k, water + 2f, line)
        val l = if (dir > 0f) sx - 190f * k else sx - 160f * k
        bounds.set(l, water - 60f * k - lift, l + 350f * k, water + 20f)
    }
}

// ====================================================================== African fish eagle

class Eagle {
    enum class State { AWAY, SOAR, DIVE, CARRY, FLEE }

    var state = State.AWAY
    var timer = 40f
    var x = -200f
    var y = 100f
    var vx = 0f
    var vy = 0f
    var face = 1f
    var flap = 0f
    var amp = 0.3f
    var circleX = 500f
    var circleY = 300f
    var angle = 0f
    var prey: Animal? = null
    var carried: Animal? = null
    val bounds = RectF()

    fun draw(c: Canvas, t: Float) {
        if (state == State.AWAY) {
            bounds.setEmpty()
            return
        }
        val f = if (abs(face) < 0.25f) (if (face < 0f) -0.25f else 0.25f) else face
        val tilt = Math.toDegrees(atan2(vy.toDouble(), abs(vx).toDouble() + 1.0)).toFloat().coerceIn(-50f, 50f)
        val sign = if (f < 0f) -1f else 1f
        c.save()
        c.translate(x, y)
        c.rotate(tilt * sign * 0.8f)
        c.scale(f * 1.4f, 1.4f)
        // Gliding eagles hold their wings raised; flapping swings them through
        val w = sin(flap) * amp + (1f - amp) * 0.45f
        wing(c, w * 0.85f, 6f, hex(0xFF2A211C))
        // Carried bird in the talons
        if (carried != null) {
            fill.color = hex(0xFF1B1B1F)
            c.drawOval(-6f, 16f, 12f, 24f, fill)
            path.reset(); path.moveTo(2f, 18f); path.lineTo(-10f, 30f + sin(t * 20f) * 3f); path.lineTo(6f, 22f); path.close()
            c.drawPath(path, fill)
        }
        // Legs and talons
        line.color = hex(0xFFE0B53A)
        line.strokeWidth = 3f
        val legDrop = if (state == State.DIVE || carried != null) 16f else 6f
        c.drawLine(2f, 6f, 4f, 6f + legDrop, line)
        c.drawLine(8f, 6f, 10f, 6f + legDrop, line)
        // Tail (white)
        fill.color = hex(0xFFF2F0EA)
        path.reset(); path.moveTo(-24f, -4f); path.lineTo(-50f, -10f); path.lineTo(-50f, 6f); path.lineTo(-24f, 6f); path.close()
        c.drawPath(path, fill)
        // Body (chestnut)
        fill.color = hex(0xFF6B3A22)
        c.drawOval(-28f, -10f, 30f, 10f, fill)
        wing(c, w, 0f, hex(0xFF1E1814))
        // White chest and head stay visible over the near wing
        fill.color = hex(0xFFF2F0EA)
        c.drawOval(12f, -12f, 34f, 6f, fill)
        c.drawCircle(34f, -9f, 10f, fill)
        fill.color = hex(0xFFE0B53A)
        path.reset(); path.moveTo(42f, -12f); path.lineTo(52f, -9f); path.quadTo(53f, -4f, 48f, -4f); path.lineTo(42f, -6f); path.close()
        c.drawPath(path, fill)
        fill.color = hex(0xFF1A1A1A)
        c.drawCircle(38f, -11f, 1.8f, fill)
        c.restore()
        bounds.set(x - 130f, y - 110f, x + 130f, y + 70f)
    }

    private fun wing(c: Canvas, w: Float, dx: Float, color: Int) {
        // A broad wing with fingered primaries
        val tipX = -36f + dx
        val tipY = -92f * w - 8f
        path.reset()
        path.moveTo(10f + dx, -6f)
        path.quadTo(0f + dx, -50f * w - 10f, tipX, tipY)
        path.lineTo(tipX - 14f, tipY + 6f + 4f * w)
        path.lineTo(tipX - 10f, tipY + 14f + 6f * w)
        path.lineTo(tipX - 20f, tipY + 20f + 8f * w)
        path.quadTo(-26f + dx, -20f * w, -18f + dx, 2f)
        path.close()
        fill.color = color
        c.drawPath(path, fill)
        fill.color = lerpColor(color, hex(0xFF6B3A22), 0.55f)
        path.reset()
        path.moveTo(8f + dx, -6f)
        path.quadTo(0f + dx, -30f * w - 6f, -8f + dx, -40f * w - 4f)
        path.lineTo(-14f + dx, 0f)
        path.close()
        c.drawPath(path, fill)
    }
}
