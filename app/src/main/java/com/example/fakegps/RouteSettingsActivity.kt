package com.example.fakegps

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Route settings: default speeds, random speed ranges
 */
class RouteSettingsActivity : Activity() {

    private lateinit var carSpeedBtn: Button
    private lateinit var footSpeedBtn: Button
    private lateinit var carRandomMinBtn: Button
    private lateinit var carRandomMaxBtn: Button
    private lateinit var carRandomRow: LinearLayout
    private lateinit var footRandomMinBtn: Button
    private lateinit var footRandomMaxBtn: Button
    private lateinit var footRandomRow: LinearLayout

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
            text = getString(R.string.settings_category_route)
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

        content.addView(TextView(this).apply {
            text = getString(R.string.settings_route_speed)
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })

        fun speedBtn(onClick: () -> Unit): Button = Button(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(110), dp(44))
            styleButton(this)
            setOnClickListener { onClick() }
        }

        fun speedRow(labelRes: Int, button: Button): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            addView(TextView(this@RouteSettingsActivity).apply {
                text = getString(labelRes)
                textSize = 15f
                setTextColor(getColor(R.color.text_primary))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(button)
        }

        carSpeedBtn = speedBtn { showDefaultSpeedDialog(MockLocationState.ROUTE_PROFILE_CAR) }
        content.addView(speedRow(R.string.settings_default_car_speed, carSpeedBtn))

        footSpeedBtn = speedBtn { showDefaultSpeedDialog(MockLocationState.ROUTE_PROFILE_FOOT) }
        content.addView(speedRow(R.string.settings_default_foot_speed, footSpeedBtn))

        fun randomRangeRow(labelRes: Int, minBtn: Button, maxBtn: Button): LinearLayout =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
                addView(TextView(this@RouteSettingsActivity).apply {
                    text = getString(labelRes)
                    textSize = 15f
                    setTextColor(getColor(R.color.text_primary))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(minBtn)
                (maxBtn.layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)
                addView(maxBtn)
            }

        carRandomMinBtn = speedBtn { showRandomSpeedDialog(MockLocationState.ROUTE_PROFILE_CAR, isMin = true) }
        carRandomMaxBtn = speedBtn { showRandomSpeedDialog(MockLocationState.ROUTE_PROFILE_CAR, isMin = false) }
        carRandomRow = randomRangeRow(R.string.settings_random_speed_car, carRandomMinBtn, carRandomMaxBtn)
        content.addView(carRandomRow)

        footRandomMinBtn = speedBtn { showRandomSpeedDialog(MockLocationState.ROUTE_PROFILE_FOOT, isMin = true) }
        footRandomMaxBtn = speedBtn { showRandomSpeedDialog(MockLocationState.ROUTE_PROFILE_FOOT, isMin = false) }
        footRandomRow = randomRangeRow(R.string.settings_random_speed_foot, footRandomMinBtn, footRandomMaxBtn)
        content.addView(footRandomRow)

        setContentView(root)
        refresh()
    }

    private fun refresh() {
        if (::carSpeedBtn.isInitialized) {
            carSpeedBtn.text = getString(
                R.string.route_speed_option,
                MockLocationState.loadDefaultRouteSpeedKmh(this, MockLocationState.ROUTE_PROFILE_CAR)
            )
            footSpeedBtn.text = getString(
                R.string.route_speed_option,
                MockLocationState.loadDefaultRouteSpeedKmh(this, MockLocationState.ROUTE_PROFILE_FOOT)
            )
            carRandomMinBtn.text = getString(
                R.string.route_speed_option,
                MockLocationState.loadRandomSpeedMinKmh(this, MockLocationState.ROUTE_PROFILE_CAR)
            )
            carRandomMaxBtn.text = getString(
                R.string.route_speed_option,
                MockLocationState.loadRandomSpeedMaxKmh(this, MockLocationState.ROUTE_PROFILE_CAR)
            )
            footRandomMinBtn.text = getString(
                R.string.route_speed_option,
                MockLocationState.loadRandomSpeedMinKmh(this, MockLocationState.ROUTE_PROFILE_FOOT)
            )
            footRandomMaxBtn.text = getString(
                R.string.route_speed_option,
                MockLocationState.loadRandomSpeedMaxKmh(this, MockLocationState.ROUTE_PROFILE_FOOT)
            )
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

    private fun showDefaultSpeedDialog(profile: String) {
        val isFoot = profile == MockLocationState.ROUTE_PROFILE_FOOT
        val presets = if (isFoot) {
            intArrayOf(-1, 2, 3, 4, 5, 6, 7, 8, 10)
        } else {
            intArrayOf(-1, 10, 15, 20, 30, 40, 50, 60, 80, 100, 120)
        }
        val isRandom = MockLocationState.loadRandomSpeedEnabled(this, profile)
        val current = if (isRandom) -1 else MockLocationState.loadDefaultRouteSpeedKmh(this, profile)
        val labels = presets.map {
            if (it == -1) getString(R.string.route_speed_random) else getString(R.string.route_speed_option, it)
        }.toTypedArray()
        val checked = presets.indexOf(current).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(
                if (isFoot) R.string.settings_default_foot_speed else R.string.settings_default_car_speed
            )
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                if (presets[which] == -1) {
                    MockLocationState.saveRandomSpeedEnabled(this, profile, true)
                } else {
                    MockLocationState.saveDefaultRouteSpeedKmh(this, profile, presets[which])
                    MockLocationState.saveRandomSpeedEnabled(this, profile, false)
                }
                dialog.dismiss()
                refresh()
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private fun showRandomSpeedDialog(profile: String, isMin: Boolean) {
        val isFoot = profile == MockLocationState.ROUTE_PROFILE_FOOT
        val presets = if (isMin) {
            if (isFoot) intArrayOf(1, 2, 3, 4, 5) else intArrayOf(5, 10, 15, 20, 25, 30, 40, 50)
        } else {
            if (isFoot) intArrayOf(4, 5, 6, 7, 8, 10) else intArrayOf(20, 30, 40, 50, 60, 80, 100, 120)
        }
        val current = if (isMin) {
            MockLocationState.loadRandomSpeedMinKmh(this, profile)
        } else {
            MockLocationState.loadRandomSpeedMaxKmh(this, profile)
        }
        val labels = presets.map { getString(R.string.route_speed_option, it) }.toTypedArray()
        val title = getString(
            if (isFoot) R.string.settings_default_foot_speed else R.string.settings_default_car_speed
        ) + " · " + getString(
            if (isMin) R.string.settings_random_speed_min else R.string.settings_random_speed_max
        )
        AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(labels, presets.indexOf(current)) { dialog, which ->
                val value = presets[which]
                val min = MockLocationState.loadRandomSpeedMinKmh(this, profile)
                val max = MockLocationState.loadRandomSpeedMaxKmh(this, profile)
                if (isMin && value >= max) {
                    Toast.makeText(this, R.string.toast_speed_range_invalid, Toast.LENGTH_SHORT).show()
                    return@setSingleChoiceItems
                }
                if (!isMin && value <= min) {
                    Toast.makeText(this, R.string.toast_speed_range_invalid, Toast.LENGTH_SHORT).show()
                    return@setSingleChoiceItems
                }
                if (isMin) {
                    MockLocationState.saveRandomSpeedMinKmh(this, profile, value)
                } else {
                    MockLocationState.saveRandomSpeedMaxKmh(this, profile, value)
                }
                dialog.dismiss()
                refresh()
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
