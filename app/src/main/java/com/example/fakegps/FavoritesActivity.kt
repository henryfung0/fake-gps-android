package com.example.fakegps

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.Shader
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.graphics.Outline
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

class FavoritesActivity : Activity() {

    private var syncing = false

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Loc.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_favorites)
        findViewById<Button>(R.id.favoritesBackBtn).setOnClickListener { finish() }
        renderFavorites()
    }

    override fun onResume() {
        super.onResume()
        renderFavorites()
        syncFavorites()
    }

    // ---- Favorite postcards (website ☆ star, favTs sync) ----
    // Card ids are the website ids as-is: coordinate cards use
    // "lat,lng", no-coordinate cards use "unknown:<hash>". Both match
    // Postcard.id directly; the old page only listed Map favorites
    // (lat/lng places) and never synced, so a postcard starred on the
    // website - or any no-coordinate favorite - never showed here.

    private fun syncPrefs() = getSharedPreferences("henrypc_sync", Context.MODE_PRIVATE)

    private fun loadFavTs(): MutableMap<String, Long> {
        val map = mutableMapOf<String, Long>()
        try {
            val obj = JSONObject(syncPrefs().getString("favTs", "{}") ?: "{}")
            for (key in obj.keys()) map[key] = obj.optLong(key)
        } catch (e: Exception) {
            AppLog.warn("Failed to parse favTs", e, tag = "Favorites")
        }
        return map
    }

    private fun saveFavTs(favTs: Map<String, Long>) {
        val obj = JSONObject()
        for ((k, v) in favTs) obj.put(k, v)
        syncPrefs().edit().putString("favTs", obj.toString()).apply()
    }

    /** Pull /api/state, merge favTs (largest |ts| wins, website rule),
     *  mirror coordinate favorites into Map favorites, re-render. */
    private fun syncFavorites() {
        if (syncing) return
        val token = syncPrefs().getString("token", null) ?: return
        if (PostcardsStore.cards == null) {
            PostcardsLoader.loadAsync { ok, _ ->
                if (ok && !isFinishing && !isDestroyed) syncFavorites()
            }
            return
        }
        syncing = true
        Thread {
            try {
                val conn = URL("https://henrypc.vercel.app/api/state")
                    .openConnection() as HttpURLConnection
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                conn.setRequestProperty("Authorization", "Bearer $token")
                val code = conn.responseCode
                val text = (if (code == 200) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() } ?: ""
                conn.disconnect()
                if (code != 200) return@Thread
                val state = JSONObject(text)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    val favTs = loadFavTs()
                    val remote = state.optJSONObject("favTs")
                    if (remote != null) {
                        for (key in remote.keys()) {
                            val ts = remote.optLong(key)
                            val local = favTs[key]
                            if (ts != 0L && (local == null ||
                                    Math.abs(ts) > Math.abs(local))
                            ) favTs[key] = ts
                        }
                    }
                    val favorites = state.optJSONArray("favorites")
                    if (favorites != null) {
                        for (i in 0 until favorites.length()) {
                            val id = favorites.optString(i)
                            if (id.isNotEmpty() && id !in favTs) favTs[id] = 1L
                        }
                    }
                    saveFavTs(favTs)
                    mirrorFavTsToMap(favTs)
                    renderFavorites()
                }
            } catch (e: Exception) {
                AppLog.warn("Favorite sync failed", e, tag = "Favorites")
            } finally {
                syncing = false
            }
        }.start()
    }

    private fun mirrorFavTsToMap(favTs: Map<String, Long>) {
        val cards = PostcardsStore.cards ?: return
        val favs = MockLocationState.loadFavorites(this)
        var changed = false
        for (card in cards) {
            val ts = favTs[card.id] ?: continue
            val lat = card.latitude; val lng = card.longitude
            if (lat == null || lng == null) continue
            val existing = favs.firstOrNull {
                it.cardId == card.id ||
                    (Math.abs(it.latitude - lat) < 1e-9 &&
                        Math.abs(it.longitude - lng) < 1e-9)
            }
            if (ts > 0 && existing == null) {
                val label = card.name.ifEmpty {
                    PostcardsActivity.topicLabelFor(card.topic, Loc.currentLang(this))
                }
                favs.add(FavoritePlace(label, lat, lng, card.id))
                changed = true
            } else if (ts < 0 && existing != null && existing.cardId == card.id) {
                favs.remove(existing)
                changed = true
            }
        }
        if (changed) MockLocationState.saveFavorites(this, favs)
    }

    /** Starred postcards not already shown as a Map favorite row -
     *  mainly no-coordinate ("unknown:<hash>") favorites, which have
     *  no lat/lng place to fly to but are still favorites. */
    private fun postcardOnlyFavorites(favorites: List<FavoritePlace>): List<Postcard> {
        val cards = PostcardsStore.cards ?: return emptyList()
        val favTs = loadFavTs()
        if (favTs.isEmpty()) return emptyList()
        return cards.filter { card ->
            (favTs[card.id] ?: 0L) > 0 && favorites.none { fav ->
                fav.cardId == card.id ||
                    (card.latitude != null && card.longitude != null &&
                        Math.abs(fav.latitude - card.latitude) < 1e-9 &&
                        Math.abs(fav.longitude - card.longitude) < 1e-9)
            }
        }
    }

    /** Postcard behind a Map favorite: by cardId first, else exact coordinate. */
    private fun findCard(fav: FavoritePlace): Postcard? {
        val cards = PostcardsStore.cards ?: return null
        if (fav.cardId != null) cards.firstOrNull { it.id == fav.cardId }?.let { return it }
        return cards.firstOrNull { card ->
            card.latitude != null && card.longitude != null &&
                Math.abs(fav.latitude - card.latitude) < 1e-9 &&
                Math.abs(fav.longitude - card.longitude) < 1e-9
        }
    }

    private fun unstarPostcard(cardId: String) {
        val favTs = loadFavTs()
        favTs[cardId] = -System.currentTimeMillis()
        saveFavTs(favTs)
        val token = syncPrefs().getString("token", null) ?: return
        Thread {
            try {
                val body = JSONObject().apply {
                    val obj = JSONObject()
                    for ((k, v) in favTs) obj.put(k, v)
                    put("favTs", obj)
                    put("favorites", JSONArray(
                        favTs.filterValues { it > 0 }.keys.toList()))
                }
                val conn = URL("https://henrypc.vercel.app/api/state")
                    .openConnection() as HttpURLConnection
                conn.requestMethod = "PUT"
                conn.doOutput = true
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                conn.setRequestProperty("Authorization", "Bearer $token")
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
                conn.responseCode
                conn.disconnect()
            } catch (e: Exception) {
                AppLog.warn("Favorite push failed", e, tag = "Favorites")
            }
        }.start()
    }


    /** Old Map favorites were saved with the coordinate as the name;
     *  replace it with the postcard name when we can find the card. */
    private fun migrateLegacyFavoriteNames(favorites: MutableList<FavoritePlace>) {
        var changed = false
        for (i in favorites.indices) {
            val fav = favorites[i]
            val card = findCard(fav) ?: continue
            if (card.name.isNotEmpty() && fav.name != card.name &&
                fav.name.replace(" ", "").matches(Regex("-?\\d+\\.\\d+,-?\\d+\\.\\d+"))
            ) {
                favorites[i] = fav.copy(name = card.name, cardId = fav.cardId ?: card.id)
                changed = true
            }
        }
        if (changed) MockLocationState.saveFavorites(this, favorites)
    }

    private fun renderFavorites() {
        val container = findViewById<LinearLayout>(R.id.favoritesList)
        container.removeAllViews()
        if (PostcardsStore.cards == null) {
            PostcardsLoader.loadAsync { ok, _ ->
                if (ok && !isFinishing && !isDestroyed) renderFavorites()
            }
        }
        val favorites = MockLocationState.loadFavorites(this)
        migrateLegacyFavoriteNames(favorites)
        val postcardFavs = postcardOnlyFavorites(favorites)
        if (favorites.isEmpty() && postcardFavs.isEmpty()) {
            val empty = TextView(this).apply {
                text = getString(R.string.no_favorites)
                textSize = 16f
                setTextColor(getColor(R.color.text_secondary))
                gravity = Gravity.CENTER
                setPadding(0, px(48), 0, 0)
            }
            container.addView(empty)
            return
        }
        for (fav in favorites) {
            container.addView(buildRow(fav))
        }
        for (card in postcardFavs) {
            container.addView(buildPostcardRow(card))
        }
    }

    private fun buildPostcardRow(card: Postcard): LinearLayout {
        val open = {
            val lat = card.latitude; val lng = card.longitude
            if (lat != null && lng != null) {
                useFavorite(FavoritePlace(
                    card.name.ifEmpty {
                        PostcardsActivity.topicLabelFor(card.topic, Loc.currentLang(this))
                    }, lat, lng, card.id))
            } else if (card.sourceUrl.isNotEmpty()) {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(card.sourceUrl)))
                } catch (e: Exception) {
                    AppLog.warn("Cannot open postcard source", e, tag = "Favorites")
                }
            }
        }
        return FavoriteRowUi.buildPostcardRow(
            this, card,
            getFavShowPostcardImage(), getFavShowCategoryIcon(), getFavSpotIconMode(),
            onClick = open,
            onRemove = {
                unstarPostcard(card.id)
                renderFavorites()
                Toast.makeText(this, R.string.toast_favorite_removed, Toast.LENGTH_SHORT).show()
            }
        )
    }

    private fun getFavShowPostcardImage(): Boolean {
        return MockLocationState.loadFavShowPostcardImage(this)
    }

    private fun getFavShowCategoryIcon(): Boolean {
        return MockLocationState.loadFavShowCategoryIcon(this)
    }

    private fun getFavSpotIconMode(): Int {
        return MockLocationState.loadFavSpotIconMode(this)
    }

    private fun buildRow(fav: FavoritePlace): LinearLayout =
        FavoriteRowUi.buildPlaceRow(
            this, fav, findCard(fav),
            getFavShowPostcardImage(), getFavShowCategoryIcon(), getFavSpotIconMode(),
            onClick = { useFavorite(fav) },
            onEdit = { editFavoriteName(fav) },
            onRemove = { confirmRemoveFavorite(fav) }
        )

    private fun useFavorite(fav: FavoritePlace) {
        MockLocationState.saveLastLocation(this, fav.latitude, fav.longitude)
        if (MockLocationState.status.isRunning) {
            MockLocationService.updateLocation(
                this,
                fav.latitude,
                fav.longitude,
                MockLocationState.loadJitterEnabled(this)
            )
        }
        Toast.makeText(this, fav.name, Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun editFavoriteName(fav: FavoritePlace) {
        val input = EditText(this).apply {
            setText(fav.name)
            setSelection(fav.name.length)
            setHint(R.string.favorite_name_hint)
            inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(getColor(R.color.text_primary))
            setHintTextColor(getColor(R.color.text_secondary))
        }
        val wrap = FrameLayout(this).apply {
            setPadding(px(16), px(8), px(16), 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_edit_favorite_title)
            .setView(wrap)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.action_save) { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isEmpty()) {
                    Toast.makeText(this, R.string.toast_name_required, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val favs = MockLocationState.loadFavorites(this)
                val index = favs.indexOf(fav)
                if (index >= 0) {
                    favs[index] = favs[index].copy(name = newName)
                    MockLocationState.saveFavorites(this, favs)
                    renderFavorites()
                }
            }
            .show()
    }

    private fun confirmRemoveFavorite(fav: FavoritePlace) {
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_delete_title)
            .setMessage(getString(R.string.dialog_delete_message, fav.name))
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_remove) { _, _ ->
                val favs = MockLocationState.loadFavorites(this)
                val index = favs.indexOf(fav)
                if (index >= 0) favs.removeAt(index)
                MockLocationState.saveFavorites(this, favs)
                // Un-star the linked postcard too, else the next sync
                // mirror would add this favorite straight back.
                val cardId = fav.cardId ?: findCard(fav)?.id
                if (cardId != null && (loadFavTs()[cardId] ?: 0L) > 0) {
                    unstarPostcard(cardId)
                }
                renderFavorites()
                Toast.makeText(this, R.string.toast_favorite_removed, Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun px(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()
}
