# 4KForge Offline — Architecture & Setup Guide

100% offline Android image & video 4K upscaler built with Kotlin, Jetpack Compose, Material 3, an optional NCNN/Vulkan C++ JNI engine, and FFmpeg pipeline templates.

## Project Structure

```
.
├── .github/workflows/
│   └── build-debug-apk.yml              # CI workflow to build & upload Debug APK
├── app/
│   ├── build.gradle.kts                 # Optional -PenableNativeNcnn=true CMake flag
│   └── src/main/
│       ├── AndroidManifest.xml          # Zero INTERNET & zero broad storage permissions
│       ├── assets/models/
│       │   └── README.md                # [PLACEHOLDER] Real-ESRGAN FP16 .param / .bin files
│       ├── cpp/
│       │   ├── CMakeLists.txt           # Builds libforge_upscaler.so with NCNN/Vulkan + OpenMP
│       │   ├── forge_jni.cpp            # JNI bridge with Vulkan -> CPU automatic fallback
│       │   ├── tile_blender.h           # Cosine-feathered tile overlap seam blending
│       │   └── third_party/README.md    # [PLACEHOLDER] NCNN Android Vulkan & FFmpegKit setup
│       ├── java/com/example/
│       │   ├── MainActivity.kt          # Edge-to-edge UI, Photo Picker, adaptive NavBar/Rail
│       │   ├── data/
│       │   │   ├── ThemePreferences.kt  # DataStore light/dark/system theme persistence
│       │   │   └── UpscaleRepository.kt # Orchestrates tiling, probing, gallery export, cache
│       │   ├── engine/
│       │   │   ├── NativeUpscalerBridge.kt    # Safe JNI loader & runtime fallback detector
│       │   │   ├── TiledImageUpscaler.kt      # 256/384/512px tiled Lanczos-3 + unsharp engine
│       │   │   ├── FfmpegCommandBuilder.kt    # Audio-synced FFmpeg command template generator
│       │   │   ├── DeviceCapabilityChecker.kt # RAM, Vulkan level, ABI & thermal advice
│       │   │   └── CacheAndMediaStoreManager.kt # Scoped MediaStore, metadata probe, cache clean
│       │   ├── model/UpscaleModels.kt
│       │   └── ui/
│       │       ├── MainViewModel.kt
│       │       ├── components/          # BeforeAfterSlider, JobProgressCard, CapabilityBanner
│       │       ├── screens/             # ImageUpscaleScreen, VideoUpscaleScreen, EngineStatusScreen
│       │       └── theme/               # Darkroom/Studio light & dark Material 3 themes
│       └── res/font/                    # Bundled Space Grotesk, Inter, JetBrains Mono
```

## Placeholder Binaries (Download Separately)

1. **NCNN Android Vulkan SDK** → extract into `app/src/main/cpp/third_party/ncnn/`
2. **Real-ESRGAN FP16 Model Weights** → place `realesrgan-x4plus.param` and `.bin` in `app/src/main/assets/models/`
3. **Optional FFmpegKit AAR** → place in `app/libs/` if you want direct in-app MP4 transcoding; otherwise use the built-in copyable FFmpeg templates in the Video 4K tab.

## Building

```bash
# Default offline Kotlin Lanczos-3 + Sharpen build (no NDK/NCNN download required)
./gradlew :app:assembleDebug

# Full native NCNN/Vulkan build (after adding NCNN SDK + model weights)
./gradlew :app:assembleDebug -PenableNativeNcnn=true
```
