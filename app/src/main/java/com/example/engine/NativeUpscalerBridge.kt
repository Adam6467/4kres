package com.example.engine

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import com.example.model.EngineBackend

/**
 * JNI bridge matching app/src/main/cpp/forge_jni.cpp.
 * Safely catches UnsatisfiedLinkError when the optional NCNN/Vulkan native binary
 * has not been built or bundled yet, reporting KOTLIN_LANCZOS fallback cleanly.
 */
object NativeUpscalerBridge {
  private const val TAG = "NativeUpscalerBridge"
  private const val DEFAULT_PARAM_ASSET = "models/realesrgan-x4plus.param"
  private const val DEFAULT_BIN_ASSET = "models/realesrgan-x4plus.bin"

  val isNativeLibLoaded: Boolean by lazy {
    try {
      System.loadLibrary("forge_upscaler")
      true
    } catch (_: UnsatisfiedLinkError) {
      Log.i(TAG, "libforge_upscaler.so not bundled; using Kotlin tiled Lanczos-3 fallback.")
      false
    } catch (_: SecurityException) {
      false
    }
  }

  val isNcnnCompiled: Boolean
    get() = if (isNativeLibLoaded) {
      try {
        nativeIsNcnnCompiled()
      } catch (_: UnsatisfiedLinkError) {
        false
      }
    } else {
      false
    }

  val hasVulkanGpu: Boolean
    get() = if (isNativeLibLoaded) {
      try {
        nativeHasVulkanGpu()
      } catch (_: UnsatisfiedLinkError) {
        false
      }
    } else {
      false
    }

  fun hasModelWeights(context: Context): Boolean {
    return try {
      val files = context.assets.list("models")?.toSet().orEmpty()
      files.contains("realesrgan-x4plus.param") && files.contains("realesrgan-x4plus.bin")
    } catch (_: Exception) {
      false
    }
  }

  fun initPreferredBackend(
    context: Context,
    scale: Int = 4,
    preferVulkan: Boolean = true,
  ): EngineBackend {
    if (!isNativeLibLoaded || !isNcnnCompiled || !hasModelWeights(context)) {
      return EngineBackend.KOTLIN_LANCZOS
    }
    return try {
      when (
        nativeInitModel(
          assetManager = context.assets,
          paramAssetPath = DEFAULT_PARAM_ASSET,
          binAssetPath = DEFAULT_BIN_ASSET,
          scale = scale,
          preferVulkan = preferVulkan,
        )
      ) {
        1 -> EngineBackend.NCNN_VULKAN
        2 -> EngineBackend.NCNN_CPU
        else -> EngineBackend.KOTLIN_LANCZOS
      }
    } catch (t: Throwable) {
      Log.w(TAG, "Native init failed; falling back to Kotlin Lanczos-3.", t)
      EngineBackend.KOTLIN_LANCZOS
    }
  }

  fun upscaleTileRgba(
    srcRgba: ByteArray,
    srcW: Int,
    srcH: Int,
    dstRgba: ByteArray,
    dstW: Int,
    dstH: Int,
  ): Boolean {
    if (!isNativeLibLoaded) return false
    return try {
      nativeUpscaleTileRgba(srcRgba, srcW, srcH, dstRgba, dstW, dstH)
    } catch (_: Throwable) {
      false
    }
  }

  fun release() {
    if (!isNativeLibLoaded) return
    try {
      nativeRelease()
    } catch (_: Throwable) {
      // Ignore release failures during teardown.
    }
  }

  private external fun nativeIsNcnnCompiled(): Boolean
  private external fun nativeHasVulkanGpu(): Boolean
  private external fun nativeInitModel(
    assetManager: AssetManager,
    paramAssetPath: String,
    binAssetPath: String,
    scale: Int,
    preferVulkan: Boolean,
  ): Int
  private external fun nativeUpscaleTileRgba(
    srcRgba: ByteArray,
    srcW: Int,
    srcH: Int,
    dstRgba: ByteArray,
    dstW: Int,
    dstH: Int,
  ): Boolean
  private external fun nativeRelease()
}
