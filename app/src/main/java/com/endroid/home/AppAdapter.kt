package com.endroid.home

import android.util.TypedValue
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.util.Collections

class AppAdapter(
    private val items: MutableList<AppItem>,
    private val onAppClick: (AppItem) -> Unit,
    private val onAppMenu: (View, AppItem) -> Unit
) : RecyclerView.Adapter<AppAdapter.AppViewHolder>() {

    data class TileMetrics(
        val rowHeightPx: Int,
        val iconSizePx: Int,
        val marginPx: Int,
        val paddingPx: Int,
        val labelTopMarginPx: Int,
        val labelTextSizePx: Float,
        val showLabel: Boolean
    )

    var metrics: TileMetrics? = null
        set(value) {
            if (value != null && value != field) {
                field = value
                notifyDataSetChanged()
            }
        }

    class AppViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val icon: ImageView = view.findViewById(R.id.appIcon)
        val label: TextView = view.findViewById(R.id.appLabel)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_app, parent, false)
        return AppViewHolder(view)
    }

    override fun onBindViewHolder(holder: AppViewHolder, position: Int) {
        val item = items[position]
        val m = metrics
        if (m != null) {
            val lp = holder.itemView.layoutParams as RecyclerView.LayoutParams
            lp.height = m.rowHeightPx
            lp.setMargins(m.marginPx, m.marginPx, m.marginPx, m.marginPx)
            holder.itemView.layoutParams = lp
            holder.itemView.setPadding(m.paddingPx, m.paddingPx, m.paddingPx, m.paddingPx)

            val iconLp = holder.icon.layoutParams
            iconLp.width = m.iconSizePx
            iconLp.height = m.iconSizePx
            holder.icon.layoutParams = iconLp

            if (m.showLabel) {
                holder.label.visibility = View.VISIBLE
                holder.label.setTextSize(TypedValue.COMPLEX_UNIT_PX, m.labelTextSizePx)
                val labelLp = holder.label.layoutParams as ViewGroup.MarginLayoutParams
                labelLp.topMargin = m.labelTopMarginPx
                holder.label.layoutParams = labelLp
            } else {
                holder.label.visibility = View.GONE
            }
        }

        holder.icon.setImageDrawable(item.icon)
        holder.label.text = item.label
        holder.itemView.setOnClickListener {
            onAppClick(item)
        }
        holder.itemView.setOnKeyListener { view, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_MENU && event.action == KeyEvent.ACTION_UP) {
                onAppMenu(view, item)
                true
            } else if ((keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) &&
                event.action == KeyEvent.ACTION_DOWN && event.isLongPress
            ) {
                onAppMenu(view, item)
                true
            } else {
                false
            }
        }
    }

    override fun getItemCount(): Int = items.size

    fun getItemAt(position: Int): AppItem? = items.getOrNull(position)

    fun moveItem(fromPosition: Int, toPosition: Int) {
        if (fromPosition == toPosition || fromPosition !in items.indices || toPosition !in items.indices) {
            return
        }
        if (fromPosition < toPosition) {
            for (i in fromPosition until toPosition) {
                Collections.swap(items, i, i + 1)
            }
        } else {
            for (i in fromPosition downTo toPosition + 1) {
                Collections.swap(items, i, i - 1)
            }
        }
        notifyItemMoved(fromPosition, toPosition)
    }

    fun removeItem(componentKey: String) {
        val idx = items.indexOfFirst { it.componentKey == componentKey }
        if (idx >= 0) {
            items.removeAt(idx)
            notifyItemRemoved(idx)
        }
    }

    fun replaceItems(newItems: List<AppItem>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    fun currentKeys(): List<String> = items.map { it.componentKey }
}
