package com.example.fakegps

import android.content.Context
import android.content.res.Configuration
import org.json.JSONObject
import java.util.Locale

/**
 * App language chosen in the Settings tab. Stored inside the synced
 * "settings" JSON (henrypc_sync prefs) and applied to every screen and
 * service through [wrap] so all string resources follow it.
 */
object Loc {
    const val DEFAULT = "en"
    private const val PREFS = "henrypc_sync"

    fun currentLang(context: Context): String {
        return try {
            val st = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("settings", null)
            if (st == null) DEFAULT else JSONObject(st).optString("lang", DEFAULT).ifEmpty { DEFAULT }
        } catch (_: Exception) {
            DEFAULT
        }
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
