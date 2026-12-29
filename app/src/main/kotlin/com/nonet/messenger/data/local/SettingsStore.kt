package com.nonet.messenger.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import com.nonet.messenger.domain.model.AppSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "nonet_settings")

class SettingsStore(private val context: Context) {

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            onboardingCompleted = prefs[KEY_ONBOARDING_DONE] ?: false,
            deviceVisible = prefs[KEY_DEVICE_VISIBLE] ?: true,
            backgroundDiscoveryEnabled = prefs[KEY_BG_DISCOVERY] ?: false,
            requireConnectionApproval = prefs[KEY_REQUIRE_APPROVAL] ?: true,
            relayEnabled = prefs[KEY_RELAY_ENABLED] ?: true
        )
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.settingsDataStore.edit { it[KEY_ONBOARDING_DONE] = completed }
    }

    suspend fun setDeviceVisible(visible: Boolean) {
        context.settingsDataStore.edit { it[KEY_DEVICE_VISIBLE] = visible }
    }

    suspend fun setBackgroundDiscoveryEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_BG_DISCOVERY] = enabled }
    }

    suspend fun setRequireConnectionApproval(required: Boolean) {
        context.settingsDataStore.edit { it[KEY_REQUIRE_APPROVAL] = required }
    }

    suspend fun setRelayEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_RELAY_ENABLED] = enabled }
    }

    companion object {
        private val KEY_ONBOARDING_DONE = booleanPreferencesKey("onboarding_completed")
        private val KEY_DEVICE_VISIBLE = booleanPreferencesKey("device_visible")
        private val KEY_BG_DISCOVERY = booleanPreferencesKey("background_discovery_enabled")
        private val KEY_REQUIRE_APPROVAL = booleanPreferencesKey("require_connection_approval")
        private val KEY_RELAY_ENABLED = booleanPreferencesKey("relay_enabled")
    }
}
