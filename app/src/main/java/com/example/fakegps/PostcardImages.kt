package com.example.fakegps

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

object PostcardImages {
    private const val BASE = "https://henrypc.vercel.app"
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newFixedThreadPool(4)

    fun url(card: Postcard): String? {
        val img = card.img
        if (!img.isNullOrEmpty()) {
            return if (img.startsWith("http")) img else BASE + img
        }
        if (card.sheet >= 0) return "$BASE/sheet${card.sheet}.webp"
        return null
    }

    fun cacheKey(card: Postcard): String? {
        val u = url(card) ?: return null
        return u + "|" + card.sx + "," + card.sy
    }

    fun cached(card: Postcard): Bitmap? {
        val key = cacheKey(card) ?: return null
        return PostcardsStore.bitmapCache[key]
    }

    fun load(card: Postcard, callback: (Bitmap) -> Unit) {
        val u = url(card) ?: return
        val key = cacheKey(card) ?: return
        PostcardsStore.bitmapCache[key]?.let {
            callback(it)
            return
        }
        executor.execute {
            val bitmap = fetchBitmap(u, card) ?: return@execute
            if (PostcardsStore.bitmapCache.size > 400) PostcardsStore.bitmapCache.clear()
            PostcardsStore.bitmapCache[key] = bitmap
            mainHandler.post { callback(bitmap) }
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
                            w,
                            h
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
}
