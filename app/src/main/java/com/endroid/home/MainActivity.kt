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
import android.view.KeyEvent
import android.view.View
import android.widget.PopupMenu
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var appGrid: RecyclerView
    private lateinit var bubbleView: BubbleLauncherView
    private lateinit var menuAnchor: View
    private lateinit var adapter: AppAdapter
    private lateinit var layoutManager: GridLayoutManager
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var currentColumns = Prefs.DEFAULT_COLUMNS
    private var currentRows = Prefs.DEFAULT_ROWS
    private var isBubbleMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        currentColumns = Prefs.getGridColumns(this)
        currentRows = Prefs.getGridRows(this)
        isBubbleMode = Prefs.isBubbleMode(this)

        appGrid = findViewById(R.id.appGrid)
        bubbleView = findViewById(R.id.bubbleView)
        menuAnchor = findViewById(R.id.menuAnchor)

        adapter = AppAdapter(
            items = mutableListOf(),
            onAppClick = { app -> launchApp(app) },
            onAppMenu = { anchor, app -> showAppMenu(anchor, app) }
        )

        layoutManager = GridLayoutManager(this, currentColumns)
        appGrid.layoutManager = layoutManager
        appGrid.adapter = adapter
        appGrid.setHasFixedSize(true)
        (appGrid.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false

        bubbleView.onAppClick = { app -> launchApp(app) }
        bubbleView.onAppLongPress = { app, sx, sy ->
            menuAnchor.translationX = sx
            menuAnchor.translationY = sy
            showAppMenu(menuAnchor, app)
        }

        val root = findViewById<View>(R.id.launcherRoot)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val basePad = computeBasePaddingPx(view.width, view.height)
            appGrid.setPadding(
                basePad + bars.left,
                basePad + bars.top,
                basePad + bars.right,
                basePad + bars.bottom
            )
            bubbleView.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            appGrid.post { updateTileMetrics() }
            insets
        }

        appGrid.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if ((right - left) != (oldRight - oldLeft) || (bottom - top) != (oldBottom - oldTop)) {
                updateTileMetrics()
            }
        }

        applyLayoutMode()
        appGrid.post { updateTileMetrics() }
        attachDragHelper()
        loadApps()
    }

    override fun onResume() {
        super.onResume()
        val newBubble = Prefs.isBubbleMode(this)
        val newColumns = Prefs.getGridColumns(this)
        val newRows = Prefs.getGridRows(this)

        if (newBubble != isBubbleMode) {
            isBubbleMode = newBubble
            applyLayoutMode()
        }
        if (newColumns != currentColumns || newRows != currentRows) {
            currentColumns = newColumns
            currentRows = newRows
            layoutManager.spanCount = currentColumns
            updateTileMetrics()
        }
        loadApps()
    }

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (isBubbleMode) {
                val target = bubbleView.getFocusedAppAndPos()
                if (target != null) {
                    menuAnchor.translationX = target.second
                    menuAnchor.translationY = target.third
                    showAppMenu(menuAnchor, target.first)
                } else {
                    startActivity(Intent(this, SettingsActivity::class.java))
                }
            } else {
                val focused = currentFocus
                val holder = focused?.let { appGrid.findContainingViewHolder(it) }
                val app = holder?.bindingAdapterPosition?.let { adapter.getItemAt(it) }
                if (focused != null && app != null) {
                    showAppMenu(focused, app)
                } else {
                    startActivity(Intent(this, SettingsActivity::class.java))
                }
            }
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun applyLayoutMode() {
        if (isBubbleMode) {
            appGrid.visibility = View.GONE
            bubbleView.visibility = View.VISIBLE
            bubbleView.requestFocus()
        } else {
            bubbleView.visibility = View.GONE
            appGrid.visibility = View.VISIBLE
            appGrid.post { updateTileMetrics() }
        }
    }

    private fun computeBasePaddingPx(width: Int, height: Int): Int {
        val minDim = minOf(
            if (width > 0) width else resources.displayMetrics.widthPixels,
            if (height > 0) height else resources.displayMetrics.heightPixels
        )
        return when {
            minDim <= 260 -> 2
            minDim <= 360 -> 4
            else -> dpToPx(8)
        }
    }

    private fun updateTileMetrics() {
        val innerWidth = appGrid.width - appGrid.paddingLeft - appGrid.paddingRight
        val innerHeight = appGrid.height - appGrid.paddingTop - appGrid.paddingBottom
        if (innerWidth <= 0 || innerHeight <= 0) return

        val cellWidth = innerWidth / currentColumns
        val cellHeight = innerHeight / currentRows
        val minCell = minOf(cellWidth, cellHeight)

        val marginPx = (minCell * 0.04f).toInt().coerceIn(1, dpToPx(6))
        val tileWidth = (cellWidth - marginPx * 2).coerceAtLeast(16)
        val tileHeight = (cellHeight - marginPx * 2).coerceAtLeast(16)
        val minTile = minOf(tileWidth, tileHeight)

        val paddingPx = (minTile * 0.08f).toInt().coerceIn(1, dpToPx(10))
        val showLabel = tileHeight >= dpToPx(34) && tileWidth >= dpToPx(42)

        val labelTextSizePx = if (showLabel) {
            (minTile * 0.17f).coerceIn(spToPx(8f), spToPx(15f))
        } else {
            0f
        }
        val labelTopMarginPx = if (showLabel) {
            (tileHeight * 0.04f).toInt().coerceIn(1, dpToPx(6))
        } else {
            0
        }
        val reservedLabelHeight = if (showLabel) {
            (labelTextSizePx * 1.25f).toInt() + labelTopMarginPx
        } else {
            0
        }

        val maxIconW = tileWidth - paddingPx * 2
        val maxIconH = tileHeight - paddingPx * 2 - reservedLabelHeight
        val iconSizePx = minOf(maxIconW, maxIconH).coerceAtLeast(12)

        adapter.metrics = AppAdapter.TileMetrics(
            rowHeightPx = tileHeight,
            iconSizePx = iconSizePx,
            marginPx = marginPx,
            paddingPx = paddingPx,
            labelTopMarginPx = labelTopMarginPx,
            labelTextSizePx = labelTextSizePx,
            showLabel = showLabel
        )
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
                    viewHolder.itemView.scaleX = 1.05f
                    viewHolder.itemView.scaleY = 1.05f
                    viewHolder.itemView.alpha = 0.9f
                }
            }

            override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, viewHolder)
                viewHolder.itemView.scaleX = 1f
                viewHolder.itemView.scaleY = 1f
                viewHolder.itemView.alpha = 1f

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
                    bubbleView.removeApp(app.componentKey)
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
                    bubbleView.setApps(sorted)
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

    private fun spToPx(sp: Float): Float =
        sp * resources.displayMetrics.scaledDensity

    companion object {
        private const val MENU_UNINSTALL = 1
        private const val MENU_APP_INFO = 2
        private const val MENU_HIDE = 3
        private const val MENU_SETTINGS = 4
    }
}
