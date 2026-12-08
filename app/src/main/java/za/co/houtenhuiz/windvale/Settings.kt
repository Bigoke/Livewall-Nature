package za.co.houtenhuiz.windvale

import android.content.SharedPreferences

object Prefs {
    const val FILE = "windvale_prefs"

    const val WEATHER_MODE = "weather_mode"
    const val TIME_MODE = "time_mode"
    const val DEER = "deer"
    const val SWANS = "swans"
    const val BIRDS = "birds"
    const val WIND_SCALE = "wind_scale"
    const val PARALLAX = "parallax"
    const val FPS = "fps"
    const val BATTERY_SAVER = "battery_saver"
    const val HAPTICS = "haptics"
    const val THUNDER = "thunder"
    const val CLOCK_STYLE = "clock_style"
    const val CALENDAR_STYLE = "calendar_style"
    const val CLOCK_THEME = "clock_theme"
    const val CLOCK_POSITION = "clock_position"
    const val CLOCK_24H = "clock_24h"
    const val CLOCK_ON_LOCK = "clock_on_lock"
    const val UI_THEME = "ui_theme"

    const val USE_DEVICE_LOCATION = "use_device_location"
    const val LOC_NAME = "loc_name"
    const val LOC_LAT = "loc_lat"
    const val LOC_LON = "loc_lon"
    const val DEVICE_NAME = "device_name"
    const val DEVICE_LAT = "device_lat"
    const val DEVICE_LON = "device_lon"

    const val WX_CODE = "wx_code"
    const val WX_TEMP = "wx_temp"
    const val WX_WIND = "wx_wind"
    const val WX_WIND_DIR = "wx_wdir"
    const val WX_CLOUD = "wx_cloud"
    const val WX_RISE = "wx_rise"
    const val WX_SET = "wx_set"
    const val WX_OFFSET = "wx_off"
    const val WX_TIME = "wx_time"
    const val WX_PLACE = "wx_place"

    val SETTING_KEYS = listOf(
        WEATHER_MODE, TIME_MODE, DEER, SWANS, BIRDS, WIND_SCALE, PARALLAX,
        FPS, BATTERY_SAVER, HAPTICS, THUNDER, CLOCK_STYLE, CALENDAR_STYLE, CLOCK_THEME,
        CLOCK_POSITION, CLOCK_24H, CLOCK_ON_LOCK, UI_THEME
    )
}

data class SceneSettings(
    val weatherMode: String = "live",
    val timeMode: String = "real",
    val deer: Boolean = true,
    val swans: Int = 3,
    val birds: Int = 7,
    val windScale: Float = 1f,
    val parallax: Boolean = true,
    val fps: Int = 60,
    val batterySaver: Boolean = true,
    val haptics: Int = 2,
    val thunder: Boolean = false,
    val clockStyle: String = "pill",
    val calendarStyle: String = "week",
    val clockTheme: String = "auto",
    val clockPosition: String = "top",
    val clock24h: Boolean = true,
    val clockOnLock: Boolean = false
)

fun SharedPreferences.sceneSettings(): SceneSettings {
    val d = SceneSettings()
    return SceneSettings(
        weatherMode = getString(Prefs.WEATHER_MODE, d.weatherMode) ?: d.weatherMode,
        timeMode = getString(Prefs.TIME_MODE, d.timeMode) ?: d.timeMode,
        deer = getBoolean(Prefs.DEER, d.deer),
        swans = getInt(Prefs.SWANS, d.swans).coerceIn(0, 5),
        birds = getInt(Prefs.BIRDS, d.birds).coerceIn(0, 14),
        windScale = getInt(Prefs.WIND_SCALE, 100).coerceIn(0, 200) / 100f,
        parallax = getBoolean(Prefs.PARALLAX, d.parallax),
        fps = (getString(Prefs.FPS, d.fps.toString()) ?: "60").toIntOrNull() ?: d.fps,
        batterySaver = getBoolean(Prefs.BATTERY_SAVER, d.batterySaver),
        haptics = (getString(Prefs.HAPTICS, d.haptics.toString()) ?: "2").toIntOrNull() ?: d.haptics,
        thunder = getBoolean(Prefs.THUNDER, d.thunder),
        clockStyle = getString(Prefs.CLOCK_STYLE, d.clockStyle) ?: d.clockStyle,
        calendarStyle = getString(Prefs.CALENDAR_STYLE, d.calendarStyle) ?: d.calendarStyle,
        clockTheme = getString(Prefs.CLOCK_THEME, d.clockTheme) ?: d.clockTheme,
        clockPosition = getString(Prefs.CLOCK_POSITION, d.clockPosition) ?: d.clockPosition,
        clock24h = getBoolean(Prefs.CLOCK_24H, d.clock24h),
        clockOnLock = getBoolean(Prefs.CLOCK_ON_LOCK, d.clockOnLock)
    )
}
