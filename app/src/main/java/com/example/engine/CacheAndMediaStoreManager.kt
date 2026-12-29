package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.model.CacheStats
import com.example.model.VideoMetadata
import java.io.File
import java.io.FileInputStream
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object CacheAndMediaStoreManager {
  private const val CACHE_FOLDER_NAME = "4kforge"

  fun getTempCacheDir(context: Context): File {
    val dir = File(context.cacheDir, CACHE_FOLDER_NAME)
    if (!dir.exists()) dir.mkdirs()
    return dir
  }

  suspend fun getCacheStats(context: Context): CacheStats = withContext(Dispatchers.IO) {
    val dir = getTempCacheDir(context)
    var bytes = 0L
    var count = 0
    dir.walkTopDown().filter { it.isFile }.forEach {
      bytes += it.length()
      count++
    }
    CacheStats(totalBytes = bytes, fileCount = count, cachePath = dir.absolutePath)
  }

  suspend fun clearTempCache(context: Context): CacheStats = withContext(Dispatchers.IO) {
    val dir = getTempCacheDir(context)
    dir.listFiles()?.forEach { child ->
      child.deleteRecursively()
    }
    getCacheStats(context)
  }

  suspend fun loadBitmapFromDrawable(
    context: Context,
    resId: Int,
    maxInputEdge: Int = 1440,
  ): Bitmap? = withContext(Dispatchers.IO) {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeResource(context.resources, resId, bounds)
    val sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxInputEdge)
    val opts = BitmapFactory.Options().apply {
      inSampleSize = sample
      inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    BitmapFactory.decodeResource(context.resources, resId, opts)
  }

  suspend fun loadBitmapFromUri(
    context: Context,
    uri: Uri,
    maxInputEdge: Int = 1920,
  ): Pair<Bitmap, String>? = withContext(Dispatchers.IO) {
    try {
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, bounds)
      }
      if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

      val sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxInputEdge)
      val opts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
      }
      val bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, opts)
      } ?: return@withContext null

      val name = queryDisplayName(context, uri) ?: "Selected Photo"
      bitmap to name
    } catch (_: Exception) {
      null
    }
  }

  suspend fun probeVideoMetadata(
    context: Context,
    uri: Uri,
  ): VideoMetadata? = withContext(Dispatchers.IO) {
    val retriever = MediaMetadataRetriever()
    try {
      retriever.setDataSource(context, uri)
      val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
      val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
      val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
      val (w, h) = if (rot == 90 || rot == 270) rawH to rawW else rawW to rawH

      val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
      val bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
      val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)?.equals("yes", true) == true
      val frameCount = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull()
      } else {
        null
      }
      val fps = if (frameCount != null && durationMs > 0L) {
        (frameCount * 1000f) / durationMs.toFloat()
      } else {
        30f
      }
      val name = queryDisplayName(context, uri) ?: "Selected Video"
      val sizeBytes = queryFileSize(context, uri)

      VideoMetadata(
        uri = uri,
        displayName = name,
        width = w.coerceAtLeast(1),
        height = h.coerceAtLeast(1),
        durationMs = durationMs.coerceAtLeast(0L),
        fps = fps.coerceIn(1f, 120f),
        bitrateKbps = bitrate / 1000,
        hasAudioTrack = hasAudio,
        fileSizeBytes = sizeBytes,
        isSampleTemplate = false,
      )
    } catch (_: Exception) {
      null
    } finally {
      try {
        retriever.release()
      } catch (_: Exception) {
        // Ignore release errors.
      }
    }
  }

  suspend fun extractVideoFrame(
    context: Context,
    uri: Uri,
    timeUs: Long,
    maxEdge: Int = 960,
  ): Bitmap? = withContext(Dispatchers.IO) {
    val retriever = MediaMetadataRetriever()
    try {
      retriever.setDataSource(context, uri)
      val frame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        ?: return@withContext null
      val largest = max(frame.width, frame.height)
      if (largest > maxEdge) {
        val ratio = maxEdge.toFloat() / largest.toFloat()
        val scaled = Bitmap.createScaledBitmap(
          frame,
          (frame.width * ratio).toInt().coerceAtLeast(1),
          (frame.height * ratio).toInt().coerceAtLeast(1),
          true,
        )
        if (scaled !== frame) frame.recycle()
        scaled
      } else {
        frame
      }
    } catch (_: Exception) {
      null
    } finally {
      try {
        retriever.release()
      } catch (_: Exception) {
      }
    }
  }

  /**
   * Saves an upscaled JPEG file into the device's Pictures/4KForge folder
   * using scoped MediaStore APIs (zero broad storage permissions required).
   */
  suspend fun saveImageToGallery(
    context: Context,
    sourceFile: File,
    displayName: String,
  ): Boolean = withContext(Dispatchers.IO) {
    try {
      val resolver = context.contentResolver
      val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/4KForge")
          put(MediaStore.Images.Media.IS_PENDING, 1)
        }
      }
      val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: return@withContext false

      resolver.openOutputStream(uri)?.use { out ->
        FileInputStream(sourceFile).use { input ->
          input.copyTo(out)
        }
      } ?: return@withContext false

      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
      }
      true
    } catch (_: Exception) {
      false
    }
  }

  /**
   * Saves a rendered 4K MP4 file into Movies/4KForge using scoped MediaStore APIs.
   */
  suspend fun saveVideoToGallery(
    context: Context,
    sourceFile: File,
    displayName: String,
  ): Boolean = withContext(Dispatchers.IO) {
    try {
      val resolver = context.contentResolver
      val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/4KForge")
          put(MediaStore.Video.Media.IS_PENDING, 1)
        }
      }
      val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        ?: return@withContext false

      resolver.openOutputStream(uri)?.use { out ->
        FileInputStream(sourceFile).use { input ->
          input.copyTo(out)
        }
      } ?: return@withContext false

      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        values.clear()
        values.put(MediaStore.Video.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
      }
      true
    } catch (_: Exception) {
      false
    }
  }

  private fun computeInSampleSize(width: Int, height: Int, maxEdge: Int): Int {
    var sample = 1
    var largest = max(width, height)
    while (largest / sample > maxEdge) {
      sample *= 2
    }
    return sample
  }

  private fun queryDisplayName(context: Context, uri: Uri): String? {
    var cursor: Cursor? = null
    return try {
      cursor = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
      if (cursor != null && cursor.moveToFirst()) {
        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0) cursor.getString(idx) else null
      } else null
    } catch (_: Exception) {
      null
    } finally {
      cursor?.close()
    }
  }

  private fun queryFileSize(context: Context, uri: Uri): Long {
    var cursor: Cursor? = null
    return try {
      cursor = context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
      if (cursor != null && cursor.moveToFirst()) {
        val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
        if (idx >= 0) cursor.getLong(idx) else 0L
      } else 0L
    } catch (_: Exception) {
      0L
    } finally {
      cursor?.close()
    }
  }
}
