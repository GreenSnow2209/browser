package com.greensnow.adbrowser.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.greensnow.adbrowser.databinding.BottomSheetTabsBinding
import com.greensnow.adbrowser.tabs.BrowserTab
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class TabSwitcherBottomSheet : BottomSheetDialogFragment() {

    interface Listener {
        val tabsFlow: StateFlow<List<BrowserTab>>
        val activeTabFlow: StateFlow<BrowserTab>
        fun onSelectTab(tabId: String)
        fun onCloseTab(tabId: String)
        fun onNewNormalTab()
        fun onNewIncognitoTab()
        fun onCloseAllIncognitoTabs()
    }

    private var _binding: BottomSheetTabsBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetTabsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val listener = (parentFragment as? Listener) ?: (activity as? Listener)
        if (listener == null) {
            dismissAllowingStateLoss()
            return
        }

        val adapter = TabAdapter(
            activeTabId = { listener.activeTabFlow.value.id },
            onSelect = { tab ->
                listener.onSelectTab(tab.id)
                dismiss()
            },
            onClose = { tab -> listener.onCloseTab(tab.id) }
        )

        binding.rvTabs.layoutManager = LinearLayoutManager(requireContext())
        binding.rvTabs.adapter = adapter

        binding.btnNewNormalTab.setOnClickListener {
            listener.onNewNormalTab()
            dismiss()
        }
        binding.btnNewIncognitoTab.setOnClickListener {
            listener.onNewIncognitoTab()
            dismiss()
        }
        binding.btnCloseAllIncognito.setOnClickListener {
            listener.onCloseAllIncognitoTabs()
            dismiss()
        }

        var lastActiveId = listener.activeTabFlow.value.id
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    listener.tabsFlow.collect { list ->
                        adapter.submitList(list)
                        val hasPrivate = list.any { it.isPrivate }
                        binding.btnCloseAllIncognito.visibility = if (hasPrivate) View.VISIBLE else View.GONE
                    }
                }
                launch {
                    listener.activeTabFlow.collect { activeTab ->
                        val newActiveId = activeTab.id
                        if (newActiveId != lastActiveId) {
                            val current = adapter.currentList
                            val oldIdx = current.indexOfFirst { it.id == lastActiveId }
                            val newIdx = current.indexOfFirst { it.id == newActiveId }
                            lastActiveId = newActiveId
                            if (oldIdx >= 0) adapter.notifyItemChanged(oldIdx)
                            if (newIdx >= 0) adapter.notifyItemChanged(newIdx)
                        }
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
