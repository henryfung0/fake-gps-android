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
 * Second row: General | Map | Map Popup | Route | Favorite | Postcard | Google (settings categories)
 */
class SettingsActivity : Activity() {

    companion object {
        private const val TAG = "SettingsActivity"
        private const val BASE = "https://henrypc.vercel.app"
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
        POSTCARD(R.string.settings_category_postcard, "📮")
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

    // UI state
    private var uiLang: String = Loc.DEFAULT
    private val langButtons = mutableMapOf<String, Button>()
    private val mapStyleButtons = mutableMapOf<String, Button>()
    private val popupSizeButtons = mutableMapOf<String, Button>()
    private val launchPageButtons = mutableMapOf<String, Button>()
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
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }

        for (subTab in SubTab.values()) {
            val btn = Button(this).apply {
                text = getString(subTab.titleRes)
                textSize = 12f
                layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
                isAllCaps = false
                minHeight = 0
                setOnClickListener { selectSubTab(subTab) }
            }
            subTabButtons[subTab] = btn
            subTabBar!!.addView(btn)
        }
        root.addView(subTabBar!!)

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
    }

    private fun buildMapContent(content: LinearLayout) {
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_map_style)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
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

        // Map preview section
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_fav_preview)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        })

        mapPreviewContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(200)
            ).apply { topMargin = dp(10) }
        }
        content.addView(mapPreviewContainer)

        // Build initial map preview
        updateMapPreview()
    }

    // Map preview
    private lateinit var mapPreviewContainer: LinearLayout

    private fun updateMapPreview() {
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

        val mapHtml = buildMapPreviewHtml(mapStyle)
        webView.loadDataWithBaseURL("file:///android_asset/", mapHtml, "text/html", "UTF-8", null)
    }

    private fun buildMapPreviewHtml(style: String): String {
        val tileUrl = when (style) {
            "osm" -> "https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
            "light" -> "https://{s}.basemaps.cartocdn.com/light_all/{z}/{x}/{y}{r}.png"
            "dark" -> "https://{s}.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}{r}.png"
            "topo" -> "https://{s}.tile.opentopomap.org/{z}/{x}/{y}.png"
            "satellite" -> "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
            else -> "https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
        }

        val attribution = when (style) {
            "osm" -> "&copy; <a href=\"https://www.openstreetmap.org/copyright\">OpenStreetMap</a> contributors"
            "light", "dark" -> "&copy; <a href=\"https://www.openstreetmap.org/copyright\">OpenStreetMap</a> contributors &copy; <a href=\"https://carto.com/attributions\">CARTO</a>"
            "topo" -> "&copy; <a href=\"https://www.openstreetmap.org/copyright\">OpenStreetMap</a> contributors &copy; <a href=\"https://opentopomap.org\">OpenTopoMap</a>"
            "satellite" -> "Tiles &copy; <a href=\"https://www.esri.com/\">Esri</a>"
            else -> "&copy; <a href=\"https://www.openstreetmap.org/copyright\">OpenStreetMap</a> contributors"
        }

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
                </style>
                <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css" />
            </head>
            <body>
                <div id="map"></div>
                <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
                <script>
                    var map = L.map('map', {
                        center: [35.6586, 139.7454],
                        zoom: 13,
                        zoomControl: false,
                        attributionControl: true,
                        dragging: false,
                        scrollWheelZoom: false,
                        doubleClickZoom: false,
                        boxZoom: false,
                        keyboard: false,
                        tap: false,
                        touchZoom: false
                    });
                    L.tileLayer('$tileUrl', {
                        attribution: '$attribution',
                        maxZoom: 19,
                        subdomains: 'abc'
                    }).addTo(map);
                    L.marker([35.6586, 139.7454]).addTo(map)
                        .bindPopup('Tokyo, Japan').openPopup();
                </script>
            </body>
            </html>
        """.trimIndent()
    }

    private fun buildMapPopupContent(content: LinearLayout) {
        // Popup size
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_popup_size)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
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
                setOnClickListener { setPopupSize(key) }
            }
            popupSizeButtons[key] = b
            popupSizeRow.addView(b)
        }
        content.addView(popupSizeRow)

        // Jitter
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

    private fun buildRouteContent(content: LinearLayout) {
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_route_speed)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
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
    }

    private fun buildFavoriteContent(content: LinearLayout) {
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

        // ===== PREVIEW SECTION =====
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_fav_preview)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        })

        favPreviewContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        content.addView(favPreviewContainer)

        // Build initial preview
        buildFavoritePreview()
    }

    // Preview data matching FavoritesActivity row structure
    private lateinit var favPreviewContainer: LinearLayout
    private val previewFavorites = listOf(
        FavoritePlace("Tokyo Tower", 35.6586, 139.7454),
        FavoritePlace("Shinjuku", 35.6938, 139.7034),
        FavoritePlace("Akihabara", 35.6984, 139.7731)
    )

    // Mock postcards for preview (matching postcard spot types for spot icons)
    private val previewPostcards = mapOf(
        0 to Postcard("p1", "pokemon", "35.6586, 139.7454", 35.6586, 139.7454, "Instagram", "", "pokemon", "img1.jpg", 0, 0, 0, ""),
        1 to Postcard("p2", "sanrio", "35.6938, 139.7034", 35.6938, 139.7034, "Instagram", "", "sanrio", "img2.jpg", 1, 0, 0, ""),
        2 to Postcard("p3", "disney", "35.6984, 139.7731", 35.6984, 139.7731, "Instagram", "", "disney", "img3.jpg", 2, 0, 0, "")
    )

    private fun buildFavoritePreview() {
        favPreviewContainer.removeAllViews()
        for (i in previewFavorites.indices) {
            val fav = previewFavorites[i]
            val card = previewPostcards[i]!!
            favPreviewContainer.addView(buildPreviewRow(fav, card))
        }
    }

    private fun refreshFavoritePreview() {
        // Rebuild preview with current settings
        buildFavoritePreview()
    }

    private fun buildPreviewRow(fav: FavoritePlace, card: Postcard): LinearLayout {
        val showPostcardImage = MockLocationState.loadFavShowPostcardImage(this)
        val showCategoryIcon = MockLocationState.loadFavShowCategoryIcon(this)
        val spotIconMode = MockLocationState.loadFavSpotIconMode(this)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(8), dp(10))
            setBackgroundResource(R.drawable.bg_card)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (showCategoryIcon) {
            top.addView(iconChip(topicIcon(card.topic)))
        }
        if (spotIconMode != 0) {
            val spotIconView = when (spotIconMode) {
                1 -> iconChip(spotIcon(card.spot))
                2 -> spotIconBackground(card)
                else -> null
            }
            spotIconView?.let {
                if (spotIconMode == 1) {
                    (it.layoutParams as LinearLayout.LayoutParams).marginStart = dp(4)
                }
                top.addView(it)
            }
        }
        val name = TextView(this).apply {
            text = fav.name
            textSize = 15f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (showCategoryIcon || spotIconMode != 0) marginStart = dp(6)
            }
        }
        top.addView(name)
        val coord = TextView(this).apply {
            text = MockLocationState.formatCoord(fav.latitude) + ", " + MockLocationState.formatCoord(fav.longitude)
            textSize = 12f
            setTextColor(getColor(R.color.text_secondary))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        }
        info.addView(top)
        info.addView(coord)
        if (showPostcardImage) {
            row.addView(thumbnail(card))
        }
        row.addView(info)
        // Add disabled edit/remove buttons for visual parity
        val edit = ImageButton(this).apply {
            setImageResource(R.drawable.ic_edit)
            setColorFilter(getColor(R.color.text_secondary))
            setBackgroundResource(R.drawable.bg_button_secondary)
            setAlpha(0.4f)
            setEnabled(false)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginStart = dp(6) }
        }
        val remove = Button(this).apply {
            text = "✕"
            textSize = 14f
            setTextColor(getColor(R.color.text_secondary))
            setBackgroundResource(R.drawable.bg_button_secondary)
            setAlpha(0.4f)
            setEnabled(false)
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(12), 0, dp(12), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(36)
            ).apply { marginStart = dp(6) }
        }
        row.addView(edit)
        row.addView(remove)
        return row
    }

    private fun thumbnail(card: Postcard): FrameLayout {
        val box = FrameLayout(this).apply {
            setBackgroundResource(R.drawable.bg_thumb)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(10) }
        }
        val placeholder = ImageView(this).apply {
            setImageResource(R.drawable.ic_pin)
            setColorFilter(getColor(R.color.text_secondary))
            layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
        }
        box.addView(placeholder)
        if (PostcardImages.url(card) != null) {
            val key = PostcardImages.cacheKey(card)
            val image = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                visibility = View.GONE
                tag = key
            }
            box.addView(image)
            val cached = PostcardImages.cached(card)
            if (cached != null) {
                image.setImageBitmap(cached)
                image.visibility = View.VISIBLE
                placeholder.visibility = View.GONE
            }
        }
        return box
    }

    private fun topicIcon(topic: String): View {
        val res = PostcardsActivity.topicDrawableFor(topic)
        if (res != null) {
            return ImageView(this).apply {
                setImageResource(res)
                layoutParams = FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER)
            }
        }
        return emojiText(PostcardsActivity.topicEmojiFor(topic))
    }

    private fun spotIcon(spot: String): View = when (spot) {
        "mushroom" -> emojiText("🍄")
        "flower" -> emojiText("🌸")
        "hidden" -> ImageView(this).apply {
            setImageResource(R.drawable.ic_detector)
            layoutParams = FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER)
        }
        else -> emojiText("❓")
    }

    private fun spotIconBackground(card: Postcard): FrameLayout {
        val box = FrameLayout(this).apply {
            setBackgroundResource(R.drawable.bg_thumb)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(10) }
        }
        val placeholder = ImageView(this).apply {
            setImageResource(R.drawable.ic_pin)
            setColorFilter(getColor(R.color.text_secondary))
            layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
        }
        box.addView(placeholder)
        if (PostcardImages.url(card) != null) {
            val key = PostcardImages.cacheKey(card)
            val image = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                visibility = View.GONE
                tag = key
            }
            box.addView(image)
            val cached = PostcardImages.cached(card)
            if (cached != null) {
                image.setImageBitmap(cached)
                image.visibility = View.VISIBLE
                placeholder.visibility = View.GONE
            }
        }
        return box
    }

    private fun emojiText(emoji: String): TextView = TextView(this).apply {
        text = emoji
        textSize = 12f
        includeFontPadding = false
        gravity = Gravity.CENTER
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        )
    }

    private fun iconChip(child: View): FrameLayout = FrameLayout(this).apply {
        setBackgroundResource(R.drawable.bg_chip)
        setPadding(dp(4), dp(4), dp(4), dp(4))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        addView(child)
    }

    private fun buildPostcardContent(content: LinearLayout) {
        content.addView(TextView(this).apply {
            text = "Postcard settings coming soon..."
            textSize = 16f
            setTextColor(getColor(R.color.text_secondary))
            gravity = android.view.Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        })

        content.addView(TextView(this).apply {
            text = "Planned features:"
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        })

        val items = listOf(
            "Postcard image loading options",
            "Auto-refresh interval",
            "Notification preferences",
            "Sync options"
        )
        for (item in items) {
            content.addView(TextView(this).apply {
                text = "• $item"
                textSize = 14f
                setTextColor(getColor(R.color.text_secondary))
                setPadding(0, dp(8), 0, 0)
            })
        }
    }

    // ============ REFRESH & HELPERS ============

    private fun refresh() {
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