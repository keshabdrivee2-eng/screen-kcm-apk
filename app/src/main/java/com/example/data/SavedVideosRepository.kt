package com.example.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.util.LruCache
import androidx.core.content.FileProvider
import com.example.model.RecordedVideo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Manages finalized MP4 recordings stored in the app's Movies/FrameCast directory.
 * Extracts real MP4 metadata (duration, resolution, audio track presence) and caches
 * preview thumbnails efficiently without requiring broad storage permissions.
 */
class SavedVideosRepository(private val context: Context) {

    private val thumbnailCache = object : LruCache<String, Bitmap>(24) {}

    private fun recordingsDir(): File {
        return File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "FrameCast").apply {
            mkdirs()
        }
    }

    suspend fun loadSavedVideos(): List<RecordedVideo> = withContext(Dispatchers.IO) {
        val dir = recordingsDir()
        val files = dir.listFiles { file ->
            file.isFile && file.extension.equals("mp4", ignoreCase = true) && file.length() > 0L
        }?.sortedByDescending { it.lastModified() } ?: return@withContext emptyList()

        files.map { file -> extractMetadata(file) }
    }

    suspend fun loadThumbnail(filePath: String): Bitmap? = withContext(Dispatchers.IO) {
        thumbnailCache.get(filePath)?.let { return@withContext it }
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(filePath)
            val bitmap = retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L)
            if (bitmap != null) {
                thumbnailCache.put(filePath, bitmap)
            }
            bitmap
        } catch (_: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    suspend fun deleteVideo(video: RecordedVideo): Boolean = withContext(Dispatchers.IO) {
        thumbnailCache.remove(video.filePath)
        val file = File(video.filePath)
        if (file.exists()) file.delete() else false
    }

    fun getContentUri(filePath: String): Uri {
        val file = File(filePath)
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }

    fun buildShareIntent(video: RecordedVideo): Intent {
        val uri = getContentUri(video.filePath)
        return Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, video.fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun buildExternalPlayIntent(video: RecordedVideo): Intent {
        val uri = getContentUri(video.filePath)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun extractMetadata(file: File): RecordedVideo {
        val retriever = MediaMetadataRetriever()
        var durationMs = 0L
        var width = 0
        var height = 0
        var hasAudio = false

        try {
            retriever.setDataSource(file.absolutePath)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
                .equals("yes", ignoreCase = true)
        } catch (_: Exception) {
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }

        return RecordedVideo(
            id = file.absolutePath,
            fileName = file.name,
            filePath = file.absolutePath,
            durationMs = durationMs,
            fileSizeBytes = file.length(),
            createdAtMs = file.lastModified(),
            width = width,
            height = height,
            fps = 30,
            hasAudio = hasAudio
        )
    }
}
