package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AppThemeId
import com.example.model.UserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "avanevis_settings")

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val GEMINI_API_KEY = stringPreferencesKey("gemini_api_key")
        val ACTIVE_API_MODEL = stringPreferencesKey("active_api_model")
        val AVAILABLE_MODELS = stringPreferencesKey("available_api_models")
        val THEME_ID = stringPreferencesKey("theme_id")
        val SOURCE_LANG = stringPreferencesKey("source_language_code")
        val TARGET_LANG = stringPreferencesKey("target_language_code")
        val SLOW_INTERNET_MODE = booleanPreferencesKey("slow_internet_mode")
        val CONTINUOUS_APPEND = booleanPreferencesKey("continuous_append_mode")
        val AUTO_SCROLL = booleanPreferencesKey("auto_scroll")
        val DUAL_LANGUAGE = booleanPreferencesKey("dual_language_output")
        val TEXT_SCALE_PERCENT = intPreferencesKey("text_scale_percent")
        val CHUNK_DURATION_MS = intPreferencesKey("chunk_duration_ms")
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(androidx.datastore.preferences.core.emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val themeName = prefs[Keys.THEME_ID] ?: AppThemeId.OBSIDIAN_ORANGE.name
            val themeId = runCatching { AppThemeId.valueOf(themeName) }
                .getOrDefault(AppThemeId.OBSIDIAN_ORANGE)

            val modelsRaw = prefs[Keys.AVAILABLE_MODELS].orEmpty()
            val availableModels = if (modelsRaw.isBlank()) {
                emptyList()
            } else {
                modelsRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            }

            UserPreferences(
                geminiApiKey = prefs[Keys.GEMINI_API_KEY] ?: "",
                activeApiModel = prefs[Keys.ACTIVE_API_MODEL] ?: "gemini-2.5-flash-lite",
                availableModels = availableModels,
                themeId = themeId,
                sourceLanguageCode = prefs[Keys.SOURCE_LANG] ?: "auto",
                targetLanguageCode = prefs[Keys.TARGET_LANG] ?: "fa",
                slowInternetMode = prefs[Keys.SLOW_INTERNET_MODE] ?: true,
                continuousAppendMode = prefs[Keys.CONTINUOUS_APPEND] ?: true,
                autoScroll = prefs[Keys.AUTO_SCROLL] ?: true,
                dualLanguageOutput = prefs[Keys.DUAL_LANGUAGE] ?: false,
                textScalePercent = (prefs[Keys.TEXT_SCALE_PERCENT] ?: 100).coerceIn(80, 160),
                chunkDurationMs = (prefs[Keys.CHUNK_DURATION_MS] ?: 1100).coerceIn(700, 4000)
            )
        }

    suspend fun setGeminiApiKey(apiKey: String) {
        context.dataStore.edit { it[Keys.GEMINI_API_KEY] = apiKey.trim() }
    }

    suspend fun setActiveApiModel(modelName: String) {
        context.dataStore.edit { it[Keys.ACTIVE_API_MODEL] = modelName.trim() }
    }

    suspend fun setAvailableModels(models: List<String>) {
        context.dataStore.edit {
            it[Keys.AVAILABLE_MODELS] = models.map { m -> m.trim() }.filter { m -> m.isNotEmpty() }.distinct().joinToString(",")
        }
    }

    suspend fun setTheme(themeId: AppThemeId) {
        context.dataStore.edit { it[Keys.THEME_ID] = themeId.name }
    }

    suspend fun setSourceLanguage(code: String) {
        context.dataStore.edit { it[Keys.SOURCE_LANG] = code }
    }

    suspend fun setTargetLanguage(code: String) {
        context.dataStore.edit { it[Keys.TARGET_LANG] = code }
    }

    suspend fun setSlowInternetMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SLOW_INTERNET_MODE] = enabled }
    }

    suspend fun setContinuousAppendMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.CONTINUOUS_APPEND] = enabled }
    }

    suspend fun setAutoScroll(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_SCROLL] = enabled }
    }

    suspend fun setDualLanguageOutput(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DUAL_LANGUAGE] = enabled }
    }

    suspend fun setTextScalePercent(percent: Int) {
        context.dataStore.edit { it[Keys.TEXT_SCALE_PERCENT] = percent.coerceIn(80, 160) }
    }

    suspend fun setChunkDurationMs(durationMs: Int) {
        context.dataStore.edit { it[Keys.CHUNK_DURATION_MS] = durationMs.coerceIn(700, 4000) }
    }
}
