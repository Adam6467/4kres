package com.example.engine

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.example.model.CapabilityLevel
import com.example.model.DeviceCapability

object DeviceCapabilityChecker {

  fun inspect(context: Context): DeviceCapability {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val memInfo = ActivityManager.MemoryInfo()
    am?.getMemoryInfo(memInfo)

    val totalRamMb = memInfo.totalMem / (1024L * 1024L)
    val availableRamMb = memInfo.availMem / (1024L * 1024L)
    val isLowRam = am?.isLowRamDevice ?: (totalRamMb in 1..4096)
    val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

    val pm = context.packageManager
    val hasVulkanFeature = pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL)
    val vulkanVersion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      val info = pm.systemAvailableFeatures.firstOrNull {
        it.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION
      }
      info?.version ?: 0
    } else {
      0
    }
    val vulkanVersionLabel = if (vulkanVersion > 0) {
      val major = (vulkanVersion ushr 22) and 0x3FF
      val minor = (vulkanVersion ushr 12) and 0x3FF
      "Vulkan $major.$minor"
    } else if (hasVulkanFeature) {
      "Vulkan"
    } else {
      "CPU only"
    }

    val (maxEncRes, maxEncCodec) = Video4kTranscoder.queryMaxSupportedResolution(preferHevc = true)

    val nativeLoaded = NativeUpscalerBridge.isNativeLibLoaded
    val ncnnCompiled = NativeUpscalerBridge.isNcnnCompiled
    val weightsPresent = NativeUpscalerBridge.hasModelWeights(context)
    val ffmpegLinked = isFfmpegKitPresent()

    val (videoLevel, advice) = when {
      isLowRam || totalRamMb < 4200 || availableRamMb < 1200 -> {
        CapabilityLevel.LIMITED to
          "${availableRamMb} MB free · Keep clips under 10s"
      }
      maxEncRes.width < 3840 -> {
        CapabilityLevel.CAUTION to
          "Encoder max ${maxEncRes.formatted} ($maxEncCodec)"
      }
      !hasVulkanFeature || totalRamMb < 6500 -> {
        CapabilityLevel.CAUTION to
          "Mid-range RAM · Use Standard mode for speed"
      }
      else -> {
        CapabilityLevel.OPTIMAL to
          "4K hardware ready · ${maxEncCodec}"
      }
    }

    return DeviceCapability(
      totalRamMb = totalRamMb,
      availableRamMb = availableRamMb,
      isLowRamDevice = isLowRam,
      cpuCores = cpuCores,
      hasVulkan = hasVulkanFeature,
      vulkanVersionLabel = vulkanVersionLabel,
      maxEncoderRes = maxEncRes,
      maxEncoderCodec = maxEncCodec,
      supportedAbis = Build.SUPPORTED_ABIS.toList(),
      androidRelease = Build.VERSION.RELEASE ?: "Unknown",
      nativeLibLoaded = nativeLoaded,
      ncnnCompiled = ncnnCompiled,
      modelWeightsPresent = weightsPresent,
      ffmpegLinked = ffmpegLinked,
      videoLevel = videoLevel,
      videoAdvice = advice,
    )
  }

  private fun isFfmpegKitPresent(): Boolean {
    return try {
      Class.forName("com.arthenica.ffmpegkit.FFmpegKit")
      true
    } catch (_: ClassNotFoundException) {
      false
    }
  }
}
