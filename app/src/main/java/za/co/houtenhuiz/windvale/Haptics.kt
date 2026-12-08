package za.co.houtenhuiz.windvale

import android.annotation.TargetApi
import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Rich, layered haptics. Uses composed primitives on Android 12+ (crisp on the
 * OnePlus X-axis motor), predefined effects on Android 10–11 and simple pulses below.
 */
class Haptics(context: Context) {

    enum class Kind { TICK, TAP, FLUTTER, GALLOP, SPLASH, WAKE, SPIN, RUSTLE, THUNDER, POOF, POP, HOP }

    /** 0 = off, 1 = subtle, 2 = rich */
    var level: Int = 2

    private val vibrator: Vibrator? = findVibrator(context)
    private var lastMs = 0L

    private val primitivesSupported: Boolean by lazy {
        Build.VERSION.SDK_INT >= 31 && checkPrimitives()
    }

    @Suppress("DEPRECATION")
    private fun findVibrator(context: Context): Vibrator? = try {
        if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    } catch (_: Exception) {
        null
    }

    @TargetApi(31)
    private fun checkPrimitives(): Boolean = try {
        vibrator?.areAllPrimitivesSupported(
            VibrationEffect.Composition.PRIMITIVE_CLICK,
            VibrationEffect.Composition.PRIMITIVE_TICK,
            VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
            VibrationEffect.Composition.PRIMITIVE_THUD,
            VibrationEffect.Composition.PRIMITIVE_SPIN,
            VibrationEffect.Composition.PRIMITIVE_QUICK_RISE,
            VibrationEffect.Composition.PRIMITIVE_QUICK_FALL
        ) == true
    } catch (_: Exception) {
        false
    }

    fun play(kind: Kind) {
        val v = vibrator ?: return
        if (level <= 0) return
        try {
            if (!v.hasVibrator()) return
        } catch (_: Exception) {
            return
        }
        val now = SystemClock.uptimeMillis()
        if (now - lastMs < 60L && kind != Kind.THUNDER) return
        lastMs = now
        val strength = if (level >= 2) 1f else 0.55f
        val effect = try {
            if (primitivesSupported) composed(kind, strength) else fallback(kind, strength)
        } catch (_: Exception) {
            fallback(kind, strength)
        }
        vibrate(v, effect)
    }

    @Suppress("DEPRECATION")
    private fun vibrate(v: Vibrator, effect: VibrationEffect) {
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
            } else {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                v.vibrate(effect, attrs)
            }
        } catch (_: Exception) {
        }
    }

    @TargetApi(31)
    private fun composed(kind: Kind, s: Float): VibrationEffect {
        val click = VibrationEffect.Composition.PRIMITIVE_CLICK
        val tick = VibrationEffect.Composition.PRIMITIVE_TICK
        val low = VibrationEffect.Composition.PRIMITIVE_LOW_TICK
        val thud = VibrationEffect.Composition.PRIMITIVE_THUD
        val spin = VibrationEffect.Composition.PRIMITIVE_SPIN
        val rise = VibrationEffect.Composition.PRIMITIVE_QUICK_RISE
        val fall = VibrationEffect.Composition.PRIMITIVE_QUICK_FALL
        fun k(x: Float) = (x * s).coerceIn(0.05f, 1f)
        val c = VibrationEffect.startComposition()
        when (kind) {
            Kind.TICK -> c.addPrimitive(tick, k(0.7f))
            Kind.TAP -> c.addPrimitive(click, k(0.85f))
            Kind.FLUTTER -> {
                c.addPrimitive(tick, k(1f))
                for (i in 0 until 5) c.addPrimitive(tick, k(0.8f - i * 0.12f), 34)
            }
            Kind.GALLOP -> {
                // Three hoof beats fading into the distance.
                c.addPrimitive(thud, k(1f))
                c.addPrimitive(low, k(0.8f), 60)
                c.addPrimitive(thud, k(0.8f), 120)
                c.addPrimitive(low, k(0.6f), 60)
                c.addPrimitive(thud, k(0.55f), 120)
                c.addPrimitive(low, k(0.35f), 60)
            }
            Kind.SPLASH -> {
                c.addPrimitive(click, k(0.55f))
                c.addPrimitive(fall, k(0.8f), 15)
                c.addPrimitive(low, k(0.45f), 90)
                c.addPrimitive(low, k(0.3f), 80)
            }
            Kind.WAKE -> {
                c.addPrimitive(rise, k(0.7f))
                c.addPrimitive(fall, k(0.9f), 25)
                c.addPrimitive(low, k(0.4f), 70)
            }
            Kind.SPIN -> {
                c.addPrimitive(spin, k(0.9f))
                c.addPrimitive(tick, k(0.5f), 80)
                c.addPrimitive(tick, k(0.4f), 80)
            }
            Kind.RUSTLE -> {
                for (i in 0 until 6) c.addPrimitive(low, k(0.85f - i * 0.12f), if (i == 0) 0 else 40)
            }
            Kind.POOF -> {
                c.addPrimitive(rise, k(0.5f))
                c.addPrimitive(tick, k(0.7f), 30)
                c.addPrimitive(tick, k(0.4f), 40)
            }
            Kind.POP -> {
                c.addPrimitive(click, k(1f))
                c.addPrimitive(fall, k(0.6f), 20)
            }
            Kind.HOP -> {
                c.addPrimitive(low, k(0.8f))
                c.addPrimitive(low, k(0.6f), 140)
                c.addPrimitive(low, k(0.45f), 140)
            }
            Kind.THUNDER -> {
                c.addPrimitive(thud, k(1f))
                c.addPrimitive(low, k(0.9f), 50)
                for (i in 0 until 5) c.addPrimitive(low, k(0.75f - i * 0.13f), 70)
            }
        }
        return c.compose()
    }

    private fun fallback(kind: Kind, s: Float): VibrationEffect {
        if (Build.VERSION.SDK_INT >= 29) {
            val id = when (kind) {
                Kind.TICK, Kind.FLUTTER, Kind.RUSTLE, Kind.POOF, Kind.HOP -> VibrationEffect.EFFECT_TICK
                Kind.TAP, Kind.SPIN, Kind.POP -> VibrationEffect.EFFECT_CLICK
                Kind.SPLASH, Kind.WAKE -> VibrationEffect.EFFECT_DOUBLE_CLICK
                Kind.GALLOP, Kind.THUNDER -> VibrationEffect.EFFECT_HEAVY_CLICK
            }
            return VibrationEffect.createPredefined(id)
        }
        val amp = (200 * s).toInt().coerceIn(1, 255)
        return when (kind) {
            Kind.GALLOP -> VibrationEffect.createWaveform(
                longArrayOf(0, 30, 90, 25, 90, 20), intArrayOf(0, amp, 0, amp * 3 / 4, 0, amp / 2), -1
            )
            Kind.THUNDER -> VibrationEffect.createOneShot(220, amp)
            else -> VibrationEffect.createOneShot(18, amp)
        }
    }
}
