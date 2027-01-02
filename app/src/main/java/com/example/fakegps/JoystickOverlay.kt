package com.example.fakegps

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.hypot
import kotlin.math.min

/**
 * GPS-Joystick-style floating control shown over other apps while mocking:
 * a blue round button that expands into a joystick pad (drag to walk in any
 * direction), speed chips, quick favorites and Stop.
 */
class JoystickOverlay(
    private val context: Context,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        /** x = east, y = north, magnitude 0..1. (0,0) means released. */
        fun onJoystick(x: Double, y: Double, speedMps: Double)
        fun onTeleport(favorite: FavoritePlace)
        fun onStop()
        fun onOpenApp()
    }

    companion object {
        private val BLUE = Color.parseColor("#1E88E5")
        private val BLUE_DARK = Color.parseColor("#1565C0")
        private val PANEL_BG = Color.parseColor("#E60F172A")
        private val TEXT_MAIN = Color.WHITE
        private val TEXT_DIM = Color.parseColor("#B0BEC5")
        private val SPEED_KMH = listOf(6, 12, 25, 50)

        fun canShow(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
    }

    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val loc: Context = Loc.wrap(context)

    private var root: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var coordText: TextView? = null
    private var speedKmh: Int = SPEED_KMH.first()
    private var expanded = false

    val isShowing: Boolean get() = root != null

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    fun show() {
        if (root != null || !canShow(context)) return
        val frame = FrameLayout(context)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(180)
        }
        root = frame
        params = lp
        showCollapsed()
        try {
            windowManager.addView(frame, lp)
        } catch (e: Exception) {
            AppLog.warn("Joystick overlay addView failed", e, tag = "JoystickOverlay")
            root = null
            params = null
        }
    }

    fun hide() {
        val frame = root ?: return
        callbacks.onJoystick(0.0, 0.0, speedKmh / 3.6)
        try {
            windowManager.removeView(frame)
        } catch (_: Exception) {
        }
        root = null
        params = null
        coordText = null
        expanded = false
    }

    fun setCoordinate(lat: Double, lng: Double) {
        // Called from the mock worker thread while steering.
        val text = "${MockLocationState.formatCoord(lat)}, ${MockLocationState.formatCoord(lng)}"
        coordText?.post { coordText?.text = text }
    }

    // ---- collapsed blue button ----

    private fun showCollapsed() {
        val frame = root ?: return
        expanded = false
        coordText = null
        frame.removeAllViews()
        val button = TextView(context).apply {
            text = "🕹"
            textSize = 26f
            gravity = Gravity.CENTER
            setTextColor(TEXT_MAIN)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(BLUE)
                setStroke(dp(2), BLUE_DARK)
            }
            elevation = dp(6).toFloat()
            contentDescription = loc.getString(R.string.overlay_title)
        }
        frame.addView(
            button,
            FrameLayout.LayoutParams(dp(58), dp(58))
        )
        attachDrag(button) { showPanel() }
    }

    // ---- expanded joystick panel ----

    private fun showPanel() {
        val frame = root ?: return
        expanded = true
        clampToScreen(dp(250))
        frame.removeAllViews()
        frame.addView(buildPanel())
    }

    private fun clampToScreen(panelWidth: Int) {
        val lp = params ?: return
        val screenWidth = context.resources.displayMetrics.widthPixels
        lp.x = lp.x.coerceIn(0, maxOf(0, screenWidth - panelWidth))
        lp.y = lp.y.coerceAtLeast(0)
        root?.let {
            try {
                windowManager.updateViewLayout(it, lp)
            } catch (_: Exception) {
            }
        }
    }

    private fun panelBackground(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(18).toFloat()
        setColor(PANEL_BG)
        setStroke(dp(1), BLUE_DARK)
    }

    private fun buildPanel(): LinearLayout {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBackground()
            setPadding(dp(14), dp(10), dp(14), dp(14))
            elevation = dp(8).toFloat()
        }

        // Header: drag handle + minimize
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            text = "🕹 ${loc.getString(R.string.overlay_title)}"
            textSize = 16f
            setTextColor(TEXT_MAIN)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val minimize = smallButton("—") { showCollapsed() }
        header.addView(title)
        header.addView(minimize)
        panel.addView(header)
        attachDrag(header) { /* tap on header does nothing */ }

        val coords = TextView(context).apply {
            textSize = 12f
            setTextColor(TEXT_DIM)
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(6))
        }
        coordText = coords
        val status = MockLocationState.status
        setCoordinate(status.latitude, status.longitude)
        panel.addView(coords)

        // Current location postcard image (if any)
        val currentPostcardCard = findCurrentPostcardCard(status.latitude, status.longitude)
        if (currentPostcardCard != null && PostcardImages.url(currentPostcardCard) != null) {
            panel.addView(buildCurrentPostcardPreview(currentPostcardCard))
        }

        val joystick = JoystickView(context) { x, y ->
            callbacks.onJoystick(x, y, speedKmh / 3.6)
        }
        panel.addView(
            joystick,
            LinearLayout.LayoutParams(dp(190), dp(190)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        )

        speedBtn = Button(context).apply {
            updateSpeedButtonText()
            textSize = 13f
            setTextColor(TEXT_MAIN)
            background = rounded(Color.parseColor("#37474F"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(10)
                bottomMargin = dp(10)
            }
            setOnClickListener { showSpeedDialog() }
        }
        panel.addView(speedBtn)

        // Favorites / Stop
        val actionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val favoritesBtn = Button(context).apply {
            text = "★ ${loc.getString(R.string.overlay_favorites)}"
            setTextColor(TEXT_MAIN)
            background = rounded(BLUE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = dp(8) }
            setOnClickListener { showFavorites() }
        }
        val stopBtn = Button(context).apply {
            text = "⏹ ${loc.getString(R.string.overlay_stop)}"
            setTextColor(TEXT_MAIN)
            background = rounded(Color.parseColor("#C62828"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { callbacks.onStop() }
        }
        actionRow.addView(favoritesBtn)
        actionRow.addView(stopBtn)
        panel.addView(actionRow)

        val openApp = TextView(context).apply {
            text = loc.getString(R.string.overlay_open_app)
            textSize = 12f
            setTextColor(TEXT_DIM)
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
            setOnClickListener { callbacks.onOpenApp() }
        }
        panel.addView(openApp)
        return panel
    }

    private fun styleChips(chips: List<Button>) {
        for ((index, chip) in chips.withIndex()) {
            val selected = SPEED_KMH[index] == speedKmh
            chip.background = rounded(if (selected) BLUE else Color.parseColor("#37474F"))
            chip.setTextColor(TEXT_MAIN)
        }
    }

    private fun updateSpeedButtonText() {
        speedBtn?.text = if (isRandomSpeed) {
            loc.getString(R.string.route_speed_random_btn, randomSpeedMinKmh, randomSpeedMaxKmh)
        } else {
            "${speedKmh} km/h"
        }
    }

    private var isRandomSpeed = false
    private var randomSpeedMinKmh = 5
    private var randomSpeedMaxKmh = 30

    private fun showSpeedDialog() {
        val presets = listOf(-1, 5, 10, 15, 30, 50, 80, 100)  // -1 = Random
        val labels = presets.map {
            if (it == -1) loc.getString(R.string.route_speed_random)
            else loc.getString(R.string.route_speed_option, it)
        }.toTypedArray()
        val checked = if (isRandomSpeed) 0 else presets.indexOf(speedKmh).coerceAtLeast(0)
        AlertDialog.Builder(loc)
            .setTitle(R.string.dialog_route_speed_title)
            .setSingleChoiceItems(labels, checked) { _, which ->
                if (presets[which] == -1) {
                    // Random speed - show min/max dialog
                    showRandomSpeedRangeDialog()
                } else {
                    speedKmh = presets[which]
                    isRandomSpeed = false
                    updateSpeedButtonText()
                }
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private var speedBtn: Button? = null

    private fun showRandomSpeedRangeDialog() {
        val view = LinearLayout(loc).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(8))
        }
        view.addView(TextView(loc).apply {
            text = loc.getString(R.string.settings_random_speed_car)
            textSize = 15f
            setTextColor(loc.getColor(R.color.text_primary))
            setTypeface(android.graphics.Typeface.DEFAULT_BOLD)
        })
        val minRow = LinearLayout(loc).apply { orientation = LinearLayout.HORIZONTAL }
        val minInput = EditText(loc).apply {
            setText(randomSpeedMinKmh.toString())
            hint = loc.getString(R.string.settings_random_speed_min)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setTextColor(loc.getColor(R.color.text_primary))
            setHintTextColor(loc.getColor(R.color.text_secondary))
        }
        minRow.addView(TextView(loc).apply {
            text = loc.getString(R.string.settings_random_speed_min)
            textSize = 14f
            setTextColor(loc.getColor(R.color.text_secondary))
            setPadding(dp(12), 0, dp(12), 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        })
        minRow.addView(minInput)
        view.addView(minRow)
        val maxRow = LinearLayout(loc).apply { orientation = LinearLayout.HORIZONTAL }
        val maxInput = EditText(loc).apply {
            setText(randomSpeedMaxKmh.toString())
            hint = loc.getString(R.string.settings_random_speed_max)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setTextColor(loc.getColor(R.color.text_primary))
            setHintTextColor(loc.getColor(R.color.text_secondary))
        }
        maxRow.addView(TextView(loc).apply {
            text = loc.getString(R.string.settings_random_speed_max)
            textSize = 14f
            setTextColor(loc.getColor(R.color.text_secondary))
            setPadding(dp(12), 0, dp(12), 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        })
        maxRow.addView(maxInput)
        view.addView(maxRow)
        AlertDialog.Builder(loc)
            .setTitle(loc.getString(R.string.settings_random_speed_help_title))
            .setView(view)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_save) { _, _ ->
                val min = minInput.text.toString().toIntOrNull() ?: 5
                val max = maxInput.text.toString().toIntOrNull() ?: 30
                if (min < max) {
                    randomSpeedMinKmh = min.coerceIn(1, 200)
                    randomSpeedMaxKmh = max.coerceIn(1, 200)
                    if (randomSpeedMinKmh >= randomSpeedMaxKmh) {
                        randomSpeedMaxKmh = randomSpeedMinKmh + 5
                    }
                    isRandomSpeed = true
                    updateSpeedButtonText()
                } else {
                    Toast.makeText(loc, R.string.toast_speed_range_invalid, Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    private fun rounded(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(12).toFloat()
        setColor(color)
    }

    private fun smallButton(label: String, onClick: () -> Unit): Button =
        Button(context).apply {
            text = label
            textSize = 14f
            minWidth = 0
            minimumWidth = 0
            setTextColor(TEXT_MAIN)
            background = rounded(Color.parseColor("#37474F"))
            setPadding(dp(12), dp(2), dp(12), dp(2))
            setOnClickListener { onClick() }
        }

    // ---- quick favorites ----

    private fun showFavorites() {
        val frame = root ?: return
        clampToScreen(dp(280))
        frame.removeAllViews()
        coordText = null

        val showPostcardImage = MockLocationState.loadFavShowPostcardImage(context)
        val showCategoryIcon = MockLocationState.loadFavShowCategoryIcon(context)
        val spotIconMode = MockLocationState.loadFavSpotIconMode(context)

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBackground()
            setPadding(dp(14), dp(10), dp(14), dp(14))
            elevation = dp(8).toFloat()
            layoutParams = FrameLayout.LayoutParams(dp(280), FrameLayout.LayoutParams.WRAP_CONTENT)
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(smallButton("‹") { showPanel() })
        header.addView(TextView(context).apply {
            text = " ★ ${loc.getString(R.string.overlay_favorites)}"
            textSize = 16f
            setTextColor(TEXT_MAIN)
        })
        panel.addView(header)
        attachDrag(header) { }

        val favorites = MockLocationState.loadFavoritesWithRoutes(context)
        if (favorites.isEmpty()) {
            panel.addView(TextView(context).apply {
                text = loc.getString(R.string.overlay_no_favorites)
                setTextColor(TEXT_DIM)
                setPadding(0, dp(12), 0, dp(4))
            })
        } else {
            val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            for (fav in favorites) {
                val card = findCard(fav)
                val row = buildFavoriteRow(fav, card, showPostcardImage, showCategoryIcon, spotIconMode)
                list.addView(row)
            }
            panel.addView(ScrollView(context).apply {
                addView(list)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(280)
                )
            })

            val nextFavBtn = Button(context).apply {
                text = "⏭ ${loc.getString(R.string.overlay_next_favorite)}"
                textSize = 13f
                setTextColor(TEXT_MAIN)
                background = rounded(Color.parseColor("#37474F"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(44)
                ).apply { topMargin = dp(10) }
                setOnClickListener { teleportNextFavorite(favorites) }
            }
            panel.addView(nextFavBtn)
        }
        frame.addView(panel)
    }

    private fun findCard(fav: FavoritePlace): Postcard? {
        val cards = PostcardsStore.cards ?: return null
        return cards.firstOrNull { c ->
            c.latitude != null && c.longitude != null &&
            kotlin.math.abs(c.latitude!! - fav.latitude) < 1e-9 &&
            kotlin.math.abs(c.longitude!! - fav.longitude) < 1e-9
        }
    }

    private fun teleportNextFavorite(favorites: List<FavoritePlace>) {
        if (favorites.size < 2) return
        val currentLat = MockLocationState.status.latitude
        val currentLng = MockLocationState.status.longitude
        var foundCurrent = false
        var nextFav: FavoritePlace? = null
        for (fav in favorites) {
            if (foundCurrent) {
                nextFav = fav
                break
            }
            if (kotlin.math.abs(fav.latitude - currentLat) < 1e-9 &&
                kotlin.math.abs(fav.longitude - currentLng) < 1e-9
            ) {
                foundCurrent = true
            }
        }
        if (nextFav == null) nextFav = favorites.first()
        callbacks.onTeleport(nextFav)
        showCollapsed()
    }

    private fun findCurrentPostcardCard(lat: Double, lng: Double): Postcard? {
        val cards = PostcardsStore.cards ?: return null
        return cards.firstOrNull { c ->
            c.latitude != null && c.longitude != null &&
            kotlin.math.abs(c.latitude!! - lat) < 1e-9 &&
            kotlin.math.abs(c.longitude!! - lng) < 1e-9
        }
    }

    private fun buildCurrentPostcardPreview(card: Postcard): FrameLayout {
        val box = FrameLayout(context).apply {
            setBackgroundResource(R.drawable.bg_thumb)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(dp(80), dp(80)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(6)
                bottomMargin = dp(6)
            }
        }
        val placeholder = ImageView(context).apply {
            setImageResource(R.drawable.ic_pin)
            setColorFilter(TEXT_DIM)
            layoutParams = FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER)
        }
        box.addView(placeholder)
        if (PostcardImages.url(card) != null) {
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

    private fun buildFavoriteRow(
        fav: FavoritePlace,
        card: Postcard?,
        showPostcardImage: Boolean,
        showCategoryIcon: Boolean,
        spotIconMode: Int
    ): LinearLayout {
        val row = LinearLayout(context).apply {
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
            isClickable = true
            setOnClickListener {
                callbacks.onTeleport(fav)
                showCollapsed()
            }
        }
        val info = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        // Category icon
        if (showCategoryIcon && card != null) {
            val topicIconView = when {
                PostcardsActivity.topicDrawableFor(card.topic) != null -> {
                    ImageView(context).apply {
                        setImageResource(PostcardsActivity.topicDrawableFor(card.topic)!!)
                        layoutParams = FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER)
                    }
                }
                else -> {
                    TextView(context).apply {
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
            val topicChip = FrameLayout(context).apply {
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
                        "hidden" -> ImageView(context).apply {
                            setImageResource(R.drawable.ic_detector)
                            layoutParams = FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER)
                        }
                        else -> emojiText("❓")
                    }
                    val spotChip = FrameLayout(context).apply {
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
                    val box = FrameLayout(context).apply {
                        setBackgroundResource(R.drawable.bg_thumb)
                        clipToOutline = true
                        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                            marginEnd = dp(10)
                        }
                    }
                    val placeholder = ImageView(context).apply {
                        setImageResource(R.drawable.ic_pin)
                        setColorFilter(Color.parseColor("#B0BEC5"))
                        layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
                    }
                    box.addView(placeholder)
                    if (card.img != null) {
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

        val name = TextView(context).apply {
            text = fav.name
            textSize = 15f
            setTextColor(TEXT_MAIN)
            setTypeface(android.graphics.Typeface.DEFAULT_BOLD)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (showCategoryIcon || spotIconMode != 0) marginStart = dp(6)
            }
        }
        top.addView(name)

        val coord = TextView(context).apply {
            text = "${MockLocationState.formatCoord(fav.latitude)}, " +
                MockLocationState.formatCoord(fav.longitude)
            textSize = 12f
            setTextColor(TEXT_DIM)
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
            row.addView(buildThumbnail(card))
        }
        row.addView(info)

        return row
    }

    private fun buildThumbnail(card: Postcard): FrameLayout {
        val box = FrameLayout(context).apply {
            setBackgroundResource(R.drawable.bg_thumb)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                marginEnd = dp(10)
            }
        }
        val placeholder = ImageView(context).apply {
            setImageResource(R.drawable.ic_pin)
            setColorFilter(Color.parseColor("#B0BEC5"))
            layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
        }
        box.addView(placeholder)
        if (PostcardImages.url(card) != null) {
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

    private fun emojiText(emoji: String): TextView = TextView(context).apply {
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

    // ---- dragging the overlay window ----

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDrag(view: View, onTap: () -> Unit) {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        view.setOnTouchListener { _, event ->
            val lp = params ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = lp.x
                    startY = lp.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (hypot(dx, dy) > dp(8)) moved = true
                    if (moved) {
                        lp.x = startX + dx.toInt()
                        lp.y = startY + dy.toInt()
                        root?.let {
                            try {
                                windowManager.updateViewLayout(it, lp)
                            } catch (_: Exception) {
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) onTap()
                    true
                }
                else -> false
            }
        }
    }

    /** Circular joystick pad: drag the blue knob, release to stop moving. */
    private class JoystickView(
        context: Context,
        private val onVector: (x: Double, y: Double) -> Unit
    ) : View(context) {
        private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#263238")
            style = Paint.Style.FILL
        }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = JoystickOverlay.BLUE
            style = Paint.Style.STROKE
            strokeWidth = 3f * context.resources.displayMetrics.density
        }
        private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = JoystickOverlay.BLUE
            style = Paint.Style.FILL
        }
        private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#90CAF9")
            textAlign = Paint.Align.CENTER
            textSize = 16f * context.resources.displayMetrics.density
        }

        private var knobDx = 0f
        private var knobDy = 0f

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val radius = min(width, height) / 2f - ringPaint.strokeWidth
            canvas.drawCircle(cx, cy, radius, basePaint)
            canvas.drawCircle(cx, cy, radius, ringPaint)
            val arrowOffset = radius * 0.78f
            val baseline = arrowPaint.textSize / 3f
            canvas.drawText("▲", cx, cy - arrowOffset + baseline, arrowPaint)
            canvas.drawText("▼", cx, cy + arrowOffset + baseline, arrowPaint)
            canvas.drawText("◀", cx - arrowOffset, cy + baseline, arrowPaint)
            canvas.drawText("▶", cx + arrowOffset, cy + baseline, arrowPaint)
            canvas.drawCircle(cx + knobDx, cy + knobDy, radius * 0.34f, knobPaint)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val cx = width / 2f
            val cy = height / 2f
            val maxOffset = min(width, height) / 2f * 0.62f
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    var dx = event.x - cx
                    var dy = event.y - cy
                    val dist = hypot(dx, dy)
                    if (dist > maxOffset && dist > 0f) {
                        dx *= maxOffset / dist
                        dy *= maxOffset / dist
                    }
                    knobDx = dx
                    knobDy = dy
                    val deadZone = maxOffset * 0.12f
                    if (hypot(dx, dy) < deadZone) {
                        onVector(0.0, 0.0)
                    } else {
                        // Screen y grows downward; north is up.
                        onVector(
                            (dx / maxOffset).toDouble().coerceIn(-1.0, 1.0),
                            (-dy / maxOffset).toDouble().coerceIn(-1.0, 1.0)
                        )
                    }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    knobDx = 0f
                    knobDy = 0f
                    onVector(0.0, 0.0)
                    invalidate()
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }
}