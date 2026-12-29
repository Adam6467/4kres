# Third-Party Native Binaries (Placeholder Directory)

These prebuilt native dependencies must be downloaded separately before enabling
`-PenableNativeNcnn=true` in Gradle or GitHub Actions.

## 1. NCNN Android Vulkan Prebuilt

Download `ncnn-YYYYMMDD-android-vulkan.zip` from the official Tencent/ncnn
releases page and extract into:

```
app/src/main/cpp/third_party/ncnn/
  arm64-v8a/lib/cmake/ncnn/ncnnConfig.cmake
  armeabi-v7a/lib/cmake/ncnn/ncnnConfig.cmake
```

## 2. Optional FFmpeg Integration (for In-App Direct MP4 Transcode)

For full in-app video transcoding using the command templates generated in
`FfmpegCommandBuilder.kt`, integrate either:
- A self-hosted build of **FFmpegKit** (`ffmpeg-kit-full-gpl.aar` or `min-gpl`)
  placed in `app/libs/` and referenced via `implementation(files("libs/..."))`, OR
- A prebuilt `libffmpeg.so` CLI wrapper invoked inside `FfmpegExecutor`.

Without these optional native binaries, 4KForge Offline still provides:
- Real offline video metadata probing (`MediaMetadataRetriever`)
- Real offline tiled keyframe 4K upscaling preview
- Copy-ready FFmpeg command templates for Lanczos + Sharpen & AI frame muxing
- Device RAM / Vulkan capability safety checks
