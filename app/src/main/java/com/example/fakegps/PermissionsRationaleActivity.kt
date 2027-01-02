package com.example.fakegps

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Privacy-policy / permissions-rationale screen Health Connect
 * requires: shown when the user taps the privacy policy link on the
 * Health Connect permission screen (Android 13 and lower via
 * ACTION_SHOW_PERMISSIONS_RATIONALE, Android 14+ via the
 * VIEW_PERMISSION_USAGE activity-alias in the manifest).
 */
class PermissionsRationaleActivity : Activity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Loc.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(getColor(R.color.bg_screen))
        }
        content.addView(TextView(this).apply {
            text = getString(R.string.steps_rationale_title)
            textSize = 20f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        content.addView(TextView(this).apply {
            text = getString(R.string.steps_rationale_body)
            textSize = 15f
            setTextColor(getColor(R.color.text_primary))
            setPadding(0, pad, 0, 0)
        })
        setContentView(ScrollView(this).apply { addView(content) })
    }
}
