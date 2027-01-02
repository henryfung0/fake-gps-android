package com.example.fakegps

import android.Manifest
import com.example.fakegps.JoystickOverlay
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.AppOpsManager
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.net.Uri
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.AutoCompleteTextView
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Filter
import android.widget.Filterable
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

class MainActivity : Activity() {

    companion object {
        private const val TAG = "MainActivity"
        private const val REQUEST_PERMISSIONS = 2001
        private const val SEARCH_TIMEOUT_MS = 8000
        @Volatile
        private var updateCheckStarted: Boolean = false
        const val EXTRA_FLY_LAT = "fly_lat"
        const val EXTRA_FLY_LNG = "fly_lng"
    }

    private lateinit var mapTabBtn: Button
    private lateinit var errorBanner: LinearLayout
    private lateinit var errorText: TextView
    private lateinit var errorDevOptionsBtn: Button
    private lateinit var toggleBtn: Button
    private lateinit var routeBtn: Button
    private lateinit var searchInput: AutoCompleteTextView
    private lateinit var clearInputBtn: ImageButton
    private lateinit var searchBtn: Button
    private lateinit var mapWebView: WebView
    private lateinit var centerMapBtn: Button
    private lateinit var favLeftBtn: Button
    private lateinit var historyLeftBtn: Button
    private lateinit var postcardMapBtn: Button
    private lateinit var postcardMapPanel: LinearLayout
    private lateinit var postcardMapStatus: TextView
    private val postcardSpotBoxes = mutableMapOf<String, CheckBox>()
    private var postcardBounds: DoubleArray? = null // north, south, east, west
    private var postcardZoom: Double = 0.0
    private lateinit var routePanel: LinearLayout
    private lateinit var routeGenBtn: Button
    private lateinit var routeSpeedBtn: Button
    private lateinit var routeMotionBtn: Button
    private lateinit var routeRepeatRow: LinearLayout
    private lateinit var routeRepeatMinusBtn: Button
    private lateinit var routeRepeatCount: TextView
    private lateinit var routeRepeatPlusBtn: Button
    private lateinit var routeSaveBtn: Button
    private lateinit var joystickCheckBox: CheckBox

    private var selectedLat: Double = MockStatus.DEFAULT_LAT
    private var selectedLng: Double = MockStatus.DEFAULT_LNG
    private var mapReady: Boolean = false
    private var pendingInstallApk: File? = null
    private var uiLang: String = Loc.DEFAULT
    private var mapStyle: String = MockLocationState.DEFAULT_MAP_STYLE
    private var popupSize: String = MockLocationState.DEFAULT_POPUP_SIZE
    private var popupLat: Double = MockStatus.DEFAULT_LAT
    private var popupLng: Double = MockStatus.DEFAULT_LNG
    private var popupToken: Int = 0
    private var inputDirty: Boolean = false
    private var updatingInput: Boolean = false
    private val searchHandler = Handler(Looper.getMainLooper())
    private var pendingSuggestionSearch: Runnable? = null
    private var searchRequestSeq: Int = 0
    private var suggestions: List<SearchSuggestion> = emptyList()
    private var visibleSuggestions: List<SearchSuggestion> = emptyList()
    private var routeMode: Boolean = false
    private val routeWaypoints = mutableListOf<GeoPoint>()
    private var routePoints: List<GeoPoint> = emptyList()
    private var routeProfile: String = MockLocationState.ROUTE_PROFILE_CAR
    private var routeSpeedKmh: Int = 30
    private var routeMotion: String = MockLocationState.ROUTE_MOTION_ONE_WAY
    private var routeRepeats: Int = 1
    private var routeRandomThisSession: Boolean? = null
    private var routeFetchSeq: Int = 0
    private var routeFetching: Boolean = false

    private val suggestionAdapter = object : BaseAdapter(), Filterable {
        override fun getCount(): Int = visibleSuggestions.size
        override fun getItem(position: Int): Any = visibleSuggestions[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView
                ?: layoutInflater.inflate(R.layout.item_search_suggestion, parent, false)
            view.findViewById<TextView>(R.id.suggestionText).text = visibleSuggestions[position].name
            return view
        }

        override fun getFilter(): Filter = object : Filter() {
            // Suggestions come from the remote fetch; keep the built-in
            // filter inert so it never silently drops results.
            override fun performFiltering(constraint: CharSequence?): FilterResults =
                FilterResults().apply { count = 0 }

            override fun publishResults(constraint: CharSequence?, results: FilterResults?) {}

            override fun convertResultToString(resultValue: Any?): CharSequence =
                (resultValue as? SearchSuggestion)?.name ?: ""
        }
    }

    private val statusListener: (MockStatus) -> Unit = { status ->
        runOnUiThread { renderStatus(status) }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Loc.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (shouldOpenPostcardsOnLaunch(savedInstanceState)) {
            startActivity(Intent(this, PostcardsActivity::class.java))
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
            finish()
            return
        }
        uiLang = Loc.currentLang(this)
        setContentView(R.layout.activity_main)

        bindViews()
        restoreInitialState()
        setupWebView()
        setupListeners()
        handleFlyIntent(intent)
        requestNeededPermissions()
        maybeCheckForUpdates(savedInstanceState)
        if (MockLocationState.status.isRunning) {
            MockLocationService.updateLocation(
                this, selectedLat, selectedLng, MockLocationState.loadJitterEnabled(this)
            )
        }
    }

    private fun shouldOpenPostcardsOnLaunch(savedInstanceState: Bundle?): Boolean {
        if (savedInstanceState != null) return false
        val launchIntent = intent ?: return false
        if (launchIntent.action != Intent.ACTION_MAIN) return false
        if (!launchIntent.hasCategory(Intent.CATEGORY_LAUNCHER)) return false
        return MockLocationState.loadLaunchPage(this) == MockLocationState.LAUNCH_PAGE_POSTCARDS
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleFlyIntent(intent)
    }

    /** Postcard "Fly there": fill coordinate + move map, ready for the user
     *  to press Start mocking. Never starts/updates mocking by itself. */
    private fun handleFlyIntent(intent: Intent?) {
        if (intent == null || !intent.hasExtra(EXTRA_FLY_LAT)) return
        val lat = intent.getDoubleExtra(EXTRA_FLY_LAT, Double.NaN)
        val lng = intent.getDoubleExtra(EXTRA_FLY_LNG, Double.NaN)
        intent.removeExtra(EXTRA_FLY_LAT); intent.removeExtra(EXTRA_FLY_LNG)
        if (!MockLocationState.isValidCoordinate(lat, lng)) return
        selectLocation(lat, lng, moveMap = true, zoom = 15, updateRunning = false)
        showLocationPopup(lat, lng, selectedLat, selectedLng)
        MockLocationState.recordRecentCoordinate(this, "", lat, lng)
        Toast.makeText(
            this, R.string.toast_coordinate_ready, Toast.LENGTH_LONG
        ).show()
    }

    override fun onStart() {
        super.onStart()
        MockLocationState.addListener(statusListener)
    }

    override fun onStop() {
        MockLocationState.removeListener(statusListener)
        super.onStop()
    }

    override fun onDestroy() {
        searchHandler.removeCallbacksAndMessages(null)
        if (::mapWebView.isInitialized) {
            mapWebView.stopLoading()
            mapWebView.removeJavascriptInterface("AndroidBridge")
            mapWebView.destroy()
        }
        super.onDestroy()
    }

    private fun bindViews() {
        mapTabBtn = findViewById(R.id.mapTabBtn)
        errorBanner = findViewById(R.id.errorBanner)
        errorText = findViewById(R.id.errorText)
        errorDevOptionsBtn = findViewById(R.id.errorDevOptionsBtn)
        searchInput = findViewById(R.id.searchInput)
        clearInputBtn = findViewById(R.id.clearInputBtn)
        searchBtn = findViewById(R.id.searchBtn)
        mapWebView = findViewById(R.id.mapWebView)
        toggleBtn = findViewById(R.id.toggleBtn)
        routeBtn = findViewById(R.id.routeBtn)
        centerMapBtn = findViewById(R.id.centerMapBtn)
        favLeftBtn = findViewById(R.id.favLeftBtn)
        historyLeftBtn = findViewById(R.id.historyLeftBtn)
        postcardMapBtn = findViewById(R.id.postcardMapBtn)
        postcardMapPanel = findViewById(R.id.postcardMapPanel)
        postcardMapStatus = findViewById(R.id.postcardMapStatus)
        postcardSpotBoxes["mushroom"] = findViewById(R.id.postcardSpotMushroom)
        postcardSpotBoxes["flower"] = findViewById(R.id.postcardSpotFlower)
        postcardSpotBoxes["hidden"] = findViewById(R.id.postcardSpotHidden)
        postcardSpotBoxes["unknown"] = findViewById(R.id.postcardSpotUnknown)
        restorePostcardMapSpots()
        routePanel = findViewById(R.id.routePanel)
        routeGenBtn = findViewById(R.id.routeGenBtn)
        routeSpeedBtn = findViewById(R.id.routeSpeedBtn)
        routeMotionBtn = findViewById(R.id.routeMotionBtn)
        routeRepeatRow = findViewById(R.id.routeRepeatRow)
        routeRepeatMinusBtn = findViewById(R.id.routeRepeatMinusBtn)
        routeRepeatCount = findViewById(R.id.routeRepeatCount)
        routeRepeatPlusBtn = findViewById(R.id.routeRepeatPlusBtn)
        routeSaveBtn = findViewById(R.id.routeSaveBtn)
        joystickCheckBox = findViewById(R.id.joystickCheckBox)
        styleMapTab(true)
    }

    private fun restoreInitialState() {
        val last = MockLocationState.loadLastLocation(this)
        val current = MockLocationState.status
        selectedLat = if (current.isRunning) current.latitude else last.latitude
        selectedLng = if (current.isRunning) current.longitude else last.longitude
        updateCoordInputs(selectedLat, selectedLng)
        mapStyle = MockLocationState.loadMapStyle(this)
        popupSize = MockLocationState.loadPopupSize(this)
        routeSpeedKmh = MockLocationState.loadRouteSpeedKmh(this)

        updateRouteUi()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        mapWebView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            userAgentString = "FakeGPSAndroid/1.0"
        }
        mapWebView.webChromeClient = WebChromeClient()
        mapWebView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val payload = JSONObject()
                    .put("lang", Loc.currentLang(this@MainActivity))
                    .put("hint", getString(R.string.map_hint))
                    .put("offlineTitle", getString(R.string.map_offline_title))
                    .put("offlineBody", getString(R.string.map_offline_body))
                mapWebView.evaluateJavascript("setLang($payload);", null)
                mapWebView.evaluateJavascript("setMapStyle('$mapStyle');", null)
                applyMapButtonVisibility()
                mapWebView.evaluateJavascript("setPopupSize('$popupSize');", null)
                applyPopupSettings()
                applyRouteStyle()
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == false &&
                    request.url?.toString()?.contains("leaflet@1.9.4") == true
                ) {
                    runOnUiThread {
                        mapWebView.evaluateJavascript("showOffline();", null)
                    }
                }
            }
        }
        mapWebView.addJavascriptInterface(MapBridge(), "AndroidBridge")
        mapWebView.loadUrl("file:///android_asset/map.html")
    }

    private fun setupListeners() {
        searchBtn.setOnClickListener { submitInput() }
        searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                submitInput()
                true
            } else {
                false
            }
        }
        searchInput.setAdapter(suggestionAdapter)
        searchInput.setDropDownBackgroundResource(R.drawable.bg_search_dropdown)
        searchInput.threshold = 1
        searchInput.setOnItemClickListener { _, _, position, _ ->
            val picked = suggestions.getOrNull(position) ?: return@setOnItemClickListener
            showSuggestion(picked)
        }
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                updateClearButton()
                if (updatingInput) return
                inputDirty = true
                val query = s?.toString()?.trim().orEmpty()
                cancelPendingSuggestionSearch()
                searchInput.dismissDropDown()
                visibleSuggestions = emptyList()
                suggestionAdapter.notifyDataSetChanged()
                if (query.length >= 2 && parseCoordinateText(query) == null) {
                    scheduleSuggestionSearch(query)
                }
            }
        })
        clearInputBtn.setOnClickListener {
            searchInput.setText("")
            inputDirty = false
            updateClearButton()
        }
        updateClearButton()

        routeBtn.setOnClickListener { toggleRouteMode() }
        routeGenBtn.setOnClickListener {
            val nextProfile = if (routePoints.size < 2) {
                MockLocationState.ROUTE_PROFILE_CAR
            } else if (routeProfile == MockLocationState.ROUTE_PROFILE_CAR) {
                MockLocationState.ROUTE_PROFILE_FOOT
            } else {
                MockLocationState.ROUTE_PROFILE_CAR
            }
            routeProfile = nextProfile
            updateRouteUi()
            generateRouteForProfile(nextProfile)
        }
        routeSpeedBtn.setOnClickListener { showRouteSpeedDialog() }
        routeMotionBtn.setOnClickListener { cycleRouteMotion() }
        routeRepeatMinusBtn.setOnClickListener { changeRouteRepeats(-1) }
        routeRepeatPlusBtn.setOnClickListener { changeRouteRepeats(1) }
        routeSaveBtn.setOnClickListener { showSaveRouteDialog() }

        centerMapBtn.setOnClickListener {
            selectLocation(selectedLat, selectedLng, moveMap = true, zoom = 15)
        }

        favLeftBtn.setOnClickListener {
            startActivity(Intent(this, FavoritesActivity::class.java))
        }

        historyLeftBtn.setOnClickListener {
            startActivity(Intent(this, HistoryActivity::class.java))
        }

        postcardMapBtn.setOnClickListener {
            val open = postcardMapPanel.visibility != View.VISIBLE
            postcardMapPanel.visibility = if (open) View.VISIBLE else View.GONE
            if (open) ensurePostcardsForMap()
        }
        for ((spot, box) in postcardSpotBoxes) {
            box.setOnCheckedChangeListener { _, _ ->
                savePostcardMapSpots()
                ensurePostcardsForMap()
            }
        }

        toggleBtn.setOnClickListener {
            if (MockLocationState.status.isRunning) {
                MockLocationService.stop(this)
            } else {
                if (!isMockLocationAllowed()) {
                    showMockLocationDialog()
                    return@setOnClickListener
                }
                if (routeMode) {
                    startRouteMocking()
                } else {
                    val parsed = if (inputDirty) parseCoordInput() else null
                    val lat = parsed?.first ?: selectedLat
                    val lng = parsed?.second ?: selectedLng
                    if (!MockLocationState.isValidCoordinate(lat, lng)) {
                        Toast.makeText(this, R.string.error_invalid_coords, Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    selectedLat = lat
                    selectedLng = lng
                    MockLocationState.saveLastLocation(this, lat, lng)
                    MockLocationState.recordRecentCoordinate(this, "", lat, lng)
                    MockLocationState.update { it.copy(errorResId = null) }
                    hideLocationPopup()
                    MockLocationService.start(
                        this, lat, lng, MockLocationState.loadJitterEnabled(this)
                    )
                    if (joystickCheckBox.isChecked) {
                        enableJoystickOverlay()
                    }
                    maybePromptOverlayPermission()
                }
            }
        }

        findViewById<Button>(R.id.postcardsTabBtn).setOnClickListener {
            TabSwitch.to(this, PostcardsActivity::class.java)
        }
        findViewById<Button>(R.id.settingsTabBtn).setOnClickListener {
            TabSwitch.to(this, SettingsActivity::class.java)
        }
        errorDevOptionsBtn.setOnClickListener { openDeveloperOptions() }
        joystickCheckBox.setOnCheckedChangeListener { _, isChecked ->
            saveJoystickPreference(isChecked)
            if (isChecked) {
                enableJoystickOverlay()
            } else {
                disableJoystickOverlay()
            }
        }
    }

    private fun enableJoystickOverlay() {
        if (!MockLocationState.status.isRunning) {
            return
        }
        if (!JoystickOverlay.canShow(this)) {
            joystickCheckBox.isChecked = false
            saveJoystickPreference(false)
            showOverlayPermissionDialog()
            return
        }
        val intent = Intent(this, MockLocationService::class.java).apply {
            action = MockLocationService.ACTION_SHOW_OVERLAY
        }
        startService(intent)
    }

    private fun disableJoystickOverlay() {
        // Always send hide: status.isRunning can be stale, and the
        // service hides + stops itself if it was not mocking.
        val intent = Intent(this, MockLocationService::class.java).apply {
            action = MockLocationService.ACTION_HIDE_OVERLAY
        }
        startService(intent)
    }

    private fun saveJoystickPreference(enabled: Boolean) {
        getSharedPreferences("fake_gps_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("joystick_enabled", enabled)
            .apply()
    }

    private fun loadJoystickPreference(): Boolean {
        return getSharedPreferences("fake_gps_prefs", Context.MODE_PRIVATE)
            .getBoolean("joystick_enabled", false)
    }

    private fun showOverlayPermissionDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.overlay_permission_title)
            .setMessage(R.string.overlay_permission_message)
            .setPositiveButton(R.string.overlay_permission_open) { _, _ ->
                val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                startActivity(intent)
            }
            .setNegativeButton(R.string.overlay_permission_later, null)
            .show()
    }


    // --- Postcards on map -------------------------------------------------
    // Toggle under History expands a black box; ticked spot types show as
    // image markers for postcards inside the visible map area. Tapping an
    // image moves the location pin/arrow to that postcard's coordinate.

    private fun restorePostcardMapSpots() {
        val saved = getSharedPreferences("map_postcards", Context.MODE_PRIVATE)
            .getStringSet("spots", setOf("mushroom")) ?: setOf("mushroom")
        for ((spot, box) in postcardSpotBoxes) box.isChecked = spot in saved
    }

    private fun savePostcardMapSpots() {
        val spots = postcardSpotBoxes.filterValues { it.isChecked }.keys
        getSharedPreferences("map_postcards", Context.MODE_PRIVATE)
            .edit().putStringSet("spots", spots).apply()
    }

    private fun selectedPostcardSpots(): Set<String> =
        postcardSpotBoxes.filterValues { it.isChecked }.keys

    private fun ensurePostcardsForMap() {
        if (selectedPostcardSpots().isEmpty()) {
            postcardMapStatus.text = getString(R.string.postcard_map_off)
            if (mapReady) mapWebView.evaluateJavascript("setPostcards([]);", null)
            return
        }
        if (PostcardsStore.cards == null) {
            postcardMapStatus.text = getString(R.string.postcard_map_loading)
        }
        PostcardsLoader.loadAsync { ok, _ ->
            if (!ok) {
                postcardMapStatus.text = getString(R.string.postcard_map_failed)
                return@loadAsync
            }
            if (mapReady) {
                mapWebView.evaluateJavascript("requestPostcardBounds();", null)
            }
            refreshPostcardMarkers()
        }
    }

    private fun refreshPostcardMarkers() {
        if (!mapReady) return
        val spots = selectedPostcardSpots()
        if (spots.isEmpty()) {
            mapWebView.evaluateJavascript("setPostcards([]);", null)
            return
        }
        val cards = PostcardsStore.cards ?: return
        val b = postcardBounds
        if (b == null) {
            mapWebView.evaluateJavascript("requestPostcardBounds();", null)
            return
        }
        val (north, south, east, west) = listOf(b[0], b[1], b[2], b[3])
        val centerLat = (north + south) / 2
        val centerLng = (east + west) / 2
        // Only the visible area, nearest first, capped so a zoomed-out map
        // cannot spawn thousands of image markers.
        val visible = cards.asSequence()
            .filter { card ->
                val lat = card.latitude; val lng = card.longitude
                lat != null && lng != null &&
                    (if (card.spot in spots) true else "unknown" in spots && card.spot !in
                        setOf("mushroom", "flower", "hidden")) &&
                    lat in south..north && lng in west..east
            }
            .sortedBy { card ->
                val dLat = (card.latitude ?: 0.0) - centerLat
                val dLng = (card.longitude ?: 0.0) - centerLng
                dLat * dLat + dLng * dLng
            }
            .take(150)
            .toList()
        val arr = JSONArray()
        for (card in visible) {
            val img = card.img
            val url: String
            val fallback: String
            if (!img.isNullOrEmpty()) {
                url = when {
                    img.startsWith("http") -> img
                    img.startsWith("/") -> "https://henrypc.vercel.app" + img
                    else -> "https://henrypc.vercel.app/" + img
                }
                fallback = ""
            } else if (card.sheet >= 0) {
                url = "https://henrypc.vercel.app/sheets/sheet${card.sheet}.webp"
                fallback = "https://henrypc.vercel.app/sheet${card.sheet}.webp"
            } else {
                continue
            }
            arr.put(
                JSONObject()
                    .put("lat", card.latitude)
                    .put("lng", card.longitude)
                    .put("img", url)
                    .put("fallback", fallback)
                    .put("sheet", if (img.isNullOrEmpty()) 1 else 0)
                    .put("sx", card.sx.coerceIn(0, 1))
                    .put("sy", card.sy.coerceIn(0, 1))
                    .put("spot", card.spot)
                    .put("coord", card.coord ?: "")
            )
        }
        mapWebView.evaluateJavascript("setPostcards($arr);", null)
        postcardMapStatus.text = if (arr.length() == 0) {
            getString(R.string.postcard_map_none)
        } else {
            getString(R.string.postcard_map_shown, arr.length())
        }
    }

    private fun selectLocation(
        lat: Double,
        lng: Double,
        moveMap: Boolean,
        zoom: Int = 0,
        updateRunning: Boolean = true,
        updateInput: Boolean = true
    ) {
        if (!MockLocationState.isValidCoordinate(lat, lng)) return
        selectedLat = lat
        selectedLng = lng
        if (updateInput) {
            updateCoordInputs(lat, lng)
        } else {
            // Map taps/pin drags must not overwrite the input field; the tap
            // becomes the active selection instead.
            inputDirty = false
        }
        MockLocationState.saveLastLocation(this, lat, lng)

        if (moveMap && mapReady) {
            val js = String.format(Locale.US, "setMarker(%.7f, %.7f, %d);", lat, lng, zoom)
            mapWebView.evaluateJavascript(js, null)
        } else if (moveMap) {
            val js = String.format(Locale.US, "currentLat = %.7f; currentLng = %.7f; updateOfflineText();", lat, lng)
            mapWebView.evaluateJavascript(js, null)
        }

        if (updateRunning && MockLocationState.status.isRunning) {
            MockLocationService.updateLocation(
                this, lat, lng, MockLocationState.loadJitterEnabled(this)
            )
        }
    }

    private fun submitInput() {
        val text = searchInput.text.toString().trim()
        if (text.isEmpty()) return
        val parsed = parseCoordinateText(text)
        if (parsed != null) {
            cancelPendingSuggestionSearch()
            hideSuggestions()
            hideKeyboard()
            val fromLat = selectedLat
            val fromLng = selectedLng
            selectLocation(parsed.first, parsed.second, moveMap = true, zoom = 15)
            MockLocationState.recordRecentCoordinate(this, "", parsed.first, parsed.second)
            showLocationPopup(parsed.first, parsed.second, fromLat, fromLng)
        } else {
            performSearch()
        }
    }

    private fun parseCoordinateText(text: String): Pair<Double, Double>? {
        val parts = text.split(",")
        if (parts.size != 2) return null
        val lat = MockLocationState.parseCoordinate(parts[0]) ?: return null
        val lng = MockLocationState.parseCoordinate(parts[1]) ?: return null
        return if (MockLocationState.isValidCoordinate(lat, lng)) lat to lng else null
    }

    private fun parseCoordInput(): Pair<Double, Double>? = parseCoordinateText(searchInput.text.toString())

    private fun updateCoordInputs(lat: Double, lng: Double) {
        updatingInput = true
        searchInput.setText(
            MockLocationState.formatCoord(lat) + ", " + MockLocationState.formatCoord(lng)
        )
        updatingInput = false
        inputDirty = false
        cancelPendingSuggestionSearch()
        hideSuggestions()
        updateClearButton()
    }

    private fun updateClearButton() {
        clearInputBtn.visibility =
            if (searchInput.text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun scheduleSuggestionSearch(query: String) {
        val runnable = Runnable { fetchSuggestions(query, explicit = false) }
        pendingSuggestionSearch = runnable
        searchHandler.postDelayed(runnable, 400L)
    }

    private fun cancelPendingSuggestionSearch() {
        pendingSuggestionSearch?.let { searchHandler.removeCallbacks(it) }
        pendingSuggestionSearch = null
    }

    private fun setSuggestionList(list: List<SearchSuggestion>) {
        suggestions = list
        visibleSuggestions = list
        suggestionAdapter.notifyDataSetChanged()
    }

    private fun hideSuggestions() {
        visibleSuggestions = emptyList()
        suggestionAdapter.notifyDataSetChanged()
        searchInput.dismissDropDown()
    }

    private fun showSuggestion(suggestion: SearchSuggestion) {
        cancelPendingSuggestionSearch()
        hideSuggestions()
        hideKeyboard()
        val fromLat = selectedLat
        val fromLng = selectedLng
        selectLocation(suggestion.lat, suggestion.lng, moveMap = true, zoom = 15)
        MockLocationState.recordRecentCoordinate(this, suggestion.name, suggestion.lat, suggestion.lng)
        showLocationPopup(suggestion.lat, suggestion.lng, fromLat, fromLng)
    }

    private fun styleMapTab(active: Boolean) {
        // Map is the current main tab: always the gradient active look
        // with icon, same bar as Postcards/Settings. (Mock running is
        // shown by the Fly/Stop button, not by dimming this tab.)
        mapTabBtn.text = "🗺️  ${getString(R.string.tab_map)}"
        mapTabBtn.setBackgroundResource(R.drawable.bg_main_tab_active)
        mapTabBtn.setTextColor(Color.WHITE)
        mapTabBtn.alpha = 1f
        findViewById<Button>(R.id.postcardsTabBtn).apply {
            text = "✉️  ${getString(R.string.tab_postcards)}"
            setBackgroundResource(R.drawable.bg_main_tab_inactive)
            setTextColor(Color.rgb(203, 213, 225))
        }
        findViewById<Button>(R.id.settingsTabBtn).apply {
            text = "⚙️  ${getString(R.string.tab_settings)}"
            setBackgroundResource(R.drawable.bg_main_tab_inactive)
            setTextColor(Color.rgb(203, 213, 225))
        }
    }

    private fun renderStatus(status: MockStatus) {
        if (status.isRunning) {
            toggleBtn.setText(R.string.action_stop)
            toggleBtn.setBackgroundResource(R.drawable.bg_button_stop)
        } else {
            toggleBtn.setText(R.string.action_fly_here)
            toggleBtn.setBackgroundResource(R.drawable.bg_button_start)
        }
        styleMapTab(status.isRunning)

        val errRes = status.errorResId
        if (errRes != null) {
            errorText.text = getString(errRes)
            errorBanner.visibility = View.VISIBLE
        } else {
            errorBanner.visibility = View.GONE
        }
    }

    private fun showSaveFavoriteDialog(presetLat: Double? = null, presetLng: Double? = null) {
        val input = EditText(this).apply {
            hint = getString(R.string.dialog_save_hint)
            setSingleLine(true)
            setPadding(40, 28, 40, 28)
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_save_title)
            .setView(input)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_save) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) return@setPositiveButton
                val parsed = if (inputDirty) parseCoordInput() else null
                val lat = presetLat ?: parsed?.first ?: selectedLat
                val lng = presetLng ?: parsed?.second ?: selectedLng
                if (!MockLocationState.isValidCoordinate(lat, lng)) {
                    Toast.makeText(this, R.string.error_invalid_coords, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                addFavorite(name, lat, lng)
                Toast.makeText(this, getString(R.string.toast_saved, name), Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun performSearch() {
        val query = searchInput.text.toString().trim()
        if (query.isEmpty()) return
        hideKeyboard()
        cancelPendingSuggestionSearch()
        fetchSuggestions(query, explicit = true)
    }

    private fun fetchSuggestions(query: String, explicit: Boolean) {
        val seq = ++searchRequestSeq
        if (explicit) searchBtn.isEnabled = false

        Thread {
            var connection: HttpURLConnection? = null
            var results: List<SearchSuggestion>? = null
            try {
                val encoded = URLEncoder.encode(query, "UTF-8")
                val url = URL(
                    "https://nominatim.openstreetmap.org/search?format=json&limit=6&q=$encoded"
                )
                connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = SEARCH_TIMEOUT_MS
                    readTimeout = SEARCH_TIMEOUT_MS
                    setRequestProperty("User-Agent", "FakeGPSAndroid/1.0")
                }

                val code = connection.responseCode
                if (code != HttpURLConnection.HTTP_OK) {
                    AppLog.warn("Address search HTTP $code", tag = TAG)
                } else {
                    val body = connection.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONArray(body)
                    val list = mutableListOf<SearchSuggestion>()
                    val seen = mutableSetOf<String>()
                    for (i in 0 until json.length()) {
                        val item = json.getJSONObject(i)
                        val name = item.optString("display_name").trim()
                        val lat = item.optString("lat").toDoubleOrNull() ?: continue
                        val lng = item.optString("lon").toDoubleOrNull() ?: continue
                        if (name.isEmpty()) continue
                        if (!MockLocationState.isValidCoordinate(lat, lng)) continue
                        if (seen.add(name)) list.add(SearchSuggestion(name, lat, lng))
                    }
                    results = list
                }
            } catch (e: Exception) {
                AppLog.warn("Address search failed", e, tag = TAG)
            } finally {
                connection?.disconnect()
            }

            val fetched = results
            runOnUiThread {
                if (explicit) searchBtn.isEnabled = true
                if (seq != searchRequestSeq) return@runOnUiThread
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (searchInput.text.toString().trim() != query) return@runOnUiThread

                if (fetched == null) {
                    if (explicit) {
                        Toast.makeText(this, R.string.error_search_failed, Toast.LENGTH_SHORT).show()
                    }
                    return@runOnUiThread
                }

                if (fetched.isEmpty()) {
                    setSuggestionList(emptyList())
                    searchInput.dismissDropDown()
                    if (explicit) {
                        Toast.makeText(this, R.string.error_search_not_found, Toast.LENGTH_SHORT).show()
                    }
                    return@runOnUiThread
                }

                setSuggestionList(fetched)
                if (explicit && fetched.size == 1) {
                    showSuggestion(fetched[0])
                } else {
                    if (searchInput.width > 0) searchInput.dropDownWidth = searchInput.width
                    searchInput.dismissDropDown()
                    searchInput.showDropDown()
                }
            }
        }.start()
    }

    private fun maybeCheckForUpdates(savedInstanceState: Bundle?) {
        if (savedInstanceState != null || updateCheckStarted) return
        updateCheckStarted = true
        UpdateManager.checkForUpdate(this) { info ->
            runOnUiThread {
                if (info == null || isFinishing || isDestroyed) return@runOnUiThread
                showUpdateDialog(info)
            }
        }
    }

    private fun showUpdateDialog(info: UpdateInfo) {
        AppLog.info("Update available: ${info.versionName}", tag = TAG)
        val current = UpdateManager.currentVersionName(this)
        AlertDialog.Builder(this)
            .setTitle(R.string.update_title)
            .setMessage(getString(R.string.update_message, info.versionName, current))
            .setPositiveButton(R.string.update_now) { _, _ -> startUpdateDownload(info) }
            .setNegativeButton(R.string.update_later, null)
            .show()
    }

    private fun startUpdateDownload(info: UpdateInfo) {
        AppLog.info("Downloading update ${info.versionName}", tag = TAG)
        val density = resources.displayMetrics.density
        val pad = (20 * density).toInt()

        val label = TextView(this).apply {
            textSize = 14f
            setTextColor(getColor(R.color.text_primary))
            text = getString(R.string.update_downloading, info.versionName, 0)
        }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            isIndeterminate = true
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(label)
            addView(
                bar,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = pad / 2 }
            )
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.update_downloading_title)
            .setView(container)
            .setCancelable(false)
            .show()

        UpdateManager.downloadUpdate(
            this,
            info,
            onProgress = { percent, _, _ ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (bar.isIndeterminate) bar.isIndeterminate = false
                    bar.progress = percent
                    label.text = getString(R.string.update_downloading, info.versionName, percent)
                }
            },
            onDone = { file ->
                runOnUiThread {
                    dialog.dismiss()
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (file == null) {
                        Toast.makeText(this, R.string.update_download_failed, Toast.LENGTH_LONG).show()
                    } else {
                        beginInstall(file)
                    }
                }
            }
        )
    }

    private fun beginInstall(file: File) {
        if (UpdateManager.canInstallPackages(this)) {
            if (!UpdateManager.launchInstaller(this, file)) {
                Toast.makeText(this, R.string.update_install_failed, Toast.LENGTH_LONG).show()
            }
            return
        }
        pendingInstallApk = file
        AlertDialog.Builder(this)
            .setTitle(R.string.update_permission_title)
            .setMessage(R.string.update_permission_message)
            .setPositiveButton(R.string.update_permission_open) { _, _ ->
                UpdateManager.openInstallPermissionSettings(this)
            }
            .setNegativeButton(R.string.update_later) { _, _ ->
                pendingInstallApk = null
            }
            .setOnCancelListener {
                pendingInstallApk = null
            }
            .show()
    }

    /** Floating blue joystick needs "draw over other apps"; mocking works without it. */
    private fun maybePromptOverlayPermission() {
        if (!loadJoystickPreference()) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        if (Settings.canDrawOverlays(this)) return
        AlertDialog.Builder(this)
            .setTitle(R.string.overlay_permission_title)
            .setMessage(R.string.overlay_permission_message)
            .setPositiveButton(R.string.overlay_permission_open) { _, _ ->
                try {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                } catch (e: Exception) {
                    AppLog.warn("Overlay permission screen failed", e, tag = TAG)
                }
            }
            .setNegativeButton(R.string.overlay_permission_later, null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        // Permission may have just been granted while mocking is running.
        // Only show joystick overlay if user has "Create Joystick" enabled.
        if (MockLocationState.status.isRunning &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) &&
            loadJoystickPreference()
        ) {
            MockLocationService.showOverlay(this)
        }
        if (!::mapWebView.isInitialized) return
        // Finish an update install that was waiting for the user to grant permission.
        pendingInstallApk?.let { pending ->
            pendingInstallApk = null
            if (UpdateManager.canInstallPackages(this)) {
                if (!UpdateManager.launchInstaller(this, pending)) {
                    Toast.makeText(this, R.string.update_install_failed, Toast.LENGTH_LONG).show()
                }
            } else {
                AppLog.info("Install permission still not granted", tag = TAG)
                Toast.makeText(this, R.string.update_permission_needed, Toast.LENGTH_LONG).show()
            }
        }
        // Language may have changed in the Settings tab: rebuild in the new locale.
        if (Loc.currentLang(this) != uiLang) {
            recreate()
            return
        }
        val last = MockLocationState.loadLastLocation(this)
        if (last.latitude != selectedLat || last.longitude != selectedLng) {
            selectLocation(last.latitude, last.longitude, moveMap = true, zoom = 15, updateRunning = false)
        }
        val style = MockLocationState.loadMapStyle(this)
        if (style != mapStyle) {
            mapStyle = style
            mapWebView.evaluateJavascript("setMapStyle('$style');", null)
        }
        applyMapButtonVisibility()
        val size = MockLocationState.loadPopupSize(this)
        popupSize = size
        mapWebView.evaluateJavascript("setPopupSize('$size');", null)
        applyPopupSettings()
        applyRouteStyle()
        MockLocationState.pendingRoute?.let { pending ->
            MockLocationState.pendingRoute = null
            loadSavedRoute(pending)
        }
        updateRouteUi()
    }

    // Settings -> Map button checkboxes: native left column + JS compass/zoom.
    private fun applyMapButtonVisibility() {
        if (!::centerMapBtn.isInitialized) return
        fun vis(key: String) =
            if (MockLocationState.loadMapButtonVisible(this, key)) View.VISIBLE else View.GONE
        centerMapBtn.visibility = vis("current_location")
        favLeftBtn.visibility = vis("favorite")
        historyLeftBtn.visibility = vis("history")
        postcardMapBtn.visibility = vis("postcards")
        if (postcardMapBtn.visibility != View.VISIBLE) postcardMapPanel.visibility = View.GONE
        if (::mapWebView.isInitialized) {
            val compass = MockLocationState.loadMapButtonVisible(this, "compass")
            val zoomIn = MockLocationState.loadMapButtonVisible(this, "zoom_in")
            val zoomOut = MockLocationState.loadMapButtonVisible(this, "zoom_out")
            mapWebView.evaluateJavascript(
                "if(window.setMapButtons)setMapButtons($compass,$zoomIn,$zoomOut);", null
            )
        }
    }

    private fun applyRouteStyle() {
        if (!::mapWebView.isInitialized) return
        val size = MockLocationState.loadRouteIconSizeDp(this)
        val icon = MockLocationState.routeColorHex(
            MockLocationState.loadRouteIconColor(this))
        val line = MockLocationState.routeColorHex(
            MockLocationState.loadRouteLineColor(this))
        mapWebView.evaluateJavascript(
            "if(window.setRouteStyle)setRouteStyle($size,'$icon','$line');", null
        )
    }

    private fun applyPopupSettings() {
        if (!::mapWebView.isInitialized) return
        val payload = JSONObject()
            .put("pointColor", MockLocationState.loadMapPointColor(this))
            .put("pointIcon", MockLocationState.loadMapPointIcon(this))
            .put("showName", MockLocationState.loadPopupShow(this, "name"))
            .put("showCoordinate", MockLocationState.loadPopupShow(this, "coordinate"))
            .put("showCopy", MockLocationState.loadPopupShow(this, "copy"))
            .put("showFavorite", MockLocationState.loadPopupShow(this, "favorite"))
            .put("showPostcard", MockLocationState.loadPopupShow(this, "postcard"))
            .put("showDistance", MockLocationState.loadPopupShow(this, "distance"))
            .put("nameMaxLines", MockLocationState.loadPopupNameMaxLines(this))
        mapWebView.evaluateJavascript(
            "if(window.setPopupSettings)setPopupSettings($payload);", null
        )
    }

    private fun isMockLocationAllowed(): Boolean {
        return try {
            val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_MOCK_LOCATION,
                    Process.myUid(),
                    packageName
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_MOCK_LOCATION,
                    Process.myUid(),
                    packageName
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        } catch (e: Exception) {
            AppLog.warn("AppOps mock location check failed", e, tag = TAG)
            false
        }
    }

    private fun showMockLocationDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_mock_title)
            .setMessage(R.string.dialog_mock_message)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.dialog_mock_open) { _, _ -> openDeveloperOptions() }
            .show()
    }

    private fun openDeveloperOptions() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        } catch (e: Exception) {
            AppLog.warn("Cannot open developer options", e, tag = TAG)
            Toast.makeText(this, R.string.toast_dev_options_missing, Toast.LENGTH_LONG).show()
        }
    }

    private fun requestNeededPermissions() {
        val needed = mutableListOf<String>()
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isNotEmpty()) {
            requestPermissions(needed.toTypedArray(), REQUEST_PERMISSIONS)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_PERMISSIONS) {
            val fineIndex = permissions.indexOf(Manifest.permission.ACCESS_FINE_LOCATION)
            if (fineIndex >= 0 && grantResults.getOrNull(fineIndex) != PackageManager.PERMISSION_GRANTED) {
                AppLog.warn("Location permission denied by user", tag = TAG)
                Toast.makeText(this, R.string.toast_permission_needed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        currentFocus?.let { view ->
            imm?.hideSoftInputFromWindow(view.windowToken, 0)
        }
    }

    private fun showLocationPopup(lat: Double, lng: Double, fromLat: Double, fromLng: Double) {
        popupLat = lat
        popupLng = lng
        popupToken++
        val token = popupToken
        val coords = MockLocationState.formatCoord(lat) + ", " + MockLocationState.formatCoord(lng)
        val meters = distanceMeters(fromLat, fromLng, lat, lng)
        val distanceText = getString(
            R.string.label_distance,
            String.format(Locale.US, "%.2fkm", meters / 1000.0)
        )
        val payload = JSONObject()
            .put("lat", lat)
            .put("lng", lng)
            .put("place", getString(R.string.label_loading_place))
            .put("coords", coords)
            .put("distance", distanceText)
        val nearCard = PostcardsStore.cards
            ?.filter { it.latitude != null && it.longitude != null }
            ?.minByOrNull { distanceMeters(lat, lng, it.latitude!!, it.longitude!!) }
            ?.takeIf { distanceMeters(lat, lng, it.latitude!!, it.longitude!!) < 150.0 }
        if (nearCard != null) {
            payload.put("postcardName", nearCard.name)
            PostcardImages.url(nearCard)?.let { payload.put("postcardImg", it) }
        }
        mapWebView.evaluateJavascript("showLocationPopup($payload);", null)
        reverseGeocode(lat, lng, token)
    }

    private fun hideLocationPopup() {
        popupToken++
        mapWebView.evaluateJavascript("hideLocationPopup();", null)
    }

    private fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val earthRadius = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
            Math.sin(dLng / 2) * Math.sin(dLng / 2)
        return earthRadius * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1 - a)))
    }

    private fun reverseGeocode(lat: Double, lng: Double, token: Int) {
        Thread {
            var connection: HttpURLConnection? = null
            var name: String? = null
            try {
                val url = URL(
                    "https://nominatim.openstreetmap.org/reverse?format=json&zoom=18&lat=$lat&lon=$lng"
                )
                connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = SEARCH_TIMEOUT_MS
                    readTimeout = SEARCH_TIMEOUT_MS
                    setRequestProperty("User-Agent", "FakeGPSAndroid/1.0")
                }
                if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                    val body = connection.inputStream.bufferedReader().use { it.readText() }
                    val obj = JSONObject(body)
                    val display = obj.optString("display_name").trim()
                    if (display.isNotEmpty()) name = display
                }
            } catch (e: Exception) {
                AppLog.warn("Reverse geocode failed", e, tag = TAG)
            } finally {
                connection?.disconnect()
            }
            runOnUiThread {
                if (token != popupToken) return@runOnUiThread
                val text = name ?: getString(R.string.label_selected_location)
                mapWebView.evaluateJavascript("setPopupPlaceName(" + JSONObject.quote(text) + ");", null)
            }
        }.start()
    }

    private fun copyCoordinates(lat: Double, lng: Double) {
        val text = MockLocationState.formatCoord(lat) + ", " + MockLocationState.formatCoord(lng)
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("coords", text))
        Toast.makeText(this, R.string.toast_copied, Toast.LENGTH_SHORT).show()
    }

    private fun toggleRouteMode() {
        if (routeMode) exitRouteMode() else enterRouteMode()
    }

    private fun enterRouteMode() {
        routeMode = true
        routeWaypoints.clear()
        routePoints = emptyList()
        routeProfile = MockLocationState.ROUTE_PROFILE_CAR
        routeMotion = MockLocationState.ROUTE_MOTION_ONE_WAY
        routeRepeats = 1
        routeRandomThisSession = null
        routeFetchSeq++
        routeFetching = false
        hideLocationPopup()
        routeBtn.setBackgroundResource(R.drawable.bg_button_blue)
        routeBtn.setTextColor(Color.WHITE)
        routeRandomThisSession = null
        updateRouteUi()
        mapWebView.evaluateJavascript("setRouteMode(true);", null)
        mapWebView.evaluateJavascript(
            "setHintText(" + JSONObject.quote(getString(R.string.map_hint_route)) + ");",
            null
        )
    }

    private fun exitRouteMode() {
        routeMode = false
        routeWaypoints.clear()
        routePoints = emptyList()
        routeFetchSeq++
        routeFetching = false
        routeBtn.setBackgroundResource(R.drawable.bg_button_secondary)
        routeBtn.setTextColor(getColor(R.color.text_primary))
        updateRouteUi()
        mapWebView.evaluateJavascript("setRouteMode(false);", null)
        mapWebView.evaluateJavascript(
            "setHintText(" + JSONObject.quote(getString(R.string.map_hint)) + ");",
            null
        )
    }

    private fun updateRouteUi() {
        routePanel.visibility = if (routeMode) View.VISIBLE else View.GONE
        val useRandom = routeRandomThisSession == true || (routeRandomThisSession == null && MockLocationState.loadRandomSpeedEnabled(this, routeProfile))
        if (useRandom) {
            routeSpeedBtn.text = getString(
                R.string.route_speed_random_btn,
                MockLocationState.loadRandomSpeedMinKmh(this, routeProfile),
                MockLocationState.loadRandomSpeedMaxKmh(this, routeProfile)
            )
            routeSpeedBtn.isEnabled = false
            routeSpeedBtn.alpha = 0.6f
        } else {
            routeSpeedBtn.text = getString(R.string.route_speed_btn, routeSpeedKmh)
            routeSpeedBtn.isEnabled = true
            routeSpeedBtn.alpha = 1f
        }
        routeMotionBtn.text = getString(
            when (routeMotion) {
                MockLocationState.ROUTE_MOTION_ROUND_TRIP -> R.string.route_motion_btn_roundtrip
                MockLocationState.ROUTE_MOTION_LOOP -> R.string.route_motion_btn_loop
                else -> R.string.route_motion_btn_oneway
            }
        )
        val showRepeat = routeMotion != MockLocationState.ROUTE_MOTION_ONE_WAY
        routeRepeatRow.visibility = if (showRepeat) View.VISIBLE else View.GONE
        routeRepeatCount.text = getString(R.string.route_repeat_btn, routeRepeats)
        routeRepeatMinusBtn.isEnabled = routeRepeats > 1
        routeRepeatMinusBtn.alpha = if (routeRepeats > 1) 1f else 0.45f
        routeRepeatPlusBtn.isEnabled = routeRepeats < 999
        routeGenBtn.isEnabled = !routeFetching && routeWaypoints.size >= 2
        routeGenBtn.visibility = if (routeWaypoints.size >= 2) View.VISIBLE else View.GONE
        routeSaveBtn.isEnabled = !routeFetching
        val isCar = routeProfile == MockLocationState.ROUTE_PROFILE_CAR
        routeGenBtn.text = getString(
            if (isCar) R.string.action_generate_route_car else R.string.action_generate_route_walk
        )
        routeGenBtn.setBackgroundResource(
            if (isCar) R.drawable.bg_button_blue else R.drawable.bg_button_green
        )
        routeGenBtn.setTextColor(Color.WHITE)
    }

    private fun setRouteWaypointsOnMap(points: List<GeoPoint>) {
        val array = JSONArray()
        for (p in points) array.put(JSONArray().put(p.latitude).put(p.longitude))
        mapWebView.evaluateJavascript("setRouteWaypoints($array);", null)
    }

    private fun setRoutePolylineOnMap(points: List<GeoPoint>) {
        val array = JSONArray()
        for (p in points) array.put(JSONArray().put(p.latitude).put(p.longitude))
        val color = MockLocationState.routeColorHex(
            MockLocationState.loadRouteLineColor(this))
        mapWebView.evaluateJavascript("setRoutePolyline($array, '$color');", null)
    }

    private fun generateRouteForProfile(profile: String) {
        if (routeWaypoints.size < 2) {
            Toast.makeText(this, R.string.toast_route_need_points, Toast.LENGTH_SHORT).show()
            return
        }
        val waypoints = routeWaypoints.toList()
        val seq = ++routeFetchSeq
        if (profile == MockLocationState.ROUTE_PROFILE_FOOT) {
            routeFetching = false
            updateRouteUi()
            applyGeneratedRoute(profile, waypoints, routeDistanceMeters(waypoints))
            return
        }
        routeFetching = true
        updateRouteUi()

        Thread {
            var connection: HttpURLConnection? = null
            var points: List<GeoPoint>? = null
            var distanceMeters = 0.0
            try {
                val coords = waypoints.joinToString(";") { p ->
                    String.format(Locale.US, "%.6f,%.6f", p.longitude, p.latitude)
                }
                val url = URL(
                    "https://routing.openstreetmap.de/routed-car/route/v1/driving/$coords" +
                        "?overview=simplified&geometries=geojson&steps=false"
                )
                connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = SEARCH_TIMEOUT_MS
                    readTimeout = SEARCH_TIMEOUT_MS
                    setRequestProperty("User-Agent", "FakeGPSAndroid/1.0")
                }
                val code = connection.responseCode
                if (code != HttpURLConnection.HTTP_OK) {
                    AppLog.warn("Route fetch HTTP $code", tag = TAG)
                } else {
                    val body = connection.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(body)
                    val routes = json.optJSONArray("routes")
                    if (routes != null && routes.length() > 0) {
                        val route = routes.getJSONObject(0)
                        distanceMeters = route.optDouble("distance", 0.0)
                        val geometry = route.optJSONObject("geometry")
                        val coordsArr = geometry?.optJSONArray("coordinates")
                        if (coordsArr != null) {
                            val parsed = mutableListOf<GeoPoint>()
                            for (i in 0 until coordsArr.length()) {
                                val pair = coordsArr.optJSONArray(i) ?: continue
                                val lng = pair.optDouble(0, Double.NaN)
                                val lat = pair.optDouble(1, Double.NaN)
                                if (MockLocationState.isValidCoordinate(lat, lng)) {
                                    parsed.add(GeoPoint(lat, lng))
                                }
                            }
                            if (parsed.size >= 2) points = parsed
                        }
                    }
                }
            } catch (e: Exception) {
                AppLog.warn("Route fetch failed", e, tag = TAG)
            } finally {
                connection?.disconnect()
            }

            val fetched = points
            val fetchedDistance = distanceMeters
            runOnUiThread {
                if (seq != routeFetchSeq) return@runOnUiThread
                routeFetching = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (!routeMode || routeWaypoints != waypoints) {
                    updateRouteUi()
                    return@runOnUiThread
                }
                if (fetched == null || fetched.size < 2) {
                    updateRouteUi()
                    Toast.makeText(this, R.string.toast_route_failed, Toast.LENGTH_SHORT).show()
                    return@runOnUiThread
                }
                applyGeneratedRoute(profile, fetched, fetchedDistance)
            }
        }.start()
    }

    private fun applyGeneratedRoute(
        profile: String,
        points: List<GeoPoint>,
        distanceMeters: Double
    ) {
        routePoints = points
        routeProfile = profile
        routeSpeedKmh = MockLocationState.loadDefaultRouteSpeedKmh(this, profile)
        MockLocationState.saveRouteSpeedKmh(this, routeSpeedKmh)
        updateRouteUi()
        setRoutePolylineOnMap(points)
        val totalMeters = routeDistanceMeters(expandRoutePoints(points, routeMotion, routeRepeats))
        val km = totalMeters / 1000.0
        val speedMps = routeSpeedKmh / 3.6
        val minutes = if (speedMps > 0) {
            (totalMeters / speedMps / 60.0).toInt().coerceAtLeast(1)
        } else {
            0
        }
        Toast.makeText(
            this,
            getString(
                R.string.toast_route_ready,
                String.format(Locale.US, "%.1f", km),
                minutes
            ),
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun routeDistanceMeters(points: List<GeoPoint>): Double {
        var total = 0.0
        for (i in 1 until points.size) {
            total += haversineMeters(points[i - 1], points[i])
        }
        return total
    }

    private fun haversineMeters(a: GeoPoint, b: GeoPoint): Double {
        val earthRadius = 6371000.0
        val lat1 = Math.toRadians(a.latitude)
        val lat2 = Math.toRadians(b.latitude)
        val dLat = lat2 - lat1
        val dLng = Math.toRadians(b.longitude - a.longitude)
        val h = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLng / 2) * Math.sin(dLng / 2)
        return 2 * earthRadius * Math.asin(Math.sqrt(h).coerceIn(0.0, 1.0))
    }

    private fun showRouteSpeedDialog() {
        val isRandom = routeRandomThisSession == true || (routeRandomThisSession == null && MockLocationState.loadRandomSpeedEnabled(this, routeProfile))
        val presets = intArrayOf(-1, 5, 10, 15, 30, 50, 80, 100)  // -1 = Random
        val labels = presets.map {
            if (it == -1) getString(R.string.route_speed_random) else getString(R.string.route_speed_option, it)
        }.toTypedArray()
        val checked = if (isRandom) 0 else (presets.indexOf(routeSpeedKmh).coerceAtLeast(0))
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_route_speed_title)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                if (presets[which] == -1) {
                    routeRandomThisSession = true
                } else {
                    routeSpeedKmh = presets[which]
                    routeRandomThisSession = false
                }
                updateRouteUi()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private fun cycleRouteMotion() {
        routeMotion = when (routeMotion) {
            MockLocationState.ROUTE_MOTION_ONE_WAY -> MockLocationState.ROUTE_MOTION_ROUND_TRIP
            MockLocationState.ROUTE_MOTION_ROUND_TRIP -> MockLocationState.ROUTE_MOTION_LOOP
            else -> MockLocationState.ROUTE_MOTION_ONE_WAY
        }
        if (routeMotion == MockLocationState.ROUTE_MOTION_ONE_WAY) routeRepeats = 1
        updateRouteUi()
    }

    private fun changeRouteRepeats(delta: Int) {
        routeRepeats = (routeRepeats + delta).coerceIn(1, 999)
        updateRouteUi()
    }

    private fun expandRoutePoints(
        base: List<GeoPoint>,
        motion: String,
        repeats: Int
    ): List<GeoPoint> {
        if (base.size < 2 || motion == MockLocationState.ROUTE_MOTION_ONE_WAY) return base
        val count = repeats.coerceIn(1, 999)
        val out = ArrayList<GeoPoint>()
        if (motion == MockLocationState.ROUTE_MOTION_ROUND_TRIP) {
            val trip = base + base.dropLast(1).reversed()
            for (i in 0 until count) {
                if (out.isEmpty()) out.addAll(trip) else out.addAll(trip.drop(1))
            }
        } else {
            val cycle = if (base.first() == base.last()) base else base + base.first()
            for (i in 0 until count) {
                if (out.isEmpty()) out.addAll(cycle) else out.addAll(cycle.drop(1))
            }
        }
        return out
    }

    private fun showSaveRouteDialog() {
        val points = if (routePoints.size >= 2) routePoints else routeWaypoints.toList()
        if (routeWaypoints.size < 2 || points.size < 2) {
            Toast.makeText(this, R.string.toast_route_need_points, Toast.LENGTH_SHORT).show()
            return
        }
        val input = EditText(this).apply {
            hint = getString(R.string.dialog_save_route_hint)
            setSingleLine(true)
            setPadding(40, 28, 40, 28)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_save_route_title)
            .setView(input)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_save) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) return@setPositiveButton
                val route = SavedRoute(
                    name = name,
                    profile = routeProfile,
                    waypoints = routeWaypoints.toList(),
                    points = points,
                    speedKmh = routeSpeedKmh,
                    createdAt = System.currentTimeMillis(),
                    motion = routeMotion,
                    repeats = routeRepeats
                )
                val routes = MockLocationState.loadSavedRoutes(this)
                routes.add(route)
                MockLocationState.saveSavedRoutes(this, routes)
                Toast.makeText(
                    this,
                    getString(R.string.toast_route_saved, name),
                    Toast.LENGTH_SHORT
                ).show()
            }
            .show()
    }

    private fun startRouteMocking() {
        val points = if (routePoints.size >= 2) routePoints else routeWaypoints.toList()
        if (routeWaypoints.size < 2 || points.size < 2) {
            Toast.makeText(this, R.string.toast_route_need_points, Toast.LENGTH_SHORT).show()
            return
        }
        val start = points.first()
        selectedLat = start.latitude
        selectedLng = start.longitude
        MockLocationState.saveLastLocation(this, start.latitude, start.longitude)
        MockLocationState.update { it.copy(errorResId = null) }
        hideLocationPopup()
        selectLocation(start.latitude, start.longitude, moveMap = true, zoom = 15, updateRunning = false)
        val route = SavedRoute(
            name = "",
            profile = routeProfile,
            waypoints = routeWaypoints.toList(),
            points = points,
            speedKmh = routeSpeedKmh,
            createdAt = System.currentTimeMillis(),
            motion = routeMotion,
            repeats = routeRepeats
        )
        MockLocationState.addRecentRoute(this, route)
        val expanded = expandRoutePoints(points, routeMotion, routeRepeats)
        val useRandom = routeRandomThisSession == true || (routeRandomThisSession == null && MockLocationState.loadRandomSpeedEnabled(this, routeProfile))
        MockLocationService.startRoute(
            this,
            expanded,
            routeSpeedKmh,
            MockLocationState.loadJitterEnabled(this),
            if (useRandom) MockLocationState.loadRandomSpeedMinKmh(this, routeProfile) else null,
            if (useRandom) MockLocationState.loadRandomSpeedMaxKmh(this, routeProfile) else null
        )
        if (joystickCheckBox.isChecked) {
            enableJoystickOverlay()
        }
        maybePromptOverlayPermission()
        Toast.makeText(this, R.string.toast_route_started, Toast.LENGTH_SHORT).show()
    }

    private fun loadSavedRoute(route: SavedRoute) {
        routeMode = true
        routeWaypoints.clear()
        routeWaypoints.addAll(route.waypoints)
        routePoints = if (route.points.size >= 2) route.points else route.waypoints
        routeProfile = route.profile
        routeSpeedKmh = route.speedKmh
        routeMotion = route.motion
        routeRepeats = route.repeats
        MockLocationState.saveRouteSpeedKmh(this, routeSpeedKmh)
        routeFetchSeq++
        routeFetching = false
        hideLocationPopup()
        routeBtn.setBackgroundResource(R.drawable.bg_button_blue)
        routeBtn.setTextColor(Color.WHITE)
        routeRandomThisSession = null
        updateRouteUi()
        mapWebView.evaluateJavascript("setRouteMode(true);", null)
        mapWebView.evaluateJavascript(
            "setHintText(" + JSONObject.quote(getString(R.string.map_hint_route)) + ");",
            null
        )
        setRouteWaypointsOnMap(routeWaypoints)
        setRoutePolylineOnMap(routePoints)
    }

    private fun addFavorite(name: String, lat: Double, lng: Double) {
        val favs = MockLocationState.loadFavorites(this)
        favs.add(FavoritePlace(name, lat, lng))
        MockLocationState.saveFavorites(this, favs)
    }

    private data class SearchSuggestion(
        val name: String,
        val lat: Double,
        val lng: Double
    )

    private inner class MapBridge {
        @JavascriptInterface
        fun onLocationSelected(lat: Double, lng: Double) {
            runOnUiThread {
                val fromLat = selectedLat
                val fromLng = selectedLng
                selectLocation(lat, lng, moveMap = false, updateInput = false)
                MockLocationState.recordRecentCoordinate(this@MainActivity, "", lat, lng)
                showLocationPopup(lat, lng, fromLat, fromLng)
            }
        }

        @JavascriptInterface
        fun onRouteWaypoint(lat: Double, lng: Double) {
            runOnUiThread {
                if (!routeMode) return@runOnUiThread
                if (!MockLocationState.isValidCoordinate(lat, lng)) return@runOnUiThread
                routeWaypoints.add(GeoPoint(lat, lng))
                routePoints = emptyList()
                routeFetchSeq++
                routeFetching = false
updateRouteUi()
        joystickCheckBox.isChecked = loadJoystickPreference()
    }
        }

        @JavascriptInterface
        fun copyCoordinates(lat: Double, lng: Double) {
            runOnUiThread {
                this@MainActivity.copyCoordinates(lat, lng)
            }
        }

        @JavascriptInterface
        fun favoriteLocation(lat: Double, lng: Double) {
            runOnUiThread {
                showSaveFavoriteDialog(lat, lng)
            }
        }

        @JavascriptInterface
        fun onMapBoundsChanged(
            north: Double, south: Double, east: Double, west: Double, zoom: Double
        ) {
            runOnUiThread {
                postcardBounds = doubleArrayOf(north, south, east, west)
                postcardZoom = zoom
                if (postcardMapPanel.visibility == View.VISIBLE ||
                    selectedPostcardSpots().isNotEmpty()
                ) {
                    if (PostcardsStore.cards != null) refreshPostcardMarkers()
                }
            }
        }

        @JavascriptInterface
        fun onPostcardSelected(lat: Double, lng: Double) {
            runOnUiThread {
                if (!MockLocationState.isValidCoordinate(lat, lng)) return@runOnUiThread
                val fromLat = selectedLat
                val fromLng = selectedLng
                // Move the location pin/arrow to the postcard coordinate
                // (and the mock location too, if mocking is running).
                selectLocation(lat, lng, moveMap = true, zoom = 0, updateInput = false)
                MockLocationState.recordRecentCoordinate(this@MainActivity, "", lat, lng)
                showLocationPopup(lat, lng, fromLat, fromLng)
            }
        }

        @JavascriptInterface
        fun onMapReady() {
            runOnUiThread {
                mapReady = true
                val js = String.format(Locale.US, "setMarker(%.7f, %.7f, 14);", selectedLat, selectedLng)
                mapWebView.evaluateJavascript(js, null)
                if (selectedPostcardSpots().isNotEmpty() &&
                    PostcardsStore.cards != null
                ) {
                    mapWebView.evaluateJavascript("requestPostcardBounds();", null)
                }
            }
        }
    }
}
