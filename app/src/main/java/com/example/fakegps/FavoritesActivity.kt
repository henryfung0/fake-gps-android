package com.example.fakegps

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class FavoritesActivity : Activity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Loc.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_favorites)
        findViewById<Button>(R.id.favoritesBackBtn).setOnClickListener { finish() }
        renderFavorites()
    }

    override fun onResume() {
        super.onResume()
        renderFavorites()
    }

    private fun renderFavorites() {
        val container = findViewById<LinearLayout>(R.id.favoritesList)
        container.removeAllViews()
        val favorites = MockLocationState.loadFavorites(this)
        if (favorites.isEmpty()) {
            val empty = TextView(this).apply {
                text = getString(R.string.no_favorites)
                textSize = 16f
                setTextColor(getColor(R.color.text_secondary))
                gravity = Gravity.CENTER
                setPadding(0, px(48), 0, 0)
            }
            container.addView(empty)
            return
        }
        for (fav in favorites) {
            container.addView(buildRow(fav))
        }
    }

    private fun buildRow(fav: FavoritePlace): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(12), px(10), px(12), px(10))
            setBackgroundResource(R.drawable.bg_card)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = px(8)
            }
        }
        val label = TextView(this).apply {
            text = fav.name + "\n" +
                MockLocationState.formatCoord(fav.latitude) + ", " + MockLocationState.formatCoord(fav.longitude)
            textSize = 14f
            setTextColor(getColor(R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val remove = Button(this).apply {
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
        row.addView(label)
        row.addView(remove)
        row.setOnClickListener { useFavorite(fav) }
        label.setOnClickListener { useFavorite(fav) }
        remove.setOnClickListener { confirmRemoveFavorite(fav) }
        return row
    }

    private fun useFavorite(fav: FavoritePlace) {
        MockLocationState.saveLastLocation(this, fav.latitude, fav.longitude)
        if (MockLocationState.status.isRunning) {
            MockLocationService.updateLocation(
                this,
                fav.latitude,
                fav.longitude,
                MockLocationState.loadJitterEnabled(this)
            )
        }
        Toast.makeText(this, fav.name, Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun confirmRemoveFavorite(fav: FavoritePlace) {
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_delete_title)
            .setMessage(getString(R.string.dialog_delete_message, fav.name))
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_remove) { _, _ ->
                val favs = MockLocationState.loadFavorites(this)
                val index = favs.indexOf(fav)
                if (index >= 0) favs.removeAt(index)
                MockLocationState.saveFavorites(this, favs)
                renderFavorites()
                Toast.makeText(this, R.string.toast_favorite_removed, Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun px(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()
}
