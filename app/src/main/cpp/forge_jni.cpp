#include <android/asset_manager.h>
#include <android/asset_manager_jni.h>
#include <android/log.h>
#include <jni.h>

#include <atomic>
#include <cmath>
#include <cstdint>
#include <mutex>
#include <string>
#include <vector>

#include "tile_blender.h"

#if FORGE_NCNN_ENABLED
#include "net.h"
#include "gpu.h"
#endif

#define LOG_TAG "4KForgeJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

struct EngineState {
    std::mutex mutex;
    std::atomic<bool> initialized{false};
    std::atomic<bool> usingVulkan{false};
    std::atomic<int> scaleFactor{4};
    std::string activeModel;

#if FORGE_NCNN_ENABLED
    ncnn::Net net;
#endif
};

EngineState gEngine;

void FallbackBilinearTile(
    const uint8_t* srcRgba,
    int srcW,
    int srcH,
    uint8_t* dstRgba,
    int dstW,
    int dstH
) {
    const float sxRatio = static_cast<float>(srcW) / static_cast<float>(dstW);
    const float syRatio = static_cast<float>(srcH) / static_cast<float>(dstH);

    for (int y = 0; y < dstH; ++y) {
        const float fy = (y + 0.5f) * syRatio - 0.5f;
        const int y0 = std::clamp(static_cast<int>(std::floor(fy)), 0, srcH - 1);
        const int y1 = std::min(y0 + 1, srcH - 1);
        const float wy = std::clamp(fy - y0, 0.0f, 1.0f);

        for (int x = 0; x < dstW; ++x) {
            const float fx = (x + 0.5f) * sxRatio - 0.5f;
            const int x0 = std::clamp(static_cast<int>(std::floor(fx)), 0, srcW - 1);
            const int x1 = std::min(x0 + 1, srcW - 1);
            const float wx = std::clamp(fx - x0, 0.0f, 1.0f);

            const size_t i00 = (static_cast<size_t>(y0) * srcW + x0) * 4;
            const size_t i10 = (static_cast<size_t>(y0) * srcW + x1) * 4;
            const size_t i01 = (static_cast<size_t>(y1) * srcW + x0) * 4;
            const size_t i11 = (static_cast<size_t>(y1) * srcW + x1) * 4;
            const size_t di = (static_cast<size_t>(y) * dstW + x) * 4;

            for (int c = 0; c < 4; ++c) {
                const float top = srcRgba[i00 + c] * (1.0f - wx) + srcRgba[i10 + c] * wx;
                const float bot = srcRgba[i01 + c] * (1.0f - wx) + srcRgba[i11 + c] * wx;
                dstRgba[di + c] = static_cast<uint8_t>(std::clamp(top * (1.0f - wy) + bot * wy, 0.0f, 255.0f));
            }
        }
    }
}

}  // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_example_engine_NativeUpscalerBridge_nativeIsNcnnCompiled(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
#if FORGE_NCNN_ENABLED
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}

JNIEXPORT jboolean JNICALL
Java_com_example_engine_NativeUpscalerBridge_nativeHasVulkanGpu(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
#if FORGE_NCNN_ENABLED
    const int gpuCount = ncnn::get_gpu_count();
    LOGI("NCNN Vulkan GPU count: %d", gpuCount);
    return gpuCount > 0 ? JNI_TRUE : JNI_FALSE;
#else
    return JNI_FALSE;
#endif
}

// Initializes Real-ESRGAN FP16/quantized NCNN weights from Android assets.
// Automatically falls back to multi-threaded CPU execution if Vulkan initialization fails.
JNIEXPORT jint JNICALL
Java_com_example_engine_NativeUpscalerBridge_nativeInitModel(
    JNIEnv* env,
    jobject /*thiz*/,
    jobject assetManagerObj,
    jstring paramAssetPath,
    jstring binAssetPath,
    jint scale,
    jboolean preferVulkan
) {
    std::lock_guard<std::mutex> lock(gEngine.mutex);
    const char* paramPath = env->GetStringUTFChars(paramAssetPath, nullptr);
    const char* binPath = env->GetStringUTFChars(binAssetPath, nullptr);
    AAssetManager* mgr = AAssetManager_fromJava(env, assetManagerObj);

    gEngine.scaleFactor.store(scale > 0 ? scale : 4);
    gEngine.activeModel = paramPath ? paramPath : "";

#if FORGE_NCNN_ENABLED
    gEngine.net.clear();
    gEngine.net.opt.use_fp16_packed = true;
    gEngine.net.opt.use_fp16_storage = true;
    gEngine.net.opt.use_fp16_arithmetic = true;
    gEngine.net.opt.use_int8_inference = false;
    gEngine.net.opt.num_threads = std::max(2, ncnn::get_big_cpu_count());

    bool vulkanOk = false;
    if (preferVulkan && ncnn::get_gpu_count() > 0) {
        gEngine.net.opt.use_vulkan_compute = true;
        vulkanOk = true;
    } else {
        gEngine.net.opt.use_vulkan_compute = false;
    }

    int retParam = gEngine.net.load_param(mgr, paramPath);
    int retBin = gEngine.net.load_model(mgr, binPath);

    if ((retParam != 0 || retBin != 0) && vulkanOk) {
        LOGW("Vulkan model load failed (%d/%d); retrying on CPU fallback...", retParam, retBin);
        gEngine.net.clear();
        gEngine.net.opt.use_vulkan_compute = false;
        vulkanOk = false;
        retParam = gEngine.net.load_param(mgr, paramPath);
        retBin = gEngine.net.load_model(mgr, binPath);
    }

    env->ReleaseStringUTFChars(paramAssetPath, paramPath);
    env->ReleaseStringUTFChars(binAssetPath, binPath);

    if (retParam == 0 && retBin == 0) {
        gEngine.usingVulkan.store(vulkanOk);
        gEngine.initialized.store(true);
        return vulkanOk ? 1 : 2;  // 1 = Vulkan GPU, 2 = CPU fallback
    }
    LOGE("Failed to load NCNN model weights (%d/%d). Verify assets/models/ files.", retParam, retBin);
    return -1;
#else
    (void)mgr;
    (void)preferVulkan;
    env->ReleaseStringUTFChars(paramAssetPath, paramPath);
    env->ReleaseStringUTFChars(binAssetPath, binPath);
    LOGW("NCNN not compiled into this binary; using native CPU fallback stub.");
    gEngine.usingVulkan.store(false);
    gEngine.initialized.store(false);
    return 0;  // 0 = compiled stub (Kotlin Lanczos-3 engine handles inference)
#endif
}

// Processes a single RGBA8888 tile (e.g. 512x512 with overlap apron).
// Output buffer must be allocated as dstW * dstH * 4 bytes.
JNIEXPORT jboolean JNICALL
Java_com_example_engine_NativeUpscalerBridge_nativeUpscaleTileRgba(
    JNIEnv* env,
    jobject /*thiz*/,
    jbyteArray srcRgbaBytes,
    jint srcW,
    jint srcH,
    jbyteArray dstRgbaBytes,
    jint dstW,
    jint dstH
) {
    if (!srcRgbaBytes || !dstRgbaBytes || srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0) {
        return JNI_FALSE;
    }

    jbyte* srcPtr = env->GetByteArrayElements(srcRgbaBytes, nullptr);
    jbyte* dstPtr = env->GetByteArrayElements(dstRgbaBytes, nullptr);
    if (!srcPtr || !dstPtr) {
        if (srcPtr) env->ReleaseByteArrayElements(srcRgbaBytes, srcPtr, JNI_ABORT);
        if (dstPtr) env->ReleaseByteArrayElements(dstRgbaBytes, dstPtr, JNI_ABORT);
        return JNI_FALSE;
    }

    bool handled = false;
#if FORGE_NCNN_ENABLED
    if (gEngine.initialized.load()) {
        std::lock_guard<std::mutex> lock(gEngine.mutex);
        ncnn::Mat in = ncnn::Mat::from_pixels(
            reinterpret_cast<const unsigned char*>(srcPtr),
            ncnn::Mat::PIXEL_RGBA2RGB,
            srcW,
            srcH
        );
        const float normVals[3] = {1.0f / 255.0f, 1.0f / 255.0f, 1.0f / 255.0f};
        in.substract_mean_normalize(nullptr, normVals);

        ncnn::Extractor ex = gEngine.net.create_extractor();
        ex.input("data", in);

        ncnn::Mat out;
        if (ex.extract("output", out) == 0 && !out.empty()) {
            const float denormVals[3] = {255.0f, 255.0f, 255.0f};
            out.substract_mean_normalize(nullptr, denormVals);
            out.to_pixels_resize(
                reinterpret_cast<unsigned char*>(dstPtr),
                ncnn::Mat::PIXEL_RGB2RGBA,
                dstW,
                dstH
            );
            handled = true;
        }
    }
#endif

    if (!handled) {
        FallbackBilinearTile(
            reinterpret_cast<const uint8_t*>(srcPtr),
            srcW,
            srcH,
            reinterpret_cast<uint8_t*>(dstPtr),
            dstW,
            dstH
        );
    }

    env->ReleaseByteArrayElements(srcRgbaBytes, srcPtr, JNI_ABORT);
    env->ReleaseByteArrayElements(dstRgbaBytes, dstPtr, 0);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_example_engine_NativeUpscalerBridge_nativeRelease(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    std::lock_guard<std::mutex> lock(gEngine.mutex);
#if FORGE_NCNN_ENABLED
    gEngine.net.clear();
#endif
    gEngine.initialized.store(false);
    gEngine.usingVulkan.store(false);
    gEngine.activeModel.clear();
}

}  // extern "C"
