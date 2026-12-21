package com.craysafe.alerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.craysafe.R
import com.craysafe.databinding.FragmentAlertsBinding
import com.craysafe.utils.SessionManager

class AlertsFragment : Fragment() {

    private var _binding: FragmentAlertsBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: AlertsViewModel
    private lateinit var sessionManager: SessionManager
    private lateinit var adapter: AlertAdapter

    private var currentFilter: String = "all"

    private val badgeRefreshReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (_binding != null) {
                viewModel.loadAlerts(sessionManager, currentFilter)
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAlertsBinding.inflate(inflater, container, false)
        return binding.root
    }

    private fun setupFilters() {
        binding.chipGroupFilter.setOnCheckedStateChangeListener { _, checkedIds ->
            currentFilter = if (checkedIds.firstOrNull() == R.id.chipUnread) "unread" else "all"
            viewModel.loadAlerts(sessionManager, currentFilter)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        sessionManager = SessionManager(requireContext())
        viewModel = ViewModelProvider(this)[AlertsViewModel::class.java]

        setupRecyclerView()
        setupObservers()
        setupFilters()
        setupSwipeRefresh()

        binding.errorStateLayout.btnRetry.setOnClickListener {
            viewModel.loadAlerts(sessionManager, currentFilter)
        }

        binding.btnMarkAllRead.setOnClickListener {
            viewModel.markAllAsRead(sessionManager)
        }

        viewModel.loadAlerts(sessionManager, currentFilter)
    }

    private fun setupSwipeRefresh() {
        binding.swipeRefresh.setColorSchemeResources(R.color.primary)
        binding.swipeRefresh.setOnRefreshListener {
            viewModel.loadAlerts(sessionManager, currentFilter)
        }
    }

    private fun setupRecyclerView() {
        adapter = AlertAdapter { alert ->
            // Mark as read when opened
            viewModel.markAsRead(alert.alert_id, sessionManager)

            // Navigate to detail, passing everything the detail screen needs
            val bundle = Bundle().apply {
                putInt("alert_id", alert.alert_id)
                putString("severity", alert.severity
                    ?: alert.alert_type.split(":").getOrNull(0) ?: "Alert")
                putString("parameter", alert.parameter
                    ?: alert.alert_type.split(":").getOrNull(1) ?: "")
                putString("headline", alert.headline
                    ?: alert.message.split("\n").firstOrNull() ?: "")
                putString("advice", alert.advice ?: "")
                putString("tank_name", alert.tank_name ?: "")
                putString("alert_date", alert.alert_date)
            }
            findNavController().navigate(R.id.action_alerts_to_alertDetail, bundle)
        }

        binding.rvAlerts.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = this@AlertsFragment.adapter

            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    if (dy <= 0) return

                    val layoutManager = recyclerView.layoutManager as LinearLayoutManager
                    val visibleItemCount = layoutManager.childCount
                    val totalItemCount = layoutManager.itemCount
                    val firstVisibleItemPosition = layoutManager.findFirstVisibleItemPosition()

                    if ((visibleItemCount + firstVisibleItemPosition) >= totalItemCount - 3) {
                        viewModel.loadNextPage(sessionManager)
                    }
                }
            })
        }
    }

    private fun setupObservers() {
        // 1. First load or Filter change
        viewModel.isLoading.observe(viewLifecycleOwner) { isLoading ->
            if (!isLoading) {
                binding.swipeRefresh.isRefreshing = false
            }

            val showSkeleton = isLoading && viewModel.alerts.value.isNullOrEmpty()
            if (showSkeleton) {
                binding.shimmerView.visibility = View.VISIBLE
                binding.shimmerView.startShimmer()
                binding.errorStateLayout.root.visibility = View.GONE
                binding.swipeRefresh.visibility = View.GONE
                binding.emptyStateLayout.visibility = View.GONE
            } else {
                binding.shimmerView.visibility = View.GONE
                binding.shimmerView.stopShimmer()
            }
        }

        // 2. Data (Alerts loaded successfully)
        viewModel.alerts.observe(viewLifecycleOwner) { alerts ->
            binding.errorStateLayout.root.visibility = View.GONE

            if (alerts.isNotEmpty()) {
                adapter.submitList(alerts)
                binding.emptyStateLayout.visibility = View.GONE
                binding.swipeRefresh.visibility = View.VISIBLE
                binding.rvAlerts.visibility = View.VISIBLE
            } else {
                binding.emptyStateLayout.visibility = View.VISIBLE
                binding.swipeRefresh.visibility = View.GONE
                binding.rvAlerts.visibility = View.GONE
            }
        }

        // 3. Unread count badge
        viewModel.unreadCount.observe(viewLifecycleOwner) { count ->
            binding.tvUnreadCount.text = if (count == 0) "No unread alerts" else "$count unread"
            (activity as? com.craysafe.MainActivity)?.updateAlertsBadge(count)
            binding.btnMarkAllRead.visibility = if (count > 0) View.VISIBLE else View.GONE
        }

        // 4. Error state
        viewModel.error.observe(viewLifecycleOwner) { error ->
            if (error != null) {
                binding.swipeRefresh.isRefreshing = false
                binding.errorStateLayout.root.visibility = View.VISIBLE
                binding.errorStateLayout.tvErrorMessage.text = "Failed to load alerts"
                binding.errorStateLayout.tvErrorSubtext.text = error

                binding.swipeRefresh.visibility = View.GONE
                binding.emptyStateLayout.visibility = View.GONE
            } else {
                binding.errorStateLayout.root.visibility = View.GONE
            }
        }
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(
            requireContext(),
            badgeRefreshReceiver,
            IntentFilter("com.craysafe.REFRESH_BADGE"),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onStop() {
        super.onStop()
        try {
            requireContext().unregisterReceiver(badgeRefreshReceiver)
        } catch (_: IllegalArgumentException) {
        }
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null && binding.shimmerView.visibility == View.VISIBLE) {
            binding.shimmerView.startShimmer()
        }
    }

    override fun onPause() {
        super.onPause()
        if (_binding != null) {
            binding.shimmerView.stopShimmer()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}