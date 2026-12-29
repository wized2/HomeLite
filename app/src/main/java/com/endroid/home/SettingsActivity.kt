package com.endroid.home

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import java.util.concurrent.Executors

class SettingsActivity : AppCompatActivity() {

    private lateinit var hiddenAppsList: RecyclerView
    private lateinit var emptyHiddenText: TextView
    private lateinit var adapter: HiddenAppsAdapter
    private lateinit var colsValue: TextView
    private lateinit var rowsValue: TextView
    private lateinit var modeGridButton: MaterialButton
    private lateinit var modeBubbleButton: MaterialButton
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_settings)

        val root = findViewById<View>(R.id.settingsRoot)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        findViewById<MaterialToolbar>(R.id.settingsToolbar).setNavigationOnClickListener {
            finish()
        }

        modeGridButton = findViewById(R.id.modeGridButton)
        modeBubbleButton = findViewById(R.id.modeBubbleButton)
        updateModeButtons()

        modeGridButton.setOnClickListener {
            Prefs.setLayoutMode(this, Prefs.LAYOUT_GRID)
            updateModeButtons()
        }
        modeBubbleButton.setOnClickListener {
            Prefs.setLayoutMode(this, Prefs.LAYOUT_BUBBLE)
            updateModeButtons()
        }

        val widgetSwitch = findViewById<MaterialSwitch>(R.id.widgetPageSwitch)
        widgetSwitch.isChecked = Prefs.isWidgetPageEnabled(this)
        widgetSwitch.setOnCheckedChangeListener { _, isChecked ->
            Prefs.setWidgetPageEnabled(this, isChecked)
        }

        colsValue = findViewById(R.id.colsValue)
        rowsValue = findViewById(R.id.rowsValue)
        updateGridLabels()

        findViewById<MaterialButton>(R.id.colsMinus).setOnClickListener {
            Prefs.setGridColumns(this, Prefs.getGridColumns(this) - 1)
            updateGridLabels()
        }
        findViewById<MaterialButton>(R.id.colsPlus).setOnClickListener {
            Prefs.setGridColumns(this, Prefs.getGridColumns(this) + 1)
            updateGridLabels()
        }
        findViewById<MaterialButton>(R.id.rowsMinus).setOnClickListener {
            Prefs.setGridRows(this, Prefs.getGridRows(this) - 1)
            updateGridLabels()
        }
        findViewById<MaterialButton>(R.id.rowsPlus).setOnClickListener {
            Prefs.setGridRows(this, Prefs.getGridRows(this) + 1)
            updateGridLabels()
        }

        emptyHiddenText = findViewById(R.id.emptyHiddenText)
        hiddenAppsList = findViewById(R.id.hiddenAppsList)
        adapter = HiddenAppsAdapter(mutableListOf()) { item ->
            Prefs.unhideApp(this, item.componentKey)
            adapter.removeItem(item.componentKey)
            updateEmptyState()
        }
        hiddenAppsList.layoutManager = LinearLayoutManager(this)
        hiddenAppsList.adapter = adapter

        findViewById<MaterialButton>(R.id.resetOrderButton).setOnClickListener {
            Prefs.clearOrder(this)
            Toast.makeText(this, R.string.reset_order_done, Toast.LENGTH_SHORT).show()
        }

        loadHiddenApps()
    }

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }

    private fun updateGridLabels() {
        colsValue.text = Prefs.getGridColumns(this).toString()
        rowsValue.text = Prefs.getGridRows(this).toString()
    }

    private fun updateModeButtons() {
        val bubble = Prefs.isBubbleMode(this)
        modeGridButton.isSelected = !bubble
        modeBubbleButton.isSelected = bubble
        modeGridButton.alpha = if (bubble) 0.55f else 1f
        modeBubbleButton.alpha = if (bubble) 1f else 0.55f
    }

    private fun loadHiddenApps() {
        val hiddenKeys = Prefs.getHiddenApps(this)
        val customLabels = Prefs.getCustomLabels(this)
        if (hiddenKeys.isEmpty()) {
            adapter.replaceItems(emptyList())
            updateEmptyState()
            return
        }

        executor.execute {
            val pm = packageManager
            val queryIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val apps = pm.queryIntentActivities(queryIntent, 0)
                .mapNotNull { info ->
                    val pkg = info.activityInfo.packageName
                    val cls = info.activityInfo.name
                    val key = "$pkg/$cls"
                    if (key !in hiddenKeys) return@mapNotNull null
                    val defaultLabel = info.loadLabel(pm).toString()
                    val displayLabel = customLabels[key] ?: defaultLabel
                    val isSystem = (info.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    AppItem(
                        componentKey = key,
                        packageName = pkg,
                        className = cls,
                        label = displayLabel,
                        icon = IconPack.loadIcon(this, pm, info, defaultLabel),
                        isSystemApp = isSystem
                    )
                }
                .sortedBy { it.label.lowercase() }

            mainHandler.post {
                if (!isFinishing && !isDestroyed) {
                    adapter.replaceItems(apps)
                    updateEmptyState()
                }
            }
        }
    }

    private fun updateEmptyState() {
        val empty = adapter.itemCount == 0
        emptyHiddenText.visibility = if (empty) View.VISIBLE else View.GONE
        hiddenAppsList.visibility = if (empty) View.GONE else View.VISIBLE
    }

    private class HiddenAppsAdapter(
        private val items: MutableList<AppItem>,
        private val onRestore: (AppItem) -> Unit
    ) : RecyclerView.Adapter<HiddenAppsAdapter.ViewHolder>() {

        class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val icon: ImageView = view.findViewById(R.id.hiddenAppIcon)
            val label: TextView = view.findViewById(R.id.hiddenAppLabel)
            val restoreButton: MaterialButton = view.findViewById(R.id.restoreButton)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_hidden_app, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = items[position]
            holder.icon.setImageDrawable(item.icon)
            holder.label.text = item.label
            holder.restoreButton.setOnClickListener { onRestore(item) }
        }

        override fun getItemCount(): Int = items.size

        fun replaceItems(newItems: List<AppItem>) {
            items.clear()
            items.addAll(newItems)
            notifyDataSetChanged()
        }

        fun removeItem(componentKey: String) {
            val idx = items.indexOfFirst { it.componentKey == componentKey }
            if (idx >= 0) {
                items.removeAt(idx)
                notifyItemRemoved(idx)
            }
        }
    }
}
