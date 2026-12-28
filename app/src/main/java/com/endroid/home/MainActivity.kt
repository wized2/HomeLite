package com.endroid.home

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.PopupMenu
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var appGrid: RecyclerView
    private lateinit var adapter: AppAdapter
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        appGrid = findViewById(R.id.appGrid)
        adapter = AppAdapter(mutableListOf()) { app -> launchApp(app) }

        appGrid.layoutManager = GridLayoutManager(this, GRID_COLUMNS)
        appGrid.adapter = adapter
        appGrid.setHasFixedSize(true)

        val baseHorizontalPx = dpToPx(12)
        val baseVerticalPx = dpToPx(16)
        ViewCompat.setOnApplyWindowInsetsListener(appGrid) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(
                baseHorizontalPx + bars.left,
                baseVerticalPx + bars.top,
                baseHorizontalPx + bars.right,
                baseVerticalPx + bars.bottom
            )
            view.post { updateRowHeight() }
            insets
        }

        appGrid.post { updateRowHeight() }
        attachDragHelper()
        loadApps()
    }

    override fun onResume() {
        super.onResume()
        loadApps()
    }

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }

    private fun updateRowHeight() {
        val availableHeight = appGrid.height - appGrid.paddingTop - appGrid.paddingBottom
        if (availableHeight <= 0) return
        val verticalItemMargin = dpToPx(12) // 6dp top + 6dp bottom in item_app.xml
        val rowHeight = (availableHeight / GRID_ROWS) - verticalItemMargin
        adapter.rowHeightPx = rowHeight.coerceAtLeast(dpToPx(72))
    }

    private fun attachDragHelper() {
        val callback = object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT,
            0
        ) {
            private var dragMoved = false
            private var draggedPosition = RecyclerView.NO_POSITION

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val from = viewHolder.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) {
                    return false
                }
                if (from != to) {
                    dragMoved = true
                    draggedPosition = to
                    adapter.moveItem(from, to)
                }
                return true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                // Swipe disabled; drag-to-reorder only.
            }

            override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
                super.onSelectedChanged(viewHolder, actionState)
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && viewHolder != null) {
                    dragMoved = false
                    draggedPosition = viewHolder.bindingAdapterPosition
                    viewHolder.itemView.animate()
                        .scaleX(1.06f)
                        .scaleY(1.06f)
                        .alpha(0.92f)
                        .setDuration(120)
                        .start()
                }
            }

            override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, viewHolder)
                viewHolder.itemView.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(120)
                    .start()

                if (dragMoved) {
                    Prefs.saveOrder(this@MainActivity, adapter.currentKeys())
                } else {
                    val pos = if (draggedPosition != RecyclerView.NO_POSITION) {
                        draggedPosition
                    } else {
                        viewHolder.bindingAdapterPosition
                    }
                    val app = adapter.getItemAt(pos)
                    if (app != null) {
                        viewHolder.itemView.post {
                            showAppMenu(viewHolder.itemView, app)
                        }
                    }
                }
                dragMoved = false
                draggedPosition = RecyclerView.NO_POSITION
            }

            override fun isLongPressDragEnabled(): Boolean = true
        }
        ItemTouchHelper(callback).attachToRecyclerView(appGrid)
    }

    private fun showAppMenu(anchor: View, app: AppItem) {
        if (isFinishing || isDestroyed) return
        val popup = PopupMenu(this, anchor, Gravity.CENTER)
        val uninstallLabel = if (app.isSystemApp) R.string.action_disable else R.string.action_uninstall
        popup.menu.add(0, MENU_UNINSTALL, 0, uninstallLabel)
        popup.menu.add(0, MENU_APP_INFO, 1, R.string.action_app_info)
        popup.menu.add(0, MENU_HIDE, 2, R.string.action_hide)
        popup.menu.add(0, MENU_SETTINGS, 3, R.string.action_settings)

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_UNINSTALL -> {
                    if (app.isSystemApp) {
                        openAppInfo(app.packageName)
                    } else {
                        uninstallApp(app.packageName)
                    }
                    true
                }
                MENU_APP_INFO -> {
                    openAppInfo(app.packageName)
                    true
                }
                MENU_HIDE -> {
                    Prefs.hideApp(this, app.componentKey)
                    adapter.removeItem(app.componentKey)
                    true
                }
                MENU_SETTINGS -> {
                    startActivity(Intent(this, SettingsActivity::class.java))
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    private fun uninstallApp(packageName: String) {
        val intent = Intent(Intent.ACTION_DELETE).apply {
            data = Uri.parse("package:$packageName")
        }
        runCatching { startActivity(intent) }
    }

    private fun openAppInfo(packageName: String) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$packageName")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        runCatching { startActivity(intent) }
    }

    private fun loadApps() {
        val savedOrder = Prefs.loadOrder(this)
        val hiddenApps = Prefs.getHiddenApps(this)
        executor.execute {
            val pm = packageManager
            val queryIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolved = pm.queryIntentActivities(queryIntent, 0)
            val apps = resolved
                .filter { info ->
                    val pkg = info.activityInfo.packageName
                    val cls = info.activityInfo.name
                    pkg != packageName && "$pkg/$cls" !in hiddenApps
                }
                .map { info ->
                    val pkg = info.activityInfo.packageName
                    val cls = info.activityInfo.name
                    val label = info.loadLabel(pm).toString()
                    val isSystem = (info.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    AppItem(
                        componentKey = "$pkg/$cls",
                        packageName = pkg,
                        className = cls,
                        label = label,
                        icon = IconPack.loadIcon(this, pm, info, label),
                        isSystemApp = isSystem
                    )
                }

            val orderIndex = savedOrder.withIndex().associate { (index, key) -> key to index }
            val sorted = apps.sortedWith(
                compareBy<AppItem> { orderIndex[it.componentKey] ?: Int.MAX_VALUE }
                    .thenBy { it.label.lowercase() }
            )

            mainHandler.post {
                if (!isFinishing && !isDestroyed) {
                    adapter.replaceItems(sorted)
                }
            }
        }
    }

    private fun launchApp(app: AppItem) {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            component = ComponentName(app.packageName, app.className)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        }
        runCatching { startActivity(intent) }
    }

    private fun dpToPx(dp: Int): Int =
        (dp * resources.displayMetrics.density).toInt()

    companion object {
        private const val GRID_COLUMNS = 2
        private const val GRID_ROWS = 6
        private const val MENU_UNINSTALL = 1
        private const val MENU_APP_INFO = 2
        private const val MENU_HIDE = 3
        private const val MENU_SETTINGS = 4
    }
}
