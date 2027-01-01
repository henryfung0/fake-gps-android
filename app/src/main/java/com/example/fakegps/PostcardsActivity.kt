package com.example.fakegps

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

data class Postcard(
    val id: String,
    val topic: String,
    val coord: String?,
    val latitude: Double?,
    val longitude: Double?,
    val source: String,
    val sourceUrl: String,
    val spot: String,
    val img: String?,
    val sheet: Int,
    val sx: Int,
    val sy: Int,
    val addedAt: String
)

class PostcardsActivity : Activity() {

    companion object {
        private const val BASE = "https://henrypc.vercel.app"
        private const val PAGE_SIZE = 200
    }

    private lateinit var statusText: TextView
    private lateinit var searchInput: EditText
    private lateinit var categorySpinner: Spinner
    private lateinit var spotSpinner: Spinner
    private lateinit var grid: GridView
    private lateinit var loadMoreBtn: Button
    private lateinit var authBtn: Button
    private lateinit var hideCollectedBtn: Button
    private lateinit var hideErrorBtn: Button
    private lateinit var hideUnknownBtn: Button
    private lateinit var sortBtn: Button
    private lateinit var colsBtn: Button

    // Google sync state (same account/state as henrypc.vercel.app)
    private lateinit var prefs: SharedPreferences
    private var authToken: String? = null
    private var userLabel: String = ""
    private val collected = mutableSetOf<String>()
    private val wrong = mutableSetOf<String>()
    private var lang = "en"
    private var sortOrder = "newest"
    private var cols = 2
    private var hideCollected = false
    private var hideError = false
    private var hideUnknown = false
    private var catEx = mutableSetOf<String>()
    private var srcEx = mutableSetOf<String>()
    private var spotEx = mutableSetOf<String>()
    private var tzEx = mutableSetOf<String>()
    private var topics: List<String> = emptyList()
    private var applyingSettings = false
    private var filtersReady = false
    private val syncHandler = Handler(Looper.getMainLooper())
    private val pushRunnable = Runnable { pushState() }

    private var allCards: List<Postcard> = emptyList()
    private var filtered: List<Postcard> = emptyList()
    private var shown = PAGE_SIZE
    private val imageExecutor = Executors.newFixedThreadPool(4)
    private val bitmapCache = ConcurrentHashMap<String, Bitmap>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("henrypc_sync", Context.MODE_PRIVATE)
        loadLocalState()
        buildUi()
        val fromLogin = handleAuthIntent(intent)
        loadCards()
        if (!fromLogin && authToken != null) fetchStateAndMerge()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAuthIntent(intent)
    }

    override fun onDestroy() {
        imageExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(Color.parseColor("#F5F5F5"))
        }

        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val mapTab = Button(this).apply {
            text = "Map"
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
            setOnClickListener { finish() }
        }
        val postcardsTab = Button(this).apply {
            text = "Postcards"
            isEnabled = false
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
        }
        tabs.addView(mapTab)
        tabs.addView(postcardsTab)
        root.addView(tabs)

        authBtn = Button(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44)
            )
            setOnClickListener { onAuthButton() }
        }
        root.addView(authBtn)

        val toggleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        hideCollectedBtn = Button(this).apply {
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f)
            setOnClickListener {
                hideCollected = !hideCollected; onSettingsChanged()
            }
        }
        hideErrorBtn = Button(this).apply {
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f)
            setOnClickListener {
                hideError = !hideError; onSettingsChanged()
            }
        }
        hideUnknownBtn = Button(this).apply {
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f)
            setOnClickListener {
                hideUnknown = !hideUnknown; onSettingsChanged()
            }
        }
        toggleRow.addView(hideCollectedBtn)
        toggleRow.addView(hideErrorBtn)
        toggleRow.addView(hideUnknownBtn)
        root.addView(toggleRow)

        val sortRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        sortBtn = Button(this).apply {
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f)
            setOnClickListener {
                sortOrder = if (sortOrder == "newest") "oldest" else "newest"
                onSettingsChanged()
            }
        }
        colsBtn = Button(this).apply {
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f)
            setOnClickListener {
                cols = if (cols >= 10) 1 else cols + 1
                onSettingsChanged()
            }
        }
        sortRow.addView(sortBtn)
        sortRow.addView(colsBtn)
        root.addView(sortRow)

        statusText = TextView(this).apply {
            text = "Loading postcards from henrypc.vercel.app…"
            textSize = 13f
            setPadding(0, dp(8), 0, dp(4))
        }
        root.addView(statusText)

        searchInput = EditText(this).apply {
            hint = "Search category / source / coordinate"
            setSingleLine(true)
            textSize = 14f
        }
        root.addView(searchInput)

        val filterRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        categorySpinner = Spinner(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
        }
        spotSpinner = Spinner(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
        }
        filterRow.addView(categorySpinner)
        filterRow.addView(spotSpinner)
        root.addView(filterRow)

        spotSpinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item,
            listOf("All spots", "mushroom", "flower", "hidden", "unknown")
        )
        categorySpinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, listOf("All categories")
        )

        grid = GridView(this).apply {
            numColumns = cols
            horizontalSpacing = dp(8)
            verticalSpacing = dp(8)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        root.addView(grid)

        loadMoreBtn = Button(this).apply {
            text = "Load more"
            visibility = View.GONE
            setOnClickListener {
                shown += PAGE_SIZE
                renderGrid()
            }
        }
        root.addView(loadMoreBtn)

        setContentView(root)

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { applyFilters() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        val filterListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (filtersReady && !applyingSettings) {
                    // Manual spinner change becomes the synced exclusion setting:
                    // one category/spot selected = exclude all the others.
                    if (p === categorySpinner) {
                        val sel = categorySpinner.selectedItem?.toString()
                        catEx = if (sel == null || sel == "All categories") {
                            mutableSetOf()
                        } else {
                            topics.filter { it != sel }.toMutableSet()
                        }
                    } else if (p === spotSpinner) {
                        val sel = spotSpinner.selectedItem?.toString()
                        val spots = listOf("mushroom", "flower", "hidden", "unknown")
                        spotEx = if (sel == null || sel == "All spots") {
                            mutableSetOf()
                        } else {
                            spots.filter { it != sel }.toMutableSet()
                        }
                    }
                    persistLocal()
                    schedulePush()
                }
                applyFilters()
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        categorySpinner.onItemSelectedListener = filterListener
        spotSpinner.onItemSelectedListener = filterListener

        grid.setOnItemClickListener { _, _, position, _ ->
            val card = filtered.getOrNull(position) ?: return@setOnItemClickListener
            showCardDialog(card)
        }
        updateAuthUi()
        updateSettingsUi()
    }

    // ---- Google sync ----

    private fun jsonArrayToSet(arr: JSONArray?): MutableSet<String> {
        val out = mutableSetOf<String>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val v = arr.optString(i)
                if (v.isNotEmpty()) out.add(v)
            }
        }
        return out
    }

    private fun loadLocalState() {
        authToken = prefs.getString("token", null)
        userLabel = prefs.getString("user", "") ?: ""
        try {
            collected.addAll(jsonArrayToSet(JSONArray(prefs.getString("collected", "[]"))))
            wrong.addAll(jsonArrayToSet(JSONArray(prefs.getString("wrong", "[]"))))
            val st = prefs.getString("settings", null)
            if (st != null) applySettingsJson(JSONObject(st), updateUi = false)
        } catch (_: Exception) {
        }
    }

    private fun settingsSnapshot(): JSONObject = JSONObject().apply {
        put("v", 1)
        put("lang", lang)
        put("sort", sortOrder)
        put("cols", cols)
        put("hideCollected", hideCollected)
        put("hideError", hideError)
        put("hideUnknown", hideUnknown)
        put("catEx", JSONArray(catEx.toList()))
        put("srcEx", JSONArray(srcEx.toList()))
        put("spotEx", JSONArray(spotEx.toList()))
        put("tzEx", JSONArray(tzEx.toList()))
    }

    private fun applySettingsJson(st: JSONObject, updateUi: Boolean) {
        lang = st.optString("lang", lang).ifEmpty { "en" }
        sortOrder = if (st.optString("sort") == "oldest") "oldest" else "newest"
        cols = st.optInt("cols", cols).coerceIn(1, 10)
        hideCollected = st.optBoolean("hideCollected", hideCollected)
        hideError = st.optBoolean("hideError", hideError)
        hideUnknown = st.optBoolean("hideUnknown", hideUnknown)
        catEx = jsonArrayToSet(st.optJSONArray("catEx"))
        srcEx = jsonArrayToSet(st.optJSONArray("srcEx"))
        spotEx = jsonArrayToSet(st.optJSONArray("spotEx"))
        tzEx = jsonArrayToSet(st.optJSONArray("tzEx"))
        if (updateUi) {
            applyingSettings = true
            try {
                // Show single-selection spinners when the synced exclusions
                // mean exactly one category/spot; otherwise keep "All" and
                // let the exclusion sets filter in applyFilters().
                if (topics.isNotEmpty()) {
                    val kept = topics.filter { it !in catEx }
                    val sel = if (kept.size == 1) kept[0] else "All categories"
                    val idx = (listOf("All categories") + topics).indexOf(sel)
                    if (idx >= 0) categorySpinner.setSelection(idx)
                }
                val spots = listOf("mushroom", "flower", "hidden", "unknown")
                val keptSpots = spots.filter { it !in spotEx }
                val spotSel = if (keptSpots.size == 1) keptSpots[0] else "All spots"
                val sIdx = (listOf("All spots") + spots).indexOf(spotSel)
                if (sIdx >= 0) spotSpinner.setSelection(sIdx)
            } finally {
                applyingSettings = false
            }
            updateSettingsUi()
            applyFilters()
        }
    }

    private fun persistLocal() {
        prefs.edit()
            .putString("token", authToken)
            .putString("user", userLabel)
            .putString("collected", JSONArray(collected.toList()).toString())
            .putString("wrong", JSONArray(wrong.toList()).toString())
            .putString("settings", settingsSnapshot().toString())
            .apply()
    }

    private fun updateAuthUi() {
        if (!::authBtn.isInitialized) return
        authBtn.text = if (authToken == null) {
            "Sign in with Google to sync Collected + settings"
        } else {
            "Signed in${if (userLabel.isNotEmpty()) ": $userLabel" else ""} · Sign out"
        }
    }

    private fun updateSettingsUi() {
        if (!::hideCollectedBtn.isInitialized) return
        hideCollectedBtn.text = (if (hideCollected) "✓ " else "") + "Hide collected"
        hideErrorBtn.text = (if (hideError) "✓ " else "") + "Hide error"
        hideUnknownBtn.text = (if (hideUnknown) "✓ " else "") + "Hide unknown coord"
        sortBtn.text = if (sortOrder == "newest") "Sort: Newest first" else "Sort: Oldest first"
        colsBtn.text = "Columns: $cols"
        if (::grid.isInitialized) grid.numColumns = cols
    }

    private fun onSettingsChanged() {
        updateSettingsUi()
        persistLocal()
        schedulePush()
        applyFilters()
    }

    private fun onAuthButton() {
        if (authToken == null) {
            // Browser/Custom Tab does the Google login (Google blocks embedded
            // WebViews); henrypc redirects back via henrypc://auth?token=…
            try {
                startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("$BASE/api/auth?action=login&return=app"))
                )
            } catch (_: Exception) {
                Toast.makeText(this, "Cannot open browser for sign-in", Toast.LENGTH_LONG).show()
            }
        } else {
            AlertDialog.Builder(this)
                .setTitle("Sign out?")
                .setMessage("Collected/settings stay on this phone, but stop syncing.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Sign out") { _, _ ->
                    authToken = null
                    userLabel = ""
                    persistLocal()
                    updateAuthUi()
                }
                .show()
        }
    }

    private fun handleAuthIntent(intent: Intent?): Boolean {
        val data = intent?.data ?: return false
        if (data.scheme != "henrypc" || data.host != "auth") return false
        val token = data.getQueryParameter("token") ?: return false
        if (token.isEmpty()) return false
        authToken = token
        persistLocal()
        updateAuthUi()
        Toast.makeText(this, "Signed in, syncing…", Toast.LENGTH_SHORT).show()
        fetchStateAndMerge()
        return true
    }

    private fun httpJson(method: String, url: String, body: JSONObject?): Pair<Int, JSONObject?> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 30000
        conn.requestMethod = method
        conn.setRequestProperty("User-Agent", "FakeGPSAndroid/1.0")
        authToken?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
        try {
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            val json = try {
                if (text.isEmpty()) null else JSONObject(text)
            } catch (_: Exception) {
                null
            }
            return Pair(code, json)
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchStateAndMerge() {
        if (authToken == null) return
        Thread {
            try {
                val (meCode, me) = httpJson("GET", "$BASE/api/auth?action=me", null)
                if (meCode == 401 || me?.optJSONObject("user") == null) {
                    runOnUiThread {
                        authToken = null
                        userLabel = ""
                        persistLocal()
                        updateAuthUi()
                        Toast.makeText(this, "Sign-in expired, please sign in again", Toast.LENGTH_LONG).show()
                    }
                    return@Thread
                }
                val user = me?.optJSONObject("user")
                val name = user?.optString("name") ?: ""
                val email = user?.optString("email") ?: ""
                val (code, state) = httpJson("GET", "$BASE/api/state", null)
                if (code != 200 || state == null) throw IllegalStateException("HTTP $code")
                runOnUiThread {
                    userLabel = name.ifEmpty { email }
                    // Merge like the website: union, never lose a tick.
                    collected.addAll(jsonArrayToSet(state.optJSONArray("collected")))
                    wrong.addAll(jsonArrayToSet(state.optJSONArray("wrong")))
                    val st = state.optJSONObject("settings")
                    if (st != null) applySettingsJson(st, updateUi = true)
                    persistLocal()
                    updateAuthUi()
                    applyFilters()
                    Toast.makeText(this, "Synced with henrypc", Toast.LENGTH_SHORT).show()
                    schedulePush()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Sync failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun schedulePush() {
        if (authToken == null) return
        syncHandler.removeCallbacks(pushRunnable)
        syncHandler.postDelayed(pushRunnable, 600)
    }

    private fun pushState() {
        if (authToken == null) return
        val body = JSONObject().apply {
            put("collected", JSONArray(collected.toList()))
            put("wrong", JSONArray(wrong.toList()))
            put("settings", settingsSnapshot())
        }
        Thread {
            try {
                val (code, _) = httpJson("PUT", "$BASE/api/state", body)
                if (code == 401) {
                    runOnUiThread {
                        authToken = null
                        userLabel = ""
                        persistLocal()
                        updateAuthUi()
                        Toast.makeText(this, "Sign-in expired, please sign in again", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (_: Exception) {
                // Offline: local copy is kept and re-pushed on next change/start.
            }
        }.start()
    }

    private fun fetchText(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 30000
        conn.setRequestProperty("User-Agent", "FakeGPSAndroid/1.0")
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                throw IllegalStateException("HTTP ${conn.responseCode} $url")
            }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun parseCard(obj: JSONObject): Postcard? {
        val id = obj.optString("id")
        if (id.isEmpty()) return null
        val coord = if (obj.isNull("coord")) null else obj.optString("coord").ifEmpty { null }
        var lat: Double? = null
        var lng: Double? = null
        if (coord != null) {
            val parts = coord.split(",")
            if (parts.size == 2) {
                lat = parts[0].trim().toDoubleOrNull()
                lng = parts[1].trim().toDoubleOrNull()
            }
        }
        val img = if (obj.isNull("img")) null else obj.optString("img").ifEmpty { null }
        return Postcard(
            id = id,
            topic = obj.optString("topic", "unknown"),
            coord = coord,
            latitude = lat,
            longitude = lng,
            source = obj.optString("source", ""),
            sourceUrl = obj.optString("sourceUrl", ""),
            spot = obj.optString("spot", "unknown"),
            img = img,
            sheet = obj.optInt("sheet", -1),
            sx = obj.optInt("sx", 0),
            sy = obj.optInt("sy", 0),
            addedAt = obj.optString("addedAt", "")
        )
    }

    private fun loadCards() {
        Thread {
            try {
                val byId = LinkedHashMap<String, Postcard>()
                val meta = JSONObject(fetchText("$BASE/meta.json"))
                val chunks = meta.optInt("chunks", 0)
                for (i in 0 until chunks) {
                    val arr = JSONArray(fetchText("$BASE/data/data$i.json"))
                    for (j in 0 until arr.length()) {
                        val card = parseCard(arr.optJSONObject(j) ?: continue) ?: continue
                        byId[card.id] = card
                    }
                }
                val dynamic = JSONObject(fetchText("$BASE/api/cards")).optJSONArray("cards")
                if (dynamic != null) {
                    for (j in 0 until dynamic.length()) {
                        val card = parseCard(dynamic.optJSONObject(j) ?: continue) ?: continue
                        byId[card.id] = card
                    }
                }
                val cards = byId.values.toList()
                runOnUiThread {
                    allCards = cards
                    topics = cards.map { it.topic }.distinct().sorted()
                    categorySpinner.adapter = ArrayAdapter(
                        this, android.R.layout.simple_spinner_dropdown_item,
                        listOf("All categories") + topics
                    )
                    filtersReady = true
                    applySettingsJson(settingsSnapshot(), updateUi = true)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    statusText.text = "Failed to load postcards: ${e.message}"
                }
            }
        }.start()
    }

    private fun applyFilters() {
        if (allCards.isEmpty()) return
        val query = searchInput.text.toString().trim().lowercase(Locale.US)
        val category = categorySpinner.selectedItem?.toString() ?: "All categories"
        val spot = spotSpinner.selectedItem?.toString() ?: "All spots"
        filtered = allCards.filter { card ->
            (category == "All categories" || card.topic == category) &&
                (spot == "All spots" || card.spot == spot) &&
                card.topic !in catEx &&
                card.spot !in spotEx &&
                (!hideCollected || card.id !in collected) &&
                (!hideError || card.id !in wrong) &&
                (!hideUnknown || card.coord != null) &&
                (query.isEmpty() ||
                    card.topic.lowercase(Locale.US).contains(query) ||
                    card.source.lowercase(Locale.US).contains(query) ||
                    (card.coord ?: "").contains(query))
        }.let { list ->
            if (sortOrder == "oldest") list.sortedBy { it.addedAt }
            else list.sortedByDescending { it.addedAt }
        }
        shown = PAGE_SIZE
        renderGrid()
    }

    private fun renderGrid() {
        val visible = filtered.take(shown)
        statusText.text =
            "${filtered.size} postcards · ${collected.size} collected · tap a card"
        grid.adapter = PostcardAdapter(visible)
        loadMoreBtn.visibility = if (filtered.size > shown) View.VISIBLE else View.GONE
    }

    private fun showCardDialog(card: Postcard) {
        val lat = card.latitude
        val lng = card.longitude
        val message = buildString {
            append(card.topic).append(" · ").append(card.spot)
            if (card.source.isNotEmpty()) append(" · ").append(card.source)
            append("\n").append(card.coord ?: "Unknown coordinate")
        }
        val options = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()
        if (lat != null && lng != null && MockLocationState.isValidCoordinate(lat, lng)) {
            options.add("Set mock GPS")
            actions.add { setMockGps(card, lat, lng) }
        }
        options.add(if (card.id in collected) "✓ Collected (tap to undo)" else "Mark collected")
        actions.add {
            if (card.id in collected) collected.remove(card.id) else collected.add(card.id)
            persistLocal()
            schedulePush()
            applyFilters()
        }
        options.add(if (card.id in wrong) "⚠ Reported (tap to undo)" else "Report error")
        actions.add {
            if (card.id in wrong) wrong.remove(card.id) else wrong.add(card.id)
            persistLocal()
            schedulePush()
            applyFilters()
        }
        if (card.sourceUrl.isNotEmpty()) {
            options.add("Open source")
            actions.add {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(card.sourceUrl)))
                } catch (_: Exception) {
                    Toast.makeText(this, "Cannot open source", Toast.LENGTH_SHORT).show()
                }
            }
        }
        AlertDialog.Builder(this)
            .setTitle("Postcard")
            .setMessage(message)
            .setItems(options.toTypedArray()) { _, which -> actions[which]() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun setMockGps(card: Postcard, lat: Double, lng: Double) {
        MockLocationState.saveLastLocation(this, lat, lng)
        val jitter = MockLocationState.loadJitterEnabled(this)
        if (MockLocationState.status.isRunning) {
            MockLocationService.updateLocation(this, lat, lng, jitter)
        } else {
            MockLocationState.update { it.copy(errorMessage = null) }
            MockLocationService.start(this, lat, lng, jitter)
        }
        Toast.makeText(
            this,
            "Mock GPS set: ${card.coord}",
            Toast.LENGTH_LONG
        ).show()
        finish()
    }

    private fun imageUrl(card: Postcard): String? {
        val img = card.img
        if (!img.isNullOrEmpty()) {
            return if (img.startsWith("http")) img else BASE + img
        }
        if (card.sheet >= 0) return "$BASE/sheet${card.sheet}.webp"
        return null
    }

    private fun loadImage(card: Postcard, imageView: ImageView) {
        val url = imageUrl(card) ?: return
        val cacheKey = url + "|" + card.sx + "," + card.sy
        imageView.tag = cacheKey
        bitmapCache[cacheKey]?.let {
            imageView.setImageBitmap(it)
            return
        }
        imageView.setImageBitmap(null)
        imageExecutor.execute {
            val bitmap = fetchBitmap(url, card) ?: return@execute
            bitmapCache[cacheKey] = bitmap
            runOnUiThread {
                if (imageView.tag == cacheKey) imageView.setImageBitmap(bitmap)
            }
        }
    }

    private fun fetchBitmap(url: String, card: Postcard): Bitmap? {
        val urls = mutableListOf(url)
        if (card.img.isNullOrEmpty() && card.sheet >= 0) {
            urls.add("$BASE/sheets/sheet${card.sheet}.webp")
        }
        for (candidate in urls) {
            try {
                val conn = URL(candidate).openConnection() as HttpURLConnection
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                conn.setRequestProperty("User-Agent", "FakeGPSAndroid/1.0")
                try {
                    if (conn.responseCode != HttpURLConnection.HTTP_OK) continue
                    val full = conn.inputStream.use { BitmapFactory.decodeStream(it) }
                        ?: continue
                    return if (card.img.isNullOrEmpty() && card.sheet >= 0) {
                        val w = full.width / 2
                        val h = full.height / 2
                        Bitmap.createBitmap(
                            full,
                            card.sx.coerceIn(0, 1) * w,
                            card.sy.coerceIn(0, 1) * h,
                            w, h
                        )
                    } else {
                        full
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (_: Exception) {
                // try next candidate URL
            }
        }
        return null
    }

    private inner class PostcardAdapter(
        private val cards: List<Postcard>
    ) : BaseAdapter() {
        override fun getCount(): Int = cards.size
        override fun getItem(position: Int): Postcard = cards[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val card = cards[position]
            val cell: LinearLayout
            val image: ImageView
            val label: TextView
            if (convertView is LinearLayout && convertView.childCount == 2) {
                cell = convertView
                image = cell.getChildAt(0) as ImageView
                label = cell.getChildAt(1) as TextView
            } else {
                cell = LinearLayout(this@PostcardsActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundColor(Color.WHITE)
                    setPadding(dp(6), dp(6), dp(6), dp(6))
                }
                image = ImageView(this@PostcardsActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(130)
                    )
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(Color.parseColor("#EEEEEE"))
                }
                label = TextView(this@PostcardsActivity).apply {
                    textSize = 12f
                    gravity = Gravity.CENTER
                    setPadding(0, dp(4), 0, 0)
                }
                cell.addView(image)
                cell.addView(label)
            }
            val mark = when {
                card.id in wrong -> "⚠ "
                card.id in collected -> "✓ "
                else -> ""
            }
            label.text = "$mark${card.topic} · ${card.spot}\n${card.coord ?: "❓ unknown"}"
            loadImage(card, image)
            return cell
        }
    }
}
