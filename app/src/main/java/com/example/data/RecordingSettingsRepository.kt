package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AudioSourceMode
import com.example.model.RecordingConfig
import com.example.model.VideoQualityProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.recordingSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "framecast_settings"
)

/**
 * Persists user capture preferences (default 30-min auto-stop timer, audio source,
 * video quality profile, and temp cache auto-cleanup toggle) via Jetpack DataStore.
 */
class RecordingSettingsRepository(private val context: Context) {

    private object Keys {
        val DURATION_MINUTES = intPreferencesKey("duration_minutes")
        val AUDIO_SOURCE = stringPreferencesKey("audio_source")
        val VIDEO_QUALITY = stringPreferencesKey("video_quality")
        val AUTO_CLEANUP_TEMP = booleanPreferencesKey("auto_cleanup_temp")
    }

    val configFlow: Flow<RecordingConfig> = context.recordingSettingsDataStore.data.map { prefs ->
        val duration = (prefs[Keys.DURATION_MINUTES] ?: 30).coerceIn(1, 120)
        val audio = prefs[Keys.AUDIO_SOURCE]
            ?.let { runCatching { AudioSourceMode.valueOf(it) }.getOrNull() }
            ?: AudioSourceMode.INTERNAL_AND_MIC
        val quality = prefs[Keys.VIDEO_QUALITY]
            ?.let { runCatching { VideoQualityProfile.valueOf(it) }.getOrNull() }
            ?: VideoQualityProfile.HD_720P
        val autoCleanup = prefs[Keys.AUTO_CLEANUP_TEMP] ?: true

        RecordingConfig(
            durationMinutes = duration,
            audioSource = audio,
            videoQuality = quality,
            autoCleanupTemp = autoCleanup,
            targetFps = 30
        )
    }

    suspend fun setDurationMinutes(minutes: Int) {
        context.recordingSettingsDataStore.edit { prefs ->
            prefs[Keys.DURATION_MINUTES] = minutes.coerceIn(1, 120)
        }
    }

    suspend fun setAudioSource(mode: AudioSourceMode) {
        context.recordingSettingsDataStore.edit { prefs ->
            prefs[Keys.AUDIO_SOURCE] = mode.name
        }
    }

    suspend fun setVideoQuality(profile: VideoQualityProfile) {
        context.recordingSettingsDataStore.edit { prefs ->
            prefs[Keys.VIDEO_QUALITY] = profile.name
        }
    }

    suspend fun setAutoCleanupTemp(enabled: Boolean) {
        context.recordingSettingsDataStore.edit { prefs ->
            prefs[Keys.AUTO_CLEANUP_TEMP] = enabled
        }
    }
}
