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

class TabSwitcherBottomSheet(
    private val tabsFlow: StateFlow<List<BrowserTab>>,
    private val activeTabFlow: StateFlow<BrowserTab>,
    private val onSelectTab: (String) -> Unit,
    private val onCloseTab: (String) -> Unit,
    private val onNewNormalTab: () -> Unit,
    private val onNewIncognitoTab: () -> Unit,
    private val onCloseAllIncognito: () -> Unit
) : BottomSheetDialogFragment() {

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
        val adapter = TabAdapter(
            activeTabId = { activeTabFlow.value.id },
            onSelect = { tab ->
                onSelectTab(tab.id)
                dismiss()
            },
            onClose = { tab -> onCloseTab(tab.id) }
        )

        binding.rvTabs.layoutManager = LinearLayoutManager(requireContext())
        binding.rvTabs.adapter = adapter

        binding.btnNewNormalTab.setOnClickListener {
            onNewNormalTab()
            dismiss()
        }
        binding.btnNewIncognitoTab.setOnClickListener {
            onNewIncognitoTab()
            dismiss()
        }
        binding.btnCloseAllIncognito.setOnClickListener {
            onCloseAllIncognito()
            dismiss()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                tabsFlow.collect { list ->
                    adapter.submitList(list)
                    val hasPrivate = list.any { it.isPrivate }
                    binding.btnCloseAllIncognito.visibility = if (hasPrivate) View.VISIBLE else View.GONE
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
