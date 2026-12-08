package za.co.houtenhuiz.windvale

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.view.WindowInsetsController
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.provider.Settings
import android.text.InputType
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

// Palette, switched between night and day in applyPalette()
private var BG = hex(0xFF0E1013)
private var CARD = hex(0xFF181B20)
private var CARD2 = hex(0xFF23272E)
private var TEXT = hex(0xFFF2EFE8)
private var SUB = hex(0xFF9AA0A8)
private var ACCENT = hex(0xFFD2A64B)
private var INK = hex(0xFF1A1407)
private var LINE = hex(0x1AFFFFFF)
private var TRACK = hex(0x40FFFFFF)
private var DARK_UI = true

class SettingsActivity : Activity(), SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var prefs: SharedPreferences
    private lateinit var haptics: Haptics
    private val previewScene = Scene()
    private lateinit var preview: SceneView
    private lateinit var applyButton: TextView
    private lateinit var weatherPlace: TextView
    private lateinit var weatherDetail: TextView
    private lateinit var weatherStatus: TextView
    private lateinit var locationSwitch: Switch
    private lateinit var searchField: EditText
    private lateinit var results: LinearLayout
    private val io: ExecutorService = Executors.newSingleThreadExecutor()
    private var busy = false
    private lateinit var shortcutIcons: ShortcutIcons
    private lateinit var shortcutList: LinearLayout
    private lateinit var addBalloon: TextView
    private lateinit var permText: TextView
    private lateinit var permButton: TextView
    private lateinit var permInfo: TextView
    private lateinit var permSteps: LinearLayout
    private var lastError: String? = null

    private val match = ViewGroup.LayoutParams.MATCH_PARENT
    private val wrap = ViewGroup.LayoutParams.WRAP_CONTENT

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences(Prefs.FILE, MODE_PRIVATE)
        haptics = Haptics(this)
        applyPalette()
        previewScene.onHaptic = { haptics.play(it) }
        shortcutIcons = ShortcutIcons(this)
        previewScene.iconFor = { shortcutIcons.icon(it) }
        previewScene.onLaunch = { sc ->
            val intent = ShortcutLauncher.intentFor(this, sc)
            if (intent != null) open(intent)
            intent != null
        }
        previewScene.instantDrag = true
        previewScene.onBalloonMoved = { slot, fx, fy -> ShortcutStore.move(prefs, slot, fx, fy) }
        previewScene.setShortcuts(ShortcutStore.load(prefs))
        applyToPreview()
        previewScene.setWeather(WeatherRepository.load(prefs))
        enableEdgeToEdge()
        setContentView(buildContent())
        updateWeatherCard()
        prefs.registerOnSharedPreferenceChangeListener(this)
        if (System.currentTimeMillis() - prefs.getLong(Prefs.WX_TIME, 0L) > 30 * 60_000L) refreshWeather()
    }

    override fun onResume() {
        super.onResume()
        preview.resume()
        updateApplyButton()
        updatePermission()
    }

    override fun onPause() {
        preview.pause()
        super.onPause()
    }

    override fun onDestroy() {
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        io.shutdownNow()
        super.onDestroy()
    }

    override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
        if (key == Prefs.UI_THEME) {
            recreate()
            return
        }
        if (key == ShortcutStore.KEY) {
            shortcutIcons.clear()
            previewScene.instantDrag = true
        previewScene.onBalloonMoved = { slot, fx, fy -> ShortcutStore.move(prefs, slot, fx, fy) }
        previewScene.setShortcuts(ShortcutStore.load(prefs))
            refreshShortcuts()
            return
        }
        if (key == null || key.startsWith("wx_")) {
            previewScene.setWeather(WeatherRepository.load(prefs))
            updateWeatherCard()
        }
        if (key == null || !key.startsWith("wx_")) {
            applyToPreview()
            if (key == Prefs.WEATHER_MODE) updateWeatherCard()
        }
    }

    private fun applyToPreview() {
        val s = prefs.sceneSettings()
        haptics.level = s.haptics
        previewScene.applySettings(s)
    }

    // ------------------------------------------------------------ theme

    private fun applyPalette() {
        val mode = prefs.getString(Prefs.UI_THEME, "system") ?: "system"
        val systemNight = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        DARK_UI = when (mode) {
            "light" -> false
            "dark" -> true
            else -> systemNight
        }
        if (DARK_UI) {
            BG = hex(0xFF0E1013); CARD = hex(0xFF181B20); CARD2 = hex(0xFF23272E)
            TEXT = hex(0xFFF2EFE8); SUB = hex(0xFF9AA0A8); ACCENT = hex(0xFFD2A64B)
            INK = hex(0xFF1A1407); LINE = hex(0x1AFFFFFF); TRACK = hex(0x40FFFFFF)
        } else {
            BG = hex(0xFFF3F0E9); CARD = hex(0xFFFFFFFF); CARD2 = hex(0xFFECE8DF)
            TEXT = hex(0xFF1C1A16); SUB = hex(0xFF6B6760); ACCENT = hex(0xFFB0832A)
            INK = hex(0xFFFFFFFF); LINE = hex(0x17000000); TRACK = hex(0x33000000)
        }
        window.decorView.setBackgroundColor(BG)
        setLightBars(!DARK_UI)
    }

    @Suppress("DEPRECATION")
    private fun setLightBars(light: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            val flags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (light) flags else 0, flags)
        } else {
            var v = window.decorView.systemUiVisibility
            val f = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            v = if (light) v or f else v and f.inv()
            window.decorView.systemUiVisibility = v
        }
    }

    // ------------------------------------------------------------ layout

    @Suppress("DEPRECATION")
    private fun enableEdgeToEdge() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        setLightBars(!DARK_UI)
    }

    @Suppress("DEPRECATION")
    private fun barInsets(insets: WindowInsets): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= 30) {
            val i = insets.getInsets(WindowInsets.Type.systemBars())
            Pair(i.top, i.bottom)
        } else {
            Pair(insets.systemWindowInsetTop, insets.systemWindowInsetBottom)
        }

    private fun buildContent(): View {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(BG)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(col, FrameLayout.LayoutParams(match, wrap))
        col.setPadding(dp(20f), dp(36f), dp(20f), dp(32f))
        scroll.setOnApplyWindowInsetsListener { _, insets ->
            val (top, bottom) = barInsets(insets)
            col.setPadding(dp(20f), top + dp(14f), dp(20f), bottom + dp(32f))
            insets
        }

        col.addView(header())
        col.addView(previewBlock(), lp(match, wrap, dp(22f)))
        col.addView(sectionTitle("Weather & location"))
        col.addView(weatherCard(), lp(match, wrap))
        col.addView(sectionTitle("Clock & calendar"))
        col.addView(clockCard(), lp(match, wrap))
        col.addView(sectionTitle("App balloons"))
        col.addView(shortcutsCard(), lp(match, wrap))
        col.addView(sectionTitle("Scene"))
        col.addView(sceneCard(), lp(match, wrap))
        col.addView(sectionTitle("Wildlife"))
        col.addView(wildlifeCard(), lp(match, wrap))
        col.addView(sectionTitle("Motion & performance"))
        col.addView(motionCard(), lp(match, wrap))
        col.addView(sectionTitle("Haptics"))
        col.addView(hapticsCard(), lp(match, wrap))
        col.addView(sectionTitle("Appearance"))
        col.addView(appearanceCard(), lp(match, wrap))
        col.addView(sectionTitle("About"))
        col.addView(aboutCard(), lp(match, wrap))
        col.addView(footer(), lp(match, wrap, dp(28f)))
        return scroll
    }

    private fun header(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(label("Windvale", 32f, TEXT, true).apply { letterSpacing = -0.01f })
        texts.addView(label("Live landscape wallpaper", 14f, SUB))
        texts.addView(label("by Houtenhuiz Development Studio", 12f, ACCENT, true).apply { letterSpacing = 0.04f }, lp(wrap, wrap, dp(4f)))
        row.addView(texts, LinearLayout.LayoutParams(0, wrap, 1f))
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.studio_logo)
            contentDescription = getString(R.string.studio_name)
        }
        row.addView(logo, LinearLayout.LayoutParams(dp(52f), dp(52f)))
        return row
    }

    private fun previewBlock(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val dm = resources.displayMetrics
        val ratio = max(1.6f, dm.heightPixels.toFloat() / dm.widthPixels.toFloat())
        val w = (dm.widthPixels * 0.58f).toInt()
        val h = (w * ratio).toInt()

        val bezel = FrameLayout(this).apply {
            background = rounded(hex(0xFF050506), 30f, if (DARK_UI) hex(0xFF2C3038) else hex(0xFF050506))
            setPadding(dp(5f), dp(5f), dp(5f), dp(5f))
            elevation = dpf(16f)
        }
        preview = SceneView(this, previewScene).apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dpf(25f))
                }
            }
            clipToOutline = true
            contentDescription = "Interactive wallpaper preview"
        }
        bezel.addView(preview, FrameLayout.LayoutParams(w, h))
        col.addView(bezel, LinearLayout.LayoutParams(wrap, wrap))

        col.addView(
            label("Tap the buck, the birds, the windmill, a tree or the water. Flick across the lake.", 13f, SUB).apply {
                gravity = Gravity.CENTER
            },
            lp(match, wrap, dp(16f))
        )

        applyButton = label("Set as wallpaper", 16f, INK, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(17f), 0, dp(17f))
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                setWallpaper()
            }
        }
        col.addView(applyButton, lp(match, wrap, dp(18f)))
        return col
    }

    private fun updateApplyButton() {
        val active = try {
            WallpaperManager.getInstance(this).wallpaperInfo?.packageName == packageName
        } catch (_: Exception) {
            false
        }
        if (active) {
            applyButton.text = "✓  Windvale is your wallpaper"
            applyButton.setTextColor(TEXT)
            applyButton.background = pressable(rounded(CARD2, 18f, LINE))
        } else {
            applyButton.text = "Set as wallpaper"
            applyButton.setTextColor(INK)
            applyButton.background = pressable(rounded(ACCENT, 18f))
        }
    }

    private fun setWallpaper() {
        val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
            WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
            ComponentName(this, WindvaleWallpaperService::class.java)
        )
        try {
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
            } catch (_: Exception) {
                Toast.makeText(this, "Open Wallpapers in Settings and choose Windvale", Toast.LENGTH_LONG).show()
            }
        }
    }

    // ------------------------------------------------------------ weather card

    private fun weatherCard(): View {
        val card = card()
        weatherPlace = label("", 22f, TEXT, true)
        weatherDetail = label("", 14f, SUB)
        weatherStatus = label("", 12f, SUB)
        card.addView(weatherPlace)
        card.addView(weatherDetail, lp(match, wrap, dp(4f)))
        card.addView(weatherStatus, lp(match, wrap, dp(2f)))
        card.addView(pill("Refresh weather") { refreshWeather() }, lp(wrap, wrap, dp(14f)))
        card.addView(divider())

        val (row, sw) = switchRow(
            "Use my location",
            "Follows the weather where you are",
            prefs.getBoolean(Prefs.USE_DEVICE_LOCATION, true)
        ) { on ->
            prefs.edit().putBoolean(Prefs.USE_DEVICE_LOCATION, on).apply()
            if (on && !WeatherRepository.hasLocationPermission(this)) {
                requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOCATION)
            } else if (on) {
                refreshWeather(force = true)
            }
        }
        locationSwitch = sw
        card.addView(row)

        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        searchField = EditText(this).apply {
            hint = "Or search a town…"
            setHintTextColor(SUB)
            setTextColor(TEXT)
            textSize = 15f
            background = rounded(CARD2, 14f)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    search()
                    true
                } else false
            }
        }
        searchRow.addView(searchField, LinearLayout.LayoutParams(0, wrap, 1f))
        searchRow.addView(pill("Search") { search() }, LinearLayout.LayoutParams(wrap, wrap).apply { leftMargin = dp(10f) })
        card.addView(searchRow, lp(match, wrap, dp(8f)))

        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(results, lp(match, wrap, dp(6f)))
        return card
    }

    private fun updateWeatherCard() {
        if (!::weatherPlace.isInitialized) return
        val s = WeatherRepository.load(prefs)
        val mode = prefs.sceneSettings().weatherMode
        if (s.fetchedAt == 0L) {
            weatherPlace.text = "Waiting for weather"
            weatherDetail.text = "Windvale needs a moment online to read your local conditions."
            weatherStatus.text = lastError ?: ""
        } else {
            weatherPlace.text = "${s.place} · ${s.temperature.roundToInt()}°C"
            weatherDetail.text = "${s.condition.label} · Wind ${s.windKmh.roundToInt()} km/h ${WeatherRepository.compass(s.windDirection)}"
            val stamp = SimpleDateFormat("HH:mm 'on' dd/MM/yyyy", Locale.getDefault()).format(Date(s.fetchedAt))
            val override = if (mode != "live") " · Scene set to ${Condition.fromKey(mode).label}" else ""
            weatherStatus.text = (lastError ?: "Updated $stamp") + override
        }
    }

    private fun refreshWeather(force: Boolean = false) {
        if (busy && !force) return
        busy = true
        lastError = null
        weatherStatus.text = "Updating…"
        val app = applicationContext
        try {
            io.execute {
                val snap = WeatherRepository.refresh(app)
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    busy = false
                    lastError = if (snap == null) "Couldn't reach the weather service. Showing the last known conditions." else null
                    updateWeatherCard()
                }
            }
        } catch (_: Exception) {
            busy = false
        }
    }

    private fun search() {
        val q = searchField.text.toString().trim()
        if (q.length < 2) return
        (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(searchField.windowToken, 0)
        results.removeAllViews()
        results.addView(label("Searching…", 13f, SUB), lp(match, wrap, dp(8f)))
        try {
            io.execute {
                val list = WeatherRepository.searchPlaces(q)
                runOnUiThread { if (!isDestroyed) showResults(list) }
            }
        } catch (_: Exception) {
        }
    }

    private fun showResults(list: List<Place>) {
        results.removeAllViews()
        if (list.isEmpty()) {
            results.addView(label("No places found. Check the spelling or your connection.", 13f, SUB), lp(match, wrap, dp(8f)))
            return
        }
        for (place in list) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
                background = pressable(rounded(CARD2, 12f))
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    WeatherRepository.setManualPlace(prefs, place)
                    locationSwitch.isChecked = false
                    results.removeAllViews()
                    searchField.setText("")
                    refreshWeather(force = true)
                }
            }
            row.addView(label(place.name, 15f, TEXT, true))
            if (place.detail.isNotBlank()) row.addView(label(place.detail, 12f, SUB))
            results.addView(row, lp(match, wrap, dp(6f)))
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LOCATION) {
            if (!WeatherRepository.hasLocationPermission(this)) {
                Toast.makeText(this, "Location is off. Search for a town instead.", Toast.LENGTH_LONG).show()
                locationSwitch.isChecked = false
            } else {
                refreshWeather(force = true)
            }
        }
    }

    // ------------------------------------------------------------ cards

    private fun sceneCard(): View {
        val card = card()
        card.addView(label("Weather in the scene", 15f, TEXT))
        card.addView(chips(
            listOf(
                "live" to "Live", "clear" to "Clear", "cloudy" to "Cloudy", "overcast" to "Overcast",
                "rain" to "Rain", "storm" to "Storm", "fog" to "Fog", "snow" to "Snow"
            ),
            Prefs.WEATHER_MODE, "live"
        ), lp(match, wrap, dp(10f)))
        card.addView(divider())
        card.addView(label("Time of day", 15f, TEXT))
        card.addView(chips(
            listOf("real" to "Real time", "dawn" to "Dawn", "day" to "Day", "dusk" to "Dusk", "night" to "Night"),
            Prefs.TIME_MODE, "real"
        ), lp(match, wrap, dp(10f)))
        return card
    }

    private fun clockCard(): View {
        val card = card()
        card.addView(label("Clock style", 15f, TEXT))
        card.addView(chips(
            listOf("pill" to "Pill", "large" to "Large", "analog" to "Analog", "minimal" to "Minimal", "none" to "None"),
            Prefs.CLOCK_STYLE, "pill"
        ), lp(match, wrap, dp(10f)))
        card.addView(divider())
        card.addView(label("Calendar", 15f, TEXT))
        card.addView(chips(
            listOf("week" to "Week strip", "month" to "Month", "none" to "None"),
            Prefs.CALENDAR_STYLE, "week"
        ), lp(match, wrap, dp(10f)))
        card.addView(divider())
        card.addView(label("Theme", 15f, TEXT))
        card.addView(label("Auto switches between day and night with the scene", 12.5f, SUB), lp(match, wrap, dp(2f)))
        card.addView(chips(
            listOf("auto" to "Auto day/night", "amber" to "Amber", "light" to "Light", "dark" to "Dark", "glass" to "Glass"),
            Prefs.CLOCK_THEME, "auto"
        ), lp(match, wrap, dp(10f)))
        card.addView(divider())
        card.addView(label("Position", 15f, TEXT))
        card.addView(chips(listOf("top" to "Top", "middle" to "Middle"), Prefs.CLOCK_POSITION, "top"), lp(match, wrap, dp(10f)))
        card.addView(divider())
        card.addView(switchRow("24-hour time", null, prefs.getBoolean(Prefs.CLOCK_24H, true)) {
            prefs.edit().putBoolean(Prefs.CLOCK_24H, it).apply()
        }.first)
        card.addView(switchRow("Show on lock screen", "Off keeps the lock screen to your phone's own clock", prefs.getBoolean(Prefs.CLOCK_ON_LOCK, false)) {
            prefs.edit().putBoolean(Prefs.CLOCK_ON_LOCK, it).apply()
        }.first)
        card.addView(label("Tip: remove your launcher's own clock widget so the two don't overlap.", 12.5f, SUB), lp(match, wrap, dp(8f)))
        return card
    }

    // ------------------------------------------------------------ balloons

    private fun dialogTheme() = if (DARK_UI) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert

    private fun shortcutsCard(): View {
        val card = card()
        card.addView(label("Float up to four apps in the sky: WhatsApp, your phone, anything. Tap a balloon to open it.", 12.5f, SUB))
        card.addView(label("Move a balloon: drag it in the preview above. On your home screen, hold it for a moment, then drag.", 12.5f, SUB), lp(match, wrap, dp(6f)))
        val perm = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(CARD2, 14f)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
        }
        permText = label("", 13.5f, TEXT)
        perm.addView(permText)
        permSteps = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val steps = listOf(
            "Tap \u201CDisplay over other apps\u201D below and try to switch Windvale on. Android will say it is a restricted setting. Tap OK.",
            "Tap \u201CApp info\u201D below, then the \u22EE menu at the top right, then \u201CAllow restricted settings\u201D, and confirm with your PIN or fingerprint.",
            "Tap \u201CDisplay over other apps\u201D again and switch Windvale on."
        )
        for ((n, st) in steps.withIndex()) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(label("${n + 1}", 13f, ACCENT, true), LinearLayout.LayoutParams(dp(20f), wrap))
            row.addView(label(st, 13f, SUB), LinearLayout.LayoutParams(0, wrap, 1f))
            permSteps.addView(row, lp(match, wrap, dp(8f)))
        }
        perm.addView(permSteps, lp(match, wrap, dp(4f)))
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        permButton = pill("Display over other apps") {
            open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        buttons.addView(permButton)
        permInfo = pill("App info") {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        buttons.addView(permInfo, LinearLayout.LayoutParams(wrap, wrap).apply { leftMargin = dp(8f) })
        perm.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(buttons)
        }, lp(match, wrap, dp(12f)))
        card.addView(perm, lp(match, wrap, dp(12f)))
        shortcutList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(shortcutList, lp(match, wrap, dp(6f)))
        addBalloon = pill("+  Add balloon") { editShortcut(-1) }
        card.addView(addBalloon, lp(wrap, wrap, dp(12f)))
        card.addView(divider())
        card.addView(switchRow("Show labels", "Name under each balloon", prefs.getBoolean(Prefs.BALLOON_LABELS, false)) {
            prefs.edit().putBoolean(Prefs.BALLOON_LABELS, it).apply()
        }.first)
        updatePermission()
        refreshShortcuts()
        return card
    }

    private fun updatePermission() {
        if (!::permText.isInitialized) return
        val ok = ShortcutLauncher.canLaunch(this)
        permText.text = if (ok) "\u2713  Balloons can open apps from your wallpaper."
        else "Android only lets a wallpaper open apps when \u201CDisplay over other apps\u201D is on for Windvale. Because Windvale isn\u2019t from the Play Store, Android locks that switch until you allow it:"
        val vis = if (ok) View.GONE else View.VISIBLE
        permButton.visibility = vis
        permInfo.visibility = vis
        permSteps.visibility = vis
    }

    private fun describe(s: Shortcut): String {
        val type = Shortcut.TYPES.firstOrNull { it.first == s.type }?.second ?: "Party"
        val what = when (s.action) {
            "dial" -> if (s.number.isBlank()) "Phone" else "Call ${s.number}"
            "whatsapp" -> if (s.number.isBlank()) "WhatsApp" else "WhatsApp ${s.number}"
            else -> s.label.ifBlank { s.pkg }
        }
        return "$type balloon \u00B7 ${s.color.replaceFirstChar { it.uppercase() }} \u00B7 $what"
    }

    private fun refreshShortcuts() {
        if (!::shortcutList.isInitialized) return
        shortcutList.removeAllViews()
        val list = ShortcutStore.load(prefs)
        if (list.isEmpty()) {
            shortcutList.addView(label("No balloons yet.", 13f, SUB), lp(match, wrap, dp(8f)))
        }
        for ((i, sc) in list.withIndex()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
                background = pressable(rounded(CARD2, 14f))
                setOnClickListener { editShortcut(i) }
            }
            val dot = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Shortcut.colorOf(sc.color))
                }
            }
            row.addView(dot, LinearLayout.LayoutParams(dp(26f), dp(26f)))
            val icon = shortcutIcons.icon(sc)
            if (icon != null) {
                row.addView(ImageView(this).apply { setImageBitmap(icon) }, LinearLayout.LayoutParams(dp(30f), dp(30f)).apply { leftMargin = dp(8f) })
            }
            row.addView(label(describe(sc), 13.5f, TEXT), LinearLayout.LayoutParams(0, wrap, 1f).apply { leftMargin = dp(10f) })
            row.addView(label("Remove", 13f, ACCENT, true).apply {
                setPadding(dp(8f), dp(6f), dp(4f), dp(6f))
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    val l = ShortcutStore.load(prefs).toMutableList()
                    if (i < l.size) l.removeAt(i)
                    ShortcutStore.save(prefs, l)
                }
            })
            shortcutList.addView(row, lp(match, wrap, dp(8f)))
        }
        addBalloon.visibility = if (list.size >= ShortcutStore.MAX) View.GONE else View.VISIBLE
    }

    private fun editShortcut(index: Int) {
        val existing = ShortcutStore.load(prefs)
        var sc = if (index in existing.indices) existing[index] else Shortcut(color = Shortcut.COLORS[existing.size % Shortcut.COLORS.size].first)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22f), dp(8f), dp(22f), dp(8f))
        }
        fun heading(t: String) = label(t, 14f, TEXT, true).also { box.addView(it, lp(match, wrap, dp(14f))) }
        heading("Balloon")
        box.addView(choiceRow(Shortcut.TYPES, sc.type) { sc = sc.copy(type = it) }, lp(match, wrap, dp(8f)))
        heading("Colour")
        box.addView(choiceRow(Shortcut.COLORS.map { it.first to it.first }, sc.color, Shortcut.COLORS.toMap()) { sc = sc.copy(color = it) }, lp(match, wrap, dp(8f)))
        heading("Opens")
        lateinit var appButton: TextView
        lateinit var numberField: EditText
        fun syncFields() {
            appButton.visibility = if (sc.action == "app") View.VISIBLE else View.GONE
            numberField.visibility = if (sc.action == "app") View.GONE else View.VISIBLE
            numberField.hint = if (sc.action == "dial") "Number to dial (optional)" else "WhatsApp number, e.g. 072 000 0000 (optional)"
        }
        box.addView(choiceRow(listOf("app" to "An app", "dial" to "Phone", "whatsapp" to "WhatsApp chat"), sc.action) {
            sc = sc.copy(action = it)
            syncFields()
        }, lp(match, wrap, dp(8f)))
        appButton = pill(if (sc.pkg.isBlank()) "Choose app\u2026" else sc.label.ifBlank { sc.pkg }) {
            pickApp { pkg, name ->
                sc = sc.copy(pkg = pkg, label = name)
                appButton.text = name
            }
        }
        box.addView(appButton, lp(wrap, wrap, dp(10f)))
        numberField = EditText(this).apply {
            setText(sc.number)
            inputType = InputType.TYPE_CLASS_PHONE
            setTextColor(TEXT)
            setHintTextColor(SUB)
            background = rounded(CARD2, 12f)
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
        }
        box.addView(numberField, lp(match, wrap, dp(10f)))
        heading("Size")
        box.addView(choiceRow(listOf("s" to "Small", "m" to "Medium", "l" to "Large"), sc.size) { sc = sc.copy(size = it) }, lp(match, wrap, dp(8f)))
        heading("Movement")
        box.addView(choiceRow(listOf("float" to "Drift around", "still" to "Stay in place"), sc.motion) { sc = sc.copy(motion = it) }, lp(match, wrap, dp(8f)))
        if (sc.px >= 0f) {
            val keepX = sc.px
            val keepY = sc.py
            heading("Position")
            box.addView(choiceRow(listOf("keep" to "Where I put it", "auto" to "Automatic"), "keep") {
                sc = if (it == "auto") sc.copy(px = -1f, py = -1f) else sc.copy(px = keepX, py = keepY)
            }, lp(match, wrap, dp(8f)))
        }
        syncFields()

        val scroll = ScrollView(this).apply { addView(box) }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle(if (index in existing.indices) "Edit balloon" else "New balloon")
            .setView(scroll)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                sc = sc.copy(number = numberField.text.toString().trim())
                if (sc.action == "app" && sc.pkg.isBlank()) {
                    Toast.makeText(this, "Choose an app for this balloon", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (sc.action != "app") sc = sc.copy(label = if (sc.action == "dial") "Phone" else "WhatsApp")
                val l = ShortcutStore.load(prefs).toMutableList()
                if (index in l.indices) l[index] = sc else l += sc
                ShortcutStore.save(prefs, l)
                haptics.play(Haptics.Kind.POP)
            }
            .show()
    }

    private fun pickApp(onPicked: (String, String) -> Unit) {
        val listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(4f), dp(12f), dp(4f))
        }
        listBox.addView(label("Loading apps\u2026", 14f, SUB), lp(match, wrap, dp(12f)))
        val dialog = AlertDialog.Builder(this, dialogTheme())
            .setTitle("Choose an app")
            .setView(ScrollView(this).apply { addView(listBox) })
            .setNegativeButton("Cancel", null)
            .show()
        try {
            io.execute {
                val pm = packageManager
                val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val apps = pm.queryIntentActivities(launcher, 0)
                    .filter { it.activityInfo.packageName != packageName }
                    .map { Triple(it.activityInfo.packageName, it.loadLabel(pm).toString(), it.loadIcon(pm)) }
                    .distinctBy { it.first }
                    .sortedBy { it.second.lowercase(Locale.getDefault()) }
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    listBox.removeAllViews()
                    for ((pkg, name, icon) in apps) {
                        val row = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(dp(6f), dp(8f), dp(6f), dp(8f))
                            background = pressable(null)
                            setOnClickListener {
                                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                onPicked(pkg, name)
                                dialog.dismiss()
                            }
                        }
                        row.addView(ImageView(this).apply { setImageDrawable(icon) }, LinearLayout.LayoutParams(dp(36f), dp(36f)))
                        row.addView(label(name, 15f, TEXT), LinearLayout.LayoutParams(0, wrap, 1f).apply { leftMargin = dp(14f) })
                        listBox.addView(row)
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun appearanceCard(): View {
        val card = card()
        card.addView(label("App theme", 15f, TEXT))
        card.addView(chips(listOf("system" to "Follow system", "light" to "Day", "dark" to "Night"), Prefs.UI_THEME, "system"),
            lp(match, wrap, dp(10f)))
        return card
    }

    private fun wildlifeCard(): View {
        val card = card()
        card.addView(label("Animals are 3D: watch them turn. Tap them to send them running.", 12.5f, SUB))
        card.addView(slider("Bucks", Prefs.BUCKS, 1, 0, 3) { if (it == 0) "None" else "$it" })
        card.addView(slider("Does", Prefs.DOES, 1, 0, 3) { if (it == 0) "None" else "$it" })
        card.addView(slider("Rabbits", Prefs.RABBITS, 3, 0, 6) { if (it == 0) "None" else "$it" })
        card.addView(slider("Foxes", Prefs.FOXES, 1, 0, 2) { if (it == 0) "None" else "$it" })
        card.addView(divider())
        card.addView(slider("Swans", Prefs.SWANS, 3, 0, 5) { if (it == 0) "None" else "$it" })
        card.addView(slider("Ducks", Prefs.DUCKS, 3, 0, 6) { if (it == 0) "None" else "$it" })
        card.addView(slider("Birds", Prefs.BIRDS, 7, 0, 14) { if (it == 0) "None" else "$it" })
        card.addView(divider())
        card.addView(switchRow("Hot-air balloons", "Drift by now and then. Tap one to fire the burner", prefs.getBoolean(Prefs.HOT_AIR, true)) {
            prefs.edit().putBoolean(Prefs.HOT_AIR, it).apply()
        }.first)
        card.addView(switchRow("Old man on his bicycle", "Pedals past now and then. Give him a push; three pushes and he tumbles", prefs.getBoolean(Prefs.CYCLIST, true)) {
            prefs.edit().putBoolean(Prefs.CYCLIST, it).apply()
        }.first)
        card.addView(switchRow("Crocodile", "Lurks in the lake and sometimes takes a duck. Tap it to send it under", prefs.getBoolean(Prefs.CROC, true)) {
            prefs.edit().putBoolean(Prefs.CROC, it).apply()
        }.first)
        card.addView(switchRow("African fish eagle", "Circles high and sometimes snatches a bird. Tap it to make it let go", prefs.getBoolean(Prefs.EAGLE, true)) {
            prefs.edit().putBoolean(Prefs.EAGLE, it).apply()
        }.first)
        return card
    }

    private fun motionCard(): View {
        val card = card()
        card.addView(label("Endless scroll", 15f, TEXT))
        card.addView(label("The valley keeps travelling: new mountains, rivers, ponds and farms", 12.5f, SUB), lp(match, wrap, dp(2f)))
        card.addView(chips(listOf("off" to "Off", "slow" to "Slow", "normal" to "Normal", "fast" to "Fast"), Prefs.SCROLL, "normal"),
            lp(match, wrap, dp(10f)))
        card.addView(divider())
        card.addView(slider("Windmill speed", Prefs.WINDMILL_SPEED, 100, 0, 400) { if (it == 0) "Stopped" else "$it%" })
        card.addView(label("Spin a windmill with your finger to speed it up, slow it or turn it backwards.", 12.5f, SUB), lp(match, wrap, dp(2f)))
        card.addView(divider())
        card.addView(slider("Wind strength", Prefs.WIND_SCALE, 100, 0, 200) { "$it%" })
        card.addView(divider())
        card.addView(switchRow("Parallax", "Scene layers drift as you swipe home pages", prefs.getBoolean(Prefs.PARALLAX, true)) {
            prefs.edit().putBoolean(Prefs.PARALLAX, it).apply()
        }.first)
        card.addView(divider())
        card.addView(label("Frame rate", 15f, TEXT))
        card.addView(chips(listOf("30" to "Smooth · 30 fps", "60" to "Fluid · 60 fps", "120" to "Max · 120 fps"), Prefs.FPS, "60"),
            lp(match, wrap, dp(10f)))
        card.addView(divider())
        card.addView(switchRow("Battery saver aware", "Drops to 20 fps when Battery saver is on", prefs.getBoolean(Prefs.BATTERY_SAVER, true)) {
            prefs.edit().putBoolean(Prefs.BATTERY_SAVER, it).apply()
        }.first)
        return card
    }

    private fun hapticsCard(): View {
        val card = card()
        card.addView(label("Vibration feedback", 15f, TEXT))
        card.addView(chips(listOf("0" to "Off", "1" to "Subtle", "2" to "Rich"), Prefs.HAPTICS, "2"), lp(match, wrap, dp(10f)))
        val tests = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tests.addView(pill("Hooves") { haptics.play(Haptics.Kind.GALLOP) })
        tests.addView(pill("Wings") { haptics.play(Haptics.Kind.FLUTTER) }, LinearLayout.LayoutParams(wrap, wrap).apply { leftMargin = dp(8f) })
        tests.addView(pill("Water") { haptics.play(Haptics.Kind.SPLASH) }, LinearLayout.LayoutParams(wrap, wrap).apply { leftMargin = dp(8f) })
        val testScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tests)
        }
        card.addView(testScroll, lp(match, wrap, dp(12f)))
        card.addView(divider())
        card.addView(switchRow("Thunder rumble", "Feel distant thunder during storms", prefs.getBoolean(Prefs.THUNDER, false)) {
            prefs.edit().putBoolean(Prefs.THUNDER, it).apply()
        }.first)
        return card
    }

    private fun aboutCard(): View {
        val card = card()
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.studio_logo)
            contentDescription = getString(R.string.studio_name)
        }
        top.addView(logo, LinearLayout.LayoutParams(dp(64f), dp(64f)))
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), 0, 0, 0)
        }
        texts.addView(label(getString(R.string.studio_name), 17f, TEXT, true))
        texts.addView(label("Designed & developed in Bloemfontein, South Africa", 12.5f, SUB))
        top.addView(texts, LinearLayout.LayoutParams(0, wrap, 1f))
        card.addView(top)
        card.addView(divider())
        card.addView(infoRow("Version", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", null))
        card.addView(infoRow("Email", "info@houtenhuiz.co.za") {
            open(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:info@houtenhuiz.co.za")).putExtra(Intent.EXTRA_SUBJECT, "Windvale"))
        })
        card.addView(infoRow("Call or WhatsApp", "+27 72 872 8080") {
            open(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/27728728080")))
        })
        card.addView(infoRow("Weather data", "Open-Meteo.com (CC BY 4.0)") {
            open(Intent(Intent.ACTION_VIEW, Uri.parse("https://open-meteo.com/")))
        })
        card.addView(divider())
        card.addView(pill("Reset all settings") { confirmReset() }, lp(wrap, wrap, dp(4f)))
        return card
    }

    private fun footer(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        col.addView(label("Windvale · Houtenhuiz Development Studio", 12f, SUB, true).apply { gravity = Gravity.CENTER })
        col.addView(label("© 2026 Houtenhuiz Development Studio. All rights reserved.", 11f, SUB).apply { gravity = Gravity.CENTER })
        return col
    }

    private fun confirmReset() {
        AlertDialog.Builder(this, if (DARK_UI) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
            .setTitle("Reset Windvale?")
            .setMessage("All scene, wildlife, motion and haptic settings go back to their defaults. Your location stays.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Reset") { _, _ ->
                val e = prefs.edit()
                for (k in Prefs.SETTING_KEYS) e.remove(k)
                e.apply()
                recreate()
            }
            .show()
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "No app found to open this", Toast.LENGTH_SHORT).show()
        }
    }

    // ------------------------------------------------------------ widgets

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(CARD, 22f, LINE)
        setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
    }

    private fun sectionTitle(s: String): View = label(s.uppercase(Locale.getDefault()), 12f, SUB, true).apply {
        letterSpacing = 0.12f
        layoutParams = lp(match, wrap, dp(28f)).apply { bottomMargin = dp(10f); leftMargin = dp(4f) }
    }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(LINE)
        layoutParams = LinearLayout.LayoutParams(match, max(1, dp(0.7f))).apply {
            topMargin = dp(12f)
            bottomMargin = dp(12f)
        }
    }

    private fun label(s: String, sizeSp: Float, color: Int, bold: Boolean = false): TextView = TextView(this).apply {
        text = s
        textSize = sizeSp
        setTextColor(color)
        typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
    }

    private fun pill(s: String, onClick: () -> Unit): TextView = label(s, 14f, TEXT, true).apply {
        background = pressable(rounded(CARD2, 16f, LINE))
        setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
        setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onClick()
        }
    }

    private fun infoRow(title: String, value: String, onClick: (() -> Unit)?): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8f), 0, dp(8f))
        }
        row.addView(label(title, 14f, SUB), LinearLayout.LayoutParams(0, wrap, 1f))
        row.addView(label(value, 14f, if (onClick != null) ACCENT else TEXT, onClick != null))
        if (onClick != null) {
            row.background = pressable(null)
            row.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                onClick()
            }
        }
        return row
    }

    private fun switchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit): Pair<View, Switch> {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4f), 0, dp(4f))
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(label(title, 15f, TEXT))
        if (subtitle != null) texts.addView(label(subtitle, 12.5f, SUB), lp(match, wrap, dp(2f)))
        row.addView(texts, LinearLayout.LayoutParams(0, wrap, 1f))
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        val sw = Switch(this).apply {
            isChecked = checked
            thumbTintList = ColorStateList(states, intArrayOf(ACCENT, hex(0xFFB8BCC2)))
            trackTintList = ColorStateList(states, intArrayOf(withAlpha(ACCENT, 110), TRACK))
            setOnCheckedChangeListener { v, on ->
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onChange(on)
            }
        }
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        return Pair(row, sw)
    }

    private fun chips(options: List<Pair<String, String>>, key: String, def: String): View =
        choiceRow(options, prefs.getString(key, def) ?: def) { prefs.edit().putString(key, it).apply() }

    private fun choiceRow(options: List<Pair<String, String>>, initial: String, swatches: Map<String, Int>? = null, onPick: (String) -> Unit): View {
        val scroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        scroller.addView(row)
        val views = ArrayList<TextView>()
        var current = initial
        fun repaint() {
            for ((i, v) in views.withIndex()) {
                val value = options[i].first
                val sel = value == current
                val sw = swatches?.get(value)
                if (sw != null) {
                    v.background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(sw)
                        setStroke(dp(if (sel) 3f else 1f), if (sel) TEXT else LINE)
                    }
                } else {
                    v.background = pressable(rounded(if (sel) ACCENT else CARD2, 20f, if (sel) 0 else LINE))
                    v.setTextColor(if (sel) INK else TEXT)
                }
            }
        }
        for ((value, text) in options) {
            val isSwatch = swatches?.containsKey(value) == true
            val v = label(if (isSwatch) "" else text, 14f, TEXT, true).apply {
                if (!isSwatch) setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
                contentDescription = text
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    current = value
                    onPick(value)
                    repaint()
                }
            }
            views += v
            val lpv = if (isSwatch) LinearLayout.LayoutParams(dp(36f), dp(36f)) else LinearLayout.LayoutParams(wrap, wrap)
            row.addView(v, lpv.apply { rightMargin = dp(8f) })
        }
        repaint()
        return scroller
    }

    private fun slider(title: String, key: String, def: Int, lo: Int, hi: Int, fmt: (Int) -> String): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4f), 0, dp(4f))
        }
        val current = prefs.getInt(key, def).coerceIn(lo, hi)
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val value = label(fmt(current), 14f, ACCENT, true)
        top.addView(label(title, 15f, TEXT), LinearLayout.LayoutParams(0, wrap, 1f))
        top.addView(value)
        box.addView(top)
        var lastStep = current
        val bar = SeekBar(this).apply {
            max = hi - lo
            progress = current - lo
            progressTintList = ColorStateList.valueOf(ACCENT)
            thumbTintList = ColorStateList.valueOf(ACCENT)
            progressBackgroundTintList = ColorStateList.valueOf(TRACK)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                    val v = p + lo
                    value.text = fmt(v)
                    if (fromUser) {
                        prefs.edit().putInt(key, v).apply()
                        if (v != lastStep) sb.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        lastStep = v
                    }
                }

                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        }
        box.addView(bar, lp(match, wrap, dp(6f)))
        return box
    }

    private fun rounded(color: Int, radiusDp: Float, strokeColor: Int = 0): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dpf(radiusDp)
        if (strokeColor != 0) setStroke(max(1, dp(1f)), strokeColor)
    }

    private fun pressable(content: Drawable?): Drawable =
        RippleDrawable(ColorStateList.valueOf(if (DARK_UI) hex(0x33FFFFFF) else hex(0x22000000)), content, content ?: GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dpf(12f)
        })

    private fun lp(w: Int, h: Int, top: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(w, h).apply { topMargin = top }

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
    private fun dpf(v: Float): Float = v * resources.displayMetrics.density

    companion object {
        private const val REQ_LOCATION = 41
    }
}
