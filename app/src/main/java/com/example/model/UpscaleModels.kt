package com.example.model

import android.graphics.Bitmap
import android.net.Uri

enum class AppTab(val label: String) {
  IMAGE("Photo"),
  VIDEO("Cinema"),
  ENGINE("System"),
}

enum class ThemePreference(val label: String) {
  SYSTEM("Auto"),
  LIGHT("Light"),
  DARK("Dark"),
}

enum class ScaleTarget(val label: String, val subtitle: String) {
  X2("2×", "Double"),
  UHD_4K("4K", "3840×2160"),
}

enum class TileSizePreset(val tilePx: Int, val overlapPx: Int, val label: String, val ramHint: String) {
  SMALL_256(256, 20, "256", "Low RAM"),
  MEDIUM_384(384, 24, "384", "Balanced"),
  LARGE_512(512, 32, "512", "Sharpest"),
}

enum class EngineBackend(
  val title: String,
  val badge: String,
  val description: String,
  val isNeuralLoaded: Boolean,
) {
  NCNN_VULKAN(
    title = "NCNN · Vulkan",
    badge = "VULKAN",
    description = "Real-ESRGAN FP16 on GPU compute shaders.",
    isNeuralLoaded = true,
  ),
  NCNN_CPU(
    title = "NCNN · CPU",
    badge = "CPU",
    description = "Real-ESRGAN running across big CPU cores.",
    isNeuralLoaded = true,
  ),
  KOTLIN_LANCZOS(
    title = "Lanczos-3 · CAS",
    badge = "GPU/CPU",
    description = "Tiled Lanczos-3 with edge-adaptive sharpening & feathered seams.",
    isNeuralLoaded = false,
  ),
}

enum class VideoExportMode(val label: String, val subtitle: String) {
  FAST_LANCZOS(
    "Standard",
    "Fast GPU shader scale + audio copy",
  ),
  AI_FRAMES(
    "Detail+",
    "Stronger micro-contrast edge pass",
  ),
}

enum class CapabilityLevel {
  OPTIMAL,
  CAUTION,
  LIMITED,
}

data class Resolution(val width: Int, val height: Int) {
  val megapixels: Float get() = (width.toLong() * height.toLong()) / 1_000_000f
  val formatted: String get() = "${width}×${height}"
}

data class DeviceCapability(
  val totalRamMb: Long,
  val availableRamMb: Long,
  val isLowRamDevice: Boolean,
  val cpuCores: Int,
  val hasVulkan: Boolean,
  val vulkanVersionLabel: String,
  val maxEncoderRes: Resolution = Resolution(3840, 2160),
  val maxEncoderCodec: String = "H.264",
  val supportedAbis: List<String>,
  val androidRelease: String,
  val nativeLibLoaded: Boolean,
  val ncnnCompiled: Boolean,
  val modelWeightsPresent: Boolean,
  val ffmpegLinked: Boolean,
  val videoLevel: CapabilityLevel,
  val videoAdvice: String,
)

data class CacheStats(
  val totalBytes: Long = 0L,
  val fileCount: Int = 0,
  val cachePath: String = "",
)

data class FfmpegCommandStep(
  val index: Int,
  val title: String,
  val command: String,
  val notes: String,
)

sealed interface ImageJobState {
  data object Idle : ImageJobState
  data class Processing(
    val progress: Float,
    val currentTile: Int,
    val totalTiles: Int,
    val phase: String,
    val elapsedMs: Long,
    val etaMs: Long?,
  ) : ImageJobState

  data class Completed(
    val outputFilePath: String,
    val outputWidth: Int,
    val outputHeight: Int,
    val outputBytes: Long,
    val elapsedMs: Long,
    val tileCount: Int,
    val backendUsed: EngineBackend,
    val savedToGallery: Boolean = false,
  ) : ImageJobState

  data class Cancelled(val elapsedMs: Long) : ImageJobState
  data class Error(val message: String) : ImageJobState
}

data class ImageWorkspaceState(
  val sourceUri: Uri? = null,
  val sourceLabel: String = "Alpine Bridge.jpg",
  val isSampleImage: Boolean = true,
  val originalPreview: Bitmap? = null,
  val upscaledPreview: Bitmap? = null,
  val sourceWidth: Int = 0,
  val sourceHeight: Int = 0,
  val scaleTarget: ScaleTarget = ScaleTarget.UHD_4K,
  val tilePreset: TileSizePreset = TileSizePreset.MEDIUM_384,
  val sharpenStrength: Float = 0.42f,
  val sliderPosition: Float = 0.50f,
  val zoom2x: Boolean = false,
  val jobState: ImageJobState = ImageJobState.Idle,
)

data class VideoMetadata(
  val uri: Uri? = null,
  val displayName: String,
  val width: Int,
  val height: Int,
  val durationMs: Long,
  val fps: Float,
  val bitrateKbps: Int,
  val hasAudioTrack: Boolean,
  val fileSizeBytes: Long,
  val isSampleTemplate: Boolean = false,
)

sealed interface VideoJobState {
  data object Idle : VideoJobState
  data class PreparingDemo(val progress: Float) : VideoJobState
  data class Processing(
    val progress: Float,
    val currentFrame: Int,
    val totalFrames: Int,
    val fps: Float,
    val phase: String,
    val elapsedMs: Long,
    val etaMs: Long?,
  ) : VideoJobState

  data class Completed(
    val outputFilePath: String,
    val outputResolution: Resolution,
    val codecUsed: String,
    val framesEncoded: Int,
    val fileSizeBytes: Long,
    val elapsedMs: Long,
    val clampedFromRequested: Boolean,
    val savedToGallery: Boolean = false,
  ) : VideoJobState

  data class Cancelled(val elapsedMs: Long) : VideoJobState
  data class Error(val message: String) : VideoJobState
}

data class VideoWorkspaceState(
  val metadata: VideoMetadata = VideoMetadata(
    uri = null,
    displayName = "No clip selected",
    width = 1920,
    height = 1080,
    durationMs = 0L,
    fps = 30f,
    bitrateKbps = 0,
    hasAudioTrack = false,
    fileSizeBytes = 0L,
    isSampleTemplate = true,
  ),
  val scaleTarget: ScaleTarget = ScaleTarget.UHD_4K,
  val exportMode: VideoExportMode = VideoExportMode.FAST_LANCZOS,
  val useHardwareHevc: Boolean = true,
  val previewOriginal: Boolean = false,
  val sampleFrameBefore: Bitmap? = null,
  val outputVideoPath: String? = null,
  val jobState: VideoJobState = VideoJobState.Idle,
)
