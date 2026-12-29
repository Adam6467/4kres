package com.example.engine

import com.example.model.FfmpegCommandStep
import com.example.model.Resolution
import com.example.model.VideoExportMode
import com.example.model.VideoMetadata

/**
 * Generates exact, audio-synced FFmpeg command templates for both
 * the Fast Offline Fallback ("Lanczos + subtle sharpen") and the
 * AI Frame-Sequence (NCNN Real-ESRGAN) video pipelines.
 */
object FfmpegCommandBuilder {

  fun buildPipeline(
    meta: VideoMetadata,
    targetResolution: Resolution,
    mode: VideoExportMode,
    useHardwareHevc: Boolean,
  ): List<FfmpegCommandStep> {
    val inputName = meta.displayName.replace(" ", "_")
    val outputName = "4kforge_${targetResolution.width}x${targetResolution.height}.mp4"
    val fpsFormatted = String.format("%.2f", meta.fps.coerceIn(1f, 120f))
    val encoder = if (useHardwareHevc) "hevc_mediacodec -b:v 24M" else "libx264 -preset medium -crf 18"

    return when (mode) {
      VideoExportMode.FAST_LANCZOS -> listOf(
        FfmpegCommandStep(
          index = 1,
          title = "Fast 4K Lanczos + Sharpen (Single Pass)",
          command = buildString {
            append("ffmpeg -y -i \"$inputName\" ")
            append("-vf \"scale=${targetResolution.width}:${targetResolution.height}:flags=lanczos,")
            append("unsharp=5:5:0.45:5:5:0.0\" ")
            append("-c:v $encoder -pix_fmt yuv420p ")
            if (meta.hasAudioTrack) {
              append("-c:a copy ")
            } else {
              append("-an ")
            }
            append("-movflags +faststart \"$outputName\"")
          },
          notes = "Best offline fallback for weak GPUs. Keeps original audio stream intact with zero re-encoding drift.",
        ),
        FfmpegCommandStep(
          index = 2,
          title = "Extract Audio Backup (Optional)",
          command = "ffmpeg -y -i \"$inputName\" -vn -acodec copy \"cache/audio_sync.m4a\"",
          notes = "Optional safety demux when splitting long clips into segments to manage device thermals.",
        ),
      )

      VideoExportMode.AI_FRAMES -> listOf(
        FfmpegCommandStep(
          index = 1,
          title = "Extract Audio Track",
          command = "ffmpeg -y -i \"$inputName\" -vn -acodec copy \"cache/audio_sync.m4a\"",
          notes = "Preserves exact original AAC/Opus audio track for frame-accurate remuxing.",
        ),
        FfmpegCommandStep(
          index = 2,
          title = "Extract Source Frames",
          command = "ffmpeg -y -i \"$inputName\" -vsync 0 -qscale:v 2 \"cache/frames_in/frame_%06d.png\"",
          notes = "Tip: trim clips under 15s on mid-RAM phones to prevent excessive temp cache storage.",
        ),
        FfmpegCommandStep(
          index = 3,
          title = "Upscale Frames via NCNN Tiled Engine",
          command = "# Executed locally by TiledImageUpscaler (512×512 tiles, overlap=32px, Vulkan → CPU fallback)\n# Output sequence: cache/frames_out/frame_%06d.png",
          notes = "Runs offline on-device using FP16 Real-ESRGAN weights in assets/models/.",
        ),
        FfmpegCommandStep(
          index = 4,
          title = "Mux Upscaled Frames + Audio to MP4",
          command = buildString {
            append("ffmpeg -y -framerate $fpsFormatted -i \"cache/frames_out/frame_%06d.png\" ")
            if (meta.hasAudioTrack) {
              append("-i \"cache/audio_sync.m4a\" -c:a copy -shortest ")
            }
            append("-c:v $encoder -pix_fmt yuv420p -movflags +faststart \"$outputName\"")
          },
          notes = "Reassembles frames with original frame rate and fast-start MP4 moov atom for instant playback.",
        ),
      )
    }
  }

  fun joinCommands(steps: List<FfmpegCommandStep>): String {
    return steps.joinToString("\n\n") { step ->
      "# ${step.index}. ${step.title}\n${step.command}"
    }
  }
}
