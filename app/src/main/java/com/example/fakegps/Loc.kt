package com.example.fakegps

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import org.json.JSONObject
import java.util.Locale

/**
 * App language chosen in Settings -> General: follow the device
 * language (default), or fixed EN / 中文 / 日本語.
 *
 * "Follow device" is a per-device choice, so it is stored in a local
 * pref outside the synced settings JSON (the website only knows
 * en/zh/ja and would otherwise overwrite it on sync). The synced
 * settings.lang keeps the effective language.
 */
object Loc {
    const val SYSTEM = "system"
    const val DEFAULT = SYSTEM
    private const val PREFS = "henrypc_sync"
    private const val KEY_FOLLOW_DEVICE = "lang_follow_device"

    /** What the user picked: "system", "en", "zh" or "ja". */
    fun selectedLang(context: Context): String {
        return try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (prefs.getBoolean(KEY_FOLLOW_DEVICE, false)) return SYSTEM
            val st = prefs.getString("settings", null)
            val stored = if (st == null) null
            else JSONObject(st).optString("lang", "").ifEmpty { null }
            when {
                stored in setOf("en", "zh", "ja") -> stored!!
                // Nothing chosen yet: follow the device language.
                !prefs.contains(KEY_FOLLOW_DEVICE) -> SYSTEM
                else -> "en"
            }
        } catch (_: Exception) {
            SYSTEM
        }
    }

    /** Device language mapped to a supported app language. */
    fun deviceLang(): String {
        val locale = try {
            Resources.getSystem().configuration.locales[0]
        } catch (_: Exception) {
            Locale.getDefault()
        }
        return when (locale.language) {
            "zh" -> "zh"
            "ja" -> "ja"
            else -> "en"
        }
    }

    /** Effective language actually shown: "en", "zh" or "ja". */
    fun currentLang(context: Context): String {
        val selected = selectedLang(context)
        return if (selected == SYSTEM) deviceLang() else selected
    }

    fun setFollowDevice(context: Context, follow: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_FOLLOW_DEVICE, follow).apply()
    }

    fun localeFor(lang: String): Locale = when (lang) {
        "zh" -> Locale.TRADITIONAL_CHINESE
        "ja" -> Locale.JAPANESE
        else -> Locale.ENGLISH
    }

    /** Returns a context whose resources resolve in the selected app language. */
    fun wrap(base: Context): Context {
        val locale = localeFor(currentLang(base))
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }
}
