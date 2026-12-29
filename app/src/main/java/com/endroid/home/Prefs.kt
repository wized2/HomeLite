package com.endroid.home

import android.content.Context

object Prefs {
    private const val PREFS_NAME = "homelite_prefs"
    private const val KEY_APP_ORDER = "app_order"
    private const val KEY_HIDDEN_APPS = "hidden_apps"
    private const val KEY_GRID_COLUMNS = "grid_columns"
    private const val KEY_GRID_ROWS = "grid_rows"
    private const val KEY_LAYOUT_MODE = "layout_mode"
    private const val KEY_CUSTOM_LABELS = "custom_labels"
    private const val KEY_SHOW_WIDGET_PAGE = "show_widget_page"
    private const val KEY_SHOW_CLOCK_WIDGET = "show_clock_widget"
    private const val KEY_HOSTED_WIDGET_IDS = "hosted_widget_ids"
    private const val ORDER_DELIMITER = "\n"
    private const val LABEL_SEP = "\t"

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

    fun isWidgetPageEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_WIDGET_PAGE, true)

    fun setWidgetPageEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_WIDGET_PAGE, enabled).apply()
    }

    fun isClockWidgetVisible(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_CLOCK_WIDGET, true)

    fun setClockWidgetVisible(context: Context, visible: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_CLOCK_WIDGET, visible).apply()
    }

    fun getHostedWidgetIds(context: Context): List<Int> {
        val raw = prefs(context).getString(KEY_HOSTED_WIDGET_IDS, null).orEmpty()
        if (raw.isEmpty()) return emptyList()
        return raw.split(",").mapNotNull { it.toIntOrNull() }
    }

    fun addHostedWidgetId(context: Context, id: Int) {
        val current = getHostedWidgetIds(context).toMutableList()
        if (id !in current) {
            current.add(id)
            prefs(context).edit().putString(KEY_HOSTED_WIDGET_IDS, current.joinToString(",")).apply()
        }
    }

    fun removeHostedWidgetId(context: Context, id: Int) {
        val current = getHostedWidgetIds(context).filter { it != id }
        prefs(context).edit().putString(KEY_HOSTED_WIDGET_IDS, current.joinToString(",")).apply()
    }

    fun getCustomLabels(context: Context): Map<String, String> {
        val raw = prefs(context).getString(KEY_CUSTOM_LABELS, null).orEmpty()
        if (raw.isEmpty()) return emptyMap()
        val map = mutableMapOf<String, String>()
        for (line in raw.split(ORDER_DELIMITER)) {
            val idx = line.indexOf(LABEL_SEP)
            if (idx > 0 && idx < line.length - 1) {
                map[line.substring(0, idx)] = line.substring(idx + 1)
            }
        }
        return map
    }

    fun setCustomLabel(context: Context, componentKey: String, label: String?) {
        val map = getCustomLabels(context).toMutableMap()
        val trimmed = label?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            map.remove(componentKey)
        } else {
            map[componentKey] = trimmed
        }
        val encoded = map.entries.joinToString(ORDER_DELIMITER) { "${it.key}$LABEL_SEP${it.value}" }
        prefs(context).edit().putString(KEY_CUSTOM_LABELS, encoded).apply()
    }
}
