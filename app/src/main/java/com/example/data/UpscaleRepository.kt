package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.example.R
import com.example.engine.CacheAndMediaStoreManager
import com.example.engine.DeviceCapabilityChecker
import com.example.engine.NativeUpscalerBridge
import com.example.engine.TiledImageUpscaler
import com.example.engine.UpscaleProgress
import com.example.engine.UpscaleResult
import com.example.engine.Video4kTranscoder
import com.example.engine.VideoTranscodeProgress
import com.example.engine.VideoTranscodeResult
import com.example.model.CacheStats
import com.example.model.DeviceCapability
import com.example.model.EngineBackend
import com.example.model.Resolution
import com.example.model.ScaleTarget
import com.example.model.TileSizePreset
import com.example.model.VideoMetadata
import java.io.File

class UpscaleRepository(private val context: Context) {
  private val upscaler = TiledImageUpscaler()

  fun inspectDevice(): DeviceCapability = DeviceCapabilityChecker.inspect(context)

  fun detectActiveBackend(): EngineBackend = NativeUpscalerBridge.initPreferredBackend(
    context = context,
    scale = 4,
    preferVulkan = true,
  )

  suspend fun loadSampleBitmap(): Bitmap? =
    CacheAndMediaStoreManager.loadBitmapFromDrawable(
      context = context,
      resId = R.drawable.img_sample_alpine_1798537075061,
      maxInputEdge = 1280,
    )

  suspend fun loadPhotoFromUri(uri: Uri): Pair<Bitmap, String>? =
    CacheAndMediaStoreManager.loadBitmapFromUri(context, uri, maxInputEdge = 1600)

  suspend fun probeVideo(uri: Uri): VideoMetadata? =
    CacheAndMediaStoreManager.probeVideoMetadata(context, uri)

  suspend fun extractVideoFrame(uri: Uri, timeUs: Long): Bitmap? =
    CacheAndMediaStoreManager.extractVideoFrame(context, uri, timeUs, maxEdge = 960)

  suspend fun upscaleImage(
    source: Bitmap,
    target: ScaleTarget,
    tilePreset: TileSizePreset,
    sharpenAmount: Float,
    onProgress: (UpscaleProgress) -> Unit,
  ): UpscaleResult {
    val dir = CacheAndMediaStoreManager.getTempCacheDir(context)
    return upscaler.upscale(
      context = context,
      source = source,
      target = target,
      tilePreset = tilePreset,
      sharpenAmount = sharpenAmount,
      cacheDir = dir,
      onProgress = onProgress,
    )
  }

  suspend fun createDemoVideoClip(
    source: Bitmap,
    onProgress: (Float) -> Unit,
  ): File {
    val file = File(CacheAndMediaStoreManager.getTempCacheDir(context), "demo_1080p_src.mp4")
    return Video4kTranscoder.createDemoClipFromBitmap(
      source = source,
      outputFile = file,
      durationSec = 3,
      fps = 24,
      onProgress = onProgress,
    )
  }

  suspend fun transcodeVideoTo4k(
    inputUri: Uri,
    targetResolution: Resolution,
    preferHevc: Boolean,
    sharpenStrength: Float,
    onProgress: (VideoTranscodeProgress) -> Unit,
  ): VideoTranscodeResult {
    val exportsDir = File(CacheAndMediaStoreManager.getTempCacheDir(context), "exports")
    val outFile = File(exportsDir, "4kforge_${targetResolution.width}x${targetResolution.height}_${System.currentTimeMillis()}.mp4")
    return Video4kTranscoder.upscaleTo4kMp4(
      context = context,
      inputUri = inputUri,
      outputFile = outFile,
      requestedResolution = targetResolution,
      preferHevc = preferHevc,
      sharpenStrength = sharpenStrength,
      onProgress = onProgress,
    )
  }

  suspend fun saveOutputToGallery(filePath: String, displayName: String): Boolean {
    val file = File(filePath)
    if (!file.exists()) return false
    return CacheAndMediaStoreManager.saveImageToGallery(context, file, displayName)
  }

  suspend fun saveVideoToGallery(filePath: String, displayName: String): Boolean {
    val file = File(filePath)
    if (!file.exists()) return false
    return CacheAndMediaStoreManager.saveVideoToGallery(context, file, displayName)
  }

  suspend fun getCacheStats(): CacheStats = CacheAndMediaStoreManager.getCacheStats(context)

  suspend fun clearCache(): CacheStats = CacheAndMediaStoreManager.clearTempCache(context)

  fun releaseNative() {
    NativeUpscalerBridge.release()
  }
}
