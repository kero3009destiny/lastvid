package com.lastvid.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lastvid.app.model.AppConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "lastvid_config")

class ConfigRepository(private val context: Context) {
    private val configKey = stringPreferencesKey("app_config_json")

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val configFlow: Flow<AppConfig> = context.dataStore.data.map { prefs ->
        val raw = prefs[configKey] ?: return@map AppConfig()
        runCatching {
            json.decodeFromString<AppConfig>(raw)
        }.getOrElse {
            AppConfig()
        }
    }

    suspend fun saveConfig(config: AppConfig) {
        val encoded = json.encodeToString(config)
        context.dataStore.edit { prefs ->
            prefs[configKey] = encoded
        }
    }
}
