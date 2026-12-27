package com.greensnow.adbrowser.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.greensnow.adbrowser.R
import com.greensnow.adbrowser.databinding.ItemTabBinding
import com.greensnow.adbrowser.tabs.BrowserTab
import com.greensnow.adbrowser.util.UrlUtils

class TabAdapter(
    private val activeTabId: () -> String,
    private val onSelect: (BrowserTab) -> Unit,
    private val onClose: (BrowserTab) -> Unit
) : ListAdapter<BrowserTab, TabAdapter.TabViewHolder>(DIFF) {

    inner class TabViewHolder(private val binding: ItemTabBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(tab: BrowserTab) {
            val ctx = binding.root.context
            val isActive = tab.id == activeTabId()

            binding.tvTabTitle.text = tab.title.ifBlank {
                if (tab.isPrivate) "${ctx.getString(R.string.tabs_incognito_label)} • ${ctx.getString(R.string.tabs_untitled)}"
                else ctx.getString(R.string.tabs_untitled)
            }
            binding.tvTabUrl.text = UrlUtils.extractDisplayHost(tab.url)
            binding.ivTabIcon.setImageResource(
                if (tab.isPrivate) R.drawable.ic_incognito else R.drawable.ic_shield
            )
            val strokeColor = when {
                isActive && tab.isPrivate -> ContextCompat.getColor(ctx, R.color.incognito_accent)
                isActive -> ContextCompat.getColor(ctx, R.color.brand_primary)
                else -> ContextCompat.getColor(ctx, R.color.brand_outline)
            }
            binding.cardTab.strokeColor = strokeColor
            binding.cardTab.strokeWidth = if (isActive) 4 else 2

            binding.root.setOnClickListener { onSelect(tab) }
            binding.btnCloseTab.setOnClickListener { onClose(tab) }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TabViewHolder {
        val binding = ItemTabBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return TabViewHolder(binding)
    }

    override fun onBindViewHolder(holder: TabViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<BrowserTab>() {
            override fun areItemsTheSame(oldItem: BrowserTab, newItem: BrowserTab) = oldItem.id == newItem.id
            override fun areContentsTheSame(oldItem: BrowserTab, newItem: BrowserTab) = oldItem == newItem
        }
    }
}
