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

class ShieldBottomSheet : BottomSheetDialogFragment() {

    interface Listener {
        fun onToggleDesktopMode(enabled: Boolean)
        fun onOpenUBlockDashboard(dashboardUrl: String)
    }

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
        val isPrivate = arguments?.getBoolean(ARG_IS_PRIVATE, false) ?: false
        val isDesktopMode = arguments?.getBoolean(ARG_IS_DESKTOP, false) ?: false
        val listener = (parentFragment as? Listener) ?: (activity as? Listener)

        binding.tvIncognitoBadge.visibility = if (isPrivate) View.VISIBLE else View.GONE
        binding.switchDesktopMode.isChecked = isDesktopMode
        binding.switchDesktopMode.setOnCheckedChangeListener { _, checked ->
            listener?.onToggleDesktopMode(checked)
            dismiss()
        }

        binding.btnOpenUBlockDashboard.setOnClickListener {
            val url = GeckoEngine.uBlockDashboardUrl.value ?: return@setOnClickListener
            listener?.onOpenUBlockDashboard(url)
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

    companion object {
        private const val ARG_IS_PRIVATE = "is_private"
        private const val ARG_IS_DESKTOP = "is_desktop"

        fun newInstance(isPrivate: Boolean, isDesktopMode: Boolean): ShieldBottomSheet {
            return ShieldBottomSheet().apply {
                arguments = Bundle().apply {
                    putBoolean(ARG_IS_PRIVATE, isPrivate)
                    putBoolean(ARG_IS_DESKTOP, isDesktopMode)
                }
            }
        }
    }
}
