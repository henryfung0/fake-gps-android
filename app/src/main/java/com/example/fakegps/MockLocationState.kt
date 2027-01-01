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
    val longitude: Double
)

data class MockStatus(
    val isRunning: Boolean = false,
    val latitude: Double = DEFAULT_LAT,
    val longitude: Double = DEFAULT_LNG,
    val jitterEnabled: Boolean = false,
    val errorMessage: String? = null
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
    private const val KEY_SEEDED = "favorites_seeded"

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
            .getBoolean(KEY_JITTER, false)
    }

    fun saveJitterEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_JITTER, enabled)
            .apply()
    }

    fun loadFavorites(context: Context): MutableList<FavoritePlace> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_SEEDED, false)) {
            val defaults = mutableListOf(
                FavoritePlace("Tokyo Tower", 35.6586, 139.7454),
                FavoritePlace("Times Square", 40.7580, -73.9855),
                FavoritePlace("Big Ben", 51.5007, -0.1246)
            )
            saveFavorites(context, defaults)
            prefs.edit().putBoolean(KEY_SEEDED, true).apply()
            return defaults
        }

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
                    result.add(FavoritePlace(name, lat, lng))
                }
            }
        } catch (_: Exception) {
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
            array.put(obj)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_FAVORITES, array.toString())
            .apply()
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
