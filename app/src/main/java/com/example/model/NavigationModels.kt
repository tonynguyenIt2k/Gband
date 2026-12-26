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
    val etaClockText: String = "",
    val nextManeuver: ManeuverType? = null,
    val nextDistanceText: String = "",
    val speedLimitKmh: Int = 50,
    val vibrationPulses: Int = 1,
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

enum class AppThemeMode(val labelVi: String) {
    SYSTEM("Theo hệ thống"),
    DARK("Tối (AMOLED)"),
    LIGHT("Sáng")
}

enum class BandDisplayMode(val labelVi: String) {
    TEXT("Chữ"),
    MAP("Bản đồ")
}

enum class MapThemeStyle(val labelVi: String) {
    DARK("Bản đồ tối"),
    LIGHT("Bản đồ sáng")
}

enum class WatchDeviceType(
    val displayNameVi: String,
    val shortLabelVi: String,
    val companionAppName: String,
    val supportsVelaRpk: Boolean
) {
    XIAOMI_BAND_11(
        displayNameVi = "Xiaomi Smart Band 11",
        shortLabelVi = "Mi Band 11",
        companionAppName = "Mi Fitness",
        supportsVelaRpk = true
    ),
    HONOR_CHOICE_WATCH(
        displayNameVi = "Honor Choice Watch 2 Pro",
        shortLabelVi = "Watch 2 Pro",
        companionAppName = "HONOR Health",
        supportsVelaRpk = false
    )
}

enum class WatchBrand(val badgeLabel: String) {
    XIAOMI("Xiaomi"),
    HONOR("Honor"),
    OTHER("BLE")
}

enum class BandScreenProfile(val labelVi: String, val widthPx: Int, val heightPx: Int) {
    BAND_11("Band 11 • 212×520", 212, 520),
    BAND_9_10("Band 9/10 • 192×490", 192, 490),
    HONOR_CHOICE_WATCH("Watch 2 Pro • 390×450", 390, 450)
}

enum class MapQualityZoom(val labelVi: String, val zoomScale: Float) {
    SHARP_NEAR("Sắc nét · Gần", 1.15f),
    SHARP_MEDIUM("Sắc nét · Vừa", 1.0f),
    ECO_FAR("Tiết kiệm · Xa", 0.85f)
}

enum class FontScaleOption(val labelVi: String, val scaleFactor: Float) {
    SMALL("Nhỏ", 0.88f),
    DEFAULT("Mặc định", 1.0f),
    LARGE("Lớn", 1.14f)
}

enum class HeaderInfoOption(val labelVi: String) {
    CLOCK("Giờ"),
    ETA("Thời gian đến"),
    CLOCK_AND_ETA("Giờ · ETA"),
    HIDDEN("Ẩn")
}

enum class SpeedDisplayOption(val labelVi: String) {
    SPEED_AND_CAMERA("Tốc độ · Camera"),
    SPEED_ONLY("Chỉ tốc độ"),
    OFF("Tắt")
}

enum class BrightnessOption(val labelVi: String, val dimOverlayAlpha: Float) {
    FOLLOW_WATCH("Theo đồng hồ", 0f),
    HIGH("Cao 100%", 0f),
    MEDIUM("Vừa 70%", 0.14f),
    NIGHT("Ban đêm 40%", 0.34f)
}

enum class VibrationDistanceOption(val labelVi: String, val thresholdMeters: Int) {
    M100("Rung trước 100 m", 100),
    M200("Rung trước 200 m", 200),
    M300("Rung trước 300 m", 300),
    OFF("Tắt rung", 0)
}

enum class WristOrientation(val labelVi: String, val rotationDegrees: Float) {
    NORMAL("Thường", 0f),
    ROTATED_180("Xoay 180°", 180f)
}

data class BandInterfaceConfig(
    val displayMode: BandDisplayMode = BandDisplayMode.MAP,
    val mapThemeStyle: MapThemeStyle = MapThemeStyle.DARK,
    val mapQualityZoom: MapQualityZoom = MapQualityZoom.SHARP_NEAR,
    val fontScale: FontScaleOption = FontScaleOption.DEFAULT,
    val headerInfo: HeaderInfoOption = HeaderInfoOption.CLOCK,
    val speedDisplay: SpeedDisplayOption = SpeedDisplayOption.SPEED_AND_CAMERA,
    val brightness: BrightnessOption = BrightnessOption.FOLLOW_WATCH,
    val vibrationDistance: VibrationDistanceOption = VibrationDistanceOption.M200,
    val wristOrientation: WristOrientation = WristOrientation.NORMAL
)

data class BleDeviceItem(
    val name: String,
    val address: String,
    val rssi: Int,
    val isXiaomiLikely: Boolean,
    val isBonded: Boolean,
    val lastSeenMs: Long = System.currentTimeMillis(),
    val watchBrand: WatchBrand = if (isXiaomiLikely) WatchBrand.XIAOMI else WatchBrand.OTHER
) {
    val isHonorLikely: Boolean
        get() = watchBrand == WatchBrand.HONOR

    val isSupportedWatchLikely: Boolean
        get() = isXiaomiLikely || isHonorLikely
}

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

    data class CompanionBridge(
        val deviceName: String,
        val address: String,
        val isBonded: Boolean = true,
        val companionAppName: String = "Mi Fitness"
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
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val stripDiacritics: Boolean = false,
    val vibrateOnTurn: Boolean = true,
    val autoReconnect: Boolean = true,
    val foregroundBridgeEnabled: Boolean = true,
    val xiaomiFilterOnly: Boolean = true,
    val lastDeviceName: String? = null,
    val lastDeviceAddress: String? = null,
    val savedPlaces: List<String> = emptyList(),
    val savedMapPlaces: List<com.example.map.PlaceSearchResult> = emptyList(),
    val recentPlaces: List<com.example.map.PlaceSearchResult> = emptyList(),
    val interfaceConfig: BandInterfaceConfig = BandInterfaceConfig(),
    val githubRepoSlug: String = DEFAULT_GITHUB_REPO,
    val autoCheckUpdates: Boolean = true,
    val xiaomiAuthKey: String = "",
    val bandScreenProfile: BandScreenProfile = BandScreenProfile.BAND_11,
    val watchDeviceType: WatchDeviceType = WatchDeviceType.XIAOMI_BAND_11
) {
    companion object {
        const val DEFAULT_GITHUB_REPO = "tonynguyenIt2k/Gband"
    }
}
