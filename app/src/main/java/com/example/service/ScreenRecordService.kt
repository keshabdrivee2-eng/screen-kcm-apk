package com.example.service

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.media.AudioEncoderTrack
import com.example.media.VideoAudioMuxer
import com.example.media.VideoEncoderTrack
import com.example.model.AudioSourceMode
import com.example.model.RecordingConfig
import com.example.model.RecordingPhase
import com.example.model.VideoQualityProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Foreground Service managing 30 FPS screen capture, synchronized audio encoding,
 * configurable auto-stop countdown timer (default 30 minutes), and automatic MP4 rendering.
 *
 * Strictly complies with Android 14+ (API 34-36) MediaProjection & Foreground Service rules:
 * 1. Calls startForeground() with exact permitted FGS types BEFORE requesting MediaProjection.
 * 2. Registers MediaProjection.Callback BEFORE creating the VirtualDisplay.
 * 3. Cleans up WakeLock, VirtualDisplay, MediaProjection, and temporary cache reliably.
 */
class ScreenRecordService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var videoTrack: VideoEncoderTrack? = null
    private var audioTrack: AudioEncoderTrack? = null
    private var timerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var tempVideoFile: File? = null
    private var tempAudioFile: File? = null
    private var activeConfig: RecordingConfig = RecordingConfig()
    private var activeResolutionLabel: String = "720p"

    private val isRecording = AtomicBoolean(false)
    private val isStoppingOrRendering = AtomicBoolean(false)

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            Log.i(TAG, "MediaProjection stopped by system or user; triggering MP4 render")
            if (isRecording.get() && !isStoppingOrRendering.get()) {
                stopCaptureAndRender()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                if (isRecording.get() || isStoppingOrRendering.get()) {
                    Log.w(TAG, "Session already active; ignoring duplicate START")
                    return START_NOT_STICKY
                }
                handleStartCommand(intent)
            }

            ACTION_STOP_AND_RENDER -> {
                if (isRecording.get()) {
                    stopCaptureAndRender()
                } else if (!isStoppingOrRendering.get()) {
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        timerJob?.cancel()
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun handleStartCommand(intent: Intent) {
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        val durationMinutes = intent.getIntExtra(EXTRA_DURATION_MINUTES, 30).coerceIn(1, 120)
        val audioSourceName = intent.getStringExtra(EXTRA_AUDIO_SOURCE)
            ?: AudioSourceMode.INTERNAL_AND_MIC.name
        val qualityName = intent.getStringExtra(EXTRA_VIDEO_QUALITY)
            ?: VideoQualityProfile.HD_720P.name
        val autoCleanup = intent.getBooleanExtra(EXTRA_AUTO_CLEANUP, true)

        val audioSource = runCatching { AudioSourceMode.valueOf(audioSourceName) }
            .getOrDefault(AudioSourceMode.INTERNAL_AND_MIC)
        val videoQuality = runCatching { VideoQualityProfile.valueOf(qualityName) }
            .getOrDefault(VideoQualityProfile.HD_720P)

        activeConfig = RecordingConfig(
            durationMinutes = durationMinutes,
            audioSource = audioSource,
            videoQuality = videoQuality,
            autoCleanupTemp = autoCleanup,
            targetFps = 30
        )

        if (resultCode != Activity.RESULT_OK || resultData == null) {
            RecordingStateHolder.updatePhase(
                RecordingPhase.Error("Screen capture permission was not granted.")
            )
            stopSelf()
            return
        }

        val hasRecordAudioPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val effectiveRequestedAudio = if (audioSource.requiresMicPermission && !hasRecordAudioPermission) {
            AudioSourceMode.MUTED
        } else {
            audioSource
        }

        // CRITICAL Android 14+ rule: promote to foreground BEFORE calling getMediaProjection()
        val fgsType = computeForegroundServiceType(effectiveRequestedAudio, hasRecordAudioPermission)
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildRecordingNotification(remainingMs = activeConfig.durationMs, frames = 0L),
                fgsType
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to enter foreground service: ${e.message}", e)
            RecordingStateHolder.updatePhase(
                RecordingPhase.Error("Could not start background recording service: ${e.localizedMessage}")
            )
            stopSelf()
            return
        }

        try {
            val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = projectionManager.getMediaProjection(resultCode, resultData)
            if (projection == null) {
                RecordingStateHolder.updatePhase(
                    RecordingPhase.Error("Unable to initialize MediaProjection session.")
                )
                stopForegroundCompat()
                stopSelf()
                return
            }

            // CRITICAL Android 14+ rule: register callback BEFORE creating VirtualDisplay
            projection.registerCallback(projectionCallback, mainHandler)
            mediaProjection = projection

            val (captureWidth, captureHeight, densityDpi) = resolveCaptureMetrics(videoQuality)
            activeResolutionLabel = "${minOf(captureWidth, captureHeight)}p"

            val sessionStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val cacheDir = File(cacheDir, "recordings").apply { mkdirs() }
            val videoTmp = File(cacheDir, "temp_video_$sessionStamp.mp4")
            val audioTmp = File(cacheDir, "temp_audio_$sessionStamp.mp4")
            tempVideoFile = videoTmp
            tempAudioFile = audioTmp

            val sessionStartNs = System.nanoTime()

            val vTrack = VideoEncoderTrack(
                outputFile = videoTmp,
                width = captureWidth,
                height = captureHeight,
                fps = activeConfig.targetFps,
                bitrateBps = videoQuality.videoBitrateBps,
                sessionStartNs = sessionStartNs
            )
            val inputSurface = vTrack.prepare()
            videoTrack = vTrack

            val aTrack = AudioEncoderTrack(
                outputFile = audioTmp,
                requestedMode = effectiveRequestedAudio,
                mediaProjection = projection,
                sessionStartNs = sessionStartNs
            )
            val audioPrepared = aTrack.prepare()
            audioTrack = if (audioPrepared) aTrack else null
            val effectiveAudioMode = aTrack.effectiveMode
            val audioFallback = aTrack.fallbackNote

            virtualDisplay = projection.createVirtualDisplay(
                "FrameCast-VirtualDisplay",
                captureWidth,
                captureHeight,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                inputSurface,
                null,
                mainHandler
            )

            acquireWakeLock(activeConfig.durationMs + 120_000L)

            vTrack.start()
            if (audioPrepared) {
                aTrack.start()
            }

            isRecording.set(true)
            isStoppingOrRendering.set(false)

            startCountdownTicker(
                sessionStartNs = sessionStartNs,
                totalDurationMs = activeConfig.durationMs,
                activeAudioMode = effectiveAudioMode,
                bitrateMbps = videoQuality.videoBitrateBps / 1_000_000f,
                audioFallbackNote = audioFallback
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error initializing capture pipeline", e)
            cleanupCaptureResources()
            releaseWakeLock()
            RecordingStateHolder.updatePhase(
                RecordingPhase.Error("Capture initialization failed: ${e.localizedMessage ?: "Unknown error"}")
            )
            stopForegroundCompat()
            stopSelf()
        }
    }

    private fun startCountdownTicker(
        sessionStartNs: Long,
        totalDurationMs: Long,
        activeAudioMode: AudioSourceMode,
        bitrateMbps: Float,
        audioFallbackNote: String?
    ) {
        timerJob?.cancel()
        timerJob = serviceScope.launch {
            var lastNotificationSecond = -1L
            while (isActive && isRecording.get()) {
                val elapsedMs = ((System.nanoTime() - sessionStartNs) / 1_000_000L).coerceAtLeast(0L)
                val remainingMs = (totalDurationMs - elapsedMs).coerceAtLeast(0L)
                val frames = videoTrack?.capturedFrameCount() ?: 0L
                val bufferBytes = (videoTrack?.writtenByteCount() ?: 0L) +
                    (audioTrack?.writtenByteCount() ?: 0L)
                val audioLevel = audioTrack?.currentAudioLevel ?: 0f

                RecordingStateHolder.updatePhase(
                    RecordingPhase.Recording(
                        elapsedMs = elapsedMs,
                        remainingMs = remainingMs,
                        totalDurationMs = totalDurationMs,
                        framesCaptured = frames,
                        targetFps = activeConfig.targetFps,
                        tempBufferBytes = bufferBytes,
                        audioLevel = audioLevel,
                        activeAudioSource = activeAudioMode,
                        resolutionLabel = activeResolutionLabel,
                        bitrateMbps = bitrateMbps,
                        audioFallbackNote = audioFallbackNote
                    )
                )

                val remainingSecond = remainingMs / 1000L
                if (remainingSecond != lastNotificationSecond) {
                    lastNotificationSecond = remainingSecond
                    updateNotification(buildRecordingNotification(remainingMs, frames))
                }

                // Auto-stop and trigger MP4 render when countdown reaches 00:00
                if (elapsedMs >= totalDurationMs) {
                    stopCaptureAndRender()
                    break
                }

                delay(150L)
            }
        }
    }

    private fun stopCaptureAndRender() {
        if (!isStoppingOrRendering.compareAndSet(false, true)) return
        isRecording.set(false)
        timerJob?.cancel()
        timerJob = null

        val capturedFrames = videoTrack?.capturedFrameCount() ?: 0L

        serviceScope.launch(Dispatchers.IO) {
            try {
                RecordingStateHolder.updatePhase(
                    RecordingPhase.Rendering(
                        progress = 0.02f,
                        stageMessage = "Flushing H.264 & AAC encoder buffers…",
                        totalFrames = capturedFrames
                    )
                )
                updateNotification(buildRenderingNotification(progressPercent = 2))

                val hasAudioSamples = audioTrack?.hasRecordedSamples() == true
                cleanupCaptureResources()

                val videoTmp = tempVideoFile
                val audioTmp = if (hasAudioSamples) tempAudioFile else null

                if (videoTmp == null || !videoTmp.exists() || videoTmp.length() == 0L) {
                    RecordingStateHolder.updatePhase(
                        RecordingPhase.Error("No video frames were captured during this session.")
                    )
                    return@launch
                }

                val moviesDir = File(
                    getExternalFilesDir(Environment.DIRECTORY_MOVIES),
                    "FrameCast"
                ).apply { mkdirs() }
                val fileStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val finalMp4 = File(moviesDir, "FrameCast_${fileStamp}.mp4")

                val muxer = VideoAudioMuxer(applicationContext)
                var lastNotifiedPercent = -1

                val result = muxer.muxToMp4(
                    tempVideoFile = videoTmp,
                    tempAudioFile = audioTmp,
                    outputFile = finalMp4,
                    autoCleanupTemp = activeConfig.autoCleanupTemp
                ) { progress, stage ->
                    RecordingStateHolder.updatePhase(
                        RecordingPhase.Rendering(
                            progress = progress,
                            stageMessage = stage,
                            totalFrames = capturedFrames
                        )
                    )
                    val pct = (progress * 100).toInt().coerceIn(0, 100)
                    if (pct - lastNotifiedPercent >= 5 || pct == 100) {
                        lastNotifiedPercent = pct
                        updateNotification(buildRenderingNotification(pct))
                    }
                }

                // If audio had no samples and auto-cleanup is enabled, remove empty audio temp file too
                if (activeConfig.autoCleanupTemp) {
                    tempAudioFile?.takeIf { it.exists() }?.delete()
                }

                RecordingStateHolder.notifyLibraryChanged()
                RecordingStateHolder.updatePhase(
                    RecordingPhase.Completed(
                        outputFileName = result.outputFile.name,
                        outputFilePath = result.outputFile.absolutePath,
                        durationMs = result.durationMs,
                        fileSizeBytes = result.fileSizeBytes,
                        tempBytesFreed = result.tempBytesFreed,
                        exportedToGallery = result.exportedToGallery
                    )
                )
            } catch (e: Exception) {
                Log.e(TAG, "MP4 render failed", e)
                RecordingStateHolder.updatePhase(
                    RecordingPhase.Error("MP4 rendering failed: ${e.localizedMessage ?: "Unknown error"}")
                )
            } finally {
                tempVideoFile = null
                tempAudioFile = null
                releaseWakeLock()
                isStoppingOrRendering.set(false)
                stopForegroundCompat()
                stopSelf()
            }
        }
    }

    private fun cleanupCaptureResources() {
        try {
            virtualDisplay?.release()
        } catch (e: Exception) {
            Log.w(TAG, "VirtualDisplay release warning: ${e.message}")
        }
        virtualDisplay = null

        try {
            videoTrack?.stopAndRelease()
        } catch (e: Exception) {
            Log.w(TAG, "VideoTrack stop warning: ${e.message}")
        }
        videoTrack = null

        try {
            audioTrack?.stopAndRelease()
        } catch (e: Exception) {
            Log.w(TAG, "AudioTrack stop warning: ${e.message}")
        }
        audioTrack = null

        try {
            mediaProjection?.unregisterCallback(projectionCallback)
            mediaProjection?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "MediaProjection stop warning: ${e.message}")
        }
        mediaProjection = null
    }

    private fun resolveCaptureMetrics(profile: VideoQualityProfile): Triple<Int, Int, Int> {
        val windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val densityDpi = resources.displayMetrics.densityDpi

        val rawWidth: Int
        val rawHeight: Int
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            rawWidth = bounds.width()
            rawHeight = bounds.height()
        } else {
            rawWidth = resources.displayMetrics.widthPixels
            rawHeight = resources.displayMetrics.heightPixels
        }

        val shortSide = minOf(rawWidth, rawHeight).coerceAtLeast(320)
        val scale = if (shortSide > profile.maxShortSide) {
            profile.maxShortSide.toFloat() / shortSide.toFloat()
        } else {
            1f
        }

        val targetW = VideoEncoderTrack.alignTo16((rawWidth * scale).toInt())
        val targetH = VideoEncoderTrack.alignTo16((rawHeight * scale).toInt())
        return Triple(targetW, targetH, densityDpi)
    }

    private fun computeForegroundServiceType(
        audioMode: AudioSourceMode,
        hasRecordAudioPermission: Boolean
    ): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        val needsMicFgs = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            hasRecordAudioPermission &&
            audioMode != AudioSourceMode.MUTED
        if (needsMicFgs) {
            type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        return type
    }

    private fun acquireWakeLock(timeoutMs: Long) {
        releaseWakeLock()
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FrameCast::CaptureTimerLock").apply {
                setReferenceCounted(false)
                acquire(timeoutMs)
            }
        } catch (e: Exception) {
            Log.w(TAG, "WakeLock acquisition skipped: ${e.message}")
        }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    private fun stopForegroundCompat() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildRecordingNotification(remainingMs: Long, frames: Long): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ScreenRecordService::class.java).apply {
                action = ACTION_STOP_AND_RENDER
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val formattedRemaining = formatDuration(remainingMs)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.notif_recording_title))
            .setContentText("Auto-stop in $formattedRemaining • $frames frames")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(
                android.R.drawable.ic_media_pause,
                getString(R.string.notif_action_stop),
                stopPendingIntent
            )
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun buildRenderingNotification(progressPercent: Int): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.notif_rendering_title))
            .setContentText("Merging 30 FPS H.264 + AAC into MP4 ($progressPercent%)")
            .setProgress(100, progressPercent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun updateNotification(notification: Notification) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, notification)
    }

    private fun formatDuration(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }

    companion object {
        private const val TAG = "ScreenRecordService"
        private const val CHANNEL_ID = "framecast_capture_channel"
        private const val NOTIFICATION_ID = 3030

        const val ACTION_START = "com.example.action.START_CAPTURE"
        const val ACTION_STOP_AND_RENDER = "com.example.action.STOP_AND_RENDER"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_DURATION_MINUTES = "extra_duration_minutes"
        const val EXTRA_AUDIO_SOURCE = "extra_audio_source"
        const val EXTRA_VIDEO_QUALITY = "extra_video_quality"
        const val EXTRA_AUTO_CLEANUP = "extra_auto_cleanup"

        fun createStartIntent(
            context: Context,
            resultCode: Int,
            resultData: Intent,
            config: RecordingConfig
        ): Intent {
            return Intent(context, ScreenRecordService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, resultData)
                putExtra(EXTRA_DURATION_MINUTES, config.durationMinutes)
                putExtra(EXTRA_AUDIO_SOURCE, config.audioSource.name)
                putExtra(EXTRA_VIDEO_QUALITY, config.videoQuality.name)
                putExtra(EXTRA_AUTO_CLEANUP, config.autoCleanupTemp)
            }
        }

        fun createStopIntent(context: Context): Intent {
            return Intent(context, ScreenRecordService::class.java).apply {
                action = ACTION_STOP_AND_RENDER
            }
        }
    }
}
