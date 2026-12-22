package com.cyeam.medicine.health

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.lifecycleScope
import com.cyeam.medicine.R
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.launch

class HealthSyncActivity : AppCompatActivity() {
    private val manager by lazy { HealthSyncManager(this) }
    private val settings by lazy { HealthSyncSettings(this) }
    private lateinit var statusView: TextView
    private lateinit var connectButton: MaterialButton
    private lateinit var retryButton: MaterialButton

    private val permissionRequest = registerForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        if (granted.containsAll(HealthConnectProvider.PERMISSIONS)) {
            lifecycleScope.launch {
                manager.enableProvider(HealthProviderId.HEALTH_CONNECT)
                renderState()
            }
        } else {
            Toast.makeText(this, R.string.health_sync_permission_denied, Toast.LENGTH_LONG).show()
            renderState()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_health_sync)
        statusView = findViewById(R.id.tvHealthConnectStatus)
        connectButton = findViewById(R.id.btnHealthConnect)
        retryButton = findViewById(R.id.btnRetry)
        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }
        connectButton.setOnClickListener { onHealthConnectClicked() }
        retryButton.setOnClickListener {
            lifecycleScope.launch {
                manager.enableProvider(HealthProviderId.HEALTH_CONNECT)
                Toast.makeText(this@HealthSyncActivity, R.string.health_sync_retry_started, Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        renderState()
    }

    private fun renderState() {
        lifecycleScope.launch {
            val available = HealthConnectProvider.isAvailable(this@HealthSyncActivity)
            val granted = HealthConnectProvider.hasPermissions(this@HealthSyncActivity)
            val enabled = settings.isEnabled(HealthProviderId.HEALTH_CONNECT)
            statusView.text = getString(
                when {
                    !available -> R.string.health_sync_unavailable
                    enabled && granted -> R.string.health_sync_enabled
                    granted -> R.string.health_sync_permission_granted
                    else -> R.string.health_sync_permission_required
                }
            )
            connectButton.text = getString(
                when {
                    enabled && granted -> R.string.health_sync_disable
                    !available -> R.string.health_sync_install
                    else -> R.string.health_sync_enable
                }
            )
            retryButton.visibility = if (enabled && granted) View.VISIBLE else View.GONE
        }
    }

    private fun onHealthConnectClicked() {
        lifecycleScope.launch {
            val enabled = settings.isEnabled(HealthProviderId.HEALTH_CONNECT)
            if (enabled && HealthConnectProvider.hasPermissions(this@HealthSyncActivity)) {
                manager.disableProvider(HealthProviderId.HEALTH_CONNECT)
                renderState()
                return@launch
            }
            if (!HealthConnectProvider.isAvailable(this@HealthSyncActivity)) {
                openHealthConnectInstall()
                return@launch
            }
            if (HealthConnectProvider.hasPermissions(this@HealthSyncActivity)) {
                manager.enableProvider(HealthProviderId.HEALTH_CONNECT)
                renderState()
            } else {
                permissionRequest.launch(HealthConnectProvider.PERMISSIONS)
            }
        }
    }

    private fun openHealthConnectInstall() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Toast.makeText(this, R.string.health_sync_enable_system, Toast.LENGTH_LONG).show()
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            data = Uri.parse("market://details?id=com.google.android.apps.healthdata")
            setPackage("com.android.vending")
        }
        runCatching { startActivity(intent) }.onFailure {
            Toast.makeText(this, R.string.health_sync_unavailable, Toast.LENGTH_LONG).show()
        }
    }
}
