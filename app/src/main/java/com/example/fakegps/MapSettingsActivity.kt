package com.example.fakegps

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Map settings: map style
 */
class MapSettingsActivity : Activity() {

    private lateinit var mapStyleButtons: MutableMap<String, Button>

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(Loc.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        if (Loc.currentLang(this) != Loc.currentLang(this)) {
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
            text = getString(R.string.settings_category_map)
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

        // Map style
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_map_style)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })

        val styleRow1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        mapStyleButtons = mutableMapOf()
        for ((key, labelRes) in listOf(
            "osm" to R.string.map_style_osm,
            "light" to R.string.map_style_light,
            "dark" to R.string.map_style_dark
        )) {
            val b = Button(this).apply {
                text = getString(labelRes)
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    if (key != "osm") marginStart = dp(8)
                }
                styleButton(this)
                setOnClickListener { setMapStyle(key) }
            }
            mapStyleButtons[key] = b
            styleRow1.addView(b)
        }
        content.addView(styleRow1)

        val styleRow2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        for ((key, labelRes) in listOf(
            "topo" to R.string.map_style_topo,
            "satellite" to R.string.map_style_satellite
        )) {
            val b = Button(this).apply {
                text = getString(labelRes)
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    if (key != "topo") marginStart = dp(8)
                }
                styleButton(this)
                setOnClickListener { setMapStyle(key) }
            }
            mapStyleButtons[key] = b
            styleRow2.addView(b)
        }
        content.addView(styleRow2)

        setContentView(root)
        refresh()
    }

    private fun refresh() {
        if (!::mapStyleButtons.isInitialized) return
        val style = MockLocationState.loadMapStyle(this)
        for ((key, b) in mapStyleButtons) styleButton(b, primary = key == style)
    }

    private fun styleButton(b: Button, primary: Boolean = false): Button = b.apply {
        setBackgroundResource(
            if (primary) R.drawable.bg_button_start else R.drawable.bg_button_secondary
        )
        setTextColor(if (primary) android.graphics.Color.WHITE else getColor(R.color.text_primary))
        isAllCaps = false
        minHeight = 0
    }

    private fun setMapStyle(style: String) {
        MockLocationState.saveMapStyle(this, style)
        refresh()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
