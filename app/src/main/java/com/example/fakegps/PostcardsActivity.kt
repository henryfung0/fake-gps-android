package com.example.fakegps

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.animation.OvershootInterpolator
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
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

object PostcardsStore {
    @Volatile var cards: List<Postcard>? = null
    @Volatile var topics: List<String> = emptyList()
    @Volatile var sources: List<String> = emptyList()
    @Volatile var offsets: List<String> = emptyList()
    val bitmapCache = ConcurrentHashMap<String, Bitmap>()
    val faviconCache = ConcurrentHashMap<String, Bitmap>()
    val tileCache = ConcurrentHashMap<String, Bitmap>()
}

class PostcardsActivity : Activity() {

    companion object {
        private const val TAG = "PostcardsActivity"
        private const val BASE = "https://henrypc.vercel.app"
        private const val PAGE_SIZE = 60

        // Spot card colors: same palette as the website's dark theme.
        private val SPOT_BG = mapOf(
            "mushroom" to 0xFF3A2721.toInt(),
            "flower" to 0xFF382431.toInt(),
            "hidden" to 0xFF2C2942.toInt(),
            "unknown" to 0xFF26313A.toInt()
        )

        private val TOPIC_DRAWABLE = mapOf(
            "one-piece" to R.drawable.ic_topic_one_piece,
            "pokemon" to R.drawable.ic_topic_pokemon,
            "minions" to R.drawable.ic_topic_minions,
            "sanrio" to R.drawable.ic_topic_sanrio,
            "anime" to R.drawable.ic_topic_anime,
            "disney" to R.drawable.ic_topic_disney,
            "snoopy" to R.drawable.ic_topic_snoopy,
            "ghibli" to R.drawable.ic_topic_ghibli,
            "dragon-ball" to R.drawable.ic_topic_dragon_ball,
            "gundam" to R.drawable.ic_topic_gundam,
            "mario" to R.drawable.ic_topic_mario
        )

        private val TOPIC_EMOJI = mapOf(
            "cat" to "🐱",
            "animals" to "🦁",
            "cartoon" to "📺",
            "mural" to "🎨",
            "dog" to "🐶",
            "bird" to "🐦",
            "frog" to "🐸",
            "rabbit" to "🐰",
            "unknown" to "❓"
        )

        private val TOPIC_NAMES: Map<String, Triple<String, String, String>> = mapOf(
            "all" to Triple("All", "全部", "すべて"),
            "cat" to Triple("Cat", "貓", "猫"),
            "pokemon" to Triple("Pokémon", "寶可夢", "ポケモン"),
            "minions" to Triple("Minions", "小黃人", "ミニオン"),
            "sanrio" to Triple("Sanrio", "三麗鷗", "サンリオ"),
            "disney" to Triple("Disney", "迪士尼", "ディズニー"),
            "snoopy" to Triple("Snoopy", "史努比", "スヌーピー"),
            "ghibli" to Triple("Ghibli", "吉卜力", "ジブリ"),
            "anime" to Triple("Anime", "動漫", "アニメ"),
            "one-piece" to Triple("One Piece", "海賊王", "ワンピース"),
            "dragon-ball" to Triple("Dragon Ball", "七龍珠", "ドラゴンボール"),
            "gundam" to Triple("Gundam", "高達", "ガンダム"),
            "animals" to Triple("Animals", "動物", "動物"),
            "mario" to Triple("Mario", "瑪利歐", "マリオ"),
            "cartoon" to Triple("Cartoon", "卡通", "カートゥーン"),
            "mural" to Triple("Mural", "壁畫", "壁画"),
            "dog" to Triple("Dog", "狗", "犬"),
            "bird" to Triple("Bird", "鳥", "鳥"),
            "frog" to Triple("Frog", "青蛙", "カエル"),
            "rabbit" to Triple("Rabbit", "兔", "ウサギ"),
            "unknown" to Triple("Unknown", "未知", "不明")
        )

        fun topicLabelFor(topic: String, lang: String): String {
            val t = TOPIC_NAMES[topic] ?: return topic
            return when (lang) {
                "zh" -> t.second
                "ja" -> t.third
                else -> t.first
            }
        }

        fun topicEmojiFor(topic: String): String = TOPIC_EMOJI[topic] ?: "❓"

        fun topicDrawableFor(topic: String): Int? = TOPIC_DRAWABLE[topic]
    }

    private lateinit var statusText: TextView
    private lateinit var searchInput: EditText
    private lateinit var grid: RecyclerView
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
    // Favorites sync (same favTs rule as website): cardId -> signed ts,
    // +ts starred, -ts un-starred; merge by largest |ts|.
    private val favTs = mutableMapOf<String, Long>()
    // Not interested sync (same niTs rule as website): cardId -> signed ts,
    // +ts dragged away, -ts brought back; merge by largest |ts|.
    private val niTs = mutableMapOf<String, Long>()
    // Favorite filter section (like Spot on the website): excluded classes
    // among "favorite" / "notinterested" / "others". Default hides
    // Not interested, same as the website.
    private var favEx = mutableSetOf("notinterested")
    private var lang = Loc.DEFAULT
    private var uiLang: String = Loc.DEFAULT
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
    private var favPreviewContainerId = 0
    private var mapPreviewContainerId = 0

    private val expandedDetails = mutableSetOf<String>()

    private var allCards: List<Postcard> = emptyList()
    private var filtered: List<Postcard> = emptyList()
    private var shown = PAGE_SIZE
    private var savedScrollPosition: Int = 0
    private val imageExecutor = Executors.newFixedThreadPool(4)
    private val bitmapCache = PostcardsStore.bitmapCache
    private val faviconCache = PostcardsStore.faviconCache
    private val tileCache = PostcardsStore.tileCache

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Loc.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        uiLang = Loc.currentLang(this)
        prefs = getSharedPreferences("henrypc_sync", Context.MODE_PRIVATE)
        loadLocalState()
        buildUi()
        updateSettingsUi() // Set tab text immediately
        val fromLogin = handleAuthIntent(intent)
        val cached = PostcardsStore.cards
        if (cached != null) {
            allCards = cached
            topics = PostcardsStore.topics
            sources = PostcardsStore.sources
            offsets = PostcardsStore.offsets
            filtersReady = true
            seedFavTsFromMap()
            mirrorFavTsToMap()
            updateSettingsUi()
            applyFilters()
        } else {
            loadCards()
        }
        if (!fromLogin && authToken != null) fetchStateAndMerge()
    }

    override fun onResume() {
        super.onResume()
        if (Loc.currentLang(this) != uiLang) {
            recreate()
            return
        }
        authToken = prefs.getString("token", null)
        userLabel = prefs.getString("user", "") ?: ""
        try {
            val st = prefs.getString("settings", null)
            if (st != null) applySettingsJson(JSONObject(st), updateUi = false)
            collected.clear()
            collected.addAll(jsonArrayToSet(JSONArray(prefs.getString("collected", "[]"))))
            wrong.clear()
            wrong.addAll(jsonArrayToSet(JSONArray(prefs.getString("wrong", "[]"))))
            favTs.clear()
            favTs.putAll(jsonObjectToFavTs(JSONObject(prefs.getString("favTs", "{}"))))
            niTs.clear()
            niTs.putAll(jsonObjectToFavTs(JSONObject(prefs.getString("niTs", "{}"))))
        } catch (e: Exception) {
            AppLog.warn("Failed to reload local postcards state", e, tag = TAG)
        }
        if (::mapTabBtn.isInitialized) {
            updateSettingsUi()
            if (allCards.isNotEmpty()) {
                applyFilters()
                if (savedScrollPosition > 0) {
                    grid.post {
                        val layoutManager = grid.layoutManager as? GridLayoutManager
                        layoutManager?.scrollToPositionWithOffset(savedScrollPosition, 0)
                    }
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        val layoutManager = grid.layoutManager as? GridLayoutManager
        if (layoutManager != null) {
            savedScrollPosition = layoutManager.findFirstVisibleItemPosition()
        }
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

    private fun spotOf(card: Postcard): String =
        if (card.spot in SPOT_BG) card.spot else "unknown"

    private fun topicLabel(topic: String): String {
        val t = TOPIC_NAMES[topic] ?: return topic
        return when (uiLang) {
            "zh" -> t.second
            "ja" -> t.third
            else -> t.first
        }
    }

    private fun topicLabelOf(card: Postcard): String = topicLabel(card.topic)

    private fun formatAdded(iso: String): String {
        if (iso.isBlank()) return ""
        val m = Regex("^\\d{4}-\\d{2}-\\d{2}").find(iso.trim())
        return if (m != null) m.value.substring(2) else iso
    }

    private fun localTimeForOffset(offset: String): String {
        return try {
            val tz = TimeZone.getTimeZone("GMT" + offset.removePrefix("UTC"))
            val locale = when (uiLang) {
                "zh" -> Locale.TRADITIONAL_CHINESE
                "ja" -> Locale.JAPANESE
                else -> Locale.ENGLISH
            }
            val fmt = SimpleDateFormat("EEE HH:mm", locale)
            fmt.timeZone = tz
            fmt.format(Date())
        } catch (_: Exception) {
            ""
        }
    }

    private fun isSocialSource(source: String, sourceUrl: String): Boolean {
        val x = (source + " " + sourceUrl).lowercase(Locale.US)
        return x.contains("instagram") || x.contains("facebook") || x.contains("threads")
    }

    private fun sourceDomain(source: String): String {
        val x = source.lowercase(Locale.US)
        return when {
            x.contains("threads") -> "threads.net"
            x.contains("facebook") -> "facebook.com"
            x.contains("instagram") -> "instagram.com"
            x.contains("pikoohiong") -> "pikoohiong.com"
            x.contains("pikminposts") -> "pikminposts.com"
            x.contains("pickmin") -> "pickmin-postcards.vercel.app"
            x.contains("talllkai") -> "pikmin.talllkai.com"
            x.contains("shanpik") -> "shanpik.com"
            x.contains("liuxvuse") -> "liuxvuse.github.io"
            x.contains("bobogame") -> "bobogameguides.com"
            x == "x" || x.contains("twitter") -> "x.com"
            x.contains("reddit") -> "reddit.com"
            else -> ""
        }
    }

    private fun sourceIcon(source: String): String {
        val x = source.lowercase(Locale.US)
        return when {
            x.contains("threads") -> "🧵"
            x.contains("facebook") -> "📘"
            x.contains("instagram") -> "📸"
            x.contains("pikoohiong") -> "🍄"
            x.contains("pikminposts") -> "📮"
            x.contains("pickmin") -> "🎴"
            x.contains("talllkai") -> "🗺️"
            x.contains("shanpik") -> "🌼"
            x.contains("liuxvuse") -> "📍"
            x.contains("bobogame") -> "🎮"
            x == "x" || x.contains("twitter") -> "𝕏"
            x.contains("reddit") -> "🤖"
            else -> "🌐"
        }
    }

    private fun spotLabel(spot: String): String = when (spot) {
        "mushroom" -> getString(R.string.spot_mushroom)
        "flower" -> getString(R.string.spot_flower)
        "hidden" -> getString(R.string.spot_hidden)
        "unknown" -> getString(R.string.spot_unknown)
        else -> spot
    }

    /** UTC offset label from longitude (approx., like a solar timezone).
     *  Unknown-coordinate cards return null and always pass the filter. */
    private fun offsetOf(card: Postcard): String? {
        val lng = card.longitude ?: return null
        val o = Math.round(lng / 15.0).toInt().coerceIn(-12, 14)
        return "UTC" + if (o >= 0) "+$o" else "$o"
    }

    private fun mapFavoriteFor(card: Postcard): FavoritePlace? {
        val lat = card.latitude ?: return null
        val lng = card.longitude ?: return null
        return MockLocationState.loadFavorites(this).firstOrNull {
            kotlin.math.abs(it.latitude - lat) < 1e-9 &&
                kotlin.math.abs(it.longitude - lng) < 1e-9
        }
    }

    private fun isFavorite(card: Postcard): Boolean {
        val ts = favTs[card.id]
        if (ts != null) return ts > 0
        // Pre-sync stars live only in Map favorites; seedFavTsFromMap()
        // converts them to favTs once cards are loaded.
        return mapFavoriteFor(card) != null
    }

    private fun isNotInterested(card: Postcard): Boolean = (niTs[card.id] ?: 0L) > 0L

    /** Drag left/right (or dialog button) toggles Not interested. Nothing
     *  is deleted; dragging again / Undo brings the card back. */
    private fun toggleNotInterested(card: Postcard) {
        val now = System.currentTimeMillis()
        val marking = !isNotInterested(card)
        niTs[card.id] = if (marking) now else -now
        Toast.makeText(
            this,
            if (marking) R.string.toast_not_interested
            else R.string.toast_undo_not_interested,
            Toast.LENGTH_SHORT
        ).show()
        persistLocal()
        schedulePush()
        updateSettingsUi()
        applyFilters()
    }

    /** One-time: turn existing Map-favorite stars into favTs (+1, so any
     *  real website star/un-star timestamp wins over the seed). */
    private fun seedFavTsFromMap() {
        if (prefs.getBoolean("favSeeded", false) || allCards.isEmpty()) return
        var changed = false
        for (card in allCards) {
            if (card.id !in favTs && mapFavoriteFor(card) != null) {
                favTs[card.id] = 1L
                changed = true
            }
        }
        prefs.edit().putBoolean("favSeeded", true).apply()
        if (changed) { persistLocal(); schedulePush() }
    }

    /** After a sync merge, mirror favTs into Map favorites for known cards
     *  so the Favorites page / Fly there match the website star. */
    private fun mirrorFavTsToMap() {
        if (allCards.isEmpty()) return
        val favs = MockLocationState.loadFavorites(this)
        var changed = false
        for (card in allCards) {
            val ts = favTs[card.id] ?: continue
            val lat = card.latitude; val lng = card.longitude
            if (lat == null || lng == null) continue
            val existing = favs.firstOrNull {
                kotlin.math.abs(it.latitude - lat) < 1e-9 &&
                    kotlin.math.abs(it.longitude - lng) < 1e-9
            }
            if (ts > 0 && existing == null) {
                favs.add(FavoritePlace(topicLabel(card.topic), lat, lng))
                changed = true
            } else if (ts < 0 && existing != null) {
                favs.remove(existing)
                changed = true
            }
        }
        if (changed) MockLocationState.saveFavorites(this, favs)
    }

    private fun toggleFavorite(card: Postcard) {
        val now = System.currentTimeMillis()
        val starring = !isFavorite(card)
        favTs[card.id] = if (starring) now else -now
        // Keep Map favorites in step when the card has a coordinate.
        val lat = card.latitude; val lng = card.longitude
        if (lat != null && lng != null && MockLocationState.isValidCoordinate(lat, lng)) {
            val favs = MockLocationState.loadFavorites(this)
            val existing = favs.firstOrNull {
                kotlin.math.abs(it.latitude - lat) < 1e-9 &&
                    kotlin.math.abs(it.longitude - lng) < 1e-9
            }
            if (starring && existing == null) {
                favs.add(FavoritePlace(topicLabel(card.topic), lat, lng))
            } else if (!starring && existing != null) {
                favs.remove(existing)
            }
            MockLocationState.saveFavorites(this, favs)
        }
        Toast.makeText(
            this,
            if (starring) R.string.toast_added_favorite else R.string.toast_removed_favorite,
            Toast.LENGTH_SHORT
        ).show()
        persistLocal()
        schedulePush()
        renderGrid()
    }

    private fun copyCoord(coord: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("coord", coord))
        Toast.makeText(this, R.string.toast_copied, Toast.LENGTH_SHORT).show()
    }

    private fun openSourceUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            AppLog.warn("Cannot open postcard source", e, tag = TAG)
            Toast.makeText(this, R.string.toast_cannot_open_source, Toast.LENGTH_SHORT).show()
        }
    }

    // Match the Map page theme (colors.xml / bg_* drawables)
    private fun styleButton(b: Button, primary: Boolean = false): Button = b.apply {
        setBackgroundResource(if (primary) R.drawable.bg_button_start else R.drawable.bg_button_secondary)
        setTextColor(if (primary) Color.WHITE else getColor(R.color.text_primary))
        isAllCaps = false
        minHeight = 0
    }

    private fun cardBackground(spot: String, wrong: Boolean): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(SPOT_BG[spot] ?: SPOT_BG["unknown"]!!)
            setStroke(
                dp(1),
                if (wrong) getColor(R.color.accent_red) else getColor(R.color.border_subtle)
            )
        }

    private fun badgeBackground(cat: Boolean): GradientDrawable = GradientDrawable().apply {
        val r = dp(12).toFloat()
        cornerRadii = if (cat) {
            floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
        } else {
            floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
        }
        setColor(
            if (cat) Color.argb(230, 221, 200, 255)
            else Color.argb(230, 173, 216, 255)
        )
    }

    private fun tileBitmap(spot: String): Bitmap {
        return tileCache.getOrPut(spot) {
            val res = when (spot) {
                "mushroom" -> R.drawable.ic_tile_mushroom
                "flower" -> R.drawable.ic_tile_flower
                "hidden" -> R.drawable.ic_tile_hidden
                else -> R.drawable.ic_tile_unknown
            }
            val src = BitmapFactory.decodeResource(resources, res)
            val size = dp(72)
            Bitmap.createScaledBitmap(src, size, size, true)
        }
    }

    private fun spotContentBackground(spot: String): LayerDrawable {
        val color = ColorDrawable(SPOT_BG[spot] ?: SPOT_BG["unknown"]!!)
        val pattern = BitmapDrawable(resources, tileBitmap(spot)).apply {
            tileModeX = Shader.TileMode.REPEAT
            tileModeY = Shader.TileMode.REPEAT
            alpha = 42
        }
        return LayerDrawable(arrayOf(color, pattern))
    }

    private fun topicIconView(topic: String, sizeDp: Int): View {
        val res = TOPIC_DRAWABLE[topic]
        if (res != null) {
            return ImageView(this).apply {
                setImageResource(res)
                layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
            }
        }
        return TextView(this).apply {
            text = TOPIC_EMOJI[topic] ?: "❓"
            textSize = (sizeDp - 1).toFloat()
            includeFontPadding = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }

    private fun loadFavicon(domain: String, icon: ImageView, fallback: TextView) {
        val cached = faviconCache[domain]
        if (cached != null) {
            icon.setImageBitmap(cached)
            icon.visibility = View.VISIBLE
            fallback.visibility = View.GONE
            return
        }
        fallback.visibility = View.VISIBLE
        icon.visibility = View.GONE
        icon.tag = domain
        imageExecutor.execute {
            val bmp = try {
                val url = URL(
                    "https://www.google.com/s2/favicons?domain=" +
                        URLEncoder.encode(domain, "UTF-8") + "&sz=64"
                )
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 10000
                conn.readTimeout = 10000
                conn.setRequestProperty("User-Agent", "FakeGPSAndroid/1.0")
                try {
                    if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                        BitmapFactory.decodeStream(conn.inputStream)
                    } else {
                        null
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (_: Exception) {
                null
            }
            if (bmp != null) {
                faviconCache[domain] = bmp
                runOnUiThread {
                    if (icon.tag == domain) {
                        icon.setImageBitmap(bmp)
                        icon.visibility = View.VISIBLE
                        fallback.visibility = View.GONE
                    }
                }
            }
        }
    }

    private fun sourceIconView(src: String): View {
        val social = isSocialSource(src, "")
        val dom = sourceDomain(src)
        if (social && dom.isNotEmpty()) {
            val box = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(14), dp(14))
            }
            val icon = ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER)
            }
            val emoji = TextView(this).apply {
                text = sourceIcon(src)
                textSize = 11f
                includeFontPadding = false
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            }
            box.addView(icon); box.addView(emoji)
            loadFavicon(dom, icon, emoji)
            return box
        }
        return ImageView(this).apply {
            setImageResource(R.drawable.ic_source_globe)
            layoutParams = LinearLayout.LayoutParams(dp(14), dp(14))
        }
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
            setOnClickListener { TabSwitch.to(this@PostcardsActivity, MainActivity::class.java) }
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
                TabSwitch.to(this@PostcardsActivity, SettingsActivity::class.java)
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

        // Scrolling settings menu: Category / Source / Spot / Favorite / Timezone /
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

        grid = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@PostcardsActivity, cols)
            itemAnimator = null
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            addItemDecoration(object : RecyclerView.ItemDecoration() {
                override fun getItemOffsets(
                    outRect: Rect,
                    view: View,
                    parent: RecyclerView,
                    state: RecyclerView.State
                ) {
                    val pos = parent.getChildAdapterPosition(view)
                    if (pos < 0) return
                    val span = (parent.layoutManager as? GridLayoutManager)?.spanCount ?: cols
                    val col = pos % span
                    outRect.left = if (col == 0) 0 else dp(4)
                    outRect.right = if (col == span - 1) 0 else dp(4)
                    outRect.top = if (pos < span) 0 else dp(4)
                    outRect.bottom = dp(4)
                }
            })
        }
        root.addView(grid)
        grid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0) return
                val lm = recyclerView.layoutManager as? GridLayoutManager ?: return
                val total = lm.itemCount
                val last = lm.findLastVisibleItemPosition()
                if (total > 0 && last >= total - 16 && filtered.size > shown) {
                    shown += PAGE_SIZE
                    renderGrid()
                }
            }
        })
        setContentView(root)

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { applyFilters() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        updateSettingsUi()
    }

    private fun chipBackground(on: Boolean, head: Boolean): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            if (head) {
                if (on) {
                    setColor(Color.parseColor("#1565C0"))
                    setStroke(dp(2), Color.parseColor("#0D47A1"))
                } else {
                    setColor(Color.parseColor("#1E3A5F"))
                    setStroke(dp(1), Color.parseColor("#90CAF9"))
                }
            } else {
                if (on) {
                    setColor(getColor(R.color.accent_green))
                    setStroke(dp(1), getColor(R.color.accent_green))
                } else {
                    setColor(getColor(R.color.bg_card))
                    setStroke(dp(1), getColor(R.color.border_subtle))
                }
            }
        }

    private fun menuSectionTitle(title: String) {
        menuContent.addView(TextView(this).apply {
            text = title
            textSize = 15f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        })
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
        values: List<String>,
        labels: Map<String, String>,
        counts: Map<String, Int>,
        countLabel: (String) -> String,
        excluded: MutableSet<String>,
        iconFor: ((String) -> View?)? = null
    ) {
        val selectedCount = values.count { it !in excluded }
        val allChecked = values.isNotEmpty() && selectedCount == values.size
        val indeterminate = selectedCount in 1 until values.size
        val anySelected = selectedCount > 0

        val headRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        val headChip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = chipBackground(anySelected, true)
            setPadding(dp(8), dp(4), dp(12), dp(4))
            isClickable = true
            contentDescription = getString(R.string.cd_select_all) + " " + title
            setOnClickListener {
                val makeChecked = !allChecked
                if (makeChecked) values.forEach { excluded.remove(it) }
                else values.forEach { excluded.add(it) }
                persistLocal(); schedulePush(); updateSettingsUi(); applyFilters()
            }
        }
        headChip.addView(TextView(this).apply {
            text = when {
                indeterminate -> "▣"
                allChecked -> "☑"
                else -> "☐"
            }
            textSize = 14f
            includeFontPadding = false
            setTextColor(if (anySelected) Color.WHITE else Color.parseColor("#90CAF9"))
        })
        headChip.addView(TextView(this).apply {
            text = title
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (anySelected) Color.WHITE else Color.parseColor("#90CAF9"))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
        })
        headRow.addView(headChip)
        menuContent.addView(headRow)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (v in values) {
            val on = v !in excluded
            val zero = (counts[v] ?: 0) == 0
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = chipBackground(on, false)
                setPadding(dp(6), dp(3), dp(8), dp(3))
                alpha = if (!on && zero) 0.5f else 1f
                isClickable = true
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
                setOnClickListener {
                    if (v in excluded) excluded.remove(v) else excluded.add(v)
                    persistLocal(); schedulePush(); updateSettingsUi(); applyFilters()
                }
            }
            chip.addView(TextView(this).apply {
                text = if (on) "☑" else "☐"
                textSize = 13f
                includeFontPadding = false
                setTextColor(if (on) Color.WHITE else getColor(R.color.text_secondary))
            })
            iconFor?.invoke(v)?.let { iv ->
                (iv.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                    lp.marginStart = dp(4)
                    iv.layoutParams = lp
                }
                chip.addView(iv)
            }
            chip.addView(TextView(this).apply {
                text = labels[v] ?: v
                textSize = 12f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(if (on) Color.WHITE else getColor(R.color.text_primary))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(4) }
            })
            chip.addView(TextView(this).apply {
                text = countLabel(v)
                textSize = 10f
                setTextColor(
                    if (on) Color.argb(220, 255, 255, 255)
                    else getColor(R.color.text_secondary)
                )
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(4) }
            })
            row.addView(chip)
        }
        menuContent.addView(HorizontalScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
            isHorizontalScrollBarEnabled = false
            addView(row)
        })
    }

    private fun rebuildMenu() {
        if (!::menuContent.isInitialized) return
        menuContent.removeAllViews()
        val catCounts = allCards.groupingBy { it.topic }.eachCount()
        val catCollected = allCards.filter { it.id in collected }.groupingBy { it.topic }.eachCount()
        exclusionSection(
            title = getString(R.string.menu_category),
            values = topics,
            labels = topics.associateWith { topicLabel(it) },
            counts = catCounts,
            countLabel = { v -> "${catCollected[v] ?: 0}/${catCounts[v] ?: 0}" },
            excluded = catEx,
            iconFor = { topicIconView(it, 14) }
        )
        val srcCounts = allCards.groupingBy { it.source }.eachCount()
        exclusionSection(
            title = getString(R.string.menu_source),
            values = sources,
            labels = sources.associateWith { it },
            counts = srcCounts,
            countLabel = { v -> "(${srcCounts[v] ?: 0})" },
            excluded = srcEx,
            iconFor = { sourceIconView(it) }
        )
        val spots = listOf("mushroom", "flower", "hidden", "unknown")
        val spotCounts = allCards.groupingBy { spotOf(it) }.eachCount()
        exclusionSection(
            title = getString(R.string.menu_spot),
            values = spots,
            labels = spots.associateWith { spotLabel(it) },
            counts = spotCounts,
            countLabel = { v -> "(${spotCounts[v] ?: 0})" },
            excluded = spotEx,
            iconFor = { v ->
                if (v == "hidden") ImageView(this).apply {
                    setImageResource(R.drawable.ic_detector)
                    layoutParams = LinearLayout.LayoutParams(dp(14), dp(14))
                } else null
            }
        )
        // Favorite section, like Spot (website order: after Spot).
        val mapFavCoords = MockLocationState.loadFavorites(this)
            .map { it.latitude to it.longitude }.toSet()
        fun favClassFast(card: Postcard): String {
            if (isNotInterested(card)) return "notinterested"
            val ts = favTs[card.id]
            val fav = if (ts != null) ts > 0 else {
                val lat = card.latitude; val lng = card.longitude
                lat != null && lng != null && (lat to lng) in mapFavCoords
            }
            return if (fav) "favorite" else "others"
        }
        val favClasses = listOf("favorite", "notinterested", "others")
        val favCounts = allCards.groupingBy { favClassFast(it) }.eachCount()
        exclusionSection(
            title = getString(R.string.menu_favorite_section),
            values = favClasses,
            labels = mapOf(
                "favorite" to ("☆ " + getString(R.string.action_favorite)),
                "notinterested" to ("🚫 " + getString(R.string.label_not_interested)),
                "others" to getString(R.string.label_others)
            ),
            counts = favCounts,
            countLabel = { v -> "(${favCounts[v] ?: 0})" },
            excluded = favEx
        )
        val tzCounts = allCards.mapNotNull { offsetOf(it) }.groupingBy { it }.eachCount()
        exclusionSection(
            title = getString(R.string.menu_timezone),
            values = offsets,
            labels = offsets.associateWith { it },
            counts = tzCounts,
            countLabel = { v -> "(${tzCounts[v] ?: 0})" },
            excluded = tzEx
        )

        // Map settings with live preview
        buildMapSettingsSection()

        // Favorite page settings with live preview
        buildFavoritePageSettingsSection()

        menuSectionTitle(getString(R.string.menu_order))
        val orderRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((value, label) in listOf(
            "newest" to getString(R.string.order_newest),
            "oldest" to getString(R.string.order_oldest)
        )) {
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

        menuSectionTitle("${getString(R.string.menu_columns)}: $cols")
        menuContent.addView(SeekBar(this).apply {
            max = 3
            progress = (cols - 1).coerceIn(0, 3)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40)
            )
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        cols = progress + 1
                        if (::grid.isInitialized) {
                            (grid.layoutManager as? GridLayoutManager)?.spanCount = cols
                        }
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) { onSettingsChanged() }
            })
        })

        menuSectionTitle(getString(R.string.menu_hide))
        menuCheck(getString(R.string.label_hide_collected), hideCollected) {
            hideCollected = it; persistLocal(); schedulePush(); applyFilters()
        }
        menuCheck(getString(R.string.label_hide_error), hideError) {
            hideError = it; persistLocal(); schedulePush(); applyFilters()
        }
        menuCheck(getString(R.string.label_hide_unknown), hideUnknown) {
            hideUnknown = it; persistLocal(); schedulePush(); applyFilters()
        }
    }

    private fun buildMapSettingsSection() {
        menuSectionTitle(getString(R.string.settings_category_map))

        // Map style buttons
        val styleOptions = listOf(
            "osm" to R.string.map_style_osm,
            "light" to R.string.map_style_light,
            "dark" to R.string.map_style_dark,
            "topo" to R.string.map_style_topo,
            "satellite" to R.string.map_style_satellite
        )

        val styleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }

        val currentStyle = MockLocationState.loadMapStyle(this)
        val styleButtons = mutableMapOf<String, Button>()

        for ((styleKey, labelRes) in styleOptions) {
            val btn = Button(this).apply {
                text = getString(labelRes)
                textSize = 12f
                layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply {
                    if (styleKey != "osm") marginStart = dp(6)
                }
                styleButton(this, primary = styleKey == currentStyle)
                setOnClickListener {
                    MockLocationState.saveMapStyle(this@PostcardsActivity, styleKey)
                    updateMapPreview()
                    // Refresh button states
                    for ((k, b) in styleButtons) styleButton(b, primary = k == styleKey)
                }
            }
            styleButtons[styleKey] = btn
            styleRow.addView(btn)
        }
        menuContent.addView(styleRow)

        // Preview section
        val previewTitle = TextView(this).apply {
            text = getString(R.string.settings_fav_preview)
            textSize = 15f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(20) }
        }
        menuContent.addView(previewTitle)

        // Map preview container - static view showing current map style
        val mapPreviewContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            id = View.generateViewId()
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(200)
            ).apply { topMargin = dp(10) }
        }
        mapPreviewContainerId = mapPreviewContainer.id
        menuContent.addView(mapPreviewContainer)

        // Build initial map preview
        updateMapPreview()
    }

    private fun updateMapPreview() {
        val container = menuContent.findViewById<LinearLayout>(mapPreviewContainerId)
        container?.removeAllViews()

        val mapStyle = MockLocationState.loadMapStyle(this)

        // Create a WebView-based map preview (static, no interaction)
        val webView = android.webkit.WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.javaScriptEnabled = true
            settings.setSupportZoom(false)
            settings.builtInZoomControls = false
            settings.displayZoomControls = false
            setBackgroundColor(getColor(R.color.bg_screen))
            // Disable touch/click interactions
            setOnTouchListener { _, _ -> true }
            setClickable(false)
            setFocusable(false)
            setFocusableInTouchMode(false)
        }

        container?.addView(webView)

        // Load the map HTML with the selected style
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
                    // Add a marker at Tokyo
                    L.marker([35.6586, 139.7454]).addTo(map)
                        .bindPopup('Tokyo, Japan').openPopup();
                </script>
            </body>
            </html>
        """.trimIndent()
    }

    private fun buildFavoritePageSettingsSection() {
        menuSectionTitle(getString(R.string.settings_category_favorite))

        // Show postcard image on left
        val favShowPostcardImageCheck = CheckBox(this).apply {
            text = getString(R.string.settings_fav_show_postcard_image)
            textSize = 15f
            setTextColor(getColor(R.color.text_primary))
            buttonTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.accent_green))
            isChecked = MockLocationState.loadFavShowPostcardImage(this@PostcardsActivity)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            setOnCheckedChangeListener { _, isChecked ->
                MockLocationState.saveFavShowPostcardImage(this@PostcardsActivity, isChecked)
                updateFavoritePreview()
            }
        }
        menuContent.addView(favShowPostcardImageCheck)

        // Show category icon
        val favShowCategoryIconCheck = CheckBox(this).apply {
            text = getString(R.string.settings_fav_show_category_icon)
            textSize = 15f
            setTextColor(getColor(R.color.text_primary))
            buttonTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.accent_green))
            isChecked = MockLocationState.loadFavShowCategoryIcon(this@PostcardsActivity)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            setOnCheckedChangeListener { _, isChecked ->
                MockLocationState.saveFavShowCategoryIcon(this@PostcardsActivity, isChecked)
                updateFavoritePreview()
            }
        }
        menuContent.addView(favShowCategoryIconCheck)

        // Spot icon mode - radio buttons
        menuContent.addView(TextView(this).apply {
            text = getString(R.string.settings_fav_spot_icon_mode)
            textSize = 15f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(20) }
        })

        val spotIconGroup = RadioGroup(this@PostcardsActivity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }

        val spotIconOptions: List<Pair<Int, Int>> = listOf(
            0 to R.string.settings_fav_spot_icon_none,
            1 to R.string.settings_fav_spot_icon_left,
            2 to R.string.settings_fav_spot_icon_background
        )

        val favSpotIconModeRadios = Array(3) { _ -> RadioButton(this@PostcardsActivity).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
            setTextColor(getColor(R.color.text_primary))
            buttonTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.accent_green))
        }}

        val currentSpotMode = MockLocationState.loadFavSpotIconMode(this)
        for ((mode, labelRes) in spotIconOptions) {
            val rb = favSpotIconModeRadios[mode]
            rb.text = getString(labelRes)
            rb.textSize = 14f
            rb.isChecked = (mode == currentSpotMode)
            rb.setOnClickListener {
                MockLocationState.saveFavSpotIconMode(this@PostcardsActivity, mode)
                updateFavoritePreview()
            }
            spotIconGroup.addView(rb)
        }
        menuContent.addView(spotIconGroup)

        // Preview section
        val previewTitle = TextView(this).apply {
            text = getString(R.string.settings_fav_preview)
            textSize = 15f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(20) }
        }
        menuContent.addView(previewTitle)

        // Preview container - will be updated dynamically
        val previewContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            id = View.generateViewId()
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        favPreviewContainerId = previewContainer.id
        menuContent.addView(previewContainer)

        // Build initial preview
        updateFavoritePreview()
    }

    private fun updateFavoritePreview() {
        val container = menuContent.findViewById<LinearLayout>(favPreviewContainerId)
        container?.removeAllViews()

        val showPostcardImage = MockLocationState.loadFavShowPostcardImage(this)
        val showCategoryIcon = MockLocationState.loadFavShowCategoryIcon(this)
        val spotIconMode = MockLocationState.loadFavSpotIconMode(this)

        // Create example favorite entries
        val exampleFavorites = listOf(
            FavoritePlace("🍄 Mushroom Spot", 35.6586, 139.7454),
            FavoritePlace("🌸 Flower Garden", 35.6895, 139.6917),
            FavoritePlace("Hidden Location", 35.7148, 139.7753)
        )

        for (fav in exampleFavorites) {
            container?.addView(buildPreviewRow(fav, showPostcardImage, showCategoryIcon, spotIconMode))
        }
    }

    private fun buildPreviewRow(
        fav: FavoritePlace,
        showPostcardImage: Boolean,
        showCategoryIcon: Boolean,
        spotIconMode: Int
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(8), dp(10))
            setBackgroundResource(R.drawable.bg_card)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
        }
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        // Find matching card for this favorite to show topic/spot icons
        val card = PostcardsStore.cards?.firstOrNull { c ->
            c.latitude != null && c.longitude != null &&
            kotlin.math.abs(c.latitude!! - fav.latitude) < 1e-9 &&
            kotlin.math.abs(c.longitude!! - fav.longitude) < 1e-9
        }

        // Category icon
        if (showCategoryIcon && card != null) {
            val topicIconView = when {
                PostcardsActivity.topicDrawableFor(card.topic) != null -> {
                    ImageView(this).apply {
                        setImageResource(PostcardsActivity.topicDrawableFor(card.topic)!!)
                        layoutParams = FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER)
                    }
                }
                else -> {
                    TextView(this).apply {
                        text = PostcardsActivity.topicEmojiFor(card.topic)
                        textSize = 12f
                        includeFontPadding = false
                        gravity = Gravity.CENTER
                        layoutParams = FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.WRAP_CONTENT,
                            FrameLayout.LayoutParams.WRAP_CONTENT,
                            Gravity.CENTER
                        )
                    }
                }
            }
            val topicChip = FrameLayout(this).apply {
                setBackgroundResource(R.drawable.bg_chip)
                setPadding(dp(4), dp(4), dp(4), dp(4))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                addView(topicIconView)
            }
            top.addView(topicChip)
        }

        // Spot icon
        if (spotIconMode != 0 && card != null) {
            val spotIconView = when (spotIconMode) {
                1 -> {
                    // Left with icon
                    val spotIcon = when (card.spot) {
                        "mushroom" -> emojiText("🍄")
                        "flower" -> emojiText("🌸")
                        "hidden" -> ImageView(this).apply {
                            setImageResource(R.drawable.ic_detector)
                            layoutParams = FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER)
                        }
                        else -> emojiText("❓")
                    }
                    val spotChip = FrameLayout(this).apply {
                        setBackgroundResource(R.drawable.bg_chip)
                        setPadding(dp(4), dp(4), dp(4), dp(4))
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { marginStart = dp(4) }
                        addView(spotIcon)
                    }
                    spotChip
                }
                2 -> {
                    // Background - show postcard image as background
                    val box = FrameLayout(this).apply {
                        setBackgroundResource(R.drawable.bg_thumb)
                        clipToOutline = true
                        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                            marginEnd = dp(10)
                        }
                    }
                    val placeholder = ImageView(this).apply {
                        setImageResource(R.drawable.ic_pin)
                        setColorFilter(getColor(R.color.text_secondary))
                        layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
                    }
                    box.addView(placeholder)
                    if (card.img != null) {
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
                        PostcardImages.cached(card)?.let {
                            image.setImageBitmap(it)
                            image.visibility = View.VISIBLE
                            placeholder.visibility = View.GONE
                        }
                    }
                    box
                }
                else -> null
            }
            spotIconView?.let { top.addView(it) }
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
            text = MockLocationState.formatCoord(fav.latitude) + ", " +
                MockLocationState.formatCoord(fav.longitude)
            textSize = 12f
            setTextColor(getColor(R.color.text_secondary))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(2)
            }
        }
        info.addView(top)
        info.addView(coord)

        if (showPostcardImage && card != null) {
            row.addView(thumbnailPreview(card))
        }
        row.addView(info)

        return row
    }

    private fun thumbnailPreview(card: Postcard): FrameLayout {
        val box = FrameLayout(this).apply {
            setBackgroundResource(R.drawable.bg_thumb)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                marginEnd = dp(10)
            }
        }
        val placeholder = ImageView(this).apply {
            setImageResource(R.drawable.ic_pin)
            setColorFilter(getColor(R.color.text_secondary))
            layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
        }
        box.addView(placeholder)
        if (card.img != null) {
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
            PostcardImages.cached(card)?.let {
                image.setImageBitmap(it)
                image.visibility = View.VISIBLE
                placeholder.visibility = View.GONE
            } ?: PostcardImages.load(card) { bitmap ->
                if (image.tag == key) {
                    image.setImageBitmap(bitmap)
                    image.visibility = View.VISIBLE
                    placeholder.visibility = View.GONE
                }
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

    private fun jsonObjectToFavTs(obj: JSONObject?): MutableMap<String, Long> {
        val out = mutableMapOf<String, Long>()
        if (obj != null) {
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optLong(k, 0L)
                if (k.isNotEmpty() && v != 0L) out[k] = v
            }
        }
        return out
    }

    private fun favTsJson(): JSONObject = JSONObject().apply {
        for ((k, v) in favTs) put(k, v)
    }

    private fun niTsJson(): JSONObject = JSONObject().apply {
        for ((k, v) in niTs) put(k, v)
    }

    /** Merge a remote signed-ts map by largest |ts| per card. */
    private fun mergeSignedTs(local: MutableMap<String, Long>, remote: JSONObject?) {
        for ((id, ts) in jsonObjectToFavTs(remote)) {
            val cur = local[id]
            if (cur == null || kotlin.math.abs(ts) > kotlin.math.abs(cur)) {
                local[id] = ts
            }
        }
    }

    /** Merge remote favTs by largest |ts| per card (website rule). */
    private fun mergeFavTs(remote: JSONObject?) = mergeSignedTs(favTs, remote)

    /** Merge remote niTs by largest |ts| per card (website rule). */
    private fun mergeNiTs(remote: JSONObject?) = mergeSignedTs(niTs, remote)

    private fun loadLocalState() {
        authToken = prefs.getString("token", null)
        userLabel = prefs.getString("user", "") ?: ""
        try {
            collected.addAll(jsonArrayToSet(JSONArray(prefs.getString("collected", "[]"))))
            wrong.addAll(jsonArrayToSet(JSONArray(prefs.getString("wrong", "[]"))))
            favTs.putAll(jsonObjectToFavTs(JSONObject(prefs.getString("favTs", "{}"))))
            niTs.putAll(jsonObjectToFavTs(JSONObject(prefs.getString("niTs", "{}"))))
            val st = prefs.getString("settings", null)
            if (st != null) applySettingsJson(JSONObject(st), updateUi = false)
        } catch (e: Exception) {
            AppLog.warn("Failed to load local postcards state", e, tag = TAG)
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
        put("favEx", JSONArray(favEx.toList()))
        // Legacy fields for older clients / server settings cleaning.
        put(
            "favOnly",
            "favorite" !in favEx && "others" in favEx && "notinterested" in favEx
        )
        put("hideNotInterested", "notinterested" in favEx)
        put("catEx", JSONArray(catEx.toList()))
        put("srcEx", JSONArray(srcEx.toList()))
        put("spotEx", JSONArray(spotEx.toList()))
        put("tzEx", JSONArray(tzEx.toList()))
    }

    private fun applySettingsJson(st: JSONObject, updateUi: Boolean) {
        lang = st.optString("lang", lang).ifEmpty { "en" }
        sortOrder = if (st.optString("sort") == "oldest") "oldest" else "newest"
        cols = st.optInt("cols", cols).coerceIn(1, 4)
        hideCollected = st.optBoolean("hideCollected", hideCollected)
        hideError = st.optBoolean("hideError", hideError)
        hideUnknown = st.optBoolean("hideUnknown", hideUnknown)
        // Favorite section: favEx wins; migrate legacy favOnly /
        // hideNotInterested exactly like the website.
        val favExArr = st.optJSONArray("favEx")
        when {
            favExArr != null -> favEx = jsonArrayToSet(favExArr)
                .filter { it in setOf("favorite", "notinterested", "others") }
                .toMutableSet()
            st.optBoolean("favOnly", false) ->
                favEx = mutableSetOf("notinterested", "others")
            st.has("hideNotInterested") && !st.isNull("hideNotInterested") ->
                favEx = if (st.optBoolean("hideNotInterested", true)) {
                    mutableSetOf("notinterested")
                } else mutableSetOf()
            st.has("favOnly") && !st.isNull("favOnly") ->
                favEx = mutableSetOf("notinterested")
        }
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
            .putString("favTs", favTsJson().toString())
            .putString("niTs", niTsJson().toString())
            .putString("settings", settingsSnapshot().toString())
            .apply()
    }

    private fun updateAuthUi() {
        // Google sign-in lives in the Settings tab now.
    }

    private fun updateSettingsUi() {
        if (!::mapTabBtn.isInitialized) return
        mapTabBtn.text = getString(R.string.tab_map)
        val running = MockLocationState.status.isRunning
        mapTabBtn.setBackgroundResource(
            if (running) R.drawable.bg_button_start else R.drawable.bg_button_secondary
        )
        mapTabBtn.setTextColor(if (running) Color.WHITE else getColor(R.color.text_primary))
        postcardsTabBtn.text = getString(R.string.tab_postcards)
        settingsTabBtn.text = getString(R.string.tab_settings)
        searchInput.hint = getString(R.string.hint_postcards_search)
        if (allCards.isEmpty()) statusText.text = getString(R.string.status_loading_postcards)
        if (::grid.isInitialized) {
            (grid.layoutManager as? GridLayoutManager)?.spanCount = cols
        }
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
        Toast.makeText(this, R.string.toast_signed_in_syncing, Toast.LENGTH_SHORT).show()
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
                AppLog.info("Non-JSON response from $url (HTTP $code)", tag = TAG)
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
                        Toast.makeText(this, R.string.toast_sign_in_expired, Toast.LENGTH_LONG).show()
                    }
                    return@Thread
                }
                val user = me?.optJSONObject("user")
                val name = user?.optString("name") ?: ""
                val email = user?.optString("email") ?: ""
                val (code, state) = httpJson("GET", "$BASE/api/state", null)
                if (code != 200 || state == null) throw IllegalStateException("HTTP $code")
                runOnUiThread {
                    val langBefore = Loc.currentLang(this)
                    userLabel = name.ifEmpty { email }
                    // Merge like the website: union, never lose a tick.
                    collected.addAll(jsonArrayToSet(state.optJSONArray("collected")))
                    wrong.addAll(jsonArrayToSet(state.optJSONArray("wrong")))
                    seedFavTsFromMap()
                    mergeFavTs(state.optJSONObject("favTs"))
                    for (id in jsonArrayToSet(state.optJSONArray("favorites"))) {
                        if (id !in favTs) favTs[id] = 1L
                    }
                    mergeNiTs(state.optJSONObject("niTs"))
                    for (id in jsonArrayToSet(state.optJSONArray("notInterested"))) {
                        if (id !in niTs) niTs[id] = 1L
                    }
                    mirrorFavTsToMap()
                    val st = state.optJSONObject("settings")
                    if (st != null) applySettingsJson(st, updateUi = true)
                    persistLocal()
                    updateAuthUi()
                    applyFilters()
                    if (state.optBoolean("needsRelogin")) {
                        // Old session without Drive scope: local marks kept,
                        // sign in again in Settings to enable sync.
                        Toast.makeText(
                            this, R.string.toast_sign_in_expired, Toast.LENGTH_LONG
                        ).show()
                    } else {
                        Toast.makeText(this, R.string.toast_synced, Toast.LENGTH_SHORT).show()
                        schedulePush()
                    }
                    if (Loc.currentLang(this) != langBefore) recreate()
                }
            } catch (e: Exception) {
                AppLog.error("State sync failed", e, tag = TAG)
                runOnUiThread {
                    Toast.makeText(
                        this,
                        getString(R.string.toast_sync_failed, e.message ?: ""),
                        Toast.LENGTH_LONG
                    ).show()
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
            put("favTs", favTsJson())
            put("favorites", JSONArray(favTs.filterValues { it > 0 }.keys.toList()))
            put("niTs", niTsJson())
            put("notInterested", JSONArray(niTs.filterValues { it > 0 }.keys.toList()))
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
                        Toast.makeText(this, R.string.toast_sign_in_expired, Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                // Offline: local copy is kept and re-pushed on next change/start.
                AppLog.info("State push failed: ${e.message}", tag = TAG)
            }
        }.start()
    }

    private fun loadCards() {
        PostcardsLoader.loadAsync { ok, error ->
            if (ok) {
                val cards = PostcardsStore.cards ?: return@loadAsync
                allCards = cards
                topics = PostcardsStore.topics
                sources = PostcardsStore.sources
                offsets = PostcardsStore.offsets
                filtersReady = true
                seedFavTsFromMap()
                mirrorFavTsToMap()
                applySettingsJson(settingsSnapshot(), updateUi = true)
            } else if (::statusText.isInitialized) {
                statusText.text = getString(R.string.status_load_failed, error ?: "")
            }
        }
    }

    private fun applyFilters() {
        if (allCards.isEmpty()) return
        val query = searchInput.text.toString().trim().lowercase(Locale.US)
        // Favorite section classes; map favorites count as favorites
        // pre-seed. Favorites-only with no favorites would blank the
        // grid, so fall back to showing Others (website auto-off rule).
        val mapFavCoords = MockLocationState.loadFavorites(this)
            .map { it.latitude to it.longitude }.toSet()
        fun favClass(card: Postcard): String {
            if (isNotInterested(card)) return "notinterested"
            val ts = favTs[card.id]
            val fav = if (ts != null) ts > 0 else {
                val lat = card.latitude; val lng = card.longitude
                lat != null && lng != null && (lat to lng) in mapFavCoords
            }
            return if (fav) "favorite" else "others"
        }
        var effectiveFavEx: Set<String> = favEx
        if (favEx == setOf("notinterested", "others") &&
            allCards.none { favClass(it) == "favorite" }
        ) {
            effectiveFavEx = setOf("notinterested")
        }
        filtered = allCards.filter { card ->
            card.topic !in catEx &&
                card.source !in srcEx &&
                spotOf(card) !in spotEx &&
                (offsetOf(card)?.let { it !in tzEx } ?: true) &&
                (!hideCollected || card.id !in collected) &&
                (!hideError || card.id !in wrong) &&
                (!hideUnknown || card.coord != null) &&
                favClass(card) !in effectiveFavEx &&
                (query.isEmpty() ||
                    card.topic.lowercase(Locale.US).contains(query) ||
                    topicLabelOf(card).lowercase(Locale.US).contains(query) ||
                    card.source.lowercase(Locale.US).contains(query) ||
                    (card.coord ?: "").contains(query))
        }.let { list ->
            // Not interested cards sink to the bottom, like the website's
            // Not interested section, whichever sort order is chosen.
            val sorted = if (sortOrder == "oldest") list.sortedBy { it.addedAt }
            else list.sortedByDescending { it.addedAt }
            sorted.sortedBy { if (isNotInterested(it)) 1 else 0 }
        }
        shown = PAGE_SIZE
        renderGrid()
    }

    private fun renderGrid() {
        val visible = filtered.take(shown)
        statusText.text = getString(R.string.postcards_count, filtered.size, collected.size)
        val adapter = grid.adapter as? PostcardAdapter
        if (adapter == null) {
            grid.adapter = PostcardAdapter(visible)
        } else {
            adapter.submit(visible)
        }
    }

    private fun showImageZoom(card: Postcard) {
        val dialog = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(235, 0, 0, 0))
        }
        val image = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener { dialog.dismiss() }
        }
        loadImage(card, image)
        root.addView(image)

        val close = TextView(this).apply {
            text = "✕"
            textSize = 20f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(40, 255, 255, 255))
            }
            layoutParams = FrameLayout.LayoutParams(dp(44), dp(44)).apply {
                gravity = Gravity.TOP or Gravity.END
                topMargin = dp(28)
                marginEnd = dp(16)
            }
            setOnClickListener { dialog.dismiss() }
        }
        root.addView(close)
        root.setOnClickListener { dialog.dismiss() }
        dialog.setContentView(root)
        dialog.show()
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
    }

    private fun showCardDialog(card: Postcard) {
        val lat = card.latitude
        val lng = card.longitude
        val hasCoord = lat != null && lng != null &&
            MockLocationState.isValidCoordinate(lat, lng)
        val message = buildString {
            append(topicLabelOf(card)).append(" · ").append(spotLabel(spotOf(card)))
            if (card.source.isNotEmpty()) append(" · ").append(card.source)
            append("\n").append(card.coord ?: getString(R.string.label_unknown_coordinate))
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
        fun isFav() = isFavorite(card)
        val mainRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        val favBtn = Button(this).apply {
            text = getString(if (isFav()) R.string.action_favorited else R.string.action_add_favorite)
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
            styleButton(this)
            setOnClickListener {
                toggleFavorite(card)
                text = getString(
                    if (isFav()) R.string.action_favorited else R.string.action_add_favorite
                )
            }
        }
        val flyBtn = Button(this).apply {
            text = getString(R.string.action_fly)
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
        view.addView(Button(this).apply {
            text = getString(
                if (isNotInterested(card)) R.string.action_undo_not_interested
                else R.string.action_not_interested
            )
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44)
            ).apply { topMargin = dp(8) }
            styleButton(this)
            setOnClickListener {
                toggleNotInterested(card)
                dialogRef[0]?.dismiss()
            }
        })
        if (!hasCoord) view.addView(TextView(this).apply {
            text = getString(R.string.label_no_coordinate)
            textSize = 12f; setTextColor(getColor(R.color.text_secondary))
            setPadding(0, dp(8), 0, 0)
        })
        if (hasCoord) view.addView(Button(this).apply {
            text = getString(R.string.action_copy_coord)
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44)
            ).apply { topMargin = dp(8) }
            styleButton(this)
            setOnClickListener { copyCoord(card.coord!!) }
        })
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
            getString(
                if (card.id in collected) R.string.action_collected_done
                else R.string.action_mark_collected
            )
        ) {
            if (card.id in collected) collected.remove(card.id) else collected.add(card.id)
            persistLocal(); schedulePush(); applyFilters(); dialogRef[0]?.dismiss()
        })
        subRow.addView(subBtn(
            getString(
                if (card.id in wrong) R.string.action_reported
                else R.string.action_report_error
            )
        ) {
            if (card.id in wrong) wrong.remove(card.id) else wrong.add(card.id)
            persistLocal(); schedulePush(); applyFilters(); dialogRef[0]?.dismiss()
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)
        })
        if (card.sourceUrl.isNotEmpty()) subRow.addView(subBtn(getString(R.string.action_open_source)) {
            openSourceUrl(card.sourceUrl)
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)
        })
        view.addView(subRow)
        dialogRef[0] = AlertDialog.Builder(this)
            .setTitle(R.string.dialog_postcard_title)
            .setView(view)
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private fun flyThere(card: Postcard, lat: Double, lng: Double) {
        if (MockLocationState.status.isRunning) {
            MockLocationService.updateLocation(
                this, lat, lng, MockLocationState.loadJitterEnabled(this)
            )
            MockLocationState.saveLastLocation(this, lat, lng)
            MockLocationState.recordRecentCoordinate(this, card.topic, lat, lng)
            Toast.makeText(this, "Mock location updated to ${card.topic}", Toast.LENGTH_SHORT).show()
        } else {
            MockLocationState.saveLastLocation(this, lat, lng)
            TabSwitch.to(this, MainActivity::class.java) {
                putExtra(MainActivity.EXTRA_FLY_LAT, lat)
                putExtra(MainActivity.EXTRA_FLY_LNG, lng)
            }
        }
    }

    private fun loadImage(card: Postcard, imageView: ImageView) {
        val cacheKey = PostcardImages.cacheKey(card) ?: return
        imageView.tag = cacheKey
        PostcardImages.cached(card)?.let {
            imageView.setImageBitmap(it)
            return
        }
        imageView.setImageBitmap(null)
        PostcardImages.load(card) { bitmap ->
            if (imageView.tag == cacheKey) imageView.setImageBitmap(bitmap)
        }
    }

    private fun notifyGridChanged() {
        grid.adapter?.notifyDataSetChanged()
    }

    private class CellHolder(
        val root: LinearLayout,
        val cardBg: GradientDrawable,
        val imageBox: FrameLayout,
        val image: ImageView,
        val catBadge: FrameLayout,
        val catIcon: ImageView,
        val catEmoji: TextView,
        val srcBadge: FrameLayout,
        val srcIcon: ImageView,
        val srcEmoji: TextView,
        val stamp: TextView,
        val content: LinearLayout,
        val coordText: TextView,
        val addedText: TextView,
        val detailsToggle: TextView,
        val detailsBox: LinearLayout,
        val sourceText: TextView,
        val tzText: TextView,
        val reportBtn: TextView,
        val collectedToggle: TextView,
        val starBtn: TextView,
        val niOverlay: TextView,
        val flyBtn: Button
    )

    private fun createCardView(): LinearLayout {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipToOutline = true
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val cardBg = GradientDrawable()
        root.background = cardBg

        val imageBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(110)
            )
            setBackgroundColor(getColor(R.color.bg_input))
        }
        val image = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        imageBox.addView(image)

        val leftBadges = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.TOP or Gravity.START }
        }
        val catBadge = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(22))
            background = badgeBackground(true)
            clipToOutline = true
        }
        val catIcon = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val catEmoji = TextView(this).apply {
            textSize = 12f
            includeFontPadding = false
            setTextColor(Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        catBadge.addView(catIcon)
        catBadge.addView(catEmoji)
        leftBadges.addView(catBadge)

        val srcBadge = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(22)).apply {
                topMargin = dp(2)
            }
            background = badgeBackground(true)
            clipToOutline = true
        }
        val srcIcon = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val srcEmoji = TextView(this).apply {
            textSize = 10f
            includeFontPadding = false
            setTextColor(Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        srcBadge.addView(srcIcon)
        srcBadge.addView(srcEmoji)
        leftBadges.addView(srcBadge)
        imageBox.addView(leftBadges)

        val stamp = TextView(this).apply {
            textSize = 7f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(getColor(R.color.accent_red))
            letterSpacing = 0.08f
            rotation = -6f
            setPadding(dp(3), dp(1), dp(3), dp(1))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                topMargin = dp(24)
                marginEnd = dp(4)
            }
        }
        imageBox.addView(stamp)

        val starBtn = TextView(this).apply {
            textSize = 15f
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = badgeBackground(false)
            clipToOutline = true
            layoutParams = FrameLayout.LayoutParams(dp(32), dp(28)).apply {
                gravity = Gravity.TOP or Gravity.END
            }
            isClickable = true
        }
        imageBox.addView(starBtn)

        // Drag overlay: 🚫 Not interested banner fading in while dragging.
        val niOverlay = TextView(this).apply {
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor("#E53935"), Color.parseColor("#8E24AA"))
            ).apply { cornerRadius = dp(14).toFloat() }
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
            visibility = View.GONE
            alpha = 0f
        }
        imageBox.addView(niOverlay)
        root.addView(imageBox)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(4), dp(6), dp(6))
        }
        root.addView(content)

        val coordText = TextView(this).apply {
            textSize = 11f
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(getColor(R.color.text_primary))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(2), dp(1), dp(2), dp(1))
        }
        content.addView(coordText)

        val metaRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val addedText = TextView(this).apply {
            textSize = 9f
            setTextColor(getColor(R.color.text_secondary))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            )
        }
        val detailsToggle = TextView(this).apply {
            textSize = 9f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(getColor(R.color.text_secondary))
            setPadding(dp(4), dp(2), 0, dp(2))
        }
        metaRow.addView(addedText)
        metaRow.addView(detailsToggle)
        content.addView(metaRow)

        val detailsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val sourceText = TextView(this).apply {
            textSize = 10f
            setTextColor(getColor(R.color.text_secondary))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val tzText = TextView(this).apply {
            textSize = 10f
            setTextColor(getColor(R.color.text_secondary))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        detailsBox.addView(sourceText)
        detailsBox.addView(tzText)
        content.addView(detailsBox)

        val reportBtn = TextView(this).apply {
            textSize = 10f
            setTextColor(getColor(R.color.accent_red))
            setTypeface(typeface, Typeface.BOLD)
            isClickable = true
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }
        content.addView(reportBtn)

        val collectedToggle = TextView(this).apply {
            textSize = 10f
            setTextColor(getColor(R.color.text_secondary))
            isClickable = true
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }
        content.addView(collectedToggle)

        val flyBtn = Button(this).apply {
            text = getString(R.string.action_fly_here)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(36)
            ).apply { topMargin = dp(6) }
            styleButton(this, primary = true)
            visibility = View.GONE
        }
        content.addView(flyBtn)

        val cellHolder = CellHolder(
            root, cardBg, imageBox, image,
            catBadge, catIcon, catEmoji,
            srcBadge, srcIcon, srcEmoji,
            stamp, content, coordText,
            addedText, detailsToggle, detailsBox,
            sourceText, tzText, reportBtn,
            collectedToggle, starBtn, niOverlay, flyBtn
        )
        root.tag = cellHolder
        return root
    }

    private fun bindCard(holder: CellHolder, card: Postcard, parent: ViewGroup?) {
        val isCollected = card.id in collected
        val isWrong = card.id in wrong
        val spot = spotOf(card)

        holder.root.setOnClickListener { showCardDialog(card) }
        holder.imageBox.setOnClickListener { showImageZoom(card) }
        // Recycled cells must not keep a previous card's drag transform.
        holder.root.animate().cancel()
        holder.root.translationX = 0f
        holder.root.rotation = 0f
        holder.niOverlay.animate().cancel()
        holder.niOverlay.visibility = View.GONE
        holder.niOverlay.alpha = 0f
        holder.niOverlay.text = "🚫 " + getString(
            if (isNotInterested(card)) R.string.action_undo_not_interested
            else R.string.label_not_interested
        )
        attachDrag(holder.imageBox, holder, card)
        attachDrag(holder.content, holder, card)
        attachDrag(holder.coordText, holder, card)

        val bg = holder.cardBg
        bg.cornerRadius = dp(16).toFloat()
        bg.setColor(SPOT_BG[spot] ?: SPOT_BG["unknown"]!!)
        bg.setStroke(
            dp(1),
            if (isWrong) getColor(R.color.accent_red) else getColor(R.color.border_subtle)
        )
        holder.root.alpha =
            if (isWrong || isCollected || isNotInterested(card)) 0.6f else 1f
        holder.content.background = spotContentBackground(spot)

        val parentW = parent?.width ?: 0
        holder.catBadge.visibility = if (parentW > 0) View.VISIBLE else View.GONE
        holder.srcBadge.visibility = if (parentW > 0) View.VISIBLE else View.GONE
        holder.catIcon.setImageResource(TOPIC_DRAWABLE[card.topic] ?: 0)
        holder.catIcon.visibility = if (TOPIC_DRAWABLE[card.topic] != null) View.VISIBLE else View.GONE
        holder.catEmoji.text = if (TOPIC_DRAWABLE[card.topic] != null) "" else TOPIC_EMOJI[card.topic] ?: "❓"
        holder.catEmoji.visibility = if (TOPIC_DRAWABLE[card.topic] != null) View.GONE else View.VISIBLE

        val srcDom = sourceDomain(card.source)
        val isSocial = isSocialSource(card.source, card.sourceUrl)
        if (isSocial && srcDom.isNotEmpty()) {
            holder.srcIcon.visibility = View.VISIBLE
            holder.srcEmoji.visibility = View.GONE
            loadFavicon(srcDom, holder.srcIcon, holder.srcEmoji)
        } else {
            holder.srcIcon.setImageResource(R.drawable.ic_source_globe)
            holder.srcIcon.visibility = View.VISIBLE
            holder.srcEmoji.visibility = View.GONE
        }

        holder.stamp.visibility = View.VISIBLE
        holder.stamp.text = when {
            isWrong -> getString(R.string.label_reported)
            isNotInterested(card) -> "🚫 " + getString(R.string.label_not_interested)
            else -> getString(R.string.label_collected)
        }.uppercase(Locale.US)
        holder.stamp.background = GradientDrawable().apply {
            cornerRadius = dp(3).toFloat()
            setColor(if (isWrong) getColor(R.color.bg_card) else Color.TRANSPARENT)
        }
        holder.stamp.setTextColor(if (isWrong) getColor(R.color.accent_red) else getColor(R.color.text_primary))

        val coord = card.coord ?: getString(R.string.label_unknown_coordinate)
        holder.coordText.text = coord
        holder.addedText.text = getString(R.string.label_added, formatAdded(card.addedAt))
        holder.detailsToggle.text = if (holder.detailsBox.visibility == View.VISIBLE)
            getString(R.string.action_back) else getString(R.string.label_details)
        holder.detailsToggle.setOnClickListener {
            holder.detailsBox.visibility = if (holder.detailsBox.visibility == View.VISIBLE)
                View.GONE else View.VISIBLE
            holder.detailsToggle.text = if (holder.detailsBox.visibility == View.VISIBLE)
                getString(R.string.action_back) else getString(R.string.label_details)
        }
        holder.sourceText.text = card.source
        holder.tzText.text = localTimeForOffset(offsetOf(card) ?: "UTC+0")
        val isFav = isFavorite(card)
        holder.starBtn.text = if (isFav) "★" else "☆"
        holder.starBtn.setOnClickListener { toggleFavorite(card) }
        holder.flyBtn.visibility = if (card.latitude != null && card.longitude != null &&
            MockLocationState.isValidCoordinate(card.latitude!!, card.longitude!!)) View.VISIBLE else View.GONE
        holder.flyBtn.setOnClickListener { flyThere(card, card.latitude!!, card.longitude!!) }
        holder.reportBtn.text = if (card.id in wrong)
            getString(R.string.action_undo_report) else getString(R.string.action_report_error)
        holder.reportBtn.setOnClickListener {
            if (card.id in wrong) wrong.remove(card.id) else wrong.add(card.id)
            persistLocal(); schedulePush(); applyFilters()
        }
        holder.collectedToggle.text = if (isCollected)
            getString(R.string.action_collected_done) else getString(R.string.action_mark_collected)
        holder.collectedToggle.setOnClickListener {
            if (isCollected) collected.remove(card.id) else collected.add(card.id)
            persistLocal(); schedulePush(); applyFilters()
        }
    }

    /** Drag the card image / info bar left or right = Not interested
     *  (drag again brings it back), same gesture + animation as the
     *  website: card follows the finger with tilt + fade and a
     *  🚫 banner, flies out past the threshold, springs back otherwise.
     *  A plain tap still clicks (zoom / dialog); vertical scroll wins
     *  when the movement is mostly vertical; the ☆ star is a child
     *  view and keeps its own tap. */
    private fun attachDrag(view: View, holder: CellHolder, card: Postcard) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var dragging = false
        var cancelled = false
        fun baseAlpha(): Float =
            if (card.id in collected || card.id in wrong || isNotInterested(card)) {
                0.6f
            } else 1f
        fun resetTransform() {
            holder.root.animate().cancel()
            holder.root.translationX = 0f
            holder.root.rotation = 0f
            holder.root.alpha = baseAlpha()
            holder.niOverlay.visibility = View.GONE
            holder.niOverlay.alpha = 0f
        }
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    dragging = false; cancelled = false
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (cancelled) return@setOnTouchListener false
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging) {
                        if (kotlin.math.abs(dy) > slop &&
                            kotlin.math.abs(dy) > kotlin.math.abs(dx)
                        ) {
                            cancelled = true
                            return@setOnTouchListener false
                        }
                        if (kotlin.math.abs(dx) <= slop) {
                            return@setOnTouchListener false
                        }
                        dragging = true
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        holder.root.animate().cancel()
                    }
                    val w = holder.root.width.coerceAtLeast(1)
                    val threshold = minOf(dp(72).toFloat(), w * 0.35f)
                    holder.root.translationX = dx
                    holder.root.rotation = dx / w * 12f
                    holder.root.alpha =
                        (baseAlpha() * (1f - 0.45f *
                            minOf(1f, kotlin.math.abs(dx) / (threshold * 1.6f))))
                            .coerceIn(0.25f, 1f)
                    holder.niOverlay.visibility = View.VISIBLE
                    holder.niOverlay.alpha =
                        minOf(1f, kotlin.math.abs(dx) / threshold)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!dragging) return@setOnTouchListener false
                    dragging = false
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    val dx = e.rawX - downX
                    val w = holder.root.width.coerceAtLeast(1)
                    val threshold = minOf(dp(72).toFloat(), w * 0.35f)
                    if (e.actionMasked == MotionEvent.ACTION_UP &&
                        kotlin.math.abs(dx) > threshold
                    ) {
                        val dir = if (dx > 0) 1f else -1f
                        holder.root.animate()
                            .translationX(dir * (w + dp(80)))
                            .rotation(dir * 16f)
                            .alpha(0f)
                            .setDuration(260)
                            .withEndAction {
                                resetTransform()
                                toggleNotInterested(card)
                            }
                            .start()
                    } else {
                        holder.root.animate()
                            .translationX(0f)
                            .rotation(0f)
                            .alpha(baseAlpha())
                            .setDuration(240)
                            .setInterpolator(OvershootInterpolator(1.4f))
                            .withEndAction { resetTransform() }
                            .start()
                        holder.niOverlay.animate().alpha(0f).setDuration(180)
                            .withEndAction {
                                holder.niOverlay.visibility = View.GONE
                            }.start()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private inner class PostcardAdapter(
        initial: List<Postcard>
    ) : RecyclerView.Adapter<PostcardAdapter.VH>() {
        private var cards: List<Postcard> = initial

        fun submit(newCards: List<Postcard>) {
            val old = cards
            if (newCards.size > old.size && newCards.subList(0, old.size) == old) {
                cards = newCards
                notifyItemRangeInserted(old.size, newCards.size - old.size)
            } else {
                cards = newCards
                notifyDataSetChanged()
            }
        }

        inner class VH(val cell: LinearLayout) : RecyclerView.ViewHolder(cell)

        override fun getItemCount(): Int = cards.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(createCardView())

        override fun onBindViewHolder(holder: VH, position: Int) {
            val card = cards[position]
            val cellHolder = holder.cell.tag as CellHolder
            bindCard(cellHolder, card, holder.cell.parent as? ViewGroup)
        }
    }
}