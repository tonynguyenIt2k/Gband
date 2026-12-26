package com.example.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import com.example.model.TravelMode
import com.example.service.MapsNotificationListenerService

object MapsIntentHelper {

    const val GOOGLE_MAPS_PACKAGE = "com.google.android.apps.maps"
    const val MI_FITNESS_GLOBAL_PACKAGE = "com.xiaomi.wearable"
    const val MI_FITNESS_CN_PACKAGE = "com.mi.health"
    const val ZEPP_LIFE_PACKAGE = "com.xiaomi.hm.health"
    const val HONOR_HEALTH_GLOBAL_PACKAGE = "com.hihonor.health"
    const val HONOR_HEALTH_CN_PACKAGE = "com.honor.health"

    fun isGoogleMapsInstalled(context: Context): Boolean {
        return isPackageInstalled(context, GOOGLE_MAPS_PACKAGE)
    }

    fun isMiFitnessInstalled(context: Context): Boolean {
        return isPackageInstalled(context, MI_FITNESS_GLOBAL_PACKAGE) ||
            isPackageInstalled(context, MI_FITNESS_CN_PACKAGE) ||
            isPackageInstalled(context, ZEPP_LIFE_PACKAGE)
    }

    fun isHonorHealthInstalled(context: Context): Boolean {
        return isPackageInstalled(context, HONOR_HEALTH_GLOBAL_PACKAGE) ||
            isPackageInstalled(context, HONOR_HEALTH_CN_PACKAGE)
    }

    private fun isPackageInstalled(context: Context, packageName: String): Boolean {
        return try {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val enabledListeners = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ).orEmpty()
        val expectedComponent = ComponentName(
            context,
            MapsNotificationListenerService::class.java
        ).flattenToString()
        val shortComponent = "${context.packageName}/${MapsNotificationListenerService::class.java.name}"
        return enabledListeners.contains(expectedComponent) ||
            enabledListeners.contains(shortComponent)
    }

    fun openNotificationListenerSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun launchGoogleMapsNavigation(
        context: Context,
        destination: String,
        travelMode: TravelMode
    ): Boolean {
        val trimmed = destination.trim()
        val uri = if (trimmed.isEmpty()) {
            Uri.parse("https://maps.google.com")
        } else {
            val encoded = Uri.encode(trimmed)
            Uri.parse("google.navigation:q=$encoded&mode=${travelMode.googleMapsCode}")
        }

        val mapIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            if (isGoogleMapsInstalled(context)) {
                setPackage(GOOGLE_MAPS_PACKAGE)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return try {
            context.startActivity(mapIntent)
            true
        } catch (_: Exception) {
            val webUri = if (trimmed.isEmpty()) {
                Uri.parse("https://www.google.com/maps")
            } else {
                Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${Uri.encode(trimmed)}")
            }
            val fallback = Intent(Intent.ACTION_VIEW, webUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(fallback)
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    fun openMiFitnessApp(context: Context): Boolean {
        val candidates = listOf(
            MI_FITNESS_GLOBAL_PACKAGE,
            MI_FITNESS_CN_PACKAGE,
            ZEPP_LIFE_PACKAGE
        )
        val launchIntent = candidates.firstNotNullOfOrNull { pkg ->
            context.packageManager.getLaunchIntentForPackage(pkg)
        }
        val intent = launchIntent ?: Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://play.google.com/store/apps/details?id=$MI_FITNESS_GLOBAL_PACKAGE")
        )

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun openHonorHealthApp(context: Context): Boolean {
        val candidates = listOf(
            HONOR_HEALTH_GLOBAL_PACKAGE,
            HONOR_HEALTH_CN_PACKAGE
        )
        val launchIntent = candidates.firstNotNullOfOrNull { pkg ->
            context.packageManager.getLaunchIntentForPackage(pkg)
        }
        val intent = launchIntent ?: Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://play.google.com/store/apps/details?id=$HONOR_HEALTH_GLOBAL_PACKAGE")
        )

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
