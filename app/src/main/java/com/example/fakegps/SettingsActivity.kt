package com.example.fakegps

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Third tab: app language + Google sign-in (same account/state as
 * henrypc.vercel.app, stored server-side in Vercel). Collected/settings
 * sync through /api/state; language is part of the synced settings.
 */
class SettingsActivity : Activity() {

    companion object {
        private const val TAG = "SettingsActivity"
        private const val BASE = "https://henrypc.vercel.app"
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var mapTabBtn: Button
    private lateinit var langLabel: TextView
    private lateinit var googleLabel: TextView
    private lateinit var googleBtn: Button
    private lateinit var hintLabel: TextView
    private val langButtons = mutableMapOf<String, Button>()
    private val mapStyleButtons = mutableMapOf<String, Button>()
    private val popupSizeButtons = mutableMapOf<String, Button>()
    private val launchPageButtons = mutableMapOf<String, Button>()
    private lateinit var jitterCheck: CheckBox
    private lateinit var carSpeedBtn: Button
    private lateinit var footSpeedBtn: Button
    private lateinit var carRandomRow: LinearLayout
    private lateinit var carRandomMinBtn: Button
    private lateinit var carRandomMaxBtn: Button
    private lateinit var footRandomRow: LinearLayout
    private lateinit var footRandomMinBtn: Button
    private lateinit var footRandomMaxBtn: Button
    private var uiLang: String = Loc.DEFAULT

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun currentLang(): String {
        return try {
            val st = prefs.getString("settings", null)
            if (st == null) "en" else JSONObject(st).optString("lang", "en").ifEmpty { "en" }
        } catch (_: Exception) {
            "en"
        }
    }

    private fun styleButton(b: Button, primary: Boolean = false): Button = b.apply {
        setBackgroundResource(
            if (primary) R.drawable.bg_button_start else R.drawable.bg_button_secondary
        )
        setTextColor(if (primary) Color.WHITE else getColor(R.color.text_primary))
        isAllCaps = false
        minHeight = 0
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Loc.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        uiLang = Loc.currentLang(this)
        prefs = getSharedPreferences("henrypc_sync", Context.MODE_PRIVATE)
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        if (Loc.currentLang(this) != uiLang) {
            recreate()
            return
        }
        refresh()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(getColor(R.color.bg_screen))
        }

        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        mapTabBtn = Button(this).apply {
            text = getString(R.string.tab_map)
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
            styleButton(this)
            setOnClickListener {
                TabSwitch.to(this@SettingsActivity, MainActivity::class.java)
            }
        }
        val postcardsTab = Button(this).apply {
            text = getString(R.string.tab_postcards)
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(8) }
            styleButton(this)
            setOnClickListener {
                TabSwitch.to(this@SettingsActivity, PostcardsActivity::class.java)
            }
        }
        val settingsTab = Button(this).apply {
            text = getString(R.string.tab_settings)
            isEnabled = false
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(8) }
            styleButton(this)
        }
        tabs.addView(mapTabBtn); tabs.addView(postcardsTab); tabs.addView(settingsTab)
        root.addView(tabs)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply { topMargin = dp(8) }
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        scroll.addView(content)
        root.addView(scroll)

        langLabel = TextView(this).apply {
            text = getString(R.string.settings_language)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        content.addView(langLabel)

        val langRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        for ((code, label) in listOf("en" to "EN", "zh" to "中文", "ja" to "日本語")) {
            val b = Button(this).apply {
                text = label
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    if (code != "en") marginStart = dp(8)
                }
                setOnClickListener { setLanguage(code) }
            }
            langButtons[code] = b
            langRow.addView(b)
        }
        content.addView(langRow)

        content.addView(TextView(this).apply {
            text = getString(R.string.settings_map_style)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        })

        val styleRow1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        for ((key, labelRes) in listOf(
            "osm" to R.string.map_style_osm,
            "light" to R.string.map_style_light,
            "dark" to R.string.map_style_dark
        )) {
            val b = Button(this).apply {
                text = getString(labelRes)
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    if (key != "osm") marginStart = dp(8)
                }
                setOnClickListener { setMapStyle(key) }
            }
            mapStyleButtons[key] = b
            styleRow1.addView(b)
        }
        content.addView(styleRow1)

        val styleRow2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        for ((key, labelRes) in listOf(
            "topo" to R.string.map_style_topo,
            "satellite" to R.string.map_style_satellite
        )) {
            val b = Button(this).apply {
                text = getString(labelRes)
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    if (key != "topo") marginStart = dp(8)
                }
                setOnClickListener { setMapStyle(key) }
            }
            mapStyleButtons[key] = b
            styleRow2.addView(b)
        }
        content.addView(styleRow2)

        content.addView(TextView(this).apply {
            text = getString(R.string.settings_popup_size)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        })

        val popupSizeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        for ((key, labelRes) in listOf(
            "small" to R.string.popup_size_small,
            "medium" to R.string.popup_size_medium,
            "large" to R.string.popup_size_large
        )) {
            val b = Button(this).apply {
                text = getString(labelRes)
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    if (key != "small") marginStart = dp(8)
                }
                setOnClickListener { setPopupSize(key) }
            }
            popupSizeButtons[key] = b
            popupSizeRow.addView(b)
        }
        content.addView(popupSizeRow)

        content.addView(TextView(this).apply {
            text = getString(R.string.settings_launch_page)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        })

        val launchPageRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        for ((key, labelRes) in listOf(
            MockLocationState.LAUNCH_PAGE_MAP to R.string.launch_page_map,
            MockLocationState.LAUNCH_PAGE_POSTCARDS to R.string.launch_page_postcards
        )) {
            val b = Button(this).apply {
                text = getString(labelRes)
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    if (key != MockLocationState.LAUNCH_PAGE_MAP) marginStart = dp(8)
                }
                setOnClickListener { setLaunchPage(key) }
            }
            launchPageButtons[key] = b
            launchPageRow.addView(b)
        }
        content.addView(launchPageRow)

        val jitterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        }
        jitterCheck = CheckBox(this).apply {
            text = getString(R.string.label_jitter)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            buttonTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.accent_green))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnCheckedChangeListener { _, isChecked ->
                if (isChecked != MockLocationState.loadJitterEnabled(this@SettingsActivity)) {
                    setJitter(isChecked)
                }
            }
        }
        val jitterHelpBtn = Button(this).apply {
            text = "?"
            textSize = 13f
            contentDescription = getString(R.string.label_jitter)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            styleButton(this)
            setOnClickListener { showJitterHelp() }
        }
        jitterRow.addView(jitterCheck)
        jitterRow.addView(jitterHelpBtn)
        content.addView(jitterRow)

        content.addView(TextView(this).apply {
            text = getString(R.string.settings_route_speed)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        })

        fun speedBtn(onClick: () -> Unit): Button = Button(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(110), dp(44))
            styleButton(this)
            setOnClickListener { onClick() }
        }

        fun speedRow(labelRes: Int, button: Button): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            addView(TextView(this@SettingsActivity).apply {
                text = getString(labelRes)
                textSize = 15f
                setTextColor(getColor(R.color.text_primary))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(button)
        }

        carSpeedBtn = speedBtn { showDefaultSpeedDialog(MockLocationState.ROUTE_PROFILE_CAR) }
        content.addView(speedRow(R.string.settings_default_car_speed, carSpeedBtn))

        footSpeedBtn = speedBtn { showDefaultSpeedDialog(MockLocationState.ROUTE_PROFILE_FOOT) }
        content.addView(speedRow(R.string.settings_default_foot_speed, footSpeedBtn))

        fun randomRangeRow(labelRes: Int, minBtn: Button, maxBtn: Button): LinearLayout =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
                addView(TextView(this@SettingsActivity).apply {
                    text = getString(labelRes)
                    textSize = 15f
                    setTextColor(getColor(R.color.text_primary))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(minBtn)
                (maxBtn.layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)
                addView(maxBtn)
            }

        carRandomMinBtn = speedBtn { showRandomSpeedDialog(MockLocationState.ROUTE_PROFILE_CAR, isMin = true) }
        carRandomMaxBtn = speedBtn { showRandomSpeedDialog(MockLocationState.ROUTE_PROFILE_CAR, isMin = false) }
        carRandomRow = randomRangeRow(R.string.settings_random_speed_car, carRandomMinBtn, carRandomMaxBtn)
        content.addView(carRandomRow)

        footRandomMinBtn = speedBtn { showRandomSpeedDialog(MockLocationState.ROUTE_PROFILE_FOOT, isMin = true) }
        footRandomMaxBtn = speedBtn { showRandomSpeedDialog(MockLocationState.ROUTE_PROFILE_FOOT, isMin = false) }
        footRandomRow = randomRangeRow(R.string.settings_random_speed_foot, footRandomMinBtn, footRandomMaxBtn)
        content.addView(footRandomRow)

        googleLabel = TextView(this).apply {
            text = getString(R.string.settings_google)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(28) }
        }
        content.addView(googleLabel)

        hintLabel = TextView(this).apply {
            textSize = 13f
            setTextColor(getColor(R.color.text_secondary))
            setPadding(0, dp(6), 0, 0)
        }
        content.addView(hintLabel)

        googleBtn = Button(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)
            ).apply { topMargin = dp(12) }
            setOnClickListener { onGoogleButton() }
        }
        content.addView(googleBtn)

        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (_: Exception) {
            ""
        }
        content.addView(TextView(this).apply {
            text = "Fake GPS v$version · henrypc.vercel.app"
            textSize = 12f
            setTextColor(getColor(R.color.text_secondary))
            setPadding(0, dp(28), 0, 0)
        })

        setContentView(root)
        refresh()
    }

    private fun refresh() {
        if (!::langLabel.isInitialized) return
        langLabel.text = getString(R.string.settings_language)
        googleLabel.text = getString(R.string.settings_google)
        val token = prefs.getString("token", null)
        val user = prefs.getString("user", "") ?: ""
        hintLabel.text = if (token == null) {
            getString(R.string.settings_hint) + "\n" + getString(R.string.status_not_signed_in)
        } else {
            getString(R.string.status_signed_in) + if (user.isNotEmpty()) ": $user" else ""
        }
        googleBtn.text = if (token == null) {
            getString(R.string.action_sign_in_google)
        } else {
            getString(R.string.action_sign_out)
        }
        styleButton(googleBtn, primary = token == null)
        val running = MockLocationState.status.isRunning
        mapTabBtn.setBackgroundResource(
            if (running) R.drawable.bg_button_start else R.drawable.bg_button_secondary
        )
        mapTabBtn.setTextColor(if (running) Color.WHITE else getColor(R.color.text_primary))
        val lang = currentLang()
        for ((code, b) in langButtons) styleButton(b, primary = code == lang)
        val style = MockLocationState.loadMapStyle(this)
        for ((key, b) in mapStyleButtons) styleButton(b, primary = key == style)
        val popupSize = MockLocationState.loadPopupSize(this)
        for ((key, b) in popupSizeButtons) styleButton(b, primary = key == popupSize)
        val launchPage = MockLocationState.loadLaunchPage(this)
        for ((key, b) in launchPageButtons) styleButton(b, primary = key == launchPage)
        if (::jitterCheck.isInitialized) {
            jitterCheck.isChecked = MockLocationState.loadJitterEnabled(this)
        }
        if (::carSpeedBtn.isInitialized) {
            carSpeedBtn.text = getString(
                R.string.route_speed_option,
                MockLocationState.loadDefaultRouteSpeedKmh(this, MockLocationState.ROUTE_PROFILE_CAR)
            )
            footSpeedBtn.text = getString(
                R.string.route_speed_option,
                MockLocationState.loadDefaultRouteSpeedKmh(this, MockLocationState.ROUTE_PROFILE_FOOT)
            )
            carRandomMinBtn.text = getString(
                R.string.route_speed_option,
                MockLocationState.loadRandomSpeedMinKmh(this, MockLocationState.ROUTE_PROFILE_CAR)
            )
            carRandomMaxBtn.text = getString(
                R.string.route_speed_option,
                MockLocationState.loadRandomSpeedMaxKmh(this, MockLocationState.ROUTE_PROFILE_CAR)
            )
            footRandomMinBtn.text = getString(
                R.string.route_speed_option,
                MockLocationState.loadRandomSpeedMinKmh(this, MockLocationState.ROUTE_PROFILE_FOOT)
            )
            footRandomMaxBtn.text = getString(
                R.string.route_speed_option,
                MockLocationState.loadRandomSpeedMaxKmh(this, MockLocationState.ROUTE_PROFILE_FOOT)
            )
        }
    }

    private fun showDefaultSpeedDialog(profile: String) {
        val isFoot = profile == MockLocationState.ROUTE_PROFILE_FOOT
        val presets = if (isFoot) {
            intArrayOf(-1, 2, 3, 4, 5, 6, 7, 8, 10)
        } else {
            intArrayOf(-1, 10, 15, 20, 30, 40, 50, 60, 80, 100, 120)
        }
        val isRandom = MockLocationState.loadRandomSpeedEnabled(this, profile)
        val current = if (isRandom) -1 else MockLocationState.loadDefaultRouteSpeedKmh(this, profile)
        val labels = presets.map {
            if (it == -1) getString(R.string.route_speed_random) else getString(R.string.route_speed_option, it)
        }.toTypedArray()
        val checked = presets.indexOf(current).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(
                if (isFoot) R.string.settings_default_foot_speed else R.string.settings_default_car_speed
            )
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                if (presets[which] == -1) {
                    MockLocationState.saveRandomSpeedEnabled(this, profile, true)
                } else {
                    MockLocationState.saveDefaultRouteSpeedKmh(this, profile, presets[which])
                    MockLocationState.saveRandomSpeedEnabled(this, profile, false)
                }
                dialog.dismiss()
                refresh()
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private fun showRandomSpeedDialog(profile: String, isMin: Boolean) {
        val isFoot = profile == MockLocationState.ROUTE_PROFILE_FOOT
        val presets = if (isMin) {
            if (isFoot) intArrayOf(1, 2, 3, 4, 5) else intArrayOf(5, 10, 15, 20, 25, 30, 40, 50)
        } else {
            if (isFoot) intArrayOf(4, 5, 6, 7, 8, 10) else intArrayOf(20, 30, 40, 50, 60, 80, 100, 120)
        }
        val current = if (isMin) {
            MockLocationState.loadRandomSpeedMinKmh(this, profile)
        } else {
            MockLocationState.loadRandomSpeedMaxKmh(this, profile)
        }
        val labels = presets.map { getString(R.string.route_speed_option, it) }.toTypedArray()
        val title = getString(
            if (isFoot) R.string.settings_default_foot_speed else R.string.settings_default_car_speed
        ) + " · " + getString(
            if (isMin) R.string.settings_random_speed_min else R.string.settings_random_speed_max
        )
        AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(labels, presets.indexOf(current)) { dialog, which ->
                val value = presets[which]
                val min = MockLocationState.loadRandomSpeedMinKmh(this, profile)
                val max = MockLocationState.loadRandomSpeedMaxKmh(this, profile)
                if (isMin && value >= max) {
                    Toast.makeText(this, R.string.toast_speed_range_invalid, Toast.LENGTH_SHORT).show()
                    return@setSingleChoiceItems
                }
                if (!isMin && value <= min) {
                    Toast.makeText(this, R.string.toast_speed_range_invalid, Toast.LENGTH_SHORT).show()
                    return@setSingleChoiceItems
                }
                if (isMin) {
                    MockLocationState.saveRandomSpeedMinKmh(this, profile, value)
                } else {
                    MockLocationState.saveRandomSpeedMaxKmh(this, profile, value)
                }
                dialog.dismiss()
                refresh()
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private fun setJitter(enabled: Boolean) {
        MockLocationState.saveJitterEnabled(this, enabled)
        val status = MockLocationState.status
        if (status.isRunning) {
            MockLocationService.updateLocation(this, status.latitude, status.longitude, enabled)
        }
    }

    private fun showJitterHelp() {
        AlertDialog.Builder(this)
            .setTitle(R.string.jitter_help_title)
            .setMessage(R.string.jitter_help_message)
            .setPositiveButton(R.string.dialog_ok, null)
            .show()
    }

    private fun setMapStyle(style: String) {
        MockLocationState.saveMapStyle(this, style)
        refresh()
    }

    private fun setPopupSize(size: String) {
        MockLocationState.savePopupSize(this, size)
        refresh()
    }

    private fun setLaunchPage(page: String) {
        MockLocationState.saveLaunchPage(this, page)
        refresh()
    }

    private fun setLanguage(code: String) {
        try {
            val st = prefs.getString("settings", null)
            val obj = if (st == null) JSONObject() else JSONObject(st)
            obj.put("lang", code)
            prefs.edit().putString("settings", obj.toString()).apply()
        } catch (e: Exception) {
            AppLog.warn("Failed to save language setting", e, tag = TAG)
        }
        pushState()
        recreate()
    }

    private fun onGoogleButton() {
        val token = prefs.getString("token", null)
        if (token == null) {
            // Browser does the Google login; henrypc redirects back via
            // henrypc://auth?token=… to the Postcards tab, which syncs.
            try {
                startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("$BASE/api/auth?action=login&return=app"))
                )
            } catch (e: Exception) {
                AppLog.warn("Cannot open browser for sign-in", e, tag = TAG)
                Toast.makeText(this, R.string.toast_cannot_open_browser, Toast.LENGTH_LONG).show()
            }
        } else {
            AlertDialog.Builder(this)
                .setTitle(R.string.dialog_sign_out_title)
                .setMessage(R.string.dialog_sign_out_message)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.action_sign_out) { _, _ ->
                    prefs.edit().remove("token").putString("user", "").apply()
                    refresh()
                }
                .show()
        }
    }

    /** Push local Collected/Reported/settings (incl. language) to the server. */
    private fun pushState() {
        val token = prefs.getString("token", null) ?: return
        val body = JSONObject().apply {
            put("collected", JSONArray(prefs.getString("collected", "[]")))
            put("wrong", JSONArray(prefs.getString("wrong", "[]")))
            val st = prefs.getString("settings", null)
            if (st != null) put("settings", JSONObject(st))
        }
        Thread {
            try {
                val conn = URL("$BASE/api/state").openConnection() as HttpURLConnection
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                conn.requestMethod = "PUT"
                conn.doOutput = true
                conn.setRequestProperty("Authorization", "Bearer $token")
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                conn.responseCode
                conn.disconnect()
            } catch (e: Exception) {
                // Offline: local copy kept, re-pushed by Postcards tab later.
                AppLog.info("State push failed: ${e.message}", tag = TAG)
            }
        }.start()
    }
}
