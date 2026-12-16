package com.example.model

enum class ManeuverType(
    val arrowGlyph: String,
    val vietnameseLabel: String
) {
    STRAIGHT("↑", "Đi thẳng"),
    LEFT("←", "Rẽ trái"),
    RIGHT("→", "Rẽ phải"),
    SLIGHT_LEFT("↖", "Chếch trái"),
    SLIGHT_RIGHT("↗", "Chếch phải"),
    SHARP_LEFT("↰", "Rẽ ngoặt trái"),
    SHARP_RIGHT("↱", "Rẽ ngoặt phải"),
    U_TURN("↺", "Quay đầu"),
    ROUNDABOUT("◎", "Vào vòng xuyến"),
    ARRIVED("★", "Đã đến nơi"),
    UNKNOWN("▲", "Theo lộ trình")
}

data class NavigationStep(
    val maneuver: ManeuverType = ManeuverType.UNKNOWN,
    val distanceText: String = "",
    val distanceMeters: Int? = null,
    val instruction: String = "",
    val roadName: String = "",
    val etaText: String = "",
    val remainingDistance: String = "",
    val timestampMs: Long = System.currentTimeMillis(),
    val isActive: Boolean = false,
    val isTestPayload: Boolean = false
)

enum class TravelMode(
    val googleMapsCode: String,
    val labelVi: String
) {
    MOTORCYCLE("l", "Xe máy"),
    DRIVING("d", "Ô tô"),
    WALKING("w", "Đi bộ"),
    BICYCLING("b", "Xe đạp")
}

enum class DeliveryMode {
    AUTO_HYBRID,
    BLE_DIRECT_ONLY,
    MI_FITNESS_MIRROR
}

data class BleDeviceItem(
    val name: String,
    val address: String,
    val rssi: Int,
    val isXiaomiLikely: Boolean,
    val isBonded: Boolean,
    val lastSeenMs: Long = System.currentTimeMillis()
)

sealed interface BleConnectionState {
    data object Disconnected : BleConnectionState
    data class Connecting(
        val deviceName: String,
        val address: String
    ) : BleConnectionState

    data class Connected(
        val deviceName: String,
        val address: String,
        val batteryPercent: Int? = null,
        val rssi: Int? = null,
        val servicesCount: Int = 0,
        val hasAlertService: Boolean = false,
        val hasImmediateAlert: Boolean = false,
        val firmwareVersion: String? = null
    ) : BleConnectionState
}

data class SyncLogEntry(
    val id: Long,
    val timestampFormatted: String,
    val channel: String,
    val summary: String,
    val success: Boolean
)

data class BandNavPreferences(
    val deliveryMode: DeliveryMode = DeliveryMode.AUTO_HYBRID,
    val stripDiacritics: Boolean = false,
    val vibrateOnTurn: Boolean = true,
    val autoReconnect: Boolean = true,
    val foregroundBridgeEnabled: Boolean = true,
    val xiaomiFilterOnly: Boolean = true,
    val lastDeviceName: String? = null,
    val lastDeviceAddress: String? = null,
    val savedPlaces: List<String> = emptyList()
)
