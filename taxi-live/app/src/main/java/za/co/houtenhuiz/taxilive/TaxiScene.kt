package za.co.houtenhuiz.taxilive

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.VelocityTracker
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Taxi Live Wallpaper: a yellow cab weaving through traffic, seen from above.
 * It never crashes on its own; push it and other vehicles get hurt, never the taxi.
 *
 * Designed and developed by Houtenhuiz Development Studio.
 */
class TaxiScene {

    var onHaptic: ((Haptics.Kind) -> Unit)? = null
    var lockScreen = false

    // ------------------------------------------------------------ layout
    private val worldW = 1000f
    private val roadL = 170f
    private val roadR = 830f
    private val laneW = 165f
    private fun laneX(i: Int) = roadL + laneW / 2f + laneW * i
    private var u = 1f
    private var worldH = 2000f
    private var pxW = 0
    private var pxH = 0
    private var ready = false

    private var settings = SceneSettings()
    private var weather = WeatherSnapshot.DEFAULT
    private val rnd = Random(1977)
    private var t = 0f

    // ------------------------------------------------------------ world state
    private val taxi = Vehicle(VType.TAXI, 2, 0f, 0.0, -600f, hex(0xFFFFC21A), 1)
    private var taxiSpeed = 600f
    private var targetLane = 2
    private var pushT = 0f
    private var arm = 0f
    private var beepT = 6f
    private var lastSkidX = FloatArray(2)
    private var lastSkidY = DoubleArray(2)
    private var skidding = false
    private var camY = 0.0
    private var shake = 0f
    private var pageTarget = 0.5f
    private var page = 0.5f
    private var nearMisses = 0

    private val vehicles = ArrayList<Vehicle>()
    private val riders = ArrayList<Rider>()
    private val peds = ArrayList<Ped>()
    private var pedTimer = 1f
    private var hunt: Ped? = null
    private var bumpT = 0f
    private var bumpCd = 0f
    private var bumpSide = 1f
    private var seed = 10

    private class Particle {
        var kind = 0
        var x = 0f
        var wy = 0.0
        var vx = 0f
        var vy = 0f
        var life = 0f
        var max = 1f
        var size = 4f
        var color = 0
        var rot = 0f
        var vr = 0f
        var screen = false
    }

    private val particles = ArrayList<Particle>()

    private class Decal(val kind: Int, val x0: Float, val y0: Double, val x1: Float, val y1: Double, val size: Float, val color: Int, val seed: Int)

    private val decals = ArrayList<Decal>()

    private class Bubble(val text: String, var x: Float, var wy: Double, val color: Int) {
        var life = 1.6f
        var follow: Vehicle? = null
    }

    private val bubbles = ArrayList<Bubble>()

    // ------------------------------------------------------------ environment
    private var condition = Condition.CLEAR
    private var profile = WeatherProfile.of(Condition.CLEAR)
    private var daylight = 1f
    private var daylightT = 1f
    private var dusk = 0f
    private var duskT = 0f
    private var wet = 0f
    private var wetT = 0f
    private var windy = 0f
    private var windT = 0f
    private var fog = 0f
    private var envClock = 99f
    private var flash = 0f
    private var lightningTimer = 8f
    private var thunderDelay = -1f
    private val drops = Array(160) { FloatArray(4) }
    private val splashes = Array(40) { FloatArray(3) }

    private val clock = ClockFace()
    private val painter = VehiclePainter()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val ca = FloatArray(2)
    private val cb = FloatArray(2)

    // Touch
    private var tracker: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var downT = 0L

    // ------------------------------------------------------------ setup

    fun resize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        if (ready && width == pxW && height == pxH) return
        pxW = width
        pxH = height
        u = width / worldW
        worldH = height / u
        if (!ready) {
            taxi.x = laneX(2)
            taxi.wy = 0.0
            camY = taxi.wy - worldH * 0.64
            for (d in drops) { d[0] = rnd.nextFloat() * worldW; d[1] = rnd.nextFloat() * worldH; d[2] = 0.5f + rnd.nextFloat(); d[3] = 0f }
            // Fill the road so the first frame is busy
            for (lane in 0 until 4) {
                var y = camY - 400.0
                while (y < camY + worldH + 300.0) {
                    spawnAt(lane, y)
                    y += spacing()
                }
            }
        }
        ready = true
        envClock = 99f
    }

    fun applySettings(s: SceneSettings) {
        settings = s
        val (cw, cl) = Street.cabSize(s.cab)
        taxi.w = cw
        taxi.l = cl
        if (!s.pedestrians) { peds.clear(); hunt = null }
        envClock = 99f
    }

    fun setWeather(w: WeatherSnapshot) {
        weather = w
        envClock = 99f
    }

    fun setOffset(x: Float) {
        pageTarget = x.coerceIn(0f, 1f)
    }

    private fun baseSpeed(): Float = when (settings.taxiSpeed) {
        "cruise" -> 430f
        "fast" -> 560f
        "insane" -> 920f
        else -> 720f
    }

    private val crazy: Float
        get() = when (settings.taxiSpeed) {
            "cruise" -> 0.25f
            "fast" -> 0.55f
            "insane" -> 1.2f
            else -> 0.9f
        }

    private fun density(): Float = when (settings.traffic) {
        "light" -> 0.45f
        "heavy" -> 1.6f
        "gridlock" -> 2.4f
        else -> 1f
    }

    private fun spacing(): Double = ((380f + rnd.nextFloat() * 950f) / density() + 230f).toDouble()

    private fun pickType(lane: Int): VType {
        val options = ArrayList<Pair<VType, Int>>()
        options += VType.CAR to 60
        if (settings.minibuses) options += VType.MINIBUS to 14
        if (settings.trucks) options += VType.TRUCK to 9
        if (settings.motorbikes) options += VType.MOTORBIKE to 10
        if (settings.bicycles && (lane == 0 || lane == 3)) options += VType.BICYCLE to 9
        val total = options.sumOf { it.second }
        var r = rnd.nextInt(total)
        for ((ty, wgt) in options) {
            if (r < wgt) return ty
            r -= wgt
        }
        return VType.CAR
    }

    private fun spawnAt(lane: Int, wy: Double): Vehicle {
        val type = pickType(lane)
        val down = lane < 2
        val speed = when (type) {
            VType.CAR -> 230f + rnd.nextFloat() * 120f
            VType.MINIBUS -> 270f + rnd.nextFloat() * 110f
            VType.TRUCK -> 160f + rnd.nextFloat() * 60f
            VType.MOTORBIKE -> 300f + rnd.nextFloat() * 90f
            VType.BICYCLE -> 90f + rnd.nextFloat() * 50f
            VType.TAXI -> 300f
        } * (if (down) 1.1f else 1f)
        var x = laneX(lane)
        if (type == VType.BICYCLE) x = if (lane == 0) roadL + 30f else roadR - 30f
        val color = when (type) {
            VType.TRUCK -> intArrayOf(hex(0xFF2F6DB5), hex(0xFFC8352E), hex(0xFF2E7D5B), hex(0xFFEDEDEA))[rnd.nextInt(4)]
            VType.MINIBUS -> intArrayOf(hex(0xFFE53935), hex(0xFF1E88E5), hex(0xFF43A047), hex(0xFFFFB300))[rnd.nextInt(4)]
            else -> Vehicle.CAR_COLORS[rnd.nextInt(Vehicle.CAR_COLORS.size)]
        }
        val v = Vehicle(type, lane, x, wy, if (down) speed else -speed, color, seed++)
        v.targetX = x
        vehicles += v
        return v
    }

    // ------------------------------------------------------------ update

    fun update(dtIn: Float) {
        if (!ready) return
        val dt = dtIn.coerceIn(0f, 0.05f)
        t += dt
        envClock += dt
        if (envClock > 1f) {
            envClock = 0f
            computeEnvironment()
        }
        daylight = approach(daylight, daylightT, 1.2f, dt)
        dusk = approach(dusk, duskT, 1.2f, dt)
        wet = approach(wet, wetT, if (wetT > wet) 0.25f else 0.02f, dt)
        windy = approach(windy, windT, 0.6f, dt)
        fog = approach(fog, profile.fog, 0.5f, dt)
        page = approach(page, pageTarget, 6f, dt)

        updateTaxi(dt)
        updateTraffic(dt)
        updateRiders(dt)
        updatePeds(dt)
        exhaust(dt)
        updateParticles(dt)
        manageTraffic()
        nearMissCheck(dt)
        updateWeatherFx(dt)
        for (b in bubbles) {
            b.life -= dt
            b.follow?.let { b.x = it.x; b.wy = it.wy - it.l / 2f - 50f }
        }
        bubbles.removeAll { it.life <= 0f }
        camY = approach((camY - taxi.wy).toFloat(), -worldH * 0.64f, 3f, dt).toDouble() + taxi.wy
        shake = approach(shake, 0f, 4f, dt)
        arm = approach(arm, 0f, 1.2f, dt)
    }

    private fun updateTaxi(dt: Float) {
        val wetSlip = 1f - wet * 0.25f
        taxiSpeed = approach(taxiSpeed, baseSpeed(), 1.2f, dt)
        pushT -= dt
        val prevX = taxi.x
        val prevY = taxi.wy
        if (pushT <= 0f) driveAi(dt)
        // Lateral motion
        if (pushT <= 0f) {
            val weave = sin(t * 1.3f) * 16f * crazy
            val h = hunt
            val tx = if (h != null) h.x else laneX(targetLane) + weave
            val maxLat = 600f + 500f * crazy
            taxi.vx = approach(taxi.vx, ((tx - taxi.x) * (6f + 4f * crazy)).coerceIn(-maxLat, maxLat), 9f * wetSlip, dt)
        } else {
            taxi.vx = approach(taxi.vx, 0f, 2f, dt)
        }
        taxi.x = (taxi.x + taxi.vx * dt).coerceIn(roadL + taxi.w / 2f + 4f, roadR - taxi.w / 2f - 4f)
        taxi.wy -= (taxiSpeed * dt).toDouble()
        // Drifty heading: the cab points where it slides
        val slide = atan2(taxi.vx, max(taxiSpeed, 60f)) * (1.25f + wet * 0.5f)
        taxi.heading = approach(taxi.heading, slide.coerceIn(-0.6f, 0.6f), 10f, dt)

        if (pushT > 0f) {
            pushCollisions()
        } else {
            // Safety net: the cab never touches anything on its own
            for (v in vehicles) {
                if (!overlaps(taxi, v, 6f)) continue
                if (!v.oncoming && v.wy < taxi.wy && !v.crashed) {
                    taxi.wy = prevY
                    taxiSpeed = min(taxiSpeed, -v.v)
                }
                taxi.x = prevX
                if (overlaps(taxi, v, 6f)) {
                    // Still touching: nudge the other vehicle clear (a very near miss)
                    val dir = sign(v.x - taxi.x).let { if (it == 0f) 1f else it }
                    if (!v.crashed) v.x += dir * 6f
                    taxi.wy = prevY + 4.0
                }
            }
        }
        // Skid marks and tyre smoke when sliding hard
        val sliding = abs(taxi.vx) > 380f && taxiSpeed > 350f
        for (side in 0..1) {
            val sx = taxi.x + (if (side == 0) -1f else 1f) * (taxi.w / 2f - 10f)
            val sy = taxi.wy + taxi.l * 0.32
            if (sliding && skidding) {
                decals += Decal(0, lastSkidX[side], lastSkidY[side], sx, sy, 7f, hex(0xFF101010), 0)
            }
            lastSkidX[side] = sx
            lastSkidY[side] = sy
        }
        skidding = sliding
        if (sliding && rnd.nextFloat() < dt * 30f) smoke(taxi.x, taxi.wy + taxi.l * 0.35, 1f)
        if (wet > 0.3f && rnd.nextFloat() < dt * 40f * wet) spray(taxi)
        streetHazards(dt)
        // Horn and attitude
        beepT -= dt
        if (beepT <= 0f) {
            beepT = 6f + rnd.nextFloat() * 10f
            if (settings.bubbles) say(taxi, cabLines().random(rnd), hex(0xFFE0A000))
        }
    }

    private fun aheadTtc(cx: Float, span: Float): Float {
        var best = 99f
        val front = taxi.wy - taxi.l / 2f
        for (v in vehicles) {
            if (abs(v.x - cx) > (v.w + span) / 2f + 14f) continue
            val back = v.wy + v.l / 2f
            if (v.wy > taxi.wy) continue
            val dist = (front - back).toFloat()
            if (dist < -taxi.l) continue
            val closing = taxiSpeed + (if (v.crashed) 0f else v.v)
            val ttc = if (dist <= 0f) 0f else dist / max(closing, 20f)
            if (ttc < best) best = ttc
        }
        return best
    }

    private fun sideClear(fromX: Float, toX: Float): Boolean {
        val lo = min(fromX, toX) - taxi.w / 2f - 10f
        val hi = max(fromX, toX) + taxi.w / 2f + 10f
        for (v in vehicles) {
            if (v.x + v.w / 2f < lo || v.x - v.w / 2f > hi) continue
            val dy = abs(v.wy - taxi.wy).toFloat()
            if (dy < (v.l + taxi.l) / 2f + 40f + (if (v.oncoming) 160f else 0f)) return false
        }
        return true
    }

    private fun driveAi(dt: Float) {
        val threshold = 1.5f - 0.75f * min(crazy, 1f)
        val cur = aheadTtc(taxi.x, taxi.w)
        val laneNow = ((taxi.x - roadL) / laneW).toInt().coerceIn(0, 3)
        var evaluate = cur < threshold
        // A crazy driver weaves just for fun
        if (!evaluate && rnd.nextFloat() < dt * 0.35f * crazy) evaluate = true
        if (evaluate) {
            var bestLane = targetLane
            var bestScore = -1f
            for (l in 0 until 4) {
                val lx = laneX(l)
                if (l != laneNow && !sideClear(taxi.x, lx)) continue
                val ttc = min(aheadTtc(lx, taxi.w), 8f)
                var score = ttc + (if (l >= 2) 0.7f else 0f) + (if (l == targetLane) 0.3f else 0f) + rnd.nextFloat() * 0.6f * crazy
                if (l < 2 && ttc < 2.5f) score -= 2f   // only borrow the oncoming lanes with room
                if (score > bestScore) {
                    bestScore = score
                    bestLane = l
                }
            }
            targetLane = bestLane
        }
        // Brake if boxed in
        val ttcTarget = aheadTtc(laneX(targetLane), taxi.w)
        if (cur < 0.45f && ttcTarget < 0.6f) {
            var leader: Vehicle? = null
            for (v in vehicles) if (!v.oncoming && abs(v.x - taxi.x) < (v.w + taxi.w) / 2f + 10f && v.wy < taxi.wy &&
                (leader == null || v.wy > leader.wy)) leader = v
            val ls = leader?.let { if (it.crashed) 0f else -it.v } ?: 0f
            taxiSpeed = approach(taxiSpeed, ls, 6f, dt)
            // Oncoming traffic swerves to save itself
            for (v in vehicles) if (v.oncoming && !v.crashed && abs(v.x - taxi.x) < (v.w + taxi.w) / 2f + 20f &&
                v.wy < taxi.wy && taxi.wy - v.wy < 900.0) {
                v.dodge = if (v.x < taxi.x) -1f else 1f
                v.honk = 1f
            }
        }
    }

    private fun updateTraffic(dt: Float) {
        // Sort by lane order for car-following
        for (v in vehicles) {
            if (v.crashed) {
                v.vx *= exp(-1.6f * dt)
                v.v *= exp(-1.3f * dt)
                v.spin *= exp(-1.1f * dt)
                v.heading += v.spin * dt
                if (v.rollV != 0f) {
                    // Tumble onto the side (or roof) and stay there
                    v.roll += v.rollV * dt
                    val lim = v.rollTo
                    if (abs(v.roll) >= lim) {
                        v.roll = lim * sign(v.roll)
                        v.rollV = 0f
                        onHaptic?.invoke(Haptics.Kind.THUNDER)
                    }
                }
                v.x += v.vx * dt
                v.wy += (v.v * dt).toDouble()
                if (v.x < roadL - 30f + v.w / 2f) { v.x = roadL - 30f + v.w / 2f; v.vx = abs(v.vx) * 0.4f }
                if (v.x > roadR + 30f - v.w / 2f) { v.x = roadR + 30f - v.w / 2f; v.vx = -abs(v.vx) * 0.4f }
                v.hazardT += dt
                if (v.smoke > 0f) {
                    v.smoke -= dt
                    if (rnd.nextFloat() < dt * 8f) smoke(v.x + sin(v.heading) * v.l * 0.35f, v.wy - cos(v.heading) * v.l * 0.35, 0.8f)
                }
                if (abs(v.v) > 40f || abs(v.vx) > 40f) {
                    if (v.type == VType.MOTORBIKE || v.type == VType.BICYCLE) { if (rnd.nextFloat() < dt * 30f) sparks(v.x, v.wy, 2) }
                    if (rnd.nextFloat() < dt * 20f) decals += Decal(0, v.x, v.wy, v.x + v.vx * 0.03f, v.wy + v.v * 0.03, 5f, hex(0xFF141414), 0)
                }
                // Wrecks can knock into others
                for (o in vehicles) if (o !== v && !o.crashed && (abs(v.v) + abs(v.vx) > 120f) && overlaps(v, o, 0f)) {
                    crash(o, sign(o.x - v.x), 0.5f, false)
                }
                continue
            }
            v.nearCd -= dt
            v.honk -= dt
            v.laneChangeCd -= dt
            // Follow the vehicle ahead (including the taxi and wrecks)
            val dirY = if (v.oncoming) 1.0 else -1.0
            var gap = Float.MAX_VALUE
            var leaderV = v.cruise
            fun consider(o: Vehicle) {
                if (o === v) return
                if (abs(o.x - v.x) > (o.w + v.w) / 2f + 6f) return
                val d = ((o.wy - v.wy) * dirY).toFloat() - (o.l + v.l) / 2f
                if (d < -10f) return
                if (d < gap) {
                    gap = d
                    leaderV = if (o.crashed) 0f else o.v
                }
            }
            for (o in vehicles) consider(o)
            consider(taxi)
            val safe = 60f + abs(v.cruise) * 0.35f
            val want = if (gap < safe) {
                val k = clamp01((gap - 15f) / safe)
                if (sign(leaderV) == sign(v.cruise)) lerp(0f, leaderV, k) else 0f
            } else v.cruise
            v.v = approach(v.v, want, if (gap < safe) 6f else 1.5f, dt)
            // Overtake a slow or stopped leader by changing lane (same direction only)
            if (gap < safe * 1.5f && v.laneChangeCd <= 0f && v.type != VType.BICYCLE) {
                v.laneChangeCd = 2.5f
                val options = if (v.oncoming) listOf(0, 1) else listOf(2, 3)
                for (nl in options) {
                    if (nl == v.lane) continue
                    val nx = laneX(nl)
                    val clear = vehicles.none { o -> o !== v && abs(o.x - nx) < (o.w + v.w) / 2f + 10f && abs(o.wy - v.wy) < (o.l + v.l) / 2f + 120f } &&
                        !(abs(taxi.x - nx) < (taxi.w + v.w) / 2f + 10f && abs(taxi.wy - v.wy) < (taxi.l + v.l) / 2f + 150f)
                    if (clear) {
                        v.lane = nl
                        v.targetX = nx
                        break
                    }
                }
            }
            // Dodge an oncoming taxi
            v.dodge = approach(v.dodge, 0f, 0.6f, dt)
            val tx = v.targetX + v.dodge * 70f
            val lat = (tx - v.x) * 3f
            v.x += lat.coerceIn(-260f, 260f) * dt
            v.heading = (if (v.oncoming) PI_F else 0f) + atan2(lat.coerceIn(-260f, 260f), abs(v.v) + 80f) * (if (v.oncoming) -1f else 1f) * 0.9f
            v.wy += (v.v * dt).toDouble()
            if (v.honk > 0.8f && settings.bubbles && rnd.nextFloat() < 0.5f) {
                say(v, listOf("HONK!", "Hey!!", "Yoh!", "!!!", "Watch it!").random(rnd), hex(0xFFD32F2F))
                v.honk = 0f
            }
            if (wet > 0.4f && abs(v.v) > 150f && rnd.nextFloat() < dt * 12f * wet) spray(v)
        }
    }

    private fun updateRiders(dt: Float) {
        for (r in riders) {
            r.vx *= exp(-2.2f * dt)
            r.vy *= exp(-2.2f * dt)
            r.spin *= exp(-2f * dt)
            r.angle += r.spin * dt
            r.x = (r.x + r.vx * dt).coerceIn(roadL + 95f, roadR - 95f)
            r.wy += (r.vy * dt).toDouble()
            val moving = hypot(r.vx, r.vy) > 25f
            if (moving && settings.gore == "more" && rnd.nextFloat() < dt * 14f) {
                decals += Decal(1, r.x, r.wy, r.x, r.wy, 6f + rnd.nextFloat() * 6f, hex(0xFFB0121B), rnd.nextInt(1000))
            }
            if (!moving) {
                r.dazed += dt
                if (!r.splat && settings.gore != "off") {
                    r.splat = true
                    val big = settings.gore == "more"
                    decals += Decal(1, r.x, r.wy + 10.0, r.x, r.wy, if (big) 46f else 22f, hex(0xFFB0121B), rnd.nextInt(1000))
                    if (big) for (k in 0 until 6) {
                        val a = rnd.nextFloat() * 6.28f
                        val d = 30f + rnd.nextFloat() * 40f
                        decals += Decal(1, r.x + cos(a) * d, r.wy + sin(a) * d, r.x, r.wy, 5f + rnd.nextFloat() * 7f, hex(0xFFB0121B), rnd.nextInt(1000))
                    }
                }
                if (r.dazed > 6f) r.stood = true
            }
        }
        riders.removeAll { it.wy > camY + max(gBot.toDouble(), worldH.toDouble()) + 400.0 }
    }

    private fun manageTraffic() {
        val top = camY + min(gTop.toDouble(), -worldH * 0.7) - 350.0
        for (lane in 0 until 4) {
            var minY = Double.MAX_VALUE
            for (v in vehicles) if (!v.crashed && v.lane == lane && v.wy < minY) minY = v.wy
            val need = if (minY == Double.MAX_VALUE) top else minY - spacing()
            if (need > top - 1200.0 && (minY == Double.MAX_VALUE || minY > top)) {
                spawnAt(lane, min(need, top))
            }
        }
        vehicles.removeAll { it.wy > camY + max(gBot.toDouble(), worldH.toDouble()) + 700.0 || it.wy < top - 4000.0 }
        decals.removeAll { min(it.y0, it.y1) > camY + max(gBot.toDouble(), worldH.toDouble()) + 200.0 }
        if (decals.size > 700) decals.subList(0, decals.size - 700).clear()
    }

    private fun nearMissCheck(dt: Float) {
        for (v in vehicles) {
            if (v.crashed || v.nearCd > 0f) continue
            val dy = abs(v.wy - taxi.wy).toFloat()
            if (dy > (v.l + taxi.l) / 2f) continue
            val gap = abs(v.x - taxi.x) - (v.w + taxi.w) / 2f
            if (gap in -2f..26f) {
                v.nearCd = 3f
                nearMisses++
                arm = 1f
                whoosh(v)
                if (rnd.nextFloat() < 0.7f) v.honk = 1f
            }
        }
    }

    // ------------------------------------------------------------ crashes

    private fun overlaps(a: Vehicle, b: Vehicle, margin: Float): Boolean {
        val na = a.circleCount()
        val nb = b.circleCount()
        val rr = a.radius + b.radius + margin
        if (abs(a.x - b.x) > (a.l + b.l) / 2f + margin || abs(a.wy - b.wy) > (a.l + b.l) / 2f + margin) return false
        for (i in 0 until na) {
            a.circle(i, ca)
            for (j in 0 until nb) {
                b.circle(j, cb)
                val dx = ca[0] - cb[0]
                val dy = ca[1] - cb[1]
                if (dx * dx + dy * dy < rr * rr) return true
            }
        }
        return false
    }

    private fun pushCollisions() {
        for (v in vehicles) {
            if (!overlaps(taxi, v, 0f)) continue
            val dir = sign(v.x - taxi.x).let { if (it == 0f) sign(taxi.vx) else it }
            if (!v.crashed || abs(v.vx) < 200f) crash(v, dir, 1f, true)
            // The cab is indestructible: it bounces off and carries on
            taxi.vx = -dir * 280f
            pushT = min(pushT, 0.08f)
            shake = if (settings.shake) 1f else 0f
            sparks((taxi.x + v.x) / 2f, (taxi.wy + v.wy) / 2.0, 14)
        }
        for (p in ArrayList(peds)) if (touches(taxi, p, 0f)) {
            hitPed(p, sign(p.x - taxi.x).let { if (it == 0f) 1f else it })
            peds.remove(p)
        }
        for (r in riders) {
            if (hypot(r.x - taxi.x, (r.wy - taxi.wy).toFloat()) < 70f && hypot(r.vx, r.vy) < 40f && r.stood) {
                r.vx = sign(r.x - taxi.x) * 300f
                r.spin = 6f
                r.stood = false
                r.dazed = 0f
            }
        }
    }

    private fun crash(v: Vehicle, dir: Float, force: Float, byTaxi: Boolean) {
        val heavy = v.type == VType.TRUCK
        val mass = when (v.type) {
            VType.TRUCK -> 3.2f
            VType.MINIBUS -> 1.5f
            VType.MOTORBIKE, VType.BICYCLE -> 0.4f
            else -> 1f
        }
        val firstHit = !v.crashed
        v.crashed = true
        v.vx = dir * (520f * force / mass + rnd.nextFloat() * 120f)
        v.spin = dir * (if (heavy) 0.8f else 4f + rnd.nextFloat() * 4f) * force * (if (v.oncoming) -1f else 1f)
        v.damage = min(1f, v.damage + 0.6f * force)
        // Impact side in the vehicle's own space
        val local = -dir * (if (v.oncoming) -1f else 1f)
        v.dentX = local
        v.dentY = if (rnd.nextBoolean()) -0.4f else 0.3f
        v.smoke = if (v.type == VType.CAR || v.type == VType.MINIBUS || heavy) 9f else 0f
        if (byTaxi) {
            onHaptic?.invoke(when (v.type) {
                VType.TRUCK -> Haptics.Kind.THUNDER
                VType.MOTORBIKE, VType.BICYCLE -> Haptics.Kind.POP
                else -> Haptics.Kind.GALLOP
            })
        }
        glass(v.x, v.wy, if (v.type == VType.BICYCLE) 0 else 10)
        if (firstHit && settings.bubbles) {
            val lines = when (v.type) {
                VType.TRUCK -> listOf("MY CARGO!", "HEY!!")
                VType.MOTORBIKE, VType.BICYCLE -> listOf("AAAH!", "WHOA!")
                else -> listOf("CRUNCH!", "MY CAR!", "EISH!!")
            }
            say(v, lines.random(rnd), hex(0xFFD32F2F))
        }
        // A hard shove can flip a car or minibus onto its side or roof
        if (byTaxi && firstHit && force > 0.8f && v.roll == 0f && (v.type == VType.CAR || v.type == VType.MINIBUS) && rnd.nextFloat() < 0.3f) {
            v.rollTo = if (v.type == VType.CAR && rnd.nextFloat() < 0.4f) PI_F else PI_F / 2f
            v.rollV = -dir * (5f + rnd.nextFloat() * 3f)
        }
        when (v.type) {
            VType.MOTORBIKE, VType.BICYCLE -> if (firstHit) {
                v.fallen = true
                val r = Rider(v.x, v.wy, v.vx * 1.2f + dir * 150f, v.v * 0.8f - 60f, v.riderHelmet, v.riderShirt)
                r.spin = dir * 9f
                v.rider = r
                riders += r
            }
            VType.TRUCK -> if (!v.cargoSpilled) {
                v.cargoSpilled = true
                for (k in 0 until 8) {
                    val p = particle(5, v.x - sin(v.heading) * v.l * 0.35f, v.wy + cos(v.heading) * v.l * 0.35)
                    p.vx = (rnd.nextFloat() - 0.5f) * 500f + dir * 150f
                    p.vy = (rnd.nextFloat() - 0.2f) * 400f
                    p.size = 18f + rnd.nextFloat() * 10f
                    p.life = 30f; p.max = 30f
                    p.vr = (rnd.nextFloat() - 0.5f) * 8f
                    p.color = intArrayOf(hex(0xFFB0834F), hex(0xFFC89A5E), hex(0xFF8D6A3E))[rnd.nextInt(3)]
                }
            }
            else -> if (rnd.nextFloat() < 0.5f) {
                // A hubcap rolls away
                val p = particle(6, v.x + dir * v.w / 2f, v.wy)
                p.vx = dir * 420f
                p.vy = (rnd.nextFloat() - 0.5f) * 200f
                p.size = 11f
                p.life = 5f; p.max = 5f
                p.color = hex(0xFFC9CDD2)
                p.vr = 12f
            }
        }
        if (settings.gore == "more" && (v.type == VType.MOTORBIKE || v.type == VType.BICYCLE)) {
            for (k in 0 until 10) {
                val p = particle(7, v.x, v.wy)
                p.vx = dir * (100f + rnd.nextFloat() * 300f)
                p.vy = (rnd.nextFloat() - 0.5f) * 300f
                p.size = 3f + rnd.nextFloat() * 4f
                p.life = 0.6f; p.max = 0.6f
                p.color = hex(0xFFB0121B)
            }
        }
    }

    // ------------------------------------------------------------ particles

    private fun particle(kind: Int, x: Float, wy: Double): Particle {
        val p = if (particles.size > 500) particles.removeAt(0) else Particle()
        p.kind = kind; p.x = x; p.wy = wy; p.vx = 0f; p.vy = 0f; p.rot = rnd.nextFloat() * 6.28f; p.vr = 0f; p.screen = false
        particles += p
        return p
    }

    private fun smoke(x: Float, wy: Double, strength: Float) {
        val p = particle(0, x + (rnd.nextFloat() - 0.5f) * 20f, wy)
        p.vx = (rnd.nextFloat() - 0.5f) * 40f
        p.vy = 20f + rnd.nextFloat() * 40f
        p.size = 14f * strength
        p.life = 1.4f; p.max = 1.4f
        p.color = hex(0xFFE8E8E8)
    }

    private fun sparks(x: Float, wy: Double, n: Int) {
        repeat(n) {
            val p = particle(1, x, wy)
            val a = rnd.nextFloat() * 6.28f
            val s = 200f + rnd.nextFloat() * 500f
            p.vx = cos(a) * s; p.vy = sin(a) * s
            p.size = 3f
            p.life = 0.35f; p.max = 0.35f
            p.color = hex(0xFFFFD54F)
        }
    }

    private fun glass(x: Float, wy: Double, n: Int) {
        repeat(n) {
            val p = particle(2, x, wy)
            val a = rnd.nextFloat() * 6.28f
            val s = 60f + rnd.nextFloat() * 260f
            p.vx = cos(a) * s; p.vy = sin(a) * s
            p.size = 3f + rnd.nextFloat() * 4f
            p.life = 20f; p.max = 20f
            p.vr = (rnd.nextFloat() - 0.5f) * 10f
            p.color = hex(0xFFCFE8F2)
        }
    }

    private fun spray(v: Vehicle) {
        val p = particle(3, v.x + (rnd.nextFloat() - 0.5f) * v.w, v.wy - cos(v.heading) * v.l * 0.5 * -1.0)
        p.vx = (rnd.nextFloat() - 0.5f) * 60f
        p.vy = if (v.oncoming) -30f else 60f
        p.size = 10f + rnd.nextFloat() * 10f
        p.life = 0.7f; p.max = 0.7f
        p.color = hex(0xFFEFF5F8)
    }

    private fun whoosh(v: Vehicle) {
        for (k in 0 until 4) {
            val p = particle(4, (v.x + taxi.x) / 2f + (rnd.nextFloat() - 0.5f) * 20f, taxi.wy + (k - 1.5f) * 40.0)
            p.vy = 600f
            p.size = 60f + rnd.nextFloat() * 40f
            p.life = 0.35f; p.max = 0.35f
            p.color = hex(0xFFFFFFFF)
        }
    }

    private fun updateParticles(dt: Float) {
        val it = particles.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.life -= dt
            if (p.life <= 0f) { it.remove(); continue }
            val drag = when (p.kind) {
                2, 5, 6 -> 2.4f
                0, 10 -> 0.8f
                else -> 0.5f
            }
            p.vx *= exp(-drag * dt)
            p.vy *= exp(-drag * dt)
            p.x += p.vx * dt
            p.wy += (p.vy * dt).toDouble()
            p.rot += p.vr * dt
            p.vr *= exp(-1.5f * dt)
            if (p.kind == 0) p.size += 18f * dt
            if (p.kind == 10) p.size += 16f * dt
            if (p.kind == 9) p.x += windDir() * 200f * windy * dt
        }
    }

    private fun windDir(): Float = if (weather.fetchedAt > 0L && sin(Math.toRadians(weather.windDirection.toDouble())) > 0.0) -1f else 1f

    private fun say(v: Vehicle, msg: String, color: Int) {
        if (bubbles.size > 4) return
        val b = Bubble(msg, v.x, v.wy - v.l / 2f - 50f, color)
        b.follow = v
        bubbles += b
    }

    // ------------------------------------------------------------ environment

    private fun computeEnvironment() {
        val live = settings.weatherMode == "live"
        condition = when (settings.weatherMode) {
            "live" -> weather.condition
            "wet", "windy" -> Condition.CLOUDY
            else -> Condition.fromKey(settings.weatherMode)
        }
        profile = WeatherProfile.of(condition)
        val raining = condition == Condition.RAIN || condition == Condition.STORM
        wetT = when {
            raining -> 1f
            settings.weatherMode == "wet" -> 0.85f
            condition == Condition.SNOW -> 0.6f
            live && weather.code in 51..67 -> 0.9f
            else -> 0f
        }
        val kmh = if (live && weather.fetchedAt > 0L) weather.windKmh else 0f
        windT = when {
            settings.weatherMode == "windy" -> 1f
            condition == Condition.STORM -> 1f
            else -> clamp01((kmh - 18f) / 30f)
        }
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
        val e = if (m in rise..set) sin(PI_F * (m - rise) / (set - rise)) else -sin(PI_F * ((m - set + 1440f) % 1440f) / (1440f - (set - rise)))
        daylightT = smoothstep(-0.10f, 0.30f, e)
        duskT = if (e > -0.25f) exp(-(e / 0.17f) * (e / 0.17f)) else 0f
    }

    private fun updateWeatherFx(dt: Float) {
        val raining = profile.rain > 0
        for (d in drops) {
            d[1] += (900f + d[2] * 500f) * dt
            d[0] += windDir() * 120f * windy * dt
            if (d[1] > worldH + 40f) {
                d[1] = -40f - rnd.nextFloat() * 200f
                d[0] = rnd.nextFloat() * worldW
            }
        }
        if (raining) {
            for (s in splashes) {
                s[2] -= dt
                if (s[2] <= 0f && rnd.nextFloat() < 0.6f) {
                    s[0] = rnd.nextFloat() * worldW
                    s[1] = rnd.nextFloat() * worldH
                    s[2] = 0.45f
                }
            }
        }
        if (windy > 0.2f && rnd.nextFloat() < dt * 6f * windy) {
            val p = particle(9, if (windDir() > 0f) -20f else worldW + 20f, camY + rnd.nextFloat() * worldH)
            p.vx = windDir() * (180f + rnd.nextFloat() * 160f)
            p.vy = (rnd.nextFloat() - 0.5f) * 80f
            p.vr = (rnd.nextFloat() - 0.5f) * 10f
            p.size = 8f + rnd.nextFloat() * 6f
            p.life = 6f; p.max = 6f
            p.color = intArrayOf(hex(0xFFB5833A), hex(0xFF8A9A3A), hex(0xFFEDEAE0), hex(0xFFC9662C))[rnd.nextInt(4)]
        }
        if (profile.storm) {
            lightningTimer -= dt
            if (lightningTimer <= 0f) {
                flash = 1f
                lightningTimer = 5f + rnd.nextFloat() * 9f
                thunderDelay = 0.5f + rnd.nextFloat()
            }
        }
        flash = approach(flash, 0f, 5f, dt)
        if (thunderDelay > 0f) {
            thunderDelay -= dt
            if (thunderDelay <= 0f && settings.thunder) onHaptic?.invoke(Haptics.Kind.THUNDER)
        }
    }

    // ------------------------------------------------------------ touch

    fun handleTouch(e: MotionEvent): Boolean {
        if (!ready) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tracker?.recycle()
                tracker = VelocityTracker.obtain().also { it.addMovement(e) }
                downX = e.x; downY = e.y; downT = e.eventTime
            }
            MotionEvent.ACTION_MOVE -> tracker?.addMovement(e)
            MotionEvent.ACTION_UP -> {
                val vt = tracker
                tracker = null
                var vx = 0f
                if (vt != null) {
                    vt.addMovement(e)
                    vt.computeCurrentVelocity(1000)
                    vx = vt.xVelocity / u
                    vt.recycle()
                }
                val dist = hypot(e.x - downX, e.y - downY) / u
                if (dist < 30f && e.eventTime - downT < 600L) {
                    tap(downX / u, downY / u)
                    return true
                }
                if (abs(vx) > 600f) {
                    push(sign(vx), 1.3f)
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

    fun tapAtPixel(x: Float, y: Float) {
        if (ready) tap(x / u, y / u)
    }

    private fun tap(wx: Float, wy: Float) {
        setupView()
        val ok = proj.project(taxi.x.toDouble(), 45.0, taxi.wy, tmp)
        val tx = if (ok) tmp[0] else 500f
        val ty = if (ok) tmp[1] else worldH * 0.64f
        val k = if (ok) (proj.f / tmp[2]).toFloat() else 1f
        if (abs(wx - tx) < taxi.w * 0.7f * k && abs(wy - ty) < taxi.l * 0.6f * k) {
            onHaptic?.invoke(Haptics.Kind.TAP)
            if (settings.bubbles) say(taxi, cabLines().random(rnd), hex(0xFFE0A000))
            arm = 1f
            return
        }
        // Tap someone on the crossing and the cab goes for them
        var bestPed: Ped? = null
        var bestD = Float.MAX_VALUE
        for (p in peds) {
            if (!proj.project(p.x.toDouble(), 45.0, p.wy, tmp)) continue
            val kk = (proj.f / tmp[2]).toFloat()
            val d = hypot(wx - tmp[0], (wy - tmp[1]) * 0.7f)
            if (d < 70f * kk + 30f && d < bestD && p.wy < taxi.wy - taxi.l * 0.3) { bestD = d; bestPed = p }
        }
        bestPed?.let { p ->
            hunt?.targeted = false
            p.targeted = true
            hunt = p
            onHaptic?.invoke(Haptics.Kind.WAKE)
            if (settings.bubbles) bubbles += Bubble(listOf("Oh no!", "Hayi!", "Help!!", "Mama!").random(rnd), p.x, p.wy - 110.0, hex(0xFF37474F))
            return
        }
        // Tap a dazed rider and they get up and shake it off
        for (r in riders) {
            if (!proj.project(r.x.toDouble(), 10.0, r.wy, tmp)) continue
            if (hypot(wx - tmp[0], wy - tmp[1]) < 60f) {
                r.stood = true
                onHaptic?.invoke(Haptics.Kind.TICK)
                return
            }
        }
        push(if (wx < tx) -1f else 1f, 1f)
    }

    private fun push(dir: Float, strength: Float) {
        pushT = 0.32f
        taxi.vx = dir * 1150f * strength
        targetLane = ((taxi.x + dir * laneW * 0.9f - roadL) / laneW).toInt().coerceIn(0, 3)
        onHaptic?.invoke(Haptics.Kind.WAKE)
        arm = 1f
    }

    // ------------------------------------------------------------ street life

    private fun cabLines(): List<String> = when (settings.cab) {
        "minibus" -> listOf("Sho't left!", "Hola!", "Taxi! Taxi!", "Move it!", "Eish!", "Shap shap!")
        "tuktuk" -> listOf("Tuk tuk!", "Beep beep!", "Coming through!", "Hold on!")
        "rickshaw" -> listOf("Ring ring!", "Make way!", "Hup hup!", "Coming through!")
        "london" -> listOf("Mind the gap!", "Cheerio!", "Where to, guv?", "Coming through!")
        else -> listOf("BEEP BEEP!", "Move it!", "Eish!", "Shap shap!", "Coming through!", "Taxi!")
    }

    private val laneLines = floatArrayOf(170f, 335f, 500f, 665f, 830f)

    /** True when anything driving in the lane just past boundary [b] would reach the crossing soon. */
    private fun laneDanger(b: Float, dir: Float, p: Ped): Boolean {
        val lo = min(b, b + dir * laneW)
        val hi = max(b, b + dir * laneW)
        if (lo < roadL - 1f || hi > roadR + 1f) return false
        val crossT = laneW / p.speed + 0.5f
        fun check(v: Vehicle, vel: Float): Boolean {
            if (v.x + v.w / 2f < lo - 6f || v.x - v.w / 2f > hi + 6f) return false
            val dz = (v.wy - p.wy).toFloat()
            if (abs(dz) < v.l / 2f + 40f) return true
            val tt = when {
                dz > 0f && vel < 0f -> (dz - v.l / 2f) / -vel
                dz < 0f && vel > 0f -> (-dz - v.l / 2f) / vel
                else -> 99f
            }
            return tt < crossT
        }
        for (v in vehicles) if (!v.crashed && check(v, v.v)) return true
        return check(taxi, -taxiSpeed)
    }

    private fun touches(v: Vehicle, p: Ped, margin: Float): Boolean {
        val dx = p.x - v.x
        val dz = (p.wy - v.wy).toFloat()
        val ch = cos(v.heading); val sh = sin(v.heading)
        val lx = dx * ch + dz * sh
        val lz = -dx * sh + dz * ch
        return abs(lx) < v.w / 2f + 10f + margin && abs(lz) < v.l / 2f + 10f + margin
    }

    private fun updatePeds(dt: Float) {
        if (!settings.pedestrians) return
        pedTimer -= dt
        if (pedTimer <= 0f) {
            pedTimer = 0.8f + rnd.nextFloat() * 2.2f
            if (peds.size < 10) {
                val s0 = floor((taxi.wy - 4200.0) / 700.0).toLong()
                val s1 = floor((taxi.wy - 800.0) / 700.0).toLong()
                val crossings = (s0..s1).filter { it % 5 == 0L }
                if (crossings.isNotEmpty()) {
                    val seg = crossings[rnd.nextInt(crossings.size)]
                    val dir = if (rnd.nextBoolean()) 1f else -1f
                    val runner = rnd.nextFloat() < 0.15f
                    val p = Ped(if (dir > 0f) 105f else 895f, seg * 700.0 + 160.0 + (rnd.nextFloat() - 0.5f) * 80f, dir,
                        if (runner) 170f + rnd.nextFloat() * 40f else 70f + rnd.nextFloat() * 45f, rnd.nextInt(100000))
                    p.phase = rnd.nextFloat()
                    peds += p
                }
            }
        }
        val it = peds.iterator()
        while (it.hasNext()) {
            val p = it.next()
            if (p.jump > 0f) p.jump -= dt
            if (p.targeted) {
                p.waiting = true
                if (p.wy > taxi.wy + taxi.l) {
                    p.targeted = false
                    if (hunt === p) hunt = null
                }
            } else {
                // Walk to the next lane line, wait there while traffic flies past on both sides
                var nextB = Float.NaN
                for (b in if (p.dir > 0f) laneLines else laneLines.reversedArray()) {
                    if ((b - p.x) * p.dir > 0.5f) { nextB = b; break }
                }
                val atLine = laneLines.any { abs(it - p.x) < 0.6f }
                val laneAhead = if (atLine) laneDanger(laneLines.minByOrNull { abs(it - p.x) }!!, p.dir, p) else false
                if (atLine && laneAhead) {
                    p.waiting = true
                } else {
                    p.waiting = false
                    val inRoad = p.x > roadL && p.x < roadR
                    var step = p.dir * p.speed * dt
                    // Hurry when something swerves into the lane they are in
                    if (inRoad && !atLine) {
                        val back = if (nextB.isNaN()) p.x else nextB - p.dir * laneW
                        if (laneDanger(back, p.dir, p)) step *= 2.4f
                    }
                    val nx = p.x + step
                    if (!nextB.isNaN() && (nextB - nx) * p.dir <= 0f && laneDanger(nextB, p.dir, p)) {
                        p.x = nextB
                        p.waiting = true
                    } else {
                        p.x = nx
                        p.phase += abs(step) / 46f
                    }
                }
            }
            // Anything about to run them over: they leap clear (unless the cab is hunting them)
            for (v in vehicles) {
                if (v.crashed || !touches(v, p, 0f)) continue
                if (p.jump <= 0f) p.jump = 0.6f
                p.x += sign(p.x - v.x).let { s -> if (s == 0f) 1f else s } * 500f * dt
            }
            if (touches(taxi, p, 0f)) {
                if (p.targeted || pushT > 0f) {
                    hitPed(p, sign(p.x - taxi.x).let { s -> if (s == 0f) 1f else s })
                    it.remove()
                    continue
                }
                if (p.jump <= 0f) {
                    p.jump = 0.6f
                    if (!p.said && settings.bubbles) {
                        p.said = true
                        bubbles += Bubble(listOf("Hayi!", "Watch it!", "Yoh!").random(rnd), p.x, p.wy - 110.0, hex(0xFF37474F))
                    }
                }
                p.x += sign(p.x - taxi.x).let { s -> if (s == 0f) 1f else s } * 500f * dt
            }
            if (p.x < 70f || p.x > 930f || p.wy > camY + max(gBot.toDouble(), worldH.toDouble()) + 300.0) {
                if (hunt === p) hunt = null
                it.remove()
            }
        }
    }

    private fun hitPed(p: Ped, dir: Float) {
        if (hunt === p) hunt = null
        val r = Rider(p.x, p.wy, dir * 260f + taxi.vx * 0.3f, -taxiSpeed * 0.5f - 120f, p.hair, p.shirt)
        r.spin = dir * 10f
        riders += r
        onHaptic?.invoke(Haptics.Kind.GALLOP)
        if (settings.shake) shake = 0.8f
        if (settings.bubbles) say(taxi, listOf("Oops!", "Sorry!!", "Eish!", "My bad!").random(rnd), hex(0xFFE0A000))
        if (settings.gore != "off") {
            val n = if (settings.gore == "more") 14 else 5
            for (k in 0 until n) {
                val q = particle(7, p.x, p.wy)
                q.vx = dir * (80f + rnd.nextFloat() * 260f)
                q.vy = -taxiSpeed * 0.3f + (rnd.nextFloat() - 0.5f) * 300f
                q.size = 3f + rnd.nextFloat() * 4f
                q.life = 0.6f; q.max = 0.6f
                q.color = hex(0xFFB0121B)
            }
        }
    }

    /** Exhaust puffs from everything with an engine. */
    private fun exhaust(dt: Float) {
        val near = camY + gBot
        val far = camY + gTop - 300.0
        fun puff(v: Vehicle, vel: Float, rate: Float, color: Int) {
            if (v.wy < far || v.wy > near || rnd.nextFloat() >= dt * rate) return
            val side = if (rnd.nextBoolean()) 0.3f else -0.3f
            val ch = cos(v.heading); val sh = sin(v.heading)
            val lx = side * v.w
            val lz = v.l / 2f + 6f
            val p = particle(10, v.x + lx * ch - lz * sh, v.wy + (lx * sh + lz * ch))
            p.vx = (rnd.nextFloat() - 0.5f) * 30f + windDir() * 60f * windy
            p.vy = vel * 0.3f + 30f
            p.size = 6f + rnd.nextFloat() * 4f
            p.life = 1.1f; p.max = 1.1f
            p.color = color
        }
        for (v in vehicles) {
            if (v.crashed) continue
            when (v.type) {
                VType.TRUCK -> puff(v, v.v, 9f, hex(0xFF3A3A3A))
                VType.MINIBUS -> puff(v, v.v, 6f, hex(0xFF5A5A5A))
                VType.MOTORBIKE -> puff(v, v.v, 5f, hex(0xFFB0B4BA))
                VType.CAR -> puff(v, v.v, 3f, hex(0xFFC4C8CC))
                else -> {}
            }
        }
        when (settings.cab) {
            "rickshaw" -> {}
            "minibus" -> puff(taxi, -taxiSpeed, 8f, hex(0xFF4A4A4A))
            "tuktuk" -> puff(taxi, -taxiSpeed, 9f, hex(0xFF8F9BAA))
            else -> puff(taxi, -taxiSpeed, 5f, hex(0xFFBFC3C8))
        }
    }

    /** Potholes for a 700-unit stretch: x, z, radius triples. */
    private fun potholes(seg: Long): FloatArray {
        val r = segRandom(seg, 31)
        val n = when { r.nextFloat() < 0.35f -> 0; r.nextFloat() < 0.7f -> 1; else -> 2 }
        val out = FloatArray(n * 3)
        for (k in 0 until n) {
            out[k * 3] = roadL + 40f + r.nextFloat() * (roadR - roadL - 80f)
            out[k * 3 + 1] = (seg * 700.0 + 280.0 + r.nextFloat() * 400.0 - seg * 700.0).toFloat()   // offset inside the stretch
            out[k * 3 + 2] = 20f + r.nextFloat() * 22f
        }
        return out
    }

    /** Burst sewer for this stretch, or null: side (0 left, 1 right) and the z where the manhole sits. */
    private fun sewage(seg: Long): Double? {
        val r = segRandom(seg, 41)
        if (r.nextFloat() > 0.16f || seg % 5 == 0L) return null
        return floor(seg * 700.0 + 120.0 + r.nextFloat() * 120.0) + (if (r.nextBoolean()) 0.0 else 0.5)
    }

    private fun sewageSide(z: Double) = if (z - floor(z) > 0.25) 0 else 1

    private fun streetHazards(dt: Float) {
        bumpT = max(0f, bumpT - dt)
        bumpCd -= dt
        val seg = floor(taxi.wy / 700.0).toLong()
        for (sg in seg - 1..seg + 1) {
            val ph = potholes(sg)
            for (k in 0 until ph.size / 3) {
                val px = ph[k * 3]
                val pz = sg * 700.0 + ph[k * 3 + 1]
                val pr = ph[k * 3 + 2]
                if (abs(taxi.wy - pz) > taxi.l / 2f) continue
                for (side in floatArrayOf(-1f, 1f)) {
                    val wx = taxi.x + side * (taxi.w / 2f - 14f)
                    if (abs(wx - px) < pr && bumpCd <= 0f) {
                        bumpT = 0.28f
                        bumpCd = 0.35f
                        bumpSide = side
                        onHaptic?.invoke(Haptics.Kind.TICK)
                        if (settings.shake) shake = max(shake, 0.3f)
                        if (wet > 0.3f) spray(taxi)
                    }
                }
            }
            val sw = sewage(sg) ?: continue
            val sideL = sewageSide(sw) == 0
            val edge = if (sideL) roadL else roadR
            val inStream = taxi.wy in sw - 20.0..sw + 460.0 && abs(taxi.x - edge) < taxi.w / 2f + 160f
            if (inStream && rnd.nextFloat() < dt * 40f) {
                val q = particle(3, taxi.x + (rnd.nextFloat() - 0.5f) * taxi.w, taxi.wy + taxi.l * 0.4)
                q.vx = (rnd.nextFloat() - 0.5f) * 140f
                q.vy = 60f
                q.size = 10f + rnd.nextFloat() * 10f
                q.life = 0.7f; q.max = 0.7f
                q.color = hex(0xFF8A7F55)
            }
        }
        // Plastic bags flying about on a windy day
        if (windy > 0.3f && rnd.nextFloat() < dt * 0.6f * windy) {
            val q = particle(9, if (windDir() > 0f) 60f else 940f, taxi.wy - 600.0 - rnd.nextFloat() * 1500.0)
            q.vx = windDir() * 120f
            q.vy = (rnd.nextFloat() - 0.5f) * 40f
            q.size = 14f
            q.life = 7f; q.max = 7f
            q.vr = 3f
            q.color = hex(0xFFF2F2F2)
        }
    }

    private fun drawStreetLitter(c: Canvas) {
        for (seg in segRange()) {
            // Potholes
            val ph = potholes(seg)
            for (k in 0 until ph.size / 3) {
                val px = ph[k * 3]
                val py = (seg * 700.0 + ph[k * 3 + 1] - camY).toFloat()
                val pr = ph[k * 3 + 2]
                val rr = Random(seg * 31L + k)
                path.reset()
                for (i in 0 until 10) {
                    val a = i / 10f * 6.2832f
                    val rad = pr * (0.75f + rr.nextFloat() * 0.4f)
                    val x = px + cos(a) * rad
                    val y = py + sin(a) * rad * 0.8f
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                fill.color = hex(0xFF5E6064)
                c.save(); c.translate(1.5f, 2f); c.drawPath(path, fill); c.restore()
                fill.color = hex(0xFF1C1D1F)
                c.drawPath(path, fill)
                fill.color = if (wet > 0.2f) withAlpha(hex(0xFF526676), (220 * wet).toInt()) else hex(0xFF2A2B2E)
                c.drawOval(px - pr * 0.55f, py - pr * 0.4f, px + pr * 0.5f, py + pr * 0.42f, fill)
                fill.color = withAlpha(hex(0xFF7A7C80), 200)
                c.drawCircle(px + pr * 0.9f, py - pr * 0.5f, 2.5f, fill)
                c.drawCircle(px - pr * 0.8f, py + pr * 0.7f, 2f, fill)
            }
            // Burst sewer: a manhole spilling dirty water down the gutter
            sewage(seg)?.let { z ->
                val left = sewageSide(z) == 0
                val edge = if (left) roadL + 4f else roadR - 4f
                val inDir = if (left) 1f else -1f
                val y0 = (z - camY).toFloat()
                path.reset()
                path.moveTo(edge, y0 - 20f)
                val steps = 12
                for (i in 0..steps) {
                    val k = i / steps.toFloat()
                    val wdt = 26f + 130f * smoothstep(0f, 1f, k) + sin(k * 9f + seg) * 10f
                    path.lineTo(edge + inDir * wdt, y0 + k * 440f)
                }
                path.lineTo(edge, y0 + 460f)
                path.close()
                fill.color = withAlpha(hex(0xFF5C5838), 215)
                c.drawPath(path, fill)
                line.color = withAlpha(hex(0xFFB8B07A), 120)
                line.strokeWidth = 2.5f
                for (i in 0 until 8) {
                    val k = ((i / 8f) + t * 0.18f) % 1f
                    val yy = y0 + k * 430f
                    val half = 10f + 60f * smoothstep(0f, 1f, k)
                    c.drawLine(edge + inDir * (half * 0.4f), yy, edge + inDir * (half * 1.3f), yy + 10f, line)
                }
                fill.color = hex(0xFF2B2D30)
                c.drawCircle(edge + inDir * 34f, y0, 22f, fill)
                fill.color = hex(0xFF5A5D62)
                c.drawCircle(edge + inDir * 52f, y0 - 14f, 20f, fill)
                fill.color = withAlpha(hex(0xFFD8D2A0), 170)
                for (i in 0 until 4) {
                    val bob = (t * 2f + i) % 1f
                    c.drawCircle(edge + inDir * (30f + i * 6f), y0 - 6f + i * 4f, 3f + bob * 4f, fill)
                }
            }
            // Rubbish, mostly blown into the gutters
            val r = segRandom(seg, 51)
            val n = 3 + r.nextInt(6)
            for (k in 0 until n) {
                val gutter = r.nextFloat() < 0.7f
                val x = if (gutter) {
                    if (r.nextBoolean()) roadL + 8f + r.nextFloat() * 34f else roadR - 8f - r.nextFloat() * 34f
                } else 100f + r.nextFloat() * 800f
                val y = (seg * 700.0 + r.nextFloat() * 700.0 - camY).toFloat()
                val rot = r.nextFloat() * 360f
                val kind = r.nextInt(5)
                c.save()
                c.translate(x + if (kind == 3) sin(t * 3f + k) * 6f * windy else 0f, y)
                c.rotate(rot)
                when (kind) {
                    0 -> { // crumpled paper
                        fill.color = hex(0xFFE9E6DC)
                        path.reset(); path.moveTo(-8f, -6f); path.lineTo(2f, -9f); path.lineTo(9f, -2f); path.lineTo(6f, 8f); path.lineTo(-5f, 7f); path.close()
                        c.drawPath(path, fill)
                        line.color = hex(0xFFB8B3A6); line.strokeWidth = 1.2f
                        c.drawLine(-4f, -3f, 4f, 3f, line)
                    }
                    1 -> { // can
                        fill.color = if (r.nextBoolean()) hex(0xFFC62828) else hex(0xFFB0BEC5)
                        c.drawRoundRect(-5f, -10f, 5f, 10f, 3f, 3f, fill)
                        fill.color = hex(0xFFD7DCE0)
                        c.drawRect(-5f, -10f, 5f, -7f, fill)
                    }
                    2 -> { // chip packet
                        fill.color = if (r.nextBoolean()) hex(0xFFF9A825) else hex(0xFFD84315)
                        c.drawRoundRect(-9f, -12f, 9f, 12f, 2f, 2f, fill)
                        fill.color = withAlpha(hex(0xFFFFFFFF), 150)
                        c.drawRect(-9f, -3f, 9f, 3f, fill)
                    }
                    3 -> { // plastic bag
                        fill.color = withAlpha(hex(0xFFF5F5F5), 190)
                        c.drawOval(-13f, -9f, 13f, 9f, fill)
                        fill.color = withAlpha(hex(0xFFFFFFFF), 220)
                        c.drawOval(-6f, -12f, 0f, -6f, fill)
                    }
                    else -> { // bottle
                        fill.color = withAlpha(hex(0xFF2E7D32), 210)
                        c.drawRoundRect(-4f, -11f, 4f, 9f, 2f, 2f, fill)
                        c.drawRect(-1.8f, -17f, 1.8f, -11f, fill)
                    }
                }
                c.restore()
            }
        }
    }

    private val cablePts = FloatArray(3 * 17)

    /** A sagging wire between two points, drawn in perspective. */
    private fun cable(c: Canvas, x0: Double, y0: Double, z0: Double, x1: Double, y1: Double, z1: Double, sag: Double, color: Int = hex(0xFF1B1C1E)) {
        val n = 16
        for (i in 0..n) {
            val k = i / n.toDouble()
            if (!proj.project(x0 + (x1 - x0) * k, y0 + (y1 - y0) * k - sag * 4.0 * k * (1.0 - k), z0 + (z1 - z0) * k, cablePts, i * 3)) return
        }
        line.color = color
        for (i in 0 until n) {
            line.strokeWidth = max(0.9f, (proj.f / cablePts[i * 3 + 2]).toFloat() * 2.4f)
            c.drawLine(cablePts[i * 3], cablePts[i * 3 + 1], cablePts[i * 3 + 3], cablePts[i * 3 + 4], line)
        }
    }

    private fun crossCable(c: Canvas, z: Double, seg: Int) {
        cable(c, 128.0, 226.0, z, 872.0, 226.0, z, 34.0)
        cable(c, 128.0, 214.0, z + 4.0, 872.0, 214.0, z + 4.0, 40.0)
        cable(c, 128.0, 202.0, z - 4.0, 872.0, 202.0, z - 4.0, 30.0)
        // A pair of old sneakers thrown over the wire
        if (Math.floorMod(seg, 6) == 0) {
            val k = 0.42
            val y = 214.0 - 40.0 * 4.0 * k * (1.0 - k)
            val x = 128.0 + 744.0 * k
            cable(c, x, y, z + 4.0, x - 8.0, y - 34.0, z + 4.0, 0.0, hex(0xFFDDDDDD))
            cable(c, x, y, z + 4.0, x + 8.0, y - 30.0, z + 4.0, 0.0, hex(0xFFDDDDDD))
            for (dx in doubleArrayOf(-8.0, 8.0)) if (proj.project(x + dx, y - 38.0, z + 4.0, tmp)) {
                val kk = (proj.f / tmp[2]).toFloat()
                fill.color = hex(0xFFF2F2F2)
                c.drawRoundRect(tmp[0] - 6f * kk, tmp[1] - 5f * kk, tmp[0] + 6f * kk, tmp[1] + 9f * kk, 3f * kk, 3f * kk, fill)
                fill.color = hex(0xFFD32F2F)
                c.drawRect(tmp[0] - 6f * kk, tmp[1] + 5f * kk, tmp[0] + 6f * kk, tmp[1] + 9f * kk, fill)
            }
        }
    }


    // ------------------------------------------------------------ view

    private val proj = Projector()
    private val world3d = WorldRenderer()
    private val buildings = BuildingPainter()
    private val groundM = android.graphics.Matrix()
    private var gTop = -3000f      // ground-space (wy - camY) of the far edge
    private var gBot = 2000f       // ground-space of the near edge
    private var horizonY = -1f
    private val lit = FloatArray(8 * 400)
    private val litCount = IntArray(1)
    private val tmp = FloatArray(6)

    private fun tilt(): Float = settings.tilt.toFloat().coerceIn(30f, 90f)

    /** Places the camera behind and above the taxi and works out what part of the street is visible. */
    private fun setupView() {
        val k = (90f - tilt()) / 60f
        val cyFrac = lerp(0.64f, 0.76f, k)
        val dist = lerp(2400f, 1700f, k).toDouble()
        val shift = if (settings.parallax) ((0.5f - page) * 60f).toDouble() else 0.0
        proj.set(500.0 - shift, taxi.wy, tilt(), dist, 500f, worldH * cyFrac)
        val far = proj.groundZ(-40f)
        val near = proj.groundZ(worldH + 60f)
        val farZ = if (far == null) taxi.wy - 6000.0 else max(far, taxi.wy - 6000.0)
        val nearZ = near ?: (taxi.wy + 1500.0)
        gTop = (farZ - camY).toFloat()
        gBot = (nearZ - camY).toFloat() + 40f
        horizonY = proj.horizon()
    }

    // ------------------------------------------------------------ draw

    fun draw(canvas: Canvas) {
        if (!ready) return
        val c = canvas
        setupView()
        c.save()
        c.scale(u, u)
        world3d.pixelScale = u
        world3d.beginFrame()
        buildings.beginFrame()
        litCount[0] = 0
        if (shake > 0.01f) c.translate(sin(t * 63f) * 8f * shake, cos(t * 57f) * 8f * shake)
        drawSky(c)

        // Everything painted flat on the ground, in true perspective
        c.save()
        val far = min(camY + gTop - 20000.0, taxi.wy - 30000.0)
        if (proj.groundMatrix(camY, camY + gBot, far, groundM)) {
            c.concat(groundM)
            drawGround(c)
            drawRoad(c)
            drawStreetLitter(c)
            drawDecals(c)
            drawParticles(c, ground = true)
            for (v in vehicles) {
                val sy = (v.wy - camY).toFloat()
                if (sy < gTop - 400f || sy > gBot + 400f) continue
                painter.shadow(c, v, v.x, sy)
            }
            painter.shadow(c, taxi, taxi.x, (taxi.wy - camY).toFloat())
            for (r in riders) painter.rider(c, r, r.x, (r.wy - camY).toFloat(), t)
        }
        c.restore()
        nightK = ((1f - daylight) * 0.62f + profile.grey * 0.12f).coerceIn(0f, 0.8f)
        litK = smoothstep(0.65f, 0.15f, daylight) + fog * 0.4f
        if (nightK > 0.01f) {
            fill.color = withAlpha(hex(0xFF081028), (nightK * 255f).toInt())
            c.drawRect(-50f, -50f, worldW + 50f, worldH + 50f, fill)
        }
        drawGroundLights(c)
        buildings.lit = litK
        drawObjects(c)
        drawParticles(c, ground = false)
        drawRain(c)
        drawFogAndNight(c)
        for (b in bubbles) {
            if (!proj.project(b.x.toDouble(), 170.0, b.wy + 40.0, tmp)) continue
            val a = clamp01(b.life / 0.3f)
            painter.bubble(c, b.text, tmp[0], tmp[1], a, b.color)
        }
        if (flash > 0.01f) {
            fill.color = withAlpha(hex(0xFFE8EEFF), (flash * 130f).toInt())
            c.drawRect(-50f, -50f, worldW + 50f, worldH + 50f, fill)
        }
        c.restore()
        c.save()
        c.scale(u, u)
        if (!lockScreen || settings.clockOnLock) clock.draw(c, worldH, daylight, settings, 0f) else clock.bounds.setEmpty()
        c.restore()
    }

    private fun skyColors(): Pair<Int, Int> {
        var top = lerpColor(hex(0xFF0A1226), hex(0xFF6E9CC0), daylight)
        var bottom = lerpColor(hex(0xFF1E2C47), hex(0xFFCFDCE3), daylight)
        top = lerpColor(top, hex(0xFF4B5A86), dusk * 0.45f)
        bottom = lerpColor(bottom, hex(0xFFF0A372), dusk * 0.75f)
        val g = profile.grey
        top = lerpColor(top, lerpColor(hex(0xFF1C2128), hex(0xFF7D888F), daylight), g)
        bottom = lerpColor(bottom, lerpColor(hex(0xFF2A3038), hex(0xFFAEB6BA), daylight), g)
        return top to bottom
    }

    private fun drawSky(c: Canvas) {
        val (top, bottom) = skyColors()
        c.drawColor(bottom or (0xFF shl 24))
        if (horizonY <= 0f) return
        fill.color = hex(0xFF000000)
        fill.shader = android.graphics.LinearGradient(0f, 0f, 0f, horizonY, top, bottom, android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(-50f, -50f, worldW + 50f, horizonY + 2f, fill)
        fill.shader = null
        // Distant skyline
        val r = Random(42)
        var x = -60f
        val haze = lerpColor(bottom, hex(0xFF5A6470), 0.35f)
        while (x < worldW + 60f) {
            val w = 40f + r.nextFloat() * 70f
            val h = 30f + r.nextFloat() * 120f
            fill.color = withAlpha(haze, 200)
            c.drawRect(x, horizonY - h, x + w, horizonY + 2f, fill)
            if (r.nextFloat() < 0.2f) c.drawRect(x + w * 0.4f, horizonY - h - 40f, x + w * 0.5f, horizonY - h, fill)
            x += w + r.nextFloat() * 10f
        }
    }

    // Deterministic scenery per 700-unit segment
    private fun segRandom(seg: Long, salt: Int) = Random(seg * 7919L + salt * 104729L)

    private fun segRange(): LongRange {
        val seg0 = floor((camY + gTop) / 700.0).toLong() - 1
        val seg1 = floor((camY + gBot) / 700.0).toLong() + 1
        return seg0..seg1
    }

    private fun drawGround(c: Canvas) {
        val y0 = gTop - 30000f
        val y1 = gBot + 50f
        // City ground beyond the pavements
        fill.color = lerpColor(hex(0xFF5B5852), hex(0xFF3B3A38), wet * 0.6f)
        c.drawRect(-60000f, y0, 61000f, y1, fill)
        fill.color = lerpColor(hex(0xFFB9B4AA), hex(0xFF7E7B76), wet * 0.6f)
        c.drawRect(92f, y0, roadL, y1, fill)
        c.drawRect(roadR, y0, 908f, y1, fill)
        line.color = withAlpha(hex(0xFF8F8A80), 160)
        line.strokeWidth = 1.5f
        val off = ((((-camY) % 40.0) + 40.0) % 40.0).toFloat()
        var y = off + floor(gTop / 40f) * 40f - 40f
        while (y < gBot + 40f) {
            c.drawLine(92f, y, roadL, y, line)
            c.drawLine(roadR, y, 908f, y, line)
            y += 40f
        }
        c.drawLine(131f, y0, 131f, y1, line)
        c.drawLine(869f, y0, 869f, y1, line)
        fill.color = hex(0xFFD7D3CB)
        c.drawRect(roadL - 8f, y0, roadL, y1, fill)
        c.drawRect(roadR, y0, roadR + 8f, y1, fill)
    }

    private fun drawRoad(c: Canvas) {
        val y0 = gTop - 30000f
        val y1 = gBot + 50f
        val asphalt = lerpColor(hex(0xFF45484D), hex(0xFF2A2D32), wet)
        fill.color = asphalt
        c.drawRect(roadL, y0, roadR, y1, fill)
        for (seg in segRange()) {
            val r = segRandom(seg, 9)
            repeat(2) {
                val px = roadL + 20f + r.nextFloat() * (roadR - roadL - 120f)
                val py = (seg * 700.0 + r.nextFloat() * 600.0 - camY).toFloat()
                fill.color = lerpColor(asphalt, hex(0xFF000000), 0.12f)
                c.drawRoundRect(px, py, px + 60f + r.nextFloat() * 80f, py + 30f + r.nextFloat() * 50f, 8f, 8f, fill)
            }
            val mx = laneX(r.nextInt(4))
            val my = (seg * 700.0 + 350.0 - camY).toFloat()
            fill.color = hex(0xFF2B2D30)
            c.drawCircle(mx + 30f, my, 20f, fill)
            line.color = hex(0xFF54575C); line.strokeWidth = 2f
            c.drawCircle(mx + 30f, my, 20f, line)
            c.drawLine(mx + 16f, my, mx + 44f, my, line)
            if (wet > 0.2f && r.nextFloat() < 0.7f) {
                val px = roadL + 60f + r.nextFloat() * (roadR - roadL - 120f)
                val py = (seg * 700.0 + r.nextFloat() * 700.0 - camY).toFloat()
                fill.color = withAlpha(hex(0xFF5D7A8C), (90 * wet).toInt())
                c.drawOval(px - 70f, py - 26f, px + 70f, py + 26f, fill)
                fill.color = withAlpha(hex(0xFFFFFFFF), (40 * wet).toInt())
                c.drawOval(px - 40f, py - 14f, px + 10f, py - 4f, fill)
                if (profile.rain > 0) {
                    line.color = withAlpha(hex(0xFFFFFFFF), 90); line.strokeWidth = 1.5f
                    val k = (t * 1.5f + r.nextFloat()) % 1f
                    c.drawOval(px - 20f * k, py - 8f * k, px + 20f * k, py + 8f * k, line)
                }
            }
            if (seg % 5 == 0L) {
                val zy = (seg * 700.0 + 100.0 - camY).toFloat()
                fill.color = withAlpha(hex(0xFFF2F0EA), 225)
                var zx = roadL + 10f
                while (zx < roadR - 30f) {
                    c.drawRect(zx, zy, zx + 34f, zy + 120f, fill)
                    zx += 60f
                }
                c.drawRect(roadL + 2f, zy + 150f, roadR - 2f, zy + 162f, fill)
            }
        }
        val dashOff = ((((-camY) % 120.0) + 120.0) % 120.0).toFloat()
        fill.color = withAlpha(hex(0xFFF2F0EA), 220)
        val start = dashOff + floor(gTop / 120f) * 120f - 120f
        for (lx in floatArrayOf(roadL + laneW, roadL + laneW * 3f)) {
            var y = start
            while (y < gBot + 120f) {
                c.drawRect(lx - 4f, y, lx + 4f, y + 60f, fill)
                y += 120f
            }
        }
        fill.color = hex(0xFFE7B416)
        c.drawRect(500f - 9f, y0, 500f - 3f, y1, fill)
        c.drawRect(500f + 3f, y0, 500f + 9f, y1, fill)
        fill.color = withAlpha(hex(0xFFF2F0EA), 200)
        c.drawRect(roadL + 6f, y0, roadL + 12f, y1, fill)
        c.drawRect(roadR - 12f, y0, roadR - 6f, y1, fill)
        if (wet > 0.05f) {
            fill.color = withAlpha(hex(0xFFFFFFFF), (18 * wet).toInt())
            for (k in 0 until 5) {
                val x = roadL + 40f + k * 140f
                c.drawRect(x, y0, x + 50f, y1, fill)
            }
        }
    }

    private fun drawDecals(c: Canvas) {
        for (d in decals) {
            val y0 = (d.y0 - camY).toFloat()
            if (y0 < gTop - 100f || y0 > gBot + 100f) continue
            when (d.kind) {
                0 -> {
                    line.color = withAlpha(d.color, 120)
                    line.strokeWidth = d.size
                    c.drawLine(d.x0, y0, d.x1, (d.y1 - camY).toFloat(), line)
                }
                1 -> {
                    fill.color = withAlpha(d.color, 215)
                    c.drawCircle(d.x0, y0, d.size, fill)
                    val n = 6
                    for (k in 0 until n) {
                        val a = (d.seed % 100) / 15f + k * 6.28f / n
                        val rr = d.size * (0.5f + ((d.seed * (k + 3)) % 7) / 10f)
                        c.drawCircle(d.x0 + cos(a) * d.size * 0.9f, y0 + sin(a) * d.size * 0.9f, rr * 0.55f, fill)
                    }
                }
            }
        }
    }

    private fun drawParticles(c: Canvas, ground: Boolean) {
        for (p in particles) {
            val isGround = p.kind == 2 || p.kind == 5 || p.kind == 6 || p.kind == 7
            if (isGround != ground) continue
            val sy = (p.wy - camY).toFloat()
            if (sy < gTop - 100f || sy > gBot + 100f) continue
            val a = clamp01(p.life / p.max)
            if (ground) {
                when (p.kind) {
                    2 -> { fill.color = withAlpha(p.color, (min(1f, a * 3f) * 200f).toInt()); c.save(); c.rotate(Math.toDegrees(p.rot.toDouble()).toFloat(), p.x, sy); c.drawRect(p.x - p.size / 2f, sy - p.size / 2f, p.x + p.size / 2f, sy + p.size / 2f, fill); c.restore() }
                    5 -> {
                        c.save(); c.rotate(Math.toDegrees(p.rot.toDouble()).toFloat(), p.x, sy)
                        fill.color = p.color; c.drawRect(p.x - p.size, sy - p.size * 0.8f, p.x + p.size, sy + p.size * 0.8f, fill)
                        line.color = lerpColor(p.color, hex(0xFF000000), 0.3f); line.strokeWidth = 2f
                        c.drawLine(p.x - p.size, sy, p.x + p.size, sy, line)
                        c.restore()
                    }
                    6 -> { fill.color = p.color; c.drawCircle(p.x, sy, p.size, fill); fill.color = hex(0xFF8A8F95); c.drawCircle(p.x, sy, p.size * 0.4f, fill) }
                    7 -> { fill.color = withAlpha(p.color, (a * 230f).toInt()); c.drawCircle(p.x, sy, p.size, fill) }
                }
                continue
            }
            // Airborne particles are projected so smoke rises and sparks fly in 3D
            val height = when (p.kind) {
                0 -> 50.0 + (1f - a) * 160.0
                1 -> 30.0
                3 -> 20.0
                4 -> 60.0
                9 -> 40.0 + sin(p.rot) * 30.0
                10 -> 16.0 + (1f - a) * 55.0
                else -> 30.0
            }
            if (!proj.project(p.x.toDouble(), height, p.wy, tmp)) continue
            val k = (proj.f / tmp[2]).toFloat()
            val x = tmp[0]
            val y = tmp[1]
            val pc = if (nightK > 0.01f && (p.kind == 0 || p.kind == 10 || p.kind == 3)) lerpColor(p.color, hex(0xFF1A2236), nightK) else p.color
            when (p.kind) {
                0 -> { fill.color = withAlpha(pc, (a * 110f).toInt()); c.drawCircle(x, y, p.size * k, fill) }
                10 -> { fill.color = withAlpha(pc, (a * a * 85f).toInt()); c.drawCircle(x, y, p.size * k, fill) }
                1 -> { line.color = withAlpha(p.color, (a * 255f).toInt()); line.strokeWidth = p.size * k; c.drawLine(x, y, x - p.vx * 0.02f * k, y - p.vy * 0.02f * k, line) }
                3 -> { fill.color = withAlpha(pc, (a * 80f).toInt()); c.drawCircle(x, y, p.size * (1.5f - a) * k, fill) }
                4 -> { line.color = withAlpha(p.color, (a * 160f).toInt()); line.strokeWidth = 3f; c.drawLine(x, y - p.size / 2f * k, x, y + p.size / 2f * k, line) }
                9 -> {
                    c.save(); c.rotate(Math.toDegrees(p.rot.toDouble()).toFloat(), x, y)
                    fill.color = withAlpha(p.color, (min(1f, a * 2f) * 230f).toInt())
                    c.drawOval(x - p.size * k, y - p.size * 0.5f * k, x + p.size * k, y + p.size * 0.5f * k, fill)
                    c.restore()
                }
            }
        }
    }

    // ------------------------------------------------------------ 3D objects

    private class Item(var kind: Int, var depth: Double, var ref: Any?, var x: Double, var z: Double, var a: Double, var b: Double, var h: Double, var color: Int, var color2: Int, var seed: Int) {
        var sign = -1
        var side = 0
    }

    private val items = ArrayList<Item>()
    private var itemCount = 0

    private fun item(kind: Int, depth: Double, ref: Any?, x: Double, z: Double): Item {
        if (itemCount >= items.size) items += Item(0, 0.0, null, 0.0, 0.0, 0.0, 0.0, 0.0, 0, 0, 0)
        val it = items[itemCount++]
        it.kind = kind; it.depth = depth; it.ref = ref; it.x = x; it.z = z; it.sign = -1; it.side = 0
        return it
    }

    private fun drawObjects(c: Canvas) {
        itemCount = 0
        val zFar = camY + gTop - 200.0
        val zNear = camY + gBot + 300.0
        // Buildings along both sides
        for (seg in segRange()) {
            for (side in 0..1) {
                val r = segRandom(seg, side)
                var zz = seg * 700.0
                while (zz < (seg + 1) * 700.0) {
                    val len = 160.0 + r.nextFloat() * 260.0
                    val z0 = zz + 8.0
                    val z1 = min(zz + len, (seg + 1) * 700.0) - 8.0
                    val h = 140.0 + r.nextFloat() * 520.0
                    val col = intArrayOf(hex(0xFFB8AFA2), hex(0xFF8E959C), hex(0xFFC28A6E), hex(0xFF7D8C9A), hex(0xFFD3C7B0))[r.nextInt(5)]
                    val roof = intArrayOf(hex(0xFF8A8075), hex(0xFF6E6A66), hex(0xFFA0705A), hex(0xFF5E6A72))[r.nextInt(4)]
                    val sd = r.nextInt(1000)
                    val sg = if (r.nextFloat() < 0.5f && len > 190.0) r.nextInt(Street.SIGNS.size) else -1
                    zz += len
                    if (z1 < zFar - 800.0 || z0 > zNear) continue
                    val x0 = if (side == 0) -420.0 else 914.0
                    val x1 = if (side == 0) 86.0 else 1420.0
                    val itb = item(0, proj.depth((x0 + x1) / 2.0, h / 2.0, (z0 + z1) / 2.0), null, x0, z0)
                    itb.a = x1; itb.b = z1; itb.h = h; itb.color = col; itb.color2 = roof; itb.seed = sd
                    itb.sign = sg; itb.side = side
                }
            }
            // Street trees and lamps
            for (side in 0..1) {
                val r = segRandom(seg, 20 + side)
                val baseX = if (side == 0) 128.0 else 872.0
                val dir = if (side == 0) 1f else -1f
                val lz = seg * 700.0 + 520.0
                if (lz in zFar..zNear) {
                    val it = item(2, proj.depth(baseX, 100.0, lz), null, baseX, lz)
                    it.a = dir.toDouble()
                }
                repeat(2) { k ->
                    val tz = seg * 700.0 + 120.0 + k * 300.0 + r.nextFloat() * 120.0
                    val tx = baseX + dir * (r.nextFloat() * 20.0)
                    if (tz in zFar..zNear) {
                        val it = item(1, proj.depth(tx, 100.0, tz), null, tx, tz)
                        it.a = 0.85 + r.nextFloat() * 0.35
                    }
                }
            }
        }
        for (seg in segRange()) {
            val lz = seg * 700.0 + 520.0
            if (seg % 2 == 0L && lz in zFar..zNear) item(4, proj.depth(500.0, 220.0, lz), null, 0.0, lz).seed = seg.toInt()
            for (side in 0..1) {
                val x = if (side == 0) 128.0 else 872.0
                if (lz + 350.0 in zFar..zNear + 700.0) item(5, proj.depth(x, 220.0, lz + 350.0), null, x, lz)
            }
        }
        for (p in peds) {
            if (p.wy < zFar || p.wy > zNear) continue
            item(6, proj.depth(p.x.toDouble(), 40.0, p.wy), p, p.x.toDouble(), p.wy)
        }
        for (v in vehicles) {
            if (v.wy < zFar - 600.0 || v.wy > zNear) continue
            item(3, proj.depth(v.x.toDouble(), 40.0, v.wy), v, v.x.toDouble(), v.wy)
        }
        item(3, proj.depth(taxi.x.toDouble(), 40.0, taxi.wy), taxi, taxi.x.toDouble(), taxi.wy)
        // Far to near
        val list = items.subList(0, itemCount)
        list.sortByDescending { it.depth }
        val shadeDay = lerp(0.55f, 1f, daylight) * (1f - nightK)
        for (it in list) {
            when (it.kind) {
                0 -> buildings.draw(c, proj, it.x, it.a, it.z, it.b, it.h, lerpColor(it.color, hex(0xFF081028), nightK), lerpColor(it.color2, hex(0xFF081028), nightK), it.seed, lit, litCount,
                    if (it.sign >= 0) Street.SIGNS[it.sign] else null, if (it.side == 0) 1 else 3)
                1 -> {
                    val sway = sin(t * 2.2f + it.z.toFloat() * 0.01f) * 0.05f * windy
                    world3d.render(c, proj, Models3D.tree, it.x, 0.0, it.z, 0f, sway, it.a.toFloat(), shadeDay)
                }
                2 -> world3d.render(c, proj, Models3D.lamp(it.a.toFloat()), it.x, 0.0, it.z, 0f, 0f, 1f, shadeDay)
                3 -> drawVehicle3d(c, it.ref as Vehicle, shadeDay)
                4 -> crossCable(c, it.z, it.seed)
                5 -> {
                    cable(c, it.x, 224.0, it.z, it.x, 224.0, it.z + 700.0, 46.0)
                    cable(c, it.x, 214.0, it.z, it.x, 214.0, it.z + 700.0, 52.0)
                }
                6 -> {
                    val p = it.ref as Ped
                    val frame = if (p.waiting || p.targeted) 0 else ((p.phase * 8f).toInt() and 7)
                    val m = Street.person(p.shirt, p.pants, p.skin, p.hair, frame, p.speed > 150f)
                    val lift = if (p.jump > 0f) sin(p.jump / 0.6f * PI_F) * 45.0 else 0.0
                    val head = if (p.targeted) sin(t * 30f) * 0.08f else 0f
                    world3d.render(c, proj, m, p.x.toDouble(), lift, p.wy, if (p.dir > 0f) PI_F / 2f else -PI_F / 2f, head, 1f, shadeDay)
                }
            }
        }
    }

    private fun drawVehicle3d(c: Canvas, v: Vehicle, shade: Float) {
        if (v === taxi) {
            val frame = ((t * (1.6f + taxiSpeed / 380f) * 8f).toInt()) and 7
            val bump = if (bumpT > 0f) sin((1f - bumpT / 0.28f) * PI_F) else 0f
            world3d.render(c, proj, Street.cab(settings.cab, frame), v.x.toDouble(), bump * 9.0, v.wy, v.heading, bump * 0.05f * bumpSide, 1f, shade)
            return
        }
        val m = if (v.rider != null) Models3D.vehicle(v.type, v.color, 0, 0) else Models3D.vehicle(v.type, v.color, v.riderHelmet, v.riderShirt)
        var roll = v.roll
        var lift = 0.0
        if (v.fallen) roll = if (v.vx >= 0f) 1.45f else -1.45f
        if (roll != 0f) {
            // Keep a rolled vehicle resting on its side or roof instead of sinking into the road
            val halfW = v.w / 2f
            val hgt = when (v.type) {
                VType.TRUCK -> 170f
                VType.MINIBUS -> 125f
                VType.MOTORBIKE, VType.BICYCLE -> 120f
                else -> 80f
            }
            var minY = 0f
            for (cx in floatArrayOf(-halfW, halfW)) for (cy in floatArrayOf(0f, hgt)) {
                val y = cx * sin(roll) + cy * cos(roll)
                if (y < minY) minY = y
            }
            lift = (-minY).toDouble()
        }
        val dmg = if (v.damage > 0f) 1f - v.damage * 0.25f else 1f
        world3d.render(c, proj, m, v.x.toDouble(), lift, v.wy, v.heading, roll, 1f, shade * dmg)
    }

    private fun drawRain(c: Canvas) {
        if (profile.rain > 0) {
            line.color = withAlpha(hex(0xFFDCE6EE), 120)
            line.strokeWidth = 2f
            val n = min(drops.size, profile.rain / 2 + 40)
            for (i in 0 until n) {
                val d = drops[i]
                c.drawLine(d[0], d[1], d[0] + windDir() * 6f * windy, d[1] + 18f + d[2] * 10f, line)
            }
            line.strokeWidth = 1.6f
            for (s in splashes) {
                if (s[2] <= 0f || s[1] < horizonY) continue
                val k = 1f - s[2] / 0.45f
                line.color = withAlpha(hex(0xFFFFFFFF), ((1f - k) * 150f).toInt())
                c.drawOval(s[0] - 4f - 14f * k, s[1] - 2f - 6f * k, s[0] + 4f + 14f * k, s[1] + 2f + 6f * k, line)
            }
        }
        if (profile.snow > 0) {
            fill.color = withAlpha(hex(0xFFFFFFFF), 220)
            for (i in 0 until 90) {
                val d = drops[i]
                c.drawCircle((d[0] + sin(t + i) * 20f), (d[1] * 0.35f + t * 40f * d[2]) % (worldH + 20f), 3f + d[2] * 2f, fill)
            }
        }
    }

    private fun drawFogAndNight(c: Canvas) {
        // Distance haze towards the horizon
        val (_, skyBottom) = skyColors()
        if (horizonY > -200f) {
            val bandTop = max(horizonY - 10f, -50f)
            fill.color = hex(0xFF000000)
            fill.shader = android.graphics.LinearGradient(0f, bandTop, 0f, bandTop + worldH * 0.35f,
                withAlpha(skyBottom, 230), withAlpha(skyBottom, 0), android.graphics.Shader.TileMode.CLAMP)
            c.drawRect(-50f, bandTop, worldW + 50f, bandTop + worldH * 0.35f, fill)
            fill.shader = null
        }
        if (fog > 0.01f) {
            fill.color = withAlpha(lerpColor(hex(0xFF5A6470), hex(0xFFDDE2E5), daylight), (fog * 0.45f * 255f).toInt())
            c.drawRect(-50f, -50f, worldW + 50f, worldH + 50f, fill)
        }
        val warm = dusk * 0.12f
        if (warm > 0.01f) {
            fill.color = withAlpha(hex(0xFFFF9248), (warm * 255f).toInt())
            c.drawRect(-50f, -50f, worldW + 50f, worldH + 50f, fill)
        }
        if (litK < 0.03f) return
        // Headlamps and tail lamps on the vehicles themselves
        for (v in vehicles) lampDots(c, v)
        if (settings.cab != "rickshaw") lampDots(c, taxi)
        // The roof sign glows
        val signY = when (settings.cab) { "yellow" -> 92.0; "london" -> 110.0; else -> -1.0 }
        if (signY > 0 && proj.project(taxi.x.toDouble(), signY, taxi.wy + (if (settings.cab == "london") -taxi.l * 0.08 else taxi.l * 0.07), tmp)) {
            glow(c, tmp[0], tmp[1], 46f * (proj.f / tmp[2]).toFloat(), hex(0xFFFFE066), litK * 0.6f)
        }
    }

    private var nightK = 0f
    private var litK = 0f

    /** Street-lamp pools and headlight beams painted onto the road, under the cars. */
    private fun drawGroundLights(c: Canvas) {
        if (litK < 0.03f) return
        c.save()
        val far = camY + gTop - 2000.0
        if (proj.groundMatrix(camY, camY + gBot, far, groundM)) {
            c.concat(groundM)
            for (seg in segRange()) for (side in 0..1) {
                val ly = (seg * 700.0 + 520.0 - camY).toFloat()
                val lx = if (side == 0) 178f else 822f
                glow(c, lx, ly, 130f, hex(0xFFFFD58A), litK * 0.3f)
            }
            for (v in vehicles) {
                val sy = (v.wy - camY).toFloat()
                if (sy < gTop - 400f || sy > gBot + 400f) continue
                if (v.type == VType.BICYCLE || v.roll != 0f || v.fallen) continue
                lights(c, v, v.x, sy, litK * 2f)
            }
            if (settings.cab != "rickshaw") lights(c, taxi, taxi.x, (taxi.wy - camY).toFloat(), litK * 2f)
        }
        c.restore()
    }

    private fun lampDots(c: Canvas, v: Vehicle) {
        if (v.type == VType.BICYCLE || v.roll != 0f || v.fallen) return
        val ch = cos(v.heading); val sh = sin(v.heading)
        for (front in intArrayOf(-1, 1)) for (side in intArrayOf(-1, 1)) {
            val lx = side * v.w * 0.32f
            val lz = front * (v.l / 2f + 2f)
            val wx = v.x + lx * ch - lz * sh
            val wz = v.wy + (lx * sh + lz * ch)
            if (!proj.project(wx.toDouble(), 30.0, wz, tmp)) continue
            val k = (proj.f / tmp[2]).toFloat()
            if (front < 0) glow(c, tmp[0], tmp[1], 16f * k, hex(0xFFFFF6D8), litK * 0.9f)
            else glow(c, tmp[0], tmp[1], 10f * k, hex(0xFFFF2A1F), litK * 0.7f)
        }
    }

    private fun lights(c: Canvas, v: Vehicle, sx: Float, sy: Float, lit: Float) {
        c.save()
        c.translate(sx, sy)
        c.rotate(Math.toDegrees(v.heading.toDouble()).toFloat())
        val front = -v.l / 2f
        val reach = if (v.crashed) 110f else 250f
        for (k in 0 until 3) {
            val spread = 1f + k * 0.25f
            path.reset()
            path.moveTo(-v.w * 0.35f, front)
            path.lineTo(v.w * 0.35f, front)
            path.lineTo(v.w * 0.9f * spread, front - reach * spread)
            path.lineTo(-v.w * 0.9f * spread, front - reach * spread)
            path.close()
            fill.color = withAlpha(hex(0xFFFFF3CF), (lit * 16f / (k + 1)).toInt())
            c.drawPath(path, fill)
        }
        if (wet > 0.3f) {
            fill.color = withAlpha(hex(0xFFFF3B30), (lit * 40f * wet).toInt())
            c.drawRect(-v.w * 0.4f, v.l / 2f, -v.w * 0.28f, v.l / 2f + 90f, fill)
            c.drawRect(v.w * 0.28f, v.l / 2f, v.w * 0.4f, v.l / 2f + 90f, fill)
        }
        c.restore()
    }

    private fun glow(c: Canvas, x: Float, y: Float, r: Float, color: Int, strength: Float) {
        if (strength <= 0.01f) return
        val steps = 8
        fill.color = withAlpha(color, (strength * 255f / steps).toInt().coerceAtLeast(1))
        for (i in 0 until steps) {
            val k = i / (steps - 1f)
            c.drawCircle(x, y, lerp(r, r * 0.15f, k * k), fill)
        }
    }
}
