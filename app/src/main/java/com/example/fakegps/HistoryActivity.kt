package com.example.fakegps

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryActivity : Activity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Loc.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)
        findViewById<Button>(R.id.historyBackBtn).setOnClickListener { finish() }
        findViewById<Button>(R.id.historyDeleteAllBtn)
            .setOnClickListener { confirmDeleteAll() }
        renderHistory()
    }

    override fun onResume() {
        super.onResume()
        renderHistory()
    }

    private fun renderHistory() {
        val container = findViewById<LinearLayout>(R.id.historyList)
        container.removeAllViews()
        val savedRoutes = MockLocationState.loadSavedRoutes(this)
        val recentRoutes = MockLocationState.loadRecentRoutes(this)
        val recentCoords = MockLocationState.loadRecentCoordinates(this)

        // Delete all only makes sense when there is something to delete.
        findViewById<Button>(R.id.historyDeleteAllBtn).visibility =
            if (savedRoutes.isEmpty() && recentRoutes.isEmpty() &&
                recentCoords.isEmpty()) View.GONE else View.VISIBLE
        if (savedRoutes.isEmpty() && recentRoutes.isEmpty() && recentCoords.isEmpty()) {
            container.addView(TextView(this).apply {
                text = getString(R.string.history_empty)
                textSize = 16f
                setTextColor(getColor(R.color.text_secondary))
                gravity = Gravity.CENTER
                setPadding(0, px(48), 0, 0)
            })
            return
        }

        if (savedRoutes.isNotEmpty()) {
            container.addView(sectionHeader(R.string.history_saved_routes))
            for (route in savedRoutes) {
                container.addView(buildRouteRow(route, saved = true))
            }
        }
        if (recentRoutes.isNotEmpty()) {
            container.addView(sectionHeader(R.string.history_recent_routes))
            for (route in recentRoutes) {
                container.addView(buildRouteRow(route, saved = false))
            }
        }
        if (recentCoords.isNotEmpty()) {
            container.addView(sectionHeader(R.string.history_recent_coords))
            for (coord in recentCoords) {
                container.addView(buildCoordRow(coord))
            }
        }
    }

    private fun confirmDeleteAll() {
        AlertDialog.Builder(this)
            .setTitle(R.string.history_delete_all_title)
            .setMessage(R.string.history_delete_all_message)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.history_delete_all) { _, _ ->
                MockLocationState.saveSavedRoutes(this, emptyList())
                MockLocationState.saveRecentRoutes(this, emptyList())
                MockLocationState.saveRecentCoordinates(this, emptyList())
                renderHistory()
                Toast.makeText(
                    this, R.string.toast_history_deleted, Toast.LENGTH_SHORT
                ).show()
            }
            .show()
    }

    private fun sectionHeader(resId: Int): TextView = TextView(this).apply {
        text = getString(resId)
        textSize = 15f
        setTextColor(getColor(R.color.text_secondary))
        setTypeface(typeface, Typeface.BOLD)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = px(10)
            bottomMargin = px(8)
        }
    }

    private fun buildRouteRow(route: SavedRoute, saved: Boolean): LinearLayout {
        val row = cardRow()
        val baseSummary = getString(
            R.string.history_route_summary,
            profileLabel(route.profile),
            route.waypoints.size,
            route.speedKmh
        )
        val summary = when (route.motion) {
            MockLocationState.ROUTE_MOTION_ROUND_TRIP ->
                baseSummary + " · " + getString(R.string.history_route_roundtrip, route.repeats)
            MockLocationState.ROUTE_MOTION_LOOP ->
                baseSummary + " · " + getString(R.string.history_route_loop, route.repeats)
            else -> baseSummary
        }
        val time = formatTime(route.createdAt)
        val label = TextView(this).apply {
            val title = if (saved && route.name.isNotEmpty()) {
                route.name
            } else {
                formatTime(route.createdAt).ifEmpty { profileLabel(route.profile) }
            }
            text = if (saved && time.isNotEmpty()) {
                title + "\n" + summary + "  ·  " + time
            } else {
                title + "\n" + summary
            }
            textSize = 14f
            setTextColor(getColor(R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val remove = removeButton()
        row.addView(label)
        row.addView(remove)
        row.setOnClickListener { loadRoute(route) }
        label.setOnClickListener { loadRoute(route) }
        remove.setOnClickListener { removeRoute(route, saved) }
        return row
    }

    private fun buildCoordRow(coord: RecentCoordinate): LinearLayout {
        val row = cardRow()
        val coords = MockLocationState.formatCoord(coord.latitude) + ", " +
            MockLocationState.formatCoord(coord.longitude)
        val label = TextView(this).apply {
            text = if (coord.name.isNotEmpty()) coord.name + "\n" + coords else coords
            textSize = 14f
            setTextColor(getColor(R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val remove = removeButton()
        row.addView(label)
        row.addView(remove)
        row.setOnClickListener { useCoordinate(coord) }
        label.setOnClickListener { useCoordinate(coord) }
        remove.setOnClickListener {
            val list = MockLocationState.loadRecentCoordinates(this)
            list.removeAll { it == coord }
            MockLocationState.saveRecentCoordinates(this, list)
            renderHistory()
            Toast.makeText(this, R.string.toast_coord_removed, Toast.LENGTH_SHORT).show()
        }
        return row
    }

    private fun cardRow(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(12), px(10), px(12), px(10))
        setBackgroundResource(R.drawable.bg_card)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = px(8) }
    }

    private fun removeButton(): Button = Button(this).apply {
        text = "✕"
        textSize = 14f
        setTextColor(getColor(R.color.accent_red))
        setBackgroundResource(R.drawable.bg_button_secondary)
        minWidth = 0
        minimumWidth = 0
        setPadding(px(12), 0, px(12), 0)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            px(36)
        )
    }

    private fun useCoordinate(coord: RecentCoordinate) {
        MockLocationState.saveLastLocation(this, coord.latitude, coord.longitude)
        if (MockLocationState.status.isRunning) {
            MockLocationService.updateLocation(
                this,
                coord.latitude,
                coord.longitude,
                MockLocationState.loadJitterEnabled(this)
            )
        }
        Toast.makeText(
            this,
            coord.name.ifEmpty { getString(R.string.label_selected_location) },
            Toast.LENGTH_SHORT
        ).show()
        finish()
    }

    private fun loadRoute(route: SavedRoute) {
        MockLocationState.pendingRoute = route
        finish()
    }

    private fun removeRoute(route: SavedRoute, saved: Boolean) {
        if (saved) {
            val list = MockLocationState.loadSavedRoutes(this)
            list.removeAll { it == route }
            MockLocationState.saveSavedRoutes(this, list)
        } else {
            val list = MockLocationState.loadRecentRoutes(this)
            list.removeAll { it == route }
            MockLocationState.saveRecentRoutes(this, list)
        }
        renderHistory()
        Toast.makeText(this, R.string.toast_route_removed, Toast.LENGTH_SHORT).show()
    }

    private fun profileLabel(profile: String): String = getString(
        if (profile == MockLocationState.ROUTE_PROFILE_FOOT) {
            R.string.profile_shortest
        } else {
            R.string.profile_car
        }
    )

    private fun formatTime(timestamp: Long): String {
        if (timestamp <= 0L) return ""
        return SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(timestamp))
    }

    private fun px(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()
}
