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
            val tx = laneX(targetLane) + weave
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
        // Horn and attitude
        beepT -= dt
        if (beepT <= 0f) {
            beepT = 6f + rnd.nextFloat() * 10f
            if (settings.bubbles) say(taxi, listOf("BEEP BEEP!", "Move it!", "Eish!", "Shap shap!", "Coming through!", "Taxi!").random(rnd), hex(0xFFE0A000))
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
        riders.removeAll { it.wy > camY + worldH + 400.0 }
    }

    private fun manageTraffic() {
        val top = camY - 350.0
        for (lane in 0 until 4) {
            var minY = Double.MAX_VALUE
            for (v in vehicles) if (!v.crashed && v.lane == lane && v.wy < minY) minY = v.wy
            val need = if (minY == Double.MAX_VALUE) top else minY - spacing()
            if (need > top - 1200.0 && (minY == Double.MAX_VALUE || minY > top)) {
                spawnAt(lane, min(need, top))
            }
        }
        vehicles.removeAll { it.wy > camY + worldH + 700.0 || it.wy < camY - 4500.0 }
        decals.removeAll { min(it.y0, it.y1) > camY + worldH + 200.0 }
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
                0 -> 0.8f
                else -> 0.5f
            }
            p.vx *= exp(-drag * dt)
            p.vy *= exp(-drag * dt)
            p.x += p.vx * dt
            p.wy += (p.vy * dt).toDouble()
            p.rot += p.vr * dt
            p.vr *= exp(-1.5f * dt)
            if (p.kind == 0) p.size += 18f * dt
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

    private fun screenX(x: Float) = x + pageShift()
    private fun pageShift() = if (settings.parallax) (0.5f - page) * 40f else 0f

    private fun tap(wx: Float, wy: Float) {
        val tx = screenX(taxi.x)
        val ty = (taxi.wy - camY).toFloat()
        if (abs(wx - tx) < taxi.w * 0.7f && abs(wy - ty) < taxi.l * 0.6f) {
            onHaptic?.invoke(Haptics.Kind.TAP)
            if (settings.bubbles) say(taxi, listOf("BEEP BEEP!", "Haha!", "Hold on!", "Next stop!").random(rnd), hex(0xFFE0A000))
            arm = 1f
            return
        }
        // Tap a dazed rider and he gets up and shakes it off
        for (r in riders) {
            if (hypot(wx - screenX(r.x), wy - (r.wy - camY).toFloat()) < 50f) {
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

    // ------------------------------------------------------------ draw

    fun draw(canvas: Canvas) {
        if (!ready) return
        val c = canvas
        c.save()
        c.scale(u, u)
        c.drawColor(hex(0xFF2E3035))
        if (shake > 0.01f) c.translate(sin(t * 63f) * 8f * shake, cos(t * 57f) * 8f * shake)
        c.translate(pageShift(), 0f)
        val top = camY
        val bottom = camY + worldH

        drawRoofsAndWalks(c, top, bottom)
        drawRoad(c, top, bottom)
        drawDecals(c)
        // Ground-level particles (glass, boxes, hubcaps)
        drawParticles(c, ground = true)
        for (v in vehicles) {
            val sy = (v.wy - camY).toFloat()
            if (sy < -v.l || sy > worldH + v.l) continue
            painter.shadow(c, v, v.x, sy)
        }
        painter.shadow(c, taxi, taxi.x, (taxi.wy - camY).toFloat())
        for (v in vehicles) {
            val sy = (v.wy - camY).toFloat()
            if (sy < -v.l || sy > worldH + v.l) continue
            painter.draw(c, v, v.x, sy, t, wet)
        }
        for (r in riders) painter.rider(c, r, r.x, (r.wy - camY).toFloat(), t)
        // The star
        c.save()
        c.translate(taxi.x, (taxi.wy - camY).toFloat())
        c.rotate(Math.toDegrees(taxi.heading.toDouble()).toFloat())
        painter.taxi(c, taxi.w, taxi.l, t, arm)
        c.restore()
        drawTrees(c, top, bottom)
        drawParticles(c, ground = false)
        drawRain(c)
        drawFogAndNight(c, top, bottom)
        for (b in bubbles) {
            val a = clamp01(b.life / 0.3f)
            painter.bubble(c, b.text, b.x, (b.wy - camY).toFloat(), a, b.color)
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

    // Deterministic scenery per 700-unit segment
    private fun segRandom(seg: Long, salt: Int) = Random(seg * 7919L + salt * 104729L)

    private fun drawRoofsAndWalks(c: Canvas, top: Double, bottom: Double) {
        val seg0 = floor(top / 700.0).toLong() - 1
        val seg1 = floor(bottom / 700.0).toLong() + 1
        // Pavements
        fill.color = lerpColor(hex(0xFFB9B4AA), hex(0xFF7E7B76), wet * 0.6f)
        c.drawRect(92f, -10f, roadL, worldH + 10f, fill)
        c.drawRect(roadR, -10f, 908f, worldH + 10f, fill)
        line.color = withAlpha(hex(0xFF8F8A80), 160)
        line.strokeWidth = 1.5f
        val off = (((-top) % 40.0 + 40.0) % 40.0).toFloat()
        var y = off - 40f
        while (y < worldH + 40f) {
            c.drawLine(92f, y, roadL, y, line)
            c.drawLine(roadR, y, 908f, y, line)
            y += 40f
        }
        c.drawLine(131f, -10f, 131f, worldH + 10f, line)
        c.drawLine(869f, -10f, 869f, worldH + 10f, line)
        // Kerbs
        fill.color = hex(0xFFD7D3CB)
        c.drawRect(roadL - 8f, -10f, roadL, worldH + 10f, fill)
        c.drawRect(roadR, -10f, roadR + 8f, worldH + 10f, fill)
        // Rooftops
        for (seg in seg0..seg1) {
            for (side in 0..1) {
                val r = segRandom(seg, side)
                var yy = seg * 700.0
                while (yy < (seg + 1) * 700.0) {
                    val len = 160.0 + r.nextFloat() * 260.0
                    val y0 = (yy - camY).toFloat() + 6f
                    val y1 = (min(yy + len, (seg + 1) * 700.0) - camY).toFloat() - 6f
                    val x0 = if (side == 0) -20f else 914f
                    val x1 = if (side == 0) 86f else 1020f
                    val col = intArrayOf(hex(0xFF8A8075), hex(0xFF6E6A66), hex(0xFFA0705A), hex(0xFF5E6A72), hex(0xFF9C9488))[r.nextInt(5)]
                    fill.color = lerpColor(col, hex(0xFF000000), 0.25f)
                    c.drawRect(x0, y0, x1, y1, fill)
                    fill.color = lerpColor(col, hex(0xFF2A2D33), wet * 0.3f)
                    c.drawRect(x0 + 4f, y0 + 4f, x1 - 4f, y1 - 4f, fill)
                    when (r.nextInt(4)) {
                        0 -> { fill.color = hex(0xFFD5D8DB); c.drawCircle((x0 + x1) / 2f, (y0 + y1) / 2f, 22f, fill); fill.color = hex(0xFFAEB2B6); c.drawCircle((x0 + x1) / 2f, (y0 + y1) / 2f, 14f, fill) }
                        1 -> { fill.color = hex(0xFF9EA4AA); c.drawRect(x0 + 16f, y0 + 20f, x0 + 50f, y0 + 54f, fill); fill.color = hex(0xFF6B7176); c.drawCircle(x0 + 33f, y0 + 37f, 12f, fill) }
                        2 -> { fill.color = hex(0xFF2B3A55); var py = y0 + 14f; while (py < y1 - 30f) { c.drawRect(x0 + 12f, py, x1 - 12f, py + 22f, fill); py += 28f } }
                        else -> {}
                    }
                    yy += len
                }
            }
        }
    }

    private fun drawRoad(c: Canvas, top: Double, bottom: Double) {
        val asphalt = lerpColor(hex(0xFF45484D), hex(0xFF2A2D32), wet)
        fill.color = asphalt
        c.drawRect(roadL, -10f, roadR, worldH + 10f, fill)
        val seg0 = floor(top / 700.0).toLong() - 1
        val seg1 = floor(bottom / 700.0).toLong() + 1
        for (seg in seg0..seg1) {
            val r = segRandom(seg, 9)
            // Patches and manholes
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
            // Puddles when wet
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
            // Zebra crossing every few blocks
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
        // Lane markings
        val dashOff = ((((-top) % 120.0) + 120.0) % 120.0).toFloat()
        fill.color = withAlpha(hex(0xFFF2F0EA), 220)
        for (lx in floatArrayOf(roadL + laneW, roadL + laneW * 3f)) {
            var y = dashOff - 120f
            while (y < worldH + 120f) {
                c.drawRect(lx - 4f, y, lx + 4f, y + 60f, fill)
                y += 120f
            }
        }
        fill.color = hex(0xFFE7B416)
        c.drawRect(500f - 9f, -10f, 500f - 3f, worldH + 10f, fill)
        c.drawRect(500f + 3f, -10f, 500f + 9f, worldH + 10f, fill)
        fill.color = withAlpha(hex(0xFFF2F0EA), 200)
        c.drawRect(roadL + 6f, -10f, roadL + 12f, worldH + 10f, fill)
        c.drawRect(roadR - 12f, -10f, roadR - 6f, worldH + 10f, fill)
        // Wet sheen streaks
        if (wet > 0.05f) {
            fill.color = withAlpha(hex(0xFFFFFFFF), (18 * wet).toInt())
            for (k in 0 until 5) {
                val x = roadL + 40f + k * 140f
                c.drawRect(x, -10f, x + 50f, worldH + 10f, fill)
            }
        }
    }

    private fun drawDecals(c: Canvas) {
        for (d in decals) {
            val y0 = (d.y0 - camY).toFloat()
            if (y0 < -100f || y0 > worldH + 100f) continue
            when (d.kind) {
                0 -> {
                    line.color = withAlpha(d.color, 120)
                    line.strokeWidth = d.size
                    c.drawLine(d.x0, y0, d.x1, (d.y1 - camY).toFloat(), line)
                }
                1 -> {
                    // Cartoon splat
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
            val isGround = p.kind == 2 || p.kind == 5 || p.kind == 6
            if (isGround != ground) continue
            val sy = (p.wy - camY).toFloat()
            if (sy < -100f || sy > worldH + 100f) continue
            val a = clamp01(p.life / p.max)
            when (p.kind) {
                0 -> { fill.color = withAlpha(p.color, (a * 110f).toInt()); c.drawCircle(p.x, sy, p.size, fill) }
                1 -> { line.color = withAlpha(p.color, (a * 255f).toInt()); line.strokeWidth = p.size; c.drawLine(p.x, sy, p.x - p.vx * 0.02f, sy - p.vy * 0.02f, line) }
                2 -> { fill.color = withAlpha(p.color, (min(1f, a * 3f) * 200f).toInt()); c.save(); c.rotate(Math.toDegrees(p.rot.toDouble()).toFloat(), p.x, sy); c.drawRect(p.x - p.size / 2f, sy - p.size / 2f, p.x + p.size / 2f, sy + p.size / 2f, fill); c.restore() }
                3 -> { fill.color = withAlpha(p.color, (a * 80f).toInt()); c.drawCircle(p.x, sy, p.size * (1.5f - a), fill) }
                4 -> { line.color = withAlpha(p.color, (a * 160f).toInt()); line.strokeWidth = 3f; c.drawLine(p.x, sy - p.size / 2f, p.x, sy + p.size / 2f, line) }
                5 -> {
                    c.save(); c.rotate(Math.toDegrees(p.rot.toDouble()).toFloat(), p.x, sy)
                    fill.color = p.color; c.drawRect(p.x - p.size, sy - p.size * 0.8f, p.x + p.size, sy + p.size * 0.8f, fill)
                    line.color = lerpColor(p.color, hex(0xFF000000), 0.3f); line.strokeWidth = 2f
                    c.drawLine(p.x - p.size, sy, p.x + p.size, sy, line)
                    c.restore()
                }
                6 -> { fill.color = p.color; c.drawCircle(p.x, sy, p.size, fill); fill.color = hex(0xFF8A8F95); c.drawCircle(p.x, sy, p.size * 0.4f, fill) }
                7 -> { fill.color = withAlpha(p.color, (a * 230f).toInt()); c.drawCircle(p.x, sy, p.size, fill) }
                9 -> {
                    c.save(); c.rotate(Math.toDegrees(p.rot.toDouble()).toFloat(), p.x, sy)
                    fill.color = withAlpha(p.color, (min(1f, a * 2f) * 230f).toInt())
                    c.drawOval(p.x - p.size, sy - p.size * 0.5f, p.x + p.size, sy + p.size * 0.5f, fill)
                    c.restore()
                }
            }
        }
    }

    private fun drawTrees(c: Canvas, top: Double, bottom: Double) {
        val seg0 = floor(top / 700.0).toLong() - 1
        val seg1 = floor(bottom / 700.0).toLong() + 1
        val sway = sin(t * 2.2f) * 6f * windy
        for (seg in seg0..seg1) {
            for (side in 0..1) {
                val r = segRandom(seg, 20 + side)
                val baseX = if (side == 0) 128f else 872f
                // Street lamp
                val ly = (seg * 700.0 + 520.0 - camY).toFloat()
                line.color = hex(0xFF3A3D42); line.strokeWidth = 5f
                val dir = if (side == 0) 1f else -1f
                c.drawLine(baseX, ly, baseX + dir * 56f, ly, line)
                fill.color = hex(0xFF2A2C30)
                c.drawCircle(baseX, ly, 7f, fill)
                fill.color = hex(0xFFE9E4CF)
                c.drawRoundRect(baseX + dir * 50f - 9f, ly - 6f, baseX + dir * 50f + 9f, ly + 6f, 4f, 4f, fill)
                // Trees
                repeat(2) { k ->
                    val ty = (seg * 700.0 + 120.0 + k * 300.0 + r.nextFloat() * 120.0 - camY).toFloat()
                    val rad = 52f + r.nextFloat() * 22f
                    val tx = baseX + dir * (r.nextFloat() * 20f) + sway
                    fill.color = withAlpha(hex(0xFF000000), 50)
                    c.drawCircle(tx + 10f, ty + 14f, rad, fill)
                    fill.color = hex(0xFF2E5A2E)
                    c.drawCircle(tx, ty, rad, fill)
                    fill.color = hex(0xFF3E7438)
                    c.drawCircle(tx - rad * 0.22f, ty - rad * 0.22f, rad * 0.68f, fill)
                    fill.color = hex(0xFF54914A)
                    c.drawCircle(tx - rad * 0.34f, ty - rad * 0.36f, rad * 0.32f, fill)
                }
                // Hydrant or bin
                if (r.nextFloat() < 0.6f) {
                    val hy = (seg * 700.0 + 60.0 + r.nextFloat() * 500.0 - camY).toFloat()
                    fill.color = if (r.nextBoolean()) hex(0xFFC62828) else hex(0xFF37474F)
                    c.drawCircle(baseX - dir * 18f, hy, 9f, fill)
                }
            }
        }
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
                if (s[2] <= 0f) continue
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

    private fun drawFogAndNight(c: Canvas, top: Double, bottom: Double) {
        if (fog > 0.01f) {
            fill.color = withAlpha(lerpColor(hex(0xFF5A6470), hex(0xFFDDE2E5), daylight), (fog * 0.45f * 255f).toInt())
            c.drawRect(-50f, -50f, worldW + 50f, worldH + 50f, fill)
        }
        val grey = profile.grey
        val night = ((1f - daylight) * 0.62f + grey * 0.12f).coerceIn(0f, 0.8f)
        if (night > 0.01f) {
            fill.color = withAlpha(hex(0xFF081028), (night * 255f).toInt())
            c.drawRect(-50f, -50f, worldW + 50f, worldH + 50f, fill)
        }
        val warm = dusk * 0.12f
        if (warm > 0.01f) {
            fill.color = withAlpha(hex(0xFFFF9248), (warm * 255f).toInt())
            c.drawRect(-50f, -50f, worldW + 50f, worldH + 50f, fill)
        }
        val lit = smoothstep(0.65f, 0.15f, daylight) + fog * 0.4f
        if (lit < 0.03f) return
        // Street lamps
        val seg0 = floor(top / 700.0).toLong() - 1
        val seg1 = floor(bottom / 700.0).toLong() + 1
        for (seg in seg0..seg1) for (side in 0..1) {
            val ly = (seg * 700.0 + 520.0 - camY).toFloat()
            val lx = if (side == 0) 178f else 822f
            glow(c, lx, ly, 120f, hex(0xFFFFD58A), lit * 0.25f)
        }
        // Headlights and tail lights
        for (v in vehicles) {
            val sy = (v.wy - camY).toFloat()
            if (sy < -400f || sy > worldH + 400f) continue
            if (v.type == VType.BICYCLE) continue
            lights(c, v, v.x, sy, lit)
        }
        lights(c, taxi, taxi.x, (taxi.wy - camY).toFloat(), lit)
        // The taxi sign glows
        glow(c, taxi.x, (taxi.wy - camY).toFloat() + taxi.l * 0.08f, 46f, hex(0xFFFFE066), lit * 0.6f)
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
        fill.color = withAlpha(hex(0xFFFF3B30), (lit * 110f).toInt())
        c.drawCircle(-v.w * 0.34f, v.l / 2f - 6f, 7f, fill)
        c.drawCircle(v.w * 0.34f, v.l / 2f - 6f, 7f, fill)
        if (wet > 0.3f) {
            // Reflections on the wet road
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
