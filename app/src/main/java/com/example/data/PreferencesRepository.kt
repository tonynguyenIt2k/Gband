package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AppThemeMode
import com.example.model.BandDisplayMode
import com.example.model.BandInterfaceConfig
import com.example.model.BandNavPreferences
import com.example.model.BandScreenProfile
import com.example.model.BrightnessOption
import com.example.model.DeliveryMode
import com.example.model.FontScaleOption
import com.example.model.HeaderInfoOption
import com.example.model.MapQualityZoom
import com.example.model.MapThemeStyle
import com.example.model.SpeedDisplayOption
import com.example.model.VibrationDistanceOption
import com.example.model.WatchDeviceType
import com.example.map.GeoPoint
import com.example.map.PlaceSearchResult
import com.example.model.WristOrientation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.bandNavDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "bandnav_preferences"
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val DELIVERY_MODE = stringPreferencesKey("delivery_mode")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val STRIP_DIACRITICS = booleanPreferencesKey("strip_diacritics")
        val VIBRATE_ON_TURN = booleanPreferencesKey("vibrate_on_turn")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        val FOREGROUND_BRIDGE = booleanPreferencesKey("foreground_bridge")
        val XIAOMI_FILTER_ONLY = booleanPreferencesKey("xiaomi_filter_only")
        val LAST_DEVICE_NAME = stringPreferencesKey("last_device_name")
        val LAST_DEVICE_ADDRESS = stringPreferencesKey("last_device_address")
        val SAVED_PLACES = stringPreferencesKey("saved_places")
        val SAVED_MAP_PLACES_JSON = stringPreferencesKey("saved_map_places_json")
        val RECENT_PLACES_JSON = stringPreferencesKey("recent_places_json")

        // Watch interface customizer keys
        val UI_DISPLAY_MODE = stringPreferencesKey("ui_display_mode")
        val UI_MAP_THEME = stringPreferencesKey("ui_map_theme")
        val UI_MAP_ZOOM = stringPreferencesKey("ui_map_zoom")
        val UI_FONT_SCALE = stringPreferencesKey("ui_font_scale")
        val UI_HEADER_INFO = stringPreferencesKey("ui_header_info")
        val UI_SPEED_DISPLAY = stringPreferencesKey("ui_speed_display")
        val UI_BRIGHTNESS = stringPreferencesKey("ui_brightness")
        val UI_VIBRATION_DISTANCE = stringPreferencesKey("ui_vibration_distance")
        val UI_WRIST_ORIENTATION = stringPreferencesKey("ui_wrist_orientation")

        // GitHub auto-update keys
        val GITHUB_REPO_SLUG = stringPreferencesKey("github_repo_slug")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")

        // Xiaomi Vela QuickApp & Watch Model keys
        val XIAOMI_AUTH_KEY = stringPreferencesKey("xiaomi_auth_key")
        val BAND_SCREEN_PROFILE = stringPreferencesKey("band_screen_profile")
        val WATCH_DEVICE_TYPE = stringPreferencesKey("watch_device_type")
    }

    val preferencesFlow: Flow<BandNavPreferences> = context.bandNavDataStore.data.map { prefs ->
        val deliveryMode = DeliveryMode.entries.firstOrNull { it.name == prefs[Keys.DELIVERY_MODE] }
            ?: DeliveryMode.AUTO_HYBRID
        val themeMode = AppThemeMode.entries.firstOrNull { it.name == prefs[Keys.THEME_MODE] }
            ?: AppThemeMode.DARK

        val rawPlaces = prefs[Keys.SAVED_PLACES].orEmpty()
        val places = if (rawPlaces.isBlank()) {
            emptyList()
        } else {
            rawPlaces.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        }

        val interfaceConfig = BandInterfaceConfig(
            displayMode = BandDisplayMode.entries.firstOrNull { it.name == prefs[Keys.UI_DISPLAY_MODE] }
                ?: BandDisplayMode.MAP,
            mapThemeStyle = MapThemeStyle.entries.firstOrNull { it.name == prefs[Keys.UI_MAP_THEME] }
                ?: MapThemeStyle.DARK,
            mapQualityZoom = MapQualityZoom.entries.firstOrNull { it.name == prefs[Keys.UI_MAP_ZOOM] }
                ?: MapQualityZoom.SHARP_NEAR,
            fontScale = FontScaleOption.entries.firstOrNull { it.name == prefs[Keys.UI_FONT_SCALE] }
                ?: FontScaleOption.DEFAULT,
            headerInfo = HeaderInfoOption.entries.firstOrNull { it.name == prefs[Keys.UI_HEADER_INFO] }
                ?: HeaderInfoOption.CLOCK,
            speedDisplay = SpeedDisplayOption.entries.firstOrNull { it.name == prefs[Keys.UI_SPEED_DISPLAY] }
                ?: SpeedDisplayOption.SPEED_AND_CAMERA,
            brightness = BrightnessOption.entries.firstOrNull { it.name == prefs[Keys.UI_BRIGHTNESS] }
                ?: BrightnessOption.FOLLOW_WATCH,
            vibrationDistance = VibrationDistanceOption.entries.firstOrNull { it.name == prefs[Keys.UI_VIBRATION_DISTANCE] }
                ?: VibrationDistanceOption.M200,
            wristOrientation = WristOrientation.entries.firstOrNull { it.name == prefs[Keys.UI_WRIST_ORIENTATION] }
                ?: WristOrientation.NORMAL
        )

        val screenProfile = BandScreenProfile.entries.firstOrNull { it.name == prefs[Keys.BAND_SCREEN_PROFILE] }
            ?: BandScreenProfile.BAND_11
        val watchDeviceType = WatchDeviceType.entries.firstOrNull { it.name == prefs[Keys.WATCH_DEVICE_TYPE] }
            ?: WatchDeviceType.XIAOMI_BAND_11

        BandNavPreferences(
            deliveryMode = deliveryMode,
            themeMode = themeMode,
            stripDiacritics = prefs[Keys.STRIP_DIACRITICS] ?: false,
            vibrateOnTurn = prefs[Keys.VIBRATE_ON_TURN] ?: true,
            autoReconnect = prefs[Keys.AUTO_RECONNECT] ?: true,
            foregroundBridgeEnabled = prefs[Keys.FOREGROUND_BRIDGE] ?: true,
            xiaomiFilterOnly = prefs[Keys.XIAOMI_FILTER_ONLY] ?: true,
            lastDeviceName = prefs[Keys.LAST_DEVICE_NAME],
            lastDeviceAddress = prefs[Keys.LAST_DEVICE_ADDRESS],
            savedPlaces = places,
            savedMapPlaces = decodePlaceList(prefs[Keys.SAVED_MAP_PLACES_JSON]),
            recentPlaces = decodePlaceList(prefs[Keys.RECENT_PLACES_JSON]),
            interfaceConfig = interfaceConfig,
            githubRepoSlug = prefs[Keys.GITHUB_REPO_SLUG]
                ?.takeIf { it.isNotBlank() }
                ?: BandNavPreferences.DEFAULT_GITHUB_REPO,
            autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true,
            xiaomiAuthKey = prefs[Keys.XIAOMI_AUTH_KEY].orEmpty(),
            bandScreenProfile = screenProfile,
            watchDeviceType = watchDeviceType
        )
    }

    suspend fun setDeliveryMode(mode: DeliveryMode) {
        context.bandNavDataStore.edit { it[Keys.DELIVERY_MODE] = mode.name }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.bandNavDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setStripDiacritics(enabled: Boolean) {
        context.bandNavDataStore.edit { it[Keys.STRIP_DIACRITICS] = enabled }
    }

    suspend fun setVibrateOnTurn(enabled: Boolean) {
        context.bandNavDataStore.edit { it[Keys.VIBRATE_ON_TURN] = enabled }
    }

    suspend fun setAutoReconnect(enabled: Boolean) {
        context.bandNavDataStore.edit { it[Keys.AUTO_RECONNECT] = enabled }
    }

    suspend fun setForegroundBridgeEnabled(enabled: Boolean) {
        context.bandNavDataStore.edit { it[Keys.FOREGROUND_BRIDGE] = enabled }
    }

    suspend fun setXiaomiFilterOnly(enabled: Boolean) {
        context.bandNavDataStore.edit { it[Keys.XIAOMI_FILTER_ONLY] = enabled }
    }

    suspend fun setDisplayMode(mode: BandDisplayMode) {
        context.bandNavDataStore.edit { it[Keys.UI_DISPLAY_MODE] = mode.name }
    }

    suspend fun setMapQualityZoom(option: MapQualityZoom) {
        context.bandNavDataStore.edit { it[Keys.UI_MAP_ZOOM] = option.name }
    }

    suspend fun setFontScale(option: FontScaleOption) {
        context.bandNavDataStore.edit { it[Keys.UI_FONT_SCALE] = option.name }
    }

    suspend fun setHeaderInfo(option: HeaderInfoOption) {
        context.bandNavDataStore.edit { it[Keys.UI_HEADER_INFO] = option.name }
    }

    suspend fun setSpeedDisplay(option: SpeedDisplayOption) {
        context.bandNavDataStore.edit { it[Keys.UI_SPEED_DISPLAY] = option.name }
    }

    suspend fun setBrightness(option: BrightnessOption) {
        context.bandNavDataStore.edit { it[Keys.UI_BRIGHTNESS] = option.name }
    }

    suspend fun setVibrationDistance(option: VibrationDistanceOption) {
        context.bandNavDataStore.edit {
            it[Keys.UI_VIBRATION_DISTANCE] = option.name
            it[Keys.VIBRATE_ON_TURN] = option != VibrationDistanceOption.OFF
        }
    }

    suspend fun setWristOrientation(option: WristOrientation) {
        context.bandNavDataStore.edit { it[Keys.UI_WRIST_ORIENTATION] = option.name }
    }

    suspend fun resetInterfaceConfig() {
        val defaults = BandInterfaceConfig()
        context.bandNavDataStore.edit {
            it[Keys.UI_DISPLAY_MODE] = defaults.displayMode.name
            it[Keys.UI_MAP_ZOOM] = defaults.mapQualityZoom.name
            it[Keys.UI_FONT_SCALE] = defaults.fontScale.name
            it[Keys.UI_HEADER_INFO] = defaults.headerInfo.name
            it[Keys.UI_SPEED_DISPLAY] = defaults.speedDisplay.name
            it[Keys.UI_BRIGHTNESS] = defaults.brightness.name
            it[Keys.UI_VIBRATION_DISTANCE] = defaults.vibrationDistance.name
            it[Keys.UI_WRIST_ORIENTATION] = defaults.wristOrientation.name
            it[Keys.VIBRATE_ON_TURN] = true
        }
    }

    suspend fun saveLastDevice(name: String, address: String) {
        context.bandNavDataStore.edit {
            it[Keys.LAST_DEVICE_NAME] = name
            it[Keys.LAST_DEVICE_ADDRESS] = address
        }
    }

    suspend fun clearLastDevice() {
        context.bandNavDataStore.edit {
            it.remove(Keys.LAST_DEVICE_NAME)
            it.remove(Keys.LAST_DEVICE_ADDRESS)
        }
    }

    suspend fun addSavedPlace(place: String) {
        val cleaned = place.trim().replace("\n", " ")
        if (cleaned.isEmpty()) return
        context.bandNavDataStore.edit { prefs ->
            val current = prefs[Keys.SAVED_PLACES].orEmpty()
                .split("\n")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (current.none { it.equals(cleaned, ignoreCase = true) }) {
                val updated = (listOf(cleaned) + current).take(8)
                prefs[Keys.SAVED_PLACES] = updated.joinToString("\n")
            }
        }
    }

    suspend fun removeSavedPlace(place: String) {
        context.bandNavDataStore.edit { prefs ->
            val updated = prefs[Keys.SAVED_PLACES].orEmpty()
                .split("\n")
                .map { it.trim() }
                .filter { it.isNotEmpty() && it != place }
            prefs[Keys.SAVED_PLACES] = updated.joinToString("\n")
        }
    }

    suspend fun setMapThemeStyle(style: MapThemeStyle) {
        context.bandNavDataStore.edit { it[Keys.UI_MAP_THEME] = style.name }
    }

    suspend fun setXiaomiAuthKey(key: String) {
        val cleaned = key.trim().replace(" ", "").lowercase()
        context.bandNavDataStore.edit { it[Keys.XIAOMI_AUTH_KEY] = cleaned }
    }

    suspend fun setBandScreenProfile(profile: BandScreenProfile) {
        context.bandNavDataStore.edit { it[Keys.BAND_SCREEN_PROFILE] = profile.name }
    }

    suspend fun setWatchDeviceType(type: WatchDeviceType) {
        context.bandNavDataStore.edit {
            it[Keys.WATCH_DEVICE_TYPE] = type.name
            if (type == WatchDeviceType.HONOR_CHOICE_WATCH) {
                it[Keys.BAND_SCREEN_PROFILE] = BandScreenProfile.HONOR_CHOICE_WATCH.name
            } else if (it[Keys.BAND_SCREEN_PROFILE] == BandScreenProfile.HONOR_CHOICE_WATCH.name) {
                it[Keys.BAND_SCREEN_PROFILE] = BandScreenProfile.BAND_11.name
            }
        }
    }

    suspend fun setGitHubRepoSlug(slug: String) {
        context.bandNavDataStore.edit { it[Keys.GITHUB_REPO_SLUG] = slug.trim() }
    }

    suspend fun setAutoCheckUpdates(enabled: Boolean) {
        context.bandNavDataStore.edit { it[Keys.AUTO_CHECK_UPDATES] = enabled }
    }

    suspend fun addRecentPlace(place: PlaceSearchResult) {
        context.bandNavDataStore.edit { prefs ->
            val current = decodePlaceList(prefs[Keys.RECENT_PLACES_JSON])
                .filterNot { it.shortName.equals(place.shortName, ignoreCase = true) &&
                    kotlin.math.abs(it.point.lat - place.point.lat) < 0.0005 &&
                    kotlin.math.abs(it.point.lon - place.point.lon) < 0.0005 }
            val updated = (listOf(place) + current).take(15)
            prefs[Keys.RECENT_PLACES_JSON] = encodePlaceList(updated)
        }
    }

    suspend fun removeRecentPlace(place: PlaceSearchResult) {
        context.bandNavDataStore.edit { prefs ->
            val updated = decodePlaceList(prefs[Keys.RECENT_PLACES_JSON])
                .filterNot { it.shortName == place.shortName && it.addressDetail == place.addressDetail }
            prefs[Keys.RECENT_PLACES_JSON] = encodePlaceList(updated)
        }
    }

    suspend fun clearRecentPlaces() {
        context.bandNavDataStore.edit { prefs ->
            prefs[Keys.RECENT_PLACES_JSON] = "[]"
        }
    }

    suspend fun toggleSavedMapPlace(place: PlaceSearchResult): Boolean {
        var isNowSaved = false
        context.bandNavDataStore.edit { prefs ->
            val current = decodePlaceList(prefs[Keys.SAVED_MAP_PLACES_JSON])
            val exists = current.any {
                it.shortName.equals(place.shortName, ignoreCase = true) &&
                    kotlin.math.abs(it.point.lat - place.point.lat) < 0.0005 &&
                    kotlin.math.abs(it.point.lon - place.point.lon) < 0.0005
            }
            val updated = if (exists) {
                isNowSaved = false
                current.filterNot {
                    it.shortName.equals(place.shortName, ignoreCase = true) &&
                        kotlin.math.abs(it.point.lat - place.point.lat) < 0.0005 &&
                        kotlin.math.abs(it.point.lon - place.point.lon) < 0.0005
                }
            } else {
                isNowSaved = true
                (listOf(place) + current).take(20)
            }
            prefs[Keys.SAVED_MAP_PLACES_JSON] = encodePlaceList(updated)
        }
        return isNowSaved
    }

    suspend fun saveHomeMapPlace(place: PlaceSearchResult) {
        val homeEntry = place.copy(
            shortName = "Nhà • ${place.shortName}"
        )
        context.bandNavDataStore.edit { prefs ->
            val current = decodePlaceList(prefs[Keys.SAVED_MAP_PLACES_JSON])
                .filterNot { it.shortName.startsWith("Nhà • ") }
            val updated = (listOf(homeEntry) + current).take(20)
            prefs[Keys.SAVED_MAP_PLACES_JSON] = encodePlaceList(updated)
        }
    }

    private fun encodePlaceList(places: List<PlaceSearchResult>): String {
        val arr = JSONArray()
        for (p in places) {
            arr.put(
                JSONObject().apply {
                    put("displayName", p.displayName)
                    put("shortName", p.shortName)
                    put("addressDetail", p.addressDetail)
                    put("lat", p.point.lat)
                    put("lon", p.point.lon)
                }
            )
        }
        return arr.toString()
    }

    private fun decodePlaceList(raw: String?): List<PlaceSearchResult> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<PlaceSearchResult>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val shortName = o.optString("shortName").trim()
                if (shortName.isEmpty()) continue
                list += PlaceSearchResult(
                    displayName = o.optString("displayName", shortName),
                    shortName = shortName,
                    addressDetail = o.optString("addressDetail", shortName),
                    point = GeoPoint(
                        lat = o.optDouble("lat", GeoPoint.DEFAULT_VIETNAM.lat),
                        lon = o.optDouble("lon", GeoPoint.DEFAULT_VIETNAM.lon)
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }
}
