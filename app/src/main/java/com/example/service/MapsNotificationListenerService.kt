package com.example.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.BandNavApplication
import com.example.util.MapsIntentHelper
import com.example.util.MapsNotificationParser

class MapsNotificationListenerService : NotificationListenerService() {

    private var lastParsedSummary: String = ""
    private var lastLoggedAtMs: Long = 0L

    override fun onListenerConnected() {
        super.onListenerConnected()
        val repo = (application as? BandNavApplication)?.repository ?: return
        repo.setListenerServiceBound(true)

        // Inspect currently active Google Maps navigation notifications immediately
        try {
            activeNotifications?.forEach { sbn ->
                if (sbn.packageName == MapsIntentHelper.GOOGLE_MAPS_PACKAGE) {
                    val step = MapsNotificationParser.parseNotification(sbn.notification, applicationContext)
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
        val step = MapsNotificationParser.parseNotification(sbn.notification, applicationContext)
        if (step == null) {
            val now = System.currentTimeMillis()
            if (now - lastLoggedAtMs > 10_000L) {
                lastLoggedAtMs = now
                val t = sbn.notification.extras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString().orEmpty()
                val b = sbn.notification.extras?.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString().orEmpty()
                if (t.isNotBlank() || b.isNotBlank()) {
                    repo.appendLog("Google Maps", "Bỏ qua thông báo không phải dẫn đường: ${"$t $b".trim().take(60)}", true)
                }
            }
            return
        }

        val summary = "${step.maneuver.arrowGlyph} ${step.distanceText} ${step.roadName.ifBlank { step.instruction }}".trim()
        val now = System.currentTimeMillis()
        if (summary != lastParsedSummary || (now - lastLoggedAtMs) > 8_000L) {
            lastParsedSummary = summary
            lastLoggedAtMs = now
            repo.appendLog("Google Maps", "Bắt được chỉ đường: $summary", true)
        }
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
                    MapsNotificationParser.parseNotification(it.notification, applicationContext) != null
            } == true
        } catch (_: Exception) {
            false
        }

        if (!stillHasNav) {
            lastParsedSummary = ""
            repo.onGoogleMapsNavigationEnded()
        }
    }
}
