package com.endroid.home

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.provider.AlarmClock
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextClock
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator

class PageAdapter(
    private val appWidgetHost: AppWidgetHost,
    private val appWidgetManager: AppWidgetManager,
    private val onAppClick: (AppItem) -> Unit,
    private val onAppMenu: (View, AppItem) -> Unit,
    private val onOpenSettings: () -> Unit,
    private val onAddWidget: () -> Unit,
    private val onRemoveHostedWidget: (Int) -> Unit,
    private val onToggleClockWidget: (Boolean) -> Unit,
    private val onOrderChanged: (pageIndex: Int, pageKeys: List<String>) -> Unit,
    private val onPageEdgeNav: (delta: Int) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    var showWidgetPage: Boolean = true
    var showClockWidget: Boolean = true
    var hostedWidgetIds: List<Int> = emptyList()
    var columns: Int = Prefs.DEFAULT_COLUMNS
    var rows: Int = Prefs.DEFAULT_ROWS
    var basePadPx: Int = 4
    private var pages: List<List<AppItem>> = emptyList()

    fun setData(
        newPages: List<List<AppItem>>,
        showWidget: Boolean,
        clockVisible: Boolean,
        widgetIds: List<Int>,
        cols: Int,
        rowCount: Int,
        padPx: Int
    ) {
        pages = newPages
        showWidgetPage = showWidget
        showClockWidget = clockVisible
        hostedWidgetIds = widgetIds
        columns = cols
        rows = rowCount
        basePadPx = padPx
        notifyDataSetChanged()
    }

    fun updatePage(pageIndex: Int, newItems: List<AppItem>) {
        if (pageIndex in pages.indices) {
            pages = pages.mapIndexed { idx, list -> if (idx == pageIndex) newItems else list }
        }
    }

    override fun getItemViewType(position: Int): Int =
        if (showWidgetPage && position == 0) VIEW_WIDGET else VIEW_GRID

    override fun getItemCount(): Int {
        val widgetCount = if (showWidgetPage) 1 else 0
        return widgetCount + pages.size
    }

    fun getAppPageIndex(adapterPosition: Int): Int =
        if (showWidgetPage) adapterPosition - 1 else adapterPosition

    fun getPageCount(): Int = itemCount

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == VIEW_WIDGET) {
            WidgetViewHolder(inflater.inflate(R.layout.item_widget_page, parent, false))
        } else {
            GridViewHolder(inflater.inflate(R.layout.item_grid_page, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (holder is WidgetViewHolder) {
            bindWidgetPage(holder)
        } else if (holder is GridViewHolder) {
            bindGrid(holder, getAppPageIndex(position))
        }
    }

    private fun bindWidgetPage(holder: WidgetViewHolder) {
        val ctx = holder.itemView.context
        val root = holder.itemView.findViewById<LinearLayout>(R.id.widgetPageRoot)
        val card = holder.itemView.findViewById<LinearLayout>(R.id.clockWidgetCard)
        val timeView = holder.itemView.findViewById<TextClock>(R.id.widgetClockTime)
        val amPmView = holder.itemView.findViewById<TextClock>(R.id.widgetClockAmPm)
        val dateView = holder.itemView.findViewById<TextClock>(R.id.widgetClockDate)
        val hostedContainer = holder.itemView.findViewById<LinearLayout>(R.id.hostedWidgetsContainer)
        val addHint = holder.itemView.findViewById<TextView>(R.id.addWidgetHint)

        // Built-in M3 Clock widget (removable)
        card.visibility = if (showClockWidget) View.VISIBLE else View.GONE

        // Responsive M3 typography & surface radius for 240x320 up to full phones
        holder.itemView.post {
            val w = holder.itemView.width
            val h = holder.itemView.height
            if (w <= 0 || h <= 0) return@post

            val density = holder.itemView.resources.displayMetrics.density
            val sidePad = (w * 0.045f).toInt().coerceIn((6 * density).toInt(), (20 * density).toInt())
            val vertPad = (h * 0.03f).toInt().coerceIn((8 * density).toInt(), (20 * density).toInt())
            root.setPadding(sidePad, vertPad, sidePad, vertPad)

            val cardW = (w - sidePad * 2).coerceAtLeast(100)
            val timePx = minOf(cardW * 0.25f, h * 0.17f).coerceIn(28f * density, 76f * density)
            timeView.setTextSize(TypedValue.COMPLEX_UNIT_PX, timePx)
            amPmView.setTextSize(TypedValue.COMPLEX_UNIT_PX, (timePx * 0.24f).coerceIn(9f * density, 18f * density))
            dateView.setTextSize(TypedValue.COMPLEX_UNIT_PX, (timePx * 0.26f).coerceIn(10f * density, 17f * density))

            val cardPadV = (timePx * 0.34f).toInt().coerceIn((10 * density).toInt(), (28 * density).toInt())
            val cardPadH = (timePx * 0.30f).toInt().coerceIn((10 * density).toInt(), (24 * density).toInt())
            card.setPadding(cardPadH, cardPadV, cardPadH, cardPadV)

            val radius = (cardW * 0.12f).coerceIn(18f * density, 32f * density)
            card.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radius
                setColor(0xC2182032.toInt())
                setStroke((1 * density).toInt().coerceAtLeast(1), 0x38A8C7FA)
            }
        }

        // Clock interactions
        card.setOnClickListener {
            val intent = Intent(AlarmClock.ACTION_SHOW_ALARMS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            if (intent.resolveActivity(ctx.packageManager) != null) {
                runCatching { ctx.startActivity(intent) }
            }
        }
        card.setOnLongClickListener {
            showWidgetPageMenu(card, hostedWidgetId = null, isClockCard = true)
            true
        }

        // Hosted Android AppWidgets
        hostedContainer.removeAllViews()
        val density = ctx.resources.displayMetrics.density
        val gapPx = (8 * density).toInt()
        for (widgetId in hostedWidgetIds) {
            val info = appWidgetManager.getAppWidgetInfo(widgetId) ?: continue
            val hostView = runCatching {
                appWidgetHost.createView(ctx, widgetId, info)
            }.getOrNull() ?: continue
            hostView.setAppWidget(widgetId, info)

            val wrapper = FrameLayout(ctx).apply {
                val lp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    info.minHeight.coerceAtLeast((64 * density).toInt())
                )
                lp.topMargin = gapPx
                layoutParams = lp
            }
            wrapper.addView(
                hostView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            // Long-press remove/manage menu on a small subtle handle badge in top-right
            val manageBadge = TextView(ctx).apply {
                text = "⋮"
                textSize = 14f
                setTextColor(0xCCFFFFFF.toInt())
                gravity = Gravity.CENTER
                val size = (24 * density).toInt()
                val lp = FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.END)
                lp.topMargin = (2 * density).toInt()
                lp.marginEnd = (2 * density).toInt()
                layoutParams = lp
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0x66000000)
                }
                setOnClickListener {
                    showWidgetPageMenu(this, hostedWidgetId = widgetId, isClockCard = false)
                }
            }
            wrapper.addView(manageBadge)
            hostedContainer.addView(wrapper)
        }

        // Show "+ Add widget" chip when empty (or always clickable on long-press)
        addHint.visibility = if (!showClockWidget && hostedWidgetIds.isEmpty()) View.VISIBLE else View.GONE
        addHint.setOnClickListener { onAddWidget() }

        root.setOnLongClickListener {
            showWidgetPageMenu(root, hostedWidgetId = null, isClockCard = false)
            true
        }

        val keyListener = View.OnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                onPageEdgeNav(1)
                true
            } else if (event.action == KeyEvent.ACTION_UP && keyCode == KeyEvent.KEYCODE_MENU) {
                showWidgetPageMenu(if (showClockWidget) card else root, null, showClockWidget)
                true
            } else {
                false
            }
        }
        card.setOnKeyListener(keyListener)
        addHint.setOnKeyListener(keyListener)
        root.setOnKeyListener(keyListener)
    }

    private fun showWidgetPageMenu(anchor: View, hostedWidgetId: Int?, isClockCard: Boolean) {
        val ctx = anchor.context
        val popup = PopupMenu(ctx, anchor, Gravity.CENTER)
        popup.menu.add(0, MENU_ADD_WIDGET, 0, R.string.action_add_widget)
        if (hostedWidgetId != null) {
            popup.menu.add(0, MENU_REMOVE_HOSTED, 1, R.string.action_remove_widget)
        }
        if (isClockCard && showClockWidget) {
            popup.menu.add(0, MENU_REMOVE_CLOCK, 2, R.string.action_remove_clock)
        } else if (!showClockWidget) {
            popup.menu.add(0, MENU_SHOW_CLOCK, 2, R.string.action_show_clock)
        }
        popup.menu.add(0, MENU_SETTINGS, 3, R.string.action_settings)

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_ADD_WIDGET -> {
                    onAddWidget()
                    true
                }
                MENU_REMOVE_HOSTED -> {
                    if (hostedWidgetId != null) onRemoveHostedWidget(hostedWidgetId)
                    true
                }
                MENU_REMOVE_CLOCK -> {
                    onToggleClockWidget(false)
                    true
                }
                MENU_SHOW_CLOCK -> {
                    onToggleClockWidget(true)
                    true
                }
                MENU_SETTINGS -> {
                    onOpenSettings()
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    private fun bindGrid(holder: GridViewHolder, pageIndex: Int) {
        val grid = holder.grid
        val pageApps = pages.getOrNull(pageIndex).orEmpty().toMutableList()
        grid.setPadding(basePadPx, basePadPx, basePadPx, basePadPx)

        val adapter = AppAdapter(
            items = pageApps,
            onAppClick = onAppClick,
            onAppMenu = onAppMenu
        )
        val lm = GridLayoutManager(grid.context, columns)
        grid.layoutManager = lm
        grid.adapter = adapter
        grid.setHasFixedSize(true)
        (grid.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false

        grid.post {
            val innerWidth = grid.width - grid.paddingLeft - grid.paddingRight
            val innerHeight = grid.height - grid.paddingTop - grid.paddingBottom
            if (innerWidth <= 0 || innerHeight <= 0) return@post

            val density = grid.resources.displayMetrics.density
            val scaledDensity = grid.resources.displayMetrics.scaledDensity
            val dp = { v: Int -> (v * density).toInt() }
            val sp = { v: Float -> v * scaledDensity }

            val cellWidth = innerWidth / columns
            val cellHeight = innerHeight / rows
            val minCell = minOf(cellWidth, cellHeight)

            val marginPx = (minCell * 0.03f).toInt().coerceIn(1, dp(5))
            val tileWidth = (cellWidth - marginPx * 2).coerceAtLeast(16)
            val tileHeight = (cellHeight - marginPx * 2).coerceAtLeast(16)
            val minTile = minOf(tileWidth, tileHeight)

            val paddingPx = (minTile * 0.06f).toInt().coerceIn(1, dp(8))
            val showLabel = tileHeight >= dp(34) && tileWidth >= dp(40)

            val labelTextSizePx = if (showLabel) {
                (minTile * 0.17f).coerceIn(sp(8f), sp(15f))
            } else {
                0f
            }
            val labelTopMarginPx = if (showLabel) {
                (tileHeight * 0.03f).toInt().coerceIn(1, dp(5))
            } else {
                0f.toInt()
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

        holder.attachDragHelper(
            onMove = { from, to -> adapter.moveItem(from, to) },
            onDragFinished = { moved, pos, itemView ->
                if (moved) {
                    onOrderChanged(pageIndex, adapter.currentKeys())
                } else {
                    val app = adapter.getItemAt(pos)
                    if (app != null) {
                        itemView.post { onAppMenu(itemView, app) }
                    }
                }
            }
        )
    }

    class WidgetViewHolder(view: View) : RecyclerView.ViewHolder(view)

    class GridViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val grid: RecyclerView = view as RecyclerView
        private var touchHelper: ItemTouchHelper? = null

        fun attachDragHelper(
            onMove: (from: Int, to: Int) -> Unit,
            onDragFinished: (moved: Boolean, pos: Int, view: View) -> Unit
        ) {
            touchHelper?.attachToRecyclerView(null)
            val callback = object : ItemTouchHelper.SimpleCallback(
                ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT,
                0
            ) {
                private var dragMoved = false
                private var draggedPos = RecyclerView.NO_POSITION

                override fun onMove(
                    recyclerView: RecyclerView,
                    viewHolder: RecyclerView.ViewHolder,
                    target: RecyclerView.ViewHolder
                ): Boolean {
                    val from = viewHolder.bindingAdapterPosition
                    val to = target.bindingAdapterPosition
                    if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false
                    if (from != to) {
                        dragMoved = true
                        draggedPos = to
                        onMove(from, to)
                    }
                    return true
                }

                override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}

                override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
                    super.onSelectedChanged(viewHolder, actionState)
                    if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && viewHolder != null) {
                        dragMoved = false
                        draggedPos = viewHolder.bindingAdapterPosition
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
                    val pos = if (draggedPos != RecyclerView.NO_POSITION) draggedPos else viewHolder.bindingAdapterPosition
                    onDragFinished(dragMoved, pos, viewHolder.itemView)
                    dragMoved = false
                    draggedPos = RecyclerView.NO_POSITION
                }

                override fun isLongPressDragEnabled(): Boolean = true
            }
            touchHelper = ItemTouchHelper(callback).also { it.attachToRecyclerView(grid) }
        }
    }

    companion object {
        private const val VIEW_WIDGET = 0
        private const val VIEW_GRID = 1
        private const val MENU_ADD_WIDGET = 10
        private const val MENU_REMOVE_HOSTED = 11
        private const val MENU_REMOVE_CLOCK = 12
        private const val MENU_SHOW_CLOCK = 13
        private const val MENU_SETTINGS = 14
    }
}
