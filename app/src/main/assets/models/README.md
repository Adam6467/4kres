# Native Model Weights (Placeholder Directory)

Place FP16 / quantized NCNN Real-ESRGAN model files here before building with
`-PenableNativeNcnn=true`. These binaries are **NOT bundled** in the starter
repository to keep APK size small and comply with redistribution terms.

## Required Files

| File | Purpose | Recommended Source |
|---|---|---|
| `realesrgan-x4plus.param` | Photo 4× Real-ESRGAN network graph | Real-ESRGAN NCNN Vulkan releases (FP16) |
| `realesrgan-x4plus.bin` | Photo 4× FP16 quantized weights (~33 MB) | Real-ESRGAN NCNN Vulkan releases |
| `realesrgan-x4plus-anime.param` | Illustration / anime 4× graph | Real-ESRGAN-animevideov3 / x4plus-anime |
| `realesrgan-x4plus-anime.bin` | Illustration / anime 4× weights | Real-ESRGAN-animevideov3 / x4plus-anime |

## Runtime Fallback Behavior

When these files are absent or Vulkan initialization fails, **4KForge Offline**
automatically falls back to its built-in **Kotlin Tiled Lanczos-3 + Unsharp
Mask** engine so image upscaling works 100% offline with zero crashes.
