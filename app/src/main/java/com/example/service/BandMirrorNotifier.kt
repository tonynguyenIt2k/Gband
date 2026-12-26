package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

import java.util.concurrent.atomic.AtomicInteger

class BandMirrorNotifier(private val context: Context) {

    companion object {
        const val CHANNEL_BRIDGE_SERVICE = "bandnav_bridge_service"
        const val CHANNEL_BAND_MIRROR = "bandnav_mirror_alerts"
        const val CHANNEL_HONOR_MIRROR = "bandnav_honor_turn_alerts"
        const val BRIDGE_SERVICE_NOTIFICATION_ID = 1101
        const val MIRROR_ALERT_NOTIFICATION_ID = 1102
        private const val HONOR_MIRROR_ID_START = 1102
        private const val HONOR_MIRROR_ID_COUNT = 8
    }

    @Volatile
    private var channelsCreated = false
    private val honorIdCounter = AtomicInteger(0)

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
                enableVibration(false) // Let watch vibrate on wrist instead of rattling phone
                setSound(null, null)
            }

            // High-importance silent-on-phone channel specifically tuned so HONOR Health's
            // NotificationListener forwards every turn update immediately to Honor Choice Watch.
            val honorChannel = NotificationChannel(
                CHANNEL_HONOR_MIRROR,
                context.getString(R.string.channel_honor_mirror_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.channel_honor_mirror_desc)
                enableVibration(false)
                setSound(null, null)
                setShowBadge(false)
            }

            manager.createNotificationChannel(serviceChannel)
            manager.createNotificationChannel(mirrorChannel)
            manager.createNotificationChannel(honorChannel)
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

    fun postMirrorNavigationNotification(
        title: String,
        body: String,
        honorBurstMode: Boolean = false,
        mapPreviewBitmap: Bitmap? = null
    ): Boolean {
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

        val nm = NotificationManagerCompat.from(context)
        val channelId = if (honorBurstMode) CHANNEL_HONOR_MIRROR else CHANNEL_BAND_MIRROR

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_directions)
            .setContentTitle(title)
            .setContentText(body)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setAutoCancel(true)
            .setOngoing(false)
            .setContentIntent(pendingIntent)

        if (mapPreviewBitmap != null) {
            builder
                .setLargeIcon(mapPreviewBitmap)
                .setStyle(
                    NotificationCompat.BigPictureStyle()
                        .bigPicture(mapPreviewBitmap)
                        .bigLargeIcon(null as Bitmap?)
                        .setBigContentTitle(title)
                        .setSummaryText(body)
                )
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(body))
        }

        val notificationId = if (honorBurstMode) {
            // Cancel older mirror cards and rotate notification ID so HONOR Health treats
            // each turn milestone as a fresh incoming message and vibrates the watch.
            for (i in 0 until HONOR_MIRROR_ID_COUNT) {
                nm.cancel(HONOR_MIRROR_ID_START + i)
            }
            builder
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setOnlyAlertOnce(false)
            HONOR_MIRROR_ID_START + (honorIdCounter.getAndIncrement() % HONOR_MIRROR_ID_COUNT)
        } else {
            builder
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
                .setSilent(true)
            MIRROR_ALERT_NOTIFICATION_ID
        }

        return try {
            nm.notify(notificationId, builder.build())
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun clearMirrorNotification() {
        val nm = NotificationManagerCompat.from(context)
        for (i in 0 until HONOR_MIRROR_ID_COUNT) {
            nm.cancel(HONOR_MIRROR_ID_START + i)
        }
    }
}
