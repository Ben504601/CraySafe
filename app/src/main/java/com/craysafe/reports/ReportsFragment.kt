package com.craysafe.reports

import android.Manifest
import android.animation.ValueAnimator
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.findNavController
import com.craysafe.R
import com.craysafe.api.models.ReportData
import com.craysafe.databinding.FragmentReportsBinding
import com.craysafe.utils.SessionManager
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineData
import com.github.mikephil.charting.data.LineDataSet

class ReportsFragment : Fragment() {

    private val requestWriteStorage = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.downloadPdf(sessionManager)
        } else {
            Toast.makeText(
                requireContext(),
                "Storage permission is needed to save the report",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private var _binding: FragmentReportsBinding? = null
    private val binding get() = _binding!!

    private var progressAnimator: ValueAnimator? = null
    private lateinit var viewModel: ReportsViewModel
    private lateinit var sessionManager: SessionManager
    private var currentReport: ReportData? = null

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentReportsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        sessionManager = SessionManager(requireContext())
        viewModel = ViewModelProvider(this)[ReportsViewModel::class.java]

        setupCharts()
        setupFilters()
        setupListeners()
        setupSwipeRefresh()
        observe()

        binding.errorStateLayout.btnRetry.setOnClickListener {
            binding.errorStateLayout.root.visibility = View.GONE
            viewModel.loadReport(viewModel.getCurrentRange(), sessionManager, isSilent = false)
        }

        viewModel.loadAvailableTanks(sessionManager)

        if (viewModel.reportData.value == null) {
            viewModel.loadReport("7d", sessionManager)
        } else {
            val currentRange = viewModel.getCurrentRange()
            when (currentRange) {
                "14d" -> binding.chipGroupRange.check(R.id.chip14d)
                "30d" -> binding.chipGroupRange.check(R.id.chip30d)
                else -> binding.chipGroupRange.check(R.id.chip7d)
            }
        }
    }

    private fun setupSwipeRefresh() {
        binding.swipeRefresh.setColorSchemeResources(R.color.primary)
        binding.swipeRefresh.setOnRefreshListener {
            viewModel.loadReport(viewModel.getCurrentRange(), sessionManager, isSilent = true)
        }
    }

    private fun setupCharts() {
        listOf(binding.chartTemperature, binding.chartPh, binding.chartTurbidity).forEach { chart ->
            chart.apply {
                setHardwareAccelerationEnabled(true)
                setNoDataText("")
                isDragEnabled = false
                setScaleEnabled(false)
                description.isEnabled = false
                setTouchEnabled(false)
                axisRight.isEnabled = false
                setExtraOffsets(35f, 10f, 20f, 10f)
                xAxis.position = XAxis.XAxisPosition.BOTTOM
                xAxis.setDrawGridLines(false)
                xAxis.setDrawLabels(false)
                axisLeft.textSize = 10f
                axisLeft.setDrawAxisLine(false)
                axisLeft.setDrawGridLines(true)
                axisLeft.gridColor = android.graphics.Color.parseColor("#E0E0E0")
                legend.isEnabled = false
            }
        }
    }

    private fun setupFilters() {
        binding.chipGroupRange.setOnCheckedStateChangeListener { _, ids ->
            val range = when (ids.firstOrNull()) {
                R.id.chip14d -> "14d"
                R.id.chip30d -> "30d"
                else -> "7d"
            }
            viewModel.loadReport(range, sessionManager)
        }
    }

    private fun setupListeners() {
        binding.btnDownloadPdf.setOnClickListener {
            downloadPdf()
        }

        binding.tvTankName.setOnClickListener {
            showTankSelectionDialog()
        }

        binding.cardTemperature.setOnClickListener {
            navigateToDetail("temperature")
        }

        binding.cardPh.setOnClickListener {
            navigateToDetail("ph")
        }

        binding.cardTurbidity.setOnClickListener {
            navigateToDetail("turbidity")
        }
    }

    private fun showTankSelectionDialog() {
        val tankList = viewModel.tanks.value
        if (tankList.isNullOrEmpty()) {
            Toast.makeText(
                requireContext(),
                "Fetching your tanks, please try again in a moment...",
                Toast.LENGTH_SHORT
            ).show()
            viewModel.loadAvailableTanks(sessionManager)
            return
        }

        val tankNames = tankList.map { it.Tankname ?: "Tank #${it.TankID}" }.toTypedArray()
        val currentTankId = sessionManager.getSelectedTankId()
        val currentIndex = tankList.indexOfFirst { it.TankID == currentTankId }

        androidx.appcompat.app.AlertDialog.Builder(requireContext(), R.style.Theme_CraySafe_Dialog)
            .setTitle("Select a Tank")
            .setSingleChoiceItems(tankNames, currentIndex) { dialog, which ->
                val selectedTank = tankList[which]

                sessionManager.setSelectedTankId(selectedTank.TankID)
                binding.tvTankName.text = selectedTank.Tankname ?: "Tank #${selectedTank.TankID}"
                viewModel.loadReport(viewModel.getCurrentRange(), sessionManager, isSilent = false)
                dialog.dismiss()
            }
            .show()
    }

    private fun navigateToDetail(parameter: String) {
        val bundle = Bundle().apply {
            putString("parameter", parameter)
            putString("range", viewModel.getCurrentRange())
        }
        findNavController().navigate(R.id.action_reports_to_detail, bundle)
    }

    private fun observe() {
        viewModel.reportData.observe(viewLifecycleOwner) { data ->
            binding.swipeRefresh.isRefreshing = false
            currentReport = data

            if (data == null) {
                showEmpty()
                return@observe
            }

            binding.errorStateLayout.root.visibility = View.GONE
            binding.tvTankName.text = data.tank.Tankname ?: "Tank #${data.tank.TankID}"

            if (data.readings.isEmpty()) {
                showEmpty()
            } else {
                showData(data)
            }
        }

        viewModel.isLoading.observe(viewLifecycleOwner) { loading ->
            if (!loading) {
                binding.swipeRefresh.isRefreshing = false
            }

            val showSkeleton = loading && viewModel.reportData.value == null
            if (showSkeleton) {
                binding.shimmerView.visibility = View.VISIBLE
                binding.shimmerView.startShimmer()
                binding.swipeRefresh.visibility = View.GONE
                binding.errorStateLayout.root.visibility = View.GONE
            } else {
                binding.shimmerView.visibility = View.GONE
                binding.shimmerView.stopShimmer()
                if (viewModel.error.value == null) {
                    binding.swipeRefresh.visibility = View.VISIBLE
                }
            }
        }

        viewModel.error.observe(viewLifecycleOwner) { error ->
            binding.swipeRefresh.isRefreshing = false
            if (error != null) {
                // If we have no report loaded at all, show the full error state with Retry
                if (viewModel.reportData.value == null) {
                    binding.errorStateLayout.root.visibility = View.VISIBLE
                    binding.errorStateLayout.tvErrorMessage.text = "Failed to load reports"
                    binding.errorStateLayout.tvErrorSubtext.text = error
                    binding.swipeRefresh.visibility = View.GONE
                    binding.contentLayout.visibility = View.GONE
                } else {
                    // Silent polling / refresh failure: keep existing charts visible, just Toast
                    Toast.makeText(requireContext(), error, Toast.LENGTH_SHORT).show()
                }
                viewModel.resetDownloadState()
            } else {
                binding.errorStateLayout.root.visibility = View.GONE
            }
        }

        viewModel.downloadProgress.observe(viewLifecycleOwner) { progress ->
            if (progress == null) {
                progressAnimator?.cancel()
                binding.downloadOverlay.visibility = View.GONE
                binding.btnDownloadPdf.isEnabled = true
                binding.progressDownload.progress = 0
                binding.tvProgressPercent.text = "0%"
            } else {
                binding.downloadOverlay.visibility = View.VISIBLE
                binding.btnDownloadPdf.isEnabled = false

                val indeterminate = viewModel.downloadIndeterminate.value == true
                if (indeterminate) {
                    binding.progressDownload.isIndeterminate = true
                    binding.tvProgressPercent.text = "Preparing..."
                } else {
                    binding.progressDownload.isIndeterminate = false
                    animateProgressTo(progress)
                }
            }
        }

        viewModel.downloadComplete.observe(viewLifecycleOwner) { fileName ->
            if (fileName != null) {
                Toast.makeText(
                    requireContext(),
                    "Saved to Downloads: $fileName",
                    Toast.LENGTH_LONG
                ).show()
                viewModel.resetDownloadState()
            }
        }
    }

    private fun animateProgressTo(target: Int) {
        if (!isAdded || _binding == null) return

        progressAnimator?.cancel()
        val current = binding.progressDownload.progress

        if (current >= target) {
            binding.progressDownload.progress = target
            binding.tvProgressPercent.text = "$target%"
            return
        }

        val duration = (200 + (target - current) * 12L).coerceAtMost(600L)

        progressAnimator = ValueAnimator.ofInt(current, target).apply {
            this.duration = duration
            addUpdateListener { animator ->
                val value = animator.animatedValue as Int
                binding.progressDownload.progress = value
                binding.tvProgressPercent.text = "$value%"
            }
            start()
        }
    }

    private fun showData(data: ReportData) {
        binding.tvTankName.text = data.tank.Tankname ?: "Tank #${data.tank.TankID}"
        binding.swipeRefresh.visibility = View.VISIBLE
        binding.contentLayout.visibility = View.VISIBLE
        binding.emptyStateLayout.visibility = View.GONE

        binding.chartTemperature.visibility = View.VISIBLE
        binding.chartPh.visibility = View.VISIBLE
        binding.chartTurbidity.visibility = View.VISIBLE

        data.summary?.let { s ->
            binding.tvTempAvg.text = "${s.temperature.avg}°C"
            binding.tvPhAvg.text = "${s.ph.avg}"
            binding.tvTurbAvg.text = "${s.turbidity.avg} NTU"
        }

        renderMiniChart(binding.chartTemperature, data.readings.map { it.temperature }, R.color.critical)
        renderMiniChart(binding.chartPh, data.readings.map { it.ph }, R.color.primary)
        renderMiniChart(binding.chartTurbidity, data.readings.map { it.turbidity }, R.color.warning)
    }

    private fun showEmpty() {
        binding.swipeRefresh.visibility = View.VISIBLE
        binding.contentLayout.visibility = View.VISIBLE
        binding.chartTemperature.visibility = View.GONE
        binding.chartPh.visibility = View.GONE
        binding.chartTurbidity.visibility = View.GONE
        binding.emptyStateLayout.visibility = View.VISIBLE
        binding.tvTempAvg.text = "—"
        binding.tvPhAvg.text = "—"
        binding.tvTurbAvg.text = "—"
    }

    private fun renderMiniChart(
        chart: com.github.mikephil.charting.charts.LineChart,
        values: List<Double>,
        colorRes: Int
    ) {
        val entries = values.mapIndexed { i, v -> Entry(i.toFloat(), v.toFloat()) }
        val color = ContextCompat.getColor(requireContext(), colorRes)

        val set = LineDataSet(entries, "").apply {
            this.color = color
            lineWidth = 2f
            setDrawCircles(false)
            setDrawValues(false)
            mode = LineDataSet.Mode.LINEAR
            setDrawFilled(true)
            fillColor = color
            fillAlpha = 40
        }
        chart.data = LineData(set)
        chart.invalidate()
    }

    private fun downloadPdf() {
        if (viewModel.getTankId() == -1) {
            Toast.makeText(requireContext(), "Select a tank first", Toast.LENGTH_SHORT).show()
            return
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            requestWriteStorage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }

        viewModel.downloadPdf(sessionManager)
    }

    override fun onResume() {
        super.onResume()
        viewModel.startPolling(sessionManager)

        if (_binding != null && binding.shimmerView.visibility == View.VISIBLE) {
            binding.shimmerView.startShimmer()
        }
    }

    override fun onPause() {
        super.onPause()
        viewModel.stopPolling()

        if (_binding != null) {
            binding.shimmerView.stopShimmer()
        }
    }

    override fun onDestroyView() {
        progressAnimator?.cancel()
        progressAnimator = null
        super.onDestroyView()
        _binding = null
    }
}