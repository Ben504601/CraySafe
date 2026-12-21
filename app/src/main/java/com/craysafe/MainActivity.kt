package com.craysafe

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.navigation.findNavController
import androidx.navigation.ui.setupWithNavController
import com.craysafe.api.ApiClient
import com.craysafe.notifications.NotificationHelper
import com.craysafe.utils.SessionManager
import com.google.android.material.bottomnavigation.BottomNavigationView
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private val sessionManager: SessionManager by lazy { SessionManager(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val navView: BottomNavigationView = findViewById(R.id.nav_view)
        val navController = findNavController(R.id.nav_host_fragment_activity_main)

        navView.setupWithNavController(navController)
        bindBottomNavToDestinations(navView, navController)

        NotificationHelper.createChannels(this)

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            if (androidx.core.content.ContextCompat.checkSelfPermission(
                    this, android.Manifest.permission.POST_NOTIFICATIONS
                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                androidx.core.app.ActivityCompat.requestPermissions(
                    this,
                    arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                    1001
                )
            }
        }

        val badgeReceiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
                refreshAlertsBadge()
            }
        }
        androidx.core.content.ContextCompat.registerReceiver(
            this,
            badgeReceiver,
            android.content.IntentFilter("com.craysafe.REFRESH_BADGE"),
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
        )

        if (savedInstanceState == null) {
            handleNotificationIntent(intent)
        }
    }

    override fun onStart() {
        super.onStart()
        refreshAlertsBadge()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        val alertId = intent?.getIntExtra("alert_id", 0) ?: 0
        val navigateTo = intent?.getStringExtra("navigate_to")

        if (alertId > 0 && navigateTo == "alerts") {
            // Consume extras first so rotation/recreation won't re-trigger navigation
            intent.removeExtra("alert_id")
            intent.removeExtra("navigate_to")

            window.decorView.post {
                val navController = findNavController(R.id.nav_host_fragment_activity_main)
                val args = Bundle().apply {
                    putInt("alert_id", alertId)
                    putBoolean("from_notification", true)
                }
                navController.navigate(R.id.navigation_alertDetail, args)
            }
        }
    }

    fun refreshAlertsBadge() {
        if (!sessionManager.isLoggedIn()) return
        val token = sessionManager.getToken() ?: return

        lifecycleScope.launch {
            try {
                val response = ApiClient.apiService.getUnreadAlertCount("Bearer $token")
                if (response.success) {
                    updateAlertsBadge(response.data?.count ?: 0)
                }
            } catch (_: Exception) {

            }
        }
    }

    fun updateAlertsBadge(count: Int) {
        val navView: BottomNavigationView = findViewById(R.id.nav_view)
        val badge = navView.getOrCreateBadge(R.id.navigation_alerts)
        if (count > 0) {
            badge.isVisible = true
            badge.number = count
            badge.backgroundColor = android.graphics.Color.RED
        } else {
            badge.isVisible = false
        }
    }

    private fun bindBottomNavToDestinations(
        navView: BottomNavigationView,
        navController: androidx.navigation.NavController
    ) {
        navController.addOnDestinationChangedListener { _, destination, _ ->
            val parentTabId = when (destination.id) {
                R.id.navigation_dashboard,
                R.id.navigation_tankDetail -> R.id.navigation_dashboard

                R.id.navigation_alerts,
                R.id.navigation_alertDetail -> R.id.navigation_alerts

                R.id.navigation_reports,
                R.id.navigation_report_detail -> R.id.navigation_reports

                R.id.navigation_support -> R.id.navigation_support

                else -> null
            }

            if (parentTabId != null) {
                val item = navView.menu.findItem(parentTabId)
                if (item != null && !item.isChecked) {
                    item.isChecked = true
                }
            }
        }
    }
}