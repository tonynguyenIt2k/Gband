package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

class BandMirrorNotifier(private val context: Context) {

    companion object {
        const val CHANNEL_BRIDGE_SERVICE = "bandnav_bridge_service"
        const val CHANNEL_BAND_MIRROR = "bandnav_mirror_alerts"
        const val BRIDGE_SERVICE_NOTIFICATION_ID = 1101
        const val MIRROR_ALERT_NOTIFICATION_ID = 1102
    }

    @Volatile
    private var channelsCreated = false

    fun ensureChannelsCreated() {
        if (channelsCreated) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val serviceChannel = NotificationChannel(
                CHANNEL_BRIDGE_SERVICE,
                context.getString(R.string.channel_bridge_service_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.channel_bridge_service_desc)
                setShowBadge(false)
            }

            val mirrorChannel = NotificationChannel(
                CHANNEL_BAND_MIRROR,
                context.getString(R.string.channel_band_mirror_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.channel_band_mirror_desc)
                enableVibration(false) // Let Mi Band 11 vibrate on wrist instead of rattling phone
                setSound(null, null)
            }

            manager.createNotificationChannel(serviceChannel)
            manager.createNotificationChannel(mirrorChannel)
        }
        channelsCreated = true
    }

    fun hasPostNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun buildBridgeServiceNotification(statusLine: String): Notification {
        ensureChannelsCreated()
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(context, CHANNEL_BRIDGE_SERVICE)
            .setSmallIcon(android.R.drawable.ic_menu_directions)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(statusLine)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    fun postMirrorNavigationNotification(title: String, body: String): Boolean {
        if (!hasPostNotificationPermission()) return false
        ensureChannelsCreated()

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            1,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_BAND_MIRROR)
            .setSmallIcon(android.R.drawable.ic_menu_directions)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        return try {
            NotificationManagerCompat.from(context).notify(MIRROR_ALERT_NOTIFICATION_ID, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun clearMirrorNotification() {
        NotificationManagerCompat.from(context).cancel(MIRROR_ALERT_NOTIFICATION_ID)
    }
}
