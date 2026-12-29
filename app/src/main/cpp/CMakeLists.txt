cmake_minimum_required(VERSION 3.22.1)
project(forge_upscaler LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

option(FORGE_WITH_NCNN "Link prebuilt NCNN Vulkan library for Real-ESRGAN inference" ON)

# Expected prebuilt NCNN layout (downloaded separately — see third_party/README.md):
#   app/src/main/cpp/third_party/ncnn/${ANDROID_ABI}/lib/cmake/ncnn/ncnnConfig.cmake
set(NCNN_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/ncnn/${ANDROID_ABI}/lib/cmake/ncnn")

add_library(forge_upscaler SHARED
    forge_jni.cpp
)

find_library(LOG_LIB log REQUIRED)
find_library(ANDROID_LIB android REQUIRED)
find_library(JNIGRAPHICS_LIB jnigraphics REQUIRED)

if(FORGE_WITH_NCNN AND EXISTS "${NCNN_DIR}/ncnnConfig.cmake")
    set(ncnn_DIR "${NCNN_DIR}")
    find_package(ncnn REQUIRED)
    find_package(OpenMP)
    target_compile_definitions(forge_upscaler PRIVATE FORGE_NCNN_ENABLED=1)
    target_link_libraries(forge_upscaler
        ncnn
        ${LOG_LIB}
        ${ANDROID_LIB}
        ${JNIGRAPHICS_LIB}
    )
    if(OpenMP_CXX_FOUND)
        target_link_libraries(forge_upscaler OpenMP::OpenMP_CXX)
    endif()
    message(STATUS "4KForge: Building WITH NCNN/Vulkan backend for ${ANDROID_ABI}")
else()
    target_compile_definitions(forge_upscaler PRIVATE FORGE_NCNN_ENABLED=0)
    target_link_libraries(forge_upscaler
        ${LOG_LIB}
        ${ANDROID_LIB}
        ${JNIGRAPHICS_LIB}
    )
    message(WARNING "4KForge: NCNN prebuilt not found at ${NCNN_DIR}. Compiling JNI stub with CPU fallback.")
endif()
