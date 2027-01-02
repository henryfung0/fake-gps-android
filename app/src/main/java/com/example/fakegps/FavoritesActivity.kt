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

    // Spot card colors: same palette as PostcardsActivity / website dark theme.
    private val SPOT_BG = mapOf(
        "mushroom" to 0xFF3A2721.toInt(),
        "flower" to 0xFF382431.toInt(),
        "hidden" to 0xFF2C2942.toInt(),
        "unknown" to 0xFF26313A.toInt()
    )

    // Cache for tile bitmaps (mushroom, flower, hidden, unknown patterns)
    private val tileCache = ConcurrentHashMap<String, Bitmap>()

    private fun tileBitmap(spot: String): Bitmap {
        return tileCache.getOrPut(spot) {
            val res = when (spot) {
                "mushroom" -> R.drawable.ic_tile_mushroom
                "flower" -> R.drawable.ic_tile_flower
                "hidden" -> R.drawable.ic_tile_hidden
                else -> R.drawable.ic_tile_unknown
            }
            val src = BitmapFactory.decodeResource(resources, res)
            val size = px(72)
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
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(12), px(10), px(8), px(10))
            setBackgroundResource(R.drawable.bg_card)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = px(8) }
        }
        if (getFavShowPostcardImage()) row.addView(thumbnail(card))
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val spotIconMode = getFavSpotIconMode()
        // Background mode: spot tint + repeating spot icons behind the
        // whole name/coordinate box, like the website / Postcards page.
        if (spotIconMode == 2) applySpotInfoBackground(info, card)
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (getFavShowCategoryIcon()) {
            top.addView(iconChip(topicIcon(card.topic)))
        }
        if (spotIconMode == 1) {
            top.addView(iconChip(spotIcon(card.spot)).apply {
                (layoutParams as LinearLayout.LayoutParams).marginStart = px(4)
            })
        }
        val title = TextView(this).apply {
            text = card.name.ifEmpty {
                PostcardsActivity.topicLabelFor(card.topic, Loc.currentLang(this@FavoritesActivity))
            }
            textSize = 15f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (getFavShowCategoryIcon() || spotIconMode == 1) marginStart = px(6)
            }
        }
        top.addView(title)
        val sub = TextView(this).apply {
            text = card.coord ?: getString(R.string.label_unknown_coordinate)
            textSize = 12f
            setTextColor(getColor(R.color.text_secondary))
            setPadding(0, px(2), 0, 0)
        }
        info.addView(top)
        info.addView(sub)
        row.addView(info)
        val remove = Button(this).apply {
            text = "✕"
            textSize = 14f
            setTextColor(getColor(R.color.accent_red))
            setBackgroundResource(R.drawable.bg_button_secondary)
            contentDescription = getString(R.string.cd_remove_favorite)
            minWidth = 0
            minimumWidth = 0
            setPadding(px(12), 0, px(12), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, px(36)
            ).apply { marginStart = px(6) }
        }
        row.addView(remove)
        val open = {
            val lat = card.latitude; val lng = card.longitude
            if (lat != null && lng != null) {
                useFavorite(FavoritePlace(title.text.toString(), lat, lng, card.id))
            } else if (card.sourceUrl.isNotEmpty()) {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(card.sourceUrl)))
                } catch (e: Exception) {
                    AppLog.warn("Cannot open postcard source", e, tag = "Favorites")
                }
            }
        }
        row.setOnClickListener { open() }
        info.setOnClickListener { open() }
        remove.setOnClickListener {
            unstarPostcard(card.id)
            renderFavorites()
            Toast.makeText(this, R.string.toast_favorite_removed, Toast.LENGTH_SHORT).show()
        }
        return row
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

    private fun buildRow(fav: FavoritePlace): LinearLayout {
        val showPostcardImage = getFavShowPostcardImage()
        val showCategoryIcon = getFavShowCategoryIcon()
        val spotIconMode = getFavSpotIconMode()

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(12), px(10), px(8), px(10))
            setBackgroundResource(R.drawable.bg_card)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = px(8)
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
        val card = findCard(fav)
        if (card != null && showCategoryIcon) {
            top.addView(iconChip(topicIcon(card.topic)))
        }
        if (card != null && spotIconMode == 1) {
            // Left mode: small spot icon chip beside the name.
            top.addView(iconChip(spotIcon(card.spot)).apply {
                (layoutParams as LinearLayout.LayoutParams).marginStart = px(4)
            })
        }
        if (card != null && spotIconMode == 2) {
            // Background mode: spot tint + repeating spot icons behind
            // the whole name/coordinate box, like the website /
            // Postcards page - not a separate icon box.
            applySpotInfoBackground(info, card)
        }
        val name = TextView(this).apply {
            text = fav.name
            textSize = 15f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (card != null && (showCategoryIcon || spotIconMode == 1)) marginStart = px(6)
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
                topMargin = px(2)
            }
        }
        info.addView(top)
        info.addView(coord)
        val edit = ImageButton(this).apply {
            setImageResource(R.drawable.ic_edit)
            setColorFilter(getColor(R.color.text_primary))
            setBackgroundResource(R.drawable.bg_button_secondary)
            contentDescription = getString(R.string.cd_edit_favorite)
            setPadding(px(8), px(8), px(8), px(8))
            layoutParams = LinearLayout.LayoutParams(px(36), px(36)).apply {
                marginStart = px(6)
            }
        }
        val remove = Button(this).apply {
            text = "✕"
            textSize = 14f
            setTextColor(getColor(R.color.accent_red))
            setBackgroundResource(R.drawable.bg_button_secondary)
            contentDescription = getString(R.string.cd_remove_favorite)
            minWidth = 0
            minimumWidth = 0
            setPadding(px(12), 0, px(12), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                px(36)
            ).apply {
                marginStart = px(6)
            }
        }
        if (showPostcardImage) {
            row.addView(thumbnail(card))
        }
        row.addView(info)
        row.addView(edit)
        row.addView(remove)
        row.setOnClickListener { useFavorite(fav) }
        info.setOnClickListener { useFavorite(fav) }
        top.setOnClickListener { useFavorite(fav) }
        name.setOnClickListener { useFavorite(fav) }
        coord.setOnClickListener { useFavorite(fav) }
        edit.setOnClickListener { editFavoriteName(fav) }
        remove.setOnClickListener { confirmRemoveFavorite(fav) }
        return row
    }

    private fun thumbnail(card: Postcard?): FrameLayout {
        val box = FrameLayout(this).apply {
            setBackgroundResource(R.drawable.bg_thumb)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(px(48), px(48)).apply {
                marginEnd = px(10)
            }
        }
        val placeholder = ImageView(this).apply {
            setImageResource(R.drawable.ic_pin)
            setColorFilter(getColor(R.color.text_secondary))
            layoutParams = FrameLayout.LayoutParams(px(22), px(22), Gravity.CENTER)
        }
        box.addView(placeholder)
        if (card != null && PostcardImages.url(card) != null) {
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
            } else {
                PostcardImages.load(card) { bitmap ->
                    if (isFinishing || isDestroyed) return@load
                    if (image.tag == key) {
                        image.setImageBitmap(bitmap)
                        image.visibility = View.VISIBLE
                        placeholder.visibility = View.GONE
                    }
                }
            }
        }
        return box
    }

    private fun findCard(fav: FavoritePlace): Postcard? {
        val cards = PostcardsStore.cards ?: return null
        if (fav.cardId != null) {
            cards.firstOrNull { it.id == fav.cardId }?.let { return it }
        }
        return cards.firstOrNull { card ->
            val lat = card.latitude
            val lng = card.longitude
            lat != null && lng != null &&
                Math.abs(lat - fav.latitude) < 1e-9 &&
                Math.abs(lng - fav.longitude) < 1e-9
        }
    }

    private fun migrateLegacyFavoriteNames(favorites: MutableList<FavoritePlace>) {
        if (PostcardsStore.cards == null) return
        val lang = Loc.currentLang(this)
        var changed = false
        for (i in favorites.indices) {
            val fav = favorites[i]
            val card = findCard(fav) ?: continue
            val topicName = PostcardsActivity.topicLabelFor(card.topic, lang)
            val legacyName = getString(R.string.favorite_name, topicName, card.coord ?: "").trim()
            var updated = fav
            if (updated.name == legacyName) {
                updated = updated.copy(name = card.name.ifEmpty { topicName })
            }
            if (updated.cardId == null) updated = updated.copy(cardId = card.id)
            if (updated != fav) {
                favorites[i] = updated
                changed = true
            }
        }
        if (changed) MockLocationState.saveFavorites(this, favorites)
    }

    private fun topicIcon(topic: String): View {
        val res = PostcardsActivity.topicDrawableFor(topic)
        if (res != null) {
            return ImageView(this).apply {
                setImageResource(res)
                layoutParams = FrameLayout.LayoutParams(px(16), px(16), Gravity.CENTER)
            }
        }
        return emojiText(PostcardsActivity.topicEmojiFor(topic))
    }

    private fun spotIcon(spot: String): View = when (spot) {
        "mushroom" -> emojiText("🍄")
        "flower" -> emojiText("🌸")
        "hidden" -> ImageView(this).apply {
            setImageResource(R.drawable.ic_detector)
            layoutParams = FrameLayout.LayoutParams(px(16), px(16), Gravity.CENTER)
        }
        else -> emojiText("❓")
    }

    /**
     * Spot icon "background" display: the name/coordinate box gets the
     * spot tint with the mushroom/flower/hidden/unknown icon repeating
     * behind the text, same as the website card info area and the
     * Postcards page content background.
     */
    private fun applySpotInfoBackground(info: LinearLayout, card: Postcard) {
        val spot = if (card.spot in SPOT_BG) card.spot else "unknown"
        info.background = spotContentBackground(spot)
        info.setPadding(px(10), px(8), px(10), px(8))
        info.clipToOutline = true
        info.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(
                    0, 0, view.width, view.height, px(10).toFloat()
                )
            }
        }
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
        setPadding(px(4), px(4), px(4), px(4))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        addView(child)
    }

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
