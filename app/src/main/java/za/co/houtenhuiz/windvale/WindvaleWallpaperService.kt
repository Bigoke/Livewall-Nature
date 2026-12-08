package za.co.houtenhuiz.windvale

import android.app.KeyguardManager
import android.app.WallpaperManager
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.Choreographer
import android.view.MotionEvent
import android.view.SurfaceHolder
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Windvale live wallpaper.
 * Designed and developed by Houtenhuiz Development Studio, Bloemfontein.
 */
class WindvaleWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = WindvaleEngine()

    inner class WindvaleEngine : Engine(),
        SharedPreferences.OnSharedPreferenceChangeListener,
        Choreographer.FrameCallback {

        private val scene = Scene()
        private lateinit var prefs: SharedPreferences
        private lateinit var haptics: Haptics
        private lateinit var icons: ShortcutIcons
        private val main = Handler(Looper.getMainLooper())
        private val io: ExecutorService = Executors.newSingleThreadExecutor()
        private var settings = SceneSettings()
        private var visible = false
        private var scheduled = false
        private var lastDrawNs = 0L
        private var lastTapMs = 0L
        private var lastWeatherCheck = 0L
        private var fetching = false
        private var lastLockCheck = 0L

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)
            setOffsetNotificationsEnabled(true)
            prefs = getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)
            haptics = Haptics(this@WindvaleWallpaperService)
            scene.onHaptic = { kind -> if (!isPreview || visible) haptics.play(kind) }
            icons = ShortcutIcons(this@WindvaleWallpaperService)
            scene.iconFor = { icons.icon(it) }
            scene.onLaunch = { ShortcutLauncher.launch(this@WindvaleWallpaperService, it) }
            scene.onBalloonMoved = { slot, fx, fy -> ShortcutStore.move(prefs, slot, fx, fy) }
            scene.setShortcuts(ShortcutStore.load(prefs))
            applySettings()
            scene.setWeather(WeatherRepository.load(prefs))
            prefs.registerOnSharedPreferenceChangeListener(this)
        }

        override fun onDestroy() {
            stopLoop()
            prefs.unregisterOnSharedPreferenceChangeListener(this)
            io.shutdownNow()
            super.onDestroy()
        }

        override fun onVisibilityChanged(isVisible: Boolean) {
            visible = isVisible
            if (isVisible) {
                lastDrawNs = 0L
                lastLockCheck = 0L
                startLoop()
                maybeRefreshWeather()
            } else {
                stopLoop()
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            scene.resize(width, height)
            drawFrame()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            stopLoop()
            super.onSurfaceDestroyed(holder)
        }

        override fun onOffsetsChanged(
            xOffset: Float, yOffset: Float, xOffsetStep: Float, yOffsetStep: Float,
            xPixelOffset: Int, yPixelOffset: Int
        ) {
            scene.setOffset(xOffset)
        }

        override fun onTouchEvent(event: MotionEvent) {
            if (scene.handleTouch(event)) lastTapMs = SystemClock.uptimeMillis()
            super.onTouchEvent(event)
        }

        override fun onCommand(
            action: String?, x: Int, y: Int, z: Int, extras: Bundle?, resultRequested: Boolean
        ): Bundle? {
            if (action == WallpaperManager.COMMAND_TAP && SystemClock.uptimeMillis() - lastTapMs > 400L) {
                lastTapMs = SystemClock.uptimeMillis()
                scene.tapAtPixel(x.toFloat(), y.toFloat())
            }
            return super.onCommand(action, x, y, z, extras, resultRequested)
        }

        override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
            if (key == null || key.startsWith("wx_")) scene.setWeather(WeatherRepository.load(prefs))
            if (key == null || key == ShortcutStore.KEY) {
                icons.clear()
                scene.setShortcuts(ShortcutStore.load(prefs))
            }
            if (key == null || !key.startsWith("wx_")) applySettings()
        }

        private fun applySettings() {
            settings = prefs.sceneSettings()
            haptics.level = settings.haptics
            scene.applySettings(settings)
        }

        // ------------------------------------------------------------ loop

        private fun startLoop() {
            if (!scheduled) {
                scheduled = true
                Choreographer.getInstance().postFrameCallback(this)
            }
        }

        private fun stopLoop() {
            scheduled = false
            Choreographer.getInstance().removeFrameCallback(this)
        }

        private fun frameIntervalNs(): Long {
            val power = getSystemService(PowerManager::class.java)
            val saver = settings.batterySaver && power?.isPowerSaveMode == true
            val fps = if (saver) 20 else settings.fps.coerceIn(20, 120)
            return 1_000_000_000L / fps
        }

        override fun doFrame(frameTimeNanos: Long) {
            if (!visible || !scheduled) {
                scheduled = false
                return
            }
            Choreographer.getInstance().postFrameCallback(this)
            val interval = frameIntervalNs()
            if (lastDrawNs != 0L && frameTimeNanos - lastDrawNs < interval - 2_000_000L) return
            val dt = if (lastDrawNs == 0L) 0.016f else (frameTimeNanos - lastDrawNs) / 1_000_000_000f
            lastDrawNs = frameTimeNanos
            if (SystemClock.uptimeMillis() - lastLockCheck > 500L) {
                lastLockCheck = SystemClock.uptimeMillis()
                scene.lockScreen = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
            }
            scene.update(dt)
            drawFrame()
            if (SystemClock.uptimeMillis() - lastWeatherCheck > 5 * 60_000L) maybeRefreshWeather()
        }

        private fun drawFrame() {
            val holder = surfaceHolder ?: return
            var canvas: Canvas? = null
            try {
                canvas = holder.lockHardwareCanvas()
                if (canvas != null) scene.draw(canvas)
            } catch (_: Exception) {
            } finally {
                if (canvas != null) {
                    try {
                        holder.unlockCanvasAndPost(canvas)
                    } catch (_: Exception) {
                    }
                }
            }
        }

        // ------------------------------------------------------------ weather

        private fun maybeRefreshWeather() {
            lastWeatherCheck = SystemClock.uptimeMillis()
            if (fetching) return
            val age = System.currentTimeMillis() - prefs.getLong(Prefs.WX_TIME, 0L)
            if (age < 30 * 60_000L) return
            fetching = true
            val app = applicationContext
            try {
                io.execute {
                    val snap = WeatherRepository.refresh(app)
                    main.post {
                        fetching = false
                        if (snap != null) scene.setWeather(snap)
                    }
                }
            } catch (_: Exception) {
                fetching = false
            }
        }
    }
}
