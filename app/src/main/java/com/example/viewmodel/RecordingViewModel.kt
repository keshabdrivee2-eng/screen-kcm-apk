package com.example.viewmodel

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.RecordingSettingsRepository
import com.example.data.SavedVideosRepository
import com.example.model.AudioSourceMode
import com.example.model.RecordedVideo
import com.example.model.RecordingConfig
import com.example.model.RecordingPhase
import com.example.model.VideoQualityProfile
import com.example.service.RecordingStateHolder
import com.example.service.ScreenRecordService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Coordinates capture settings, Foreground Service lifecycle commands, live recording/rendering
 * telemetry, and the Saved Videos library.
 */
class RecordingViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepository = RecordingSettingsRepository(application)
    val videosRepository = SavedVideosRepository(application)

    val config: StateFlow<RecordingConfig> = settingsRepository.configFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = RecordingConfig()
    )

    val phase: StateFlow<RecordingPhase> = RecordingStateHolder.phase

    private val _savedVideos = MutableStateFlow<List<RecordedVideo>>(emptyList())
    val savedVideos: StateFlow<List<RecordedVideo>> = _savedVideos.asStateFlow()

    private val _isLoadingLibrary = MutableStateFlow(false)
    val isLoadingLibrary: StateFlow<Boolean> = _isLoadingLibrary.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    init {
        refreshSavedVideos()
        viewModelScope.launch {
            RecordingStateHolder.libraryRefreshSignal.collectLatest { signal ->
                if (signal > 0L) {
                    refreshSavedVideos()
                }
            }
        }
    }

    fun setDurationMinutes(minutes: Int) {
        viewModelScope.launch {
            settingsRepository.setDurationMinutes(minutes)
        }
    }

    fun setAudioSource(mode: AudioSourceMode) {
        viewModelScope.launch {
            settingsRepository.setAudioSource(mode)
        }
    }

    fun setVideoQuality(profile: VideoQualityProfile) {
        viewModelScope.launch {
            settingsRepository.setVideoQuality(profile)
        }
    }

    fun setAutoCleanupTemp(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAutoCleanupTemp(enabled)
        }
    }

    fun startRecordingService(resultCode: Int, resultData: Intent) {
        val currentConfig = config.value
        val intent = ScreenRecordService.createStartIntent(
            context = getApplication(),
            resultCode = resultCode,
            resultData = resultData,
            config = currentConfig
        )
        ContextCompat.startForegroundService(getApplication(), intent)
    }

    fun stopAndRenderNow() {
        val intent = ScreenRecordService.createStopIntent(getApplication())
        getApplication<Application>().startService(intent)
    }

    fun dismissCompletedOrErrorState() {
        RecordingStateHolder.resetToIdle()
    }

    fun showBannerMessage(message: String) {
        _statusBanner.value = message
    }

    fun clearBannerMessage() {
        _statusBanner.value = null
    }

    fun refreshSavedVideos() {
        viewModelScope.launch {
            _isLoadingLibrary.value = true
            try {
                _savedVideos.value = videosRepository.loadSavedVideos()
            } finally {
                _isLoadingLibrary.value = false
            }
        }
    }

    fun deleteVideo(video: RecordedVideo) {
        viewModelScope.launch {
            val deleted = videosRepository.deleteVideo(video)
            if (deleted) {
                _savedVideos.value = _savedVideos.value.filterNot { it.id == video.id }
                _statusBanner.value = "Deleted ${video.fileName}"
            }
        }
    }

    suspend fun loadThumbnail(filePath: String): Bitmap? {
        return videosRepository.loadThumbnail(filePath)
    }
}
