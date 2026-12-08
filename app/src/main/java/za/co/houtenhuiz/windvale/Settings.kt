package za.co.houtenhuiz.windvale

import android.content.SharedPreferences

object Prefs {
    const val FILE = "windvale_prefs"

    const val WEATHER_MODE = "weather_mode"
    const val TIME_MODE = "time_mode"
    const val BUCKS = "bucks"
    const val DOES = "does"
    const val RABBITS = "rabbits"
    const val FOXES = "foxes"
    const val SWANS = "swans"
    const val DUCKS = "ducks"
    const val BIRDS = "birds"
    const val HOT_AIR = "hot_air"
    const val CYCLIST = "cyclist"
    const val CROC = "croc"
    const val EAGLE = "eagle"
    const val SCROLL = "scroll"
    const val WINDMILL_SPEED = "windmill_speed"
    const val BALLOON_LABELS = "balloon_labels"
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
        WEATHER_MODE, TIME_MODE, BUCKS, DOES, RABBITS, FOXES, SWANS, DUCKS, BIRDS, HOT_AIR,
        SCROLL, WINDMILL_SPEED, BALLOON_LABELS, CYCLIST, CROC, EAGLE, WIND_SCALE, PARALLAX,
        FPS, BATTERY_SAVER, HAPTICS, THUNDER, CLOCK_STYLE, CALENDAR_STYLE, CLOCK_THEME,
        CLOCK_POSITION, CLOCK_24H, CLOCK_ON_LOCK, UI_THEME
    )
}

data class SceneSettings(
    val weatherMode: String = "live",
    val timeMode: String = "real",
    val bucks: Int = 1,
    val does: Int = 1,
    val rabbits: Int = 3,
    val foxes: Int = 1,
    val swans: Int = 3,
    val ducks: Int = 3,
    val birds: Int = 7,
    val hotAir: Boolean = true,
    val cyclist: Boolean = true,
    val croc: Boolean = true,
    val eagle: Boolean = true,
    val scroll: String = "normal",
    val windmillSpeed: Float = 1f,
    val balloonLabels: Boolean = false,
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
        bucks = getInt(Prefs.BUCKS, d.bucks).coerceIn(0, 3),
        does = getInt(Prefs.DOES, d.does).coerceIn(0, 3),
        rabbits = getInt(Prefs.RABBITS, d.rabbits).coerceIn(0, 6),
        foxes = getInt(Prefs.FOXES, d.foxes).coerceIn(0, 2),
        swans = getInt(Prefs.SWANS, d.swans).coerceIn(0, 5),
        ducks = getInt(Prefs.DUCKS, d.ducks).coerceIn(0, 6),
        birds = getInt(Prefs.BIRDS, d.birds).coerceIn(0, 14),
        hotAir = getBoolean(Prefs.HOT_AIR, d.hotAir),
        cyclist = getBoolean(Prefs.CYCLIST, d.cyclist),
        croc = getBoolean(Prefs.CROC, d.croc),
        eagle = getBoolean(Prefs.EAGLE, d.eagle),
        scroll = getString(Prefs.SCROLL, d.scroll) ?: d.scroll,
        windmillSpeed = getInt(Prefs.WINDMILL_SPEED, 100).coerceIn(0, 400) / 100f,
        balloonLabels = getBoolean(Prefs.BALLOON_LABELS, d.balloonLabels),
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
