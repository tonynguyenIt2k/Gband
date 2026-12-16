package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.BandNavPreferences
import com.example.model.DeliveryMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.bandNavDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "bandnav_preferences"
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val DELIVERY_MODE = stringPreferencesKey("delivery_mode")
        val STRIP_DIACRITICS = booleanPreferencesKey("strip_diacritics")
        val VIBRATE_ON_TURN = booleanPreferencesKey("vibrate_on_turn")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        val FOREGROUND_BRIDGE = booleanPreferencesKey("foreground_bridge")
        val XIAOMI_FILTER_ONLY = booleanPreferencesKey("xiaomi_filter_only")
        val LAST_DEVICE_NAME = stringPreferencesKey("last_device_name")
        val LAST_DEVICE_ADDRESS = stringPreferencesKey("last_device_address")
        val SAVED_PLACES = stringPreferencesKey("saved_places")
    }

    val preferencesFlow: Flow<BandNavPreferences> = context.bandNavDataStore.data.map { prefs ->
        val modeName = prefs[Keys.DELIVERY_MODE]
        val deliveryMode = DeliveryMode.entries.firstOrNull { it.name == modeName }
            ?: DeliveryMode.AUTO_HYBRID
        val rawPlaces = prefs[Keys.SAVED_PLACES].orEmpty()
        val places = if (rawPlaces.isBlank()) {
            emptyList()
        } else {
            rawPlaces.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        }
        BandNavPreferences(
            deliveryMode = deliveryMode,
            stripDiacritics = prefs[Keys.STRIP_DIACRITICS] ?: false,
            vibrateOnTurn = prefs[Keys.VIBRATE_ON_TURN] ?: true,
            autoReconnect = prefs[Keys.AUTO_RECONNECT] ?: true,
            foregroundBridgeEnabled = prefs[Keys.FOREGROUND_BRIDGE] ?: true,
            xiaomiFilterOnly = prefs[Keys.XIAOMI_FILTER_ONLY] ?: true,
            lastDeviceName = prefs[Keys.LAST_DEVICE_NAME],
            lastDeviceAddress = prefs[Keys.LAST_DEVICE_ADDRESS],
            savedPlaces = places
        )
    }

    suspend fun setDeliveryMode(mode: DeliveryMode) {
        context.bandNavDataStore.edit { it[Keys.DELIVERY_MODE] = mode.name }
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
}
