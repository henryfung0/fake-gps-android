package com.example.fakegps

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.ConcurrentHashMap

/**
 * Single source of truth for a Favorite row.
 *
 * Map Favorites, the Settings -> Favorite preview and the joystick
 * quick-favorites list all build rows
 * through here, so the preview can never drift from the real page
 * (spot background, category/spot chips, thumbnail, buttons).
 * Preview mode only disables the buttons / click actions.
 */
object FavoriteRowUi {

    // Spot card colors: same palette as PostcardsActivity / website.
    private val SPOT_BG = mapOf(
        "mushroom" to 0xFF3A2721.toInt(),
        "flower" to 0xFF382431.toInt(),
        "hidden" to 0xFF2C2942.toInt(),
        "unknown" to 0xFF26313A.toInt()
    )

    private val tileCache = ConcurrentHashMap<String, Bitmap>()

    private fun Context.dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun tileBitmap(context: Context, spot: String): Bitmap {
        return tileCache.getOrPut(spot) {
            val res = when (spot) {
                "mushroom" -> R.drawable.ic_tile_mushroom
                "flower" -> R.drawable.ic_tile_flower
                "hidden" -> R.drawable.ic_tile_hidden
                else -> R.drawable.ic_tile_unknown
            }
            val src = BitmapFactory.decodeResource(context.resources, res)
            val size = context.dp(72)
            Bitmap.createScaledBitmap(src, size, size, true)
        }
    }

    private fun spotContentBackground(context: Context, spot: String): LayerDrawable {
        val color = ColorDrawable(SPOT_BG[spot] ?: SPOT_BG["unknown"]!!)
        val pattern = BitmapDrawable(context.resources, tileBitmap(context, spot)).apply {
            tileModeX = Shader.TileMode.REPEAT
            tileModeY = Shader.TileMode.REPEAT
            alpha = 42
        }
        return LayerDrawable(arrayOf(color, pattern))
    }

    /**
     * Spot icon "background" display: the name/coordinate box gets the
     * spot tint with the mushroom/flower/hidden/unknown icon repeating
     * behind the text, same as the website card info area.
     */
    private fun applySpotInfoBackground(context: Context, info: LinearLayout, card: Postcard) {
        val spot = if (card.spot in SPOT_BG) card.spot else "unknown"
        info.background = spotContentBackground(context, spot)
        // Padding/height live in infoBox() for every mode, so switching
        // to background never changes the row height.
        info.clipToOutline = true
        info.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(
                    0, 0, view.width, view.height, context.dp(10).toFloat()
                )
            }
        }
    }

    fun buildPlaceRow(
        context: Context,
        fav: FavoritePlace,
        card: Postcard?,
        showPostcardImage: Boolean,
        showCategoryIcon: Boolean,
        spotIconMode: Int,
        preview: Boolean = false,
        onClick: (() -> Unit)? = null,
        onEdit: (() -> Unit)? = null,
        onRemove: (() -> Unit)? = null,
        showButtons: Boolean = true
    ): LinearLayout {
        val row = baseRow(context)
        val info = infoBox(context, card, showCategoryIcon, spotIconMode)
        val top = info.getChildAt(0) as LinearLayout
        val name = TextView(context).apply {
            text = fav.name
            textSize = 15f
            setTextColor(context.getColor(R.color.text_primary))
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            ).apply {
                if (card != null && (showCategoryIcon || spotIconMode == 1)) {
                    marginStart = context.dp(6)
                }
            }
        }
        top.addView(name)
        info.addView(coordText(
            context,
            MockLocationState.formatCoord(fav.latitude) + ", " +
                MockLocationState.formatCoord(fav.longitude)
        ))
        if (showPostcardImage) row.addView(thumbnail(context, card))
        row.addView(info)
        if (showButtons) {
            row.addView(editButton(context, preview, onEdit))
            row.addView(removeButton(context, preview, onRemove))
        }
        if (!preview && onClick != null) {
            row.setOnClickListener { onClick() }
            info.setOnClickListener { onClick() }
            top.setOnClickListener { onClick() }
            name.setOnClickListener { onClick() }
        }
        return row
    }

    fun buildPostcardRow(
        context: Context,
        card: Postcard,
        showPostcardImage: Boolean,
        showCategoryIcon: Boolean,
        spotIconMode: Int,
        preview: Boolean = false,
        onClick: (() -> Unit)? = null,
        onRemove: (() -> Unit)? = null
    ): LinearLayout {
        val row = baseRow(context)
        if (showPostcardImage) row.addView(thumbnail(context, card))
        val info = infoBox(context, card, showCategoryIcon, spotIconMode)
        val top = info.getChildAt(0) as LinearLayout
        val title = TextView(context).apply {
            text = card.name.ifEmpty {
                PostcardsActivity.topicLabelFor(card.topic, Loc.currentLang(context))
            }
            textSize = 15f
            setTextColor(context.getColor(R.color.text_primary))
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            ).apply {
                if (showCategoryIcon || spotIconMode == 1) marginStart = context.dp(6)
            }
        }
        top.addView(title)
        info.addView(coordText(
            context,
            card.coord ?: context.getString(R.string.label_unknown_coordinate)
        ))
        row.addView(info)
        row.addView(removeButton(context, preview, onRemove))
        if (!preview && onClick != null) {
            row.setOnClickListener { onClick() }
            info.setOnClickListener { onClick() }
        }
        return row
    }

    private fun baseRow(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(context.dp(12), context.dp(10), context.dp(8), context.dp(10))
        setBackgroundResource(R.drawable.bg_card)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = context.dp(8) }
    }

    /** Info box with category chip, left spot chip, or spot background. */
    private fun infoBox(
        context: Context,
        card: Postcard?,
        showCategoryIcon: Boolean,
        spotIconMode: Int
    ): LinearLayout {
        val info = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            // Same padding and fixed height in every spot mode (none /
            // left chip / background) so the preview and favorite rows
            // keep exactly the same height when the mode changes.
            setPadding(context.dp(10), context.dp(8), context.dp(10), context.dp(8))
            layoutParams = LinearLayout.LayoutParams(
                0, context.dp(52), 1f
            )
        }
        if (card != null && spotIconMode == 2) {
            applySpotInfoBackground(context, info, card)
        }
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (card != null && showCategoryIcon) {
            top.addView(iconChip(context, topicIcon(context, card.topic)))
        }
        if (card != null && spotIconMode == 1) {
            top.addView(iconChip(context, spotIcon(context, card.spot)).apply {
                (layoutParams as LinearLayout.LayoutParams).marginStart = context.dp(4)
            })
        }
        info.addView(top)
        return info
    }

    private fun coordText(context: Context, value: String): TextView =
        TextView(context).apply {
            text = value
            textSize = 12f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(context.getColor(R.color.text_secondary))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(2) }
        }

    private fun editButton(
        context: Context,
        preview: Boolean,
        onEdit: (() -> Unit)?
    ): ImageButton = ImageButton(context).apply {
        setImageResource(R.drawable.ic_edit)
        setColorFilter(
            context.getColor(
                if (preview) R.color.text_secondary else R.color.text_primary
            )
        )
        setBackgroundResource(R.drawable.bg_button_secondary)
        contentDescription = context.getString(R.string.cd_edit_favorite)
        if (preview) {
            alpha = 0.4f
            isEnabled = false
        }
        setPadding(context.dp(8), context.dp(8), context.dp(8), context.dp(8))
        layoutParams = LinearLayout.LayoutParams(context.dp(36), context.dp(36)).apply {
            marginStart = context.dp(6)
        }
        if (!preview && onEdit != null) setOnClickListener { onEdit() }
    }

    private fun removeButton(
        context: Context,
        preview: Boolean,
        onRemove: (() -> Unit)?
    ): Button = Button(context).apply {
        text = "✕"
        textSize = 14f
        setTextColor(
            context.getColor(
                if (preview) R.color.text_secondary else R.color.accent_red
            )
        )
        setBackgroundResource(R.drawable.bg_button_secondary)
        contentDescription = context.getString(R.string.cd_remove_favorite)
        if (preview) {
            alpha = 0.4f
            isEnabled = false
        }
        minWidth = 0
        minimumWidth = 0
        setPadding(context.dp(12), 0, context.dp(12), 0)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, context.dp(36)
        ).apply { marginStart = context.dp(6) }
        if (!preview && onRemove != null) setOnClickListener { onRemove() }
    }

    private fun thumbnail(context: Context, card: Postcard?): FrameLayout {
        val box = FrameLayout(context).apply {
            setBackgroundResource(R.drawable.bg_thumb)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(context.dp(48), context.dp(48)).apply {
                marginEnd = context.dp(10)
            }
        }
        val placeholder = ImageView(context).apply {
            setImageResource(R.drawable.ic_pin)
            setColorFilter(context.getColor(R.color.text_secondary))
            layoutParams = FrameLayout.LayoutParams(
                context.dp(22), context.dp(22), Gravity.CENTER
            )
        }
        box.addView(placeholder)
        if (card != null && PostcardImages.url(card) != null) {
            val key = PostcardImages.cacheKey(card)
            val image = ImageView(context).apply {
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
                // Actually fetch it: previously only an already-cached
                // bitmap showed, so favorite rows kept the pin
                // placeholder unless the Postcards tab had loaded
                // that exact card image first.
                PostcardImages.load(card) { bitmap ->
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

    private fun topicIcon(context: Context, topic: String): View {
        val res = PostcardsActivity.topicDrawableFor(topic)
        if (res != null) {
            return ImageView(context).apply {
                setImageResource(res)
                layoutParams = FrameLayout.LayoutParams(
                    context.dp(16), context.dp(16), Gravity.CENTER
                )
            }
        }
        return emojiText(context, PostcardsActivity.topicEmojiFor(topic))
    }

    private fun spotIcon(context: Context, spot: String): View = when (spot) {
        "mushroom" -> emojiText(context, "🍄")
        "flower" -> emojiText(context, "🌸")
        "hidden" -> ImageView(context).apply {
            setImageResource(R.drawable.ic_detector)
            layoutParams = FrameLayout.LayoutParams(
                context.dp(16), context.dp(16), Gravity.CENTER
            )
        }
        else -> emojiText(context, "❓")
    }

    private fun emojiText(context: Context, emoji: String): TextView =
        TextView(context).apply {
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

    private fun iconChip(context: Context, child: View): FrameLayout =
        FrameLayout(context).apply {
            setBackgroundResource(R.drawable.bg_chip)
            setPadding(context.dp(4), context.dp(4), context.dp(4), context.dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            addView(child)
        }
}
