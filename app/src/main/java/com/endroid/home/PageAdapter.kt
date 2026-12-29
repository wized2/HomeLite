package com.endroid.home

import android.content.Intent
import android.provider.AlarmClock
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator

class PageAdapter(
    private val onAppClick: (AppItem) -> Unit,
    private val onAppMenu: (View, AppItem) -> Unit,
    private val onOpenSettings: () -> Unit,
    private val onOrderChanged: (pageIndex: Int, pageKeys: List<String>) -> Unit,
    private val onPageEdgeNav: (delta: Int) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    var showWidgetPage: Boolean = true
    var columns: Int = Prefs.DEFAULT_COLUMNS
    var rows: Int = Prefs.DEFAULT_ROWS
    var basePadPx: Int = 4
    private var pages: List<List<AppItem>> = emptyList()

    fun setData(
        newPages: List<List<AppItem>>,
        showWidget: Boolean,
        cols: Int,
        rowCount: Int,
        padPx: Int
    ) {
        pages = newPages
        showWidgetPage = showWidget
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
            bindWidget(holder)
        } else if (holder is GridViewHolder) {
            bindGrid(holder, getAppPageIndex(position))
        }
    }

    private fun bindWidget(holder: WidgetViewHolder) {
        val card = holder.itemView.findViewById<View>(R.id.clockWidgetCard)
        val openClock = View.OnClickListener {
            val ctx = holder.itemView.context
            val intent = Intent(AlarmClock.ACTION_SHOW_ALARMS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            if (intent.resolveActivity(ctx.packageManager) != null) {
                runCatching { ctx.startActivity(intent) }
            }
        }
        card.setOnClickListener(openClock)
        card.setOnLongClickListener {
            onOpenSettings()
            true
        }
        holder.itemView.setOnLongClickListener {
            onOpenSettings()
            true
        }
        val keyListener = View.OnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                onPageEdgeNav(1)
                true
            } else if (event.action == KeyEvent.ACTION_UP && keyCode == KeyEvent.KEYCODE_MENU) {
                onOpenSettings()
                true
            } else {
                false
            }
        }
        card.setOnKeyListener(keyListener)
        holder.itemView.setOnKeyListener(keyListener)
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
    }
}
