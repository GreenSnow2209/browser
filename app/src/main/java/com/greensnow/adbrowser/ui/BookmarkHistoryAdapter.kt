package com.greensnow.adbrowser.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.greensnow.adbrowser.databinding.ItemBookmarkHistoryBinding

data class SavedPageRow(
    val id: Long,
    val title: String,
    val url: String
)

class BookmarkHistoryAdapter(
    private val onClick: (SavedPageRow) -> Unit,
    private val onDelete: (SavedPageRow) -> Unit
) : ListAdapter<SavedPageRow, BookmarkHistoryAdapter.RowViewHolder>(DIFF) {

    inner class RowViewHolder(private val binding: ItemBookmarkHistoryBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(item: SavedPageRow) {
            binding.tvItemTitle.text = item.title.ifBlank { item.url }
            binding.tvItemUrl.text = item.url
            binding.root.setOnClickListener { onClick(item) }
            binding.btnDeleteItem.setOnClickListener { onDelete(item) }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowViewHolder {
        val binding = ItemBookmarkHistoryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return RowViewHolder(binding)
    }

    override fun onBindViewHolder(holder: RowViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<SavedPageRow>() {
            override fun areItemsTheSame(oldItem: SavedPageRow, newItem: SavedPageRow) =
                oldItem.id == newItem.id && oldItem.url == newItem.url

            override fun areContentsTheSame(oldItem: SavedPageRow, newItem: SavedPageRow) =
                oldItem == newItem
        }
    }
}
