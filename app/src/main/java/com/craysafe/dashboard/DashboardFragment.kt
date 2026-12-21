package com.craysafe.dashboard

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.craysafe.LoginActivity
import com.craysafe.R
import com.craysafe.databinding.FragmentDashboardBinding
import com.craysafe.utils.SessionManager

class DashboardFragment : Fragment() {

    private var _binding: FragmentDashboardBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: DashboardViewModel
    private lateinit var sessionManager: SessionManager
    private lateinit var adapter: TankDashboardAdapter

    private var lastSyncedAt: Long = 0L
    private val tickHandler = Handler(Looper.getMainLooper())
    private val tickRunnable = object : Runnable {
        override fun run() {
            updateLastSyncedText()
            tickHandler.postDelayed(this, 1000L)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentDashboardBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        sessionManager = SessionManager(requireContext())
        viewModel = ViewModelProvider(this)[DashboardViewModel::class.java]

        setupRecyclerView()
        setupObservers()

        binding.fabAddTank.setOnClickListener {
            val dialog = AddTankDialog {
                viewModel.loadDashboard(sessionManager)
            }
            dialog.show(childFragmentManager, "AddTankDialog")
        }

        binding.errorStateLayout.btnRetry.setOnClickListener {
            viewModel.loadDashboard(sessionManager)
        }

        binding.btnLogout.setOnClickListener {
            showLogoutConfirmation()
        }

        binding.swipeRefresh.setOnRefreshListener {
            viewModel.loadDashboard(sessionManager, isSilent = true)
        }

        viewModel.loadDashboard(sessionManager)
    }

    private fun showLogoutConfirmation() {
        val dialog = LogoutDialog { logout() }
        dialog.show(childFragmentManager, "LogoutDialog")
    }

    private fun logout() {
        sessionManager.logout()
        startActivity(Intent(requireContext(), LoginActivity::class.java))
        requireActivity().finish()
    }

    private fun setupRecyclerView() {
        adapter = TankDashboardAdapter { tankId ->
            sessionManager.setSelectedTankId(tankId)
            val bundle = Bundle().apply { putInt("tank_id", tankId) }
            findNavController().navigate(R.id.action_dashboard_to_tankDetail, bundle)
        }

        binding.rvTanks.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = this@DashboardFragment.adapter
        }
    }

    private fun setupObservers() {
        viewModel.isLoading.observe(viewLifecycleOwner) { isLoading ->
            binding.swipeRefresh.isRefreshing = false

            val hasData = !viewModel.dashboardData.value.isNullOrEmpty()
            val showSkeleton = isLoading && !hasData

            if (showSkeleton) {
                binding.shimmerView.visibility = View.VISIBLE
                binding.shimmerView.startShimmer()
                binding.errorStateLayout.root.visibility = View.GONE
                binding.rvTanks.visibility = View.GONE
                binding.emptyStateLayout.visibility = View.GONE
            } else {
                binding.shimmerView.visibility = View.GONE
                binding.shimmerView.stopShimmer()
            }
        }

        viewModel.error.observe(viewLifecycleOwner) { error ->
            binding.swipeRefresh.isRefreshing = false
            if (error != null) {
                binding.errorStateLayout.root.visibility = View.VISIBLE
                binding.errorStateLayout.tvErrorMessage.text = "Failed to load dashboard"
                binding.errorStateLayout.tvErrorSubtext.text = error

                binding.rvTanks.visibility = View.GONE
                binding.emptyStateLayout.visibility = View.GONE
                updateLastSyncedText(failed = true)
            } else {
                binding.errorStateLayout.root.visibility = View.GONE
            }
        }

        viewModel.dashboardData.observe(viewLifecycleOwner) { data ->
            binding.swipeRefresh.isRefreshing = false
            binding.errorStateLayout.root.visibility = View.GONE

            lastSyncedAt = System.currentTimeMillis()
            updateLastSyncedText()

            if (data.isNotEmpty()) {
                adapter.submitList(data)
                binding.emptyStateLayout.visibility = View.GONE
                binding.rvTanks.visibility = View.VISIBLE
            } else {
                binding.emptyStateLayout.visibility = View.VISIBLE
                binding.rvTanks.visibility = View.GONE
            }
        }
    }

    private fun updateLastSyncedText(failed: Boolean = false) {
        if (_binding == null) return

        if (failed) {
            binding.tvLastSynced.text = "● Offline · Retrying..."
            binding.tvLastSynced.setTextColor(
                ContextCompat.getColor(requireContext(), R.color.critical)
            )
            return
        }

        if (lastSyncedAt == 0L) {
            binding.tvLastSynced.text = "● Live · Syncing..."
            binding.tvLastSynced.setTextColor(
                ContextCompat.getColor(requireContext(), R.color.text_tertiary)
            )
            return
        }

        val elapsedMs = System.currentTimeMillis() - lastSyncedAt
        val elapsedSec = (elapsedMs / 1000).toInt()

        val label = when {
            elapsedSec <= 2 -> "Just now"
            elapsedSec < 60 -> "${elapsedSec}s ago"
            else -> "${elapsedSec / 60}m ago"
        }

        binding.tvLastSynced.text = "● Live · Last synced: $label"
        val colorRes = if (elapsedSec <= 10) R.color.safe else R.color.text_tertiary
        binding.tvLastSynced.setTextColor(ContextCompat.getColor(requireContext(), colorRes))
    }

    override fun onResume() {
        super.onResume()
        viewModel.startPolling(sessionManager)

        if (_binding != null && binding.shimmerView.visibility == View.VISIBLE) {
            binding.shimmerView.startShimmer()
        }

        tickHandler.post(tickRunnable)
    }

    override fun onPause() {
        super.onPause()
        viewModel.stopPolling()
        tickHandler.removeCallbacks(tickRunnable)

        if (_binding != null) {
            binding.shimmerView.stopShimmer()
        }
    }

    override fun onDestroyView() {
        tickHandler.removeCallbacks(tickRunnable)
        super.onDestroyView()
        _binding = null
    }
}