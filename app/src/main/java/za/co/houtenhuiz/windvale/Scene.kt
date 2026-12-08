package za.co.houtenhuiz.windvale

import android.graphics.Bitmap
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
 * Windvale: an endless, slowly panning valley with 3D wildlife, live weather and
 * balloon shortcuts. World is 1000 units wide; height follows the screen.
 *
 * Designed and developed by Houtenhuiz Development Studio.
 */
class Scene {

    var onHaptic: ((Haptics.Kind) -> Unit)? = null
    var onLaunch: ((Shortcut) -> Boolean)? = null
    var iconFor: ((Shortcut) -> Bitmap?)? = null
    /** Called when the user drops a balloon somewhere new (slot, x and y as fractions of the screen). */
    var onBalloonMoved: ((Int, Float, Float) -> Unit)? = null
    /** In the settings preview balloons can be dragged straight away. */
    var instantDrag = false
    var lockScreen = false

    private val worldW = 1000f
    private var pxW = 0
    private var pxH = 0
    private var u = 1f
    private var worldH = 2000f
    private var ready = false
    private var lakeTop = 0f
    private var swanTop = 0f
    private var swanBottom = 0f

    private val env = Env()
    private val world = World(20261208L)
    private val r3d = Renderer3D()
    private val clock = ClockFace()
    private val balloonPainter = BalloonPainter()
    private val rnd = Random(2026)
    private var t = 0f

    private var settings = SceneSettings()
    private var weather = WeatherSnapshot.DEFAULT
    private var shortcuts: List<Shortcut> = emptyList()

    // Camera: endless pan plus home-screen parallax
    private var cam = 0.0
    private var pageTarget = 0.5f
    private var page = 0.5f
    private var camEff = 0.0

    // Environment
    private var profile = WeatherProfile.of(Condition.CLEAR)
    private var windBase = 0.3f
    private var wind = 0.3f
    private var gust = 0f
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
    private var sunPulse = 0f
    private var skyTop = 0
    private var skyBottom = 0
    private var cachedTop = 1
    private var cachedBottom = 1
    private var skyShader: Shader? = null
    private var lakeShader: Shader? = null
    private var lakeFadeShader: Shader? = null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val scratch = Path()

    // Life
    private val land = ArrayList<Animal>()
    private val water = ArrayList<Animal>()
    private val birds = ArrayList<Animal>()
    private var animalSeed = 1
    private var flockX = 500f
    private var flockY = 400f
    private var flockTX = 700f
    private var flockTY = 350f
    private var flockTimer = 10f
    private var behaviourClock = 0f
    private val cyclist = Cyclist()
    private val croc = Crocodile()
    private val eagle = Eagle()
    private val pendingDucks = ArrayList<Float>()
    private val pendingBirds = ArrayList<Float>()

    // Sky things
    private class Cloud(var x: Float, val y: Float, val puffs: FloatArray, val speed: Float) {
        var vx = 0f
        var alpha = 0f
        var fade = false
        var left = 0f
        var right = 0f
        fun measure() {
            left = Float.MAX_VALUE; right = -Float.MAX_VALUE
            var i = 0
            while (i < puffs.size) {
                left = min(left, puffs[i] - puffs[i + 2])
                right = max(right, puffs[i] + puffs[i + 2])
                i += 3
            }
        }
    }

    private val clouds = ArrayList<Cloud>()

    private class HotAir(var x: Double, var y: Float, val color: Int, val s: Float) {
        var burn = 0f
        var vy = 0f
    }

    private var hotAir: HotAir? = null
    private var hotAirTimer = 4f
    private val balloons = ArrayList<ShortcutBalloon>()

    // Water and weather
    private class Ripple {
        var active = false
        var x = 0.0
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

    private class Shimmer(var x: Float, val y: Float, val len: Float, val phase: Float)

    private val ripples = Array(64) { Ripple() }
    private val drops = Array(260) { Drop() }
    private val flakes = Array(160) { Drop() }
    private val shimmers = ArrayList<Shimmer>()
    private val stars = ArrayList<FloatArray>()
    private val bolt = Path()
    private var boltLife = 0f
    private var flash = 0f
    private var lightningTimer = 5f
    private var thunderDelay = -1f

    // Touch
    private var tracker: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var downT = 0L
    private var grabbed: World.Prop? = null
    private var grabAngle = 0f
    private var grabTicks = 0f
    private var grabMoved = 0f
    private var lastMoveT = 0L
    private var dragBalloon: ShortcutBalloon? = null
    private var dragOffX = 0f
    private var dragOffY = 0f

    // ---------------------------------------------------------------- setup

    fun resize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        if (ready && width == pxW && height == pxH) return
        pxW = width
        pxH = height
        u = width / worldW
        worldH = height / u
        lakeTop = worldH * 0.665f
        swanTop = lakeTop + 40f
        swanBottom = lakeTop + min(worldH * 0.22f, worldH - lakeTop - 110f)
        env.h = worldH
        env.lakeTop = lakeTop

        stars.clear()
        val sr = Random(5)
        repeat(110) { stars += floatArrayOf(sr.nextFloat() * 1000f, sr.nextFloat() * worldH * 0.55f, 0.8f + sr.nextFloat() * 2.2f, sr.nextFloat() * 6.28f) }
        shimmers.clear()
        val wr = Random(13)
        val depth = worldH - lakeTop
        repeat(46) {
            val y = lakeTop + 8f + wr.nextFloat() * depth
            shimmers += Shimmer(wr.nextFloat() * 1300f - 150f, y, 20f + 110f * ((y - lakeTop) / depth) * wr.nextFloat() + 15f, wr.nextFloat() * 6.28f)
        }
        if (clouds.isEmpty()) {
            repeat(5) { spawnCloud(rnd.nextFloat() * 1300f - 150f) }
        }
        cachedTop = 1
        lakeShader = null
        if (!ready) {
            flockX = 300f
            flockY = worldH * 0.22f
        }
        ready = true
        land.clear()
        water.clear()
        syncPopulation()
        layoutBalloons()
        envClock = 99f
    }

    fun applySettings(s: SceneSettings) {
        settings = s
        envClock = 99f
        if (ready) syncPopulation()
    }

    fun setWeather(w: WeatherSnapshot) {
        weather = w
        envClock = 99f
    }

    fun setShortcuts(list: List<Shortcut>) {
        shortcuts = list
        if (ready) layoutBalloons()
    }

    fun setOffset(x: Float) {
        pageTarget = x.coerceIn(0f, 1f)
    }

    private fun layoutBalloons() {
        val old = balloons.associateBy { it.slot }
        balloons.clear()
        val n = shortcuts.size
        for ((i, s) in shortcuts.withIndex()) {
            val b = old[i]?.also { it.shortcut = s } ?: ShortcutBalloon(s, i)
            if (s.px >= 0f && s.py >= 0f) {
                b.anchorX = s.px * worldW
                b.anchorY = s.py * worldH
            } else {
                b.anchorX = if (n == 1) 760f else 190f + 620f * i / max(1, n - 1)
                b.anchorY = worldH * (0.43f + 0.05f * ((i % 2) * 2 - 1) * 0.5f)
            }
            if (b.x == 0f) {
                b.x = b.anchorX
                b.y = b.anchorY
            }
            balloons += b
        }
    }

    private fun syncPopulation() {
        fun fill(list: ArrayList<Animal>, sp: Species, count: Int) {
            val cur = list.count { it.species == sp }
            if (cur < count) repeat(count - cur) { list += spawn(sp, initial = true) }
            if (cur > count) {
                var remove = cur - count
                val it = list.iterator()
                while (it.hasNext() && remove > 0) {
                    if (it.next().species == sp) {
                        it.remove(); remove--
                    }
                }
            }
        }
        fill(land, Species.BUCK, settings.bucks)
        fill(land, Species.DOE, settings.does)
        fill(land, Species.RABBIT, settings.rabbits)
        fill(land, Species.FOX, settings.foxes)
        fill(water, Species.SWAN, settings.swans)
        fill(water, Species.DUCK, settings.ducks)
        fill(birds, Species.BIRD, settings.birds)
    }

    private fun spawn(sp: Species, initial: Boolean): Animal {
        val a = Animal(sp, animalSeed++ * 7919)
        placeAnimal(a, initial, true)
        return a
    }

    /** Puts an animal somewhere on screen (initial) or just off the edge it will be seen from next. */
    private fun placeAnimal(a: Animal, initial: Boolean, ahead: Boolean) {
        val f = when (a.species.habitat) {
            Habitat.LAND -> World.FACTOR[World.MEADOW].toDouble()
            Habitat.WATER -> 1.0
            Habitat.AIR -> 0.0
        }
        val screenX = when {
            initial -> 60f + a.random() * 880f
            ahead -> 1150f + a.random() * 500f
            else -> -150f - a.random() * 400f
        }
        a.x = camEff * f + screenX
        a.depthK = a.random()
        when (a.species.habitat) {
            Habitat.LAND -> {
                a.state = Animal.State.GRAZE
                if (!initial) {
                    a.dir = if (ahead) -1f else 1f
                    a.state = Animal.State.WALK
                    a.timer = 6f
                }
                a.yaw = if (a.dir > 0f) 0f else PI_F
            }
            Habitat.WATER -> {
                a.y = swanTop + a.random() * (swanBottom - swanTop)
                a.tx = a.x
                a.ty = a.y
                a.timer = 0f
            }
            Habitat.AIR -> {
                a.x = (flockX + a.ox).toDouble()
                a.y = flockY + a.oy
            }
        }
    }

    private fun spawnCloud(x: Float) {
        val n = 3 + rnd.nextInt(4)
        val s = 0.7f + rnd.nextFloat() * 0.8f
        val puffs = FloatArray(n * 3)
        var px = 0f
        for (i in 0 until n) {
            val r = (30f + rnd.nextFloat() * 26f) * s * (if (i == 0 || i == n - 1) 0.75f else 1f)
            puffs[i * 3] = px
            puffs[i * 3 + 1] = -r * 0.45f + rnd.nextFloat() * 8f
            puffs[i * 3 + 2] = r
            px += r * 1.1f
        }
        val cl = Cloud(x, worldH * (0.04f + rnd.nextFloat() * 0.3f), puffs, 0.6f + rnd.nextFloat() * 0.8f)
        cl.measure()
        clouds += cl
    }

    // ---------------------------------------------------------------- update

    private fun scrollSpeed(): Float = when (settings.scroll) {
        "off" -> 0f
        "slow" -> 8f
        "fast" -> 34f
        else -> 16f
    }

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
        val windEff = wind + gust + naturalGust
        sunPulse = approach(sunPulse, 0f, 2.5f, dt)

        val speed = scrollSpeed()
        cam += (speed * dt).toDouble()
        page = approach(page, pageTarget, 7f, dt)
        camEff = cam + (if (settings.parallax) (page - 0.5f) * 260f else 0f).toDouble()

        env.t = t
        env.dt = dt
        env.wind = windEff
        env.windDir = windDir
        env.daylight = daylight
        env.windmillMul = settings.windmillSpeed
        computeColors()
        env.haze = skyBottom

        // Clouds drift with the wind and the pan
        val cloudShift = windDir * (6f + 26f * windEff) - speed * 0.06f
        val it = clouds.iterator()
        while (it.hasNext()) {
            val cl = it.next()
            cl.vx = approach(cl.vx, 0f, 0.4f, dt)
            cl.x += (cloudShift * cl.speed + cl.vx) * dt
            cl.alpha = approach(cl.alpha, if (cl.fade) 0f else 1f, if (cl.fade) 1.2f else 0.6f, dt)
            val off = cl.x + cl.right < -250f || cl.x + cl.left > 1250f
            if ((cl.fade && cl.alpha < 0.03f) || off) it.remove()
        }
        val want = profile.clouds.coerceAtLeast(2) + 1
        if (clouds.size < want) spawnCloud(if (cloudShift >= 0f) -340f else 1200f)

        // Decorative hot-air balloon
        if (settings.hotAir) {
            val h = hotAir
            if (h == null) {
                hotAirTimer -= dt
                if (hotAirTimer <= 0f && profile.rain == 0 && !profile.storm) {
                    hotAir = HotAir(cam * 0.2 + 1150.0 + rnd.nextFloat() * 200f, worldH * (0.14f + rnd.nextFloat() * 0.14f),
                        Shortcut.COLORS[rnd.nextInt(4)].second, 0.55f + rnd.nextFloat() * 0.25f)
                }
            } else {
                h.burn = approach(h.burn, 0f, 1.5f, dt)
                h.vy = approach(h.vy, -2f, 0.6f, dt)
                h.y += h.vy * dt
                h.x += (windDir * 6f * windEff * dt).toDouble()
                val sx = (h.x - camEff * 0.2).toFloat()
                if (sx < -250f || sx > 1700f || h.y < -200f) {
                    hotAir = null
                    hotAirTimer = 25f + rnd.nextFloat() * 40f
                }
            }
        } else {
            hotAir = null
        }

        for (b in balloons) b.update(dt, t)

        // Animals
        val fl = World.FACTOR[World.MEADOW].toDouble()
        for (a in land) {
            a.updateLand(dt)
            a.pose(t)
            val gTop = world.groundTop(a.x, worldH)
            a.y = lerp(gTop + 46f, lakeTop - 8f, a.depthK)
            val sx = a.x - camEff * fl
            if (sx < -420.0) placeAnimal(a, false, true)
            else if (sx > 1900.0) placeAnimal(a, false, false)
        }
        for (a in water) {
            a.updateWater(dt, swanTop, swanBottom)
            a.pose(t)
            val sx = a.x - camEff
            if (sx < -350.0) placeAnimal(a, false, true)
            else if (sx > 1800.0) placeAnimal(a, false, false)
            if (a.flee > 0f && a.random() < dt * 5f) {
                spawnRipple(a.x - cos(a.yaw) * 30.0, a.y + 4f, 40f * a.scale, 1.2f, 0.5f, 0f)
            }
        }
        updateCyclist(dt)
        updateCroc(dt)
        updateEagle(dt)
        updateRespawns(dt)
        behaviourClock -= dt
        if (behaviourClock <= 0f) {
            behaviourClock = 0.5f
            hunt()
        }
        updateBirds(dt)

        for (r in ripples) {
            if (!r.active) continue
            r.age += dt
            if (r.age > r.life) r.active = false
        }
        for (s in shimmers) {
            s.x -= (speed * dt) + windDir * -(4f + 10f * windEff) * dt
            if (s.x > 1170f) s.x = -170f
            if (s.x < -170f) s.x = 1170f
        }
        updatePrecip(dt, windEff)
        updateLightning(dt)
    }

    // ---------------------------------------------------------------- characters

    private fun updateCyclist(dt: Float) {
        val f = World.FACTOR[World.MEADOW].toDouble()
        if (!settings.cyclist) {
            cyclist.active = false
            return
        }
        cyclist.update(dt)
        if (!cyclist.active && cyclist.cooldown <= 0f) {
            val d = if (rnd.nextBoolean()) 1f else -1f
            cyclist.start(if (d > 0f) -140f else 1140f, camEff * f, d)
        }
        if (cyclist.active) {
            val gTop = world.groundTop(cyclist.x, worldH)
            cyclist.y = lerp(gTop + 46f, lakeTop - 8f, 0.55f)
            val sx = cyclist.x - camEff * f
            if (sx < -320.0 || sx > 1320.0) {
                cyclist.active = false
                cyclist.cooldown = 45f + rnd.nextFloat() * 75f
            }
        }
    }

    private fun updateCroc(dt: Float) {
        val c = croc
        if (!settings.croc) {
            c.state = Crocodile.State.HIDDEN
            c.rise = 0f
            c.prey = null
            c.caught = null
            return
        }
        c.swim += dt
        c.timer -= dt
        val k = waterScale(c.y)
        when (c.state) {
            Crocodile.State.HIDDEN -> {
                c.rise = approach(c.rise, 0f, 3f, dt)
                if (c.timer <= 0f) {
                    c.x = camEff + 160.0 + rnd.nextFloat() * 680.0
                    c.y = swanTop + 30f + rnd.nextFloat() * max(10f, swanBottom - swanTop - 30f)
                    c.dir = if (rnd.nextBoolean()) 1f else -1f
                    c.state = Crocodile.State.LURK
                    c.timer = 6f + rnd.nextFloat() * 6f
                    c.caught = null
                    spawnRipple(c.x, c.y, 90f * k, 1.4f, 0.6f, 0f)
                }
            }
            Crocodile.State.LURK -> {
                c.rise = approach(c.rise, 1f, 1.2f, dt)
                c.jaw = approach(c.jaw, 0f, 6f, dt)
                c.x += (c.dir * 6f * dt).toDouble()
                if (c.timer <= 0f) {
                    val duck = water.filter { it.species == Species.DUCK && (it.x - camEff) in 0.0..1000.0 && abs(it.x - c.x) < 700.0 }
                        .minByOrNull { abs(it.x - c.x) }
                    if (duck != null && rnd.nextFloat() < 0.7f) {
                        c.prey = duck
                        c.state = Crocodile.State.STALK
                        c.timer = 16f
                    } else if (rnd.nextFloat() < 0.35f) {
                        c.state = Crocodile.State.DIVE
                        c.timer = 1.6f
                    } else {
                        c.timer = 5f
                    }
                }
            }
            Crocodile.State.STALK -> {
                val p = c.prey
                if (p == null || p !in water || c.timer <= 0f) {
                    c.prey = null
                    c.state = Crocodile.State.LURK
                    c.timer = 4f
                } else {
                    c.rise = approach(c.rise, 0.8f, 1.5f, dt)
                    val head = c.x + c.dir * 150.0 * k
                    val want = if (p.x > c.x) 1f else -1f
                    if (want != c.dir && abs(p.x - c.x) > 60.0) c.dir = want
                    val dx = (p.x - head).toFloat()
                    c.x += (Math.signum(dx) * min(abs(dx), 40f * dt)).toDouble()
                    c.y = approach(c.y, p.y, 0.8f, dt)
                    if (abs(dx) < 34f && abs(p.y - c.y) < 26f) {
                        c.state = Crocodile.State.LUNGE
                        c.timer = 0.75f
                    }
                }
            }
            Crocodile.State.LUNGE -> {
                val elapsed = 0.75f - c.timer
                c.rise = approach(c.rise, 1.9f, 9f, dt)
                c.jaw = if (elapsed < 0.36f) approach(c.jaw, 1f, 14f, dt) else approach(c.jaw, 0f, 20f, dt)
                val p = c.prey
                if (elapsed >= 0.4f && c.caught == null && p != null && p in water) {
                    c.caught = p
                    water.remove(p)
                    pendingDucks += 30f + rnd.nextFloat() * 20f
                    val head = c.x + c.dir * 150.0 * k
                    spawnRipple(head, c.y, 140f * k, 1.6f, 1f, 0f)
                    spawnRipple(head, c.y, 90f * k, 1.3f, 0.8f, 0.15f)
                    for (o in water) if (abs(o.x - head) < 400.0) o.startle(head)
                }
                if (c.timer <= 0f) {
                    c.state = Crocodile.State.SINK
                    c.timer = 1.8f
                }
            }
            Crocodile.State.SINK -> {
                c.rise = approach(c.rise, -0.6f, 2.2f, dt)
                c.jaw = approach(c.jaw, 0f, 8f, dt)
                if (rnd.nextFloat() < dt * 6f) spawnRipple(c.x + (rnd.nextFloat() - 0.5f) * 200.0 * k, c.y, 60f * k, 1.2f, 0.6f, 0f)
                if (c.timer <= 0f) {
                    c.state = Crocodile.State.HIDDEN
                    c.timer = 35f + rnd.nextFloat() * 40f
                    c.caught = null
                    c.prey = null
                }
            }
            Crocodile.State.DIVE -> {
                c.rise = approach(c.rise, -0.6f, 4f, dt)
                c.jaw = approach(c.jaw, 0f, 10f, dt)
                if (c.timer <= 0f) {
                    c.state = Crocodile.State.HIDDEN
                    c.timer = 12f + rnd.nextFloat() * 18f
                    c.prey = null
                }
            }
        }
        if (c.state != Crocodile.State.HIDDEN) {
            val sx = c.x - camEff
            if (sx < -320.0 || sx > 1320.0) {
                c.state = Crocodile.State.HIDDEN
                c.rise = 0f
                c.timer = 15f + rnd.nextFloat() * 20f
                c.prey = null
            }
        }
    }

    private fun updateEagle(dt: Float) {
        val e = eagle
        if (!settings.eagle) {
            if (e.state != Eagle.State.AWAY) {
                e.carried?.let { birds += it }
                e.carried = null
                e.state = Eagle.State.AWAY
            }
            return
        }
        e.timer -= dt
        e.flap += dt * (if (e.amp > 0.6f) 7.5f else 2.5f)
        when (e.state) {
            Eagle.State.AWAY -> if (e.timer <= 0f && birds.size >= 2) {
                e.x = if (rnd.nextBoolean()) -160f else 1160f
                e.y = worldH * 0.05f
                e.vx = if (e.x < 0f) 120f else -120f
                e.vy = 30f
                e.circleX = 300f + rnd.nextFloat() * 400f
                e.circleY = worldH * (0.14f + rnd.nextFloat() * 0.1f)
                e.angle = 0f
                e.state = Eagle.State.SOAR
                e.timer = 7f + rnd.nextFloat() * 6f
            }
            Eagle.State.SOAR -> {
                e.angle += 0.45f * dt
                val tx = e.circleX + cos(e.angle) * 210f
                val ty = e.circleY + sin(e.angle) * 70f
                var dx = (tx - e.x) * 1.1f
                var dy = (ty - e.y) * 1.1f
                val m = hypot(dx, dy)
                if (m > 170f) { dx = dx / m * 170f; dy = dy / m * 170f }
                e.vx = approach(e.vx, dx, 1.2f, dt)
                e.vy = approach(e.vy, dy, 1.2f, dt)
                e.amp = approach(e.amp, 0.22f, 2f, dt)
                if (e.timer <= 0f) {
                    val candidates = birds.filter { it.scatter <= 0f }
                    val p = if (candidates.isNotEmpty()) candidates[rnd.nextInt(candidates.size)] else null
                    if (p != null && rnd.nextFloat() < 0.75f) {
                        e.prey = p
                        e.state = Eagle.State.DIVE
                        e.timer = 4.5f
                    } else {
                        e.state = Eagle.State.FLEE
                    }
                }
            }
            Eagle.State.DIVE -> {
                val p = e.prey
                if (p == null || p !in birds || e.timer <= 0f) {
                    e.prey = null
                    e.state = Eagle.State.FLEE
                } else {
                    val dx = p.x.toFloat() - e.x
                    val dy = p.y - e.y
                    val d = max(hypot(dx, dy), 1f)
                    e.vx = approach(e.vx, dx / d * 560f, 4f, dt)
                    e.vy = approach(e.vy, dy / d * 560f, 4f, dt)
                    e.amp = approach(e.amp, 0.12f, 6f, dt)
                    if (d < 260f) {
                        for (o in birds) if (o !== p && o.scatter <= 0f) {
                            val ox = o.x.toFloat() - e.x
                            val oy = o.y - e.y
                            val od = max(hypot(ox, oy), 1f)
                            o.vx = ox / od * 380f
                            o.vy = oy / od * 380f - 100f
                            o.scatter = 1.6f
                        }
                    }
                    if (d < 28f) {
                        birds.remove(p)
                        e.carried = p
                        e.prey = null
                        pendingBirds += 25f + rnd.nextFloat() * 20f
                        e.state = Eagle.State.CARRY
                    }
                }
            }
            Eagle.State.CARRY -> {
                e.vx = approach(e.vx, e.face * 260f, 1.5f, dt)
                e.vy = approach(e.vy, -130f, 1.5f, dt)
                e.amp = approach(e.amp, 1f, 4f, dt)
            }
            Eagle.State.FLEE -> {
                e.vx = approach(e.vx, e.face * 300f, 1.5f, dt)
                e.vy = approach(e.vy, -240f, 1.5f, dt)
                e.amp = approach(e.amp, 1f, 4f, dt)
            }
        }
        if (e.state != Eagle.State.AWAY) {
            e.x += e.vx * dt
            e.y += e.vy * dt
            if (abs(e.vx) > 8f) e.face = approach(e.face, if (e.vx > 0f) 1f else -1f, 4f, dt)
            val gone = e.x < -300f || e.x > 1300f || e.y < -250f
            if (gone && (e.state == Eagle.State.CARRY || e.state == Eagle.State.FLEE)) {
                e.state = Eagle.State.AWAY
                e.carried = null
                e.timer = 60f + rnd.nextFloat() * 90f
            }
        }
    }

    private fun updateRespawns(dt: Float) {
        for (i in pendingDucks.indices.reversed()) {
            pendingDucks[i] -= dt
            if (pendingDucks[i] <= 0f) {
                pendingDucks.removeAt(i)
                if (water.count { it.species == Species.DUCK } < settings.ducks) water += spawn(Species.DUCK, initial = false)
            }
        }
        for (i in pendingBirds.indices.reversed()) {
            pendingBirds[i] -= dt
            if (pendingBirds[i] <= 0f) {
                pendingBirds.removeAt(i)
                if (birds.size < settings.birds) {
                    val b = spawn(Species.BIRD, initial = false)
                    b.x = (if (rnd.nextBoolean()) -60.0 else 1060.0)
                    birds += b
                }
            }
        }
    }

    /** Foxes hunt rabbits (never catching them) and bucks chase foxes off. */
    private fun hunt() {
        val f = World.FACTOR[World.MEADOW].toDouble()
        fun onScreen(a: Animal): Boolean {
            val sx = a.x - camEff * f
            return sx > -50.0 && sx < 1050.0
        }
        for (fox in land) {
            if (fox.species != Species.FOX) continue
            // Keep the rabbit ahead of the fox
            if (fox.state == Animal.State.CHASE) {
                val prey = fox.target
                if (prey == null || !onScreen(fox)) {
                    fox.target = null
                    if (prey == null) fox.timer = 0f
                } else if (abs(prey.x - fox.x) < 260.0) {
                    prey.fleeFrom(fox)
                }
                continue
            }
            if (fox.busy || !onScreen(fox)) continue
            if (rnd.nextFloat() < 0.12f) {
                val prey = land.filter { it.species == Species.RABBIT && !it.busy && onScreen(it) && abs(it.x - fox.x) < 650.0 }
                    .minByOrNull { abs(it.x - fox.x) }
                if (prey != null) {
                    fox.chase(prey, 3.5f + rnd.nextFloat() * 2.5f)
                    if (abs(prey.x - fox.x) < 420.0) prey.fleeFrom(fox)
                }
            }
        }
        for (buck in land) {
            if (buck.species != Species.BUCK || buck.busy || !onScreen(buck)) continue
            val fox = land.filter { it.species == Species.FOX && onScreen(it) && it.state != Animal.State.RUN && abs(it.x - buck.x) < 520.0 }
                .minByOrNull { abs(it.x - buck.x) } ?: continue
            val odds = if (fox.state == Animal.State.CHASE) 0.35f else 0.08f
            if (rnd.nextFloat() < odds) {
                buck.chase(fox, 2.5f + rnd.nextFloat() * 1.5f)
                fox.target = null
                fox.fleeFrom(buck)
                fox.timer = 3.2f
            }
        }
        // A fox being charged keeps running
        for (fox in land) {
            if (fox.species != Species.FOX || fox.state != Animal.State.RUN) continue
            val b = fox.chasedBy ?: continue
            if (b.state == Animal.State.CHASE && abs(b.x - fox.x) < 300.0) fox.fleeFrom(b)
        }
    }

    private fun updateBirds(dt: Float) {
        if (birds.isEmpty()) return
        flockTimer -= dt
        val dx = flockTX - flockX
        val dy = flockTY - flockY
        val d = hypot(dx, dy)
        if (d < 40f || flockTimer <= 0f) pickFlockTarget()
        if (d > 0.01f) {
            flockX += dx / d * 62f * dt
            flockY += dy / d * 62f * dt
        }
        for (b in birds) {
            val bx = b.x.toFloat()
            val tx = flockX + b.ox + sin(t * 0.7f + b.ox) * 18f
            val ty = flockY + b.oy + cos(t * 0.9f + b.oy) * 12f
            if (b.scatter > 0f) {
                b.scatter -= dt
                b.vx *= exp(-0.7f * dt)
                b.vy *= exp(-0.7f * dt)
            } else {
                var desX = (tx - bx) * 0.9f
                var desY = (ty - b.y) * 0.9f
                val m = hypot(desX, desY)
                if (m > 170f) {
                    desX = desX / m * 170f
                    desY = desY / m * 170f
                }
                b.vx = approach(b.vx, desX, 1.4f, dt)
                b.vy = approach(b.vy, desY, 1.4f, dt)
            }
            b.x = (bx + b.vx * dt).toDouble()
            b.y += b.vy * dt
            val gliding = b.scatter <= 0f && sin(t * 0.5f + b.oy) > 0.55f
            b.amp = approach(b.amp, if (gliding) 0.2f else 1f, 3f, dt)
            b.phase += dt * (if (b.scatter > 0f) 27f else 10f + abs(b.vx) / 40f) * (if (gliding) 0.4f else 1f)
            val target = if (b.vx >= 0f) 0.12f else PI_F - 0.12f
            b.yaw = approach(b.yaw, target, 4f, dt)
            b.pose(t)
        }
    }

    private fun pickFlockTarget() {
        if (rnd.nextFloat() < 0.18f) {
            flockTX = if (rnd.nextBoolean()) -420f else 1420f
            flockTY = worldH * (0.08f + rnd.nextFloat() * 0.3f)
        } else {
            flockTX = 80f + rnd.nextFloat() * 840f
            flockTY = worldH * (0.06f + rnd.nextFloat() * 0.4f)
        }
        flockTimer = 9f + rnd.nextFloat() * 9f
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
        val offsetMs = if (weather.fetchedAt > 0L) weather.utcOffsetSec * 1000L else TimeZone.getDefault().getOffset(now).toLong()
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
        // Misty, muted valley palette
        var top = lerpColor(hex(0xFF070E1F), hex(0xFF5B7F8B), daylight)
        var bottom = lerpColor(hex(0xFF1E2C47), hex(0xFFB9C7C2), daylight)
        top = lerpColor(top, hex(0xFF4B5A86), warmth * 0.45f)
        bottom = lerpColor(bottom, hex(0xFFF0A372), warmth * 0.75f)
        val greyTop = lerpColor(hex(0xFF1C2128), hex(0xFF7D888F), daylight)
        val greyBottom = lerpColor(hex(0xFF2A3038), hex(0xFFAEB6BA), daylight)
        skyTop = lerpColor(top, greyTop, grey)
        skyBottom = lerpColor(bottom, greyBottom, grey)
        env.waterTop = lerpColor(skyBottom, hex(0xFF7E9EA9), 0.5f)
        env.waterBottom = lerpColor(skyTop, hex(0xFF5D8597), 0.55f)
    }

    private fun updatePrecip(dt: Float, windEff: Float) {
        val slant = windDir * (60f + 260f * windEff)
        for (i in drops.indices) {
            val d = drops[i]
            if (i >= profile.rain) {
                d.y = -9999f
                continue
            }
            if (d.y < -600f || d.y > d.target) {
                val fresh = d.y < -600f
                if (!fresh && d.target > lakeTop && rnd.nextFloat() < 0.3f) {
                    spawnRipple(camEff + d.x, d.target, 14f + rnd.nextFloat() * 12f, 0.55f, 0.55f, 0f)
                }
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

    private fun spawnRipple(x: Double, y: Float, maxR: Float, life: Float, strength: Float, delay: Float) {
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

    private fun waterScale(y: Float): Float = lerp(0.62f, 1.05f, clamp01((y - swanTop) / max(1f, swanBottom - swanTop)))

    // ---------------------------------------------------------------- touch

    fun handleTouch(e: MotionEvent): Boolean {
        if (!ready) return false
        val wx = e.x / u
        val wy = e.y / u
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tracker?.recycle()
                tracker = VelocityTracker.obtain().also { it.addMovement(e) }
                downX = e.x
                downY = e.y
                downT = e.eventTime
                lastMoveT = e.eventTime
                dragBalloon = balloons.lastOrNull { it.bounds.contains(wx, wy) }
                dragBalloon?.let {
                    dragOffX = it.anchorX - wx
                    dragOffY = it.anchorY - wy
                }
                grabbed = if (dragBalloon == null) millAt(wx, wy) else null
                grabbed?.let { grabAngle = millAngle(it, wx, wy); grabTicks = 0f; grabMoved = 0f }
            }
            MotionEvent.ACTION_MOVE -> {
                tracker?.addMovement(e)
                val db = dragBalloon
                if (db != null) {
                    val held = e.eventTime - downT
                    val moved = hypot(e.x - downX, e.y - downY) / u
                    // Hold briefly (or drag straight away in the preview), then move
                    if (!db.dragging && moved > 18f && (instantDrag || held > 280L)) {
                        db.dragging = true
                        onHaptic?.invoke(Haptics.Kind.TAP)
                    }
                    if (db.dragging) {
                        db.anchorX = (wx + dragOffX).coerceIn(70f, worldW - 70f)
                        db.anchorY = (wy + dragOffY).coerceIn(worldH * 0.06f, worldH * 0.9f)
                    }
                    return true
                }
                val g = grabbed
                if (g != null) {
                    val a = millAngle(g, wx, wy)
                    var d = a - grabAngle
                    while (d > PI_F) d -= 2f * PI_F
                    while (d < -PI_F) d += 2f * PI_F
                    grabAngle = a
                    val dtm = ((e.eventTime - lastMoveT).coerceAtLeast(8L)) / 1000f
                    lastMoveT = e.eventTime
                    g.spin = (d / dtm).coerceIn(-30f, 30f)
                    grabMoved += abs(d)
                    grabTicks += abs(d)
                    if (grabTicks > 0.6f) {
                        grabTicks = 0f
                        onHaptic?.invoke(Haptics.Kind.TICK)
                    }
                }
            }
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
                val db = dragBalloon
                dragBalloon = null
                if (db != null && db.dragging) {
                    db.dragging = false
                    onBalloonMoved?.invoke(db.slot, db.anchorX / worldW, db.anchorY / worldH)
                    onHaptic?.invoke(Haptics.Kind.POP)
                    return true
                }
                val g = grabbed
                grabbed = null
                if (g != null && grabMoved > 0.3f) return true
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
                grabbed = null
                dragBalloon?.let {
                    if (it.dragging) {
                        it.dragging = false
                        onBalloonMoved?.invoke(it.slot, it.anchorX / worldW, it.anchorY / worldH)
                    }
                }
                dragBalloon = null
            }
        }
        return false
    }

    fun tapAtPixel(x: Float, y: Float) {
        if (!ready) return
        tap(x / u, y / u)
    }

    private fun millAt(wx: Float, wy: Float): World.Prop? {
        for (i in env.mills.indices) {
            val p = env.mills[i]
            if (hypot(wx - env.millX[i], wy - env.millY[i]) < 270f * p.s) return p
        }
        return null
    }

    private fun millAngle(p: World.Prop, wx: Float, wy: Float): Float {
        val i = env.mills.indexOf(p)
        if (i < 0) return 0f
        return atan2(wy - env.millY[i], wx - env.millX[i])
    }

    private fun haptic(k: Haptics.Kind) {
        onHaptic?.invoke(k)
    }

    private fun tap(wx: Float, wy: Float) {
        // Shortcut balloons first
        for (b in balloons) {
            if (b.bounds.contains(wx, wy)) {
                b.squash = 1f
                val ok = onLaunch?.invoke(b.shortcut) ?: false
                if (ok) {
                    haptic(Haptics.Kind.POP)
                    b.rise = 40f
                } else {
                    haptic(Haptics.Kind.TAP)
                    b.shake = 1f
                }
                return
            }
        }
        if (!clock.bounds.isEmpty && clock.bounds.contains(wx, wy)) {
            haptic(Haptics.Kind.TAP)
            return
        }
        if (eagle.state != Eagle.State.AWAY && eagle.bounds.contains(wx, wy)) {
            val carried = eagle.carried
            if (carried != null) {
                // It lets go and the bird escapes
                carried.x = eagle.x.toDouble()
                carried.y = eagle.y + 24f
                carried.vx = (rnd.nextFloat() - 0.5f) * 300f
                carried.vy = 160f
                carried.scatter = 1.8f
                birds += carried
                if (pendingBirds.isNotEmpty()) pendingBirds.removeAt(0)
                eagle.carried = null
            }
            eagle.prey = null
            eagle.state = Eagle.State.FLEE
            haptic(Haptics.Kind.FLUTTER)
            return
        }
        if (cyclist.active && cyclist.bounds.contains(wx, wy)) {
            val sx = (cyclist.x - camEff * World.FACTOR[World.MEADOW]).toFloat()
            val fell = cyclist.push(wx, sx)
            haptic(if (fell) Haptics.Kind.HOP else Haptics.Kind.TAP)
            return
        }
        if (croc.visible && croc.bounds.contains(wx, wy)) {
            croc.state = Crocodile.State.DIVE
            croc.timer = 1.4f
            croc.prey = null
            spawnRipple(croc.x, croc.y, 160f * waterScale(croc.y), 1.6f, 1f, 0f)
            spawnRipple(croc.x, croc.y, 100f * waterScale(croc.y), 1.3f, 0.7f, 0.2f)
            haptic(Haptics.Kind.SPLASH)
            return
        }
        hotAir?.let { h ->
            val hx = (h.x - camEff * 0.2).toFloat()
            if (hypot(wx - hx, wy - h.y) < 120f * h.s) {
                h.burn = 1f
                h.vy = -70f
                haptic(Haptics.Kind.SPIN)
                return
            }
        }
        for (b in birds) {
            if (hypot(b.x.toFloat() - wx, b.y - 2f - wy) < 60f) {
                for (o in birds) {
                    val dx = o.x.toFloat() - wx
                    val dy = o.y - wy
                    val d = max(hypot(dx, dy), 1f)
                    val sp = 260f + rnd.nextFloat() * 220f
                    o.vx = dx / d * sp + rnd.nextFloat() * 120f - 60f
                    o.vy = dy / d * sp - 140f
                    o.scatter = 1.3f + rnd.nextFloat() * 0.9f
                }
                flockX = wx
                flockY = wy
                pickFlockTarget()
                haptic(Haptics.Kind.FLUTTER)
                return
            }
        }
        // Land animals, nearest first
        val landHit = land.filter { it.catchable && it.bounds.contains(wx, wy) }.maxByOrNull { it.depthK }
        if (landHit != null) {
            landHit.startle(camEff * World.FACTOR[World.MEADOW] + wx)
            haptic(when (landHit.species) {
                Species.RABBIT -> Haptics.Kind.HOP
                Species.FOX -> Haptics.Kind.RUSTLE
                else -> Haptics.Kind.GALLOP
            })
            return
        }
        val waterHit = water.filter { it.bounds.contains(wx, wy) }.maxByOrNull { it.y }
        if (waterHit != null) {
            splash(camEff + wx, wy)
            haptic(Haptics.Kind.SPLASH)
            return
        }
        millAt(wx, wy)?.let {
            it.spin += 5f
            haptic(Haptics.Kind.SPIN)
            return
        }
        for (cl in clouds) {
            if (cl.fade) continue
            if (wx > cl.x + cl.left && wx < cl.x + cl.right && abs(wy - cl.y) < 70f) {
                splitCloud(cl, wx)
                haptic(Haptics.Kind.POOF)
                return
            }
        }
        if (daylight > 0.3f && hypot(wx - sunX, wy - sunY) < 125f) {
            sunPulse = 1f
            haptic(Haptics.Kind.TICK)
            return
        }
        if (wy > lakeTop) {
            splash(camEff + wx, wy)
            haptic(Haptics.Kind.SPLASH)
            return
        }
        if (wy < lakeTop - 200f) {
            gust += 0.7f
            haptic(Haptics.Kind.RUSTLE)
        }
    }

    private fun splitCloud(cl: Cloud, wx: Float) {
        val local = wx - cl.x
        val leftP = ArrayList<Float>()
        val rightP = ArrayList<Float>()
        var i = 0
        while (i < cl.puffs.size) {
            val target = if (cl.puffs[i] < local) leftP else rightP
            target += cl.puffs[i]; target += cl.puffs[i + 1]; target += cl.puffs[i + 2]
            i += 3
        }
        clouds.remove(cl)
        for ((list, push) in listOf(leftP to -1f, rightP to 1f)) {
            if (list.isEmpty()) continue
            // Each half puffs up a little as it drifts apart
            val arr = list.toFloatArray()
            var k = 0
            while (k < arr.size) {
                arr[k + 2] *= 0.92f
                k += 3
            }
            val piece = Cloud(cl.x + push * 14f, cl.y + push * -6f, arr, cl.speed)
            piece.vx = push * (60f + rnd.nextFloat() * 30f)
            piece.alpha = cl.alpha
            piece.fade = arr.size <= 3
            piece.measure()
            clouds += piece
        }
    }

    private fun splash(x: Double, y: Float) {
        val k = waterScale(y)
        spawnRipple(x, y, 120f * k + 40f, 1.6f, 1f, 0f)
        spawnRipple(x, y, 80f * k + 30f, 1.4f, 0.8f, 0.18f)
        spawnRipple(x, y, 50f * k + 20f, 1.2f, 0.6f, 0.36f)
        for (a in water) {
            if (hypot((a.x - x).toFloat(), (a.y - y) * 2f) < 300f) a.startle(x)
        }
    }

    private fun flick(wx: Float, wy: Float, vx: Float, vy: Float) {
        val sp = max(hypot(vx, vy), 1f)
        val dx = vx / sp
        val dy = vy / sp
        val length = (sp * 0.22f).coerceIn(160f, 520f)
        val x0 = camEff + wx
        for (i in 0 until 8) {
            val f = i / 7f
            val y = (wy + dy * length * f * 0.5f).coerceIn(lakeTop + 6f, worldH - 10f)
            spawnRipple(x0 + dx * length * f, y, (55f + 40f * (1f - f)) * waterScale(y) + 18f, 1.5f, 0.9f - f * 0.4f, f * 0.35f)
        }
        for (a in water) {
            val rx = (a.x - x0).toFloat()
            val ry = (a.y - wy) * 2f
            val along = rx * dx + ry * dy
            val perp = abs(rx * dy - ry * dx)
            if (along > -80f && along < length + 260f && perp < 260f) {
                a.flee = 1.8f
                a.tx = a.x + dx * 300.0
                a.ty = (a.y + dy * 120f).coerceIn(swanTop, swanBottom)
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
        r3d.pixelScale = u
        r3d.beginFrame()
        env.lightCount = 0
        val c = canvas

        // Clear every pixel, then paint the sky fully opaque. (Paint alpha left over from the
        // previous frame would otherwise make the gradient see-through and leave trails.)
        c.drawColor(skyBottom or (0xFF shl 24))
        fill.color = hex(0xFF000000)
        fill.shader = skyShader
        c.drawRect(-10f, -10f, worldW + 10f, lakeTop + 10f, fill)
        fill.shader = null
        drawStars(c)
        drawSunMoon(c)
        drawClouds(c)
        drawHotAir(c)
        drawBirds(c)

        world.drawBackground(c, camEff, env, false)
        drawLandAnimals(c)
        eagle.draw(c, t)
        drawLake(c)
        world.drawShore(c, camEff, env)
        drawWaterAnimals(c)
        drawRipples(c)
        drawPrecip(c)
        drawFog(c)
        drawOverlay(c)
        drawLights(c)
        drawLightning(c)

        val night = 1f - daylight
        for (b in balloons) balloonPainter.draw(c, b, settings.balloonLabels, t, night)
        if (!lockScreen || settings.clockOnLock) clock.draw(c, worldH, daylight, settings, 0f) else clock.bounds.setEmpty()
        canvas.restore()
    }

    private fun rebuildShaders() {
        if (skyTop == cachedTop && skyBottom == cachedBottom && skyShader != null && lakeShader != null) return
        cachedTop = skyTop
        cachedBottom = skyBottom
        skyShader = LinearGradient(0f, 0f, 0f, lakeTop, skyTop, skyBottom, Shader.TileMode.CLAMP)
        lakeShader = LinearGradient(0f, lakeTop, 0f, worldH, env.waterTop, env.waterBottom, Shader.TileMode.CLAMP)
        lakeFadeShader = LinearGradient(0f, lakeTop, 0f, worldH, withAlpha(env.waterTop, 70), withAlpha(env.waterBottom, 225), Shader.TileMode.CLAMP)
    }

    private fun softGlow(c: Canvas, x: Float, y: Float, inner: Float, outer: Float, color: Int, strength: Float) {
        if (strength <= 0.005f) return
        val steps = 10
        fill.color = withAlpha(color, (strength * 255f / steps).toInt().coerceAtLeast(1))
        for (i in 0 until steps) {
            val k = i / (steps - 1f)
            c.drawCircle(x, y, lerp(outer, inner, k * k), fill)
        }
    }

    private fun drawStars(c: Canvas) {
        val vis = (1f - daylight) * (1f - daylight) * (1f - grey)
        if (vis < 0.02f) return
        for (s in stars) {
            val tw = 0.55f + 0.45f * sin(t * 1.7f + s[3])
            fill.color = withAlpha(hex(0xFFFFF8E6), (vis * tw * 230f).toInt())
            c.drawCircle(s[0], s[1], s[2], fill)
        }
    }

    private fun drawSunMoon(c: Canvas) {
        sunX = lerp(120f, 880f, sunP)
        sunY = worldH * (0.44f - 0.29f * sunE)
        val sunVis = clamp01(sunE * 6f + 0.6f) * (1f - grey * 0.75f) * profile.sunVisibility
        if (sunVis > 0.01f) {
            val r = 74f * (1f + sunPulse * 0.12f)
            val glow = lerpColor(hex(0xFFFFF1C8), hex(0xFFFFC48A), warmth)
            softGlow(c, sunX, sunY, r * 1.05f, r * (2.5f + sunPulse * 0.4f), glow, sunVis * (0.5f + 0.3f * sunPulse))
            fill.color = withAlpha(lerpColor(hex(0xFFE6DDB8), hex(0xFFF09A5A), warmth), (sunVis * 255f).toInt())
            c.drawCircle(sunX, sunY, r, fill)
        }
        val moonVis = (1f - daylight) * (1f - grey * 0.8f)
        if (moonVis > 0.01f) {
            val mx = lerp(120f, 880f, moonP)
            val my = worldH * (0.44f - 0.27f * sin(PI_F * moonP))
            softGlow(c, mx, my, 64f, 170f, hex(0xFFE9E6D4), moonVis * 0.35f)
            fill.color = withAlpha(hex(0xFFE9E6D4), (moonVis * 255f).toInt())
            c.drawCircle(mx, my, 62f, fill)
            fill.color = withAlpha(hex(0xFFCFCBB6), (moonVis * 255f).toInt())
            c.drawCircle(mx - 18f, my - 12f, 11f, fill)
            c.drawCircle(mx + 16f, my + 14f, 8f, fill)
        }
    }

    private fun drawClouds(c: Canvas) {
        val base = lerpColor(hex(0xFFD3DCDC), hex(0xFF8A959C), grey)
        for (cl in clouds) {
            if (cl.alpha < 0.02f) continue
            fill.color = withAlpha(base, (cl.alpha * 235f).toInt())
            var i = 0
            var minX = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var maxR = 0f
            while (i < cl.puffs.size) {
                val px = cl.x + cl.puffs[i]
                c.drawCircle(px, cl.y + cl.puffs[i + 1], cl.puffs[i + 2], fill)
                minX = min(minX, px)
                maxX = max(maxX, px)
                maxR = max(maxR, cl.puffs[i + 2])
                i += 3
            }
            c.drawRoundRect(minX - maxR * 0.4f, cl.y - 6f, maxX + maxR * 0.6f, cl.y + maxR * 0.55f, maxR * 0.5f, maxR * 0.5f, fill)
        }
    }

    private fun drawHotAir(c: Canvas) {
        val h = hotAir ?: return
        val x = (h.x - camEff * 0.2).toFloat()
        c.save()
        c.translate(x, h.y)
        c.scale(h.s, h.s)
        line.color = hex(0xFF5A4636)
        line.strokeWidth = 2.5f
        c.drawLine(-24f, 52f, -15f, 86f, line)
        c.drawLine(24f, 52f, 15f, 86f, line)
        fill.color = hex(0xFF9A6A3E)
        c.drawRoundRect(-18f, 84f, 18f, 110f, 4f, 4f, fill)
        if (h.burn > 0.02f) softGlow(c, 0f, 60f, 4f, 30f, hex(0xFFFFB347), h.burn)
        scratch.reset()
        scratch.moveTo(-26f, 54f)
        scratch.cubicTo(-88f, 0f, -80f, -94f, 0f, -96f)
        scratch.cubicTo(80f, -94f, 88f, 0f, 26f, 54f)
        scratch.close()
        fill.color = h.color
        c.drawPath(scratch, fill)
        c.save()
        c.clipPath(scratch)
        fill.color = hex(0xFFF4F1EA)
        c.drawRect(-48f, -100f, -22f, 60f, fill)
        c.drawRect(-6f, -100f, 6f, 60f, fill)
        c.drawRect(22f, -100f, 48f, 60f, fill)
        c.restore()
        c.restore()
    }

    /** Birds stay crisp 2D silhouettes: they are small and fast. */
    private fun drawBirds(c: Canvas) {
        for (b in birds) {
            val face = cos(b.yaw)
            val f = if (abs(face) < 0.25f) (if (face < 0f) -0.25f else 0.25f) else face
            val sign = if (f < 0f) -1f else 1f
            val tilt = Math.toDegrees(atan2(b.vy.toDouble(), abs(b.vx).toDouble() + 1.0)).toFloat().coerceIn(-30f, 30f)
            val x = b.x.toFloat()
            val size = 1.5f
            c.save()
            c.translate(x, b.y)
            c.rotate(tilt * sign)
            c.scale(f * size, size)
            val w = sin(b.phase) * b.amp
            wing(c, w * 0.85f, 2f, hex(0xFF2B2B31))
            fill.color = hex(0xFF1B1B1F)
            c.drawOval(-9f, -3.5f, 8f, 3.5f, fill)
            c.drawCircle(9f, -1.5f, 3.2f, fill)
            scratch.reset()
            scratch.moveTo(11.5f, -2.6f); scratch.lineTo(16f, -1.2f); scratch.lineTo(11.5f, 0f); scratch.close()
            c.drawPath(scratch, fill)
            scratch.reset()
            scratch.moveTo(-8f, -1f); scratch.lineTo(-17f, -4f); scratch.lineTo(-17f, 3f); scratch.close()
            c.drawPath(scratch, fill)
            wing(c, w, 0f, hex(0xFF1B1B1F))
            c.restore()
            b.bounds.set(x - 30f, b.y - 30f, x + 30f, b.y + 30f)
        }
    }

    private fun wing(c: Canvas, w: Float, dx: Float, color: Int) {
        scratch.reset()
        scratch.moveTo(3f + dx, -1f)
        scratch.quadTo(-1f + dx, -12f * w - 3f, -14f + dx, -17f * w - 1f)
        scratch.quadTo(-6f + dx, -4f * w, -5f + dx, 1.5f)
        scratch.close()
        fill.color = color
        c.drawPath(scratch, fill)
    }

    private fun drawLandAnimals(c: Canvas) {
        val f = World.FACTOR[World.MEADOW].toDouble()
        land.sortBy { it.depthK }
        var cyclistDrawn = !cyclist.active
        for (a in land) {
            if (!cyclistDrawn && a.depthK > 0.55f) {
                drawCyclist(c)
                cyclistDrawn = true
            }
            val sx = (a.x - camEff * f).toFloat()
            if (sx < -300f || sx > 1300f) {
                a.bounds.setEmpty()
                continue
            }
            val s = a.scale
            fill.color = withAlpha(hex(0xFF1E2E16), 60)
            val w = when (a.species) {
                Species.RABBIT -> 30f
                Species.FOX -> 55f
                else -> 75f
            } * s
            c.drawOval(sx - w, a.y - 6f * s, sx + w, a.y + 6f * s, fill)
            r3d.render(c, a.model, a.yaw, 0.22f, s, sx, a.y - a.bodyLift * s, 1f, false, a.bounds)
        }
        if (!cyclistDrawn) drawCyclist(c)
    }

    private fun drawCyclist(c: Canvas) {
        val sx = (cyclist.x - camEff * World.FACTOR[World.MEADOW]).toFloat()
        if (sx < -300f || sx > 1300f) {
            cyclist.bounds.setEmpty()
            return
        }
        fill.color = withAlpha(hex(0xFF1E2E16), 60)
        c.drawOval(sx - 70f, cyclist.y - 5f, sx + 70f, cyclist.y + 5f, fill)
        cyclist.draw(c, sx, t, 0.9f)
    }

    private fun drawLake(c: Canvas) {
        fill.color = hex(0xFF000000)
        fill.shader = lakeShader
        c.drawRect(-10f, lakeTop, worldW + 10f, worldH + 10f, fill)
        fill.shader = null
        val save = c.save()
        c.clipRect(-200f, lakeTop, worldW + 200f, worldH + 10f)
        c.saveLayerAlpha(-200f, lakeTop, worldW + 200f, worldH + 10f, 100)
        c.translate(0f, lakeTop * 2f - 10f)
        c.scale(1f, -1f)
        world.drawBackground(c, camEff, env, true)
        c.restoreToCount(save)
        fill.color = hex(0xFF000000)
        fill.shader = lakeFadeShader
        c.drawRect(-10f, lakeTop, worldW + 10f, worldH + 10f, fill)
        fill.shader = null
        line.strokeWidth = 3f
        for (s in shimmers) {
            val a = (0.35f + 0.35f * sin(t * 1.3f + s.phase)) * (90f + 40f * env.wind)
            line.color = withAlpha(hex(0xFFFFFFFF), a.toInt())
            c.drawLine(s.x, s.y, s.x + s.len, s.y, line)
        }
        fill.color = hex(0xFF2F5531)
        c.drawRect(-10f, lakeTop - 2f, worldW + 10f, lakeTop + 3f, fill)
    }

    private fun drawWaterAnimals(c: Canvas) {
        water.sortBy { it.y }
        var crocDrawn = false
        for (a in water) {
            if (!crocDrawn && a.y > croc.y) {
                drawCroc(c)
                crocDrawn = true
            }
            val sx = (a.x - camEff).toFloat()
            if (sx < -200f || sx > 1200f) {
                a.bounds.setEmpty()
                continue
            }
            val s = a.scale * waterScale(a.y)
            r3d.render(c, a.model, a.yaw, 0.35f, s, sx, a.y + 3f, 0.3f, true, null)
            line.strokeWidth = 2f
            line.color = withAlpha(hex(0xFFFFFFFF), 80)
            c.drawLine(sx - 50f * s, a.y + 4f, sx + 50f * s, a.y + 4f, line)
            r3d.render(c, a.model, a.yaw, 0.35f, s, sx, a.y + sin(a.phase * 1.6f) * 1.2f, 1f, false, a.bounds)
        }
        if (!crocDrawn) drawCroc(c)
    }

    private fun drawCroc(c: Canvas) {
        if (croc.state == Crocodile.State.HIDDEN && croc.rise < 0.02f) {
            croc.bounds.setEmpty()
            return
        }
        val sx = (croc.x - camEff).toFloat()
        val k = waterScale(croc.y)
        croc.draw(c, sx, k, t)
        // The unlucky duck, held in the jaws as the croc goes under
        val d = croc.caught ?: return
        val above = croc.rise
        if (above < -0.2f) return
        val hx = sx + croc.dir * 135f * k
        val hy = croc.y + 14f - (min(above, 1f) * 13f + clamp01(above - 1f) * 22f) - 10f * k
        val save = c.save()
        c.clipRect(hx - 80f, hy - 120f, hx + 80f, croc.y + 1.5f)
        r3d.render(c, d.model, d.yaw + 0.6f, 0.35f, d.scale * k * 0.9f, hx, hy, 1f, false, null)
        c.restoreToCount(save)
    }

    private fun drawRipples(c: Canvas) {
        line.strokeWidth = 2.4f
        for (r in ripples) {
            if (!r.active || r.age < 0f) continue
            val p = clamp01(r.age / r.life)
            val rad = r.maxR * (0.15f + 0.85f * p)
            val a = ((1f - p) * (1f - p) * 210f * r.strength).toInt()
            line.color = withAlpha(hex(0xFFFFFFFF), a)
            val cx = (r.x - camEff).toFloat()
            c.drawOval(cx - rad, r.y - rad * 0.3f, cx + rad, r.y + rad * 0.3f, line)
            if (p > 0.12f) {
                val r2 = rad * 0.6f
                line.color = withAlpha(hex(0xFFFFFFFF), (a * 0.6f).toInt())
                c.drawOval(cx - r2, r.y - r2 * 0.3f, cx + r2, r.y + r2 * 0.3f, line)
            }
        }
    }

    private fun drawPrecip(c: Canvas) {
        if (profile.rain > 0) {
            val slant = windDir * (60f + 260f * env.wind)
            line.strokeWidth = 2f
            line.color = withAlpha(hex(0xFFE6EEF2), 110)
            for (i in 0 until min(profile.rain, drops.size)) {
                val d = drops[i]
                if (d.y < -500f) continue
                c.drawLine(d.x, d.y, d.x - slant * (d.len / d.vy), d.y - d.len, line)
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
        if (fog < 0.5f) return
        for (i in 0 until 6) {
            val y = worldH * (0.42f + i * 0.06f)
            val x = ((t * (8f + i * 3f) * windDir + i * 260f) % 1600f + 1600f) % 1600f - 400f
            // Soft-edged band: stacked layers fading outwards
            val a = fog * (0.25f + (i % 3) * 0.1f) * 255f / 5f
            fill.color = withAlpha(col, a.toInt().coerceAtLeast(1))
            for (k in 0 until 5) {
                val g = k * 14f
                c.drawRoundRect(x - g * 2f, y - g, x + 700f + g * 2f, y + 70f + g, 35f + g, 35f + g, fill)
            }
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

    private fun drawLights(c: Canvas) {
        val lit = smoothstep(0.6f, 0.15f, daylight)
        if (lit < 0.02f) return
        val flicker = 0.9f + 0.1f * sin(t * 7f) * sin(t * 3.1f)
        for (i in 0 until env.lightCount) {
            val x = env.lights[i * 3]
            val y = env.lights[i * 3 + 1]
            val r = env.lights[i * 3 + 2]
            softGlow(c, x, y, r * 0.25f, r, hex(0xFFFFC15A), lit * 0.32f * flicker)
            // A warm streak on the water
            fill.color = withAlpha(hex(0xFFFFC15A), (lit * 18f).toInt())
            c.drawOval(x - r * 0.35f, lakeTop + 10f, x + r * 0.35f, lakeTop + r * 1.3f, fill)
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
