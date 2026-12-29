package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.GLES20
import android.os.SystemClock
import com.example.model.Resolution
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

data class VideoTranscodeProgress(
  val progress: Float,
  val framesDone: Int,
  val estimatedTotalFrames: Int,
  val fps: Float,
  val elapsedMs: Long,
  val etaMs: Long?,
  val phase: String,
)

data class VideoTranscodeResult(
  val outputFile: File,
  val outputResolution: Resolution,
  val codecLabel: String,
  val framesEncoded: Int,
  val durationMs: Long,
  val elapsedMs: Long,
  val fileSizeBytes: Long,
  val clampedFromRequested: Boolean,
)

/**
 * Genuine on-device 4K video transcoder using Android MediaExtractor + MediaCodec
 * + OpenGL ES 2.0 Contrast-Adaptive Sharpening shader + MediaMuxer audio passthrough.
 * Zero external binary dependencies required.
 */
object Video4kTranscoder {

  private const val TIMEOUT_US = 10_000L

  fun queryMaxSupportedResolution(preferHevc: Boolean): Pair<Resolution, String> {
    val mimeCandidates = if (preferHevc) {
      listOf(MediaFormat.MIMETYPE_VIDEO_HEVC to "HEVC", MediaFormat.MIMETYPE_VIDEO_AVC to "H.264")
    } else {
      listOf(MediaFormat.MIMETYPE_VIDEO_AVC to "H.264", MediaFormat.MIMETYPE_VIDEO_HEVC to "HEVC")
    }

    val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
    var bestW = 1920
    var bestH = 1080
    var bestLabel = "H.264"

    for ((mime, label) in mimeCandidates) {
      for (info in codecList.codecInfos) {
        if (!info.isEncoder) continue
        if (info.supportedTypes.none { it.equals(mime, ignoreCase = true) }) continue
        val caps = try {
          info.getCapabilitiesForType(mime).videoCapabilities
        } catch (_: Exception) {
          null
        } ?: continue

        if (caps.isSizeSupported(3840, 2160)) {
          return Resolution(3840, 2160) to label
        }
        val maxW = caps.supportedWidths.upper
        val maxH = caps.supportedHeights.upper
        if (maxW.toLong() * maxH.toLong() > bestW.toLong() * bestH.toLong()) {
          bestW = maxW.coerceAtMost(3840)
          bestH = maxH.coerceAtMost(2160)
          bestLabel = label
        }
      }
    }
    return Resolution((bestW / 2) * 2, (bestH / 2) * 2) to bestLabel
  }

  private fun pickEncoderMimeAndSize(
    requested: Resolution,
    preferHevc: Boolean,
  ): Triple<String, String, Resolution> {
    val mimeCandidates = if (preferHevc) {
      listOf(MediaFormat.MIMETYPE_VIDEO_HEVC to "HEVC", MediaFormat.MIMETYPE_VIDEO_AVC to "H.264")
    } else {
      listOf(MediaFormat.MIMETYPE_VIDEO_AVC to "H.264", MediaFormat.MIMETYPE_VIDEO_HEVC to "HEVC")
    }

    val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
    // First try exact requested resolution on preferred codec
    for ((mime, label) in mimeCandidates) {
      for (info in codecList.codecInfos) {
        if (!info.isEncoder) continue
        if (info.supportedTypes.none { it.equals(mime, ignoreCase = true) }) continue
        val caps = try {
          info.getCapabilitiesForType(mime).videoCapabilities
        } catch (_: Exception) {
          null
        } ?: continue
        if (caps.isSizeSupported(requested.width, requested.height)) {
          return Triple(mime, label, requested)
        }
      }
    }

    // Graceful fallback ladder preserving exact aspect ratio
    val fallbackEdges = listOf(2560, 1920, 1280)
    val aspect = requested.width.toDouble() / requested.height.coerceAtLeast(1).toDouble()
    for (edge in fallbackEdges) {
      val (fw, fh) = if (requested.width >= requested.height) {
        val w = edge
        val h = ((edge / aspect).toInt() / 2) * 2
        w to h.coerceAtLeast(2)
      } else {
        val h = edge
        val w = ((edge * aspect).toInt() / 2) * 2
        w.coerceAtLeast(2) to h
      }
      for ((mime, label) in mimeCandidates) {
        for (info in codecList.codecInfos) {
          if (!info.isEncoder) continue
          if (info.supportedTypes.none { it.equals(mime, ignoreCase = true) }) continue
          val caps = try {
            info.getCapabilitiesForType(mime).videoCapabilities
          } catch (_: Exception) {
            null
          } ?: continue
          if (caps.isSizeSupported(fw, fh)) {
            return Triple(mime, label, Resolution(fw, fh))
          }
        }
      }
    }

    return Triple(MediaFormat.MIMETYPE_VIDEO_AVC, "H.264", Resolution(1280, 720))
  }

  /**
   * Generates a real, playable 1080p MP4 clip from a still Bitmap (subtle Ken Burns motion)
   * so users without a local video on the device/emulator can immediately run a real 4K upscale.
   */
  suspend fun createDemoClipFromBitmap(
    source: Bitmap,
    outputFile: File,
    durationSec: Int = 3,
    fps: Int = 24,
    onProgress: (Float) -> Unit = {},
  ): File = withContext(Dispatchers.Default) {
    outputFile.parentFile?.mkdirs()
    if (outputFile.exists()) outputFile.delete()

    val aspect = source.width.toDouble() / source.height.coerceAtLeast(1).toDouble()
    val rawW = if (aspect >= 1.0) 1280 else (720 * aspect).toInt()
    val rawH = if (aspect >= 1.0) (1280 / aspect).toInt() else 720
    val (_, _, targetRes) = pickEncoderMimeAndSize(
      Resolution((rawW / 2) * 2, (rawH / 2) * 2),
      preferHevc = false,
    )
    val totalFrames = (durationSec * fps).coerceAtLeast(24)

    val format = MediaFormat.createVideoFormat(
      MediaFormat.MIMETYPE_VIDEO_AVC,
      targetRes.width,
      targetRes.height,
    ).apply {
      setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
      setInteger(MediaFormat.KEY_BIT_RATE, 6_000_000)
      setInteger(MediaFormat.KEY_FRAME_RATE, fps)
      setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
    }

    var encoder: MediaCodec? = null
    var muxer: MediaMuxer? = null
    var eglSurface: CodecInputEglSurface? = null
    var renderer: VideoUpscaleGlRenderer? = null
    var texId = 0

    try {
      encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
      encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
      eglSurface = CodecInputEglSurface(encoder.createInputSurface())
      encoder.start()

      eglSurface.makeCurrent()
      renderer = VideoUpscaleGlRenderer(isExternalOes = false)
      texId = VideoUpscaleGlRenderer.uploadBitmapTexture(source)

      muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      val bufferInfo = MediaCodec.BufferInfo()
      var trackIndex = -1
      var muxerStarted = false

      fun drain(endOfStream: Boolean) {
        if (endOfStream) encoder?.signalEndOfInputStream()
        while (true) {
          val outIdx = encoder?.dequeueOutputBuffer(bufferInfo, TIMEOUT_US) ?: break
          when {
            outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) break
            outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
              trackIndex = muxer!!.addTrack(encoder!!.outputFormat)
              muxer!!.start()
              muxerStarted = true
            }
            outIdx >= 0 -> {
              val data = encoder!!.getOutputBuffer(outIdx)
              if (data != null && bufferInfo.size > 0 && muxerStarted &&
                (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
              ) {
                data.position(bufferInfo.offset)
                data.limit(bufferInfo.offset + bufferInfo.size)
                muxer!!.writeSampleData(trackIndex, data, bufferInfo)
              }
              encoder!!.releaseOutputBuffer(outIdx, false)
              if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
            }
          }
        }
      }

      for (i in 0 until totalFrames) {
        if (!currentCoroutineContext().isActive) throw CancellationException()
        val t = i.toFloat() / (totalFrames - 1).coerceAtLeast(1).toFloat()
        val zoom = 1.0f + 0.08f * t
        renderer.drawBitmap(texId, targetRes.width, targetRes.height, source.width, source.height, zoom)
        eglSurface.setPresentationTime(i.toLong() * 1_000_000_000L / fps.toLong())
        eglSurface.swapBuffers()
        drain(false)
        onProgress((i + 1).toFloat() / totalFrames.toFloat())
      }
      drain(true)

      outputFile
    } catch (t: Throwable) {
      outputFile.delete()
      throw t
    } finally {
      if (texId != 0) {
        GLES20.glDeleteTextures(1, intArrayOf(texId), 0)
      }
      try { renderer?.release() } catch (_: Throwable) {}
      try { encoder?.stop() } catch (_: Throwable) {}
      try { encoder?.release() } catch (_: Throwable) {}
      try { eglSurface?.release() } catch (_: Throwable) {}
      try { muxer?.stop() } catch (_: Throwable) {}
      try { muxer?.release() } catch (_: Throwable) {}
    }
  }

  /**
   * Transcodes any real Android video Uri to 4K (or highest encoder-supported aspect-safe resolution)
   * using GPU GLSL Contrast-Adaptive Sharpening and preserves exact original audio sync.
   */
  suspend fun upscaleTo4kMp4(
    context: Context,
    inputUri: Uri,
    outputFile: File,
    requestedResolution: Resolution,
    preferHevc: Boolean,
    sharpenStrength: Float,
    onProgress: (VideoTranscodeProgress) -> Unit,
  ): VideoTranscodeResult = withContext(Dispatchers.Default) {
    val startMs = SystemClock.elapsedRealtime()
    outputFile.parentFile?.mkdirs()
    if (outputFile.exists()) outputFile.delete()

    val extractor = MediaExtractor()
    var decoder: MediaCodec? = null
    var encoder: MediaCodec? = null
    var muxer: MediaMuxer? = null
    var inputEgl: CodecInputEglSurface? = null
    var decoderSurface: DecoderOutputSurface? = null
    var glRenderer: VideoUpscaleGlRenderer? = null

    try {
      extractor.setDataSource(context, inputUri, null)

      var videoTrackIdx = -1
      var audioTrackIdx = -1
      var srcVideoFormat: MediaFormat? = null
      var srcAudioFormat: MediaFormat? = null

      for (i in 0 until extractor.trackCount) {
        val fmt = extractor.getTrackFormat(i)
        val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
        if (videoTrackIdx < 0 && mime.startsWith("video/")) {
          videoTrackIdx = i
          srcVideoFormat = fmt
        } else if (audioTrackIdx < 0 && mime.startsWith("audio/")) {
          audioTrackIdx = i
          srcAudioFormat = fmt
        }
      }

      check(videoTrackIdx >= 0 && srcVideoFormat != null) { "No video track found in selected file." }

      val srcW = srcVideoFormat.getInteger(MediaFormat.KEY_WIDTH).coerceAtLeast(2)
      val srcH = srcVideoFormat.getInteger(MediaFormat.KEY_HEIGHT).coerceAtLeast(2)
      val rotation = if (srcVideoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
        srcVideoFormat.getInteger(MediaFormat.KEY_ROTATION)
      } else 0
      val (orientedW, orientedH) = if (rotation == 90 || rotation == 270) srcH to srcW else srcW to srcH

      val durationUs = if (srcVideoFormat.containsKey(MediaFormat.KEY_DURATION)) {
        srcVideoFormat.getLong(MediaFormat.KEY_DURATION)
      } else 0L
      val srcFps = if (srcVideoFormat.containsKey(MediaFormat.KEY_FRAME_RATE)) {
        srcVideoFormat.getInteger(MediaFormat.KEY_FRAME_RATE).coerceIn(15, 60)
      } else 30
      val estTotalFrames = max(1, ((durationUs / 1_000_000.0) * srcFps).toInt())

      // Orient target resolution to match video orientation
      val orientedRequested = if (orientedW >= orientedH) {
        Resolution(max(requestedResolution.width, requestedResolution.height), min(requestedResolution.width, requestedResolution.height))
      } else {
        Resolution(min(requestedResolution.width, requestedResolution.height), max(requestedResolution.width, requestedResolution.height))
      }
      val aspect = orientedW.toDouble() / orientedH.toDouble()
      val exactReq = if (orientedW >= orientedH) {
        Resolution(orientedRequested.width, ((orientedRequested.width / aspect).toInt() / 2) * 2)
      } else {
        Resolution(((orientedRequested.height * aspect).toInt() / 2) * 2, orientedRequested.height)
      }

      val (encMime, codecLabel, finalRes) = pickEncoderMimeAndSize(exactReq, preferHevc)
      val clamped = finalRes.width < exactReq.width || finalRes.height < exactReq.height
      val pixelRate = finalRes.width.toLong() * finalRes.height.toLong() * srcFps.toLong()
      val targetBitrate = (pixelRate * 0.14).toInt().coerceIn(8_000_000, 42_000_000)

      val encFormat = MediaFormat.createVideoFormat(encMime, finalRes.width, finalRes.height).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        setInteger(MediaFormat.KEY_BIT_RATE, targetBitrate)
        setInteger(MediaFormat.KEY_FRAME_RATE, srcFps)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
      }

      encoder = MediaCodec.createEncoderByType(encMime)
      encoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
      inputEgl = CodecInputEglSurface(encoder.createInputSurface())
      encoder.start()

      // Make encoder EGL context current BEFORE creating SurfaceTexture for decoder
      inputEgl.makeCurrent()
      decoderSurface = DecoderOutputSurface()
      glRenderer = VideoUpscaleGlRenderer(isExternalOes = true)

      val srcMime = srcVideoFormat.getString(MediaFormat.KEY_MIME)!!
      decoder = MediaCodec.createDecoderByType(srcMime)
      decoder.configure(srcVideoFormat, decoderSurface.surface, null, 0)
      decoder.start()

      extractor.selectTrack(videoTrackIdx)
      muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

      val encBufferInfo = MediaCodec.BufferInfo()
      val decBufferInfo = MediaCodec.BufferInfo()
      val stMatrix = FloatArray(16)

      var muxVideoTrack = -1
      var muxAudioTrack = -1
      var muxerStarted = false
      var inputDone = false
      var decoderDone = false
      var encoderDone = false
      var framesEncoded = 0

      fun startMuxerIfReady() {
        if (muxerStarted) return
        muxVideoTrack = muxer!!.addTrack(encoder!!.outputFormat)
        if (audioTrackIdx >= 0 && srcAudioFormat != null) {
          muxAudioTrack = try {
            muxer!!.addTrack(srcAudioFormat)
          } catch (_: Exception) {
            -1
          }
        }
        muxer!!.start()
        muxerStarted = true
      }

      fun drainEncoder(endOfStream: Boolean) {
        if (endOfStream) {
          encoder?.signalEndOfInputStream()
        }
        while (true) {
          val outStatus = encoder!!.dequeueOutputBuffer(encBufferInfo, if (endOfStream) TIMEOUT_US else 0L)
          when {
            outStatus == MediaCodec.INFO_TRY_AGAIN_LATER -> {
              if (!endOfStream) break
            }
            outStatus == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
              startMuxerIfReady()
            }
            outStatus >= 0 -> {
              val encoded = encoder!!.getOutputBuffer(outStatus)
              if (encoded != null && encBufferInfo.size > 0 && muxerStarted &&
                (encBufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
              ) {
                encoded.position(encBufferInfo.offset)
                encoded.limit(encBufferInfo.offset + encBufferInfo.size)
                muxer!!.writeSampleData(muxVideoTrack, encoded, encBufferInfo)
              }
              encoder!!.releaseOutputBuffer(outStatus, false)
              if ((encBufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                encoderDone = true
                break
              }
            }
          }
        }
      }

      while (!encoderDone) {
        if (!currentCoroutineContext().isActive) throw CancellationException()

        // Feed decoder input
        if (!inputDone) {
          val inIdx = decoder.dequeueInputBuffer(TIMEOUT_US)
          if (inIdx >= 0) {
            val buf = decoder.getInputBuffer(inIdx)!!
            val sampleSize = extractor.readSampleData(buf, 0)
            if (sampleSize < 0) {
              decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
              inputDone = true
            } else {
              decoder.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
              extractor.advance()
            }
          }
        }

        // Pull decoded video frame -> render GLSL 4K sharpen shader -> feed encoder Surface
        if (!decoderDone) {
          val decIdx = decoder.dequeueOutputBuffer(decBufferInfo, TIMEOUT_US)
          when {
            decIdx >= 0 -> {
              val eos = (decBufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
              val doRender = decBufferInfo.size > 0
              decoder.releaseOutputBuffer(decIdx, doRender)

              if (doRender && decoderSurface.awaitNewFrame(2_500L)) {
                decoderSurface.surfaceTexture.getTransformMatrix(stMatrix)
                glRenderer.draw(
                  textureId = decoderSurface.textureId,
                  stMatrix = stMatrix,
                  outputWidth = finalRes.width,
                  outputHeight = finalRes.height,
                  srcWidth = orientedW,
                  srcHeight = orientedH,
                  sharpenStrength = sharpenStrength,
                )
                inputEgl.setPresentationTime(decBufferInfo.presentationTimeUs * 1000L)
                inputEgl.swapBuffers()
                framesEncoded++

                val elapsed = SystemClock.elapsedRealtime() - startMs
                val fpsNow = if (elapsed > 0L) framesEncoded * 1000f / elapsed.toFloat() else 0f
                val progress = if (durationUs > 0L) {
                  (decBufferInfo.presentationTimeUs.toFloat() / durationUs.toFloat()).coerceIn(0.02f, 0.94f)
                } else {
                  (framesEncoded.toFloat() / estTotalFrames.toFloat()).coerceIn(0.02f, 0.94f)
                }
                val eta = if (progress > 0.05f) ((elapsed / progress) * (1f - progress)).toLong() else null

                onProgress(
                  VideoTranscodeProgress(
                    progress = progress,
                    framesDone = framesEncoded,
                    estimatedTotalFrames = max(framesEncoded, estTotalFrames),
                    fps = fpsNow,
                    elapsedMs = elapsed,
                    etaMs = eta,
                    phase = "Rendering ${finalRes.formatted} $codecLabel",
                  ),
                )
              }

              drainEncoder(false)

              if (eos) {
                decoderDone = true
                drainEncoder(true)
              }
            }
          }
        }
      }

      // Copy original audio track verbatim for frame-accurate lip-sync
      if (muxAudioTrack >= 0 && muxerStarted) {
        onProgress(
          VideoTranscodeProgress(
            progress = 0.96f,
            framesDone = framesEncoded,
            estimatedTotalFrames = framesEncoded,
            fps = if (SystemClock.elapsedRealtime() - startMs > 0L) {
              framesEncoded * 1000f / (SystemClock.elapsedRealtime() - startMs)
            } else 0f,
            elapsedMs = SystemClock.elapsedRealtime() - startMs,
            etaMs = 300L,
            phase = "Muxing synced audio track",
          ),
        )
        extractor.unselectTrack(videoTrackIdx)
        val audioExtractor = MediaExtractor()
        try {
          audioExtractor.setDataSource(context, inputUri, null)
          audioExtractor.selectTrack(audioTrackIdx)
          val maxBuf = 256 * 1024
          val audioBuf = ByteBuffer.allocate(maxBuf)
          val audioInfo = MediaCodec.BufferInfo()
          while (currentCoroutineContext().isActive) {
            audioInfo.offset = 0
            audioInfo.size = audioExtractor.readSampleData(audioBuf, 0)
            if (audioInfo.size < 0) break
            audioInfo.presentationTimeUs = audioExtractor.sampleTime
            audioInfo.flags = audioExtractor.sampleFlags
            muxer!!.writeSampleData(muxAudioTrack, audioBuf, audioInfo)
            audioExtractor.advance()
          }
        } finally {
          audioExtractor.release()
        }
      }

      val totalElapsed = SystemClock.elapsedRealtime() - startMs
      VideoTranscodeResult(
        outputFile = outputFile,
        outputResolution = finalRes,
        codecLabel = codecLabel,
        framesEncoded = framesEncoded,
        durationMs = durationUs / 1000L,
        elapsedMs = totalElapsed,
        fileSizeBytes = outputFile.length(),
        clampedFromRequested = clamped,
      )
    } catch (ce: CancellationException) {
      outputFile.delete()
      throw ce
    } catch (t: Throwable) {
      outputFile.delete()
      throw t
    } finally {
      try { glRenderer?.release() } catch (_: Throwable) {}
      try { decoderSurface?.release() } catch (_: Throwable) {}
      try { decoder?.stop() } catch (_: Throwable) {}
      try { decoder?.release() } catch (_: Throwable) {}
      try { encoder?.stop() } catch (_: Throwable) {}
      try { encoder?.release() } catch (_: Throwable) {}
      try { inputEgl?.release() } catch (_: Throwable) {}
      try { extractor.release() } catch (_: Throwable) {}
      try { muxer?.stop() } catch (_: Throwable) {}
      try { muxer?.release() } catch (_: Throwable) {}
    }
  }
}
