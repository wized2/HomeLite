package com.endroid.home

import android.content.Context

object Prefs {
    private const val PREFS_NAME = "homelite_prefs"
    private const val KEY_APP_ORDER = "app_order"
    private const val KEY_HIDDEN_APPS = "hidden_apps"
    private const val KEY_GRID_COLUMNS = "grid_columns"
    private const val KEY_GRID_ROWS = "grid_rows"
    private const val KEY_LAYOUT_MODE = "layout_mode"
    private const val ORDER_DELIMITER = "\n"

    const val MIN_GRID = 1
    const val MAX_GRID = 8
    const val DEFAULT_COLUMNS = 2
    const val DEFAULT_ROWS = 6

    const val LAYOUT_GRID = "grid"
    const val LAYOUT_BUBBLE = "bubble"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveOrder(context: Context, keys: List<String>) {
        prefs(context).edit()
            .putString(KEY_APP_ORDER, keys.joinToString(ORDER_DELIMITER))
            .apply()
    }

    fun loadOrder(context: Context): List<String> {
        val raw = prefs(context).getString(KEY_APP_ORDER, null).orEmpty()
        return if (raw.isEmpty()) emptyList() else raw.split(ORDER_DELIMITER)
    }

    fun clearOrder(context: Context) {
        prefs(context).edit().remove(KEY_APP_ORDER).apply()
    }

    fun getHiddenApps(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_HIDDEN_APPS, emptySet())?.toSet() ?: emptySet()

    fun hideApp(context: Context, componentKey: String) {
        val updated = getHiddenApps(context).toMutableSet().apply { add(componentKey) }
        prefs(context).edit().putStringSet(KEY_HIDDEN_APPS, updated).apply()
    }

    fun unhideApp(context: Context, componentKey: String) {
        val updated = getHiddenApps(context).toMutableSet().apply { remove(componentKey) }
        prefs(context).edit().putStringSet(KEY_HIDDEN_APPS, updated).apply()
    }

    fun getGridColumns(context: Context): Int =
        prefs(context).getInt(KEY_GRID_COLUMNS, DEFAULT_COLUMNS).coerceIn(MIN_GRID, MAX_GRID)

    fun setGridColumns(context: Context, columns: Int) {
        prefs(context).edit()
            .putInt(KEY_GRID_COLUMNS, columns.coerceIn(MIN_GRID, MAX_GRID))
            .apply()
    }

    fun getGridRows(context: Context): Int =
        prefs(context).getInt(KEY_GRID_ROWS, DEFAULT_ROWS).coerceIn(MIN_GRID, MAX_GRID)

    fun setGridRows(context: Context, rows: Int) {
        prefs(context).edit()
            .putInt(KEY_GRID_ROWS, rows.coerceIn(MIN_GRID, MAX_GRID))
            .apply()
    }

    fun getLayoutMode(context: Context): String =
        prefs(context).getString(KEY_LAYOUT_MODE, LAYOUT_GRID) ?: LAYOUT_GRID

    fun setLayoutMode(context: Context, mode: String) {
        val safe = if (mode == LAYOUT_BUBBLE) LAYOUT_BUBBLE else LAYOUT_GRID
        prefs(context).edit().putString(KEY_LAYOUT_MODE, safe).apply()
    }

    fun isBubbleMode(context: Context): Boolean =
        getLayoutMode(context) == LAYOUT_BUBBLE
}
