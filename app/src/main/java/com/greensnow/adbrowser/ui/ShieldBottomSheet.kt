package com.greensnow.adbrowser.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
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
        fun onToggleSiteShieldPause(paused: Boolean)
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
        val isSitePaused = arguments?.getBoolean(ARG_IS_SITE_PAUSED, false) ?: false
        val host = arguments?.getString(ARG_HOST).orEmpty()
        val blockedCount = arguments?.getInt(ARG_BLOCKED_COUNT, 0) ?: 0
        val trackerBlockedCount = arguments?.getInt(ARG_TRACKER_BLOCKED_COUNT, 0) ?: 0
        val blockedDomains = arguments?.getStringArrayList(ARG_BLOCKED_DOMAINS).orEmpty()
        val listener = (parentFragment as? Listener) ?: (activity as? Listener)

        if (host.isNotBlank()) {
            binding.tvShieldHost.text = getString(R.string.shield_host_subtitle, host)
            binding.tvShieldHost.visibility = View.VISIBLE
        } else {
            binding.tvShieldHost.visibility = View.GONE
        }

        binding.tvIncognitoBadge.visibility = if (isPrivate) View.VISIBLE else View.GONE

        val totalBlocked = blockedCount + trackerBlockedCount
        if (isSitePaused && host.isNotBlank()) {
            binding.tvShieldBlockedSummary.text = getString(R.string.shield_site_paused_notice, host)
            binding.tvShieldBlockedSummary.setTextColor(
                ContextCompat.getColor(requireContext(), R.color.shield_warning)
            )
            binding.ivSheetShield.setColorFilter(
                ContextCompat.getColor(requireContext(), R.color.shield_warning)
            )
        } else {
            binding.tvShieldBlockedSummary.text = getString(R.string.shield_blocked_summary, totalBlocked)
            binding.tvShieldBlockedSummary.setTextColor(
                ContextCompat.getColor(requireContext(), R.color.shield_active)
            )
            binding.ivSheetShield.setColorFilter(
                ContextCompat.getColor(requireContext(), R.color.shield_active)
            )
        }

        binding.switchSiteShieldPause.isEnabled = host.isNotBlank()
        binding.switchSiteShieldPause.isChecked = isSitePaused
        binding.switchSiteShieldPause.setOnCheckedChangeListener { _, checked ->
            listener?.onToggleSiteShieldPause(checked)
            dismiss()
        }

        binding.switchDesktopMode.isChecked = isDesktopMode
        binding.switchDesktopMode.setOnCheckedChangeListener { _, checked ->
            listener?.onToggleDesktopMode(checked)
            dismiss()
        }

        binding.tvBlockedDomains.text = if (blockedDomains.isEmpty()) {
            getString(R.string.shield_domains_empty)
        } else {
            blockedDomains.joinToString(", ")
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
        private const val ARG_IS_SITE_PAUSED = "is_site_paused"
        private const val ARG_HOST = "host"
        private const val ARG_BLOCKED_COUNT = "blocked_count"
        private const val ARG_TRACKER_BLOCKED_COUNT = "tracker_blocked_count"
        private const val ARG_BLOCKED_DOMAINS = "blocked_domains"

        fun newInstance(
            isPrivate: Boolean,
            isDesktopMode: Boolean,
            isSitePaused: Boolean = false,
            host: String = "",
            blockedCount: Int = 0,
            trackerBlockedCount: Int = 0,
            blockedDomains: List<String> = emptyList()
        ): ShieldBottomSheet {
            return ShieldBottomSheet().apply {
                arguments = Bundle().apply {
                    putBoolean(ARG_IS_PRIVATE, isPrivate)
                    putBoolean(ARG_IS_DESKTOP, isDesktopMode)
                    putBoolean(ARG_IS_SITE_PAUSED, isSitePaused)
                    putString(ARG_HOST, host)
                    putInt(ARG_BLOCKED_COUNT, blockedCount)
                    putInt(ARG_TRACKER_BLOCKED_COUNT, trackerBlockedCount)
                    putStringArrayList(ARG_BLOCKED_DOMAINS, ArrayList(blockedDomains))
                }
            }
        }
    }
}
