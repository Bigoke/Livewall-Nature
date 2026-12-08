package za.co.houtenhuiz.windvale

import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

enum class Habitat { LAND, WATER, AIR }

enum class Species(val habitat: Habitat, val scale: Float, val label: String) {
    BUCK(Habitat.LAND, 0.84f, "Buck"),
    DOE(Habitat.LAND, 0.76f, "Doe"),
    RABBIT(Habitat.LAND, 1.05f, "Rabbit"),
    FOX(Habitat.LAND, 0.98f, "Fox"),
    SWAN(Habitat.WATER, 1.12f, "Swan"),
    DUCK(Habitat.WATER, 1.2f, "Duck"),
    BIRD(Habitat.AIR, 1.5f, "Bird")
}

/** Low-poly models, built once per animal so each can be posed on its own. */
object Models {
    private const val Z = Model.AXIS_Z

    fun build(s: Species): Model = when (s) {
        Species.BUCK -> deer(true)
        Species.DOE -> deer(false)
        Species.RABBIT -> rabbit()
        Species.FOX -> fox()
        Species.SWAN -> swan()
        Species.DUCK -> duck()
        Species.BIRD -> bird()
    }

    // Part layout for quadrupeds: 0 root, 1 neck/head, then legs (upper, lower) FL, FR, BL, BR, then extras.
    private fun deer(antlers: Boolean): Model {
        val body = if (antlers) hex(0xFFA47E58) else hex(0xFFAE8862)
        val light = hex(0xFFE6D2B0)
        val dark = hex(0xFF2E2219)
        val b = ModelBuilder()
        b.use(0)
            .ellipsoid(0f, 130f, 0f, 70f, 33f, 29f, body)
            .ellipsoid(-50f, 134f, 0f, 34f, 36f, 28f, body)
            .ellipsoid(46f, 128f, 0f, 34f, 38f, 27f, body)
            .ellipsoid(0f, 112f, 0f, 54f, 19f, 23f, light, 8, 5)
            .ellipsoid(-86f, 152f, 0f, 8f, 13f, 6f, light, 6, 4)
        b.part(0, 50f, 140f, 0f)
        b.tube(50f, 136f, 0f, 84f, 212f, 0f, 18f, 11f, body, 7)
            .ellipsoid(100f, 220f, 0f, 25f, 14f, 13f, body)
            .ellipsoid(121f, 212f, 0f, 12f, 9f, 9f, light, 6, 4)
            .ellipsoid(132f, 213f, 0f, 4.5f, 4.5f, 4.5f, dark, 5, 3)
            .ellipsoid(105f, 226f, 11.5f, 3f, 3f, 2.5f, dark, 5, 3)
            .ellipsoid(105f, 226f, -11.5f, 3f, 3f, 2.5f, dark, 5, 3)
            .ellipsoid(86f, 238f, 15f, 5f, 13f, 4f, hex(0xFF8A6A4A), 6, 4)
            .ellipsoid(86f, 238f, -15f, 5f, 13f, 4f, hex(0xFF8A6A4A), 6, 4)
        if (antlers) {
            val a = hex(0xFF5A4030)
            for (side in floatArrayOf(1f, -1f)) {
                b.tube(92f, 233f, 8f * side, 80f, 262f, 18f * side, 3.4f, 2.6f, a, 4)
                    .tube(80f, 262f, 18f * side, 64f, 292f, 26f * side, 2.6f, 2f, a, 4)
                    .tube(82f, 258f, 17f * side, 98f, 288f, 20f * side, 2.2f, 1.2f, a, 4)
                    .tube(71f, 280f, 23f * side, 80f, 308f, 27f * side, 2f, 1.1f, a, 4)
                    .tube(64f, 292f, 26f * side, 50f, 312f, 30f * side, 2f, 1f, a, 4)
            }
        }
        for ((hx, hz) in listOf(48f to 15f, 48f to -15f, -52f to 15f, -52f to -15f)) {
            val up = b.part(0, hx, 118f, hz)
            b.tube(hx, 124f, hz, hx, 68f, hz, 10f, 6f, body, 6)
            b.part(up, hx, 68f, hz)
            b.tube(hx, 68f, hz, hx, 8f, hz, 5f, 3.6f, body, 6)
                .ellipsoid(hx + 1f, 5f, hz, 6f, 5f, 5f, dark, 6, 3)
        }
        return b.build()
    }

    // Parts: 0 root, 1 head, 2 ears, 3 front legs, 4 hind feet
    private fun rabbit(): Model {
        val fur = hex(0xFF9A8C7C)
        val light = hex(0xFFD9CFC2)
        val dark = hex(0xFF2E2620)
        val b = ModelBuilder()
        b.use(0)
            .ellipsoid(0f, 30f, 0f, 26f, 22f, 19f, fur)
            .ellipsoid(-10f, 22f, 12f, 16f, 15f, 8f, fur, 8, 5)
            .ellipsoid(-10f, 22f, -12f, 16f, 15f, 8f, fur, 8, 5)
            .ellipsoid(4f, 18f, 0f, 16f, 10f, 14f, light, 8, 4)
            .ellipsoid(-27f, 37f, 0f, 8f, 8f, 8f, hex(0xFFF4F1EC), 6, 4)
        val head = b.part(0, 18f, 40f, 0f)
        b.ellipsoid(28f, 48f, 0f, 14f, 12f, 11f, fur)
            .ellipsoid(41f, 47f, 0f, 2.6f, 2.4f, 2.6f, hex(0xFFC98A86), 5, 3)
            .ellipsoid(34f, 52f, 8f, 2.3f, 2.4f, 2f, dark, 5, 3)
            .ellipsoid(34f, 52f, -8f, 2.3f, 2.4f, 2f, dark, 5, 3)
        b.part(head, 24f, 58f, 0f)
        b.ellipsoid(19f, 74f, 5f, 4.6f, 16f, 3f, fur, 6, 4)
            .ellipsoid(19f, 74f, -5f, 4.6f, 16f, 3f, fur, 6, 4)
        b.part(0, 14f, 18f, 0f)
        b.tube(14f, 20f, 7f, 18f, 2f, 7f, 3.6f, 3f, fur, 5)
            .tube(14f, 20f, -7f, 18f, 2f, -7f, 3.6f, 3f, fur, 5)
        b.part(0, -12f, 12f, 0f)
        b.ellipsoid(-6f, 4f, 11f, 12f, 4f, 5f, fur, 6, 3)
            .ellipsoid(-6f, 4f, -11f, 12f, 4f, 5f, fur, 6, 3)
        return b.build()
    }

    // Parts: 0 root, 1 head, 2..5 legs FL FR BL BR, 6 tail
    private fun fox(): Model {
        val orange = hex(0xFFC8642A)
        val white = hex(0xFFEFE6DA)
        val dark = hex(0xFF2E2018)
        val b = ModelBuilder()
        b.use(0)
            .ellipsoid(0f, 52f, 0f, 46f, 19f, 16f, orange)
            .ellipsoid(34f, 50f, 0f, 20f, 18f, 15f, white, 8, 5)
        b.part(0, 40f, 60f, 0f)
        b.ellipsoid(56f, 70f, 0f, 16f, 13f, 12f, orange)
            .tube(66f, 66f, 0f, 87f, 63f, 0f, 7.5f, 2f, white, 6)
            .ellipsoid(88f, 63f, 0f, 2.6f, 2.6f, 2.6f, dark, 5, 3)
            .tube(51f, 80f, 7f, 48f, 99f, 9f, 6f, 0.6f, orange, 4)
            .tube(51f, 80f, -7f, 48f, 99f, -9f, 6f, 0.6f, orange, 4)
            .ellipsoid(65f, 74f, 8f, 2.2f, 2.2f, 2f, dark, 5, 3)
            .ellipsoid(65f, 74f, -8f, 2.2f, 2.2f, 2f, dark, 5, 3)
        for ((hx, hz) in listOf(30f to 9f, 30f to -9f, -30f to 9f, -30f to -9f)) {
            b.part(0, hx, 40f, hz)
            b.tube(hx, 44f, hz, hx, 2f, hz, 4.8f, 3f, dark, 5)
        }
        b.part(0, -42f, 56f, 0f, Model.AXIS_Y)
        b.ellipsoid(-74f, 52f, 0f, 34f, 11f, 11f, orange)
            .ellipsoid(-106f, 50f, 0f, 10f, 8f, 8f, white, 6, 4)
        return b.build()
    }

    // Parts: 0 root, 1 neck/head
    private fun swan(): Model {
        val white = hex(0xFFF3F2EC)
        val wing = hex(0xFFE1E3DD)
        val b = ModelBuilder()
        b.use(0)
            .ellipsoid(0f, 12f, 0f, 46f, 16f, 22f, white)
            .ellipsoid(-42f, 20f, 0f, 14f, 9f, 13f, white, 8, 4)
            .ellipsoid(-6f, 22f, 14f, 34f, 11f, 8f, wing, 8, 5)
            .ellipsoid(-6f, 22f, -14f, 34f, 11f, 8f, wing, 8, 5)
        b.part(0, 34f, 18f, 0f)
        b.tube(34f, 20f, 0f, 46f, 46f, 0f, 8f, 7f, white, 6)
            .tube(46f, 46f, 0f, 38f, 74f, 0f, 7f, 6f, white, 6)
            .tube(38f, 74f, 0f, 42f, 92f, 0f, 6f, 5.5f, white, 6)
            .ellipsoid(47f, 95f, 0f, 9.5f, 7.5f, 7.5f, white, 8, 5)
            .tube(54f, 94f, 0f, 70f, 89f, 0f, 3.8f, 1.2f, hex(0xFFE5893A), 5)
            .ellipsoid(53f, 96f, 0f, 3.2f, 3.2f, 3.6f, hex(0xFF1A1A1A), 5, 3)
        return b.build()
    }

    // Parts: 0 root, 1 head
    private fun duck(): Model {
        val b = ModelBuilder()
        b.use(0)
            .ellipsoid(0f, 9f, 0f, 24f, 10f, 13f, hex(0xFF8C6A4C))
            .ellipsoid(14f, 11f, 0f, 10f, 9f, 11f, hex(0xFF6B4A3A), 8, 4)
            .ellipsoid(-22f, 14f, 0f, 8f, 5f, 7f, hex(0xFF2E2A26), 6, 3)
            .ellipsoid(-3f, 14f, 9f, 15f, 6f, 5f, hex(0xFF9C8A74), 6, 4)
            .ellipsoid(-3f, 14f, -9f, 15f, 6f, 5f, hex(0xFF9C8A74), 6, 4)
        b.part(0, 16f, 16f, 0f)
        b.tube(16f, 15f, 0f, 20f, 26f, 0f, 5.5f, 5f, hex(0xFFEDEDE6), 5)
            .ellipsoid(23f, 30f, 0f, 8f, 7f, 7f, hex(0xFF2F6B4A), 8, 4)
            .tube(30f, 29f, 0f, 39f, 27f, 0f, 3f, 2f, hex(0xFFE0B53A), 5)
        return b.build()
    }

    // Parts: 0 root, 1 left wing, 2 right wing
    private fun bird(): Model {
        val dark = hex(0xFF1C1C22)
        val b = ModelBuilder()
        b.use(0)
            .ellipsoid(0f, 0f, 0f, 9f, 4f, 4f, dark, 8, 4)
            .ellipsoid(9f, 2f, 0f, 3.6f, 3.4f, 3.4f, dark, 6, 3)
            .tube(12f, 2f, 0f, 16f, 1.5f, 0f, 1.1f, 0.2f, hex(0xFF3A3A40), 4)
            .ellipsoid(-11f, 0f, 0f, 6f, 1.2f, 3.5f, dark, 6, 3)
        b.part(0, 0f, 1f, 3f, Model.AXIS_X)
        b.ellipsoid(-1f, 1f, 12f, 6f, 1.2f, 10f, hex(0xFF26262D), 6, 3)
        b.part(0, 0f, 1f, -3f, Model.AXIS_X)
        b.ellipsoid(-1f, 1f, -12f, 6f, 1.2f, 10f, hex(0xFF26262D), 6, 3)
        return b.build()
    }
}

/** One creature: behaviour plus pose. Positions are in its layer's coordinates. */
class Animal(val species: Species, seed: Int) {
    enum class State { IDLE, WALK, GRAZE, LOOK, RUN, CHASE, SWIM, FLY }

    val model = Models.build(species)
    private val rnd = Random(seed)
    val bounds = RectF()

    var x = 0.0
    var y = 0f
    var depthK = 0.5f
    var vx = 0f
    var vy = 0f
    var dir = if (rnd.nextBoolean()) 1f else -1f
    var yaw = if (dir > 0f) 0f else PI_F
    var state = State.IDLE
    var timer = 1f + rnd.nextFloat() * 3f
    var speed = 0f
    var phase = rnd.nextFloat() * 6f
    var stride = 0f
    var lift = 0f
    var headAngle = 0f
    var flee = 0f
    var tx = 0.0
    var ty = 0f
    var amp = 1f
    var scatter = 0f
    val ox = rnd.nextFloat() * 160f - 80f
    val oy = rnd.nextFloat() * 90f - 45f
    var visibleOnScreen = false
    /** Animal being chased (fox after a rabbit, buck after a fox). */
    var target: Animal? = null
    var chasedBy: Animal? = null

    val scale: Float get() = species.scale * lerp(0.8f, 1.05f, depthK)

    val catchable: Boolean get() = state != State.RUN && state != State.CHASE && flee <= 0f && scatter <= 0f

    val busy: Boolean get() = state == State.RUN || state == State.CHASE

    fun chase(prey: Animal, seconds: Float) {
        target = prey
        state = State.CHASE
        timer = seconds
        dir = if (prey.x > x) 1f else -1f
    }

    /** Run away from [hunter], keeping ahead of it. */
    fun fleeFrom(hunter: Animal) {
        chasedBy = hunter
        state = State.RUN
        timer = 2.2f
        dir = if (hunter.x <= x) 1f else -1f
    }

    fun random() = rnd.nextFloat()

    fun startle(fromX: Double) {
        when (species.habitat) {
            Habitat.LAND -> {
                dir = if (fromX <= x) 1f else -1f
                state = State.RUN
                timer = 2.5f + rnd.nextFloat() * 1.5f
            }
            Habitat.WATER -> {
                flee = 2.2f
                tx = x + (if (fromX <= x) 1 else -1) * (260.0 + rnd.nextFloat() * 120.0)
            }
            Habitat.AIR -> scatter = 1.6f
        }
    }

    // ------------------------------------------------------------ behaviour

    fun updateLand(dt: Float) {
        timer -= dt
        val (walkSpeed, runSpeed) = when (species) {
            Species.RABBIT -> 70f to 290f
            Species.FOX -> 52f to 330f
            else -> 40f to 380f
        }
        val chaseSpeed = when (species) {
            Species.FOX -> 240f    // always a little slower than a fleeing rabbit (290)
            else -> 300f           // a charging buck is slower than a fleeing fox (330)
        }
        if (state == State.CHASE) {
            val tg = target
            if (tg != null) dir = if (tg.x > x) 1f else -1f
        }
        val targetSpeed = when (state) {
            State.WALK -> walkSpeed
            State.RUN -> runSpeed
            State.CHASE -> chaseSpeed
            else -> 0f
        }
        val turning = abs(yaw - (if (dir > 0f) 0f else PI_F)) > 0.15f
        val fast = busy
        speed = approach(speed, if (turning) targetSpeed * 0.3f else targetSpeed, if (fast) 5f else 2.4f, dt)
        stride = approach(stride, when (state) {
            State.WALK -> 0.42f
            State.RUN, State.CHASE -> 0.95f
            else -> 0f
        }, 4f, dt)
        val headTarget = when (state) {
            State.GRAZE -> -1.2f
            State.LOOK -> 0.15f
            State.RUN -> 0.25f
            State.CHASE -> if (species == Species.FOX) 0.05f else -0.55f   // buck lowers its antlers
            else -> 0f
        }
        headAngle = approach(headAngle, headTarget, if (fast) 8f else 2.2f, dt)
        val gait = when {
            species == Species.RABBIT -> if (fast) 0.05f else 0.09f
            fast -> 0.031f
            else -> 0.085f
        }
        phase += dt * max(speed, 8f * stride) * gait
        // Turn through the viewer so the 3D body shows
        val yawTarget = if (dir > 0f) 0f else PI_F
        val turnRate = if (busy) 7f else 2.6f
        yaw = if (yaw < yawTarget) min(yawTarget, yaw + turnRate * dt) else max(yawTarget, yaw - turnRate * dt)
        x += (dir * speed * dt).toDouble()

        if (state == State.CHASE && timer <= 0f) {
            // Gives up, out of breath
            target = null
            state = State.LOOK
            timer = 2.5f + rnd.nextFloat() * 2f
        } else if (state == State.RUN && timer <= 0f) {
            chasedBy = null
            state = State.WALK
            timer = 3f
        } else if (!busy && timer <= 0f) {
            val r = rnd.nextFloat()
            when {
                r < 0.42f -> {
                    state = State.WALK
                    timer = 3f + rnd.nextFloat() * 6f
                    if (rnd.nextFloat() < 0.4f) dir = -dir
                }
                r < 0.72f -> {
                    state = State.GRAZE
                    timer = 2.5f + rnd.nextFloat() * 4f
                }
                r < 0.9f -> {
                    state = State.LOOK
                    timer = 1.5f + rnd.nextFloat() * 2.5f
                }
                else -> {
                    state = State.IDLE
                    timer = 1f + rnd.nextFloat() * 2f
                }
            }
        }
    }

    fun updateWater(dt: Float, top: Float, bottom: Float) {
        timer -= dt
        flee -= dt
        val dx = (tx - x).toFloat()
        val dy = ty - y
        val d = kotlin.math.hypot(dx, dy)
        if (timer <= 0f || d < 14f) {
            tx = x + (rnd.nextFloat() * 520f - 260f)
            ty = top + rnd.nextFloat() * (bottom - top)
            timer = 7f + rnd.nextFloat() * 9f
        }
        val cruise = if (flee > 0f) 95f else if (species == Species.DUCK) 18f else 13f
        val inv = if (d > 0.001f) 1f / d else 0f
        val rate = if (flee > 0f) 2.6f else 0.5f
        vx = approach(vx, dx * inv * cruise, rate, dt)
        vy = approach(vy, dy * inv * cruise * 0.55f, rate, dt)
        x += (vx * dt).toDouble()
        y = (y + vy * dt).coerceIn(top, bottom)
        if (kotlin.math.hypot(vx, vy) > 2f) {
            val target = atan2(vy * 1.4f, vx)
            yaw = approachAngle(yaw, target, if (flee > 0f) 5f else 1.6f, dt)
        }
        phase += dt
        headAngle = if (sin(phase * 0.21f + ox) > 0.93f) approach(headAngle, -0.9f, 3f, dt) else approach(headAngle, 0f, 3f, dt)
    }

    private fun approachAngle(a: Float, b: Float, rate: Float, dt: Float): Float {
        var d = b - a
        while (d > PI_F) d -= 2f * PI_F
        while (d < -PI_F) d += 2f * PI_F
        return a + d * (1f - kotlin.math.exp(-rate * dt))
    }

    // ------------------------------------------------------------ pose

    fun pose(t: Float) {
        val p = model.parts
        when (species) {
            Species.BUCK, Species.DOE -> {
                p[1].angle = headAngle
                val run = busy
                val offs = if (run) floatArrayOf(PI_F, PI_F + 0.3f, 0f, 0.3f) else floatArrayOf(0.2f, PI_F + 0.2f, PI_F, 0f)
                for (i in 0 until 4) {
                    val ph = phase + offs[i]
                    val a1 = stride * sin(ph)
                    val l = stride * max(0f, cos(ph)) * 1.1f
                    p[2 + i * 2].angle = a1
                    p[3 + i * 2].angle = if (i < 2) -l * 1.2f else -0.1f - l * 0.8f
                }
            }
            Species.RABBIT -> {
                val h = if (stride > 0.05f) (phase / (2f * PI_F)) % 1f else 0f
                val air = sin(PI_F * h)
                p[1].angle = if (state == State.GRAZE) -0.25f + sin(t * 9f) * 0.06f else headAngle * 0.3f
                p[2].angle = if (busy) -0.5f else -0.1f + sin(t * 0.7f + ox) * 0.08f
                p[3].angle = air * 0.8f * stride / 0.42f
                p[4].angle = -air * 0.9f * stride / 0.42f
                lift = air * (if (busy) 34f else 18f) * (stride / 0.42f).coerceAtMost(1.6f)
            }
            Species.FOX -> {
                p[1].angle = headAngle * 0.6f
                val offs = floatArrayOf(0f, PI_F, PI_F, 0f)
                for (i in 0 until 4) p[2 + i].angle = stride * 0.9f * sin(phase + offs[i])
                p[6].angle = sin(t * 2.2f + ox) * 0.28f
            }
            Species.SWAN -> p[1].angle = headAngle + sin(phase * 1.3f) * 0.04f
            Species.DUCK -> p[1].angle = headAngle * 1.2f
            Species.BIRD -> {
                val w = sin(phase) * 0.95f * amp
                p[1].angle = w
                p[2].angle = -w
            }
        }
    }

    val bodyLift: Float
        get() = when (species) {
            Species.RABBIT -> lift
            Species.BUCK, Species.DOE -> if (busy) abs(sin(phase)) * 26f * (speed / 380f) else abs(sin(phase)) * 3f * stride
            Species.FOX -> abs(sin(phase * 2f)) * 4f * stride
            else -> 0f
        }
}
