package com.example.map

import com.example.model.ManeuverType

data class GeoPoint(
    val lat: Double,
    val lon: Double
) {
    companion object {
        // Default initial map center (Hanoi, Vietnam) before first GPS lock
        val DEFAULT_VIETNAM = GeoPoint(21.0285, 105.8542)
    }
}

data class PlaceSearchResult(
    val displayName: String,
    val shortName: String,
    val addressDetail: String,
    val point: GeoPoint
)

data class RouteManeuverStep(
    val index: Int,
    val maneuver: ManeuverType,
    val instructionVi: String,
    val roadName: String,
    val distanceMeters: Int,
    val durationSeconds: Int,
    val location: GeoPoint
)

data class ActiveMapRoute(
    val destinationName: String,
    val origin: GeoPoint,
    val destination: GeoPoint,
    val polyline: List<GeoPoint>,
    val steps: List<RouteManeuverStep>,
    val totalDistanceMeters: Int,
    val totalDurationSeconds: Int,
    val startedAtMs: Long = System.currentTimeMillis()
)

data class TrackedLocation(
    val point: GeoPoint,
    val speedKmh: Int?,
    val bearingDeg: Float,
    val accuracyMeters: Float,
    val timestampMs: Long = System.currentTimeMillis()
)

data class InAppNavigationState(
    val isNavigating: Boolean = false,
    val isCalculatingRoute: Boolean = false,
    val routeError: String? = null,
    val route: ActiveMapRoute? = null,
    val currentStepIndex: Int = 0,
    val distanceToNextTurnMeters: Int = 0,
    val remainingDistanceMeters: Int = 0,
    val remainingDurationSeconds: Int = 0,
    val etaClockText: String = "",
    val currentLocation: TrackedLocation? = null,
    val currentAddressText: String = "",
    val speedLimitKmh: Int = 50,
    val voiceMuted: Boolean = false,
    val mapDarkMode: Boolean = true,
    val searchResults: List<PlaceSearchResult> = emptyList(),
    val isSearchingPlaces: Boolean = false
) {
    val currentStep: RouteManeuverStep?
        get() = route?.steps?.getOrNull(currentStepIndex)

    val nextStep: RouteManeuverStep?
        get() = route?.steps?.getOrNull(currentStepIndex + 1)
}
