package za.co.houtenhuiz.windvale

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** Shared per-frame values the world needs to draw itself. */
class Env {
    var t = 0f
    var dt = 0f
    var h = 2000f
    var lakeTop = 1400f
    var wind = 0.3f
    var windDir = 1f
    var daylight = 1f
    var haze = 0
    var waterTop = 0
    var waterBottom = 0
    var lit = 0f
    var windmillMul = 1f
    var naturalWindmill = true

    // Lights collected while drawing, shown after the night overlay
    val lights = FloatArray(64 * 3)
    var lightCount = 0
    fun addLight(x: Float, y: Float, r: Float) {
        if (lightCount >= 64) return
        lights[lightCount * 3] = x
        lights[lightCount * 3 + 1] = y
        lights[lightCount * 3 + 2] = r
        lightCount++
    }

    // Windmills on screen this frame, for finger spinning
    val mills = ArrayList<World.Prop>()
    val millX = FloatArray(16)
    val millY = FloatArray(16)
}

/**
 * Endless landscape. Each parallax layer is cut into chunks that are generated from a
 * seed on demand, so the valley never repeats the same way twice in a row.
 */
class World(private val seed: Long) {

    companion object {
        const val CW = 640f
        const val FAR = 0
        const val MID = 1
        const val FOREST = 2
        const val MEADOW = 3
        const val SHORE = 4
        val FACTOR = floatArrayOf(0.07f, 0.17f, 0.36f, 0.62f, 1f)
        private val HAZE = floatArrayOf(0.5f, 0.28f, 0.14f, 0.04f, 0f)
    }

    enum class PropType { WINDMILL, CABIN, BARN, FENCE, POND, RIVER, BUSH, ROCK, FLOWERS, OAK, LAKE_ROCK, REEDS, LILY, JETTY, ISLAND }

    class Prop(val type: PropType, val x: Float, val y: Float, val s: Float, val seed: Int) {
        var angle = (seed % 360).toFloat()
        var spin = 0f
        var path: Path? = null
    }

    private class Shape(val path: Path, val color: Int, val clip: Path? = null)
    private class Fall(val x: Float, val top: Float, val bottom: Float, val w: Float)
    private class Tree(val x: Float, val base: Float, val h: Float, val w: Float, val dark: Int, val light: Int,
                       val phase: Float, val speed: Float, val round: Boolean) {
        val darkPath = Path()
        val lightPath = Path()
    }

    private class Chunk {
        val shapes = ArrayList<Shape>()
        val falls = ArrayList<Fall>()
        val trees = ArrayList<Tree>()
        val props = ArrayList<Prop>()
        var ground: Path? = null
    }

    private val cache = Array(5) { HashMap<Long, Chunk>() }
    private var builtH = -1f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val scratch = Path()

    fun groundTop(xm: Double, h: Float): Float =
        h * (0.585f + 0.010f * sin((xm / 210.0 + 1.3).toFloat()) + 0.006f * sin((xm / 83.0 + 0.4).toFloat()))

    private fun chunk(layer: Int, index: Long, env: Env): Chunk {
        if (builtH != env.h) {
            for (m in cache) m.clear()
            builtH = env.h
        }
        val map = cache[layer]
        map[index]?.let { return it }
        val ch = Chunk()
        val r = Random(seed * 31 + layer * 1_000_003L + index * 7919L)
        when (layer) {
            FAR -> genFar(ch, r, env)
            MID -> genMid(ch, r, env)
            FOREST -> genForest(ch, r, env)
            MEADOW -> genMeadow(ch, r, env, index)
            SHORE -> genShore(ch, r, env)
        }
        map[index] = ch
        if (map.size > 14) {
            // Drop the chunk furthest away
            var far = index
            for (k in map.keys) if (abs(k - index) > abs(far - index)) far = k
            map.remove(far)
        }
        return ch
    }

    // ------------------------------------------------------------ generation

    private fun peak(ch: Chunk, x: Float, ay: Float, base: Float, hw: Float, light: Int, shadow: Int, snow: Boolean, facet: Boolean, r: Random) {
        val h = base - ay
        val body = Path().apply { moveTo(x, ay); lineTo(x + hw, base); lineTo(x - hw, base); close() }
        ch.shapes += Shape(body, light)
        if (facet) {
            val f = Path().apply {
                moveTo(x - hw * 0.08f, ay + h * 0.14f)
                lineTo(x + hw * 0.30f, ay + h * 0.48f)
                lineTo(x + hw * 0.06f, ay + h * 0.62f)
                lineTo(x - hw * 0.30f, ay + h * 0.36f)
                close()
            }
            ch.shapes += Shape(f, lerpColor(light, hex(0xFFFFFFFF), 0.14f))
        }
        val shade = Path().apply { moveTo(x, ay); lineTo(x + hw, base); lineTo(x + hw * 0.14f, base); close() }
        ch.shapes += Shape(shade, shadow)
        if (snow) {
            val f = 0.16f + r.nextFloat() * 0.1f
            val ly = ay + h * f
            val lx = x - hw * f
            val rx = x + hw * f
            val cap = Path().apply {
                moveTo(x, ay)
                lineTo(rx, ly)
                val n = 6 + r.nextInt(3)
                for (i in 1 until n) {
                    val tx = lerp(rx, lx, i / n.toFloat())
                    val dip = if (i % 2 == 1) h * f * (0.3f + r.nextFloat() * 0.25f) else -h * f * 0.06f
                    lineTo(tx, ly + dip)
                }
                lineTo(lx, ly)
                close()
            }
            ch.shapes += Shape(cap, hex(0xFFEDF1F2))
            ch.shapes += Shape(cap, hex(0xFFC5CFD5), shade)
        }
    }

    private fun genFar(ch: Chunk, r: Random, env: Env) {
        val n = 2 + r.nextInt(2)
        for (i in 0 until n) {
            val x = (i + r.nextFloat()) * CW / n
            val ay = env.h * (0.34f + r.nextFloat() * 0.1f)
            peak(ch, x, ay, env.h * 0.6f, 180f + r.nextFloat() * 160f,
                hex(0xFF8EA2AD), hex(0xFF7D929E), r.nextFloat() < 0.5f, false, r)
        }
    }

    private fun genMid(ch: Chunk, r: Random, env: Env) {
        val style = r.nextFloat()
        val base = env.h * 0.62f
        if (style < 0.22f) {
            // Rolling green-grey hills
            val p = Path()
            p.moveTo(-60f, base)
            var x = -60f
            p.lineTo(x, env.h * 0.52f)
            while (x < CW + 60f) {
                val nx = x + 160f + r.nextFloat() * 120f
                val top = env.h * (0.44f + r.nextFloat() * 0.07f)
                p.quadTo((x + nx) / 2f, top, nx, env.h * (0.5f + r.nextFloat() * 0.04f))
                x = nx
            }
            p.lineTo(x, base)
            p.close()
            ch.shapes += Shape(p, hex(0xFF6D8670))
            return
        }
        val alpine = style > 0.8f
        val n = if (alpine) 2 else 1 + r.nextInt(2)
        for (i in 0 until n) {
            val x = (i + 0.2f + r.nextFloat() * 0.6f) * CW / n
            val ay = env.h * (if (alpine) 0.26f + r.nextFloat() * 0.06f else 0.3f + r.nextFloat() * 0.1f)
            val hw = 280f + r.nextFloat() * 220f
            peak(ch, x, ay, base, hw, hex(0xFF6E8492), hex(0xFF5C7180), alpine || r.nextFloat() < 0.35f, true, r)
            if (!alpine && r.nextFloat() < 0.2f) {
                val h = base - ay
                ch.falls += Fall(x - hw * 0.12f, ay + h * 0.38f, base - 4f, 5f + r.nextFloat() * 5f)
            }
        }
    }

    private fun genForest(ch: Chunk, r: Random, env: Env) {
        val density = 0.25f + r.nextFloat() * 0.75f
        var x = r.nextFloat() * 30f
        while (x < CW) {
            if (r.nextFloat() < density) {
                val h = 120f + r.nextFloat() * 150f
                ch.trees += tree(x, env.h * 0.603f + r.nextFloat() * 8f, h, h * 0.3f, hex(0xFF2A5140), hex(0xFF3A6750), r, false)
            }
            x += 24f + r.nextFloat() * 30f
        }
        x = r.nextFloat() * 50f
        while (x < CW) {
            if (r.nextFloat() < density) {
                val round = r.nextFloat() < 0.12f
                val h = if (round) 140f + r.nextFloat() * 80f else 200f + r.nextFloat() * 220f
                ch.trees += tree(x, env.h * 0.622f + r.nextFloat() * 10f, h, if (round) h * 0.62f else h * 0.25f,
                    hex(0xFF163828), hex(0xFF2C5A3C), r, round)
            }
            x += 55f + r.nextFloat() * 70f
        }
    }

    private fun tree(x: Float, base: Float, h: Float, w: Float, dark: Int, light: Int, r: Random, round: Boolean): Tree {
        val t = Tree(x, base, h, w, dark, light, r.nextFloat() * 6.28f, 0.8f + r.nextFloat() * 0.7f, round)
        if (round) {
            t.darkPath.addCircleCompat(0f, -h * 0.62f, w / 2f)
            t.lightPath.addCircleCompat(-w * 0.12f, -h * 0.68f, w * 0.34f)
        } else {
            t.darkPath.moveTo(0f, -h); t.darkPath.lineTo(w / 2f, 0f); t.darkPath.lineTo(-w / 2f, 0f); t.darkPath.close()
            t.lightPath.moveTo(0f, -h); t.lightPath.lineTo(0f, 0f); t.lightPath.lineTo(-w / 2f, 0f); t.lightPath.close()
        }
        return t
    }

    private fun Path.addCircleCompat(cx: Float, cy: Float, rad: Float) {
        moveTo(cx + rad, cy)
        val k = 0.5523f * rad
        cubicTo(cx + rad, cy + k, cx + k, cy + rad, cx, cy + rad)
        cubicTo(cx - k, cy + rad, cx - rad, cy + k, cx - rad, cy)
        cubicTo(cx - rad, cy - k, cx - k, cy - rad, cx, cy - rad)
        cubicTo(cx + k, cy - rad, cx + rad, cy - k, cx + rad, cy)
        close()
    }

    private fun genMeadow(ch: Chunk, r: Random, env: Env, index: Long) {
        val x0 = index * CW.toDouble()
        val g = Path()
        g.moveTo(-2f, groundTop(x0 - 2.0, env.h))
        var x = 0f
        while (x <= CW + 2f) {
            g.lineTo(x, groundTop(x0 + x, env.h))
            x += 16f
        }
        g.lineTo(CW + 2f, env.lakeTop + 4f)
        g.lineTo(-2f, env.lakeTop + 4f)
        g.close()
        ch.ground = g

        // Four slots per chunk keep buildings apart
        val slots = mutableListOf(0, 1, 2, 3).shuffled(r)
        fun slotX(i: Int) = (slots[i] + 0.25f + r.nextFloat() * 0.5f) * CW / 4f
        fun gy(px: Float) = groundTop(x0 + px, env.h)
        val band = env.lakeTop - env.h * 0.585f
        var used = 0
        val roll = r.nextFloat()
        when {
            roll < 0.24f -> { val px = slotX(used++); ch.props += Prop(PropType.WINDMILL, px, gy(px) + 30f + r.nextFloat() * 20f, 0.62f, r.nextInt(100000)) }
            roll < 0.52f -> { val px = slotX(used++); ch.props += Prop(PropType.CABIN, px, gy(px) + 34f + r.nextFloat() * 18f, 0.8f + r.nextFloat() * 0.2f, r.nextInt(100000)) }
            roll < 0.62f -> { val px = slotX(used++); ch.props += Prop(PropType.BARN, px, gy(px) + 34f, 0.8f, r.nextInt(100000)) }
        }
        val water = r.nextFloat()
        if (water < 0.16f) {
            val px = slotX(used++)
            ch.props += Prop(PropType.RIVER, px, 0f, 1f, r.nextInt(100000)).also { it.path = riverPath(px, x0, env, r) }
        } else if (water < 0.36f) {
            val px = slotX(used++)
            ch.props += Prop(PropType.POND, px, gy(px) + band * (0.45f + r.nextFloat() * 0.25f), 0.8f + r.nextFloat() * 0.5f, r.nextInt(100000))
        }
        if (r.nextFloat() < 0.3f && used < 4) { val px = slotX(used++); ch.props += Prop(PropType.OAK, px, gy(px) + 28f + r.nextFloat() * 30f, 0.8f + r.nextFloat() * 0.4f, r.nextInt(100000)) }
        if (r.nextFloat() < 0.28f) { val px = r.nextFloat() * CW; ch.props += Prop(PropType.FENCE, px, gy(px) + 60f, 1f, r.nextInt(100000)) }
        repeat(2 + r.nextInt(4)) { val px = r.nextFloat() * CW; ch.props += Prop(PropType.BUSH, px, env.lakeTop - 4f - r.nextFloat() * 14f, 0.7f + r.nextFloat() * 0.6f, r.nextInt(100000)) }
        if (r.nextFloat() < 0.4f) { val px = r.nextFloat() * CW; ch.props += Prop(PropType.ROCK, px, env.lakeTop - 10f - r.nextFloat() * band * 0.5f, 0.6f + r.nextFloat() * 0.5f, r.nextInt(100000)) }
        if (r.nextFloat() < 0.55f) { val px = r.nextFloat() * CW; ch.props += Prop(PropType.FLOWERS, px, gy(px) + band * 0.5f, 1f, r.nextInt(100000)) }
        ch.props.sortBy { if (it.type == PropType.RIVER || it.type == PropType.POND) -1f else it.y }
    }

    private fun riverPath(cx: Float, x0: Double, env: Env, r: Random): Path {
        val top = groundTop(x0 + cx, env.h) - 2f
        val bottom = env.lakeTop + 6f
        val p = Path()
        val wob = 18f + r.nextFloat() * 20f
        p.moveTo(cx - 10f, top)
        p.cubicTo(cx - 10f + wob, top + (bottom - top) * 0.35f, cx - 30f - wob, top + (bottom - top) * 0.7f, cx - 70f, bottom)
        p.lineTo(cx + 70f, bottom)
        p.cubicTo(cx + 30f - wob, top + (bottom - top) * 0.7f, cx + 10f + wob, top + (bottom - top) * 0.35f, cx + 10f, top)
        p.close()
        return p
    }

    private fun genShore(ch: Chunk, r: Random, env: Env) {
        val depth = env.h - env.lakeTop
        if (r.nextFloat() < 0.55f) {
            val px = r.nextFloat() * CW
            ch.props += Prop(PropType.LAKE_ROCK, px, env.lakeTop + depth * (0.18f + r.nextFloat() * 0.25f), 0.7f + r.nextFloat() * 0.8f, r.nextInt(100000))
            if (r.nextFloat() < 0.6f) ch.props += Prop(PropType.LAKE_ROCK, px + 120f + r.nextFloat() * 80f, env.lakeTop + depth * (0.2f + r.nextFloat() * 0.2f), 0.35f + r.nextFloat() * 0.3f, r.nextInt(100000))
        }
        repeat(1 + r.nextInt(3)) { ch.props += Prop(PropType.REEDS, r.nextFloat() * CW, env.lakeTop + 6f + r.nextFloat() * 14f, 0.7f + r.nextFloat() * 0.6f, r.nextInt(100000)) }
        if (r.nextFloat() < 0.35f) ch.props += Prop(PropType.LILY, r.nextFloat() * CW, env.lakeTop + depth * (0.1f + r.nextFloat() * 0.5f), 0.8f + r.nextFloat() * 0.5f, r.nextInt(100000))
        if (r.nextFloat() < 0.12f) ch.props += Prop(PropType.JETTY, r.nextFloat() * CW, env.lakeTop - 2f, 1f, r.nextInt(100000))
        else if (r.nextFloat() < 0.1f) ch.props += Prop(PropType.ISLAND, r.nextFloat() * CW, env.lakeTop + depth * (0.3f + r.nextFloat() * 0.2f), 0.8f + r.nextFloat() * 0.4f, r.nextInt(100000))
        ch.props.sortBy { it.y }
    }

    // ------------------------------------------------------------ drawing

    /** Visits every chunk of [layer] that overlaps the screen. */
    private inline fun forChunks(layer: Int, cam: Double, env: Env, block: (Chunk, Float) -> Unit) {
        val shift = cam * FACTOR[layer]
        val first = floor((shift - 700.0) / CW).toLong()
        val last = floor((shift + 1000.0 + 700.0) / CW).toLong()
        for (i in first..last) {
            val ox = (i * CW.toDouble() - shift).toFloat()
            block(chunk(layer, i, env), ox)
        }
    }

    fun drawBackground(c: Canvas, cam: Double, env: Env, reflection: Boolean) {
        drawMountains(c, FAR, cam, env)
        drawMountains(c, MID, cam, env)
        drawForest(c, cam, env)
        drawMeadow(c, cam, env, reflection)
    }

    private fun drawMountains(c: Canvas, layer: Int, cam: Double, env: Env) {
        val hz = HAZE[layer]
        forChunks(layer, cam, env) { ch, ox ->
            c.save()
            c.translate(ox, 0f)
            for (s in ch.shapes) {
                fill.color = lerpColor(s.color, env.haze, hz)
                if (s.clip != null) {
                    c.save()
                    c.clipPath(s.clip)
                    c.drawPath(s.path, fill)
                    c.restore()
                } else {
                    c.drawPath(s.path, fill)
                }
            }
            for (f in ch.falls) {
                line.strokeWidth = f.w
                line.color = lerpColor(hex(0xFFE4EEF2), env.haze, hz)
                c.drawLine(f.x, f.top, f.x + 6f, f.bottom, line)
                line.strokeWidth = f.w * 0.4f
                line.color = lerpColor(hex(0xFFB9D2DE), env.haze, hz)
                var y = f.top + (env.t * 60f) % 24f
                while (y < f.bottom - 8f) {
                    val k = (y - f.top) / (f.bottom - f.top)
                    c.drawLine(f.x + 6f * k, y, f.x + 6f * k, y + 8f, line)
                    y += 24f
                }
                fill.color = withAlpha(lerpColor(hex(0xFFFFFFFF), env.haze, hz), 120)
                c.drawOval(f.x - 26f, f.bottom - 10f, f.x + 34f, f.bottom + 6f, fill)
            }
            c.restore()
        }
    }

    private fun drawForest(c: Canvas, cam: Double, env: Env) {
        val hz = HAZE[FOREST]
        forChunks(FOREST, cam, env) { ch, ox ->
            for (tr in ch.trees) {
                val sway = env.windDir * (0.02f + 0.05f * env.wind) * 0.6f +
                    sin(env.t * tr.speed + tr.phase) * (0.012f + 0.04f * env.wind)
                c.save()
                c.translate(ox + tr.x, tr.base)
                c.skew(-sway, 0f)
                if (tr.round) {
                    fill.color = lerpColor(hex(0xFF3B2A1E), env.haze, hz)
                    c.drawRect(-5f, -tr.h * 0.45f, 5f, 0f, fill)
                }
                fill.color = lerpColor(tr.dark, env.haze, hz)
                c.drawPath(tr.darkPath, fill)
                fill.color = lerpColor(tr.light, env.haze, hz)
                c.drawPath(tr.lightPath, fill)
                c.restore()
            }
        }
    }

    private fun drawMeadow(c: Canvas, cam: Double, env: Env, reflection: Boolean) {
        if (!reflection) env.mills.clear()
        forChunks(MEADOW, cam, env) { ch, ox ->
            c.save()
            c.translate(ox, 0f)
            if (!reflection) {
                ch.ground?.let {
                    fill.color = hex(0xFF4F7C2E)
                    c.drawPath(it, fill)
                }
                fill.color = hex(0xFF2F5531)
                c.drawRect(-2f, env.lakeTop - 12f, CW + 2f, env.lakeTop + 4f, fill)
            }
            for (p in ch.props) {
                if (reflection && p.type !in REFLECTED) continue
                drawProp(c, p, ox, env, reflection)
            }
            c.restore()
        }
    }

    private val REFLECTED = setOf(PropType.WINDMILL, PropType.CABIN, PropType.BARN, PropType.OAK)

    fun drawShore(c: Canvas, cam: Double, env: Env) {
        forChunks(SHORE, cam, env) { ch, ox ->
            c.save()
            c.translate(ox, 0f)
            for (p in ch.props) drawProp(c, p, ox, env, false)
            c.restore()
        }
    }

    private fun drawProp(c: Canvas, p: Prop, ox: Float, env: Env, reflection: Boolean) {
        when (p.type) {
            PropType.WINDMILL -> drawWindmill(c, p, ox, env, reflection)
            PropType.CABIN -> drawCabin(c, p, ox, env, reflection)
            PropType.BARN -> drawBarn(c, p, ox, env, reflection)
            PropType.OAK -> drawOak(c, p, env)
            PropType.FENCE -> drawFence(c, p)
            PropType.POND -> drawPond(c, p, env)
            PropType.RIVER -> drawRiver(c, p, env)
            PropType.BUSH -> drawBush(c, p)
            PropType.ROCK -> drawRock(c, p, false)
            PropType.FLOWERS -> drawFlowers(c, p)
            PropType.LAKE_ROCK -> drawRock(c, p, true)
            PropType.REEDS -> drawReeds(c, p, env)
            PropType.LILY -> drawLily(c, p)
            PropType.JETTY -> drawJetty(c, p)
            PropType.ISLAND -> drawIsland(c, p, env)
        }
    }

    private fun drawWindmill(c: Canvas, p: Prop, ox: Float, env: Env, reflection: Boolean) {
        if (!reflection) {
            val natural = if (env.naturalWindmill) (18f + 110f * env.wind) else 0f
            p.angle = (p.angle + (natural * env.windmillMul + p.spin * 57.3f) * env.dt) % 360f
            p.spin *= kotlin.math.exp(-0.5f * env.dt)
        }
        c.save()
        c.translate(p.x, p.y)
        c.scale(p.s, p.s)
        // Body
        scratch.reset()
        scratch.moveTo(-112f, 0f); scratch.lineTo(-80f, -296f); scratch.lineTo(80f, -296f); scratch.lineTo(112f, 0f); scratch.close()
        fill.color = hex(0xFFA32A3A)
        c.drawPath(scratch, fill)
        val hw = 112f - 32f * (130f / 296f)
        scratch.reset()
        scratch.moveTo(-112f, 0f); scratch.lineTo(-hw, -130f); scratch.lineTo(hw, -130f); scratch.lineTo(112f, 0f); scratch.close()
        fill.color = hex(0xFF7E1C2A)
        c.drawPath(scratch, fill)
        scratch.reset()
        scratch.moveTo(44f, -296f); scratch.lineTo(80f, -296f); scratch.lineTo(112f, 0f); scratch.lineTo(64f, 0f); scratch.close()
        fill.color = withAlpha(hex(0xFF000000), 34)
        c.drawPath(scratch, fill)
        // Roof
        scratch.reset()
        scratch.moveTo(0f, -434f); scratch.lineTo(108f, -282f); scratch.lineTo(-108f, -282f); scratch.close()
        fill.color = hex(0xFF7C1E2B)
        c.drawPath(scratch, fill)
        scratch.reset()
        scratch.moveTo(0f, -434f); scratch.lineTo(108f, -282f); scratch.lineTo(10f, -282f); scratch.close()
        fill.color = hex(0xFF691824)
        c.drawPath(scratch, fill)
        window(c, -28f, -252f, 56f, 42f)
        window(c, -28f, -182f, 56f, 42f)
        fill.color = hex(0xFF130909)
        c.drawRoundRect(-26f, -92f, 26f, 0f, 6f, 6f, fill)
        // Blades
        c.save()
        c.translate(0f, -371f)
        c.rotate(p.angle)
        for (i in 0 until 4) {
            fill.color = hex(0xFFCB8C4E)
            c.drawRect(-4f, -262f, 4f, 0f, fill)
            fill.color = hex(0xFFD0D0CC)
            c.drawRect(6f, -255f, 52f, -74f, fill)
            line.strokeWidth = 2f
            line.color = hex(0xFFB3B4AF)
            var ly = -220f
            while (ly < -80f) {
                c.drawLine(6f, ly, 52f, ly, line)
                ly += 36f
            }
            c.rotate(90f)
        }
        c.restore()
        fill.color = hex(0xFF111111)
        c.drawCircle(0f, -371f, 13f, fill)
        c.restore()
        if (!reflection) {
            env.addLight(ox + p.x, p.y - 220f * p.s, 120f * p.s)
            if (env.mills.size < 16) {
                env.millX[env.mills.size] = ox + p.x
                env.millY[env.mills.size] = p.y - 371f * p.s
                env.mills += p
            }
        }
    }

    private fun window(c: Canvas, left: Float, top: Float, w: Float, h: Float) {
        fill.color = hex(0xFFF3F1EC)
        c.drawRect(left, top, left + w, top + h, fill)
        fill.color = hex(0xFF0C0C0C)
        val g = 5f
        val pw = (w - g * 3f) / 2f
        val ph = (h - g * 3f) / 2f
        c.drawRect(left + g, top + g, left + g + pw, top + g + ph, fill)
        c.drawRect(left + g * 2f + pw, top + g, left + w - g, top + g + ph, fill)
        c.drawRect(left + g, top + g * 2f + ph, left + g + pw, top + h - g, fill)
        c.drawRect(left + g * 2f + pw, top + g * 2f + ph, left + w - g, top + h - g, fill)
    }

    private fun warmWindows(c: Canvas, left: Float, top: Float, w: Float, h: Float, cols: Int, rows: Int) {
        fill.color = hex(0xFFE9B85A)
        val g = 3f
        val pw = (w - g * (cols + 1)) / cols
        val ph = (h - g * (rows + 1)) / rows
        for (i in 0 until cols) for (j in 0 until rows) {
            val l = left + g + i * (pw + g)
            val t = top + g + j * (ph + g)
            c.drawRect(l, t, l + pw, t + ph, fill)
        }
    }

    private fun drawCabin(c: Canvas, p: Prop, ox: Float, env: Env, reflection: Boolean) {
        c.save()
        c.translate(p.x, p.y)
        c.scale(p.s, p.s)
        // Chimney and smoke
        fill.color = hex(0xFF2F3437)
        c.drawRect(44f, -150f, 62f, -100f, fill)
        if (!reflection) {
            for (i in 0 until 6) {
                val k = ((env.t * 0.25f + i / 6f) % 1f)
                val sx = 53f + env.windDir * k * 40f * (0.4f + env.wind) + sin(env.t + i) * 4f
                val sy = -156f - k * 120f
                fill.color = withAlpha(hex(0xFFE3E6E7), ((1f - k) * 150f).toInt())
                c.drawCircle(sx, sy, 8f + k * 18f, fill)
            }
        }
        // Body
        fill.color = hex(0xFF3B4246)
        c.drawRect(-80f, -86f, 80f, 0f, fill)
        scratch.reset()
        scratch.moveTo(-96f, -84f); scratch.lineTo(0f, -146f); scratch.lineTo(96f, -84f); scratch.close()
        fill.color = hex(0xFF262B2E)
        c.drawPath(scratch, fill)
        fill.color = hex(0xFF32393D)
        c.drawRect(-80f, -86f, -40f, 0f, fill)
        warmWindows(c, -64f, -66f, 34f, 30f, 2, 2)
        warmWindows(c, 10f, -66f, 50f, 30f, 3, 2)
        fill.color = hex(0xFF1D1F21)
        c.drawRect(-30f, -60f, -4f, 0f, fill)
        c.restore()
        if (!reflection) env.addLight(ox + p.x, p.y - 50f * p.s, 90f * p.s)
    }

    private fun drawBarn(c: Canvas, p: Prop, ox: Float, env: Env, reflection: Boolean) {
        c.save()
        c.translate(p.x, p.y)
        c.scale(p.s, p.s)
        fill.color = hex(0xFF8E2F2A)
        c.drawRect(-90f, -100f, 90f, 0f, fill)
        scratch.reset()
        scratch.moveTo(-104f, -96f); scratch.lineTo(-60f, -150f); scratch.lineTo(60f, -150f); scratch.lineTo(104f, -96f); scratch.close()
        fill.color = hex(0xFF5E2420)
        c.drawPath(scratch, fill)
        fill.color = hex(0xFFEDE7DC)
        c.drawRect(-30f, -74f, 30f, 0f, fill)
        fill.color = hex(0xFF7A2723)
        c.drawRect(-24f, -68f, 24f, 0f, fill)
        line.color = hex(0xFFEDE7DC)
        line.strokeWidth = 4f
        c.drawLine(-24f, -68f, 24f, 0f, line)
        c.drawLine(24f, -68f, -24f, 0f, line)
        fill.color = hex(0xFFEDE7DC)
        c.drawRect(-14f, -128f, 14f, -104f, fill)
        c.restore()
        if (!reflection) env.addLight(ox + p.x, p.y - 116f * p.s, 50f * p.s)
    }

    private fun drawOak(c: Canvas, p: Prop, env: Env) {
        val sway = sin(env.t * 0.9f + p.seed) * (0.01f + 0.03f * env.wind)
        c.save()
        c.translate(p.x, p.y)
        c.scale(p.s, p.s)
        c.skew(-sway, 0f)
        fill.color = hex(0xFF3B2A1E)
        c.drawRect(-7f, -80f, 7f, 0f, fill)
        fill.color = hex(0xFF2F5A2E)
        c.drawCircle(0f, -120f, 58f, fill)
        c.drawCircle(-44f, -96f, 40f, fill)
        c.drawCircle(44f, -98f, 42f, fill)
        fill.color = hex(0xFF467A3A)
        c.drawCircle(-14f, -136f, 34f, fill)
        c.drawCircle(-46f, -104f, 22f, fill)
        c.restore()
    }

    private fun drawFence(c: Canvas, p: Prop) {
        fill.color = hex(0xFF6E5A44)
        val n = 6 + (p.seed % 4)
        for (i in 0 until n) c.drawRect(p.x + i * 34f, p.y - 34f, p.x + i * 34f + 5f, p.y, fill)
        line.color = hex(0xFF8A7358)
        line.strokeWidth = 3.5f
        c.drawLine(p.x, p.y - 26f, p.x + (n - 1) * 34f + 5f, p.y - 26f, line)
        c.drawLine(p.x, p.y - 12f, p.x + (n - 1) * 34f + 5f, p.y - 12f, line)
    }

    private fun drawPond(c: Canvas, p: Prop, env: Env) {
        val w = 130f * p.s
        val h = 22f * p.s
        fill.color = hex(0xFF3E6A2C)
        c.drawOval(p.x - w - 8f, p.y - h - 5f, p.x + w + 8f, p.y + h + 5f, fill)
        fill.color = lerpColor(env.waterTop, env.waterBottom, 0.4f)
        c.drawOval(p.x - w, p.y - h, p.x + w, p.y + h, fill)
        line.color = withAlpha(hex(0xFFFFFFFF), 90)
        line.strokeWidth = 2.5f
        val shimmer = sin(env.t * 1.2f + p.seed) * 10f
        c.drawLine(p.x - w * 0.5f + shimmer, p.y - 2f, p.x - w * 0.1f + shimmer, p.y - 2f, line)
        c.drawLine(p.x + w * 0.2f - shimmer, p.y + h * 0.4f, p.x + w * 0.55f - shimmer, p.y + h * 0.4f, line)
        line.color = hex(0xFF2E4A22)
        line.strokeWidth = 3f
        for (i in 0 until 6) {
            val rx = p.x + w * 0.7f + i * 7f
            c.drawLine(rx, p.y - h * 0.2f, rx + sin(env.t + i) * 3f, p.y - h * 0.2f - 24f - (i % 3) * 8f, line)
        }
    }

    private fun drawRiver(c: Canvas, p: Prop, env: Env) {
        val path = p.path ?: return
        fill.color = hex(0xFF3E6A2C)
        c.save()
        c.translate(0f, -3f)
        c.scale(1.08f, 1f, p.x, 0f)
        c.drawPath(path, fill)
        c.restore()
        fill.color = lerpColor(env.waterTop, env.waterBottom, 0.3f)
        c.drawPath(path, fill)
        line.color = withAlpha(hex(0xFFFFFFFF), 80)
        line.strokeWidth = 2.5f
        val top = env.h * 0.6f
        var y = top + (env.t * 40f) % 30f
        while (y < env.lakeTop) {
            val k = (y - top) / (env.lakeTop - top)
            val half = lerp(6f, 40f, k)
            c.drawLine(p.x - half * 0.4f - 30f * k, y, p.x - half * 0.05f - 30f * k, y, line)
            y += 30f
        }
    }

    private fun drawBush(c: Canvas, p: Prop) {
        val cols = intArrayOf(hex(0xFF5E7B24), hex(0xFF4A6620), hex(0xFF36521C), hex(0xFF6D8B2B))
        val s = p.s
        fill.color = cols[p.seed % 4]
        c.drawCircle(p.x, p.y, 30f * s, fill)
        fill.color = cols[(p.seed / 4) % 4]
        c.drawCircle(p.x + 30f * s, p.y + 4f, 24f * s, fill)
        fill.color = cols[(p.seed / 16) % 4]
        c.drawCircle(p.x - 26f * s, p.y + 6f, 20f * s, fill)
    }

    private fun drawRock(c: Canvas, p: Prop, inWater: Boolean) {
        val s = p.s
        scratch.reset()
        scratch.moveTo(p.x - 80f * s, p.y)
        scratch.lineTo(p.x - 56f * s, p.y - 30f * s)
        scratch.lineTo(p.x - 18f * s, p.y - 44f * s)
        scratch.lineTo(p.x + 26f * s, p.y - 40f * s)
        scratch.lineTo(p.x + 62f * s, p.y - 20f * s)
        scratch.lineTo(p.x + 84f * s, p.y)
        scratch.close()
        fill.color = hex(0xFF2B3134)
        c.drawPath(scratch, fill)
        scratch.reset()
        scratch.moveTo(p.x - 56f * s, p.y - 30f * s)
        scratch.lineTo(p.x - 18f * s, p.y - 44f * s)
        scratch.lineTo(p.x + 2f * s, p.y - 20f * s)
        scratch.lineTo(p.x - 40f * s, p.y - 12f * s)
        scratch.close()
        fill.color = hex(0xFF454D51)
        c.drawPath(scratch, fill)
        if (inWater) {
            // Mirror and waterline
            scratch.reset()
            scratch.moveTo(p.x - 80f * s, p.y)
            scratch.lineTo(p.x - 40f * s, p.y + 24f * s)
            scratch.lineTo(p.x + 30f * s, p.y + 26f * s)
            scratch.lineTo(p.x + 84f * s, p.y)
            scratch.close()
            fill.color = withAlpha(hex(0xFF2B3134), 90)
            c.drawPath(scratch, fill)
            line.color = withAlpha(hex(0xFFFFFFFF), 110)
            line.strokeWidth = 2.5f
            c.drawLine(p.x - 90f * s, p.y + 2f, p.x + 92f * s, p.y + 2f, line)
        }
    }

    private fun drawFlowers(c: Canvas, p: Prop) {
        val cols = intArrayOf(hex(0xFFE8D25A), hex(0xFFF1EEE6), hex(0xFFD98AA0), hex(0xFFB9A3E0))
        val r = Random(p.seed)
        repeat(14) {
            fill.color = cols[r.nextInt(4)]
            c.drawCircle(p.x + r.nextFloat() * 140f - 70f, p.y + r.nextFloat() * 40f - 20f, 3f + r.nextFloat() * 2.5f, fill)
        }
    }

    private fun drawReeds(c: Canvas, p: Prop, env: Env) {
        line.strokeWidth = 3f
        for (i in 0 until 9) {
            val bx = p.x + i * 8f * p.s
            val h = (34f + (i * 37 % 23)) * p.s
            val sw = sin(env.t * 1.4f + i + p.seed) * 4f * (0.5f + env.wind)
            line.color = if (i % 2 == 0) hex(0xFF3C5A2A) else hex(0xFF4D6E34)
            c.drawLine(bx, p.y, bx + sw, p.y - h, line)
            if (i % 3 == 0) {
                fill.color = hex(0xFF5B3E28)
                c.drawRoundRect(bx + sw - 3f, p.y - h - 2f, bx + sw + 3f, p.y - h + 14f, 3f, 3f, fill)
            }
        }
    }

    private fun drawLily(c: Canvas, p: Prop) {
        val r = Random(p.seed)
        repeat(4) {
            val lx = p.x + r.nextFloat() * 90f
            val ly = p.y + r.nextFloat() * 20f
            fill.color = hex(0xFF3F7341)
            c.drawOval(lx - 16f * p.s, ly - 5f * p.s, lx + 16f * p.s, ly + 5f * p.s, fill)
            if (r.nextFloat() < 0.35f) {
                fill.color = hex(0xFFF3D8E2)
                c.drawCircle(lx, ly - 4f, 4f * p.s, fill)
            }
        }
    }

    private fun drawJetty(c: Canvas, p: Prop) {
        fill.color = hex(0xFF5D4A38)
        for (i in 0 until 4) c.drawRect(p.x + 10f + i * 46f, p.y, p.x + 16f + i * 46f, p.y + 70f + i * 6f, fill)
        scratch.reset()
        scratch.moveTo(p.x, p.y - 4f)
        scratch.lineTo(p.x + 170f, p.y + 46f)
        scratch.lineTo(p.x + 170f, p.y + 60f)
        scratch.lineTo(p.x, p.y + 10f)
        scratch.close()
        fill.color = hex(0xFF8A6F52)
        c.drawPath(scratch, fill)
    }

    private fun drawIsland(c: Canvas, p: Prop, env: Env) {
        val s = p.s
        fill.color = hex(0xFF3E5F2E)
        c.drawOval(p.x - 110f * s, p.y - 22f * s, p.x + 110f * s, p.y + 14f * s, fill)
        fill.color = hex(0xFF2B3134)
        c.drawOval(p.x - 112f * s, p.y - 2f, p.x + 112f * s, p.y + 14f * s, fill)
        val sway = sin(env.t * 0.8f + p.seed) * 0.02f
        c.save()
        c.translate(p.x, p.y - 12f * s)
        c.skew(-sway, 0f)
        for ((dx, h) in listOf(-30f to 150f, 10f to 200f, 46f to 130f)) {
            scratch.reset()
            scratch.moveTo(dx * s, -h * s); scratch.lineTo(dx * s + 26f * s, 0f); scratch.lineTo(dx * s - 26f * s, 0f); scratch.close()
            fill.color = hex(0xFF173828)
            c.drawPath(scratch, fill)
            scratch.reset()
            scratch.moveTo(dx * s, -h * s); scratch.lineTo(dx * s, 0f); scratch.lineTo(dx * s - 26f * s, 0f); scratch.close()
            fill.color = hex(0xFF2B573A)
            c.drawPath(scratch, fill)
        }
        c.restore()
        line.color = withAlpha(hex(0xFFFFFFFF), 100)
        line.strokeWidth = 2.5f
        c.drawLine(p.x - 120f * s, p.y + 14f * s, p.x + 120f * s, p.y + 14f * s, line)
    }

    fun minMax(a: Float, b: Float) = min(a, b) to max(a, b)
}
