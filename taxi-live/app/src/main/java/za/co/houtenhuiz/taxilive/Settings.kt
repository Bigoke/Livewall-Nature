package za.co.houtenhuiz.taxilive

import android.content.SharedPreferences

object Prefs {
    const val FILE = "taxilive_prefs"

    const val TAXI_SPEED = "taxi_speed"
    const val CAB = "cab_type"
    const val PEDESTRIANS = "pedestrians"
    const val TRAFFIC = "traffic"
    const val CARS_ONLY = "cars_only"
    const val MINIBUSES = "minibuses"
    const val TRUCKS = "trucks"
    const val MOTORBIKES = "motorbikes"
    const val BICYCLES = "bicycles"
    const val GORE = "gore"
    const val BUBBLES = "bubbles"
    const val SHAKE = "shake"
    const val WEATHER_MODE = "weather_mode"
    const val TIME_MODE = "time_mode"
    const val PARALLAX = "parallax"
    const val TILT = "camera_tilt"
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
        TAXI_SPEED, CAB, PEDESTRIANS, TRAFFIC, MINIBUSES, TRUCKS, MOTORBIKES, BICYCLES, GORE, BUBBLES, SHAKE,
        WEATHER_MODE, TIME_MODE, PARALLAX, TILT, FPS, BATTERY_SAVER, HAPTICS, THUNDER,
        CLOCK_STYLE, CALENDAR_STYLE, CLOCK_THEME, CLOCK_POSITION, CLOCK_24H, CLOCK_ON_LOCK, UI_THEME
    )
}

data class SceneSettings(
    val taxiSpeed: String = "crazy",     // cruise, fast, crazy, insane
    val cab: String = "yellow",          // yellow, minibus, tuktuk, rickshaw, london
    val pedestrians: Boolean = true,
    val traffic: String = "normal",      // light, normal, heavy, gridlock
    val minibuses: Boolean = true,
    val trucks: Boolean = true,
    val motorbikes: Boolean = true,
    val bicycles: Boolean = true,
    val gore: String = "some",           // off, some, more
    val bubbles: Boolean = true,
    val shake: Boolean = true,
    val weatherMode: String = "live",
    val timeMode: String = "real",
    val parallax: Boolean = true,
    val tilt: Int = 60,                  // 35 = low chase cam, 90 = straight down
    val fps: Int = 60,
    val batterySaver: Boolean = true,
    val haptics: Int = 2,
    val thunder: Boolean = false,
    val clockStyle: String = "none",
    val calendarStyle: String = "none",
    val clockTheme: String = "auto",
    val clockPosition: String = "top",
    val clock24h: Boolean = true,
    val clockOnLock: Boolean = false
)

fun SharedPreferences.sceneSettings(): SceneSettings {
    val d = SceneSettings()
    fun str(k: String, def: String) = getString(k, def) ?: def
    return SceneSettings(
        taxiSpeed = str(Prefs.TAXI_SPEED, d.taxiSpeed),
        cab = str(Prefs.CAB, d.cab),
        pedestrians = getBoolean(Prefs.PEDESTRIANS, d.pedestrians),
        traffic = str(Prefs.TRAFFIC, d.traffic),
        minibuses = getBoolean(Prefs.MINIBUSES, d.minibuses),
        trucks = getBoolean(Prefs.TRUCKS, d.trucks),
        motorbikes = getBoolean(Prefs.MOTORBIKES, d.motorbikes),
        bicycles = getBoolean(Prefs.BICYCLES, d.bicycles),
        gore = str(Prefs.GORE, d.gore),
        bubbles = getBoolean(Prefs.BUBBLES, d.bubbles),
        shake = getBoolean(Prefs.SHAKE, d.shake),
        weatherMode = str(Prefs.WEATHER_MODE, d.weatherMode),
        timeMode = str(Prefs.TIME_MODE, d.timeMode),
        parallax = getBoolean(Prefs.PARALLAX, d.parallax),
        tilt = getInt(Prefs.TILT, d.tilt).coerceIn(35, 90),
        fps = str(Prefs.FPS, d.fps.toString()).toIntOrNull() ?: d.fps,
        batterySaver = getBoolean(Prefs.BATTERY_SAVER, d.batterySaver),
        haptics = str(Prefs.HAPTICS, d.haptics.toString()).toIntOrNull() ?: d.haptics,
        thunder = getBoolean(Prefs.THUNDER, d.thunder),
        clockStyle = str(Prefs.CLOCK_STYLE, d.clockStyle),
        calendarStyle = str(Prefs.CALENDAR_STYLE, d.calendarStyle),
        clockTheme = str(Prefs.CLOCK_THEME, d.clockTheme),
        clockPosition = str(Prefs.CLOCK_POSITION, d.clockPosition),
        clock24h = getBoolean(Prefs.CLOCK_24H, d.clock24h),
        clockOnLock = getBoolean(Prefs.CLOCK_ON_LOCK, d.clockOnLock)
    )
}
