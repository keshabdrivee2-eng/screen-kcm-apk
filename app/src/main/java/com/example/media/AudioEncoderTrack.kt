package com.example.media

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build
import android.util.Log
import com.example.model.AudioSourceMode
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sqrt

/**
 * Synchronized AudioRecord + Hardware AAC-LC MediaCodec capture track.
 *
 * Supports:
 * - Internal system playback audio via AudioPlaybackCaptureConfiguration (Android 10+)
 * - Microphone capture via AudioRecord
 * - Simultaneous Internal + Microphone real-time 16-bit PCM mixing with saturation clamping
 *
 * Uses the same shared [sessionStartNs] monotonic clock as VideoEncoderTrack so audio
 * packets align cleanly with 30 FPS video frames across 30-minute recordings.
 */
class AudioEncoderTrack(
    private val outputFile: File,
    private val requestedMode: AudioSourceMode,
    private val mediaProjection: MediaProjection?,
    private val sessionStartNs: Long,
    private val sampleRateHz: Int = 44_100,
    private val channelCount: Int = 2,
    private val audioBitrateBps: Int = 128_000
) {
    private var mediaCodec: MediaCodec? = null
    private var mediaMuxer: MediaMuxer? = null
    private var micRecord: AudioRecord? = null
    private var internalRecord: AudioRecord? = null

    private var trackIndex: Int = -1
    private var muxerStarted: Boolean = false

    private var captureThread: Thread? = null
    private var drainThread: Thread? = null

    private val isRunning = AtomicBoolean(false)
    private val bytesWritten = AtomicLong(0L)
    private val totalSamplesEncoded = AtomicLong(0L)

    @Volatile
    var currentAudioLevel: Float = 0f
        private set

    @Volatile
    var effectiveMode: AudioSourceMode = requestedMode
        private set

    @Volatile
    var fallbackNote: String? = null
        private set

    @Volatile
    private var lastPtsUs: Long = -1L

    @Volatile
    private var isMicMono: Boolean = false

    fun writtenByteCount(): Long = bytesWritten.get()

    fun hasRecordedSamples(): Boolean = totalSamplesEncoded.get() > 0L

    /**
     * Initializes AudioRecord source(s) and AAC MediaCodec encoder.
     * Returns true if audio recording is ready, false if muted or unavailable.
     */
    @SuppressLint("MissingPermission")
    fun prepare(): Boolean {
        if (requestedMode == AudioSourceMode.MUTED) {
            effectiveMode = AudioSourceMode.MUTED
            return false
        }

        val channelMask = AudioFormat.CHANNEL_IN_STEREO
        val minBufBytes = AudioRecord.getMinBufferSize(
            sampleRateHz,
            channelMask,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)
        val bufferSizeBytes = minBufBytes * 2

        val wantsInternal = requestedMode == AudioSourceMode.INTERNAL_ONLY ||
            requestedMode == AudioSourceMode.INTERNAL_AND_MIC
        val wantsMic = requestedMode == AudioSourceMode.MICROPHONE_ONLY ||
            requestedMode == AudioSourceMode.INTERNAL_AND_MIC

        if (wantsInternal) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && mediaProjection != null) {
                internalRecord = createInternalAudioRecord(mediaProjection, bufferSizeBytes)
                if (internalRecord == null) {
                    fallbackNote = if (wantsMic) {
                        "System audio unavailable on this device; recording microphone"
                    } else {
                        "System audio unavailable; falling back to microphone"
                    }
                }
            } else {
                fallbackNote = "System audio requires Android 10+; using microphone"
            }
        }

        val shouldOpenMic = wantsMic || (wantsInternal && internalRecord == null)
        if (shouldOpenMic) {
            micRecord = createMicAudioRecord(bufferSizeBytes)
        }

        effectiveMode = when {
            internalRecord != null && micRecord != null -> AudioSourceMode.INTERNAL_AND_MIC
            internalRecord != null -> AudioSourceMode.INTERNAL_ONLY
            micRecord != null -> AudioSourceMode.MICROPHONE_ONLY
            else -> {
                fallbackNote = "Audio hardware unavailable; recording video only"
                AudioSourceMode.MUTED
            }
        }

        if (effectiveMode == AudioSourceMode.MUTED) {
            return false
        }

        val format = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            sampleRateHz,
            channelCount
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, audioBitrateBps)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, bufferSizeBytes * 2)
        }

        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()

        outputFile.parentFile?.mkdirs()
        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        mediaCodec = codec
        mediaMuxer = muxer
        return true
    }

    fun start() {
        if (effectiveMode == AudioSourceMode.MUTED) return
        if (!isRunning.compareAndSet(false, true)) return

        try {
            internalRecord?.startRecording()
        } catch (e: Exception) {
            Log.w(TAG, "Internal AudioRecord start failed: ${e.message}")
            internalRecord?.release()
            internalRecord = null
        }

        try {
            micRecord?.startRecording()
        } catch (e: Exception) {
            Log.w(TAG, "Mic AudioRecord start failed: ${e.message}")
            micRecord?.release()
            micRecord = null
        }

        drainThread = Thread({ drainLoop() }, "FrameCast-AudioDrain").apply { start() }
        captureThread = Thread({ captureLoop() }, "FrameCast-AudioCapture").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    fun stopAndRelease() {
        isRunning.set(false)
        currentAudioLevel = 0f

        try {
            captureThread?.join(3_000L)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        captureThread = null

        try {
            drainThread?.join(3_000L)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        drainThread = null

        releaseAudioRecord(internalRecord)
        internalRecord = null
        releaseAudioRecord(micRecord)
        micRecord = null

        try {
            mediaCodec?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Audio codec stop warning: ${e.message}")
        }
        try {
            mediaCodec?.release()
        } catch (e: Exception) {
            Log.w(TAG, "Audio codec release warning: ${e.message}")
        }
        mediaCodec = null

        try {
            if (muxerStarted) {
                mediaMuxer?.stop()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Audio muxer stop warning: ${e.message}")
        }
        try {
            mediaMuxer?.release()
        } catch (e: Exception) {
            Log.w(TAG, "Audio muxer release warning: ${e.message}")
        }
        mediaMuxer = null
        muxerStarted = false
    }

    private fun captureLoop() {
        val codec = mediaCodec ?: return
        // 1024 stereo 16-bit samples = 4096 bytes (~23.2ms per AAC frame)
        val framesPerRead = 1024
        val shortsPerRead = framesPerRead * channelCount
        val internalShorts = ShortArray(shortsPerRead)
        val micRawShorts = ShortArray(shortsPerRead)
        val micStereoShorts = ShortArray(shortsPerRead)
        val mixedShorts = ShortArray(shortsPerRead)
        val byteScratch = ByteArray(shortsPerRead * 2)

        while (isRunning.get()) {
            val internalRead = internalRecord?.let { rec ->
                try {
                    rec.read(internalShorts, 0, shortsPerRead)
                } catch (e: Exception) {
                    0
                }
            } ?: 0

            val micStereoRead = micRecord?.let { rec ->
                try {
                    if (isMicMono) {
                        val monoRead = rec.read(micRawShorts, 0, framesPerRead)
                        if (monoRead > 0) {
                            for (i in 0 until monoRead) {
                                val s = micRawShorts[i]
                                micStereoShorts[i * 2] = s
                                micStereoShorts[i * 2 + 1] = s
                            }
                            monoRead * 2
                        } else 0
                    } else {
                        rec.read(micStereoShorts, 0, shortsPerRead)
                    }
                } catch (e: Exception) {
                    0
                }
            } ?: 0

            val count = maxOf(internalRead, micStereoRead)
            if (count <= 0) {
                Thread.sleep(5L)
                continue
            }

            var sumSquares = 0.0
            for (i in 0 until count) {
                val a = if (i < internalRead) internalShorts[i].toInt() else 0
                val b = if (i < micStereoRead) micStereoShorts[i].toInt() else 0
                val mixed = (a + b).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                mixedShorts[i] = mixed
                val norm = mixed / 32768.0
                sumSquares += norm * norm
            }

            val rms = sqrt(sumSquares / count).toFloat()
            currentAudioLevel = (rms * 3.2f).coerceIn(0f, 1f)

            val byteCount = count * 2
            ByteBuffer.wrap(byteScratch, 0, byteCount)
                .order(ByteOrder.LITTLE_ENDIAN)
                .asShortBuffer()
                .put(mixedShorts, 0, count)

            queuePcmToEncoder(codec, byteScratch, byteCount, endOfStream = false)
        }

        // Send EOS marker to flush AAC encoder cleanly
        queuePcmToEncoder(codec, byteScratch, 0, endOfStream = true)
    }

    private fun queuePcmToEncoder(
        codec: MediaCodec,
        pcmBytes: ByteArray,
        length: Int,
        endOfStream: Boolean
    ) {
        val inputIndex = try {
            codec.dequeueInputBuffer(TIMEOUT_US)
        } catch (e: Exception) {
            return
        }
        if (inputIndex < 0) return

        val inputBuffer = codec.getInputBuffer(inputIndex) ?: return
        inputBuffer.clear()
        val toWrite = minOf(length, inputBuffer.remaining())
        if (toWrite > 0) {
            inputBuffer.put(pcmBytes, 0, toWrite)
        }

        val nowPtsUs = ((System.nanoTime() - sessionStartNs) / 1_000L).coerceAtLeast(0L)
        val monotonicPtsUs = if (lastPtsUs >= 0L && nowPtsUs <= lastPtsUs) {
            lastPtsUs + 1_000L
        } else {
            nowPtsUs
        }
        lastPtsUs = monotonicPtsUs

        val flags = if (endOfStream) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
        try {
            codec.queueInputBuffer(inputIndex, 0, toWrite, monotonicPtsUs, flags)
        } catch (e: Exception) {
            Log.w(TAG, "Audio queueInputBuffer warning: ${e.message}")
        }
    }

    private fun drainLoop() {
        val codec = mediaCodec ?: return
        val muxer = mediaMuxer ?: return
        val bufferInfo = MediaCodec.BufferInfo()

        while (true) {
            val outputIndex = try {
                codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
            } catch (e: Exception) {
                break
            }

            when {
                outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!isRunning.get()) {
                        Thread.sleep(10L)
                    }
                }

                outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        val format = codec.outputFormat
                        trackIndex = muxer.addTrack(format)
                        muxer.start()
                        muxerStarted = true
                    }
                }

                outputIndex >= 0 -> {
                    val encoded = codec.getOutputBuffer(outputIndex)
                    val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0

                    if (!isConfig && encoded != null && bufferInfo.size > 0 && muxerStarted) {
                        encoded.position(bufferInfo.offset)
                        encoded.limit(bufferInfo.offset + bufferInfo.size)
                        try {
                            muxer.writeSampleData(trackIndex, encoded, bufferInfo)
                            totalSamplesEncoded.incrementAndGet()
                            bytesWritten.addAndGet(bufferInfo.size.toLong())
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed writing audio sample: ${e.message}")
                        }
                    }

                    codec.releaseOutputBuffer(outputIndex, false)
                    if (isEos) break
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createInternalAudioRecord(
        projection: MediaProjection,
        bufferSizeBytes: Int
    ): AudioRecord? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            val captureConfig = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()

            val audioFormat = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRateHz)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .build()

            val record = AudioRecord.Builder()
                .setAudioFormat(audioFormat)
                .setBufferSizeInBytes(bufferSizeBytes)
                .setAudioPlaybackCaptureConfig(captureConfig)
                .build()

            if (record.state == AudioRecord.STATE_INITIALIZED) {
                record
            } else {
                record.release()
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Internal audio capture unsupported: ${e.message}")
            null
        }
    }

    @SuppressLint("MissingPermission")
    private fun createMicAudioRecord(bufferSizeBytes: Int): AudioRecord? {
        return try {
            val audioFormat = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRateHz)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .build()

            val record = AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.MIC)
                .setAudioFormat(audioFormat)
                .setBufferSizeInBytes(bufferSizeBytes)
                .build()

            if (record.state == AudioRecord.STATE_INITIALIZED) {
                isMicMono = false
                record
            } else {
                record.release()
                // Fallback to mono mic if stereo mic isn't supported on hardware
                createMonoMicFallback()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Stereo mic AudioRecord init failed, trying mono: ${e.message}")
            createMonoMicFallback()
        }
    }

    @SuppressLint("MissingPermission")
    private fun createMonoMicFallback(): AudioRecord? {
        return try {
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRateHz,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096) * 2
            val audioFormat = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRateHz)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()
            val record = AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.MIC)
                .setAudioFormat(audioFormat)
                .setBufferSizeInBytes(minBuf)
                .build()
            if (record.state == AudioRecord.STATE_INITIALIZED) {
                isMicMono = true
                record
            } else {
                record.release()
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Mono mic fallback failed: ${e.message}")
            null
        }
    }

    private fun releaseAudioRecord(record: AudioRecord?) {
        if (record == null) return
        try {
            if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                record.stop()
            }
        } catch (_: Exception) {
        }
        try {
            record.release()
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val TAG = "AudioEncoderTrack"
        private const val TIMEOUT_US = 10_000L
    }
}
