package za.co.houtenhuiz.windvale

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/** The buck. Wanders the meadow, grazes, looks around, bolts when tapped. */
class Deer {
    enum class State { WALK, IDLE, GRAZE, LOOK, RUN, AWAY }

    var x = 150f
    var dir = 1f
    var state = State.GRAZE
    var timer = 5f
    var speed = 0f
    var phase = 0f
    var stride = 0f
    var bob = 0f
    var headAngle = 1.1f
    var ear = 0f
    val scale = 1.05f
    private val rnd = Random(31)

    val catchable: Boolean get() = state != State.RUN && state != State.AWAY

    fun startle(fromX: Float) {
        if (!catchable) return
        dir = if (fromX <= x) 1f else -1f
        state = State.RUN
        timer = 0f
        ear = 1f
    }

    fun update(dt: Float, left: Float, right: Float) {
        timer -= dt
        val (targetSpeed, targetStride, targetHead) = when (state) {
            State.WALK -> Triple(44f, 0.42f, 0.05f)
            State.RUN -> Triple(440f, 0.95f, 0.32f)
            State.GRAZE -> Triple(0f, 0f, 1.15f)
            State.LOOK -> Triple(0f, 0f, -0.14f)
            State.IDLE, State.AWAY -> Triple(0f, 0f, 0f)
        }
        speed = approach(speed, targetSpeed, if (state == State.RUN) 5f else 2.5f, dt)
        stride = approach(stride, targetStride, 4f, dt)
        headAngle = approach(headAngle, targetHead, if (state == State.RUN) 8f else 2.2f, dt)
        val gaitRate = if (state == State.RUN) 0.031f else 0.085f
        phase += dt * max(speed, 6f * stride) * gaitRate
        bob = if (state == State.RUN) {
            -abs(sin(phase)) * 26f * (speed / 440f)
        } else {
            -abs(sin(phase)) * 3f * (stride / 0.42f)
        }
        x += dir * speed * dt
        ear = approach(ear, 0f, 5f, dt)
        if (state == State.LOOK && rnd.nextFloat() < dt * 0.8f) ear = 1f

        when (state) {
            State.RUN -> if (x < left - 280f || x > right + 280f) {
                state = State.AWAY
                timer = 5f + rnd.nextFloat() * 6f
                speed = 0f
            }
            State.AWAY -> if (timer <= 0f) {
                dir = if (rnd.nextBoolean()) 1f else -1f
                x = if (dir > 0f) left - 240f else right + 240f
                state = State.WALK
                timer = 8f + rnd.nextFloat() * 6f
                headAngle = 0f
            }
            State.WALK -> if (x < left - 280f || x > right + 280f) {
                state = State.AWAY
                timer = 3f + rnd.nextFloat() * 5f
            } else if (timer <= 0f) next(left, right)
            else -> if (timer <= 0f) next(left, right)
        }
    }

    private fun next(left: Float, right: Float) {
        val r = rnd.nextFloat()
        when {
            r < 0.42f -> {
                state = State.WALK
                timer = 4f + rnd.nextFloat() * 7f
                val mid = (left + right) / 2f
                dir = if (rnd.nextFloat() < 0.65f) (if (x < mid) 1f else -1f) else -dir
            }
            r < 0.7f -> {
                state = State.GRAZE
                timer = 3f + rnd.nextFloat() * 5f
            }
            r < 0.9f -> {
                state = State.LOOK
                timer = 2f + rnd.nextFloat() * 3f
            }
            else -> {
                state = State.IDLE
                timer = 1.5f + rnd.nextFloat() * 2f
            }
        }
    }
}

/** A swan gliding on the lake. */
class Swan(seed: Int) {
    private val rnd = Random(seed)
    var x = 0f
    var y = 0f
    var vx = 0f
    var vy = 0f
    var tx = 0f
    var ty = 0f
    var timer = 0f
    var face = if (rnd.nextBoolean()) 1f else -1f
    var phase = rnd.nextFloat() * 6f
    var flee = 0f
    var wakeClock = 0f

    fun place(left: Float, right: Float, top: Float, bottom: Float) {
        x = left + rnd.nextFloat() * (right - left)
        y = top + rnd.nextFloat() * (bottom - top)
        retarget(left, right, top, bottom)
    }

    fun retarget(left: Float, right: Float, top: Float, bottom: Float) {
        tx = left + rnd.nextFloat() * (right - left)
        ty = top + rnd.nextFloat() * (bottom - top)
        timer = 8f + rnd.nextFloat() * 10f
    }

    fun update(dt: Float, left: Float, right: Float, top: Float, bottom: Float) {
        timer -= dt
        flee -= dt
        val dx = tx - x
        val dy = ty - y
        val d = hypot(dx, dy)
        if (timer <= 0f || d < 14f) retarget(left, right, top, bottom)
        val cruise = if (flee > 0f) 95f else 14f
        val inv = if (d > 0.001f) 1f / d else 0f
        val rate = if (flee > 0f) 2.6f else 0.5f
        vx = approach(vx, dx * inv * cruise, rate, dt)
        vy = approach(vy, dy * inv * cruise * 0.55f, rate, dt)
        x += vx * dt
        y = (y + vy * dt).coerceIn(top, bottom)
        if (abs(vx) > 1.5f) face = approach(face, if (vx > 0f) 1f else -1f, 2.2f, dt)
        phase += dt
        wakeClock -= dt
    }

    fun fleeFrom(fx: Float, fy: Float, left: Float, right: Float, top: Float, bottom: Float) {
        val dx = x - fx
        val dy = y - fy
        val d = max(hypot(dx, dy), 1f)
        tx = (x + dx / d * 320f).coerceIn(left, right)
        ty = (y + dy / d * 140f).coerceIn(top, bottom)
        flee = 2.2f
        timer = 5f
    }

    fun push(dirX: Float, dirY: Float, left: Float, right: Float, top: Float, bottom: Float) {
        tx = (x + dirX * 300f).coerceIn(left, right)
        ty = (y + dirY * 120f).coerceIn(top, bottom)
        vx += dirX * 60f
        flee = 1.8f
        timer = 5f
    }
}

/** A single bird in the flock. */
class Bird(seed: Int) {
    private val rnd = Random(seed)
    var x = rnd.nextFloat() * 1000f
    var y = 200f + rnd.nextFloat() * 200f
    var vx = 40f
    var vy = 0f
    val ox = rnd.nextFloat() * 150f - 75f
    val oy = rnd.nextFloat() * 80f - 40f
    var flap = rnd.nextFloat() * 6f
    var amp = 1f
    var scatter = 0f
    var face = 1f
    val phase = rnd.nextFloat() * 6f
    val glideRate = 0.3f + rnd.nextFloat() * 0.4f
    val size = 1.05f + rnd.nextFloat() * 0.35f
}

/** Shared flock target so the birds wander together in every direction. */
class Flock {
    var x = 500f
    var y = 400f
    var tx = 600f
    var ty = 350f
    var timer = 10f
}
