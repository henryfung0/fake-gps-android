package com.example.fakegps

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Shared postcard data loader so data can be prefetched at app launch and
 *  reused by [PostcardsActivity] from [PostcardsStore]. */
object PostcardsLoader {
    private const val TAG = "PostcardsLoader"
    private const val BASE = "https://henrypc.vercel.app"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = mutableListOf<(Boolean, String?) -> Unit>()
    private var loading = false

    fun loadAsync(callback: ((Boolean, String?) -> Unit)? = null) {
        if (PostcardsStore.cards != null) {
            callback?.invoke(true, null)
            return
        }
        var start = false
        synchronized(this) {
            if (callback != null) listeners.add(callback)
            if (!loading) {
                loading = true
                start = true
            }
        }
        if (!start) return
        Thread {
            try {
                val cards = fetchCards()
                val topics = cards.map { it.topic }.distinct().sorted()
                val srcCounts = cards.groupingBy { it.source }.eachCount()
                val priority = listOf("Instagram", "Facebook", "Threads")
                val sources = srcCounts.keys.sortedWith(
                    compareBy<String> {
                        val i = priority.indexOf(it)
                        if (i >= 0) i else priority.size
                    }.thenByDescending { srcCounts[it] ?: 0 }
                )
                val offsets = cards.mapNotNull { offsetOf(it) }.distinct()
                    .sortedBy { it.removePrefix("UTC").toIntOrNull() ?: 0 }
                PostcardsStore.cards = cards
                PostcardsStore.topics = topics
                PostcardsStore.sources = sources
                PostcardsStore.offsets = offsets
                deliver(true, null)
            } catch (e: Exception) {
                AppLog.error("Failed to load postcards", e, tag = TAG)
                deliver(false, e.message ?: "")
            }
        }.start()
    }

    private fun deliver(ok: Boolean, error: String?) {
        val callbacks: List<(Boolean, String?) -> Unit>
        synchronized(this) {
            loading = false
            callbacks = listeners.toList()
            listeners.clear()
        }
        mainHandler.post { callbacks.forEach { it(ok, error) } }
    }

    private fun fetchCards(): List<Postcard> {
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
        return byId.values.toList()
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
            addedAt = obj.optString("addedAt", ""),
            name = if (obj.isNull("name")) "" else obj.optString("name")
        )
    }

    private fun offsetOf(card: Postcard): String? {
        val lng = card.longitude ?: return null
        val o = Math.round(lng / 15.0).toInt().coerceIn(-12, 14)
        return "UTC" + if (o >= 0) "+$o" else "$o"
    }
}
