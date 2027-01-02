package com.example.fakegps

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView

/**
 * Favorite Page settings: postcard image, category icon, spot icon mode
 */
class FavoritePageSettingsActivity : Activity() {

    private lateinit var favShowPostcardImageCheck: CheckBox
    private lateinit var favShowCategoryIconCheck: CheckBox
    private lateinit var favSpotIconModeRadios: Array<RadioButton>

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
            text = getString(R.string.settings_category_favorite)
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

        // Show postcard image on left
        favShowPostcardImageCheck = CheckBox(this).apply {
            text = getString(R.string.settings_fav_show_postcard_image)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            buttonTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.accent_green))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            setOnCheckedChangeListener { _, isChecked ->
                MockLocationState.saveFavShowPostcardImage(this@FavoritePageSettingsActivity, isChecked)
            }
        }
        content.addView(favShowPostcardImageCheck)

        // Show category icon
        favShowCategoryIconCheck = CheckBox(this).apply {
            text = getString(R.string.settings_fav_show_category_icon)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            buttonTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.accent_green))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            setOnCheckedChangeListener { _, isChecked ->
                MockLocationState.saveFavShowCategoryIcon(this@FavoritePageSettingsActivity, isChecked)
            }
        }
        content.addView(favShowCategoryIconCheck)

        // Spot icon mode - radio buttons
        content.addView(TextView(this).apply {
            text = getString(R.string.settings_fav_spot_icon_mode)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        })

        val spotIconGroup = RadioGroup(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }

        val spotIconOptions = listOf(
            0 to R.string.settings_fav_spot_icon_none,
            1 to R.string.settings_fav_spot_icon_left,
            2 to R.string.settings_fav_spot_icon_background
        )

        favSpotIconModeRadios = Array(3) { _ -> RadioButton(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
            setTextColor(getColor(R.color.text_primary))
            buttonTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.accent_green))
        }}

        for ((index, pair) in spotIconOptions.withIndex()) {
            val (mode, labelRes) = pair
            val rb = favSpotIconModeRadios[mode]
            rb.text = getString(labelRes)
            rb.textSize = 15f
            rb.setOnClickListener {
                MockLocationState.saveFavSpotIconMode(this@FavoritePageSettingsActivity, mode)
            }
            spotIconGroup.addView(rb)
        }
        content.addView(spotIconGroup)

        setContentView(root)
        refresh()
    }

    private fun refresh() {
        if (::favShowPostcardImageCheck.isInitialized) {
            favShowPostcardImageCheck.isChecked = MockLocationState.loadFavShowPostcardImage(this)
        }
        if (::favShowCategoryIconCheck.isInitialized) {
            favShowCategoryIconCheck.isChecked = MockLocationState.loadFavShowCategoryIcon(this)
        }
        if (::favSpotIconModeRadios.isInitialized) {
            val mode = MockLocationState.loadFavSpotIconMode(this)
            for (i in favSpotIconModeRadios.indices) {
                favSpotIconModeRadios[i].isChecked = (i == mode)
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
