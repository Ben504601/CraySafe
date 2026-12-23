package com.craysafe.dashboard

import android.content.Context
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.craysafe.R
import com.craysafe.api.models.DashboardData
import com.craysafe.databinding.ItemTankDashboardBinding
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class TankDashboardAdapter(
    private val onTankClick: (Int) -> Unit
) : ListAdapter<DashboardData, TankDashboardAdapter.TankViewHolder>(DiffCallback()) {

    class DiffCallback : DiffUtil.ItemCallback<DashboardData>() {
        override fun areItemsTheSame(oldItem: DashboardData, newItem: DashboardData) = oldItem.TankID == newItem.TankID
        override fun areContentsTheSame(oldItem: DashboardData, newItem: DashboardData) = oldItem == newItem
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TankViewHolder {
        val binding = ItemTankDashboardBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return TankViewHolder(binding, onTankClick)
    }

    override fun onBindViewHolder(holder: TankViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class TankViewHolder(
        private val binding: ItemTankDashboardBinding,
        private val onTankClick: (Int) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(data: DashboardData) {
            binding.apply {
                tvTankName.text = data.Tankname ?: "Tank #${data.TankID}"
                tvTemperature.text = formatReading(data.Temperature) + "°"
                tvPh.text = formatReading(data.Ph_Level)
                tvTurbidity.text = formatReading(data.Turbidity)
                tvMode.text = data.Mode ?: "Growing"

                val status = data.Status?.lowercase() ?: "unknown"
                val (colorRes, label) = when (status) {
                    "safe" -> R.color.safe to "All readings normal"
                    "warning" -> R.color.warning to "Some readings need attention"
                    "critical" -> R.color.critical to "Readings out of safe range"
                    else -> R.color.text_tertiary to "No recent data"
                }

                val statusColor = ContextCompat.getColor(root.context, colorRes)

                statusDot.background.setTint(statusColor)
                tvStatus.text = label
                tvStatus.setTextColor(statusColor)

                tvTemperature.setTextColor(getStatusColor(root.context, data.TemperatureStatus))
                tvPh.setTextColor(getStatusColor(root.context, data.PhStatus))
                tvTurbidity.setTextColor(getStatusColor(root.context, data.TurbidityStatus))

                val modeBgRes = if (data.Mode == "Breeding") R.color.warning_bg else R.color.info_bg
                tvMode.setBackgroundColor(ContextCompat.getColor(root.context, modeBgRes))

                // 👇 Sensor telemetry freshness
                bindFreshness(data.LastUpdated)

                root.setOnClickListener { onTankClick(data.TankID) }
            }
        }

        private fun bindFreshness(lastUpdated: String?) {
            if (lastUpdated.isNullOrBlank()) {
                binding.tvLastReading.text = "Last reading: No sensor data yet"
                binding.tvLastReading.setTextColor(
                    ContextCompat.getColor(binding.root.context, R.color.text_tertiary)
                )
                return
            }

            val diffMin = parseAgeMinutes(lastUpdated)
            if (diffMin == null) {
                binding.tvLastReading.text = "Last reading: $lastUpdated"
                binding.tvLastReading.setTextColor(
                    ContextCompat.getColor(binding.root.context, R.color.text_tertiary)
                )
                return
            }

            val relative = when {
                diffMin < 1 -> "just now"
                diffMin < 60 -> "${diffMin}m ago"
                diffMin < 24 * 60 -> "${diffMin / 60}h ago"
                else -> "${diffMin / (24 * 60)}d ago"
            }

            // 8-hour telemetry schedule: <= 9h is fresh; 9–24h delayed; >24h stale
            val colorRes = when {
                diffMin <= 9 * 60 -> R.color.text_tertiary
                diffMin <= 24 * 60 -> R.color.warning
                else -> R.color.critical
            }

            binding.tvLastReading.text = "Last reading: $relative"
            binding.tvLastReading.setTextColor(
                ContextCompat.getColor(binding.root.context, colorRes)
            )
        }

        private fun parseAgeMinutes(raw: String): Long? {
            return try {
                val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                sdf.timeZone = TimeZone.getTimeZone("UTC")
                val parsed = sdf.parse(raw) ?: return null
                (System.currentTimeMillis() - parsed.time) / 60_000
            } catch (_: Exception) {
                null
            }
        }

        private fun getStatusColor(context: Context, status: String?): Int {
            val colorRes = when (status?.lowercase()) {
                "safe" -> R.color.safe
                "warning" -> R.color.warning
                "critical" -> R.color.critical
                else -> R.color.text_tertiary
            }
            return ContextCompat.getColor(context, colorRes)
        }

        private fun formatReading(value: Double?): String {
            if (value == null) return "—"
            return if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()
        }
    }
}