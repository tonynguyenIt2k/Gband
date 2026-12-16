package com.example.service

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.BandNavApplication

class NavigationBridgeService : Service() {

    companion object {
        private const val EXTRA_STATUS_TEXT = "extra_status_text"
        @Volatile
        private var isRunning = false

        fun start(context: Context, statusText: String) {
            if (!canStartConnectedDeviceService(context)) return
            val intent = Intent(context, NavigationBridgeService::class.java).apply {
                putExtra(EXTRA_STATUS_TEXT, statusText)
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
                // Background start restrictions or missing runtime permissions
            }
        }

        fun updateIfRunning(context: Context, statusText: String) {
            if (!isRunning) return
            start(context, statusText)
        }

        fun stop(context: Context) {
            if (!isRunning) return
            try {
                context.stopService(Intent(context, NavigationBridgeService::class.java))
            } catch (_: Exception) {
                // Safe stop
            }
        }

        private fun canStartConnectedDeviceService(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val statusText = intent?.getStringExtra(EXTRA_STATUS_TEXT)
            ?: "Đang sẵn sàng đồng bộ Google Maps → Mi Band 11"

        val notifier = (application as? BandNavApplication)?.repository?.mirrorNotifier
            ?: BandMirrorNotifier(applicationContext)
        val notification = notifier.buildBridgeServiceNotification(statusText)

        try {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            } else {
                0
            }
            ServiceCompat.startForeground(
                this,
                BandMirrorNotifier.BRIDGE_SERVICE_NOTIFICATION_ID,
                notification,
                fgsType
            )
            isRunning = true
        } catch (_: SecurityException) {
            stopSelf()
            isRunning = false
        } catch (_: Exception) {
            stopSelf()
            isRunning = false
        }

        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        super.onDestroy()
    }
}
