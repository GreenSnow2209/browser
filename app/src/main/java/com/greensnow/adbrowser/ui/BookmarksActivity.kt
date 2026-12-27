package com.greensnow.adbrowser.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.greensnow.adbrowser.R
import com.greensnow.adbrowser.data.BrowserDatabase
import com.greensnow.adbrowser.databinding.ActivityListBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BookmarksActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListBinding
    private lateinit var db: BrowserDatabase
    private lateinit var adapter: BookmarkHistoryAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityListBinding.inflate(layoutInflater)
        setContentView(binding.root)

        db = BrowserDatabase(this)
        binding.topAppBar.setTitle(R.string.bookmarks_title)
        binding.topAppBar.setNavigationOnClickListener { finish() }
        binding.tvEmpty.setText(R.string.bookmarks_empty)

        adapter = BookmarkHistoryAdapter(
            onClick = { item ->
                setResult(RESULT_OK, Intent().putExtra(EXTRA_SELECTED_URL, item.url))
                finish()
            },
            onDelete = { item ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        db.removeBookmarkByUrl(item.url)
                    }
                    loadItems()
                }
            }
        )

        binding.rvItems.setHasFixedSize(true)
        binding.rvItems.layoutManager = LinearLayoutManager(this)
        binding.rvItems.adapter = adapter
        loadItems()
    }

    private fun loadItems() {
        lifecycleScope.launch {
            val rows = withContext(Dispatchers.IO) {
                db.getAllBookmarks().map { SavedPageRow(it.id, it.title, it.url) }
            }
            adapter.submitList(rows)
            binding.tvEmpty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    override fun onDestroy() {
        db.close()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_SELECTED_URL = "selected_url"
    }
}
