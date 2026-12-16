package com.example.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.BandNavApplication
import com.example.util.MapsIntentHelper
import com.example.util.MapsNotificationParser

class MapsNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        val repo = (application as? BandNavApplication)?.repository ?: return
        repo.setListenerServiceBound(true)

        // Inspect currently active Google Maps navigation notifications immediately
        try {
            activeNotifications?.forEach { sbn ->
                if (sbn.packageName == MapsIntentHelper.GOOGLE_MAPS_PACKAGE) {
                    val step = MapsNotificationParser.parseNotification(sbn.notification)
                    if (step != null) {
                        repo.onGoogleMapsNavigationUpdate(step)
                    }
                }
            }
        } catch (_: Exception) {
            // Safe guard
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        val repo = (application as? BandNavApplication)?.repository ?: return
        repo.setListenerServiceBound(false)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        if (sbn == null) return
        if (sbn.packageName != MapsIntentHelper.GOOGLE_MAPS_PACKAGE) return

        val repo = (application as? BandNavApplication)?.repository ?: return
        val step = MapsNotificationParser.parseNotification(sbn.notification) ?: return
        repo.onGoogleMapsNavigationUpdate(step)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
        if (sbn == null) return
        if (sbn.packageName != MapsIntentHelper.GOOGLE_MAPS_PACKAGE) return

        val repo = (application as? BandNavApplication)?.repository ?: return
        val stillHasNav = try {
            activeNotifications?.any {
                it.packageName == MapsIntentHelper.GOOGLE_MAPS_PACKAGE &&
                    MapsNotificationParser.parseNotification(it.notification) != null
            } == true
        } catch (_: Exception) {
            false
        }

        if (!stillHasNav) {
            repo.onGoogleMapsNavigationEnded()
        }
    }
}
