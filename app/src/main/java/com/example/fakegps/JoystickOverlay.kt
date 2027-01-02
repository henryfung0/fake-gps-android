package com.example.fakegps

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * GPS-Joystick-style floating control shown over other apps while mocking:
 * a blue round button that expands into a joystick pad (drag to walk in any
 * direction), one-line km/h speed input, quick favorites and Stop.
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

        fun canShow(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

        private fun previewOverlay(context: Context) = JoystickOverlay(context, object : Callbacks {
            override fun onJoystick(x: Double, y: Double, speedMps: Double) {}
            override fun onTeleport(favorite: FavoritePlace) {}
            override fun onStop() {}
            override fun onOpenApp() {}
        })

        /** Settings -> Joystick: floating icon preview only, at the
         *  exact chosen icon + size, same code as the real button. */
        fun buildFloatingIconPreview(context: Context): LinearLayout {
            val overlay = previewOverlay(context)
            val size = MockLocationState.loadJoystickIconSizeDp(context)
            val wrap = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            wrap.addView(overlay.buildCollapsedButton(), LinearLayout.LayoutParams(
                overlay.dp(size), overlay.dp(size)
            ).apply { gravity = Gravity.CENTER_HORIZONTAL })
            disableChildren(wrap)
            return wrap
        }

        /** Settings -> Joystick: expanded panel preview only. */
        fun buildPanelPreview(context: Context): LinearLayout {
            val overlay = previewOverlay(context)
            val wrap = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            wrap.addView(overlay.buildPanel(), LinearLayout.LayoutParams(
                overlay.dp(overlay.effectivePanelWidthDp()), LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.CENTER_HORIZONTAL })
            disableChildren(wrap)
            return wrap
        }

        private fun disableChildren(view: View) {
            view.isEnabled = false
            view.isClickable = false
            if (view is android.view.ViewGroup) {
                for (i in 0 until view.childCount) disableChildren(view.getChildAt(i))
            }
        }
    }

    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val loc: Context = Loc.wrap(context)

    private var root: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var coordText: TextView? = null
    private var speedKmh: Double = MockLocationState.loadJoystickSpeedKmh(context)
    private var expanded = false

    val isShowing: Boolean get() = root != null

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    /** Panel is at least wide enough for the independently-sized pad. */
    private fun effectivePanelWidthDp(): Int = maxOf(
        MockLocationState.loadJoystickPanelSizeDp(context),
        MockLocationState.loadJoystickPadSizeDp(context) + 28
    )

    private fun stylePanelButton(button: Button): Button = button.apply {
        textSize = MockLocationState.loadJoystickButtonTextSizeSp(context).toFloat()
        minHeight = dp(MockLocationState.loadJoystickButtonSizeDp(context))
        minimumHeight = dp(MockLocationState.loadJoystickButtonSizeDp(context))
        setPadding(dp(8), 0, dp(8), 0)
    }

    fun show() {
        if (root != null || !canShow(context)) return
        // Favorite rows need the postcard behind each place (image,
        // category, spot background); load once, shared store.
        if (PostcardsStore.cards == null) {
            PostcardsLoader.loadAsync { ok, _ ->
                if (ok && expanded) root?.post { if (expanded) showPanel() }
            }
        }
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

    private fun buildCollapsedButton(): TextView = TextView(context).apply {
            text = MockLocationState.loadJoystickIcon(context)
            textSize = MockLocationState.loadJoystickIconSizeDp(context) * 0.45f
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

    private fun showCollapsed() {
        val frame = root ?: return
        expanded = false
        coordText = null
        frame.removeAllViews()
        val button = buildCollapsedButton()
        frame.addView(
            button,
            FrameLayout.LayoutParams(
                dp(MockLocationState.loadJoystickIconSizeDp(context)),
                dp(MockLocationState.loadJoystickIconSizeDp(context))
            )
        )
        attachDrag(button) { showPanel() }
    }

    // ---- expanded joystick panel ----

    private fun showPanel() {
        val frame = root ?: return
        expanded = true
        clampToScreen(dp(effectivePanelWidthDp()))
        frame.removeAllViews()
        // Real panel is exactly the chosen width, same as the Settings
        // preview (it was wrap-content, so a smaller panel size did not
        // always shrink the real panel).
        frame.addView(buildPanel(), FrameLayout.LayoutParams(
            dp(effectivePanelWidthDp()), FrameLayout.LayoutParams.WRAP_CONTENT))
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
            text = "${MockLocationState.loadJoystickIcon(context)} ${loc.getString(R.string.overlay_title)}"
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
        if (show("coordinate")) panel.addView(coords)

        val joystick = JoystickView(context) { x, y ->
            callbacks.onJoystick(x, y, speedKmh / 3.6)
        }
        if (show("pad")) panel.addView(
            joystick,
            LinearLayout.LayoutParams(
                dp(MockLocationState.loadJoystickPadSizeDp(context)),
                dp(MockLocationState.loadJoystickPadSizeDp(context))
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        )

        // Speed: one line — [ number ] km/h (input only, no +/- buttons)
        val speedRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(10))
        }
        val speedInput = EditText(context).apply {
            setText(formatSpeed(speedKmh))
            textSize = 15f
            setTextColor(TEXT_MAIN)
            gravity = Gravity.CENTER
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_NUMBER or
                InputType.TYPE_NUMBER_FLAG_DECIMAL
            imeOptions = EditorInfo.IME_ACTION_DONE
            setSelectAllOnFocus(true)
            background = rounded(Color.parseColor("#37474F"))
            setPadding(dp(8), dp(6), dp(8), dp(6))
            layoutParams = LinearLayout.LayoutParams(dp(76), LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        fun applySpeedInput() {
            val parsed = speedInput.text.toString().trim().toDoubleOrNull()
            if (parsed != null && parsed > 0) {
                speedKmh = parsed.coerceIn(0.1, 200.0)
                MockLocationState.saveJoystickSpeedKmh(context, speedKmh)
            }
            speedInput.setText(formatSpeed(speedKmh))
        }
        speedInput.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) setOverlayFocusable(true) else {
                applySpeedInput()
                setOverlayFocusable(false)
            }
        }
        speedInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                applySpeedInput()
                speedInput.clearFocus()
                true
            } else false
        }
        speedRow.addView(speedInput)
        speedRow.addView(TextView(context).apply {
            text = "km/h"
            textSize = 13f
            setTextColor(TEXT_DIM)
            setPadding(dp(6), 0, dp(6), 0)
        })
        if (show("speed")) panel.addView(speedRow)

        // Favorites / Collected / Next favorite / Stop, each
        // show/hide-able in Settings -> Joystick.
        val favorites = unifiedFavorites()
        val current = currentFavorite(favorites)
        val undo = loadCollectedUndo()

        if (show("favorites")) {
            val actionRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            if (show("favorites")) {
                actionRow.addView(stylePanelButton(Button(context).apply {
                    text = "★ ${loc.getString(R.string.overlay_favorites)}"
                    setTextColor(TEXT_MAIN)
                    background = rounded(BLUE)
                    layoutParams = LinearLayout.LayoutParams(
                        0, dp(MockLocationState.loadJoystickButtonSizeDp(context)), 1f
                    )
                    setOnClickListener { showFavorites() }
                }))
            }
            panel.addView(actionRow)
        }

        // Collected: at a favorite coordinate, one tap marks the
        // postcard Collected and takes it out of Favorites; tapping
        // again reverts both. The undo snapshot is kept in prefs so
        // it still works after the panel/app restarts.
        val atUndoSpot = undo != null && sameCoordinate(
            status.latitude, status.longitude, undo.latitude, undo.longitude
        )
        if (show("collected") && (current != null || atUndoSpot)) {
            panel.addView(stylePanelButton(Button(context).apply {
                text = if (atUndoSpot && current == null) {
                    "☑ ${loc.getString(R.string.label_collected)} ↩"
                } else {
                    val card = current?.let { findCard(it) }
                    val done = card != null && card.id in loadCollectedIds()
                    (if (done) "☑ " else "☐ ") + loc.getString(R.string.label_collected)
                }
                setTextColor(TEXT_MAIN)
                background = rounded(Color.parseColor("#2E7D32"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(MockLocationState.loadJoystickButtonSizeDp(context))
                ).apply { topMargin = dp(8) }
                setOnClickListener {
                    if (atUndoSpot && current == null) revertCollected(undo!!)
                    else if (current != null) markCollected(current)
                    showPanel()
                }
            }))
        }

        // Next favorite: from the favorite you are on, jump straight
        // to the next one (wraps around; panel stays open so
        // Next -> Collected -> Next flows without reopening).
        if (show("next_favorite") && favorites.isNotEmpty()) {
            panel.addView(stylePanelButton(Button(context).apply {
                text = "⏭ ${loc.getString(R.string.overlay_next_favorite)}"
                setTextColor(TEXT_MAIN)
                background = rounded(Color.parseColor("#6A1B9A"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(MockLocationState.loadJoystickButtonSizeDp(context))
                ).apply { topMargin = dp(8) }
                setOnClickListener {
                    val list = unifiedFavorites()
                    if (list.isNotEmpty()) {
                        val idx = list.indexOfFirst { fav ->
                            sameCoordinate(
                                MockLocationState.status.latitude,
                                MockLocationState.status.longitude,
                                fav.latitude, fav.longitude
                            )
                        }
                        callbacks.onTeleport(list[(idx + 1) % list.size])
                        showPanel()
                    }
                }
            }))
        }

        // Open app: same full-width rounded-button background as
        // Favorites/Collected/Next/Stop so all button edges align.
        val openApp = stylePanelButton(Button(context).apply {
            text = loc.getString(R.string.overlay_open_app)
            setTextColor(TEXT_MAIN)
            background = rounded(Color.parseColor("#37474F"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(MockLocationState.loadJoystickButtonSizeDp(context))
            ).apply { topMargin = dp(8) }
            setOnClickListener { callbacks.onOpenApp() }
        })
        if (show("open_app")) panel.addView(openApp)

        // Red Stop always at the very bottom of the panel.
        if (show("stop")) {
            panel.addView(stylePanelButton(Button(context).apply {
                text = "⏹ ${loc.getString(R.string.overlay_stop)}"
                setTextColor(TEXT_MAIN)
                background = rounded(Color.parseColor("#C62828"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(MockLocationState.loadJoystickButtonSizeDp(context))
                ).apply { topMargin = dp(12) }
                setOnClickListener { callbacks.onStop() }
            }))
        }
        return panel
    }

    private fun formatSpeed(kmh: Double): String =
        if (kmh == kmh.toLong().toDouble()) kmh.toLong().toString()
        else String.format(java.util.Locale.US, "%.1f", kmh)

    /** Overlay is normally NOT_FOCUSABLE; the speed input needs the
     *  keyboard, so focus is only enabled while editing it. */
    private fun setOverlayFocusable(focusable: Boolean) {
        val frame = root ?: return
        val lp = params ?: return
        lp.flags = if (focusable) {
            lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            lp.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        try {
            windowManager.updateViewLayout(frame, lp)
        } catch (_: Exception) {
        }
        if (!focusable) {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE)
                as? InputMethodManager
            imm?.hideSoftInputFromWindow(frame.windowToken, 0)
        }
    }

    private fun rounded(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(12).toFloat()
        setColor(color)
    }

    private fun smallButton(label: String, onClick: () -> Unit): Button =
        Button(context).apply {
            text = label
            textSize = MockLocationState.loadJoystickButtonTextSizeSp(context).toFloat()
            minWidth = 0
            minimumWidth = 0
            setTextColor(TEXT_MAIN)
            background = rounded(Color.parseColor("#37474F"))
            setPadding(dp(12), dp(2), dp(12), dp(2))
            setOnClickListener { onClick() }
        }

    private fun show(key: String): Boolean =
        MockLocationState.loadJoystickShow(context, key)

    /** Coordinate comparison with ~1 meter tolerance (same as MockLocationState). */
    private fun sameCoordinate(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Boolean {
        return abs(lat1 - lat2) < 1e-5 && abs(lng1 - lng2) < 1e-5
    }

    // ---- favorites: same list/UI as Map Favorites ----

    private fun syncPrefs() =
        context.getSharedPreferences("henrypc_sync", Context.MODE_PRIVATE)

    private fun loadFavTs(): MutableMap<String, Long> {
        val map = mutableMapOf<String, Long>()
        try {
            val obj = JSONObject(syncPrefs().getString("favTs", "{}") ?: "{}")
            for (key in obj.keys()) map[key] = obj.optLong(key)
        } catch (_: Exception) {
        }
        return map
    }

    private fun loadCollectedIds(): MutableSet<String> {
        val set = mutableSetOf<String>()
        try {
            val arr = JSONArray(syncPrefs().getString("collected", "[]") ?: "[]")
            for (i in 0 until arr.length()) set.add(arr.optString(i))
        } catch (_: Exception) {
        }
        return set
    }

    /** Postcard behind a favorite: by cardId first, else exact coordinate. */
    private fun findCard(fav: FavoritePlace): Postcard? {
        val cards = PostcardsStore.cards ?: return null
        if (fav.cardId != null) cards.firstOrNull { it.id == fav.cardId }?.let { return it }
        return cards.firstOrNull { card ->
            card.latitude != null && card.longitude != null &&
                abs(fav.latitude - card.latitude) < 1e-9 &&
                abs(fav.longitude - card.longitude) < 1e-9
        }
    }

    /** Map favorites + starred coordinate postcards not mirrored yet,
     *  so the joystick list matches Map Favorites / website stars. */
    private fun unifiedFavorites(): List<FavoritePlace> {
        val result = MockLocationState.loadFavorites(context).toMutableList()
        val cards = PostcardsStore.cards ?: return result
        val favTs = loadFavTs()
        for (card in cards) {
            if ((favTs[card.id] ?: 0L) <= 0L) continue
            val lat = card.latitude; val lng = card.longitude
            if (lat == null || lng == null) continue
            val known = result.any {
                it.cardId == card.id ||
                    (abs(it.latitude - lat) < 1e-9 && abs(it.longitude - lng) < 1e-9)
            }
            if (!known) {
                result.add(FavoritePlace(
                    card.name.ifEmpty {
                        PostcardsActivity.topicLabelFor(card.topic, Loc.currentLang(context))
                    }, lat, lng, card.id
                ))
            }
        }
        return result
    }

    private fun currentFavorite(favorites: List<FavoritePlace>): FavoritePlace? {
        val status = MockLocationState.status
        return favorites.firstOrNull {
            sameCoordinate(status.latitude, status.longitude, it.latitude, it.longitude)
        }
    }

    // ---- Collected toggle (mark + leave Favorites, tap again reverts) ----

    private data class CollectedUndo(
        val name: String, val latitude: Double, val longitude: Double,
        val cardId: String?, val wasCollected: Boolean
    )

    private fun loadCollectedUndo(): CollectedUndo? {
        val raw = syncPrefs().getString("joystick_collected_undo", null) ?: return null
        return try {
            val obj = JSONObject(raw)
            CollectedUndo(
                obj.optString("name"), obj.optDouble("lat"), obj.optDouble("lng"),
                obj.optString("cardId").ifEmpty { null },
                obj.optBoolean("wasCollected")
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun saveCollectedUndo(undo: CollectedUndo?) {
        val edit = syncPrefs().edit()
        if (undo == null) {
            edit.remove("joystick_collected_undo")
        } else {
            edit.putString("joystick_collected_undo", JSONObject().apply {
                put("name", undo.name); put("lat", undo.latitude)
                put("lng", undo.longitude); put("cardId", undo.cardId ?: "")
                put("wasCollected", undo.wasCollected)
            }.toString())
        }
        edit.apply()
    }

    private fun markCollected(fav: FavoritePlace) {
        val card = findCard(fav)
        val cardId = fav.cardId ?: card?.id
        val collected = loadCollectedIds()
        val wasCollected = cardId != null && cardId in collected
        if (cardId != null) collected.add(cardId)
        val favTs = loadFavTs()
        if (cardId != null) favTs[cardId] = -System.currentTimeMillis()
        syncPrefs().edit()
            .putString("collected", JSONArray(collected.toList()).toString())
            .putString("favTs", JSONObject().apply {
                for ((k, v) in favTs) put(k, v)
            }.toString())
            .apply()
        val favs = MockLocationState.loadFavorites(context)
        favs.removeAll {
            (cardId != null && it.cardId == cardId) ||
                sameCoordinate(it.latitude, it.longitude, fav.latitude, fav.longitude)
        }
        MockLocationState.saveFavorites(context, favs)
        saveCollectedUndo(CollectedUndo(fav.name, fav.latitude, fav.longitude, cardId, wasCollected))
        pushSyncState(collected, favTs)
        Toast.makeText(context, R.string.action_collected_done, Toast.LENGTH_SHORT).show()
    }

    private fun revertCollected(undo: CollectedUndo) {
        val collected = loadCollectedIds()
        if (undo.cardId != null && !undo.wasCollected) collected.remove(undo.cardId)
        val favTs = loadFavTs()
        if (undo.cardId != null) favTs[undo.cardId] = System.currentTimeMillis()
        syncPrefs().edit()
            .putString("collected", JSONArray(collected.toList()).toString())
            .putString("favTs", JSONObject().apply {
                for ((k, v) in favTs) put(k, v)
            }.toString())
            .apply()
        val favs = MockLocationState.loadFavorites(context)
        if (favs.none {
                sameCoordinate(it.latitude, it.longitude, undo.latitude, undo.longitude)
            }
        ) {
            favs.add(FavoritePlace(undo.name, undo.latitude, undo.longitude, undo.cardId))
            MockLocationState.saveFavorites(context, favs)
        }
        saveCollectedUndo(null)
        pushSyncState(collected, favTs)
        Toast.makeText(context, R.string.toast_added_favorite, Toast.LENGTH_SHORT).show()
    }

    /** Partial PUT: server keeps fields we do not send. */
    private fun pushSyncState(collected: Set<String>, favTs: Map<String, Long>) {
        val token = syncPrefs().getString("token", null) ?: return
        Thread {
            try {
                val body = JSONObject().apply {
                    put("collected", JSONArray(collected.toList()))
                    put("favTs", JSONObject().apply {
                        for ((k, v) in favTs) put(k, v)
                    })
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
                AppLog.warn("Joystick collected push failed", e, tag = "JoystickOverlay")
            }
        }.start()
    }

    // ---- quick favorites: same FavoriteRowUi as Map Favorites /
    // Settings Favorite preview (postcard image, category chip,
    // spot icon / spot background per Favorite settings) ----

    private fun showFavorites() {
        val frame = root ?: return
        clampToScreen(dp(300))
        frame.removeAllViews()
        coordText = null
        if (PostcardsStore.cards == null) {
            PostcardsLoader.loadAsync { ok, _ ->
                if (ok && root != null && !expanded) Unit
                else if (ok && root != null) root?.post { showFavorites() }
            }
        }

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBackground()
            setPadding(dp(14), dp(10), dp(14), dp(14))
            elevation = dp(8).toFloat()
            layoutParams = FrameLayout.LayoutParams(dp(300), FrameLayout.LayoutParams.WRAP_CONTENT)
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

        val favorites = unifiedFavorites()
        if (favorites.isEmpty()) {
            panel.addView(TextView(context).apply {
                text = loc.getString(R.string.overlay_no_favorites)
                setTextColor(TEXT_DIM)
                setPadding(0, dp(12), 0, dp(4))
            })
        } else {
            val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            for (fav in favorites) {
                list.addView(FavoriteRowUi.buildPlaceRow(
                    context, fav, findCard(fav),
                    MockLocationState.loadFavShowPostcardImage(context),
                    MockLocationState.loadFavShowCategoryIcon(context),
                    MockLocationState.loadFavSpotIconMode(context),
                    onClick = {
                        callbacks.onTeleport(fav)
                        showCollapsed()
                    },
                    showButtons = false
                ))
            }
            panel.addView(ScrollView(context).apply {
                addView(list)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(340)
                )
            })
        }
        frame.addView(panel)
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
