package com.example.fakegps

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Third tab: app language + Google sign-in (same account/state as
 * henrypc.vercel.app, stored server-side in Vercel). Collected/settings
 * sync through /api/state; language is part of the synced settings.
 */
class SettingsActivity : Activity() {

    companion object {
        private const val BASE = "https://henrypc.vercel.app"
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var langLabel: TextView
    private lateinit var googleLabel: TextView
    private lateinit var googleBtn: Button
    private lateinit var hintLabel: TextView
    private val langButtons = mutableMapOf<String, Button>()

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun currentLang(): String {
        return try {
            val st = prefs.getString("settings", null)
            if (st == null) "en" else JSONObject(st).optString("lang", "en").ifEmpty { "en" }
        } catch (_: Exception) {
            "en"
        }
    }

    private fun t(key: String): String {
        val zh = mapOf(
            "map" to "地圖", "postcards" to "明信片", "settings" to "設定",
            "language" to "🌐 語言", "google" to "Google 帳戶",
            "signIn" to "使用 Google 登入",
            "signOut" to "登出",
            "hint" to "登入同步已收集明信片和設定",
            "signedIn" to "已登入",
            "notSignedIn" to "未登入 — 已收集只存在這部手機"
        )
        val ja = mapOf(
            "map" to "マップ", "postcards" to "ポストカード", "settings" to "設定",
            "language" to "🌐 言語", "google" to "Google アカウント",
            "signIn" to "Googleでログイン",
            "signOut" to "ログアウト",
            "hint" to "ログインで収集済みポストカードと設定を同期",
            "signedIn" to "ログイン中",
            "notSignedIn" to "未ログイン — 収集済みはこの端末のみ"
        )
        val en = mapOf(
            "map" to "Map", "postcards" to "Postcards", "settings" to "Settings",
            "language" to "🌐 Language", "google" to "Google account",
            "signIn" to "Sign in with Google",
            "signOut" to "Sign out",
            "hint" to "Sign in to sync Collected postcard + settings",
            "signedIn" to "Signed in",
            "notSignedIn" to "Not signed in — Collected stays on this phone"
        )
        return (when (currentLang()) { "zh" -> zh; "ja" -> ja; else -> en })[key]
            ?: en[key] ?: key
    }

    private fun styleButton(b: Button, primary: Boolean = false): Button = b.apply {
        setBackgroundResource(
            if (primary) R.drawable.bg_button_start else R.drawable.bg_button_secondary
        )
        setTextColor(if (primary) Color.WHITE else getColor(R.color.text_primary))
        isAllCaps = false
        minHeight = 0
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("henrypc_sync", Context.MODE_PRIVATE)
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(getColor(R.color.bg_screen))
        }

        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val mapTab = Button(this).apply {
            text = t("map")
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
            styleButton(this)
            setOnClickListener {
                startActivity(
                    Intent(this@SettingsActivity, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    }
                )
                finish()
            }
        }
        val postcardsTab = Button(this).apply {
            text = t("postcards")
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(8) }
            styleButton(this)
            setOnClickListener {
                startActivity(Intent(this@SettingsActivity, PostcardsActivity::class.java))
                finish()
            }
        }
        val settingsTab = Button(this).apply {
            text = t("settings")
            isEnabled = false
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(8) }
            styleButton(this)
        }
        tabs.addView(mapTab); tabs.addView(postcardsTab); tabs.addView(settingsTab)
        root.addView(tabs)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply { topMargin = dp(8) }
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        scroll.addView(content)
        root.addView(scroll)

        langLabel = TextView(this).apply {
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
        for ((code, label) in listOf("en" to "EN", "zh" to "中文", "ja" to "日本語")) {
            val b = Button(this).apply {
                text = label
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    if (code != "en") marginStart = dp(8)
                }
                setOnClickListener { setLanguage(code) }
            }
            langButtons[code] = b
            langRow.addView(b)
        }
        content.addView(langRow)

        googleLabel = TextView(this).apply {
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(28) }
        }
        content.addView(googleLabel)

        hintLabel = TextView(this).apply {
            textSize = 13f
            setTextColor(getColor(R.color.text_secondary))
            setPadding(0, dp(6), 0, 0)
        }
        content.addView(hintLabel)

        googleBtn = Button(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)
            ).apply { topMargin = dp(12) }
            setOnClickListener { onGoogleButton() }
        }
        content.addView(googleBtn)

        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (_: Exception) {
            ""
        }
        content.addView(TextView(this).apply {
            text = "Fake GPS v$version · henrypc.vercel.app"
            textSize = 12f
            setTextColor(getColor(R.color.text_secondary))
            setPadding(0, dp(28), 0, 0)
        })

        setContentView(root)
        refresh()
    }

    private fun refresh() {
        if (!::langLabel.isInitialized) return
        langLabel.text = t("language")
        googleLabel.text = t("google")
        val token = prefs.getString("token", null)
        val user = prefs.getString("user", "") ?: ""
        hintLabel.text = if (token == null) {
            t("hint") + "\n" + t("notSignedIn")
        } else {
            t("signedIn") + if (user.isNotEmpty()) ": $user" else ""
        }
        googleBtn.text = if (token == null) t("signIn") else t("signOut")
        styleButton(googleBtn, primary = token == null)
        val lang = currentLang()
        for ((code, b) in langButtons) styleButton(b, primary = code == lang)
    }

    private fun setLanguage(code: String) {
        try {
            val st = prefs.getString("settings", null)
            val obj = if (st == null) JSONObject() else JSONObject(st)
            obj.put("lang", code)
            prefs.edit().putString("settings", obj.toString()).apply()
        } catch (_: Exception) {
        }
        refresh()
        pushState()
    }

    private fun onGoogleButton() {
        val token = prefs.getString("token", null)
        if (token == null) {
            // Browser does the Google login; henrypc redirects back via
            // henrypc://auth?token=… to the Postcards tab, which syncs.
            try {
                startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("$BASE/api/auth?action=login&return=app"))
                )
            } catch (_: Exception) {
                Toast.makeText(this, "Cannot open browser for sign-in", Toast.LENGTH_LONG).show()
            }
        } else {
            AlertDialog.Builder(this)
                .setTitle(t("signOut") + "?")
                .setMessage("Collected/settings stay on this phone, but stop syncing.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton(t("signOut")) { _, _ ->
                    prefs.edit().remove("token").putString("user", "").apply()
                    refresh()
                }
                .show()
        }
    }

    /** Push local Collected/Reported/settings (incl. language) to the server. */
    private fun pushState() {
        val token = prefs.getString("token", null) ?: return
        val body = JSONObject().apply {
            put("collected", JSONArray(prefs.getString("collected", "[]")))
            put("wrong", JSONArray(prefs.getString("wrong", "[]")))
            val st = prefs.getString("settings", null)
            if (st != null) put("settings", JSONObject(st))
        }
        Thread {
            try {
                val conn = URL("$BASE/api/state").openConnection() as HttpURLConnection
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                conn.requestMethod = "PUT"
                conn.doOutput = true
                conn.setRequestProperty("Authorization", "Bearer $token")
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                conn.responseCode
                conn.disconnect()
            } catch (_: Exception) {
                // Offline: local copy kept, re-pushed by Postcards tab later.
            }
        }.start()
    }
}
