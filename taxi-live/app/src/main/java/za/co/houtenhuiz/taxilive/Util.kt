package za.co.houtenhuiz.taxilive

import kotlin.math.exp

const val PI_F = 3.1415927f

fun hex(v: Long): Int = v.toInt()

fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

fun clamp01(v: Float): Float = if (v < 0f) 0f else if (v > 1f) 1f else v

fun smoothstep(e0: Float, e1: Float, x: Float): Float {
    val t = clamp01((x - e0) / (e1 - e0))
    return t * t * (3f - 2f * t)
}

/** Frame-rate independent easing toward a target. */
fun approach(cur: Float, target: Float, rate: Float, dt: Float): Float =
    cur + (target - cur) * (1f - exp(-rate * dt))

fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

fun lerpColor(a: Int, b: Int, t: Float): Int {
    val k = clamp01(t)
    val aa = (a ushr 24) and 0xFF
    val ar = (a shr 16) and 0xFF
    val ag = (a shr 8) and 0xFF
    val ab = a and 0xFF
    val ba = (b ushr 24) and 0xFF
    val br = (b shr 16) and 0xFF
    val bg = (b shr 8) and 0xFF
    val bb = b and 0xFF
    val na = (aa + (ba - aa) * k).toInt()
    val nr = (ar + (br - ar) * k).toInt()
    val ng = (ag + (bg - ag) * k).toInt()
    val nb = (ab + (bb - ab) * k).toInt()
    return (na shl 24) or (nr shl 16) or (ng shl 8) or nb
}
