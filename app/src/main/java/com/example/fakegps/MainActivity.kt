package com.example.fakegps

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

class MainActivity : Activity() {

    companion object {
        private const val REQUEST_PERMISSIONS = 2001
        private const val SEARCH_TIMEOUT_MS = 8000
        @Volatile
        private var updateCheckStarted: Boolean = false
        const val EXTRA_FLY_LAT = "fly_lat"
        const val EXTRA_FLY_LNG = "fly_lng"
    }

    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var jitterCheck: CheckBox
    private lateinit var errorBanner: LinearLayout
    private lateinit var errorText: TextView
    private lateinit var errorDevOptionsBtn: Button
    private lateinit var searchInput: EditText
    private lateinit var searchBtn: Button
    private lateinit var mapWebView: WebView
    private lateinit var latInput: EditText
    private lateinit var lngInput: EditText
    private lateinit var applyBtn: Button
    private lateinit var saveFavBtn: Button
    private lateinit var favoritesContainer: LinearLayout
    private lateinit var toggleBtn: Button
    private lateinit var devOptionsBtn: Button

    private var selectedLat: Double = MockStatus.DEFAULT_LAT
    private var selectedLng: Double = MockStatus.DEFAULT_LNG
    private var mapReady: Boolean = false
    private var favorites: MutableList<FavoritePlace> = mutableListOf()
    private var pendingInstallApk: File? = null

    private val statusListener: (MockStatus) -> Unit = { status ->
        runOnUiThread { renderStatus(status) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        restoreInitialState()
        setupWebView()
        setupListeners()
        renderFavorites()
        handleFlyIntent(intent)
        requestNeededPermissions()
        maybeCheckForUpdates(savedInstanceState)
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
        Toast.makeText(
            this, "Coordinate ready — press Start mocking", Toast.LENGTH_LONG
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
        mapWebView.stopLoading()
        mapWebView.removeJavascriptInterface("AndroidBridge")
        mapWebView.destroy()
        super.onDestroy()
    }

    private fun bindViews() {
        statusDot = findViewById(R.id.statusDot)
        statusText = findViewById(R.id.statusText)
        jitterCheck = findViewById(R.id.jitterCheck)
        errorBanner = findViewById(R.id.errorBanner)
        errorText = findViewById(R.id.errorText)
        errorDevOptionsBtn = findViewById(R.id.errorDevOptionsBtn)
        searchInput = findViewById(R.id.searchInput)
        searchBtn = findViewById(R.id.searchBtn)
        mapWebView = findViewById(R.id.mapWebView)
        latInput = findViewById(R.id.latInput)
        lngInput = findViewById(R.id.lngInput)
        applyBtn = findViewById(R.id.applyBtn)
        saveFavBtn = findViewById(R.id.saveFavBtn)
        favoritesContainer = findViewById(R.id.favoritesContainer)
        toggleBtn = findViewById(R.id.toggleBtn)
        devOptionsBtn = findViewById(R.id.devOptionsBtn)
    }

    private fun restoreInitialState() {
        val last = MockLocationState.loadLastLocation(this)
        val current = MockLocationState.status
        selectedLat = if (current.isRunning) current.latitude else last.latitude
        selectedLng = if (current.isRunning) current.longitude else last.longitude
        updateCoordInputs(selectedLat, selectedLng)

        val jitter = if (current.isRunning) {
            current.jitterEnabled
        } else {
            MockLocationState.loadJitterEnabled(this)
        }
        jitterCheck.isChecked = jitter
        favorites = MockLocationState.loadFavorites(this)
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
            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == false &&
                    request.url?.host?.contains("unpkg.com") == true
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
        searchBtn.setOnClickListener { performSearch() }
        searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                performSearch()
                true
            } else {
                false
            }
        }

        applyBtn.setOnClickListener {
            val lat = MockLocationState.parseCoordinate(latInput.text.toString())
            val lng = MockLocationState.parseCoordinate(lngInput.text.toString())
            if (lat == null || lng == null || !MockLocationState.isValidCoordinate(lat, lng)) {
                Toast.makeText(this, R.string.error_invalid_coords, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            hideKeyboard()
            selectLocation(lat, lng, moveMap = true, zoom = 15)
        }

        saveFavBtn.setOnClickListener { showSaveFavoriteDialog() }

        jitterCheck.setOnCheckedChangeListener { _, isChecked ->
            MockLocationState.saveJitterEnabled(this, isChecked)
            if (MockLocationState.status.isRunning) {
                MockLocationService.updateLocation(this, selectedLat, selectedLng, isChecked)
            }
        }

        toggleBtn.setOnClickListener {
            if (MockLocationState.status.isRunning) {
                MockLocationService.stop(this)
            } else {
                val lat = MockLocationState.parseCoordinate(latInput.text.toString()) ?: selectedLat
                val lng = MockLocationState.parseCoordinate(lngInput.text.toString()) ?: selectedLng
                if (!MockLocationState.isValidCoordinate(lat, lng)) {
                    Toast.makeText(this, R.string.error_invalid_coords, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                selectedLat = lat
                selectedLng = lng
                MockLocationState.saveLastLocation(this, lat, lng)
                MockLocationState.update { it.copy(errorMessage = null) }
                MockLocationService.start(this, lat, lng, jitterCheck.isChecked)
            }
        }

        findViewById<Button>(R.id.postcardsTabBtn).setOnClickListener {
            startActivity(Intent(this, PostcardsActivity::class.java))
        }
        findViewById<Button>(R.id.settingsTabBtn).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        // Tab labels follow the app language chosen in Settings
        val lang = try {
            val st = getSharedPreferences("henrypc_sync", MODE_PRIVATE)
                .getString("settings", null)
            if (st == null) "en" else org.json.JSONObject(st).optString("lang", "en")
        } catch (_: Exception) {
            "en"
        }
        val tabLabels = when (lang) {
            "zh" -> Triple("地圖", "明信片", "設定")
            "ja" -> Triple("マップ", "ポストカード", "設定")
            else -> Triple("Map", "Postcards", "Settings")
        }
        findViewById<Button>(R.id.mapTabBtn).text = tabLabels.first
        findViewById<Button>(R.id.postcardsTabBtn).text = tabLabels.second
        findViewById<Button>(R.id.settingsTabBtn).text = tabLabels.third
        devOptionsBtn.setOnClickListener { openDeveloperOptions() }
        errorDevOptionsBtn.setOnClickListener { openDeveloperOptions() }
    }

    private fun selectLocation(
        lat: Double,
        lng: Double,
        moveMap: Boolean,
        zoom: Int = 0,
        updateRunning: Boolean = true
    ) {
        if (!MockLocationState.isValidCoordinate(lat, lng)) return
        selectedLat = lat
        selectedLng = lng
        updateCoordInputs(lat, lng)
        MockLocationState.saveLastLocation(this, lat, lng)

        if (moveMap && mapReady) {
            val js = String.format(Locale.US, "setMarker(%.7f, %.7f, %d);", lat, lng, zoom)
            mapWebView.evaluateJavascript(js, null)
        } else if (moveMap) {
            val js = String.format(Locale.US, "currentLat = %.7f; currentLng = %.7f; updateOfflineText();", lat, lng)
            mapWebView.evaluateJavascript(js, null)
        }

        if (updateRunning && MockLocationState.status.isRunning) {
            MockLocationService.updateLocation(this, lat, lng, jitterCheck.isChecked)
        }
    }

    private fun updateCoordInputs(lat: Double, lng: Double) {
        latInput.setText(MockLocationState.formatCoord(lat))
        lngInput.setText(MockLocationState.formatCoord(lng))
    }

    private fun renderStatus(status: MockStatus) {
        val dotDrawable = statusDot.background as? GradientDrawable
        if (status.isRunning) {
            statusText.text = getString(
                R.string.status_active,
                MockLocationState.formatCoord(status.latitude),
                MockLocationState.formatCoord(status.longitude)
            )
            dotDrawable?.setColor(getColor(R.color.accent_green))
            toggleBtn.setText(R.string.action_stop)
            toggleBtn.setBackgroundResource(R.drawable.bg_button_stop)
        } else {
            statusText.setText(R.string.status_stopped)
            dotDrawable?.setColor(getColor(R.color.text_secondary))
            toggleBtn.setText(R.string.action_start)
            toggleBtn.setBackgroundResource(R.drawable.bg_button_start)
        }

        val err = status.errorMessage
        if (!err.isNullOrBlank()) {
            errorText.text = err
            errorBanner.visibility = View.VISIBLE
        } else {
            errorBanner.visibility = View.GONE
        }
    }

    private fun renderFavorites() {
        favoritesContainer.removeAllViews()
        val density = resources.displayMetrics.density
        val padH = (12 * density).toInt()
        val padV = (7 * density).toInt()
        val marginEnd = (8 * density).toInt()

        for (fav in favorites) {
            val chip = TextView(this).apply {
                text = fav.name
                textSize = 12f
                setTextColor(getColor(R.color.text_primary))
                setBackgroundResource(R.drawable.bg_chip)
                setPadding(padH, padV, padH, padV)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    this.marginEnd = marginEnd
                }
                setOnClickListener {
                    selectLocation(fav.latitude, fav.longitude, moveMap = true, zoom = 15)
                }
                setOnLongClickListener {
                    confirmRemoveFavorite(fav)
                    true
                }
            }
            favoritesContainer.addView(chip)
        }
    }

    private fun showSaveFavoriteDialog() {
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
                val lat = MockLocationState.parseCoordinate(latInput.text.toString()) ?: selectedLat
                val lng = MockLocationState.parseCoordinate(lngInput.text.toString()) ?: selectedLng
                if (!MockLocationState.isValidCoordinate(lat, lng)) {
                    Toast.makeText(this, R.string.error_invalid_coords, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                favorites.add(FavoritePlace(name, lat, lng))
                MockLocationState.saveFavorites(this, favorites)
                renderFavorites()
                Toast.makeText(this, getString(R.string.toast_saved, name), Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun confirmRemoveFavorite(fav: FavoritePlace) {
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_delete_title)
            .setMessage(getString(R.string.dialog_delete_message, fav.name))
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_remove) { _, _ ->
                favorites.remove(fav)
                MockLocationState.saveFavorites(this, favorites)
                renderFavorites()
            }
            .show()
    }

    private fun performSearch() {
        val query = searchInput.text.toString().trim()
        if (query.isEmpty()) return
        hideKeyboard()
        searchBtn.isEnabled = false

        Thread {
            var connection: HttpURLConnection? = null
            try {
                val encoded = URLEncoder.encode(query, "UTF-8")
                val url = URL("https://nominatim.openstreetmap.org/search?format=json&limit=1&q=$encoded")
                connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = SEARCH_TIMEOUT_MS
                    readTimeout = SEARCH_TIMEOUT_MS
                    setRequestProperty("User-Agent", "FakeGPSAndroid/1.0")
                }

                val code = connection.responseCode
                if (code != HttpURLConnection.HTTP_OK) {
                    runOnUiThread {
                        Toast.makeText(this, R.string.error_search_failed, Toast.LENGTH_SHORT).show()
                    }
                    return@Thread
                }

                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val results = JSONArray(body)
                if (results.length() == 0) {
                    runOnUiThread {
                        Toast.makeText(this, R.string.error_search_not_found, Toast.LENGTH_SHORT).show()
                    }
                    return@Thread
                }

                val first = results.getJSONObject(0)
                val lat = first.getString("lat").toDouble()
                val lng = first.getString("lon").toDouble()

                runOnUiThread {
                    selectLocation(lat, lng, moveMap = true, zoom = 15)
                }
            } catch (_: Exception) {
                runOnUiThread {
                    Toast.makeText(this, R.string.error_search_failed, Toast.LENGTH_SHORT).show()
                }
            } finally {
                connection?.disconnect()
                runOnUiThread {
                    searchBtn.isEnabled = true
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
        val current = UpdateManager.currentVersionName(this)
        AlertDialog.Builder(this)
            .setTitle(R.string.update_title)
            .setMessage(getString(R.string.update_message, info.versionName, current))
            .setPositiveButton(R.string.update_now) { _, _ -> startUpdateDownload(info) }
            .setNegativeButton(R.string.update_later, null)
            .show()
    }

    private fun startUpdateDownload(info: UpdateInfo) {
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

    override fun onResume() {
        super.onResume()
        // Favorites may have been added from the Postcards tab
        favorites = MockLocationState.loadFavorites(this)
        renderFavorites()
        val pending = pendingInstallApk ?: return
        pendingInstallApk = null
        if (UpdateManager.canInstallPackages(this)) {
            if (!UpdateManager.launchInstaller(this, pending)) {
                Toast.makeText(this, R.string.update_install_failed, Toast.LENGTH_LONG).show()
            }
        } else {
            Toast.makeText(this, R.string.update_permission_needed, Toast.LENGTH_LONG).show()
        }
    }

    private fun openDeveloperOptions() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        } catch (_: Exception) {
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

    private inner class MapBridge {
        @JavascriptInterface
        fun onLocationSelected(lat: Double, lng: Double) {
            runOnUiThread {
                selectLocation(lat, lng, moveMap = false)
            }
        }

        @JavascriptInterface
        fun onMapReady() {
            runOnUiThread {
                mapReady = true
                val js = String.format(Locale.US, "setMarker(%.7f, %.7f, 14);", selectedLat, selectedLng)
                mapWebView.evaluateJavascript(js, null)
            }
        }
    }
}
