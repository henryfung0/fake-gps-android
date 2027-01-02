package com.example.fakegps

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.graphics.Typeface
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Third tab: settings with sub-tabs for each category.
 * Top row: Map | Postcards | Settings (main navigation)
 * Second row: General | Map | Map Popup | Route | Favorite | Postcard | Joystick (settings categories)
 */
class SettingsActivity : Activity() {

    companion object {
        private const val TAG = "SettingsActivity"
        private const val BASE = "https://henrypc.vercel.app"
        private const val REQUEST_BT_GPS_PERMISSIONS = 4101
    }

    // Main tabs (top row)
    private enum class MainTab(
        val titleRes: Int,
        val target: Class<out Activity>
    ) {
        MAP(R.string.tab_map, MainActivity::class.java),
        POSTCARDS(R.string.tab_postcards, PostcardsActivity::class.java),
        SETTINGS(R.string.tab_settings, SettingsActivity::class.java)
    }

    // Settings sub-tabs (second row - only visible on Settings tab)
    private enum class SubTab(
        val titleRes: Int,
        val icon: String
    ) {
        GENERAL(R.string.settings_category_general, "⚙"),
        MAP(R.string.settings_category_map, "🗺️"),
        MAP_POPUP(R.string.settings_category_map_popup, "🗺️"),
        ROUTE(R.string.settings_category_route, "🚗"),
        FAVORITE(R.string.settings_category_favorite, "⭐"),
        POSTCARD(R.string.settings_category_postcard, "📮"),
        JOYSTICK(R.string.settings_category_joystick, "🕹")
    }

    private lateinit var prefs: SharedPreferences

    // Main tab buttons
    private lateinit var mapTabBtn: Button
    private lateinit var postcardsTabBtn: Button
    private lateinit var settingsTabBtn: Button

    // Sub-tab buttons
    private var currentSubTab: SubTab = SubTab.GENERAL
    private val subTabButtons = mutableMapOf<SubTab, Button>()
    private var subTabBar: LinearLayout? = null
    private var subTabScroll: android.widget.HorizontalScrollView? = null

    // UI state
    private var uiLang: String = Loc.DEFAULT
    private val langButtons = mutableMapOf<String, Button>()
    private val mapStyleButtons = mutableMapOf<String, Button>()
    private val popupSizeButtons = mutableMapOf<String, Button>()
    private val launchPageButtons = mutableMapOf<String, Button>()
    private lateinit var routePreviewContainer: LinearLayout
    private lateinit var routeIconSizeLabel: TextView
    private val routeIconColorButtons = mutableMapOf<String, Button>()
    private val routeLineColorButtons = mutableMapOf<String, Button>()
    private lateinit var jitterCheck: CheckBox
    private lateinit var jitterHelpBtn: Button
    private lateinit var carSpeedBtn: Button
    private lateinit var footSpeedBtn: Button
    private lateinit var carRandomMinBtn: Button
    private lateinit var carRandomMaxBtn: Button
    private lateinit var carRandomRow: LinearLayout
    private lateinit var footRandomMinBtn: Button
    private lateinit var footRandomMaxBtn: Button
    private lateinit var footRandomRow: LinearLayout
    private lateinit var favShowPostcardImageCheck: CheckBox
    private lateinit var favShowCategoryIconCheck: CheckBox
    private lateinit var favSpotIconModeRadios: Array<RadioButton>
    private lateinit var btGpsCheck: CheckBox
    private lateinit var btGpsStatusLabel: TextView
    private lateinit var logsSizeLabel: TextView
    private val btGpsListener: () -> Unit = { runOnUiThread { refreshBtGpsStatus() } }
    private lateinit var langLabel: TextView
    private lateinit var googleLabel: TextView
    private lateinit var googleBtn: Button
    private lateinit var hintLabel: TextView

    // Sub-tab content views
    private val subTabContentViews = mutableMapOf<SubTab, LinearLayout>()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Loc.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        uiLang = Loc.currentLang(this)
        prefs = getSharedPreferences("henrypc_sync", Context.MODE_PRIVATE)
        buildUi()
        BluetoothGpsState.addListener(btGpsListener)
    }

    override fun onDestroy() {
        BluetoothGpsState.removeListener(btGpsListener)
        super.onDestroy()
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

        // ===== MAIN TABS (top row) =====
        val mainTabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        mapTabBtn = Button(this).apply {
            text = getString(R.string.tab_map)
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
            styleButton(this)
            setOnClickListener { TabSwitch.to(this@SettingsActivity, MainActivity::class.java) }
        }
        postcardsTabBtn = Button(this).apply {
            text = getString(R.string.tab_postcards)
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(8) }
            styleButton(this)
            setOnClickListener { TabSwitch.to(this@SettingsActivity, PostcardsActivity::class.java) }
        }
        settingsTabBtn = Button(this).apply {
            text = getString(R.string.tab_settings)
            isEnabled = false
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(8) }
            styleButton(this)
            setBackgroundResource(R.drawable.bg_button_start)
            setTextColor(Color.WHITE)
        }
        mainTabs.addView(mapTabBtn)
        mainTabs.addView(postcardsTabBtn)
        mainTabs.addView(settingsTabBtn)
        root.addView(mainTabs)

        // ===== SUB TABS (second row) =====
        subTabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        for (subTab in SubTab.values()) {
            val btn = Button(this).apply {
                // Full wording, never squeezed/truncated: the bar
                // scrolls left/right instead of shrinking 7 tabs.
                text = getString(subTab.titleRes)
                textSize = 13f
                isSingleLine = true
                setPadding(dp(16), 0, dp(16), 0)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)
                ).apply { marginEnd = dp(6) }
                isAllCaps = false
                minHeight = 0
                minWidth = 0
                minimumWidth = 0
                setOnClickListener { selectSubTab(subTab) }
            }
            subTabButtons[subTab] = btn
            subTabBar!!.addView(btn)
        }
        subTabScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            addView(subTabBar!!)
        }
        root.addView(subTabScroll!!)

        // ===== CONTENT AREA =====
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply { topMargin = dp(8) }
        }
        val contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(contentContainer)
        root.addView(scroll)

        // Build content for each sub-tab (initially hidden except current)
        for (subTab in SubTab.values()) {
            val content = buildSubTabContent(subTab)
            content.visibility = if (subTab == currentSubTab) View.VISIBLE else View.GONE
            subTabContentViews[subTab] = content
            contentContainer.addView(content)
        }

        // Version info at bottom
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (_: Exception) {
            ""
        }
        contentContainer.addView(TextView(this).apply {
            text = "Fake GPS v$version · henrypc.vercel.app"
            textSize = 12f
            setTextColor(getColor(R.color.text_secondary))
            setPadding(0, dp(24), 0, 0)
            gravity = android.view.Gravity.CENTER_HORIZONTAL
        })

        setContentView(root)
        updateSubTabSelection()
        refresh()
    }

    private fun buildSubTabContent(subTab: SubTab): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }.also { content ->
            when (subTab) {
                SubTab.GENERAL -> buildGeneralContent(content)
                SubTab.MAP -> buildMapContent(content)
                SubTab.MAP_POPUP -> buildMapPopupContent(content)
                SubTab.ROUTE -> buildRouteContent(content)
                SubTab.FAVORITE -> buildFavoriteContent(content)
                SubTab.POSTCARD -> buildPostcardContent(content)
                SubTab.JOYSTICK -> buildJoystickContent(content)
            }
        }
    }

    private fun selectSubTab(subTab: SubTab) {
        if (subTab != currentSubTab) {
            currentSubTab = subTab
            updateSubTabSelection()
            refresh()
        }
    }

    private fun updateSubTabSelection() {
        for ((subTab, btn) in subTabButtons) {
            val isSelected = subTab == currentSubTab
            btn.setBackgroundResource(if (isSelected) R.drawable.bg_button_start else R.drawable.bg_button_secondary)
            btn.setTextColor(if (isSelected) Color.WHITE else getColor(R.color.text_primary))
        }
        for ((subTab, content) in subTabContentViews) {
            content.visibility = if (subTab == currentSubTab) View.VISIBLE else View.GONE
        }
        // Keep the selected sub-tab wording visible: scroll it into view.
        val selected = subTabButtons[currentSubTab]
        val scroll = subTabScroll
        if (selected != null && scroll != null) {
            scroll.post {
                val target = (selected.left - dp(12)).coerceAtLeast(0)
                scroll.smoothScrollTo(target, 0)
            }
        }
    }

    // ============ SUB-TAB CONTENT BUILDERS ============

    private fun buildGeneralContent(content: LinearLayout) {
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
        langButtons.clear()
        for ((code, label) in listOf("en" to "EN", "zh" to "中文", "ja" to "日本語")) {
            val b = Button(this).apply {
                text = label
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    if (code != "en") marginStart = dp(8)
                }
                styleButton(this)
                setOnClickListener { setLanguage(code) }
            }
            langButtons[code] = b
            langRow.addView(b)
        }
        content.addView(langRow)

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
            styleButton(this)
            setOnClickListener { onGoogleButton() }
        }
        content.addView(googleBtn)

        val launchPageLabel = TextView(this).apply {
            text = getString(R.string.settings_launch_page)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        }
        content.addView(launchPageLabel)

        val launchPageRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        launchPageButtons.clear()
        for ((key, labelRes) in listOf(
            MockLocationState.LAUNCH_PAGE_MAP to R.string.launch_page_map,
            MockLocationState.LAUNCH_PAGE_POSTCARDS to R.string.launch_page_postcards
        )) {
            val b = Button(this).apply {
                text = getString(labelRes)
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    if (key != MockLocationState.LAUNCH_PAGE_MAP) marginStart = dp(8)
                }
                styleButton(this)
                setOnClickListener { setLaunchPage(key) }
            }
            launchPageButtons[key] = b
            launchPageRow.addView(b)
        }
        content.addView(launchPageRow)

        // iOS Bluetooth GPS (experimental): broadcast the mock coordinate
        // as a Bluetooth GPS receiver for a paired iPhone.
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_bt_gps)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(28) }
        })
        btGpsCheck = CheckBox(this).apply {
            text = getString(R.string.settings_bt_gps_enabled)
            textSize = 15f
            setTextColor(getColor(R.color.text_primary))
            isChecked = BluetoothGpsService.isEnabledPref(this@SettingsActivity)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            setOnCheckedChangeListener { _, checked -> onBtGpsToggled(checked) }
        }
        content.addView(btGpsCheck)
        btGpsStatusLabel = TextView(this).apply {
            textSize = 13f
            setTextColor(getColor(R.color.text_secondary))
            setPadding(0, dp(6), 0, 0)
        }
        content.addView(btGpsStatusLabel)
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_bt_gps_help)
            textSize = 13f
            setTextColor(getColor(R.color.text_secondary))
            setPadding(0, dp(6), 0, 0)
        })
        refreshBtGpsStatus()

        // User log collection: on-device log the user can share for support.
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_logs)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(28) }
        })
        logsSizeLabel = TextView(this).apply {
            textSize = 13f
            setTextColor(getColor(R.color.text_secondary))
            setPadding(0, dp(6), 0, 0)
        }
        content.addView(logsSizeLabel)
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_logs_help)
            textSize = 13f
            setTextColor(getColor(R.color.text_secondary))
            setPadding(0, dp(6), 0, 0)
        })
        val logsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        logsRow.addView(Button(this).apply {
            text = getString(R.string.settings_logs_share)
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
            styleButton(this, primary = true)
            setOnClickListener { shareLogs() }
        })
        logsRow.addView(Button(this).apply {
            text = getString(R.string.settings_logs_clear)
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
                .apply { marginStart = dp(8) }
            styleButton(this)
            setOnClickListener {
                LogCollector.clear()
                refreshLogsSize()
                Toast.makeText(
                    this@SettingsActivity,
                    getString(R.string.settings_logs_cleared),
                    Toast.LENGTH_SHORT
                ).show()
            }
        })
        content.addView(logsRow)
        refreshLogsSize()
    }

    private fun refreshLogsSize() {
        if (!::logsSizeLabel.isInitialized) return
        logsSizeLabel.text = getString(
            R.string.settings_logs_size,
            (LogCollector.logSizeBytes() / 1024).toString()
        )
    }

    private fun shareLogs() {
        // Building the report reads logcat: do it off the UI thread.
        Thread {
            val file = LogCollector.buildReportFile(this)
            runOnUiThread {
                refreshLogsSize()
                if (file == null) {
                    Toast.makeText(
                        this, getString(R.string.settings_logs_failed),
                        Toast.LENGTH_SHORT
                    ).show()
                    return@runOnUiThread
                }
                try {
                    val uri = androidx.core.content.FileProvider.getUriForFile(
                        this, "$packageName.fileprovider", file
                    )
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(
                            Intent.EXTRA_SUBJECT,
                            getString(
                                R.string.settings_logs_share_subject,
                                BuildConfig.VERSION_NAME
                            )
                        )
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(
                        Intent.createChooser(
                            send, getString(R.string.settings_logs_share_title)
                        )
                    )
                } catch (e: Exception) {
                    AppLog.warn("Share logs failed", e, tag = TAG)
                    Toast.makeText(
                        this, getString(R.string.settings_logs_failed),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }.start()
    }

    private fun onBtGpsToggled(checked: Boolean) {
        if (!checked) {
            BluetoothGpsService.stop(this)
            refreshBtGpsStatus()
            return
        }
        val missing = BluetoothGpsService.missingPermissions(this)
        if (missing.isNotEmpty()) {
            // Wait for the permission grant before starting the service.
            btGpsCheck.isChecked = false
            requestPermissions(missing.toTypedArray(), REQUEST_BT_GPS_PERMISSIONS)
            return
        }
        startBtGps()
    }

    private fun startBtGps() {
        // Make this phone discoverable for classic Bluetooth pairing;
        // BLE advertising runs at the same time from the service.
        try {
            startActivity(
                Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                    .putExtra(android.bluetooth.BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300)
            )
        } catch (_: Exception) {}
        BluetoothGpsService.start(this)
        refreshBtGpsStatus()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_BT_GPS_PERMISSIONS &&
            BluetoothGpsService.missingPermissions(this).isEmpty()
        ) {
            if (::btGpsCheck.isInitialized) btGpsCheck.isChecked = true
            startBtGps()
        }
    }

    private fun refreshBtGpsStatus() {
        if (!::btGpsStatusLabel.isInitialized) return
        val st = BluetoothGpsState
        btGpsStatusLabel.text = when {
            st.running -> getString(
                R.string.settings_bt_gps_status_on,
                MockLocationState.formatCoord(st.latitude),
                MockLocationState.formatCoord(st.longitude),
                if (st.bleAdvertising) "on" else "off",
                if (st.sppListening) "on" else "off",
                st.connectedNames.ifEmpty { listOf("-") }.joinToString(", ")
            )
            st.lastError != null -> getString(R.string.settings_bt_gps_status_error, st.lastError)
            else -> getString(R.string.settings_bt_gps_status_off)
        }
        if (::btGpsCheck.isInitialized &&
            btGpsCheck.isChecked != BluetoothGpsService.isEnabledPref(this)
        ) {
            // Sync without re-firing the toggle handler.
            btGpsCheck.setOnCheckedChangeListener(null)
            btGpsCheck.isChecked = BluetoothGpsService.isEnabledPref(this)
            btGpsCheck.setOnCheckedChangeListener { _, checked -> onBtGpsToggled(checked) }
        }
    }

    private fun buildMapContent(content: LinearLayout) {
        // Preview first, at the top of the Map style box (like Favorite).
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_fav_preview)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        mapPreviewContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(220)
            ).apply { topMargin = dp(10) }
        }
        content.addView(mapPreviewContainer)
        updateMapPreview()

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
        mapStyleButtons.clear()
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
                styleButton(this)
                setOnClickListener {
                    setMapStyle(key)
                    updateMapPreview()
                }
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
                styleButton(this)
                setOnClickListener {
                    setMapStyle(key)
                    updateMapPreview()
                }
            }
            mapStyleButtons[key] = b
            styleRow2.addView(b)
        }
        content.addView(styleRow2)

        // Show/hide each Map button. Preview above updates immediately;
        // the real Map applies the same prefs on resume.
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_map_buttons)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        })
        for ((key, labelRes) in listOf(
            "compass" to R.string.map_button_compass,
            "zoom_in" to R.string.map_button_zoom_in,
            "zoom_out" to R.string.map_button_zoom_out,
            "current_location" to R.string.map_button_current_location,
            "favorite" to R.string.map_button_favorite,
            "history" to R.string.map_button_history,
            "postcards" to R.string.map_button_postcards
        )) {
            content.addView(CheckBox(this).apply {
                text = getString(labelRes)
                textSize = 15f
                setTextColor(getColor(R.color.text_primary))
                isChecked = MockLocationState.loadMapButtonVisible(this@SettingsActivity, key)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
                setOnCheckedChangeListener { _, checked ->
                    MockLocationState.saveMapButtonVisible(this@SettingsActivity, key, checked)
                    updateMapPreview()
                }
            })
        }
    }

    // Map preview
    private lateinit var mapPreviewContainer: LinearLayout

    private fun updateMapPreview() {
        if (!::mapPreviewContainer.isInitialized) return
        mapPreviewContainer.removeAllViews()
        val mapStyle = MockLocationState.loadMapStyle(this)
        val webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.javaScriptEnabled = true
            settings.setSupportZoom(false)
            settings.builtInZoomControls = false
            settings.displayZoomControls = false
            setBackgroundColor(getColor(R.color.bg_screen))
            setOnTouchListener { _, _ -> true }
            setClickable(false)
            setFocusable(false)
            setFocusableInTouchMode(false)
        }
        mapPreviewContainer.addView(webView)
        webView.loadDataWithBaseURL(
            "file:///android_asset/", buildMapPreviewHtml(mapStyle), "text/html", "UTF-8", null
        )
    }

    private fun buildMapPreviewHtml(style: String): String {
        // Same no-API-key tiles as the real Map (assets/map.html). Light =
        // Esri World Street Map, Dark = OSM tiles with a dark CSS filter.
        // The old CARTO basemaps URLs failed to load for Henry.
        val tileUrl = when (style) {
            "light" -> "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/{z}/{y}/{x}"
            "topo" -> "https://a.tile.opentopomap.org/{z}/{x}/{y}.png"
            "satellite" -> "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
            else -> "https://tile.openstreetmap.org/{z}/{x}/{y}.png"
        }
        val attribution = when (style) {
            "light", "satellite" -> "Tiles &copy; Esri"
            "topo" -> "&copy; OpenStreetMap contributors, SRTM | &copy; OpenTopoMap (CC-BY-SA)"
            else -> "&copy; OpenStreetMap"
        }
        val darkFilter = if (style == "dark")
            "#map .leaflet-tile-pane { filter: invert(1) hue-rotate(180deg) brightness(0.9) contrast(0.9) saturate(0.5); }"
        else ""
        fun btn(key: String, label: String): String =
            if (MockLocationState.loadMapButtonVisible(this, key))
                "<div class=\"mbtn\">$label</div>" else ""
        val leftButtons = btn("current_location", "◎") + btn("favorite", "★") +
            btn("history", "🕘") + btn("postcards", "✉️")
        val rightButtons = btn("compass", "🧭") + btn("zoom_in", "+") + btn("zoom_out", "−")
        return """
            <!DOCTYPE html>
            <html>
            <head>
                <meta charset="utf-8" />
                <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
                <style>
                    body, html { margin: 0; padding: 0; height: 100%; width: 100%; overflow: hidden; background: #1a1a1a; }
                    #map { height: 100%; width: 100%; }
                    .leaflet-container { background: #1a1a1a; font-family: system-ui; }
                    .leaflet-control-attribution { font-size: 10px; }
                    $darkFilter
                    .btncol { position: absolute; top: 10px; z-index: 1000; display: flex; flex-direction: column; gap: 8px; }
                    .btncol.left { left: 10px; }
                    .btncol.right { right: 10px; }
                    .mbtn { width: 40px; height: 40px; border-radius: 50%;
                        background: rgba(15,23,42,0.85); border: 1px solid #334155;
                        color: #f8fafc; font-size: 19px; font-weight: 600;
                        display: flex; align-items: center; justify-content: center;
                        box-shadow: 0 1px 4px rgba(0,0,0,0.4); }
                </style>
                <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css" />
            </head>
            <body>
                <div id="map"></div>
                <div class="btncol left">$leftButtons</div>
                <div class="btncol right">$rightButtons</div>
                <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
                <script>
                    var map = L.map('map', {
                        center: [35.6586, 139.7454], zoom: 13, zoomControl: false,
                        attributionControl: true, dragging: false, scrollWheelZoom: false,
                        doubleClickZoom: false, boxZoom: false, keyboard: false,
                        tap: false, touchZoom: false
                    });
                    L.tileLayer('$tileUrl', { attribution: '$attribution', maxZoom: 19 }).addTo(map);
                    var pc = {blue:'#2563eb',green:'#16a34a',red:'#dc2626',purple:'#9333ea',orange:'#ea580c',black:'#0f172a'}['${MockLocationState.loadMapPointColor(this)}'] || '#2563eb';
                    L.marker([35.6586, 139.7454], { icon: L.divIcon({ className: '', html: '<div style="width:18px;height:18px;border-radius:50%;background:' + pc + ';border:3px solid #ffffff;box-shadow:0 1px 5px rgba(0,0,0,0.45);box-sizing:border-box;"></div>', iconSize: [18,18], iconAnchor: [9,9] }) }).addTo(map);
                </script>
            </body>
            </html>
        """.trimIndent()
    }

    private lateinit var popupPreviewContainer: LinearLayout
    private val mapPointButtons = mutableMapOf<String, Button>()

    private fun buildMapPopupContent(content: LinearLayout) {
        // Preview first, at the top of the Map Popup box.
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_fav_preview)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        popupPreviewContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        content.addView(popupPreviewContainer)
        buildPopupPreview()

        // Popup size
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
        popupSizeButtons.clear()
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
                styleButton(this)
                setOnClickListener { setPopupSize(key); buildPopupPreview() }
            }
            popupSizeButtons[key] = b
            popupSizeRow.addView(b)
        }
        content.addView(popupSizeRow)

        // Map point colour (dot with white ring; no popup triangle)
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_map_point_color)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        })
        val pointRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        mapPointButtons.clear()
        val pointColors = listOf(
            "blue" to 0xFF2563EB.toInt(), "green" to 0xFF16A34A.toInt(),
            "red" to 0xFFDC2626.toInt(), "purple" to 0xFF9333EA.toInt(),
            "orange" to 0xFFEA580C.toInt(), "black" to 0xFF0F172A.toInt()
        )
        for ((key, color) in pointColors) {
            val b = Button(this).apply {
                text = "●"
                textSize = 18f
                setTextColor(color)
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    if (key != "blue") marginStart = dp(8)
                }
                styleButton(this)
                setOnClickListener {
                    MockLocationState.saveMapPointColor(this@SettingsActivity, key)
                    refreshMapPointButtons()
                    buildPopupPreview()
                }
            }
            mapPointButtons[key] = b
            pointRow.addView(b)
        }
        content.addView(pointRow)
        refreshMapPointButtons()

        // Show / hide popup parts
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_popup_show)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        })
        for ((key, labelRes) in listOf(
            "name" to R.string.popup_show_name,
            "coordinate" to R.string.popup_show_coordinate,
            "copy" to R.string.popup_show_copy,
            "favorite" to R.string.popup_show_favorite,
            "postcard" to R.string.popup_show_postcard,
            "distance" to R.string.popup_show_distance
        )) {
            content.addView(CheckBox(this).apply {
                text = getString(labelRes)
                textSize = 15f
                setTextColor(getColor(R.color.text_primary))
                isChecked = MockLocationState.loadPopupShow(this@SettingsActivity, key)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
                setOnCheckedChangeListener { _, checked ->
                    MockLocationState.savePopupShow(this@SettingsActivity, key, checked)
                    buildPopupPreview()
                }
            })
        }
    }

    private fun refreshMapPointButtons() {
        val current = MockLocationState.loadMapPointColor(this)
        for ((key, b) in mapPointButtons) styleButton(b, primary = key == current)
    }

    // Native mock of the real Map popup: same size scale, point colour,
    // and show/hide parts, so the preview matches what the Map shows.
    private fun buildPopupPreview() {
        if (!::popupPreviewContainer.isInitialized) return
        popupPreviewContainer.removeAllViews()
        val scale = when (MockLocationState.loadPopupSize(this)) {
            "small" -> 0.85f
            "large" -> 1.25f
            else -> 1f
        }
        fun show(key: String) = MockLocationState.loadPopupShow(this, key)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(dp((250 * scale).toInt()),
                ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        if (show("name")) box.addView(TextView(this).apply {
            text = "Tokyo Tower  ✕"
            textSize = 15f * scale
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        if (show("coordinate")) row.addView(TextView(this).apply {
            text = "35.658600, 139.745400"
            textSize = 13f * scale
            setTextColor(getColor(R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (show("copy")) row.addView(TextView(this).apply {
            text = "⧉"; textSize = 17f * scale
            setTextColor(getColor(R.color.text_secondary))
            setPadding(dp(8), 0, dp(4), 0)
        })
        if (show("favorite")) row.addView(TextView(this).apply {
            text = "★"; textSize = 17f * scale
            setTextColor(0xFFD97706.toInt())
            setPadding(dp(4), 0, 0, 0)
        })
        box.addView(row)
        if (show("postcard")) box.addView(TextView(this).apply {
            text = "✉️ Tokyo Tower postcard"
            textSize = 13f * scale
            setTextColor(getColor(R.color.text_secondary))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        })
        if (show("distance")) box.addView(TextView(this).apply {
            text = "Distance: 1.23km"
            textSize = 12f * scale
            setTextColor(getColor(R.color.text_secondary))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        })
        popupPreviewContainer.addView(box)
        // No triangle: the point on the Map sits under the popup box —
        // coloured dot with a white ring, same as the real Map marker.
        val pointColor = when (MockLocationState.loadMapPointColor(this)) {
            "green" -> 0xFF16A34A.toInt()
            "red" -> 0xFFDC2626.toInt()
            "purple" -> 0xFF9333EA.toInt()
            "orange" -> 0xFFEA580C.toInt()
            "black" -> 0xFF0F172A.toInt()
            else -> 0xFF2563EB.toInt()
        }
        val pointSize = dp((20 * scale).toInt())
        popupPreviewContainer.addView(View(this).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(pointColor)
                setStroke(dp(3), 0xFFFFFFFF.toInt())
            }
            layoutParams = LinearLayout.LayoutParams(pointSize, pointSize).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                topMargin = dp(8)
            }
        })
    }

    private fun buildRouteContent(content: LinearLayout) {
        // Preview first: numbered icons 1-2-3 joined by the route line,
        // exactly the size/colors used on the real map.
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_route_preview)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        routePreviewContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        content.addView(routePreviewContainer)

        fun routeHeading(res: Int) {
            content.addView(TextView(this).apply {
                text = getString(res)
                textSize = 16f
                setTextColor(getColor(R.color.text_primary))
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(24) }
            })
        }
        // Numbered icon size - / +
        routeHeading(R.string.settings_route_icon_size)
        val sizeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        fun sizeBtn(label: String, delta: Int) = Button(this).apply {
            text = label; textSize = 20f; minWidth = 0; minimumWidth = 0
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(48))
            setOnClickListener {
                MockLocationState.saveRouteIconSizeDp(this@SettingsActivity,
                    MockLocationState.loadRouteIconSizeDp(this@SettingsActivity) + delta)
                buildRoutePreview()
            }
        }
        sizeRow.addView(sizeBtn("−", -2))
        routeIconSizeLabel = TextView(this).apply {
            textSize = 16f
            gravity = android.view.Gravity.CENTER
            setTextColor(getColor(R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        sizeRow.addView(routeIconSizeLabel)
        sizeRow.addView(sizeBtn("+", 2))
        content.addView(sizeRow)

        // Icon color + line color swatches.
        fun colorRow(headingRes: Int, buttons: MutableMap<String, Button>,
                     load: () -> String, save: (String) -> Unit) {
            routeHeading(headingRes)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10) }
            }
            for (color in MockLocationState.ROUTE_COLORS) {
                val btn = Button(this).apply {
                    text = "●"
                    textSize = 20f
                    minWidth = 0; minimumWidth = 0
                    setTextColor(android.graphics.Color.parseColor(
                        MockLocationState.routeColorHex(color)))
                    layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
                        .apply { marginEnd = dp(6) }
                    setOnClickListener {
                        save(color)
                        for ((c, b) in buttons) styleButton(b, primary = c == color)
                        // Keep the swatch dot in its own color.
                        for ((c, b) in buttons) b.setTextColor(
                            android.graphics.Color.parseColor(
                                MockLocationState.routeColorHex(c)))
                        buildRoutePreview()
                    }
                }
                buttons[color] = btn
                row.addView(btn)
            }
            val current = load()
            for ((c, b) in buttons) {
                styleButton(b, primary = c == current)
                b.setTextColor(android.graphics.Color.parseColor(
                    MockLocationState.routeColorHex(c)))
            }
            content.addView(row)
        }
        colorRow(R.string.settings_route_icon_color, routeIconColorButtons,
            { MockLocationState.loadRouteIconColor(this) },
            { MockLocationState.saveRouteIconColor(this, it) })
        colorRow(R.string.settings_route_line_color, routeLineColorButtons,
            { MockLocationState.loadRouteLineColor(this) },
            { MockLocationState.saveRouteLineColor(this, it) })
        buildRoutePreview()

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

        carSpeedBtn = speedBtn { showDefaultSpeedDialog(MockLocationState.ROUTE_PROFILE_CAR) }
        content.addView(speedRow(R.string.settings_default_car_speed, carSpeedBtn))

        footSpeedBtn = speedBtn { showDefaultSpeedDialog(MockLocationState.ROUTE_PROFILE_FOOT) }
        content.addView(speedRow(R.string.settings_default_foot_speed, footSpeedBtn))

        carRandomMinBtn = speedBtn { showRandomSpeedDialog(MockLocationState.ROUTE_PROFILE_CAR, isMin = true) }
        carRandomMaxBtn = speedBtn { showRandomSpeedDialog(MockLocationState.ROUTE_PROFILE_CAR, isMin = false) }
        carRandomRow = randomRangeRow(R.string.settings_random_speed_car, carRandomMinBtn, carRandomMaxBtn)
        content.addView(carRandomRow)

        footRandomMinBtn = speedBtn { showRandomSpeedDialog(MockLocationState.ROUTE_PROFILE_FOOT, isMin = true) }
        footRandomMaxBtn = speedBtn { showRandomSpeedDialog(MockLocationState.ROUTE_PROFILE_FOOT, isMin = false) }
        footRandomRow = randomRangeRow(R.string.settings_random_speed_foot, footRandomMinBtn, footRandomMaxBtn)
        content.addView(footRandomRow)

        // ±2m drift (moved here from Map Popup)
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
        jitterHelpBtn = Button(this).apply {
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
    }

    private fun buildRoutePreview() {
        if (!::routePreviewContainer.isInitialized) return
        routePreviewContainer.removeAllViews()
        if (::routeIconSizeLabel.isInitialized) {
            routeIconSizeLabel.text =
                "${MockLocationState.loadRouteIconSizeDp(this)} dp"
        }
        val size = MockLocationState.loadRouteIconSizeDp(this)
        val iconColor = android.graphics.Color.parseColor(
            MockLocationState.routeColorHex(MockLocationState.loadRouteIconColor(this)))
        val lineColor = android.graphics.Color.parseColor(
            MockLocationState.routeColorHex(MockLocationState.loadRouteLineColor(this)))
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        for (i in 1..3) {
            if (i > 1) row.addView(View(this).apply {
                setBackgroundColor(lineColor)
                layoutParams = LinearLayout.LayoutParams(dp(56), dp(5))
            })
            row.addView(TextView(this).apply {
                text = i.toString()
                textSize = size * 0.5f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(android.graphics.Color.WHITE)
                gravity = android.view.Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(iconColor)
                    setStroke(dp(2), android.graphics.Color.WHITE)
                }
                layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
            })
        }
        routePreviewContainer.addView(row)
    }

    private fun buildFavoriteContent(content: LinearLayout) {
        // Preview first, at the top of the Favorite settings box.
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_fav_preview)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        })
        favPreviewContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        content.addView(favPreviewContainer)
        buildFavoritePreview()

        // Show postcard image on left
        favShowPostcardImageCheck = CheckBox(this).apply {
            text = getString(R.string.settings_fav_show_postcard_image)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            buttonTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.accent_green))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            setOnCheckedChangeListener { _, isChecked ->
                MockLocationState.saveFavShowPostcardImage(this@SettingsActivity, isChecked)
                refreshFavoritePreview()
            }
        }
        content.addView(favShowPostcardImageCheck)

        // Show category icon
        favShowCategoryIconCheck = CheckBox(this).apply {
            text = getString(R.string.settings_fav_show_category_icon)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            buttonTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.accent_green))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            setOnCheckedChangeListener { _, isChecked ->
                MockLocationState.saveFavShowCategoryIcon(this@SettingsActivity, isChecked)
                refreshFavoritePreview()
            }
        }
        content.addView(favShowCategoryIconCheck)

        // Spot icon mode - radio buttons
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_fav_spot_icon_mode)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        })

        val spotIconGroup = RadioGroup(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }

        val spotIconOptions = listOf(
            0 to R.string.settings_fav_spot_icon_none,
            1 to R.string.settings_fav_spot_icon_left,
            2 to R.string.settings_fav_spot_icon_background
        )

        favSpotIconModeRadios = Array(3) { _ -> RadioButton(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
            setTextColor(getColor(R.color.text_primary))
            buttonTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.accent_green))
        }}

        for ((index, pair) in spotIconOptions.withIndex()) {
            val (mode, labelRes) = pair
            val rb = favSpotIconModeRadios[mode]
            rb.text = getString(labelRes)
            rb.textSize = 15f
            rb.setOnClickListener {
                MockLocationState.saveFavSpotIconMode(this@SettingsActivity, mode)
                refreshFavoritePreview()
            }
            spotIconGroup.addView(rb)
        }
        content.addView(spotIconGroup)

    }

    // Preview uses the exact same FavoriteRowUi as Map Favorites.
    // Sample cards cover all four spot types so background mode shows
    // mushroom / flower / hidden / unknown icons behind name+coordinate.
    private lateinit var favPreviewContainer: LinearLayout
    private val previewRows = listOf(
        FavoritePlace("Tokyo Tower", 35.6586, 139.7454) to
            Postcard("preview-mushroom", "pokemon", "35.658600, 139.745400",
                35.6586, 139.7454, "Instagram", "", "mushroom", null, 0, 0, 0, "", "Tokyo Tower"),
        FavoritePlace("Shinjuku", 35.6938, 139.7034) to
            Postcard("preview-flower", "sanrio", "35.693800, 139.703400",
                35.6938, 139.7034, "Instagram", "", "flower", null, 0, 0, 0, "", "Shinjuku"),
        FavoritePlace("Akihabara", 35.6984, 139.7731) to
            Postcard("preview-hidden", "disney", "35.698400, 139.773100",
                35.6984, 139.7731, "Instagram", "", "hidden", null, 0, 0, 0, "", "Akihabara"),
        FavoritePlace("Asakusa", 35.7148, 139.7967) to
            Postcard("preview-unknown", "cat", "35.714800, 139.796700",
                35.7148, 139.7967, "Instagram", "", "unknown", null, 0, 0, 0, "", "Asakusa")
    )

    private fun buildFavoritePreview() {
        favPreviewContainer.removeAllViews()
        for ((fav, card) in previewRows) {
            favPreviewContainer.addView(
                FavoriteRowUi.buildPlaceRow(
                    this, fav, card,
                    MockLocationState.loadFavShowPostcardImage(this),
                    MockLocationState.loadFavShowCategoryIcon(this),
                    MockLocationState.loadFavSpotIconMode(this),
                    preview = true
                )
            )
        }
    }

    private fun refreshFavoritePreview() {
        buildFavoritePreview()
    }

    private lateinit var postcardPreviewContainer: LinearLayout

    private fun buildPostcardContent(content: LinearLayout) {
        // Preview first, at the top of the Postcard box: a mock card
        // showing exactly the elements ticked below.
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_fav_preview)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        postcardPreviewContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        content.addView(postcardPreviewContainer)
        buildPostcardPreview()

        content.addView(TextView(this).apply {
            text = getString(R.string.settings_postcard_show)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        })
        // Category / source / favorite badges: Hide, Left or Right.
        for ((key, labelRes) in listOf(
            "category" to R.string.postcard_show_category,
            "source" to R.string.postcard_show_source,
            "favorite" to R.string.postcard_show_favorite
        )) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
            row.addView(TextView(this).apply {
                text = getString(labelRes)
                textSize = 15f
                setTextColor(getColor(R.color.text_primary))
                layoutParams = LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            val posButtons = mutableMapOf<String, Button>()
            for ((pos, posRes) in listOf(
                "hide" to R.string.badge_pos_hide,
                "left" to R.string.badge_pos_left,
                "right" to R.string.badge_pos_right
            )) {
                val btn = Button(this).apply {
                    text = getString(posRes)
                    textSize = 13f
                    minWidth = 0
                    minimumWidth = 0
                    layoutParams = LinearLayout.LayoutParams(dp(62), dp(40))
                        .apply { marginStart = dp(6) }
                    setOnClickListener {
                        MockLocationState.savePostcardBadgePosition(
                            this@SettingsActivity, key, pos)
                        for ((p2, b2) in posButtons) styleButton(b2, primary = p2 == pos)
                        buildPostcardPreview()
                    }
                }
                posButtons[pos] = btn
                row.addView(btn)
            }
            val current = MockLocationState.loadPostcardBadgePosition(this, key)
            for ((p2, b2) in posButtons) styleButton(b2, primary = p2 == current)
            content.addView(row)
        }
        for ((key, labelRes) in listOf(
            "image" to R.string.postcard_show_image,
            "name_coordinate" to R.string.postcard_show_name_coordinate,
            "date" to R.string.postcard_show_date,
            "details" to R.string.postcard_show_details,
            "collected" to R.string.postcard_show_collected,
            "fly" to R.string.postcard_show_fly,
            "report" to R.string.postcard_show_report
        )) {
            content.addView(CheckBox(this).apply {
                text = getString(labelRes)
                textSize = 15f
                setTextColor(getColor(R.color.text_primary))
                isChecked = MockLocationState.loadPostcardShow(this@SettingsActivity, key)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
                setOnCheckedChangeListener { _, checked ->
                    MockLocationState.savePostcardShow(this@SettingsActivity, key, checked)
                    buildPostcardPreview()
                }
            })
        }

        // Categories always hidden in the Postcards grid, whatever the
        // Category filter there says.
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_postcard_always_hide)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        })
        val alwaysHide = MockLocationState.loadAlwaysHideCategories(this).toMutableSet()
        val categories = listOf(
            "cat", "dog", "bird", "frog", "rabbit", "animals", "unknown",
            "pokemon", "minions", "sanrio", "disney", "snoopy", "ghibli",
            "anime", "one-piece", "dragon-ball", "gundam", "mario",
            "kirby", "chiikawa", "doraemon", "shin-chan", "anpanman",
            "sumikko", "mofusand", "rilakkuma", "capybara", "spongebob",
            "sailor-moon", "demon-slayer", "duck", "turtle", "deer",
            "fox", "dolphin", "dinosaur", "fish", "mt-fuji", "cartoon", "mural"
        )
        for (cat in categories) {
            content.addView(CheckBox(this).apply {
                text = PostcardsActivity.topicLabelFor(cat, currentLang()) +
                    if (cat in alwaysHide) "  🚫" else ""
                textSize = 15f
                setTextColor(getColor(R.color.text_primary))
                isChecked = cat in alwaysHide
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(2) }
                setOnCheckedChangeListener { _, checked ->
                    if (checked) alwaysHide.add(cat) else alwaysHide.remove(cat)
                    MockLocationState.saveAlwaysHideCategories(
                        this@SettingsActivity, alwaysHide
                    )
                }
            })
        }
    }

    private fun buildPostcardPreview() {
        if (!::postcardPreviewContainer.isInitialized) return
        postcardPreviewContainer.removeAllViews()
        fun show(key: String) = MockLocationState.loadPostcardShow(this, key)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            layoutParams = LinearLayout.LayoutParams(dp(220),
                ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        if (show("image")) {
            val imgBox = android.widget.FrameLayout(this).apply {
                setBackgroundColor(getColor(R.color.bg_input))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(130)
                )
            }
            imgBox.addView(TextView(this).apply {
                text = "🐱"
                textSize = 54f
                gravity = android.view.Gravity.CENTER
                layoutParams = android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            })
            fun badgeStack(endSide: Boolean) = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    gravity = android.view.Gravity.TOP or
                        if (endSide) android.view.Gravity.END else android.view.Gravity.START
                }
            }
            val leftBadges = badgeStack(false)
            val rightBadges = badgeStack(true)
            fun addBadge(key: String, label: String, size: Float) {
                val pos = MockLocationState.loadPostcardBadgePosition(this, key)
                if (pos == "hide") return
                val stack = if (pos == "right") rightBadges else leftBadges
                stack.addView(TextView(this).apply {
                    text = label; textSize = size
                    if (key == "favorite") setTextColor(0xFFD97706.toInt())
                    setBackgroundResource(R.drawable.bg_chip)
                    setPadding(dp(6), dp(3), dp(6), dp(3))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { if (stack.childCount > 0) topMargin = dp(4) }
                })
            }
            addBadge("category", "🐱", 14f)
            addBadge("source", "◎", 14f)
            addBadge("favorite", "☆", 20f)
            imgBox.addView(leftBadges)
            imgBox.addView(rightBadges)
            card.addView(imgBox)
        }
        if (show("name_coordinate")) card.addView(TextView(this).apply {
            text = "Tokyo Tower"
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(getColor(R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        })
        val meta = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        if (show("date")) meta.addView(TextView(this).apply {
            text = "27-01-02"; textSize = 11f
            setTextColor(getColor(R.color.text_secondary))
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (show("details")) meta.addView(TextView(this).apply {
            text = "Details"; textSize = 11f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(getColor(R.color.text_secondary))
        })
        card.addView(meta)
        if (show("report")) card.addView(TextView(this).apply {
            text = "⚠ Report error"; textSize = 11f
            setTextColor(getColor(R.color.accent_red))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        })
        val foot = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        if (show("collected")) foot.addView(TextView(this).apply {
            text = "☐ Collected"; textSize = 12f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(getColor(R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (show("fly")) foot.addView(TextView(this).apply {
            text = "✈"; textSize = 15f
            setTextColor(getColor(R.color.text_primary))
            setBackgroundResource(R.drawable.bg_button_green)
            setPadding(dp(12), dp(4), dp(12), dp(4))
        })
        card.addView(foot)
        postcardPreviewContainer.addView(card)
    }


    // ============ JOYSTICK ============
    private lateinit var joystickIconPreviewContainer: LinearLayout
    private lateinit var joystickPanelPreviewContainer: LinearLayout
    private lateinit var joystickIconSizeLabel: TextView
    private lateinit var joystickPanelSizeLabel: TextView
    private val joystickIconButtons = mutableMapOf<String, Button>()
    private lateinit var joystickEnabledCheck: CheckBox

    private fun joystickHeading(content: LinearLayout, textRes: Int, top: Int = 24) {
        content.addView(TextView(this).apply {
            text = getString(textRes)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(top) }
        })
    }

    private fun buildJoystickContent(content: LinearLayout) {
        // 1) Floating icon preview at the top.
        joystickHeading(content, R.string.settings_joystick_icon_preview, top = 0)
        joystickIconPreviewContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        content.addView(joystickIconPreviewContainer)

        // 2) Select which icon.
        joystickHeading(content, R.string.settings_joystick_icon)
        val iconRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        for (icon in MockLocationState.JOYSTICK_ICONS) {
            val btn = Button(this).apply {
                text = icon
                textSize = 20f
                minWidth = 0
                minimumWidth = 0
                layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
                    .apply { marginEnd = dp(6) }
                setOnClickListener {
                    MockLocationState.saveJoystickIcon(this@SettingsActivity, icon)
                    styleJoystickIconButtons()
                    buildJoystickPreviews()
                }
            }
            joystickIconButtons[icon] = btn
            iconRow.addView(btn)
        }
        content.addView(iconRow)
        styleJoystickIconButtons()

        // 3) Icon size with - / + buttons.
        joystickHeading(content, R.string.settings_joystick_icon_size)
        val sizeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        fun sizeButton(label: String, delta: Int) = Button(this).apply {
            text = label
            textSize = 20f
            minWidth = 0
            minimumWidth = 0
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(48))
            setOnClickListener {
                val next = MockLocationState.loadJoystickIconSizeDp(this@SettingsActivity) + delta
                MockLocationState.saveJoystickIconSizeDp(this@SettingsActivity, next)
                buildJoystickPreviews()
            }
        }
        sizeRow.addView(sizeButton("−", -4))
        joystickIconSizeLabel = TextView(this).apply {
            textSize = 16f
            gravity = android.view.Gravity.CENTER
            setTextColor(getColor(R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        sizeRow.addView(joystickIconSizeLabel)
        sizeRow.addView(sizeButton("+", 4))
        content.addView(sizeRow)

        // 4) Joystick panel preview.
        joystickHeading(content, R.string.settings_joystick_panel_preview)
        joystickPanelPreviewContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        content.addView(joystickPanelPreviewContainer)

        // Panel size with - / + buttons.
        joystickHeading(content, R.string.settings_joystick_panel_size)
        val panelSizeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        fun panelSizeButton(label: String, delta: Int) = Button(this).apply {
            text = label
            textSize = 20f
            minWidth = 0
            minimumWidth = 0
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(48))
            setOnClickListener {
                val next = MockLocationState.loadJoystickPanelSizeDp(this@SettingsActivity) + delta
                MockLocationState.saveJoystickPanelSizeDp(this@SettingsActivity, next)
                buildJoystickPreviews()
            }
        }
        panelSizeRow.addView(panelSizeButton("−", -10))
        joystickPanelSizeLabel = TextView(this).apply {
            textSize = 16f
            gravity = android.view.Gravity.CENTER
            setTextColor(getColor(R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        panelSizeRow.addView(joystickPanelSizeLabel)
        panelSizeRow.addView(panelSizeButton("+", 10))
        content.addView(panelSizeRow)
        buildJoystickPreviews()

        joystickEnabledCheck = CheckBox(this).apply {
            text = getString(R.string.settings_joystick_enabled)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            isChecked = MockLocationState.loadJoystickEnabled(this@SettingsActivity)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(20) }
            setOnCheckedChangeListener { _, checked ->
                MockLocationState.saveJoystickEnabled(this@SettingsActivity, checked)
            }
        }
        content.addView(joystickEnabledCheck)

        // Panel elements show/hide.
        joystickHeading(content, R.string.settings_joystick_show)
        for ((key, labelRes) in listOf(
            "coordinate" to R.string.joystick_show_coordinate,
            "pad" to R.string.joystick_show_pad,
            "speed" to R.string.joystick_show_speed,
            "favorites" to R.string.joystick_show_favorites,
            "collected" to R.string.joystick_show_collected,
            "next_favorite" to R.string.joystick_show_next_favorite,
            "stop" to R.string.joystick_show_stop,
            "open_app" to R.string.joystick_show_open_app
        )) {
            content.addView(CheckBox(this).apply {
                text = getString(labelRes)
                textSize = 15f
                setTextColor(getColor(R.color.text_primary))
                isChecked = MockLocationState.loadJoystickShow(this@SettingsActivity, key)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
                setOnCheckedChangeListener { _, checked ->
                    MockLocationState.saveJoystickShow(this@SettingsActivity, key, checked)
                    buildJoystickPreviews()
                }
            })
        }
    }

    private fun styleJoystickIconButtons() {
        val current = MockLocationState.loadJoystickIcon(this)
        for ((icon, btn) in joystickIconButtons) {
            styleButton(btn, primary = icon == current)
        }
    }

    private fun buildJoystickPreviews() {
        if (::joystickIconPreviewContainer.isInitialized) {
            joystickIconPreviewContainer.removeAllViews()
            joystickIconPreviewContainer.addView(
                JoystickOverlay.buildFloatingIconPreview(this))
        }
        if (::joystickIconSizeLabel.isInitialized) {
            joystickIconSizeLabel.text =
                "${MockLocationState.loadJoystickIconSizeDp(this)} dp"
        }
        if (::joystickPanelSizeLabel.isInitialized) {
            joystickPanelSizeLabel.text =
                "${MockLocationState.loadJoystickPanelSizeDp(this)} dp"
        }
        if (::joystickPanelPreviewContainer.isInitialized) {
            joystickPanelPreviewContainer.removeAllViews()
            joystickPanelPreviewContainer.addView(
                JoystickOverlay.buildPanelPreview(this))
        }
    }

    // ============ REFRESH & HELPERS ============

    private fun refresh() {
        refreshBtGpsStatus()
        refreshLogsSize()
        // General
        val lang = currentLang()
        for ((code, b) in langButtons) styleButton(b, primary = code == lang)

        // Map
        val style = MockLocationState.loadMapStyle(this)
        for ((key, b) in mapStyleButtons) styleButton(b, primary = key == style)

        // Map Popup
        val popupSize = MockLocationState.loadPopupSize(this)
        for ((key, b) in popupSizeButtons) styleButton(b, primary = key == popupSize)
        val launchPage = MockLocationState.loadLaunchPage(this)
        for ((key, b) in launchPageButtons) styleButton(b, primary = key == launchPage)
        if (::jitterCheck.isInitialized) {
            jitterCheck.isChecked = MockLocationState.loadJitterEnabled(this)
        }

        // Route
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

        // Joystick
        if (::joystickEnabledCheck.isInitialized) {
            joystickEnabledCheck.isChecked =
                MockLocationState.loadJoystickEnabled(this)
            styleJoystickIconButtons()
            buildJoystickPreviews()
        }

        // Favorite page
        if (::favShowPostcardImageCheck.isInitialized) {
            favShowPostcardImageCheck.isChecked = MockLocationState.loadFavShowPostcardImage(this)
        }
        if (::favShowCategoryIconCheck.isInitialized) {
            favShowCategoryIconCheck.isChecked = MockLocationState.loadFavShowCategoryIcon(this)
        }
        if (::favSpotIconModeRadios.isInitialized) {
            val mode = MockLocationState.loadFavSpotIconMode(this)
            for (i in favSpotIconModeRadios.indices) {
                favSpotIconModeRadios[i].isChecked = (i == mode)
            }
        }
        if (::favPreviewContainer.isInitialized) {
            refreshFavoritePreview()
        }

        // Google
        if (::googleLabel.isInitialized) {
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
        }
    }

    // ============ ACTIONS ============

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

    private fun onGoogleButton() {
        val token = prefs.getString("token", null)
        if (token == null) {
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

    /** Push local settings to server. */
    private fun pushState() {
        val token = prefs.getString("token", null) ?: return
        val body = JSONObject().apply {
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
                conn.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
                conn.responseCode
                conn.disconnect()
            } catch (e: Exception) {
                AppLog.info("State push failed: ${e.message}", tag = TAG)
            }
        }.start()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}