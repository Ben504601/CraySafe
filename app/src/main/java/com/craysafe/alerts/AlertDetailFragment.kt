package com.craysafe.alerts

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.craysafe.R
import com.craysafe.api.ApiClient
import com.craysafe.api.models.Alert
import com.craysafe.databinding.FragmentAlertDetailBinding
import com.craysafe.utils.SessionManager
import kotlinx.coroutines.launch

class AlertDetailFragment : Fragment() {

    private var _binding: FragmentAlertDetailBinding? = null
    private val binding get() = _binding!!

    private var alertId: Int = -1
    private var severity: String = "Alert"
    private var parameter: String = ""
    private var headline: String = ""
    private var advice: String = ""
    private var tankName: String = ""
    private var alertDate: String = ""
    private var isUnread: Boolean = false
    private var fromNotification: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        arguments?.let {
            alertId = it.getInt("alert_id", -1)
            fromNotification = it.getBoolean("from_notification", false)
            severity = it.getString("severity") ?: "Alert"
            parameter = it.getString("parameter") ?: ""
            headline = it.getString("headline") ?: ""
            advice = it.getString("advice") ?: ""
            tankName = it.getString("tank_name") ?: ""
            alertDate = it.getString("alert_date") ?: ""
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAlertDetailBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        (activity as? androidx.appcompat.app.AppCompatActivity)?.supportActionBar
            ?.title = "Alert Details"

        // Open from notification, or missing list args → fetch from API
        if (fromNotification || headline.isBlank() || parameter.isBlank()) {
            loadAlertFromApi()
        } else {
            populateUi()
        }
    }

    /**
     * Fetches the alert by ID using the existing /alerts endpoint.
     * Because your API returns a paginated list, this searches page by page
     * until it finds the alert or runs out of pages.
     */
    private fun loadAlertFromApi() {
        val token = SessionManager(requireContext()).getToken() ?: return

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val alert = findAlertById(token, alertId)
                if (alert == null) {
                    Toast.makeText(requireContext(), "Alert not found", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                severity = alert.severity ?: "Alert"
                parameter = alert.parameter ?: alert.alert_type
                headline = alert.headline ?: alert.message
                advice = alert.advice ?: ""
                tankName = alert.tank_name ?: ""
                alertDate = alert.alert_date
                isUnread = alert.status.equals("unread", ignoreCase = true)

                populateUi()

                // If opened from a notification and still unread, auto-mark read
                if (fromNotification && isUnread) {
                    markAsRead(silent = true)
                }
            } catch (e: Exception) {
                Toast.makeText(
                    requireContext(),
                    "Could not load alert: ${e.message}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private suspend fun findAlertById(token: String, targetId: Int): Alert? {
        var page = 1
        var hasMore = true

        while (hasMore && page <= 10) {
            val response = ApiClient.apiService.getAlerts(
                token = "Bearer $token",
                page = page,
                filter = "all"
            )

            val alerts = response.data?.alerts ?: emptyList()
            val found = alerts.firstOrNull { it.alert_id == targetId }
            if (found != null) return found

            hasMore = response.data?.pagination?.has_more == true
            page++
        }

        return null
    }

    private fun populateUi() {
        val ctx = requireContext()

        val bgRes = when (severity.lowercase()) {
            "critical" -> R.color.critical
            "warning" -> R.color.warning
            "time-to-danger" -> R.color.info
            else -> R.color.text_tertiary
        }

        binding.tvSeverityBadge.text = severity.uppercase()
        binding.tvSeverityBadge.setBackgroundColor(ContextCompat.getColor(ctx, bgRes))
        binding.tvParameter.text = parameter.ifEmpty { severity }
        binding.tvTankName.text = tankName.ifEmpty { "Tank" }
        binding.tvDate.text = formatDate(alertDate)
        binding.tvHeadline.text = headline.ifEmpty { "See details below" }

        if (advice.isBlank()) {
            binding.cardAdvice.visibility = View.GONE
            binding.labelAdvice.visibility = View.GONE
        } else {
            binding.cardAdvice.visibility = View.VISIBLE
            binding.labelAdvice.visibility = View.VISIBLE
            binding.tvAdvice.text = advice
        }

        binding.btnMarkAsRead.visibility = if (isUnread) View.VISIBLE else View.GONE
        binding.btnMarkAsRead.setOnClickListener { markAsRead(silent = false) }
    }

    private fun markAsRead(silent: Boolean) {
        val token = SessionManager(requireContext()).getToken() ?: return

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val response = ApiClient.apiService.markAlertRead(
                    token = "Bearer $token",
                    alertId = alertId
                )

                if (response.success) {
                    isUnread = false
                    binding.btnMarkAsRead.visibility = View.GONE

                    // Refresh the bottom-nav badge
                    val intent = Intent("com.craysafe.REFRESH_BADGE")
                    intent.setPackage(requireContext().packageName)
                    requireContext().sendBroadcast(intent)

                    if (!silent) {
                        Toast.makeText(requireContext(), "Marked as read", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (_: Exception) {
                if (!silent) {
                    Toast.makeText(
                        requireContext(),
                        "Could not mark as read",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun formatDate(raw: String): String {
        return try {
            val input = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
            input.timeZone = java.util.TimeZone.getTimeZone("UTC")
            val parsed = input.parse(raw) ?: return raw

            val output = java.text.SimpleDateFormat("MMM d, yyyy 'at' h:mm a", java.util.Locale.US)
            output.format(parsed)
        } catch (_: Exception) {
            raw
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}