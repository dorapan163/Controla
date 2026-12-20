package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AgentConfig
import com.example.model.CoordinateMode
import com.example.model.LlmBackendPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.agentDataStore: DataStore<Preferences> by preferencesDataStore(name = "s3_agent_prefs")

class AgentPreferences(private val context: Context) {
    private object Keys {
        val BACKEND_PRESET = stringPreferencesKey("backend_preset")
        val BASE_URL = stringPreferencesKey("base_url")
        val API_KEY = stringPreferencesKey("api_key")
        val MODEL_NAME = stringPreferencesKey("model_name")
        val SYSTEM_PROMPT = stringPreferencesKey("system_prompt")
        val MAX_STEPS = intPreferencesKey("max_steps")
        val ACTION_DELAY_MS = intPreferencesKey("action_delay_ms")
        val JPEG_QUALITY = intPreferencesKey("jpeg_quality")
        val CAPTURE_WIDTH = intPreferencesKey("capture_width")
        val COORDINATE_MODE = stringPreferencesKey("coordinate_mode")
        val GAIN_X = floatPreferencesKey("gain_x")
        val GAIN_Y = floatPreferencesKey("gain_y")
        val SCREEN_WIDTH = intPreferencesKey("screen_width")
        val SCREEN_HEIGHT = intPreferencesKey("screen_height")
    }

    val configFlow: Flow<AgentConfig> = context.agentDataStore.data.map { prefs ->
        val presetName = prefs[Keys.BACKEND_PRESET] ?: LlmBackendPreset.OLLAMA.name
        val preset = runCatching { LlmBackendPreset.valueOf(presetName) }.getOrDefault(LlmBackendPreset.OLLAMA)
        val coordRaw = prefs[Keys.COORDINATE_MODE] ?: CoordinateMode.ABSOLUTE.wireValue
        val coordMode = if (coordRaw == CoordinateMode.RELATIVE.wireValue) {
            CoordinateMode.RELATIVE
        } else {
            CoordinateMode.ABSOLUTE
        }
        AgentConfig(
            backendPreset = preset,
            baseUrl = prefs[Keys.BASE_URL] ?: preset.defaultBaseUrl,
            apiKey = prefs[Keys.API_KEY] ?: "",
            modelName = prefs[Keys.MODEL_NAME] ?: preset.defaultModel,
            systemPrompt = prefs[Keys.SYSTEM_PROMPT] ?: AgentConfig.DEFAULT_SYSTEM_PROMPT,
            maxSteps = (prefs[Keys.MAX_STEPS] ?: 15).coerceIn(1, 50),
            actionDelayMs = (prefs[Keys.ACTION_DELAY_MS] ?: 900).coerceIn(250, 4000),
            jpegQuality = (prefs[Keys.JPEG_QUALITY] ?: 72).coerceIn(30, 95),
            captureWidth = (prefs[Keys.CAPTURE_WIDTH] ?: 540).coerceIn(360, 1080),
            coordinateMode = coordMode,
            gainX = (prefs[Keys.GAIN_X] ?: 1.0f).coerceIn(0.2f, 4.0f),
            gainY = (prefs[Keys.GAIN_Y] ?: 1.0f).coerceIn(0.2f, 4.0f),
            screenWidth = (prefs[Keys.SCREEN_WIDTH] ?: 1080).coerceIn(480, 3200),
            screenHeight = (prefs[Keys.SCREEN_HEIGHT] ?: 2400).coerceIn(640, 4000),
        )
    }

    suspend fun saveConfig(config: AgentConfig) {
        context.agentDataStore.edit { prefs ->
            prefs[Keys.BACKEND_PRESET] = config.backendPreset.name
            prefs[Keys.BASE_URL] = config.baseUrl.trim()
            prefs[Keys.API_KEY] = config.apiKey.trim()
            prefs[Keys.MODEL_NAME] = config.modelName.trim()
            prefs[Keys.SYSTEM_PROMPT] = config.systemPrompt
            prefs[Keys.MAX_STEPS] = config.maxSteps.coerceIn(1, 50)
            prefs[Keys.ACTION_DELAY_MS] = config.actionDelayMs.coerceIn(250, 4000)
            prefs[Keys.JPEG_QUALITY] = config.jpegQuality.coerceIn(30, 95)
            prefs[Keys.CAPTURE_WIDTH] = config.captureWidth.coerceIn(360, 1080)
            prefs[Keys.COORDINATE_MODE] = config.coordinateMode.wireValue
            prefs[Keys.GAIN_X] = config.gainX.coerceIn(0.2f, 4.0f)
            prefs[Keys.GAIN_Y] = config.gainY.coerceIn(0.2f, 4.0f)
            prefs[Keys.SCREEN_WIDTH] = config.screenWidth
            prefs[Keys.SCREEN_HEIGHT] = config.screenHeight
        }
    }
}
