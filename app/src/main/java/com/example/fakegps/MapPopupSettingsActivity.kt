package com.example.fakegps

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Map Popup settings: popup size, launch page, jitter
 */
class MapPopupSettingsActivity : Activity() {

    private lateinit var popupSizeButtons: MutableMap<String, Button>
    private lateinit var launchPageButtons: MutableMap<String, Button>
    private lateinit var jitterCheck: CheckBox
    private lateinit var jitterHelpBtn: Button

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
            text = getString(R.string.settings_category_map_popup)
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

        // Popup size
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_popup_size)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })

        val popupSizeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        popupSizeButtons = mutableMapOf()
        for ((key, labelRes) in listOf(
            "small" to R.string.popup_size_small,
            "medium" to R.string.popup_size_medium,
            "large" to R.string.popup_size_large
        )) {
            val b = Button(this).apply {
                text = getString(labelRes)
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    if (key != "small") marginStart = dp(8)
                }
                styleButton(this)
                setOnClickListener { setPopupSize(key) }
            }
            popupSizeButtons[key] = b
            popupSizeRow.addView(b)
        }
        content.addView(popupSizeRow)

        // Launch page
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_launch_page)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        })

        val launchPageRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        launchPageButtons = mutableMapOf()
        for ((key, labelRes) in listOf(
            MockLocationState.LAUNCH_PAGE_MAP to R.string.launch_page_map,
            MockLocationState.LAUNCH_PAGE_POSTCARDS to R.string.launch_page_postcards
        )) {
            val b = Button(this).apply {
                text = getString(labelRes)
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    if (key != MockLocationState.LAUNCH_PAGE_MAP) marginStart = dp(8)
                }
                styleButton(this)
                setOnClickListener { setLaunchPage(key) }
            }
            launchPageButtons[key] = b
            launchPageRow.addView(b)
        }
        content.addView(launchPageRow)

        // Jitter
        val jitterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        }
        jitterCheck = CheckBox(this).apply {
            text = getString(R.string.label_jitter)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            buttonTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.accent_green))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnCheckedChangeListener { _, isChecked ->
                if (isChecked != MockLocationState.loadJitterEnabled(this@MapPopupSettingsActivity)) {
                    setJitter(isChecked)
                }
            }
        }
        jitterHelpBtn = Button(this).apply {
            text = "?"
            textSize = 13f
            contentDescription = getString(R.string.label_jitter)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            styleButton(this)
            setOnClickListener { showJitterHelp() }
        }
        jitterRow.addView(jitterCheck)
        jitterRow.addView(jitterHelpBtn)
        content.addView(jitterRow)

        setContentView(root)
        refresh()
    }

    private fun refresh() {
        if (!::popupSizeButtons.isInitialized) return
        val popupSize = MockLocationState.loadPopupSize(this)
        for ((key, b) in popupSizeButtons) styleButton(b, primary = key == popupSize)
        val launchPage = MockLocationState.loadLaunchPage(this)
        for ((key, b) in launchPageButtons) styleButton(b, primary = key == launchPage)
        if (::jitterCheck.isInitialized) {
            jitterCheck.isChecked = MockLocationState.loadJitterEnabled(this)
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

    private fun setPopupSize(size: String) {
        MockLocationState.savePopupSize(this, size)
        refresh()
    }

    private fun setLaunchPage(page: String) {
        MockLocationState.saveLaunchPage(this, page)
        refresh()
    }

    private fun setJitter(enabled: Boolean) {
        MockLocationState.saveJitterEnabled(this, enabled)
        val status = MockLocationState.status
        if (status.isRunning) {
            MockLocationService.updateLocation(this, status.latitude, status.longitude, enabled)
        }
    }

    private fun showJitterHelp() {
        AlertDialog.Builder(this)
            .setTitle(R.string.jitter_help_title)
            .setMessage(R.string.jitter_help_message)
            .setPositiveButton(R.string.dialog_ok, null)
            .show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
