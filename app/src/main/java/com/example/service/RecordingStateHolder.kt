package com.example.service

import com.example.model.RecordingPhase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-scoped state bus bridging ScreenRecordService and RecordingViewModel.
 * Ensures live timer, frame counters, audio VU level, and render progress stay
 * synchronized across configuration changes and app relaunches from notification.
 */
object RecordingStateHolder {
    private val _phase = MutableStateFlow<RecordingPhase>(RecordingPhase.Idle)
    val phase: StateFlow<RecordingPhase> = _phase.asStateFlow()

    private val _libraryRefreshSignal = MutableStateFlow(0L)
    val libraryRefreshSignal: StateFlow<Long> = _libraryRefreshSignal.asStateFlow()

    fun updatePhase(newPhase: RecordingPhase) {
        _phase.value = newPhase
    }

    fun resetToIdle() {
        _phase.value = RecordingPhase.Idle
    }

    fun notifyLibraryChanged() {
        _libraryRefreshSignal.value = System.currentTimeMillis()
    }
}
