package com.example.fakegps

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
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

    private var allCards: List<Postcard> = emptyList()
    private var filtered: List<Postcard> = emptyList()
    private var shown = PAGE_SIZE
    private val imageExecutor = Executors.newFixedThreadPool(4)
    private val bitmapCache = ConcurrentHashMap<String, Bitmap>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        loadCards()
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
            numColumns = 2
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
                val cards = byId.values.sortedByDescending { it.addedAt }
                runOnUiThread {
                    allCards = cards
                    val topics = listOf("All categories") +
                        cards.map { it.topic }.distinct().sorted()
                    categorySpinner.adapter = ArrayAdapter(
                        this, android.R.layout.simple_spinner_dropdown_item, topics
                    )
                    applyFilters()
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
                (query.isEmpty() ||
                    card.topic.lowercase(Locale.US).contains(query) ||
                    card.source.lowercase(Locale.US).contains(query) ||
                    (card.coord ?: "").contains(query))
        }
        shown = PAGE_SIZE
        renderGrid()
    }

    private fun renderGrid() {
        val visible = filtered.take(shown)
        statusText.text = "${filtered.size} postcards · tap a card to set mock GPS"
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
        val builder = AlertDialog.Builder(this)
            .setTitle("Postcard")
            .setMessage(message)
            .setNegativeButton("Cancel", null)
        if (card.sourceUrl.isNotEmpty()) {
            builder.setNeutralButton("Open source") { _, _ ->
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(card.sourceUrl)))
                } catch (_: Exception) {
                    Toast.makeText(this, "Cannot open source", Toast.LENGTH_SHORT).show()
                }
            }
        }
        if (lat != null && lng != null && MockLocationState.isValidCoordinate(lat, lng)) {
            builder.setPositiveButton("Set mock GPS") { _, _ -> setMockGps(card, lat, lng) }
        }
        builder.show()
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
            label.text = "${card.topic} · ${card.spot}\n${card.coord ?: "❓ unknown"}"
            loadImage(card, image)
            return cell
        }
    }
}
