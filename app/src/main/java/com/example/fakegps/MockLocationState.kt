package com.example.fakegps

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet

data class GeoPoint(
    val latitude: Double,
    val longitude: Double
)

data class FavoritePlace(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    // Postcard id (coordinate id or "unknown:<hash>") when this favorite
    // came from a starred postcard; null for manual Map favorites.
    val cardId: String? = null
)

data class SavedRoute(
    val name: String,
    val profile: String,
    val waypoints: List<GeoPoint>,
    val points: List<GeoPoint>,
    val speedKmh: Int,
    val createdAt: Long = 0L,
    val motion: String = MockLocationState.ROUTE_MOTION_ONE_WAY,
    val repeats: Int = 1
)

data class RecentCoordinate(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val timestamp: Long = 0L
)

data class MockStatus(
    val isRunning: Boolean = false,
    val latitude: Double = DEFAULT_LAT,
    val longitude: Double = DEFAULT_LNG,
    val jitterEnabled: Boolean = false,
    val errorResId: Int? = null
) {
    companion object {
        const val DEFAULT_LAT = 35.6586
        const val DEFAULT_LNG = 139.7454
    }
}

object MockLocationState {
    private const val PREFS_NAME = "fake_gps_prefs"
    private const val KEY_LAT = "last_lat"
    private const val KEY_LNG = "last_lng"
    private const val KEY_JITTER = "jitter_enabled"
    private const val KEY_FAVORITES = "favorites_json"
    private const val KEY_MAP_STYLE = "map_style"
    // Map overlay buttons the user can show/hide in Settings -> Map.
    val MAP_BUTTON_KEYS = listOf(
        "compass", "zoom_in", "zoom_out", "current_location",
        "favorite", "history", "postcards"
    )
    const val DEFAULT_MAP_STYLE = "dark"
    private const val KEY_POPUP_SIZE = "popup_size"
    const val DEFAULT_POPUP_SIZE = "medium"
    // Maximum lines the place name may take in the Map popup before it
    // scrolls inside its own box (Settings -> Map Popup). Default 2.
    const val DEFAULT_POPUP_NAME_MAX_LINES = 2
    const val MIN_POPUP_NAME_MAX_LINES = 1
    const val MAX_POPUP_NAME_MAX_LINES = 10
    private val MAP_STYLE_KEYS = setOf("osm", "dark", "light", "topo", "satellite")
    private val POPUP_SIZES = setOf("small", "medium", "large")
    private const val KEY_LAUNCH_PAGE = "launch_page"
    const val LAUNCH_PAGE_MAP = "map"
    const val LAUNCH_PAGE_POSTCARDS = "postcards"
    const val DEFAULT_LAUNCH_PAGE = LAUNCH_PAGE_MAP
    private val LAUNCH_PAGES = setOf(LAUNCH_PAGE_MAP, LAUNCH_PAGE_POSTCARDS)
    private const val KEY_FAV_SHOW_POSTCARD_IMAGE = "fav_show_postcard_image"
    private const val KEY_FAV_SHOW_CATEGORY_ICON = "fav_show_category_icon"
    private const val KEY_FAV_SPOT_ICON_MODE = "fav_spot_icon_mode"

    private const val KEY_SAVED_ROUTES = "saved_routes_json"
    private const val KEY_RECENT_ROUTES = "recent_routes_json"
    private const val KEY_RECENT_COORDS = "recent_coords_json"
    private const val KEY_ROUTE_SPEED_KMH = "route_speed_kmh"
    private const val KEY_ROUTE_SPEED_CAR_KMH = "route_speed_car_kmh"
    private const val KEY_ROUTE_SPEED_FOOT_KMH = "route_speed_foot_kmh"
    private const val KEY_RANDOM_SPEED_CAR_ENABLED = "random_speed_car_enabled"
    private const val KEY_RANDOM_SPEED_FOOT_ENABLED = "random_speed_foot_enabled"
    private const val KEY_RANDOM_SPEED_CAR_MIN_KMH = "random_speed_car_min_kmh"
    private const val KEY_RANDOM_SPEED_CAR_MAX_KMH = "random_speed_car_max_kmh"
    private const val KEY_RANDOM_SPEED_FOOT_MIN_KMH = "random_speed_foot_min_kmh"
    private const val KEY_RANDOM_SPEED_FOOT_MAX_KMH = "random_speed_foot_max_kmh"

    private const val MAX_RECENT_ROUTES = 20
    private const val MAX_RECENT_COORDS = 50
    private const val DEFAULT_ROUTE_SPEED_KMH = 30
    const val DEFAULT_ROUTE_SPEED_CAR_KMH = 30
    const val DEFAULT_ROUTE_SPEED_FOOT_KMH = 5
    const val DEFAULT_RANDOM_CAR_MIN_KMH = 20
    const val DEFAULT_RANDOM_CAR_MAX_KMH = 60
    const val DEFAULT_RANDOM_FOOT_MIN_KMH = 3
    const val DEFAULT_RANDOM_FOOT_MAX_KMH = 6
    const val ROUTE_PROFILE_FOOT = "foot"
    const val ROUTE_PROFILE_CAR = "car"
    const val ROUTE_MOTION_ONE_WAY = "oneway"
    const val ROUTE_MOTION_ROUND_TRIP = "roundtrip"
    const val ROUTE_MOTION_LOOP = "loop"
    private val ROUTE_MOTIONS = setOf(ROUTE_MOTION_ONE_WAY, ROUTE_MOTION_ROUND_TRIP, ROUTE_MOTION_LOOP)

    // Handoff from HistoryActivity to MainActivity for loading a route.
    @Volatile
    var pendingRoute: SavedRoute? = null

    private val listeners = CopyOnWriteArraySet<(MockStatus) -> Unit>()

    @Volatile
    var status: MockStatus = MockStatus()
        private set

    fun addListener(listener: (MockStatus) -> Unit) {
        listeners.add(listener)
        listener(status)
    }

    fun removeListener(listener: (MockStatus) -> Unit) {
        listeners.remove(listener)
    }

    fun update(transform: (MockStatus) -> MockStatus) {
        val next = transform(status)
        status = next
        for (listener in listeners) {
            listener(next)
        }
    }

    fun loadLastLocation(context: Context): GeoPoint {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lat = prefs.getString(KEY_LAT, null)?.toDoubleOrNull() ?: MockStatus.DEFAULT_LAT
        val lng = prefs.getString(KEY_LNG, null)?.toDoubleOrNull() ?: MockStatus.DEFAULT_LNG
        return if (isValidCoordinate(lat, lng)) {
            GeoPoint(lat, lng)
        } else {
            GeoPoint(MockStatus.DEFAULT_LAT, MockStatus.DEFAULT_LNG)
        }
    }

    fun saveLastLocation(context: Context, lat: Double, lng: Double) {
        if (!isValidCoordinate(lat, lng)) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAT, lat.toString())
            .putString(KEY_LNG, lng.toString())
            .apply()
    }

    fun loadJitterEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_JITTER, true)
    }

    fun saveJitterEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_JITTER, enabled)
            .apply()
    }

    fun loadMapStyle(context: Context): String {
        val style = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_MAP_STYLE, DEFAULT_MAP_STYLE) ?: DEFAULT_MAP_STYLE
        return if (style in MAP_STYLE_KEYS) style else DEFAULT_MAP_STYLE
    }

    fun saveMapStyle(context: Context, style: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MAP_STYLE, style)
            .apply()
    }

    fun loadMapButtonVisible(context: Context, key: String): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean("map_button_$key", true)
    }

    fun saveMapButtonVisible(context: Context, key: String, visible: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean("map_button_$key", visible).apply()
    }

    fun loadPopupSize(context: Context): String {
        val size = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_POPUP_SIZE, DEFAULT_POPUP_SIZE) ?: DEFAULT_POPUP_SIZE
        return if (size in POPUP_SIZES) size else DEFAULT_POPUP_SIZE
    }

    fun savePopupSize(context: Context, size: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_POPUP_SIZE, size)
            .apply()
    }

    // Colour of the point on the Map (coloured dot, white ring).
    val MAP_POINT_COLORS = listOf("blue", "green", "red", "purple", "orange", "black")
    fun loadMapPointColor(context: Context): String {
        val c = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("map_point_color", "blue") ?: "blue"
        return if (c in MAP_POINT_COLORS) c else "blue"
    }
    fun saveMapPointColor(context: Context, color: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString("map_point_color", color).apply()
    }
    // Icon for the point on the Map (Settings -> Map Popup). "dot" is the
    // coloured dot with a white ring (uses the point colour above); the
    // others are emoji markers.
    val MAP_POINT_ICONS = listOf(
        "dot" to "●", "pin" to "📍", "target" to "🎯", "star" to "⭐",
        "flag" to "🚩", "paw" to "🐾", "mushroom" to "🍄", "heart" to "❤️"
    )
    fun loadMapPointIcon(context: Context): String {
        val icon = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("map_point_icon", "dot") ?: "dot"
        return if (MAP_POINT_ICONS.any { it.first == icon }) icon else "dot"
    }
    fun saveMapPointIcon(context: Context, icon: String) {
        if (MAP_POINT_ICONS.any { it.first == icon }) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString("map_point_icon", icon).apply()
        }
    }
    fun mapPointIconEmoji(icon: String): String =
        MAP_POINT_ICONS.firstOrNull { it.first == icon }?.second ?: "●"
    // Route numbered waypoint icons + route line (Settings -> Route).
    val ROUTE_COLORS = MAP_POINT_COLORS
    fun routeColorHex(color: String): String = when (color) {
        "green" -> "#10b981"; "red" -> "#dc2626"; "purple" -> "#9333ea"
        "orange" -> "#ea580c"; "black" -> "#0f172a"; else -> "#3b82f6"
    }
    fun loadRouteIconSizeDp(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt("route_icon_size_dp", 26).coerceIn(18, 44)
    fun saveRouteIconSizeDp(context: Context, sizeDp: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt("route_icon_size_dp", sizeDp.coerceIn(18, 44)).apply()
    }
    fun loadRouteIconColor(context: Context): String {
        val c = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("route_icon_color", "blue") ?: "blue"
        return if (c in ROUTE_COLORS) c else "blue"
    }
    fun saveRouteIconColor(context: Context, color: String) {
        if (color in ROUTE_COLORS) context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString("route_icon_color", color).apply()
    }
    fun loadRouteLineColor(context: Context): String {
        val c = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("route_line_color", "blue") ?: "blue"
        return if (c in ROUTE_COLORS) c else "blue"
    }
    fun saveRouteLineColor(context: Context, color: String) {
        if (color in ROUTE_COLORS) context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString("route_line_color", color).apply()
    }
    fun loadPopupNameMaxLines(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt("popup_name_max_lines", DEFAULT_POPUP_NAME_MAX_LINES)
            .coerceIn(MIN_POPUP_NAME_MAX_LINES, MAX_POPUP_NAME_MAX_LINES)
    fun savePopupNameMaxLines(context: Context, lines: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt("popup_name_max_lines",
                lines.coerceIn(MIN_POPUP_NAME_MAX_LINES, MAX_POPUP_NAME_MAX_LINES)).apply()
    }
    // name / coordinate / copy / favorite / postcard / distance visibility in Map popup.
    fun loadPopupShow(context: Context, key: String): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean("popup_show_$key", true)
    fun savePopupShow(context: Context, key: String, show: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean("popup_show_$key", show).apply()
    }

    // Postcard card elements shown in the Postcards grid.
    fun loadPostcardShow(context: Context, key: String): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean("postcard_show_$key", true)
    fun savePostcardShow(context: Context, key: String, show: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean("postcard_show_$key", show).apply()
    }
    /** Badge position for category/source/favorite: hide, left or right.
     *  Defaults: category/source left, favorite right. Migrates the old
     *  show/hide toggle (off -> hide). */
    fun loadPostcardBadgePosition(context: Context, key: String): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val pos = prefs.getString("postcard_badge_pos_$key", null)
        if (pos in listOf("hide", "left", "right")) return pos!!
        if (!prefs.getBoolean("postcard_show_$key", true)) return "hide"
        return if (key == "favorite") "right" else "left"
    }
    fun savePostcardBadgePosition(context: Context, key: String, pos: String) {
        if (pos !in listOf("hide", "left", "right")) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString("postcard_badge_pos_$key", pos)
            .putBoolean("postcard_show_$key", pos != "hide")
            .apply()
    }
    // Categories / sources / spots always hidden in the Postcards grid,
    // whatever the Category / Source / Spot filter in the Postcards menu
    // says (Settings -> Postcard). They also disappear from that filter.
    private fun loadAlwaysHide(context: Context, key: String): Set<String> =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet(key, emptySet()) ?: emptySet()
    private fun saveAlwaysHide(context: Context, key: String, values: Set<String>) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putStringSet(key, values).apply()
    }
    fun loadAlwaysHideCategories(context: Context): Set<String> =
        loadAlwaysHide(context, "postcard_always_hide_categories")
    fun saveAlwaysHideCategories(context: Context, cats: Set<String>) =
        saveAlwaysHide(context, "postcard_always_hide_categories", cats)
    fun loadAlwaysHideSources(context: Context): Set<String> =
        loadAlwaysHide(context, "postcard_always_hide_sources")
    fun saveAlwaysHideSources(context: Context, sources: Set<String>) =
        saveAlwaysHide(context, "postcard_always_hide_sources", sources)
    fun loadAlwaysHideSpots(context: Context): Set<String> =
        loadAlwaysHide(context, "postcard_always_hide_spots")
    fun saveAlwaysHideSpots(context: Context, spots: Set<String>) =
        saveAlwaysHide(context, "postcard_always_hide_spots", spots)
    // Always-hide sections in Settings -> Postcard collapse/expand;
    // collapsed by default so the long lists don't fill the page.
    fun loadAlwaysHideSectionExpanded(context: Context, key: String): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean("always_hide_section_expanded_$key", false)
    fun saveAlwaysHideSectionExpanded(context: Context, key: String, expanded: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean("always_hide_section_expanded_$key", expanded).apply()
    }
    // Postcards timezone filter (Settings -> Postcard): "simple" shows
    // 4 date buttons (yesterday / today / tomorrow / tomorrow 03:00+,
    // labelled with the actual MM-DD date) in the Postcards filter;
    // "advanced" shows every UTC offset. Simple is the default.
    // Mushrooms refresh at 3:00am local time, so "tomorrow 03:00+"
    // finds places already into tomorrow past the refresh.
    fun loadTimezoneFilterMode(context: Context): String {
        val mode = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("postcard_tz_filter_mode", "simple")
        return if (mode == "advanced") "advanced" else "simple"
    }
    fun saveTimezoneFilterMode(context: Context, mode: String) {
        if (mode !in listOf("simple", "advanced")) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString("postcard_tz_filter_mode", mode).apply()
    }
    // Unticked simple date buttons ("yesterday" / "today" / "tomorrow" /
    // "tomorrow_after3"); a card passes if any of its buckets is ticked,
    // so unticking "tomorrow" but keeping "tomorrow_after3" shows only
    // tomorrow places already past 3:00am.
    fun loadTimezoneSimpleExcluded(context: Context): Set<String> =
        loadAlwaysHide(context, "postcard_tz_simple_excluded")
    fun saveTimezoneSimpleExcluded(context: Context, values: Set<String>) =
        saveAlwaysHide(context, "postcard_tz_simple_excluded", values)

    fun loadLaunchPage(context: Context): String {
        val page = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAUNCH_PAGE, DEFAULT_LAUNCH_PAGE) ?: DEFAULT_LAUNCH_PAGE
        return if (page in LAUNCH_PAGES) page else DEFAULT_LAUNCH_PAGE
    }

    fun saveLaunchPage(context: Context, page: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAUNCH_PAGE, page)
            .apply()
    }

    // ---- Health Connect steps (Settings -> Steps) ----
    const val DEFAULT_STEPS_COUNT = 1000
    const val DEFAULT_STEPS_MINUTES = 10

    fun loadStepsCount(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt("steps_count", DEFAULT_STEPS_COUNT)
            .coerceIn(1, HealthSteps.MAX_STEPS)

    fun saveStepsCount(context: Context, count: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt("steps_count", count.coerceIn(1, HealthSteps.MAX_STEPS))
            .apply()
    }

    fun loadStepsMinutes(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt("steps_minutes", DEFAULT_STEPS_MINUTES)
            .coerceIn(1, HealthSteps.MAX_MINUTES)

    fun saveStepsMinutes(context: Context, minutes: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt("steps_minutes", minutes.coerceIn(1, HealthSteps.MAX_MINUTES))
            .apply()
    }

    /** Record ids of the last steps add, so it can be undone. */
    fun saveLastStepsAdd(context: Context, recordIds: List<String>, count: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("steps_last_ids", JSONArray(recordIds).toString())
            .putInt("steps_last_count", count)
            .putLong("steps_last_at", System.currentTimeMillis())
            .apply()
    }

    fun loadLastStepsIds(context: Context): List<String> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("steps_last_ids", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotEmpty() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun loadLastStepsCount(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt("steps_last_count", 0)

    fun clearLastStepsAdd(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove("steps_last_ids")
            .remove("steps_last_count")
            .remove("steps_last_at")
            .apply()
    }

    // ---- Floating joystick (Settings -> Joystick) ----
    val JOYSTICK_ICONS = listOf("🕹", "📍", "⭐", "🧭", "🎯", "✈️", "🐾", "🍄")
    // Panel elements the user can show/hide in Settings -> Joystick.
    val JOYSTICK_SHOW_KEYS = listOf(
        "coordinate", "pad", "speed", "favorites",
        "collected", "next_favorite", "stop", "open_app"
    )

    fun loadJoystickSpeedKmh(context: Context): Double =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getFloat("joystick_speed_kmh", 6f).toDouble().coerceIn(0.1, 200.0)

    fun saveJoystickSpeedKmh(context: Context, kmh: Double) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putFloat("joystick_speed_kmh", kmh.coerceIn(0.1, 200.0).toFloat()).apply()
    }

    fun loadJoystickEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean("joystick_enabled", false)

    fun saveJoystickEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean("joystick_enabled", enabled).apply()
    }

    fun loadJoystickIcon(context: Context): String {
        val icon = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("joystick_icon", JOYSTICK_ICONS.first()) ?: JOYSTICK_ICONS.first()
        return if (icon in JOYSTICK_ICONS) icon else JOYSTICK_ICONS.first()
    }

    fun saveJoystickIcon(context: Context, icon: String) {
        if (icon !in JOYSTICK_ICONS) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString("joystick_icon", icon).apply()
    }

    /** Floating icon diameter in dp (Settings -> Joystick +/-). */
    fun loadJoystickIconSizeDp(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt("joystick_icon_size_dp", 58).coerceIn(40, 96)

    fun saveJoystickIconSizeDp(context: Context, sizeDp: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt("joystick_icon_size_dp", sizeDp.coerceIn(40, 96)).apply()
    }

    /** Joystick panel width in dp (Settings -> Joystick +/-).
     *  Minimum lowered 200 -> 120 so the panel can go much smaller;
     *  shrink the pad too, the panel still grows to fit the pad. */
    fun loadJoystickPanelSizeDp(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt("joystick_panel_size_dp", 250).coerceIn(120, 340)

    fun saveJoystickPanelSizeDp(context: Context, sizeDp: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt("joystick_panel_size_dp", sizeDp.coerceIn(120, 340)).apply()
    }

    /** Joystick pad diameter in dp, independent of panel width. */
    fun loadJoystickPadSizeDp(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt("joystick_pad_size_dp", 190).coerceIn(70, 300)

    fun saveJoystickPadSizeDp(context: Context, sizeDp: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt("joystick_pad_size_dp", sizeDp.coerceIn(70, 300)).apply()
    }

    /** Height of buttons on the joystick panel, in dp. */
    fun loadJoystickButtonSizeDp(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt("joystick_button_size_dp", 48).coerceIn(36, 72)

    fun saveJoystickButtonSizeDp(context: Context, sizeDp: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt("joystick_button_size_dp", sizeDp.coerceIn(36, 72)).apply()
    }

    /** Wording size of buttons on the joystick panel, in sp. */
    fun loadJoystickButtonTextSizeSp(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt("joystick_button_text_size_sp", 14).coerceIn(10, 24)

    fun saveJoystickButtonTextSizeSp(context: Context, sizeSp: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt("joystick_button_text_size_sp", sizeSp.coerceIn(10, 24)).apply()
    }

    fun loadJoystickShow(context: Context, key: String): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean("joystick_show_$key", true)

    fun saveJoystickShow(context: Context, key: String, show: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean("joystick_show_$key", show).apply()
    }

    fun loadFavShowPostcardImage(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_FAV_SHOW_POSTCARD_IMAGE, true)
    }

    fun saveFavShowPostcardImage(context: Context, show: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_FAV_SHOW_POSTCARD_IMAGE, show)
            .apply()
    }

    fun loadFavShowCategoryIcon(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_FAV_SHOW_CATEGORY_ICON, true)
    }

    fun saveFavShowCategoryIcon(context: Context, show: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_FAV_SHOW_CATEGORY_ICON, show)
            .apply()
    }

    /** 0 = none, 1 = left, 2 = background (Settings Favorite sub-tab). */
    fun loadFavSpotIconMode(context: Context): Int {
        val mode = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_FAV_SPOT_ICON_MODE, 1)
        return if (mode in 0..2) mode else 1
    }

    fun saveFavSpotIconMode(context: Context, mode: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_FAV_SPOT_ICON_MODE, mode.coerceIn(0, 2))
            .apply()
    }

    fun loadFavorites(context: Context): MutableList<FavoritePlace> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_FAVORITES, null) ?: return mutableListOf()
        val result = mutableListOf<FavoritePlace>()
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                val lat = obj.optDouble("lat", Double.NaN)
                val lng = obj.optDouble("lng", Double.NaN)
                if (name.isNotEmpty() && isValidCoordinate(lat, lng)) {
                    result.add(FavoritePlace(name, lat, lng, obj.optString("cardId").ifEmpty { null }))
                }
            }
        } catch (e: Exception) {
            AppLog.warn("Failed to parse saved favorites", e, tag = "MockLocationState")
            return mutableListOf()
        }
        return result
    }

    fun saveFavorites(context: Context, favorites: List<FavoritePlace>) {
        val array = JSONArray()
        for (fav in favorites) {
            val obj = JSONObject()
                .put("name", fav.name)
                .put("lat", fav.latitude)
                .put("lng", fav.longitude)
            if (fav.cardId != null) obj.put("cardId", fav.cardId)
            array.put(obj)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_FAVORITES, array.toString())
            .apply()
    }

    fun loadSavedRoutes(context: Context): MutableList<SavedRoute> =
        loadRouteList(context, KEY_SAVED_ROUTES)

    fun saveSavedRoutes(context: Context, routes: List<SavedRoute>) {
        writeRouteList(context, KEY_SAVED_ROUTES, routes)
    }

    fun loadRecentRoutes(context: Context): MutableList<SavedRoute> =
        loadRouteList(context, KEY_RECENT_ROUTES)

    fun saveRecentRoutes(context: Context, routes: List<SavedRoute>) {
        writeRouteList(context, KEY_RECENT_ROUTES, routes.take(MAX_RECENT_ROUTES))
    }

    fun addRecentRoute(context: Context, route: SavedRoute) {
        val entry = route.copy(createdAt = System.currentTimeMillis())
        val list = loadRecentRoutes(context)
        list.removeAll {
            it.profile == entry.profile &&
                it.waypoints == entry.waypoints &&
                it.points == entry.points &&
                it.speedKmh == entry.speedKmh &&
                it.motion == entry.motion &&
                it.repeats == entry.repeats
        }
        list.add(0, entry)
        saveRecentRoutes(context, list)
    }

    fun loadRecentCoordinates(context: Context): MutableList<RecentCoordinate> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_RECENT_COORDS, null) ?: return mutableListOf()
        val result = mutableListOf<RecentCoordinate>()
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                val lat = obj.optDouble("lat", Double.NaN)
                val lng = obj.optDouble("lng", Double.NaN)
                val ts = obj.optLong("ts", 0L)
                if (isValidCoordinate(lat, lng)) {
                    result.add(RecentCoordinate(name, lat, lng, ts))
                }
            }
        } catch (e: Exception) {
            AppLog.warn("Failed to parse recent coordinates", e, tag = "MockLocationState")
            return mutableListOf()
        }
        return result
    }

    fun saveRecentCoordinates(context: Context, coordinates: List<RecentCoordinate>) {
        val array = JSONArray()
        for (coord in coordinates.take(MAX_RECENT_COORDS)) {
            val obj = JSONObject()
                .put("name", coord.name)
                .put("lat", coord.latitude)
                .put("lng", coord.longitude)
                .put("ts", coord.timestamp)
            array.put(obj)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RECENT_COORDS, array.toString())
            .apply()
    }

    fun recordRecentCoordinate(context: Context, name: String, lat: Double, lng: Double) {
        if (!isValidCoordinate(lat, lng)) return
        val list = loadRecentCoordinates(context)
        list.removeAll { sameCoordinate(it.latitude, it.longitude, lat, lng) }
        list.add(0, RecentCoordinate(name, lat, lng, System.currentTimeMillis()))
        saveRecentCoordinates(context, list)
    }

    fun loadRouteSpeedKmh(context: Context): Int {
        val value = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_ROUTE_SPEED_KMH, DEFAULT_ROUTE_SPEED_KMH)
        return if (value in 1..500) value else DEFAULT_ROUTE_SPEED_KMH
    }

    fun saveRouteSpeedKmh(context: Context, kmh: Int) {
        if (kmh !in 1..500) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_ROUTE_SPEED_KMH, kmh)
            .apply()
    }

    fun loadDefaultRouteSpeedKmh(context: Context, profile: String): Int {
        val isFoot = profile == ROUTE_PROFILE_FOOT
        val key = if (isFoot) KEY_ROUTE_SPEED_FOOT_KMH else KEY_ROUTE_SPEED_CAR_KMH
        val fallback = if (isFoot) DEFAULT_ROUTE_SPEED_FOOT_KMH else DEFAULT_ROUTE_SPEED_CAR_KMH
        val value = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(key, fallback)
        return if (value in 1..500) value else fallback
    }

    fun saveDefaultRouteSpeedKmh(context: Context, profile: String, kmh: Int) {
        if (kmh !in 1..500) return
        val key = if (profile == ROUTE_PROFILE_FOOT) KEY_ROUTE_SPEED_FOOT_KMH else KEY_ROUTE_SPEED_CAR_KMH
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(key, kmh)
            .apply()
    }

    fun loadRandomSpeedEnabled(context: Context, profile: String): Boolean {
        val isFoot = profile == ROUTE_PROFILE_FOOT
        val key = if (isFoot) KEY_RANDOM_SPEED_FOOT_ENABLED else KEY_RANDOM_SPEED_CAR_ENABLED
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(key, false)
    }

    fun saveRandomSpeedEnabled(context: Context, profile: String, enabled: Boolean) {
        val isFoot = profile == ROUTE_PROFILE_FOOT
        val key = if (isFoot) KEY_RANDOM_SPEED_FOOT_ENABLED else KEY_RANDOM_SPEED_CAR_ENABLED
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(key, enabled)
            .apply()
    }

    fun loadRandomSpeedMinKmh(context: Context, profile: String): Int {
        val isFoot = profile == ROUTE_PROFILE_FOOT
        val key = if (isFoot) KEY_RANDOM_SPEED_FOOT_MIN_KMH else KEY_RANDOM_SPEED_CAR_MIN_KMH
        val fallback = if (isFoot) DEFAULT_RANDOM_FOOT_MIN_KMH else DEFAULT_RANDOM_CAR_MIN_KMH
        val value = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(key, fallback)
        return if (value in 1..500) value else fallback
    }

    fun loadRandomSpeedMaxKmh(context: Context, profile: String): Int {
        val isFoot = profile == ROUTE_PROFILE_FOOT
        val key = if (isFoot) KEY_RANDOM_SPEED_FOOT_MAX_KMH else KEY_RANDOM_SPEED_CAR_MAX_KMH
        val fallback = if (isFoot) DEFAULT_RANDOM_FOOT_MAX_KMH else DEFAULT_RANDOM_CAR_MAX_KMH
        val min = loadRandomSpeedMinKmh(context, profile)
        val value = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(key, fallback)
        return if (value in 1..500 && value > min) value else maxOf(fallback, min + 1)
    }

    fun saveRandomSpeedMinKmh(context: Context, profile: String, kmh: Int) {
        if (kmh !in 1..500) return
        if (kmh >= loadRandomSpeedMaxKmh(context, profile)) return
        val key = if (profile == ROUTE_PROFILE_FOOT) {
            KEY_RANDOM_SPEED_FOOT_MIN_KMH
        } else {
            KEY_RANDOM_SPEED_CAR_MIN_KMH
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(key, kmh)
            .apply()
    }

    fun saveRandomSpeedMaxKmh(context: Context, profile: String, kmh: Int) {
        if (kmh !in 1..500) return
        if (kmh <= loadRandomSpeedMinKmh(context, profile)) return
        val key = if (profile == ROUTE_PROFILE_FOOT) {
            KEY_RANDOM_SPEED_FOOT_MAX_KMH
        } else {
            KEY_RANDOM_SPEED_CAR_MAX_KMH
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(key, kmh)
            .apply()
    }

    private fun sameCoordinate(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Boolean {
        return kotlin.math.abs(lat1 - lat2) < 1e-5 && kotlin.math.abs(lng1 - lng2) < 1e-5
    }

    private fun loadRouteList(context: Context, key: String): MutableList<SavedRoute> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(key, null) ?: return mutableListOf()
        val result = mutableListOf<SavedRoute>()
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                routeFromJson(obj)?.let { result.add(it) }
            }
        } catch (e: Exception) {
            AppLog.warn("Failed to parse saved routes", e, tag = "MockLocationState")
            return mutableListOf()
        }
        return result
    }

    private fun writeRouteList(context: Context, key: String, routes: List<SavedRoute>) {
        val array = JSONArray()
        for (route in routes) {
            array.put(routeToJson(route))
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(key, array.toString())
            .apply()
    }

    private fun routeToJson(route: SavedRoute): JSONObject = JSONObject()
        .put("name", route.name)
        .put("profile", route.profile)
        .put("speedKmh", route.speedKmh)
        .put("createdAt", route.createdAt)
        .put("motion", route.motion)
        .put("repeats", route.repeats)
        .put("waypoints", pointsToJson(route.waypoints))
        .put("points", pointsToJson(route.points))

    private fun routeFromJson(obj: JSONObject): SavedRoute? {
        val name = obj.optString("name").trim()
        val profile = obj.optString("profile", ROUTE_PROFILE_CAR).ifEmpty { ROUTE_PROFILE_CAR }
        val speedKmh = obj.optInt("speedKmh", DEFAULT_ROUTE_SPEED_KMH).coerceIn(1, 500)
        val createdAt = obj.optLong("createdAt", 0L)
        val motion = obj.optString("motion", ROUTE_MOTION_ONE_WAY).let {
            if (it in ROUTE_MOTIONS) it else ROUTE_MOTION_ONE_WAY
        }
        val repeats = obj.optInt("repeats", 1).coerceIn(1, 999)
        val waypoints = pointsFromJson(obj.optJSONArray("waypoints"))
        val points = pointsFromJson(obj.optJSONArray("points"))
        if (waypoints.size < 2) return null
        val geometry = if (points.size >= 2) points else waypoints
        return SavedRoute(name, profile, waypoints, geometry, speedKmh, createdAt, motion, repeats)
    }

    private fun pointsToJson(points: List<GeoPoint>): JSONArray {
        val array = JSONArray()
        for (point in points) {
            array.put(JSONArray().put(point.latitude).put(point.longitude))
        }
        return array
    }

    private fun pointsFromJson(array: JSONArray?): List<GeoPoint> {
        if (array == null) return emptyList()
        val result = mutableListOf<GeoPoint>()
        for (i in 0 until array.length()) {
            val pair = array.optJSONArray(i) ?: continue
            val lat = pair.optDouble(0, Double.NaN)
            val lng = pair.optDouble(1, Double.NaN)
            if (isValidCoordinate(lat, lng)) result.add(GeoPoint(lat, lng))
        }
        return result
    }

    fun isValidCoordinate(lat: Double, lng: Double): Boolean {
        return lat.isFinite() && lng.isFinite() && lat in -90.0..90.0 && lng in -180.0..180.0
    }

    fun parseCoordinate(text: String): Double? {
        return text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    fun formatCoord(value: Double): String {
        return String.format(Locale.US, "%.6f", value)
    }
}
