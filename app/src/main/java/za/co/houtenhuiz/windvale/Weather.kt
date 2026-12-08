package za.co.houtenhuiz.windvale

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

enum class Condition(val key: String, val label: String) {
    CLEAR("clear", "Clear"),
    CLOUDY("cloudy", "Partly cloudy"),
    OVERCAST("overcast", "Overcast"),
    RAIN("rain", "Rain"),
    STORM("storm", "Thunderstorm"),
    FOG("fog", "Fog"),
    SNOW("snow", "Snow");

    companion object {
        fun fromKey(key: String): Condition = values().firstOrNull { it.key == key } ?: CLEAR

        /** WMO weather interpretation codes, as used by Open-Meteo. */
        fun fromWmo(code: Int, cloud: Int): Condition = when (code) {
            0, 1 -> if (cloud > 60) CLOUDY else CLEAR
            2 -> CLOUDY
            3 -> OVERCAST
            45, 48 -> FOG
            in 51..67, in 80..82 -> RAIN
            in 71..77, 85, 86 -> SNOW
            in 95..99 -> STORM
            else -> CLOUDY
        }
    }
}

/** How each condition looks in the scene. */
class WeatherProfile(
    val grey: Float,
    val clouds: Int,
    val rain: Int,
    val snow: Int,
    val fog: Float,
    val storm: Boolean,
    val minWind: Float,
    val sunVisibility: Float
) {
    companion object {
        fun of(c: Condition): WeatherProfile = when (c) {
            Condition.CLEAR -> WeatherProfile(0f, 2, 0, 0, 0f, false, 0f, 1f)
            Condition.CLOUDY -> WeatherProfile(0.16f, 5, 0, 0, 0f, false, 0.1f, 0.85f)
            Condition.OVERCAST -> WeatherProfile(0.48f, 9, 0, 0, 0.12f, false, 0.15f, 0.3f)
            Condition.RAIN -> WeatherProfile(0.55f, 9, 170, 0, 0.14f, false, 0.3f, 0.12f)
            Condition.STORM -> WeatherProfile(0.72f, 10, 260, 0, 0.16f, true, 0.85f, 0f)
            Condition.FOG -> WeatherProfile(0.42f, 3, 0, 0, 1f, false, 0f, 0.35f)
            Condition.SNOW -> WeatherProfile(0.42f, 8, 0, 150, 0.2f, false, 0.15f, 0.3f)
        }
    }
}

data class WeatherSnapshot(
    val condition: Condition,
    val temperature: Float,
    val windKmh: Float,
    val windDirection: Float,
    val cloudCover: Int,
    val sunriseMin: Int,
    val sunsetMin: Int,
    val utcOffsetSec: Int,
    val fetchedAt: Long,
    val place: String,
    val code: Int
) {
    companion object {
        val DEFAULT = WeatherSnapshot(
            Condition.CLEAR, 24f, 12f, 270f, 10, 315, 1140, 7200, 0L, "", 0
        )
    }
}

data class Place(val name: String, val detail: String, val lat: Double, val lon: Double)

object WeatherRepository {

    private const val DEFAULT_NAME = "Bloemfontein"
    private const val DEFAULT_LAT = -29.1211
    private const val DEFAULT_LON = 26.2140
    private const val AGENT = "Windvale/1.0 (Houtenhuiz Development Studio)"

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)

    fun load(p: SharedPreferences): WeatherSnapshot {
        val time = p.getLong(Prefs.WX_TIME, 0L)
        if (time == 0L) return WeatherSnapshot.DEFAULT
        val code = p.getInt(Prefs.WX_CODE, 0)
        val cloud = p.getInt(Prefs.WX_CLOUD, 0)
        return WeatherSnapshot(
            condition = Condition.fromWmo(code, cloud),
            temperature = p.getFloat(Prefs.WX_TEMP, 20f),
            windKmh = p.getFloat(Prefs.WX_WIND, 10f),
            windDirection = p.getFloat(Prefs.WX_WIND_DIR, 270f),
            cloudCover = cloud,
            sunriseMin = p.getInt(Prefs.WX_RISE, 315),
            sunsetMin = p.getInt(Prefs.WX_SET, 1140),
            utcOffsetSec = p.getInt(Prefs.WX_OFFSET, 7200),
            fetchedAt = time,
            place = p.getString(Prefs.WX_PLACE, "") ?: "",
            code = code
        )
    }

    private fun save(p: SharedPreferences, s: WeatherSnapshot) {
        p.edit()
            .putInt(Prefs.WX_CODE, s.code)
            .putFloat(Prefs.WX_TEMP, s.temperature)
            .putFloat(Prefs.WX_WIND, s.windKmh)
            .putFloat(Prefs.WX_WIND_DIR, s.windDirection)
            .putInt(Prefs.WX_CLOUD, s.cloudCover)
            .putInt(Prefs.WX_RISE, s.sunriseMin)
            .putInt(Prefs.WX_SET, s.sunsetMin)
            .putInt(Prefs.WX_OFFSET, s.utcOffsetSec)
            .putString(Prefs.WX_PLACE, s.place)
            .putLong(Prefs.WX_TIME, s.fetchedAt)
            .apply()
    }

    fun setManualPlace(p: SharedPreferences, place: Place) {
        p.edit()
            .putString(Prefs.LOC_NAME, place.name)
            .putFloat(Prefs.LOC_LAT, place.lat.toFloat())
            .putFloat(Prefs.LOC_LON, place.lon.toFloat())
            .putBoolean(Prefs.USE_DEVICE_LOCATION, false)
            .apply()
    }

    /** Blocking. Call from a background thread. */
    fun refresh(context: Context): WeatherSnapshot? {
        val p = prefs(context)
        val place = resolvePlace(context, p)
        val snap = fetch(place) ?: return null
        save(p, snap)
        return snap
    }

    fun hasLocationPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun resolvePlace(context: Context, p: SharedPreferences): Place {
        if (p.getBoolean(Prefs.USE_DEVICE_LOCATION, true) && hasLocationPermission(context)) {
            val loc = deviceLocation(context)
            if (loc != null) {
                val name = placeName(context, loc.latitude, loc.longitude)
                    ?: p.getString(Prefs.DEVICE_NAME, null) ?: "Your location"
                p.edit()
                    .putFloat(Prefs.DEVICE_LAT, loc.latitude.toFloat())
                    .putFloat(Prefs.DEVICE_LON, loc.longitude.toFloat())
                    .putString(Prefs.DEVICE_NAME, name)
                    .apply()
                return Place(name, "", loc.latitude, loc.longitude)
            }
            val lat = p.getFloat(Prefs.DEVICE_LAT, Float.NaN)
            val lon = p.getFloat(Prefs.DEVICE_LON, Float.NaN)
            if (!lat.isNaN() && !lon.isNaN()) {
                return Place(p.getString(Prefs.DEVICE_NAME, "Your location") ?: "Your location", "", lat.toDouble(), lon.toDouble())
            }
        }
        val lat = p.getFloat(Prefs.LOC_LAT, Float.NaN)
        val lon = p.getFloat(Prefs.LOC_LON, Float.NaN)
        if (!lat.isNaN() && !lon.isNaN()) {
            return Place(p.getString(Prefs.LOC_NAME, "Saved place") ?: "Saved place", "", lat.toDouble(), lon.toDouble())
        }
        return Place(DEFAULT_NAME, "South Africa", DEFAULT_LAT, DEFAULT_LON)
    }

    @SuppressLint("MissingPermission")
    private fun deviceLocation(context: Context): Location? {
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        var best: Location? = null
        for (provider in listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER)) {
            try {
                val l = lm.getLastKnownLocation(provider)
                val current = best
                if (l != null && (current == null || l.time > current.time)) best = l
            } catch (_: Exception) {
            }
        }
        val known = best
        val fresh = known != null && System.currentTimeMillis() - known.time < 3 * 60 * 60 * 1000L
        if (!fresh && Build.VERSION.SDK_INT >= 30) {
            try {
                val provider = when {
                    lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                    lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                    else -> null
                }
                if (provider != null) {
                    val latch = CountDownLatch(1)
                    var result: Location? = null
                    val direct = Executor { it.run() }
                    lm.getCurrentLocation(provider, null, direct) { l ->
                        result = l
                        latch.countDown()
                    }
                    latch.await(10, TimeUnit.SECONDS)
                    val r = result
                    if (r != null) best = r
                }
            } catch (_: Exception) {
            }
        }
        return best
    }

    @Suppress("DEPRECATION")
    private fun placeName(context: Context, lat: Double, lon: Double): String? = try {
        if (!Geocoder.isPresent()) null else {
            val a = Geocoder(context, Locale.getDefault()).getFromLocation(lat, lon, 1)?.firstOrNull()
            a?.locality ?: a?.subAdminArea ?: a?.adminArea
        }
    } catch (_: Exception) {
        null
    }

    private fun fetch(place: Place): WeatherSnapshot? {
        val url = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f" +
                "&current=temperature_2m,weather_code,cloud_cover,wind_speed_10m,wind_direction_10m" +
                "&daily=sunrise,sunset&timezone=auto&forecast_days=1",
            place.lat, place.lon
        )
        val body = httpGet(url) ?: return null
        return try {
            val json = JSONObject(body)
            val cur = json.getJSONObject("current")
            val code = cur.optInt("weather_code", 0)
            val cloud = cur.optInt("cloud_cover", 0)
            val daily = json.optJSONObject("daily")
            val rise = daily?.optJSONArray("sunrise")?.optString(0)?.let { minutesOf(it) } ?: 315
            val set = daily?.optJSONArray("sunset")?.optString(0)?.let { minutesOf(it) } ?: 1140
            WeatherSnapshot(
                condition = Condition.fromWmo(code, cloud),
                temperature = cur.optDouble("temperature_2m", 20.0).toFloat(),
                windKmh = cur.optDouble("wind_speed_10m", 10.0).toFloat(),
                windDirection = cur.optDouble("wind_direction_10m", 270.0).toFloat(),
                cloudCover = cloud,
                sunriseMin = rise,
                sunsetMin = if (set > rise) set else rise + 720,
                utcOffsetSec = json.optInt("utc_offset_seconds", 7200),
                fetchedAt = System.currentTimeMillis(),
                place = place.name,
                code = code
            )
        } catch (_: Exception) {
            null
        }
    }

    /** Blocking. Call from a background thread. */
    fun searchPlaces(query: String): List<Place> {
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=" +
            URLEncoder.encode(query, "UTF-8") + "&count=6&language=en&format=json"
        val body = httpGet(url) ?: return emptyList()
        return try {
            val arr = JSONObject(body).optJSONArray("results") ?: return emptyList()
            val out = ArrayList<Place>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val detail = listOf(o.optString("admin1", ""), o.optString("country", ""))
                    .filter { it.isNotBlank() }
                    .joinToString(", ")
                out += Place(o.optString("name", "?"), detail, o.getDouble("latitude"), o.getDouble("longitude"))
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun minutesOf(iso: String): Int? = try {
        val parts = iso.substringAfter('T').split(":")
        parts[0].toInt() * 60 + parts[1].toInt()
    } catch (_: Exception) {
        null
    }

    private fun httpGet(url: String): String? = try {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000
        conn.setRequestProperty("User-Agent", AGENT)
        try {
            if (conn.responseCode != 200) null
            else conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    } catch (_: Exception) {
        null
    }

    fun compass(deg: Float): String {
        val names = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val i = (((deg % 360f) + 360f) % 360f / 45f + 0.5f).toInt() % 8
        return names[i]
    }
}
