package com.example.fakegps

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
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
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.ConcurrentHashMap

class FavoritesActivity : Activity() {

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
        if (favorites.isEmpty()) {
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
        if (card != null && spotIconMode != 0) {
            val spotIconView = when (spotIconMode) {
                1 -> iconChip(spotIcon(card.spot)) // left with icon
                2 -> spotIconBackground(card) // background
                else -> null
            }
            spotIconView?.let {
                if (spotIconMode == 1) {
                    (it.layoutParams as LinearLayout.LayoutParams).marginStart = px(4)
                }
                top.addView(it)
            }
        }
        val name = TextView(this).apply {
            text = fav.name
            textSize = 15f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (card != null && (showCategoryIcon || spotIconMode != 0)) marginStart = px(6)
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
            if (fav.name == legacyName) {
                favorites[i] = fav.copy(name = topicName)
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

    private fun spotIconBackground(card: Postcard?): FrameLayout {
        val spot = card?.spot?.let { if (it in SPOT_BG) it else "unknown" } ?: "unknown"
        val box = FrameLayout(this).apply {
            background = spotContentBackground(spot)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(px(48), px(48)).apply {
                marginEnd = px(10)
            }
        }
        val icon = spotIcon(spot)
        icon.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        )
        box.addView(icon)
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
                renderFavorites()
                Toast.makeText(this, R.string.toast_favorite_removed, Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun px(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()
}
