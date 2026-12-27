package com.greensnow.adbrowser.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.greensnow.adbrowser.R
import com.greensnow.adbrowser.databinding.BottomSheetShieldBinding
import com.greensnow.adbrowser.engine.GeckoEngine
import kotlinx.coroutines.launch

class ShieldBottomSheet(
    private val isPrivate: Boolean,
    private val isDesktopMode: Boolean,
    private val onToggleDesktopMode: (Boolean) -> Unit,
    private val onOpenUBlockDashboard: (String) -> Unit
) : BottomSheetDialogFragment() {

    private var _binding: BottomSheetShieldBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetShieldBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.tvIncognitoBadge.visibility = if (isPrivate) View.VISIBLE else View.GONE
        binding.switchDesktopMode.isChecked = isDesktopMode
        binding.switchDesktopMode.setOnCheckedChangeListener { _, checked ->
            onToggleDesktopMode(checked)
            dismiss()
        }

        binding.btnOpenUBlockDashboard.setOnClickListener {
            val url = GeckoEngine.uBlockDashboardUrl.value ?: return@setOnClickListener
            onOpenUBlockDashboard(url)
            dismiss()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    GeckoEngine.uBlockReady.collect { ready ->
                        val ver = GeckoEngine.uBlockVersion.value
                        binding.tvUBlockStatus.text = if (ready) {
                            val base = getString(R.string.shield_ublock_active)
                            if (ver.isNullOrBlank()) base else "$base (v$ver)"
                        } else {
                            getString(R.string.shield_ublock_loading)
                        }
                    }
                }
                launch {
                    GeckoEngine.uBlockDashboardUrl.collect { url ->
                        binding.btnOpenUBlockDashboard.isEnabled = !url.isNullOrBlank()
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
