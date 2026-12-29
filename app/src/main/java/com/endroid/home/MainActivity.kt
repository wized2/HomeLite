package com.endroid.home

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var pagerView: RecyclerView
    private lateinit var pageDots: LinearLayout
    private lateinit var bubbleView: BubbleLauncherView
    private lateinit var menuAnchor: View
    private lateinit var pagerLayoutManager: LinearLayoutManager
    private lateinit var pageAdapter: PageAdapter
    private lateinit var appWidgetManager: AppWidgetManager
    private lateinit var appWidgetHost: AppWidgetHost
    private val snapHelper = PagerSnapHelper()
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var currentColumns = Prefs.DEFAULT_COLUMNS
    private var currentRows = Prefs.DEFAULT_ROWS
    private var isBubbleMode = false
    private var showWidgetPage = true
    private var showClockWidget = true
    private var hostedWidgetIds: List<Int> = emptyList()
    private var currentPage = 0
    private var allApps: List<AppItem> = emptyList()
    private var pageChunks: MutableList<List<AppItem>> = mutableListOf()
    private var insetTopPx = 0
    private var insetBottomPx = 0
    private var insetLeftPx = 0
    private var insetRightPx = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        appWidgetManager = AppWidgetManager.getInstance(this)
        appWidgetHost = AppWidgetHost(this, APPWIDGET_HOST_ID)

        currentColumns = Prefs.getGridColumns(this)
        currentRows = Prefs.getGridRows(this)
        isBubbleMode = Prefs.isBubbleMode(this)
        showWidgetPage = Prefs.isWidgetPageEnabled(this)
        showClockWidget = Prefs.isClockWidgetVisible(this)
        hostedWidgetIds = Prefs.getHostedWidgetIds(this)

        pagerView = findViewById(R.id.pagerView)
        pageDots = findViewById(R.id.pageDots)
        bubbleView = findViewById(R.id.bubbleView)
        menuAnchor = findViewById(R.id.menuAnchor)

        pagerLayoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        pagerView.layoutManager = pagerLayoutManager
        snapHelper.attachToRecyclerView(pagerView)

        pageAdapter = PageAdapter(
            appWidgetHost = appWidgetHost,
            appWidgetManager = appWidgetManager,
            onAppClick = { app -> launchApp(app) },
            onAppMenu = { anchor, app -> showAppMenu(anchor, app) },
            onOpenSettings = { startActivity(Intent(this, SettingsActivity::class.java)) },
            onAddWidget = { startPickWidget() },
            onRemoveHostedWidget = { id -> removeHostedWidget(id) },
            onToggleClockWidget = { visible ->
                showClockWidget = visible
                Prefs.setClockWidgetVisible(this, visible)
                refreshPages()
            },
            onOrderChanged = { pageIdx, newPageKeys -> handlePageOrderChanged(pageIdx, newPageKeys) },
            onPageEdgeNav = { delta -> scrollToPage(currentPage + delta) }
        )
        pagerView.adapter = pageAdapter

        pagerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    val snapView = snapHelper.findSnapView(pagerLayoutManager) ?: return
                    val pos = pagerLayoutManager.getPosition(snapView)
                    if (pos != RecyclerView.NO_POSITION && pos != currentPage) {
                        currentPage = pos
                        renderPageDots()
                    }
                }
            }
        })

        bubbleView.onAppClick = { app -> launchApp(app) }
        bubbleView.onAppLongPress = { app, sx, sy ->
            menuAnchor.translationX = sx
            menuAnchor.translationY = sy
            showAppMenu(menuAnchor, app)
        }

        val root = findViewById<View>(R.id.launcherRoot)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            insetTopPx = if (bars.top > 0) bars.top else getStatusBarHeightFallback()
            insetBottomPx = bars.bottom
            insetLeftPx = bars.left
            insetRightPx = bars.right
            applyInsets()
            insets
        }

        insetTopPx = getStatusBarHeightFallback()
        applyInsets()
        applyLayoutMode()
    }

    override fun onStart() {
        super.onStart()
        runCatching { appWidgetHost.startListening() }
    }

    override fun onStop() {
        runCatching { appWidgetHost.stopListening() }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        val newBubble = Prefs.isBubbleMode(this)
        currentColumns = Prefs.getGridColumns(this)
        currentRows = Prefs.getGridRows(this)
        showWidgetPage = Prefs.isWidgetPageEnabled(this)
        showClockWidget = Prefs.isClockWidgetVisible(this)
        hostedWidgetIds = Prefs.getHostedWidgetIds(this)

        if (newBubble != isBubbleMode) {
            isBubbleMode = newBubble
            applyLayoutMode()
        }
        loadApps()
    }

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun startPickWidget() {
        val appWidgetId = appWidgetHost.allocateAppWidgetId()
        val pickIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_PICK).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        }
        runCatching { startActivityForResult(pickIntent, REQUEST_PICK_APPWIDGET) }
            .onFailure { runCatching { appWidgetHost.deleteAppWidgetId(appWidgetId) } }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val appWidgetId = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (requestCode == REQUEST_PICK_APPWIDGET) {
            if (resultCode == Activity.RESULT_OK && appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                val info = appWidgetManager.getAppWidgetInfo(appWidgetId)
                if (info?.configure != null) {
                    val cfgIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).apply {
                        component = info.configure
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                    }
                    runCatching { startActivityForResult(cfgIntent, REQUEST_CREATE_APPWIDGET) }
                        .onFailure { finishAddWidget(appWidgetId) }
                } else {
                    finishAddWidget(appWidgetId)
                }
            } else if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                runCatching { appWidgetHost.deleteAppWidgetId(appWidgetId) }
            }
        } else if (requestCode == REQUEST_CREATE_APPWIDGET) {
            if (resultCode == Activity.RESULT_OK && appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                finishAddWidget(appWidgetId)
            } else if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                runCatching { appWidgetHost.deleteAppWidgetId(appWidgetId) }
            }
        }
    }

    private fun finishAddWidget(appWidgetId: Int) {
        Prefs.addHostedWidgetId(this, appWidgetId)
        hostedWidgetIds = Prefs.getHostedWidgetIds(this)
        if (!showWidgetPage) {
            showWidgetPage = true
            Prefs.setWidgetPageEnabled(this, true)
        }
        currentPage = 0
        refreshPages()
    }

    private fun removeHostedWidget(appWidgetId: Int) {
        runCatching { appWidgetHost.deleteAppWidgetId(appWidgetId) }
        Prefs.removeHostedWidgetId(this, appWidgetId)
        hostedWidgetIds = Prefs.getHostedWidgetIds(this)
        refreshPages()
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
                val parentGrid = focused?.parent as? RecyclerView
                val holder = if (parentGrid != null && focused != null) {
                    parentGrid.findContainingViewHolder(focused)
                } else {
                    null
                }
                val appAdapter = parentGrid?.adapter as? AppAdapter
                val app = holder?.bindingAdapterPosition?.let { appAdapter?.getItemAt(it) }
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

    private fun getStatusBarHeightFallback(): Int {
        val resId = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) resources.getDimensionPixelSize(resId) else dpToPx(20)
    }

    private fun applyInsets() {
        val dotsSpace = if (pageAdapter.getPageCount() > 1) dpToPx(14) else 0
        pagerView.setPadding(insetLeftPx, insetTopPx, insetRightPx, insetBottomPx + dotsSpace)
        val lp = pageDots.layoutParams as? android.widget.FrameLayout.LayoutParams
        if (lp != null) {
            lp.bottomMargin = insetBottomPx + dpToPx(4)
            pageDots.layoutParams = lp
        }
        bubbleView.setPadding(insetLeftPx, insetTopPx, insetRightPx, insetBottomPx)
    }

    private fun applyLayoutMode() {
        if (isBubbleMode) {
            pagerView.visibility = View.GONE
            pageDots.visibility = View.GONE
            bubbleView.visibility = View.VISIBLE
            bubbleView.requestFocus()
        } else {
            bubbleView.visibility = View.GONE
            pagerView.visibility = View.VISIBLE
            pageDots.visibility = View.VISIBLE
        }
    }

    private fun scrollToPage(index: Int) {
        val maxPage = (pageAdapter.getPageCount() - 1).coerceAtLeast(0)
        val target = index.coerceIn(0, maxPage)
        currentPage = target
        pagerView.smoothScrollToPosition(target)
        pagerView.postDelayed({
            val holder = pagerView.findViewHolderForAdapterPosition(target)
            if (holder is PageAdapter.GridViewHolder) {
                holder.grid.getChildAt(0)?.requestFocus()
            } else {
                holder?.itemView?.findViewById<View>(R.id.clockWidgetCard)?.requestFocus()
            }
        }, 180)
        renderPageDots()
    }

    private fun renderPageDots() {
        pageDots.removeAllViews()
        val total = pageAdapter.getPageCount()
        if (total <= 1 || isBubbleMode) {
            pageDots.visibility = View.GONE
            return
        }
        pageDots.visibility = View.VISIBLE
        val size = dpToPx(5)
        val gap = dpToPx(5)
        for (i in 0 until total) {
            val dot = View(this)
            val lp = LinearLayout.LayoutParams(size, size)
            if (i > 0) lp.marginStart = gap
            dot.layoutParams = lp
            dot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (i == currentPage) 0xFFFFFFFF.toInt() else 0x66FFFFFF)
            }
            dot.setOnClickListener { scrollToPage(i) }
            pageDots.addView(dot)
        }
    }

    private fun handlePageOrderChanged(pageIndex: Int, newPageKeys: List<String>) {
        val byKey = allApps.associateBy { it.componentKey }
        val updatedPage = newPageKeys.mapNotNull { byKey[it] }
        val updatedChunks = pageChunks.mapIndexed { idx, chunk ->
            if (idx == pageIndex) updatedPage else chunk
        }
        val flattened = updatedChunks.flatten()
        allApps = flattened
        pageChunks = updatedChunks.toMutableList()
        pageAdapter.updatePage(pageIndex, updatedPage)
        Prefs.saveOrder(this, flattened.map { it.componentKey })
    }

    private fun refreshPages() {
        pageAdapter.setData(
            newPages = pageChunks,
            showWidget = showWidgetPage,
            clockVisible = showClockWidget,
            widgetIds = hostedWidgetIds,
            cols = currentColumns,
            rowCount = currentRows,
            padPx = computeBasePaddingPx()
        )
        val maxPage = (pageAdapter.getPageCount() - 1).coerceAtLeast(0)
        if (currentPage > maxPage) currentPage = maxPage
        pagerView.scrollToPosition(currentPage)
        applyInsets()
        renderPageDots()
    }

    private fun showAppMenu(anchor: View, app: AppItem) {
        if (isFinishing || isDestroyed) return
        val popup = PopupMenu(this, anchor, Gravity.CENTER)
        val uninstallLabel = if (app.isSystemApp) R.string.action_disable else R.string.action_uninstall
        popup.menu.add(0, MENU_RENAME, 0, R.string.action_rename)
        popup.menu.add(0, MENU_UNINSTALL, 1, uninstallLabel)
        popup.menu.add(0, MENU_APP_INFO, 2, R.string.action_app_info)
        popup.menu.add(0, MENU_HIDE, 3, R.string.action_hide)
        popup.menu.add(0, MENU_SETTINGS, 4, R.string.action_settings)

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_RENAME -> {
                    showRenameDialog(app)
                    true
                }
                MENU_UNINSTALL -> {
                    if (app.isSystemApp) openAppInfo(app.packageName) else uninstallApp(app.packageName)
                    true
                }
                MENU_APP_INFO -> {
                    openAppInfo(app.packageName)
                    true
                }
                MENU_HIDE -> {
                    Prefs.hideApp(this, app.componentKey)
                    loadApps()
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

    private fun showRenameDialog(app: AppItem) {
        if (isFinishing || isDestroyed) return
        val input = EditText(this).apply {
            hint = getString(R.string.rename_hint)
            setText(app.label)
            setSelection(text.length)
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.action_rename)
            .setView(input)
            .setPositiveButton(R.string.rename_save) { _, _ ->
                Prefs.setCustomLabel(this, app.componentKey, input.text.toString())
                loadApps()
            }
            .setNeutralButton(R.string.rename_reset) { _, _ ->
                Prefs.setCustomLabel(this, app.componentKey, null)
                loadApps()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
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

    private fun computeBasePaddingPx(): Int {
        val minDim = minOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        return when {
            minDim <= 260 -> 2
            minDim <= 360 -> 4
            else -> dpToPx(6)
        }
    }

    private fun loadApps() {
        val savedOrder = Prefs.loadOrder(this)
        val hiddenApps = Prefs.getHiddenApps(this)
        val customLabels = Prefs.getCustomLabels(this)
        val cols = currentColumns
        val rows = currentRows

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
                    val key = "$pkg/$cls"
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

            val orderIndex = savedOrder.withIndex().associate { (index, key) -> key to index }
            val sorted = apps.sortedWith(
                compareBy<AppItem> { orderIndex[it.componentKey] ?: Int.MAX_VALUE }
                    .thenBy { it.label.lowercase() }
            )

            val perPage = (cols * rows).coerceAtLeast(1)
            val chunks = if (sorted.isEmpty()) emptyList() else sorted.chunked(perPage)

            mainHandler.post {
                if (!isFinishing && !isDestroyed) {
                    allApps = sorted
                    pageChunks = chunks.toMutableList()
                    refreshPages()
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

    companion object {
        private const val APPWIDGET_HOST_ID = 1024
        private const val REQUEST_PICK_APPWIDGET = 2001
        private const val REQUEST_CREATE_APPWIDGET = 2002
        private const val MENU_RENAME = 0
        private const val MENU_UNINSTALL = 1
        private const val MENU_APP_INFO = 2
        private const val MENU_HIDE = 3
        private const val MENU_SETTINGS = 4
    }
}
