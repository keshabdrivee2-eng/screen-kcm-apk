package com.example.model

/**
 * Audio capture mode for synchronized screen recording.
 */
enum class AudioSourceMode(val displayName: String, val requiresMicPermission: Boolean) {
    INTERNAL_AND_MIC("Internal + Mic", true),
    INTERNAL_ONLY("System Audio", true),
    MICROPHONE_ONLY("Microphone", true),
    MUTED("Muted", false)
}

/**
 * Hardware H.264 output video resolution & bitrate profile locked at 30 FPS.
 */
enum class VideoQualityProfile(
    val label: String,
    val maxShortSide: Int,
    val videoBitrateBps: Int
) {
    HD_720P(
        label = "720p HD",
        maxShortSide = 720,
        videoBitrateBps = 4_500_000
    ),
    FHD_1080P(
        label = "1080p FHD",
        maxShortSide = 1080,
        videoBitrateBps = 8_000_000
    )
}

/**
 * Immutable capture configuration passed into ScreenRecordService.
 */
data class RecordingConfig(
    val durationMinutes: Int = 30,
    val audioSource: AudioSourceMode = AudioSourceMode.INTERNAL_AND_MIC,
    val videoQuality: VideoQualityProfile = VideoQualityProfile.HD_720P,
    val autoCleanupTemp: Boolean = true,
    val targetFps: Int = 30
) {
    val durationMs: Long
        get() = durationMinutes.coerceIn(1, 120) * 60_000L
}

/**
 * Type-safe pipeline state shared between ScreenRecordService and Jetpack Compose UI.
 */
sealed interface RecordingPhase {
    data object Idle : RecordingPhase

    data class Recording(
        val elapsedMs: Long,
        val remainingMs: Long,
        val totalDurationMs: Long,
        val framesCaptured: Long,
        val targetFps: Int,
        val tempBufferBytes: Long,
        val audioLevel: Float,
        val activeAudioSource: AudioSourceMode,
        val resolutionLabel: String,
        val bitrateMbps: Float,
        val audioFallbackNote: String? = null
    ) : RecordingPhase {
        val progressFraction: Float
            get() = if (totalDurationMs > 0L) {
                (elapsedMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
            } else 0f
    }

    data class Rendering(
        val progress: Float,
        val stageMessage: String,
        val totalFrames: Long
    ) : RecordingPhase

    data class Completed(
        val outputFileName: String,
        val outputFilePath: String,
        val durationMs: Long,
        val fileSizeBytes: Long,
        val tempBytesFreed: Long,
        val exportedToGallery: Boolean
    ) : RecordingPhase

    data class Error(
        val message: String
    ) : RecordingPhase
}

/**
 * Metadata for a finalized MP4 video file saved on device.
 */
data class RecordedVideo(
    val id: String,
    val fileName: String,
    val filePath: String,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val createdAtMs: Long,
    val width: Int,
    val height: Int,
    val fps: Int = 30,
    val hasAudio: Boolean = true
) {
    val resolutionBadge: String
        get() = if (width > 0 && height > 0) "${minOf(width, height)}p" else "HD"
}
