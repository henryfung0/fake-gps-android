package com.example.fakegps

import android.app.Activity
import android.content.Intent

object TabSwitch {
    fun to(activity: Activity, target: Class<*>, configure: Intent.() -> Unit = {}) {
        val intent = Intent(activity, target).apply {
            addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            configure()
        }
        activity.startActivity(intent)
        @Suppress("DEPRECATION")
        activity.overridePendingTransition(0, 0)
    }
}
