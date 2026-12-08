package za.co.houtenhuiz.windvale

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.view.MotionEvent
import android.view.VelocityTracker
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Windvale scene. Everything is drawn as flat vector shapes in a world that is
 * 1000 units wide; the height follows the screen's aspect ratio.
 *
 * Designed and developed by Houtenhuiz Development Studio.
 */
class Scene {

    var onHaptic: ((Haptics.Kind) -> Unit)? = null

    /** Set by the engine while the device is locked. */
    var lockScreen = false

    private val clock = ClockFace()

    private val worldW = 1000f
    private var pxW = 0
    private var pxH = 0
    private var u = 1f
    private var worldH = 2000f
    private var ready = false

    // Layout levels in world units
    private var lakeTop = 0f
    private var grassTop = 0f
    private var groundY = 0f
    private var hillTop = 0f
    private var mountainBase = 0f
    private var swanTop = 0f
    private var swanBottom = 0f
    private val wmX = 690f
    private var wmBase = 0f

    private var t = 0f
    private val rnd = Random(2026)

    private var settings = SceneSettings()
    private var weather = WeatherSnapshot.DEFAULT

    // Environment
    private var profile = WeatherProfile.of(Condition.CLEAR)
    private var windBase = 0.3f
    private var wind = 0.3f
    private var gust = 0f
    private var windEff = 0.3f
    private var windDir = 1f
    private var daylight = 1f
    private var daylightT = 1f
    private var warmth = 0f
    private var warmthT = 0f
    private var sunE = 0.8f
    private var sunET = 0.8f
    private var sunP = 0.45f
    private var sunPT = 0.45f
    private var moonP = 0.5f
    private var moonPT = 0.5f
    private var grey = 0f
    private var envClock = 99f
    private var sunX = 400f
    private var sunY = 300f

    private var skyTop = 0
    private var skyBottom = 0
    private var cachedTop = 1
    private var cachedBottom = 1
    private var skyShader: Shader? = null
    private var lakeShader: Shader? = null
    private var lakeFadeShader: Shader? = null

    // Parallax
    private var offsetTarget = 0.5f
    private var offset = 0.5f
    private var px = 0f

    // Paints
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val scratch = Path()

    // Landscape
    private class Peak(val x: Float, val yFrac: Float, val halfW: Float, val light: Int, val shadow: Int, val snow: Boolean, val depth: Float) {
        val body = Path()
        val shade = Path()
        val snowCap = Path()
    }

    private class Tree(val x: Float, val base: Float, val h: Float, val w: Float, val dark: Int, val light: Int, val phase: Float, val speed: Float, val depth: Float) {
        var shake = 0f
        val darkPath = Path()
        val lightPath = Path()
    }

    private class Bush(val x: Float, val y: Float, val r: Float, val color: Int)
    private class Cloud(var x: Float, val yFrac: Float, val s: Float, val speed: Float) {
        var alpha = 0f
    }
    private class Star(val x: Float, val y: Float, val r: Float, val phase: Float)
    private class Shimmer(var x: Float, val y: Float, val len: Float, val phase: Float)

    private class Ripple {
        var active = false
        var x = 0f
        var y = 0f
        var age = 0f
        var life = 1f
        var maxR = 60f
        var strength = 1f
    }

    private class Drop {
        var x = 0f
        var y = -9999f
        var vy = 0f
        var len = 0f
        var target = 0f
        var phase = 0f
    }

    private class FogBand {
        var x = 0f
        var yFrac = 0f
        var w = 0f
        var h = 0f
        var speed = 0f
        var a = 0f
    }

    private val peaks = ArrayList<Peak>()
    private val backTrees = ArrayList<Tree>()
    private val frontTrees = ArrayList<Tree>()
    private val bushes = ArrayList<Bush>()
    private val clouds = ArrayList<Cloud>()
    private val stars = ArrayList<Star>()
    private val shimmers = ArrayList<Shimmer>()
    private val hillPath = Path()
    private val hillShade = Path()

    // Life
    private val deer = Deer()
    private val swans = ArrayList<Swan>()
    private val birds = ArrayList<Bird>()
    private val flock = Flock()
    private val ripples = Array(56) { Ripple() }
    private val drops = Array(260) { Drop() }
    private val flakes = Array(160) { Drop() }
    private val fogBands = Array(6) { FogBand() }
    private var swanSeed = 100
    private var birdSeed = 500

    // Effects
    private val bolt = Path()
    private var boltLife = 0f
    private var flash = 0f
    private var lightningTimer = 5f
    private var thunderDelay = -1f
    private var windmillAngle = 0f
    private var spinBoost = 0f
    private var sunPulse = 0f

    // Touch
    private var tracker: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var downT = 0L

    // Shapes (local coordinates)
    private val deerBody = Path().apply {
        moveTo(-80f, -112f)
        cubicTo(-82f, -150f, -20f, -152f, 30f, -146f)
        cubicTo(62f, -142f, 80f, -130f, 77f, -110f)
        cubicTo(74f, -92f, 58f, -86f, 40f, -86f)
        lineTo(-50f, -86f)
        cubicTo(-72f, -86f, -80f, -96f, -80f, -112f)
        close()
    }
    private val deerBelly = Path().apply {
        moveTo(-58f, -87f)
        cubicTo(-30f, -100f, 20f, -100f, 50f, -88f)
        lineTo(40f, -85f)
        lineTo(-50f, -85f)
        close()
    }
    private val deerTail = Path().apply {
        moveTo(-76f, -134f)
        quadTo(-98f, -138f, -93f, -116f)
        quadTo(-84f, -118f, -76f, -134f)
        close()
    }
    private val deerNeck = Path().apply {
        moveTo(28f, -142f)
        lineTo(64f, -206f)
        cubicTo(74f, -218f, 94f, -212f, 98f, -198f)
        lineTo(80f, -118f)
        close()
    }
    private val deerHead = Path().apply {
        moveTo(68f, -214f)
        cubicTo(78f, -234f, 108f, -232f, 120f, -213f)
        cubicTo(128f, -202f, 135f, -197f, 133f, -190f)
        cubicTo(127f, -183f, 108f, -185f, 96f, -191f)
        cubicTo(80f, -196f, 66f, -200f, 68f, -214f)
        close()
    }
    private val deerEar = Path().apply {
        moveTo(76f, -220f)
        cubicTo(60f, -234f, 50f, -246f, 54f, -251f)
        cubicTo(70f, -248f, 82f, -233f, 85f, -222f)
        close()
    }
    private val antler = Path().apply {
        moveTo(86f, -226f)
        cubicTo(82f, -262f, 62f, -282f, 40f, -294f)
        moveTo(78f, -254f)
        lineTo(96f, -284f)
        moveTo(64f, -274f)
        lineTo(74f, -304f)
        moveTo(51f, -286f)
        lineTo(50f, -314f)
    }
    private val swanBody = Path().apply {
        moveTo(-62f, -8f)
        cubicTo(-72f, -40f, -30f, -40f, 0f, -31f)
        cubicTo(26f, -25f, 42f, -14f, 44f, -2f)
        cubicTo(30f, 8f, -40f, 8f, -62f, -8f)
        close()
    }
    private val swanWing = Path().apply {
        moveTo(-54f, -14f)
        cubicTo(-38f, -46f, 8f, -42f, 22f, -21f)
        cubicTo(2f, -15f, -26f, -9f, -54f, -14f)
        close()
    }
    private val swanNeck = Path().apply {
        moveTo(30f, -18f)
        cubicTo(54f, -42f, 18f, -70f, 34f, -92f)
    }
    private val swanBeak = Path().apply {
        moveTo(43f, -101f)
        lineTo(61f, -94f)
        lineTo(43f, -90f)
        close()
    }

    // ---------------------------------------------------------------- setup

    fun resize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        if (ready && width == pxW && height == pxH) return
        pxW = width
        pxH = height
        u = width / worldW
        worldH = height / u
        val h = worldH
        lakeTop = h * 0.727f
        grassTop = h * 0.700f
        groundY = h * 0.704f
        hillTop = h * 0.595f
        mountainBase = h * 0.67f
        wmBase = hillTop + 12f
        swanTop = lakeTop + 34f
        swanBottom = lakeTop + min(h * 0.2f, h - lakeTop - 90f)

        buildPeaks()
        buildTrees()
        buildHill()
        buildBushes()
        buildSky()
        buildLake()
        cachedTop = 1
        cachedBottom = 1
        lakeShader = null

        if (!ready) {
            for (d in drops) d.y = -9999f
            for (f in flakes) f.y = -9999f
            flock.x = 300f
            flock.y = h * 0.22f
            flock.tx = 700f
            flock.ty = h * 0.18f
        }
        ready = true
        syncCounts(reset = true)
        envClock = 99f
    }

    fun applySettings(s: SceneSettings) {
        settings = s
        envClock = 99f
        if (ready) syncCounts(reset = false)
    }

    fun setWeather(w: WeatherSnapshot) {
        weather = w
        envClock = 99f
    }

    fun setOffset(x: Float) {
        offsetTarget = x.coerceIn(0f, 1f)
    }

    private fun syncCounts(reset: Boolean) {
        while (swans.size < settings.swans) {
            val s = Swan(swanSeed++)
            s.place(40f, 960f, swanTop, swanBottom)
            swans += s
        }
        while (swans.size > settings.swans) swans.removeAt(swans.size - 1)
        if (reset) for (s in swans) s.y = s.y.coerceIn(swanTop, swanBottom)

        while (birds.size < settings.birds) {
            val b = Bird(birdSeed++)
            b.x = flock.x + b.ox
            b.y = flock.y + b.oy
            birds += b
        }
        while (birds.size > settings.birds) birds.removeAt(birds.size - 1)
    }

    private fun buildPeaks() {
        peaks.clear()
        peaks += Peak(840f, 0.350f, 340f, hex(0xFF8299A6), hex(0xFF71889A), true, 0.18f)
        peaks += Peak(30f, 0.338f, 320f, hex(0xFF8299A6), hex(0xFF71889A), true, 0.18f)
        peaks += Peak(520f, 0.250f, 480f, hex(0xFF6C8291), hex(0xFF5B7080), true, 0.24f)
        peaks += Peak(170f, 0.455f, 300f, hex(0xFF5F7483), hex(0xFF516574), false, 0.30f)
        peaks += Peak(1020f, 0.372f, 330f, hex(0xFF62788A), hex(0xFF536979), true, 0.30f)
        for (p in peaks) {
            val ay = worldH * p.yFrac
            val base = mountainBase
            val h = base - ay
            val hw = p.halfW
            p.body.reset()
            p.body.moveTo(p.x, ay)
            p.body.lineTo(p.x + hw, base)
            p.body.lineTo(p.x - hw, base)
            p.body.close()
            p.shade.reset()
            p.shade.moveTo(p.x, ay)
            p.shade.lineTo(p.x + hw, base)
            p.shade.lineTo(p.x + hw * 0.16f, base)
            p.shade.close()
            p.snowCap.reset()
            if (p.snow) {
                val f = 0.2f
                val ly = ay + h * f
                val lx = p.x - hw * f
                val rx = p.x + hw * f
                p.snowCap.moveTo(p.x, ay)
                p.snowCap.lineTo(rx, ly)
                val n = 7
                for (i in 1 until n) {
                    val tx = lerp(rx, lx, i / n.toFloat())
                    val dip = if (i % 2 == 1) h * f * 0.42f else -h * f * 0.06f
                    p.snowCap.lineTo(tx, ly + dip)
                }
                p.snowCap.lineTo(lx, ly)
                p.snowCap.close()
            }
        }
    }

    private fun buildTrees() {
        backTrees.clear()
        frontTrees.clear()
        val r = Random(42)
        var x = -140f
        while (x < 1150f) {
            val h = 170f + r.nextFloat() * 200f
            backTrees += makeTree(x, worldH * 0.672f + r.nextFloat() * 12f, h, h * 0.30f,
                hex(0xFF1F4535), hex(0xFF2D5943), r, 0.45f)
            x += 34f + r.nextFloat() * 46f
        }
        x = -120f
        while (x < 1150f) {
            val h = 300f + r.nextFloat() * 250f
            frontTrees += makeTree(x, worldH * 0.702f + r.nextFloat() * 10f, h, h * 0.26f,
                hex(0xFF143326), hex(0xFF2B573A), r, 0.55f)
            x += 80f + r.nextFloat() * 95f
        }
    }

    private fun makeTree(x: Float, base: Float, h: Float, w: Float, dark: Int, light: Int, r: Random, depth: Float): Tree {
        val tr = Tree(x, base, h, w, dark, light, r.nextFloat() * 6.28f, 0.9f + r.nextFloat() * 0.6f, depth)
        tr.darkPath.moveTo(0f, -h)
        tr.darkPath.lineTo(w / 2f, 0f)
        tr.darkPath.lineTo(-w / 2f, 0f)
        tr.darkPath.close()
        tr.lightPath.moveTo(0f, -h)
        tr.lightPath.lineTo(0f, 0f)
        tr.lightPath.lineTo(-w / 2f, 0f)
        tr.lightPath.close()
        return tr
    }

    private fun buildHill() {
        val h = worldH
        hillPath.reset()
        hillPath.moveTo(-200f, h * 0.712f)
        hillPath.cubicTo(120f, h * 0.700f, 330f, h * 0.615f, 640f, hillTop)
        hillPath.cubicTo(820f, h * 0.588f, 1000f, h * 0.600f, 1200f, h * 0.625f)
        hillPath.lineTo(1200f, lakeTop + 4f)
        hillPath.lineTo(-200f, lakeTop + 4f)
        hillPath.close()
        hillShade.reset()
        hillShade.moveTo(700f, h * 0.706f)
        hillShade.cubicTo(640f, h * 0.662f, 720f, h * 0.618f, 900f, h * 0.613f)
        hillShade.cubicTo(1000f, h * 0.611f, 1100f, h * 0.619f, 1200f, h * 0.631f)
        hillShade.lineTo(1200f, h * 0.706f)
        hillShade.close()
    }

    private fun buildBushes() {
        bushes.clear()
        val r = Random(9)
        val cols = intArrayOf(hex(0xFF5E7B24), hex(0xFF4A6620), hex(0xFF36521C), hex(0xFF6D8B2B))
        var x = -170f
        while (x < 1170f) {
            val n = 2 + r.nextInt(3)
            for (i in 0 until n) {
                bushes += Bush(x + r.nextFloat() * 60f, grassTop - 4f + r.nextFloat() * 10f,
                    24f + r.nextFloat() * 30f, cols[r.nextInt(cols.size)])
            }
            x += 70f + r.nextFloat() * 80f
        }
    }

    private fun buildSky() {
        stars.clear()
        val r = Random(5)
        repeat(110) {
            stars += Star(r.nextFloat() * 1300f - 150f, r.nextFloat() * worldH * 0.55f,
                0.8f + r.nextFloat() * 2.2f, r.nextFloat() * 6.28f)
        }
        if (clouds.isEmpty()) {
            clouds += Cloud(880f, 0.135f, 1.0f, 0.7f)
            clouds += Cloud(120f, 0.07f, 0.75f, 1.0f)
            val cr = Random(3)
            repeat(8) {
                clouds += Cloud(cr.nextFloat() * 1400f - 200f, 0.04f + cr.nextFloat() * 0.3f,
                    0.7f + cr.nextFloat() * 0.9f, 0.6f + cr.nextFloat() * 0.8f)
            }
        }
        val fr = Random(77)
        for (f in fogBands) {
            f.x = fr.nextFloat() * 1400f - 200f
            f.yFrac = 0.42f + fr.nextFloat() * 0.36f
            f.w = 500f + fr.nextFloat() * 600f
            f.h = 50f + fr.nextFloat() * 80f
            f.speed = 6f + fr.nextFloat() * 14f
            f.a = 0.25f + fr.nextFloat() * 0.35f
        }
    }

    private fun buildLake() {
        shimmers.clear()
        val r = Random(13)
        val depth = worldH - lakeTop
        repeat(46) {
            val y = lakeTop + 8f + r.nextFloat() * depth
            val k = (y - lakeTop) / depth
            shimmers += Shimmer(r.nextFloat() * 1300f - 150f, y, 20f + 110f * k * r.nextFloat() + 15f, r.nextFloat() * 6.28f)
        }
    }

    // ---------------------------------------------------------------- update

    fun update(dtIn: Float) {
        if (!ready) return
        val dt = dtIn.coerceIn(0f, 0.1f)
        t += dt
        envClock += dt
        if (envClock > 1f) {
            envClock = 0f
            computeEnvironment()
        }
        daylight = approach(daylight, daylightT, 1.4f, dt)
        warmth = approach(warmth, warmthT, 1.4f, dt)
        sunE = approach(sunE, sunET, 1.4f, dt)
        sunP = approach(sunP, sunPT, 1.4f, dt)
        moonP = approach(moonP, moonPT, 1.4f, dt)
        grey = approach(grey, profile.grey, 0.8f, dt)
        wind = approach(wind, windBase, 0.5f, dt)
        gust = approach(gust, 0f, 0.8f, dt)
        val naturalGust = max(0f, sin(t * 0.37f) * sin(t * 0.13f + 1f)) * 0.25f * settings.windScale
        windEff = wind + gust + naturalGust
        offset = approach(offset, offsetTarget, 7f, dt)
        px = if (settings.parallax) (0.5f - offset) * 150f else 0f
        sunPulse = approach(sunPulse, 0f, 2.5f, dt)
        computeColors()

        spinBoost *= exp(-0.45f * dt)
        windmillAngle = (windmillAngle + (18f + 110f * windEff + spinBoost * 57f) * dt) % 360f

        for (tr in backTrees) tr.shake = approach(tr.shake, 0f, 2.2f, dt)
        for (tr in frontTrees) tr.shake = approach(tr.shake, 0f, 2.2f, dt)

        val cloudSpeed = windDir * (6f + 28f * windEff)
        for ((i, cl) in clouds.withIndex()) {
            cl.x += cloudSpeed * cl.speed * dt
            if (cl.x > 1260f) cl.x = -360f
            if (cl.x < -360f) cl.x = 1260f
            cl.alpha = approach(cl.alpha, if (i < profile.clouds) 1f else 0f, 0.6f, dt)
        }
        for (s in shimmers) {
            s.x += windDir * (4f + 10f * windEff) * dt
            if (s.x > 1170f) s.x = -170f
            if (s.x < -170f) s.x = 1170f
        }
        for (f in fogBands) {
            f.x += windDir * f.speed * dt
            if (f.x > 1300f) f.x = -200f - f.w
            if (f.x < -200f - f.w) f.x = 1300f
        }

        if (settings.deer) deer.update(dt, -60f, 1060f)
        for (s in swans) {
            s.update(dt, -60f, 1060f, swanTop, swanBottom)
            if (s.flee > 0f && s.wakeClock <= 0f) {
                s.wakeClock = 0.22f
                spawnRipple(s.x - s.face * 40f * swanScale(s.y), s.y + 4f, 46f * swanScale(s.y), 1.3f, 0.5f, 0f)
            }
        }
        updateBirds(dt)
        for (r in ripples) {
            if (!r.active) continue
            r.age += dt
            if (r.age > r.life) r.active = false
        }
        updatePrecip(dt)
        updateLightning(dt)
    }

    private fun computeEnvironment() {
        val live = settings.weatherMode == "live"
        val condition = if (live) weather.condition else Condition.fromKey(settings.weatherMode)
        profile = WeatherProfile.of(condition)
        val hasLive = live && weather.fetchedAt > 0L
        val kmh = if (hasLive) weather.windKmh else defaultWind(condition)
        windBase = (max(kmh / 38f, profile.minWind) * settings.windScale).coerceIn(0.02f, 1.6f)
        windDir = if (hasLive) {
            if (sin(Math.toRadians(weather.windDirection.toDouble())) > 0.0) -1f else 1f
        } else 1f

        val now = System.currentTimeMillis()
        val offsetMs = if (weather.fetchedAt > 0L) weather.utcOffsetSec * 1000L
        else TimeZone.getDefault().getOffset(now).toLong()
        val day = 86_400_000L
        val rise = weather.sunriseMin.toFloat()
        val set = weather.sunsetMin.toFloat()
        val realMin = (((now + offsetMs) % day + day) % day) / 60000f
        val m = when (settings.timeMode) {
            "dawn" -> rise + 15f
            "day" -> (rise + set) / 2f - 75f
            "dusk" -> set - 20f
            "night" -> (set + 160f) % 1440f
            else -> realMin
        }
        val e: Float
        if (m in rise..set) {
            val p = (m - rise) / (set - rise)
            sunPT = p
            e = sin(PI_F * p)
            moonPT = if (p < 0.5f) 1f else 0f
        } else {
            val nightLen = 1440f - (set - rise)
            val np = ((m - set + 1440f) % 1440f) / nightLen
            moonPT = np
            e = -sin(PI_F * np)
            sunPT = if (np < 0.5f) 1f else 0f
        }
        sunET = e
        daylightT = smoothstep(-0.10f, 0.30f, e)
        warmthT = if (e > -0.25f) exp(-(e / 0.17f) * (e / 0.17f)) else 0f
    }

    private fun defaultWind(c: Condition): Float = when (c) {
        Condition.CLEAR -> 10f
        Condition.CLOUDY -> 16f
        Condition.OVERCAST -> 18f
        Condition.RAIN -> 22f
        Condition.STORM -> 48f
        Condition.FOG -> 4f
        Condition.SNOW -> 14f
    }

    private fun computeColors() {
        var top = lerpColor(hex(0xFF070E1F), hex(0xFF557A87), daylight)
        var bottom = lerpColor(hex(0xFF1E2C47), hex(0xFFB4C8CC), daylight)
        top = lerpColor(top, hex(0xFF4B5A86), warmth * 0.45f)
        bottom = lerpColor(bottom, hex(0xFFF0A372), warmth * 0.8f)
        val greyTop = lerpColor(hex(0xFF1C2128), hex(0xFF7D888F), daylight)
        val greyBottom = lerpColor(hex(0xFF2A3038), hex(0xFFAEB6BA), daylight)
        top = lerpColor(top, greyTop, grey)
        bottom = lerpColor(bottom, greyBottom, grey)
        skyTop = top
        skyBottom = bottom
    }

    private fun updateBirds(dt: Float) {
        if (birds.isEmpty()) return
        flock.timer -= dt
        val dx = flock.tx - flock.x
        val dy = flock.ty - flock.y
        val d = hypot(dx, dy)
        if (d < 40f || flock.timer <= 0f) pickFlockTarget()
        if (d > 0.01f) {
            flock.x += dx / d * 62f * dt
            flock.y += dy / d * 62f * dt
        }
        for (b in birds) {
            val tx = flock.x + b.ox + sin(t * 0.7f + b.phase) * 18f
            val ty = flock.y + b.oy + cos(t * 0.9f + b.phase) * 12f
            if (b.scatter > 0f) {
                b.scatter -= dt
                b.vx *= exp(-0.7f * dt)
                b.vy *= exp(-0.7f * dt)
            } else {
                var desX = (tx - b.x) * 0.9f
                var desY = (ty - b.y) * 0.9f
                val m = hypot(desX, desY)
                if (m > 170f) {
                    desX = desX / m * 170f
                    desY = desY / m * 170f
                }
                b.vx = approach(b.vx, desX, 1.4f, dt)
                b.vy = approach(b.vy, desY, 1.4f, dt)
            }
            b.x += b.vx * dt
            b.y += b.vy * dt
            val gliding = b.scatter <= 0f && sin(t * b.glideRate + b.phase) > 0.55f
            b.amp = approach(b.amp, if (gliding) 0.18f else 1f, 3f, dt)
            val rate = if (b.scatter > 0f) 27f else 10f + abs(b.vx) / 40f
            b.flap += dt * rate * (if (gliding) 0.4f else 1f)
            if (abs(b.vx) > 4f) b.face = approach(b.face, if (b.vx > 0f) 1f else -1f, 5f, dt)
        }
    }

    private fun pickFlockTarget() {
        if (rnd.nextFloat() < 0.18f) {
            flock.tx = if (rnd.nextBoolean()) -420f else 1420f
            flock.ty = worldH * (0.08f + rnd.nextFloat() * 0.3f)
        } else {
            flock.tx = 80f + rnd.nextFloat() * 840f
            flock.ty = worldH * (0.06f + rnd.nextFloat() * 0.4f)
        }
        flock.timer = 9f + rnd.nextFloat() * 9f
    }

    private fun updatePrecip(dt: Float) {
        val slant = windDir * (60f + 260f * windEff)
        for (i in drops.indices) {
            val d = drops[i]
            if (i >= profile.rain) {
                d.y = -9999f
                continue
            }
            if (d.y < -600f || d.y > d.target) {
                if (d.y > d.target && d.target > lakeTop && rnd.nextFloat() < 0.3f) {
                    spawnRipple(d.x - px * 0.9f, d.target, 14f + rnd.nextFloat() * 12f, 0.55f, 0.55f, 0f)
                }
                val fresh = d.y < -600f
                d.x = rnd.nextFloat() * 1400f - 200f
                d.y = -rnd.nextFloat() * worldH * 0.5f - 20f
                d.vy = 1300f + rnd.nextFloat() * 500f
                d.len = 22f + rnd.nextFloat() * 28f
                d.target = worldH * (0.3f + rnd.nextFloat() * 0.7f)
                if (fresh) d.y = rnd.nextFloat() * d.target
            }
            d.y += d.vy * dt
            d.x += slant * dt
        }
        for (i in flakes.indices) {
            val f = flakes[i]
            if (i >= profile.snow) {
                f.y = -9999f
                continue
            }
            if (f.y < -600f || f.y > f.target) {
                val fresh = f.y < -600f
                f.x = rnd.nextFloat() * 1400f - 200f
                f.y = -rnd.nextFloat() * worldH * 0.4f - 10f
                f.vy = 50f + rnd.nextFloat() * 70f
                f.len = 2f + rnd.nextFloat() * 4f
                f.phase = rnd.nextFloat() * 6.28f
                f.target = worldH * (0.3f + rnd.nextFloat() * 0.7f)
                if (fresh) f.y = rnd.nextFloat() * f.target
            }
            f.y += f.vy * dt
            f.x += (sin(t * 1.3f + f.phase) * 22f + windDir * windEff * 45f) * dt
        }
    }

    private fun updateLightning(dt: Float) {
        if (profile.storm) {
            lightningTimer -= dt
            if (lightningTimer <= 0f) {
                strike()
                lightningTimer = 4f + rnd.nextFloat() * 9f
            }
        }
        flash = approach(flash, 0f, 5f, dt)
        boltLife -= dt
        if (thunderDelay > 0f) {
            thunderDelay -= dt
            if (thunderDelay <= 0f && settings.thunder) onHaptic?.invoke(Haptics.Kind.THUNDER)
        }
    }

    private fun strike() {
        bolt.reset()
        var x = 120f + rnd.nextFloat() * 760f
        var y = 0f
        bolt.moveTo(x, y)
        val end = worldH * (0.32f + rnd.nextFloat() * 0.16f)
        while (y < end) {
            y += 30f + rnd.nextFloat() * 45f
            x += rnd.nextFloat() * 70f - 35f
            bolt.lineTo(x, y)
        }
        flash = 1f
        boltLife = 0.28f
        thunderDelay = 0.4f + rnd.nextFloat() * 0.9f
    }

    private fun spawnRipple(x: Float, y: Float, maxR: Float, life: Float, strength: Float, delay: Float) {
        var slot: Ripple? = null
        for (r in ripples) if (!r.active) { slot = r; break }
        if (slot == null) {
            var oldest = ripples[0]
            for (r in ripples) if (r.age > oldest.age) oldest = r
            slot = oldest
        }
        slot.active = true
        slot.x = x
        slot.y = y
        slot.maxR = maxR
        slot.life = life
        slot.strength = strength
        slot.age = -delay
    }

    private fun swanScale(y: Float): Float = lerp(0.62f, 1.05f, clamp01((y - swanTop) / max(1f, swanBottom - swanTop)))

    // ---------------------------------------------------------------- touch

    /** Returns true when the touch produced an interaction. */
    fun handleTouch(e: MotionEvent): Boolean {
        if (!ready) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tracker?.recycle()
                tracker = VelocityTracker.obtain().also { it.addMovement(e) }
                downX = e.x
                downY = e.y
                downT = e.eventTime
            }
            MotionEvent.ACTION_MOVE -> tracker?.addMovement(e)
            MotionEvent.ACTION_UP -> {
                val vt = tracker
                tracker = null
                var vx = 0f
                var vy = 0f
                if (vt != null) {
                    vt.addMovement(e)
                    vt.computeCurrentVelocity(1000)
                    vx = vt.xVelocity / u
                    vy = vt.yVelocity / u
                    vt.recycle()
                }
                val dist = hypot(e.x - downX, e.y - downY) / u
                val dur = e.eventTime - downT
                if (dist < 30f && dur < 600L) {
                    tap(downX / u, downY / u)
                    return true
                }
                val sy = downY / u
                val ey = e.y / u
                if ((sy > lakeTop || ey > lakeTop) && hypot(vx, vy) > 650f) {
                    if (sy > lakeTop) flick(downX / u, sy, vx, vy) else flick(e.x / u, ey, vx, vy)
                    return true
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                tracker?.recycle()
                tracker = null
            }
        }
        return false
    }

    /** Tap delivered by the launcher (pixel coordinates). */
    fun tapAtPixel(x: Float, y: Float) {
        if (!ready) return
        tap(x / u, y / u)
    }

    private fun haptic(kind: Haptics.Kind) {
        onHaptic?.invoke(kind)
    }

    private fun tap(wx: Float, wy: Float) {
        // Clock and calendar
        if (!clock.bounds.isEmpty && clock.bounds.contains(wx, wy)) {
            haptic(Haptics.Kind.TAP)
            return
        }
        // Birds
        val bShift = px * 0.3f
        for (b in birds) {
            if (hypot(b.x + bShift - wx, b.y - wy) < 62f) {
                scatterBirds(wx - bShift, wy)
                haptic(Haptics.Kind.FLUTTER)
                return
            }
        }
        // Buck
        if (settings.deer && deerHit(wx - px * 0.85f, wy)) {
            deer.startle(wx - px * 0.85f)
            haptic(Haptics.Kind.GALLOP)
            return
        }
        // Windmill
        val hubX = wmX + px * 0.62f
        val hubY = wmBase - 371f
        if ((hypot(wx - hubX, wy - hubY) < 262f && wy < wmBase) ||
            (abs(wx - hubX) < 115f && wy in (wmBase - 433f)..wmBase)
        ) {
            spinBoost += 4.5f
            haptic(Haptics.Kind.SPIN)
            return
        }
        // Sun / moon
        if (daylight > 0.3f && hypot(wx - sunX, wy - sunY) < 125f) {
            sunPulse = 1f
            haptic(Haptics.Kind.TICK)
            return
        }
        // Water
        if (wy > lakeTop) {
            splash(wx - px * 0.9f, wy)
            haptic(Haptics.Kind.SPLASH)
            return
        }
        // Trees
        val hit = treeHit(frontTrees, wx, wy) ?: treeHit(backTrees, wx, wy)
        if (hit != null) {
            hit.shake = 1f
            for (tr in frontTrees) if (abs(tr.x - hit.x) < 140f) tr.shake = max(tr.shake, 0.45f)
            for (tr in backTrees) if (abs(tr.x - hit.x) < 140f) tr.shake = max(tr.shake, 0.45f)
            if (hypot(flock.x - wx, flock.y - wy) < 400f) scatterBirds(wx, wy - 200f)
            haptic(Haptics.Kind.RUSTLE)
            return
        }
        // Open sky: a gust of wind
        if (wy < hillTop) {
            gust += 0.7f
            for (tr in frontTrees) tr.shake = max(tr.shake, 0.25f)
            haptic(Haptics.Kind.RUSTLE)
        }
    }

    private fun deerHit(wx: Float, wy: Float): Boolean {
        if (!deer.catchable) return false
        val lx = (wx - deer.x) * deer.dir / deer.scale
        val ly = (wy - groundY) / deer.scale
        return lx in -110f..150f && ly in -330f..15f
    }

    private fun treeHit(list: ArrayList<Tree>, wx: Float, wy: Float): Tree? {
        for (i in list.indices.reversed()) {
            val tr = list[i]
            val lx = wx - (tr.x + px * tr.depth)
            val up = tr.base - wy
            if (up < 0f || up > tr.h) continue
            val half = tr.w / 2f * (1f - up / tr.h)
            if (abs(lx) < half + 18f) return tr
        }
        return null
    }

    private fun scatterBirds(fx: Float, fy: Float) {
        for (b in birds) {
            val dx = b.x - fx
            val dy = b.y - fy
            val d = max(hypot(dx, dy), 1f)
            val sp = 260f + rnd.nextFloat() * 220f
            b.vx = dx / d * sp + rnd.nextFloat() * 120f - 60f
            b.vy = dy / d * sp - 140f
            b.scatter = 1.3f + rnd.nextFloat() * 0.9f
        }
        flock.x = fx
        flock.y = fy
        pickFlockTarget()
    }

    private fun splash(x: Float, y: Float) {
        val k = swanScale(y)
        spawnRipple(x, y, 120f * k + 40f, 1.6f, 1f, 0f)
        spawnRipple(x, y, 80f * k + 30f, 1.4f, 0.8f, 0.18f)
        spawnRipple(x, y, 50f * k + 20f, 1.2f, 0.6f, 0.36f)
        for (s in swans) {
            if (hypot(s.x - x, (s.y - y) * 2f) < 300f) s.fleeFrom(x, y, -60f, 1060f, swanTop, swanBottom)
        }
    }

    private fun flick(wx: Float, wy: Float, vx: Float, vy: Float) {
        val x0 = wx - px * 0.9f
        val sp = max(hypot(vx, vy), 1f)
        val dx = vx / sp
        val dy = vy / sp
        val length = (sp * 0.22f).coerceIn(160f, 520f)
        val steps = 8
        for (i in 0 until steps) {
            val f = i / (steps - 1f)
            val x = x0 + dx * length * f
            val y = (wy + dy * length * f * 0.5f).coerceIn(lakeTop + 6f, worldH - 10f)
            val k = swanScale(y)
            spawnRipple(x, y, (55f + 40f * (1f - f)) * k + 18f, 1.5f, 0.9f - f * 0.4f, f * 0.35f)
        }
        for (s in swans) {
            val rx = s.x - x0
            val ry = (s.y - wy) * 2f
            val along = rx * dx + ry * dy
            val perp = abs(rx * dy - ry * dx)
            if (along > -80f && along < length + 260f && perp < 260f) {
                s.push(dx, dy, -60f, 1060f, swanTop, swanBottom)
            }
        }
        haptic(Haptics.Kind.WAKE)
    }

    // ---------------------------------------------------------------- draw

    fun draw(canvas: Canvas) {
        if (!ready) return
        canvas.save()
        canvas.scale(u, u)
        rebuildShaders()

        drawSky(canvas)
        drawStars(canvas)
        drawSunMoon(canvas)
        drawClouds(canvas)
        drawLandscape(canvas)
        drawBushesAndGrass(canvas)
        if (settings.deer) drawDeer(canvas, px * 0.85f)
        drawLake(canvas)
        drawBirds(canvas)
        drawPrecip(canvas)
        drawFog(canvas)
        drawOverlay(canvas)
        drawNightLights(canvas)
        drawLightning(canvas)
        if (!lockScreen || settings.clockOnLock) {
            clock.draw(canvas, worldH, daylight, settings, px * 0.15f)
        } else {
            clock.bounds.setEmpty()
        }

        canvas.restore()
    }

    private fun rebuildShaders() {
        if (skyTop == cachedTop && skyBottom == cachedBottom && skyShader != null && lakeShader != null) return
        cachedTop = skyTop
        cachedBottom = skyBottom
        skyShader = LinearGradient(0f, 0f, 0f, lakeTop, skyTop, skyBottom, Shader.TileMode.CLAMP)
        val lakeA = lerpColor(skyBottom, hex(0xFF7E9EA9), 0.45f)
        val lakeB = lerpColor(skyTop, hex(0xFF5D8597), 0.55f)
        lakeShader = LinearGradient(0f, lakeTop, 0f, worldH, lakeA, lakeB, Shader.TileMode.CLAMP)
        lakeFadeShader = LinearGradient(0f, lakeTop, 0f, worldH,
            withAlpha(lakeA, 70), withAlpha(lakeB, 225), Shader.TileMode.CLAMP)
    }

    private fun drawSky(c: Canvas) {
        fill.shader = skyShader
        c.drawRect(-10f, -10f, worldW + 10f, lakeTop + 10f, fill)
        fill.shader = null
    }

    private fun drawStars(c: Canvas) {
        val vis = (1f - daylight) * (1f - daylight) * (1f - grey)
        if (vis < 0.02f) return
        val shift = px * 0.05f
        for (s in stars) {
            val tw = 0.55f + 0.45f * sin(t * 1.7f + s.phase)
            fill.color = withAlpha(hex(0xFFFFF8E6), (vis * tw * 230f).toInt())
            c.drawCircle(s.x + shift, s.y, s.r, fill)
        }
    }

    private fun drawSunMoon(c: Canvas) {
        val shift = px * 0.08f
        // Sun
        sunX = lerp(120f, 880f, sunP) + shift
        sunY = worldH * (0.44f - 0.29f * sunE)
        val sunVis = clamp01(sunE * 6f + 0.6f) * (1f - grey * 0.75f) * lerp(0.2f, 1f, profile.sunVisibility)
        if (sunVis > 0.01f) {
            val r = 100f * (1f + sunPulse * 0.12f)
            val glow = lerpColor(hex(0xFFFFF1C8), hex(0xFFFFC48A), warmth)
            softGlow(c, sunX, sunY, r * 1.05f, r * (2.5f + sunPulse * 0.4f), glow, sunVis * (0.55f + 0.3f * sunPulse))
            fill.color = withAlpha(lerpColor(hex(0xFFC4AB62), hex(0xFFF09A5A), warmth), (sunVis * 255f).toInt())
            c.drawCircle(sunX, sunY, r, fill)
        }
        // Moon
        val moonVis = (1f - daylight) * (1f - grey * 0.8f)
        if (moonVis > 0.01f) {
            val mx = lerp(120f, 880f, moonP) + shift
            val my = worldH * (0.44f - 0.27f * sin(PI_F * moonP))
            softGlow(c, mx, my, 64f, 170f, hex(0xFFE9E6D4), moonVis * 0.35f)
            fill.color = withAlpha(hex(0xFFE9E6D4), (moonVis * 255f).toInt())
            c.drawCircle(mx, my, 62f, fill)
            fill.color = withAlpha(hex(0xFFCFCBB6), (moonVis * 255f).toInt())
            c.drawCircle(mx - 18f, my - 12f, 11f, fill)
            c.drawCircle(mx + 16f, my + 14f, 8f, fill)
            c.drawCircle(mx + 8f, my - 22f, 5f, fill)
        }
    }

    /** Smooth radial falloff built from stacked translucent discs. */
    private fun softGlow(c: Canvas, x: Float, y: Float, inner: Float, outer: Float, color: Int, strength: Float) {
        if (strength <= 0.005f) return
        val steps = 10
        val a = (strength * 255f / steps).toInt().coerceAtLeast(1)
        fill.color = withAlpha(color, a)
        for (i in 0 until steps) {
            val k = i / (steps - 1f)
            c.drawCircle(x, y, lerp(outer, inner, k * k), fill)
        }
    }

    private fun drawClouds(c: Canvas) {
        val shift = px * 0.12f
        val base = lerpColor(hex(0xFFC6D2D6), hex(0xFF8A959C), grey)
        for (cl in clouds) {
            if (cl.alpha < 0.02f) continue
            val a = (cl.alpha * lerp(0.85f, 0.95f, grey) * 255f).toInt()
            fill.color = withAlpha(base, a)
            val s = cl.s
            val x = cl.x + shift
            val y = cl.yFrac * worldH
            c.drawCircle(x, y, 38f * s, fill)
            c.drawCircle(x + 48f * s, y - 22f * s, 52f * s, fill)
            c.drawCircle(x + 102f * s, y - 4f * s, 40f * s, fill)
            c.drawCircle(x + 140f * s, y + 8f * s, 28f * s, fill)
            c.drawRoundRect(x - 34f * s, y - 4f * s, x + 168f * s, y + 36f * s, 30f * s, 30f * s, fill)
        }
    }

    private fun drawLandscape(c: Canvas) {
        for (p in peaks) drawPeak(c, p)
        for (tr in backTrees) drawTree(c, tr)
        for (tr in frontTrees) drawTree(c, tr)
        drawHill(c)
        drawWindmill(c, px * 0.62f)
    }

    private fun drawPeak(c: Canvas, p: Peak) {
        c.save()
        c.translate(px * p.depth, 0f)
        fill.color = p.light
        c.drawPath(p.body, fill)
        fill.color = p.shadow
        c.drawPath(p.shade, fill)
        if (p.snow) {
            fill.color = hex(0xFFEDF1F2)
            c.drawPath(p.snowCap, fill)
            c.save()
            c.clipPath(p.shade)
            fill.color = hex(0xFFC9D3D8)
            c.drawPath(p.snowCap, fill)
            c.restore()
        }
        c.restore()
    }

    private fun drawTree(c: Canvas, tr: Tree) {
        val sway = windDir * (0.02f + 0.05f * windEff) * tr.depth * 1.6f +
            sin(t * tr.speed + tr.phase) * (0.012f + 0.04f * windEff) +
            tr.shake * sin(t * 26f + tr.phase) * 0.09f
        c.save()
        c.translate(tr.x + px * tr.depth, tr.base)
        c.skew(-sway, 0f)
        fill.color = tr.dark
        c.drawPath(tr.darkPath, fill)
        fill.color = tr.light
        c.drawPath(tr.lightPath, fill)
        c.restore()
    }

    private fun drawHill(c: Canvas) {
        c.save()
        c.translate(px * 0.62f, 0f)
        fill.color = hex(0xFF4E7A2C)
        c.drawPath(hillPath, fill)
        fill.color = hex(0xFF426E29)
        c.drawPath(hillShade, fill)
        c.restore()
    }

    private fun drawWindmill(c: Canvas, shift: Float) {
        val x = wmX + shift
        val b = wmBase
        // Body
        scratch.reset()
        scratch.moveTo(x - 112f, b)
        scratch.lineTo(x - 80f, b - 296f)
        scratch.lineTo(x + 80f, b - 296f)
        scratch.lineTo(x + 112f, b)
        scratch.close()
        fill.color = hex(0xFFA32A3A)
        c.drawPath(scratch, fill)
        // Lower band
        val bandTop = b - 130f
        val hw = 112f - 32f * (130f / 296f)
        scratch.reset()
        scratch.moveTo(x - 112f, b)
        scratch.lineTo(x - hw, bandTop)
        scratch.lineTo(x + hw, bandTop)
        scratch.lineTo(x + 112f, b)
        scratch.close()
        fill.color = hex(0xFF7E1C2A)
        c.drawPath(scratch, fill)
        // Right-side shading
        scratch.reset()
        scratch.moveTo(x + 44f, b - 296f)
        scratch.lineTo(x + 80f, b - 296f)
        scratch.lineTo(x + 112f, b)
        scratch.lineTo(x + 64f, b)
        scratch.close()
        fill.color = withAlpha(hex(0xFF000000), 34)
        c.drawPath(scratch, fill)
        // Bricks
        fill.color = hex(0xFF861F2D)
        c.drawRect(x - 74f, b - 236f, x - 52f, b - 226f, fill)
        c.drawRect(x - 46f, b - 160f, x - 24f, b - 150f, fill)
        c.drawRect(x + 52f, b - 206f, x + 74f, b - 196f, fill)
        c.drawRect(x + 60f, b - 150f, x + 82f, b - 140f, fill)
        fill.color = hex(0xFF6C1723)
        c.drawRect(x - 80f, b - 96f, x - 58f, b - 86f, fill)
        c.drawRect(x + 36f, b - 62f, x + 58f, b - 52f, fill)
        // Roof
        scratch.reset()
        scratch.moveTo(x, b - 434f)
        scratch.lineTo(x + 108f, b - 282f)
        scratch.lineTo(x - 108f, b - 282f)
        scratch.close()
        fill.color = hex(0xFF7C1E2B)
        c.drawPath(scratch, fill)
        scratch.reset()
        scratch.moveTo(x, b - 434f)
        scratch.lineTo(x + 108f, b - 282f)
        scratch.lineTo(x + 10f, b - 282f)
        scratch.close()
        fill.color = hex(0xFF691824)
        c.drawPath(scratch, fill)
        // Windows and door
        drawWindow(c, x - 28f, b - 252f, false)
        drawWindow(c, x - 28f, b - 182f, false)
        fill.color = hex(0xFF130909)
        c.drawRoundRect(x - 26f, b - 92f, x + 26f, b + 2f, 6f, 6f, fill)
        // Blades
        c.save()
        c.translate(x, b - 371f)
        c.rotate(windmillAngle)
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
        c.drawCircle(x, b - 371f, 13f, fill)
    }

    private fun drawWindow(c: Canvas, left: Float, top: Float, lit: Boolean) {
        val w = 56f
        val h = 42f
        if (!lit) {
            fill.color = hex(0xFFF3F1EC)
            c.drawRect(left, top, left + w, top + h, fill)
        }
        fill.color = if (lit) hex(0xFFFFD27A) else hex(0xFF0C0C0C)
        val g = 5f
        val pw = (w - g * 3f) / 2f
        val ph = (h - g * 3f) / 2f
        c.drawRect(left + g, top + g, left + g + pw, top + g + ph, fill)
        c.drawRect(left + g * 2f + pw, top + g, left + w - g, top + g + ph, fill)
        c.drawRect(left + g, top + g * 2f + ph, left + g + pw, top + h - g, fill)
        c.drawRect(left + g * 2f + pw, top + g * 2f + ph, left + w - g, top + h - g, fill)
    }

    private fun drawBushesAndGrass(c: Canvas) {
        val shift = px * 0.8f
        for (bush in bushes) {
            fill.color = bush.color
            c.drawCircle(bush.x + shift, bush.y, bush.r, fill)
        }
        fill.color = hex(0xFF2F5531)
        c.drawRect(-200f, grassTop, worldW + 200f, lakeTop + 1f, fill)
        fill.color = hex(0xFF27482A)
        c.drawRect(-200f, lakeTop - 6f, worldW + 200f, lakeTop + 1f, fill)
    }

    private fun drawDeer(c: Canvas, shift: Float) {
        val d = deer
        if (d.state == Deer.State.AWAY) return
        c.save()
        c.translate(d.x + shift, groundY)
        c.scale(d.dir * d.scale, d.scale)
        val bob = d.bob
        val run = d.state == Deer.State.RUN
        // Walk: diagonal pairs move together. Gallop: hind pair, then fore pair.
        val nearBack = d.phase
        val farBack = if (run) d.phase + 0.3f else d.phase + PI_F
        val nearFront = d.phase + PI_F + (if (run) 0f else 0.2f)
        val farFront = if (run) d.phase + PI_F + 0.3f else d.phase + 0.2f

        line.color = hex(0xFF7A5C42)
        drawLeg(c, -52f, -100f + bob, farBack, d.stride, true)
        drawLeg(c, 46f, -100f + bob, farFront, d.stride, false)

        c.save()
        c.translate(0f, bob)
        fill.color = hex(0xFFA47E58)
        c.drawPath(deerBody, fill)
        fill.color = hex(0xFFE8D3B0)
        c.drawPath(deerBelly, fill)
        c.drawPath(deerTail, fill)

        c.save()
        c.rotate(Math.toDegrees(d.headAngle.toDouble()).toFloat(), 52f, -128f)
        line.strokeWidth = 5f
        line.color = hex(0xFF3A291D)
        c.save()
        c.translate(-10f, 3f)
        c.drawPath(antler, line)
        c.restore()
        fill.color = hex(0xFFA47E58)
        c.drawPath(deerNeck, fill)
        c.drawPath(deerHead, fill)
        c.save()
        c.rotate(-18f * d.ear, 82f, -222f)
        fill.color = hex(0xFF8A6A4A)
        c.drawPath(deerEar, fill)
        c.restore()
        fill.color = hex(0xFFE8D3B0)
        c.drawCircle(124f, -191f, 8f, fill)
        fill.color = hex(0xFF1C1410)
        c.drawCircle(132f, -195f, 4.5f, fill)
        c.drawCircle(97f, -212f, 4.2f, fill)
        fill.color = hex(0xFFFFFFFF)
        c.drawCircle(98.5f, -213.5f, 1.3f, fill)
        line.strokeWidth = 5.5f
        line.color = hex(0xFF4A3526)
        c.drawPath(antler, line)
        c.restore()
        c.restore()

        line.color = hex(0xFF9A7554)
        drawLeg(c, -56f, -100f + bob, nearBack, d.stride, true)
        drawLeg(c, 50f, -100f + bob, nearFront, d.stride, false)
        c.restore()
    }

    private fun drawLeg(c: Canvas, hx: Float, hy: Float, p: Float, stride: Float, back: Boolean) {
        val a1 = stride * sin(p)
        val lift = stride * max(0f, cos(p)) * 1.1f
        val kx = hx + sin(a1) * 50f
        val ky = hy + cos(a1) * 50f
        val a2 = if (back) a1 - 0.12f - lift * 0.8f else a1 - lift * 1.2f
        val fx = kx + sin(a2) * 50f
        val fy = ky + cos(a2) * 50f
        line.strokeWidth = 13f
        c.drawLine(hx, hy, kx, ky, line)
        line.strokeWidth = 8f
        c.drawLine(kx, ky, fx, fy, line)
        fill.color = hex(0xFF2A1E16)
        c.drawCircle(fx, fy, 4.6f, fill)
    }

    private fun drawLake(c: Canvas) {
        fill.shader = lakeShader
        c.drawRect(-10f, lakeTop, worldW + 10f, worldH + 10f, fill)
        fill.shader = null

        // Mirrored landscape
        val save = c.save()
        c.clipRect(-200f, lakeTop, worldW + 200f, worldH + 10f)
        c.saveLayerAlpha(-200f, lakeTop, worldW + 200f, worldH + 10f, 105)
        c.translate(0f, lakeTop * 2f - 14f)
        c.scale(1f, -1f)
        for (p in peaks) drawPeak(c, p)
        for (tr in backTrees) drawTree(c, tr)
        for (tr in frontTrees) drawTree(c, tr)
        drawHill(c)
        drawWindmill(c, px * 0.62f)
        c.restoreToCount(save)

        fill.shader = lakeFadeShader
        c.drawRect(-10f, lakeTop, worldW + 10f, worldH + 10f, fill)
        fill.shader = null

        // Shimmer
        val shift = px * 0.9f
        line.strokeWidth = 3f
        for (s in shimmers) {
            val a = (0.35f + 0.35f * sin(t * 1.3f + s.phase)) * (90f + 40f * windEff)
            line.color = withAlpha(hex(0xFFFFFFFF), a.toInt())
            c.drawLine(s.x + shift, s.y, s.x + shift + s.len, s.y, line)
        }

        // Swans, far ones first
        swans.sortBy { it.y }
        for (s in swans) drawSwan(c, s, shift)

        // Ripples
        for (r in ripples) {
            if (!r.active || r.age < 0f) continue
            val p = clamp01(r.age / r.life)
            val rad = r.maxR * (0.15f + 0.85f * p)
            val a = ((1f - p) * (1f - p) * 210f * r.strength).toInt()
            line.strokeWidth = 2.4f
            line.color = withAlpha(hex(0xFFFFFFFF), a)
            val cx = r.x + shift
            c.drawOval(cx - rad, r.y - rad * 0.3f, cx + rad, r.y + rad * 0.3f, line)
            if (p > 0.12f) {
                val r2 = rad * 0.6f
                line.color = withAlpha(hex(0xFFFFFFFF), (a * 0.6f).toInt())
                c.drawOval(cx - r2, r.y - r2 * 0.3f, cx + r2, r.y + r2 * 0.3f, line)
            }
        }
    }

    private fun drawSwan(c: Canvas, s: Swan, shift: Float) {
        val k = swanScale(s.y)
        val f = if (abs(s.face) < 0.2f) (if (s.face < 0f) -0.2f else 0.2f) else s.face
        val bob = sin(s.phase * 1.6f) * 1.5f
        val x = s.x + shift
        // Reflection
        c.save()
        c.translate(x, s.y + 3f)
        c.scale(f * k, -k * 0.8f)
        drawSwanShape(c, 0.28f)
        c.restore()
        // Waterline
        line.strokeWidth = 2f
        line.color = withAlpha(hex(0xFFFFFFFF), 80)
        c.drawLine(x - 58f * k, s.y + 4f, x + 50f * k, s.y + 4f, line)
        // Swan
        c.save()
        c.translate(x, s.y + bob)
        c.scale(f * k, k)
        drawSwanShape(c, 1f)
        c.restore()
    }

    private fun drawSwanShape(c: Canvas, alpha: Float) {
        val a = (alpha * 255f).toInt()
        fill.color = withAlpha(hex(0xFFF4F3EE), a)
        c.drawPath(swanBody, fill)
        line.strokeWidth = 11f
        line.color = withAlpha(hex(0xFFF4F3EE), a)
        c.drawPath(swanNeck, line)
        fill.color = withAlpha(hex(0xFFDFE1DC), a)
        c.drawPath(swanWing, fill)
        fill.color = withAlpha(hex(0xFFF4F3EE), a)
        c.drawCircle(37f, -96f, 10f, fill)
        fill.color = withAlpha(hex(0xFFE58A3A), a)
        c.drawPath(swanBeak, fill)
        fill.color = withAlpha(hex(0xFF1A1A1A), a)
        c.drawCircle(44f, -96f, 3.6f, fill)
    }

    private fun drawBirds(c: Canvas) {
        val shift = px * 0.3f
        for (b in birds) {
            val f = if (abs(b.face) < 0.25f) (if (b.face < 0f) -0.25f else 0.25f) else b.face
            val sign = if (f < 0f) -1f else 1f
            val tilt = Math.toDegrees(atan2(b.vy.toDouble(), abs(b.vx).toDouble() + 1.0)).toFloat().coerceIn(-30f, 30f)
            c.save()
            c.translate(b.x + shift, b.y)
            c.rotate(tilt * sign)
            c.scale(f * b.size * 1.25f, b.size * 1.25f)
            val w = sin(b.flap) * b.amp
            drawWing(c, w * 0.85f, 2f, hex(0xFF2B2B31))
            fill.color = hex(0xFF1B1B1F)
            c.drawOval(-9f, -3.5f, 8f, 3.5f, fill)
            c.drawCircle(9f, -1.5f, 3.2f, fill)
            scratch.reset()
            scratch.moveTo(11.5f, -2.6f)
            scratch.lineTo(16f, -1.2f)
            scratch.lineTo(11.5f, 0f)
            scratch.close()
            c.drawPath(scratch, fill)
            drawWing(c, w, 0f, hex(0xFF1B1B1F))
            c.restore()
        }
    }

    private fun drawWing(c: Canvas, w: Float, dx: Float, color: Int) {
        scratch.reset()
        scratch.moveTo(3f + dx, -1f)
        scratch.quadTo(-1f + dx, -12f * w - 3f, -14f + dx, -17f * w - 1f)
        scratch.quadTo(-6f + dx, -4f * w, -5f + dx, 1.5f)
        scratch.close()
        fill.color = color
        c.drawPath(scratch, fill)
    }

    private fun drawPrecip(c: Canvas) {
        if (profile.rain > 0) {
            val slant = windDir * (60f + 260f * windEff)
            line.strokeWidth = 2f
            line.color = withAlpha(hex(0xFFE6EEF2), 110)
            for (i in 0 until min(profile.rain, drops.size)) {
                val d = drops[i]
                if (d.y < -500f) continue
                val k = d.len / d.vy
                c.drawLine(d.x, d.y, d.x - slant * k, d.y - d.len, line)
            }
        }
        if (profile.snow > 0) {
            fill.color = withAlpha(hex(0xFFFFFFFF), 220)
            for (i in 0 until min(profile.snow, flakes.size)) {
                val f = flakes[i]
                if (f.y < -500f) continue
                c.drawCircle(f.x, f.y, f.len, fill)
            }
        }
    }

    private fun drawFog(c: Canvas) {
        val fog = profile.fog
        if (fog < 0.01f) return
        val col = lerpColor(hex(0xFF5A6470), hex(0xFFD9DFE2), daylight)
        fill.color = withAlpha(col, (fog * 0.22f * 255f).toInt())
        c.drawRect(-10f, -10f, worldW + 10f, worldH + 10f, fill)
        for (b in fogBands) {
            fill.color = withAlpha(col, (fog * b.a * 255f).toInt())
            val y = b.yFrac * worldH
            c.drawRoundRect(b.x, y, b.x + b.w, y + b.h, b.h / 2f, b.h / 2f, fill)
        }
    }

    private fun drawOverlay(c: Canvas) {
        val night = ((1f - daylight) * 0.56f + grey * 0.1f + (if (profile.storm) 0.1f else 0f)).coerceIn(0f, 0.8f)
        if (night > 0.01f) {
            fill.color = withAlpha(hex(0xFF0A1430), (night * 255f).toInt())
            c.drawRect(-10f, -10f, worldW + 10f, worldH + 10f, fill)
        }
        val warm = warmth * 0.13f * (1f - grey * 0.6f)
        if (warm > 0.01f) {
            fill.color = withAlpha(hex(0xFFFF9248), (warm * 255f).toInt())
            c.drawRect(-10f, -10f, worldW + 10f, worldH + 10f, fill)
        }
    }

    private fun drawNightLights(c: Canvas) {
        val lit = smoothstep(0.55f, 0.15f, daylight)
        if (lit < 0.02f) return
        val x = wmX + px * 0.62f
        val b = wmBase
        val flicker = 0.9f + 0.1f * sin(t * 7f) * sin(t * 3.1f)
        softGlow(c, x, b - 215f, 20f, 150f, hex(0xFFFFC15A), lit * 0.6f * flicker)
        c.save()
        val alpha = (lit * 255f).toInt()
        c.saveLayerAlpha(x - 60f, b - 260f, x + 60f, b - 130f, alpha)
        drawWindow(c, x - 28f, b - 252f, true)
        drawWindow(c, x - 28f, b - 182f, true)
        c.restore()
        c.restore()
        // Reflection of the light on the lake
        for (i in 0 until 6) {
            val k = 1f - i / 6f
            fill.color = withAlpha(hex(0xFFFFC15A), (lit * 9f).toInt())
            c.drawOval(x - 60f * k, lakeTop + 95f - 70f * k, x + 60f * k, lakeTop + 95f + 70f * k, fill)
        }
    }

    private fun drawLightning(c: Canvas) {
        if (flash > 0.01f) {
            fill.color = withAlpha(hex(0xFFE8EEFF), (flash * 120f).toInt())
            c.drawRect(-10f, -10f, worldW + 10f, worldH + 10f, fill)
        }
        if (boltLife > 0f) {
            val a = clamp01(boltLife / 0.28f)
            line.strokeWidth = 14f
            line.color = withAlpha(hex(0xFFBFD0FF), (a * 90f).toInt())
            c.drawPath(bolt, line)
            line.strokeWidth = 4f
            line.color = withAlpha(hex(0xFFFFFFFF), (a * 255f).toInt())
            c.drawPath(bolt, line)
        }
    }
}
