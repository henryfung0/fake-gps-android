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
import android.widget.CheckBox
import android.widget.EditText
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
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
    private lateinit var grid: GridView
    private lateinit var loadMoreBtn: Button
    private lateinit var menuBtn: Button
    private lateinit var menuPanel: ScrollView
    private lateinit var menuContent: LinearLayout
    private lateinit var mapTabBtn: Button
    private lateinit var postcardsTabBtn: Button
    private lateinit var settingsTabBtn: Button
    private var sources: List<String> = emptyList()
    private var offsets: List<String> = emptyList()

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

    override fun onResume() {
        super.onResume()
        // Language / Google / settings may have changed in the Settings tab
        val before = lang
        authToken = prefs.getString("token", null)
        userLabel = prefs.getString("user", "") ?: ""
        try {
            val st = prefs.getString("settings", null)
            if (st != null) applySettingsJson(JSONObject(st), updateUi = false)
            collected.clear()
            collected.addAll(jsonArrayToSet(JSONArray(prefs.getString("collected", "[]"))))
            wrong.clear()
            wrong.addAll(jsonArrayToSet(JSONArray(prefs.getString("wrong", "[]"))))
        } catch (_: Exception) {
        }
        if (::mapTabBtn.isInitialized) {
            updateSettingsUi()
            if (allCards.isNotEmpty()) applyFilters()
        }
        if (before != lang) renderGrid()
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

    private fun t(key: String): String {
        val zh = mapOf(
            "map" to "地圖", "postcards" to "明信片", "settings" to "設定",
            "search" to "搜尋類別 / 來源 / 座標", "collected" to "已收集",
            "fly" to "✈ 飛過去", "category" to "類別", "source" to "來源",
            "spot" to "地點", "location" to "🕐 時區", "order" to "排序",
            "columns" to "欄數", "hide" to "隱藏", "all" to "全部",
            "hideCollected" to "隱藏已收集", "hideError" to "隱藏錯誤",
            "hideUnknown" to "隱藏未知座標", "newest" to "最新在前",
            "oldest" to "最舊在前", "loadMore" to "載入更多",
            "loading" to "正在從 henrypc.vercel.app 載入明信片…",
            "unknownCoord" to "❓ 未知"
        )
        val ja = mapOf(
            "map" to "マップ", "postcards" to "ポストカード", "settings" to "設定",
            "search" to "カテゴリ / ソース / 座標を検索", "collected" to "収集済み",
            "fly" to "✈ 飛ぶ", "category" to "カテゴリ", "source" to "ソース",
            "spot" to "スポット", "location" to "🕐 タイムゾーン", "order" to "並び順",
            "columns" to "列数", "hide" to "隠す", "all" to "すべて",
            "hideCollected" to "収集済みを隠す", "hideError" to "エラーを隠す",
            "hideUnknown" to "座標不明を隠す", "newest" to "新しい順",
            "oldest" to "古い順", "loadMore" to "もっと読み込む",
            "loading" to "henrypc.vercel.app から読み込み中…",
            "unknownCoord" to "❓ 不明"
        )
        val en = mapOf(
            "map" to "Map", "postcards" to "Postcards", "settings" to "Settings",
            "search" to "Search category / source / coordinate", "collected" to "Collected",
            "fly" to "✈ Fly there", "category" to "Category", "source" to "Source",
            "spot" to "Spot", "location" to "🕐 Timezone", "order" to "Order",
            "columns" to "Columns", "hide" to "Hide", "all" to "All",
            "hideCollected" to "Hide collected", "hideError" to "Hide error",
            "hideUnknown" to "Hide unknown coordinate", "newest" to "Newest first",
            "oldest" to "Oldest first", "loadMore" to "Load more",
            "loading" to "Loading postcards from henrypc.vercel.app…",
            "unknownCoord" to "❓ unknown"
        )
        return (when (lang) { "zh" -> zh; "ja" -> ja; else -> en })[key] ?: en[key] ?: key
    }

    /** UTC offset label from longitude (approx., like a solar timezone).
     *  Unknown-coordinate cards return null and always pass the filter. */
    private fun offsetOf(card: Postcard): String? {
        val lng = card.longitude ?: return null
        val o = Math.round(lng / 15.0).toInt().coerceIn(-12, 14)
        return "UTC" + if (o >= 0) "+$o" else "$o"
    }

    private fun isFavorite(card: Postcard): Boolean {
        val lat = card.latitude ?: return false
        val lng = card.longitude ?: return false
        return MockLocationState.loadFavorites(this).any {
            kotlin.math.abs(it.latitude - lat) < 1e-9 &&
                kotlin.math.abs(it.longitude - lng) < 1e-9
        }
    }

    private fun toggleFavorite(card: Postcard) {
        val lat = card.latitude; val lng = card.longitude
        if (lat == null || lng == null || !MockLocationState.isValidCoordinate(lat, lng)) {
            Toast.makeText(this, "No coordinate — cannot favorite", Toast.LENGTH_SHORT).show()
            return
        }
        val favs = MockLocationState.loadFavorites(this)
        val existing = favs.firstOrNull {
            kotlin.math.abs(it.latitude - lat) < 1e-9 &&
                kotlin.math.abs(it.longitude - lng) < 1e-9
        }
        if (existing != null) {
            favs.remove(existing)
            Toast.makeText(this, "Removed from favorites", Toast.LENGTH_SHORT).show()
        } else {
            favs.add(FavoritePlace("${card.topic} postcard ${card.coord ?: ""}".trim(), lat, lng))
            Toast.makeText(this, "★ Added to favorites", Toast.LENGTH_SHORT).show()
        }
        MockLocationState.saveFavorites(this, favs)
        renderGrid()
    }

    private fun toggleCollected(card: Postcard) {
        if (card.id in collected) collected.remove(card.id) else collected.add(card.id)
        persistLocal(); schedulePush(); applyFilters()
    }

    // Match the Map page theme (colors.xml / bg_* drawables)
    private fun styleButton(b: Button, primary: Boolean = false): Button = b.apply {
        setBackgroundResource(if (primary) R.drawable.bg_button_start else R.drawable.bg_button_secondary)
        setTextColor(if (primary) Color.WHITE else getColor(R.color.text_primary))
        isAllCaps = false
        minHeight = 0
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(getColor(R.color.bg_screen))
        }

        // Tabs: Map / Postcards / Settings (language + Google live in Settings)
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        mapTabBtn = Button(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
            styleButton(this)
            setOnClickListener { finish() }
        }
        postcardsTabBtn = Button(this).apply {
            isEnabled = false
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(8) }
            styleButton(this)
        }
        settingsTabBtn = Button(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(8) }
            styleButton(this)
            setOnClickListener {
                startActivity(Intent(this@PostcardsActivity, SettingsActivity::class.java))
            }
        }
        tabs.addView(mapTabBtn); tabs.addView(postcardsTabBtn); tabs.addView(settingsTabBtn)
        root.addView(tabs)

        // Top-left menu button + search (menu expands below, like the website)
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        menuBtn = Button(this).apply {
            text = "☰"
            textSize = 18f
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(42))
            styleButton(this)
            setOnClickListener {
                val open = menuPanel.visibility != View.VISIBLE
                menuPanel.visibility = if (open) View.VISIBLE else View.GONE
                text = if (open) "✕" else "☰"
            }
        }
        searchInput = EditText(this).apply {
            setSingleLine(true)
            textSize = 14f
            setBackgroundResource(R.drawable.bg_input)
            setTextColor(getColor(R.color.text_primary))
            setHintTextColor(getColor(R.color.text_secondary))
            setPadding(dp(12), 0, dp(12), 0)
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginStart = dp(8) }
        }
        topRow.addView(menuBtn); topRow.addView(searchInput)
        root.addView(topRow)

        // Scrolling settings menu: Category / Source / Spot / Timezone /
        // Order / Columns / Hide — same settings as the website, synced.
        menuContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(12))
        }
        menuPanel = ScrollView(this).apply {
            visibility = View.GONE
            setBackgroundResource(R.drawable.bg_card)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(440)
            ).apply { topMargin = dp(8) }
            addView(menuContent)
        }
        root.addView(menuPanel)

        statusText = TextView(this).apply {
            textSize = 13f
            setTextColor(getColor(R.color.text_secondary))
            setPadding(0, dp(8), 0, dp(4))
        }
        root.addView(statusText)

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
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44)
            ).apply { topMargin = dp(8) }
            styleButton(this)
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
        grid.setOnItemClickListener { _, _, position, _ ->
            val card = filtered.getOrNull(position) ?: return@setOnItemClickListener
            showCardDialog(card)
        }
        updateSettingsUi()
    }

    private fun menuSectionTitle(title: String, onAll: (() -> Unit)?) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        row.addView(TextView(this).apply {
            text = title; textSize = 15f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (onAll != null) row.addView(Button(this).apply {
            text = t("all"); textSize = 12f
            layoutParams = LinearLayout.LayoutParams(dp(72), dp(34))
            styleButton(this)
            setOnClickListener { onAll() }
        })
        menuContent.addView(row)
    }

    private fun menuCheck(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        val cb = CheckBox(this).apply {
            text = label; textSize = 13f
            setTextColor(getColor(R.color.text_primary))
            isChecked = checked
            setPadding(dp(4), dp(2), 0, dp(2))
        }
        cb.setOnCheckedChangeListener { _, isChecked -> onChange(isChecked) }
        menuContent.addView(cb)
    }

    private fun exclusionSection(
        title: String,
        items: List<Pair<String, String>>,
        excluded: MutableSet<String>
    ) {
        menuSectionTitle(title) {
            excluded.clear(); persistLocal(); schedulePush()
            updateSettingsUi(); applyFilters()
        }
        for ((value, label) in items) {
            menuCheck(label, value !in excluded) { checked ->
                if (checked) excluded.remove(value) else excluded.add(value)
                persistLocal(); schedulePush(); applyFilters()
            }
        }
    }

    private fun rebuildMenu() {
        if (!::menuContent.isInitialized) return
        menuContent.removeAllViews()
        val catCounts = allCards.groupingBy { it.topic }.eachCount()
        exclusionSection(
            t("category"),
            topics.map { it to "$it (${catCounts[it] ?: 0})" },
            catEx
        )
        val srcCounts = allCards.groupingBy { it.source }.eachCount()
        exclusionSection(
            t("source"),
            sources.map { it to "$it (${srcCounts[it] ?: 0})" },
            srcEx
        )
        val spots = listOf("mushroom", "flower", "hidden", "unknown")
        val spotCounts = allCards.groupingBy { it.spot }.eachCount()
        exclusionSection(
            t("spot"),
            spots.map { it to "$it (${spotCounts[it] ?: 0})" },
            spotEx
        )
        val tzCounts = allCards.mapNotNull { offsetOf(it) }.groupingBy { it }.eachCount()
        exclusionSection(
            t("location"),
            offsets.map { it to "$it (${tzCounts[it] ?: 0})" },
            tzEx
        )

        menuSectionTitle(t("order"), null)
        val orderRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((value, label) in listOf("newest" to t("newest"), "oldest" to t("oldest"))) {
            orderRow.addView(Button(this).apply {
                text = label; textSize = 12f
                layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply {
                    if (value == "oldest") marginStart = dp(8)
                }
                styleButton(this, primary = sortOrder == value)
                setOnClickListener {
                    sortOrder = value; onSettingsChanged()
                }
            })
        }
        menuContent.addView(orderRow)

        menuSectionTitle("${t("columns")}: $cols", null)
        menuContent.addView(SeekBar(this).apply {
            max = 9
            progress = cols - 1
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40)
            )
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        cols = progress + 1
                        if (::grid.isInitialized) grid.numColumns = cols
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) { onSettingsChanged() }
            })
        })

        menuSectionTitle(t("hide"), null)
        menuCheck(t("hideCollected"), hideCollected) {
            hideCollected = it; persistLocal(); schedulePush(); applyFilters()
        }
        menuCheck(t("hideError"), hideError) {
            hideError = it; persistLocal(); schedulePush(); applyFilters()
        }
        menuCheck(t("hideUnknown"), hideUnknown) {
            hideUnknown = it; persistLocal(); schedulePush(); applyFilters()
        }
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
        // Google sign-in lives in the Settings tab now.
    }

    private fun updateSettingsUi() {
        if (!::mapTabBtn.isInitialized) return
        mapTabBtn.text = t("map")
        postcardsTabBtn.text = t("postcards")
        settingsTabBtn.text = t("settings")
        searchInput.hint = t("search")
        loadMoreBtn.text = t("loadMore")
        if (allCards.isEmpty()) statusText.text = t("loading")
        if (::grid.isInitialized) grid.numColumns = cols
        rebuildMenu()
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
                    val srcCounts = cards.groupingBy { it.source }.eachCount()
                    val priority = listOf("Instagram", "Facebook", "Threads")
                    sources = srcCounts.keys.sortedWith(
                        compareBy<String> {
                            val i = priority.indexOf(it)
                            if (i >= 0) i else priority.size
                        }.thenByDescending { srcCounts[it] ?: 0 }
                    )
                    offsets = cards.mapNotNull { offsetOf(it) }.distinct()
                        .sortedBy { it.removePrefix("UTC").toIntOrNull() ?: 0 }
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
        filtered = allCards.filter { card ->
            card.topic !in catEx &&
                card.source !in srcEx &&
                card.spot !in spotEx &&
                (offsetOf(card)?.let { it !in tzEx } ?: true) &&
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
            "${filtered.size} ${t("postcards")} · ${collected.size} ${t("collected")}"
        grid.adapter = PostcardAdapter(visible)
        loadMoreBtn.visibility = if (filtered.size > shown) View.VISIBLE else View.GONE
    }

    private fun showCardDialog(card: Postcard) {
        val lat = card.latitude
        val lng = card.longitude
        val hasCoord = lat != null && lng != null &&
            MockLocationState.isValidCoordinate(lat, lng)
        val message = buildString {
            append(card.topic).append(" · ").append(card.spot)
            if (card.source.isNotEmpty()) append(" · ").append(card.source)
            append("\n").append(card.coord ?: "Unknown coordinate")
        }
        val view = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
            setBackgroundColor(getColor(R.color.bg_card))
        }
        view.addView(TextView(this).apply {
            text = message; textSize = 14f
            setTextColor(getColor(R.color.text_primary))
        })
        val dialogRef = arrayOfNulls<AlertDialog>(1)
        fun favName() = "${card.topic} postcard ${card.coord ?: ""}".trim()
        fun isFav() = hasCoord && MockLocationState.loadFavorites(this).any {
            kotlin.math.abs(it.latitude - lat!!) < 1e-9 &&
                kotlin.math.abs(it.longitude - lng!!) < 1e-9
        }
        val mainRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        val favBtn = Button(this).apply {
            text = if (isFav()) "★ Favorited" else "☆ Add to favorite"
            isEnabled = hasCoord && !isFav()
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
            styleButton(this)
            setOnClickListener {
                if (!hasCoord) return@setOnClickListener
                val favs = MockLocationState.loadFavorites(this@PostcardsActivity)
                if (favs.none {
                        kotlin.math.abs(it.latitude - lat!!) < 1e-9 &&
                            kotlin.math.abs(it.longitude - lng!!) < 1e-9
                    }) {
                    favs.add(FavoritePlace(favName(), lat!!, lng!!))
                    MockLocationState.saveFavorites(this@PostcardsActivity, favs)
                }
                text = "★ Favorited"; isEnabled = false
                Toast.makeText(
                    this@PostcardsActivity, "Added to favorites", Toast.LENGTH_SHORT
                ).show()
            }
        }
        val flyBtn = Button(this).apply {
            text = "✈ Fly there"
            isEnabled = hasCoord
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                marginStart = dp(8)
            }
            styleButton(this, primary = true)
            setOnClickListener {
                if (hasCoord) flyThere(card, lat!!, lng!!)
            }
        }
        mainRow.addView(favBtn); mainRow.addView(flyBtn)
        view.addView(mainRow)
        if (!hasCoord) view.addView(TextView(this).apply {
            text = "No coordinate — cannot favorite or fly there."
            textSize = 12f; setTextColor(getColor(R.color.text_secondary))
            setPadding(0, dp(8), 0, 0)
        })
        // Secondary actions (kept from before): collected / report / source
        val subRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        fun subBtn(label: String, action: () -> Unit) = Button(this).apply {
            text = label; textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f)
            styleButton(this)
            setOnClickListener { action() }
        }
        subRow.addView(subBtn(
            if (card.id in collected) "✓ Collected" else "Mark collected"
        ) {
            if (card.id in collected) collected.remove(card.id) else collected.add(card.id)
            persistLocal(); schedulePush(); applyFilters(); dialogRef[0]?.dismiss()
        })
        subRow.addView(subBtn(
            if (card.id in wrong) "⚠ Reported" else "Report error"
        ) {
            if (card.id in wrong) wrong.remove(card.id) else wrong.add(card.id)
            persistLocal(); schedulePush(); applyFilters(); dialogRef[0]?.dismiss()
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)
        })
        if (card.sourceUrl.isNotEmpty()) subRow.addView(subBtn("Open source") {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(card.sourceUrl)))
            } catch (_: Exception) {
                Toast.makeText(this, "Cannot open source", Toast.LENGTH_SHORT).show()
            }
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)
        })
        view.addView(subRow)
        dialogRef[0] = AlertDialog.Builder(this)
            .setTitle("Postcard")
            .setView(view)
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Jump back to Map with the coordinate filled in, ready for Start mocking.
     *  Does NOT start/update mocking — the user presses Start on the Map page. */
    private fun flyThere(card: Postcard, lat: Double, lng: Double) {
        MockLocationState.saveLastLocation(this, lat, lng)
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_FLY_LAT, lat)
            putExtra(MainActivity.EXTRA_FLY_LNG, lng)
        }
        startActivity(intent)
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

    private class CellHolder(
        val image: ImageView,
        val label: TextView,
        val collectedBtn: Button,
        val starBtn: Button,
        val flyBtn: Button
    )

    private inner class PostcardAdapter(
        private val cards: List<Postcard>
    ) : BaseAdapter() {
        override fun getCount(): Int = cards.size
        override fun getItem(position: Int): Postcard = cards[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val card = cards[position]
            val cell: LinearLayout
            val holder: CellHolder
            if (convertView is LinearLayout && convertView.tag is CellHolder) {
                cell = convertView
                holder = cell.tag as CellHolder
            } else {
                cell = LinearLayout(this@PostcardsActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.bg_card)
                    setPadding(dp(6), dp(6), dp(6), dp(6))
                }
                val image = ImageView(this@PostcardsActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(130)
                    )
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(getColor(R.color.bg_input))
                }
                val label = TextView(this@PostcardsActivity).apply {
                    textSize = 12f
                    setTextColor(getColor(R.color.text_primary))
                    gravity = Gravity.CENTER
                    setPadding(0, dp(4), 0, dp(4))
                }
                // Bottom row: Collected (bottom-left) · ☆ favorite · Fly there
                val bottomRow = LinearLayout(this@PostcardsActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val collectedBtn = Button(this@PostcardsActivity).apply {
                    textSize = 11f
                    layoutParams = LinearLayout.LayoutParams(0, dp(38), 1.2f)
                    styleButton(this)
                }
                val starBtn = Button(this@PostcardsActivity).apply {
                    textSize = 16f
                    layoutParams = LinearLayout.LayoutParams(dp(42), dp(38)).apply {
                        marginStart = dp(4)
                    }
                    styleButton(this)
                }
                val flyBtn = Button(this@PostcardsActivity).apply {
                    textSize = 11f
                    layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f).apply {
                        marginStart = dp(4)
                    }
                    styleButton(this, primary = true)
                }
                bottomRow.addView(collectedBtn)
                bottomRow.addView(starBtn)
                bottomRow.addView(flyBtn)
                cell.addView(image)
                cell.addView(label)
                cell.addView(bottomRow)
                holder = CellHolder(image, label, collectedBtn, starBtn, flyBtn)
                cell.tag = holder
            }
            val mark = if (card.id in wrong) "⚠ " else ""
            holder.label.text =
                "$mark${card.topic} · ${card.spot}\n${card.coord ?: t("unknownCoord")}"
            holder.collectedBtn.text =
                (if (card.id in collected) "✓ " else "") + t("collected")
            holder.collectedBtn.setOnClickListener { toggleCollected(card) }
            val fav = isFavorite(card)
            holder.starBtn.text = if (fav) "★" else "☆"
            holder.starBtn.setTextColor(
                if (fav) Color.parseColor("#FACC15") else getColor(R.color.text_primary)
            )
            holder.starBtn.contentDescription = "Favorite"
            holder.starBtn.setOnClickListener { toggleFavorite(card) }
            val lat = card.latitude; val lng = card.longitude
            val hasCoord = lat != null && lng != null &&
                MockLocationState.isValidCoordinate(lat, lng)
            holder.flyBtn.text = t("fly")
            holder.flyBtn.isEnabled = hasCoord
            holder.flyBtn.alpha = if (hasCoord) 1f else 0.4f
            holder.flyBtn.setOnClickListener {
                if (hasCoord) flyThere(card, lat!!, lng!!)
            }
            loadImage(card, holder.image)
            return cell
        }
    }
}
