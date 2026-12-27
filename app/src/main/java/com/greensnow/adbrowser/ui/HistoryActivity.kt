package com.greensnow.adbrowser.ui

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.snackbar.Snackbar
import com.greensnow.adbrowser.R
import com.greensnow.adbrowser.data.BrowserDatabase
import com.greensnow.adbrowser.databinding.ActivityListBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListBinding
    private lateinit var db: BrowserDatabase
    private lateinit var adapter: BookmarkHistoryAdapter
    private var loadJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityListBinding.inflate(layoutInflater)
        setContentView(binding.root)

        db = BrowserDatabase(this)
        binding.topAppBar.setTitle(R.string.history_title)
        binding.topAppBar.setNavigationOnClickListener { finish() }
        binding.topAppBar.menu.add(R.string.history_clear_all).setOnMenuItemClickListener {
            lifecycleScope.launch {
                withContext(Dispatchers.IO) { db.clearHistory() }
                loadItems(binding.etFilter.text?.toString().orEmpty())
                Snackbar.make(binding.root, R.string.history_cleared, Snackbar.LENGTH_SHORT).show()
            }
            true
        }

        binding.etFilter.visibility = View.VISIBLE
        binding.tvEmpty.setText(R.string.history_empty)

        adapter = BookmarkHistoryAdapter(
            onClick = { item ->
                setResult(RESULT_OK, Intent().putExtra(BookmarksActivity.EXTRA_SELECTED_URL, item.url))
                finish()
            },
            onDelete = { item ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) { db.deleteHistoryItem(item.id) }
                    loadItems(binding.etFilter.text?.toString().orEmpty())
                }
            }
        )

        binding.rvItems.setHasFixedSize(true)
        binding.rvItems.layoutManager = LinearLayoutManager(this)
        binding.rvItems.adapter = adapter

        binding.etFilter.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                loadItems(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        loadItems("")
    }

    private fun loadItems(query: String) {
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            val rows = withContext(Dispatchers.IO) {
                db.getHistory(query).map { SavedPageRow(it.id, it.title, it.url) }
            }
            adapter.submitList(rows)
            binding.tvEmpty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    override fun onDestroy() {
        db.close()
        super.onDestroy()
    }
}
