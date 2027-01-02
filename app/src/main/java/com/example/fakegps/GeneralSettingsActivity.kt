package com.example.fakegps

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject

/**
 * General settings: language
 */
class GeneralSettingsActivity : Activity() {

    private lateinit var langButtons: MutableMap<String, Button>
    private var uiLang: String = Loc.DEFAULT

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(Loc.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        uiLang = Loc.currentLang(this)
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        if (Loc.currentLang(this) != uiLang) {
            recreate()
        }
        refresh()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setBackgroundColor(getColor(R.color.bg_screen))
        }

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)
            )
        }
        val backBtn = Button(this).apply {
            text = "←"
            textSize = 20f
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setBackgroundResource(R.drawable.bg_button_secondary)
            setOnClickListener { finish() }
        }
        val title = TextView(this).apply {
            text = getString(R.string.settings_category_general)
            textSize = 18f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            gravity = Gravity.CENTER
        }
        header.addView(backBtn)
        header.addView(title)
        root.addView(header)

        val scroll = android.widget.ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply { topMargin = dp(12) }
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        scroll.addView(content)
        root.addView(scroll)

        // Language
        val langLabel = TextView(this).apply {
            text = getString(R.string.settings_language)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        content.addView(langLabel)

        val langRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        langButtons = mutableMapOf()
        for ((code, label) in listOf("en" to "EN", "zh" to "中文", "ja" to "日本語")) {
            val b = Button(this).apply {
                text = label
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    if (code != "en") marginStart = dp(8)
                }
                styleButton(this)
                setOnClickListener { setLanguage(code) }
            }
            langButtons[code] = b
            langRow.addView(b)
        }
        content.addView(langRow)

        // Version
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (_: Exception) {
            ""
        }
        content.addView(TextView(this).apply {
            text = "Fake GPS v$version · henrypc.vercel.app"
            textSize = 12f
            setTextColor(getColor(R.color.text_secondary))
            setPadding(0, dp(24), 0, 0)
            gravity = Gravity.CENTER_HORIZONTAL
        })

        setContentView(root)
        refresh()
    }

    private fun refresh() {
        if (!::langButtons.isInitialized) return
        val lang = currentLang()
        for ((code, b) in langButtons) styleButton(b, primary = code == lang)
    }

    private fun currentLang(): String {
        return try {
            val prefs = getSharedPreferences("henrypc_sync", android.content.Context.MODE_PRIVATE)
            val st = prefs.getString("settings", null)
            if (st == null) "en" else JSONObject(st).optString("lang", "en").ifEmpty { "en" }
        } catch (_: Exception) {
            "en"
        }
    }

    private fun styleButton(b: Button, primary: Boolean = false): Button = b.apply {
        setBackgroundResource(
            if (primary) R.drawable.bg_button_start else R.drawable.bg_button_secondary
        )
        setTextColor(if (primary) android.graphics.Color.WHITE else getColor(R.color.text_primary))
        isAllCaps = false
        minHeight = 0
    }

    private fun setLanguage(code: String) {
        try {
            val prefs = getSharedPreferences("henrypc_sync", android.content.Context.MODE_PRIVATE)
            val st = prefs.getString("settings", null)
            val obj = if (st == null) JSONObject() else JSONObject(st)
            obj.put("lang", code)
            prefs.edit().putString("settings", obj.toString()).apply()
        } catch (e: Exception) {
            AppLog.warn("Failed to save language setting", e, tag = "GeneralSettings")
        }
        // Push to server
        pushState()
        recreate()
    }

    /** Push local settings to server. */
    private fun pushState() {
        val prefs = getSharedPreferences("henrypc_sync", android.content.Context.MODE_PRIVATE)
        val token = prefs.getString("token", null) ?: return
        val body = JSONObject().apply {
            val st = prefs.getString("settings", null)
            if (st != null) put("settings", JSONObject(st))
        }
        Thread {
            try {
                val conn = java.net.URL("https://henrypc.vercel.app/api/state").openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                conn.requestMethod = "PUT"
                conn.doOutput = true
                conn.setRequestProperty("Authorization", "Bearer $token")
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray(java.nio.charset.StandardCharsets.UTF_8)) }
                conn.responseCode
                conn.disconnect()
            } catch (e: Exception) {
                AppLog.info("State push failed: ${e.message}", tag = "GeneralSettings")
            }
        }.start()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
