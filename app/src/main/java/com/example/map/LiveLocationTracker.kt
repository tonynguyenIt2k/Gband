package com.example.map

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/**
 * Foreground GPS + Network location tracker backed by Android's built-in LocationManager.
 * Emits real-time coordinates, speed (km/h), and bearing for the in-app BandNav Map.
 */
class LiveLocationTracker(private val context: Context) {

    private val locationManager: LocationManager? =
        context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private val _location = MutableStateFlow<TrackedLocation?>(null)
    val location: StateFlow<TrackedLocation?> = _location.asStateFlow()

    private var isTracking = false

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    private val listener = object : LocationListener {
        override fun onLocationChanged(loc: Location) {
            publishLocation(loc)
        }

        @Deprecated("Deprecated in API 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit
    }

    @SuppressLint("MissingPermission")
    fun startTracking() {
        val lm = locationManager ?: return
        if (!hasLocationPermission()) return

        // Seed immediately with freshest last known location if available
        seedLastKnownLocation(lm)

        if (isTracking) return
        isTracking = true
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    1_200L,
                    2f,
                    listener,
                    Looper.getMainLooper()
                )
            }
        } catch (_: Exception) {
            // Provider unavailable
        }
        try {
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    3_000L,
                    5f,
                    listener,
                    Looper.getMainLooper()
                )
            }
        } catch (_: Exception) {
            // Provider unavailable
        }
    }

    fun stopTracking() {
        if (!isTracking) return
        isTracking = false
        try {
            locationManager?.removeUpdates(listener)
        } catch (_: Exception) {
            // Safe cleanup
        }
    }

    @SuppressLint("MissingPermission")
    fun refreshLastKnownLocation() {
        val lm = locationManager ?: return
        if (!hasLocationPermission()) return
        seedLastKnownLocation(lm)
    }

    @SuppressLint("MissingPermission")
    private fun seedLastKnownLocation(lm: LocationManager) {
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        var best: Location? = null
        for (provider in providers) {
            try {
                val loc = lm.getLastKnownLocation(provider) ?: continue
                if (best == null || loc.time > best.time) {
                    best = loc
                }
            } catch (_: Exception) {
                // Ignored
            }
        }
        if (best != null) {
            publishLocation(best)
        }
    }

    private fun publishLocation(loc: Location) {
        val speedKmh = if (loc.hasSpeed()) {
            (loc.speed * 3.6f).roundToInt().coerceAtLeast(0)
        } else {
            null
        }
        _location.value = TrackedLocation(
            point = GeoPoint(loc.latitude, loc.longitude),
            speedKmh = speedKmh,
            bearingDeg = if (loc.hasBearing()) loc.bearing else (_location.value?.bearingDeg ?: 0f),
            accuracyMeters = loc.accuracy,
            timestampMs = System.currentTimeMillis()
        )
    }
}
