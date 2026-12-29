package com.example.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ThemePreferences
import com.example.data.UpscaleRepository
import com.example.engine.FfmpegCommandBuilder
import com.example.engine.TiledImageUpscaler
import com.example.model.AppTab
import com.example.model.CacheStats
import com.example.model.DeviceCapability
import com.example.model.EngineBackend
import com.example.model.FfmpegCommandStep
import com.example.model.ImageJobState
import com.example.model.ImageWorkspaceState
import com.example.model.ScaleTarget
import com.example.model.ThemePreference
import com.example.model.TileSizePreset
import com.example.model.VideoExportMode
import com.example.model.VideoJobState
import com.example.model.VideoWorkspaceState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {
  private val repository = UpscaleRepository(application.applicationContext)
  private val themePrefs = ThemePreferences(application.applicationContext)

  val themePreference: StateFlow<ThemePreference> = themePrefs.themePreference.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = ThemePreference.DARK,
  )

  private val _selectedTab = MutableStateFlow(AppTab.IMAGE)
  val selectedTab: StateFlow<AppTab> = _selectedTab.asStateFlow()

  private val _capability = MutableStateFlow(repository.inspectDevice())
  val capability: StateFlow<DeviceCapability> = _capability.asStateFlow()

  private val _activeBackend = MutableStateFlow(repository.detectActiveBackend())
  val activeBackend: StateFlow<EngineBackend> = _activeBackend.asStateFlow()

  private val _cacheStats = MutableStateFlow(CacheStats())
  val cacheStats: StateFlow<CacheStats> = _cacheStats.asStateFlow()

  private val _imageState = MutableStateFlow(ImageWorkspaceState())
  val imageState: StateFlow<ImageWorkspaceState> = _imageState.asStateFlow()

  private val _videoState = MutableStateFlow(VideoWorkspaceState())
  val videoState: StateFlow<VideoWorkspaceState> = _videoState.asStateFlow()

  private val _snackbarMessage = MutableStateFlow<String?>(null)
  val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

  private var imageJob: Job? = null
  private var videoJob: Job? = null

  init {
    viewModelScope.launch {
      val sample = repository.loadSampleBitmap()
      if (sample != null) {
        _imageState.update {
          it.copy(
            originalPreview = sample,
            sourceWidth = sample.width,
            sourceHeight = sample.height,
          )
        }
        _videoState.update { it.copy(sampleFrameBefore = sample) }
      }
      refreshCacheStats()
    }
  }

  fun selectTab(tab: AppTab) {
    _selectedTab.value = tab
    if (tab == AppTab.ENGINE || tab == AppTab.VIDEO) {
      refreshDeviceStats()
    }
  }

  fun cycleThemePreference() {
    val next = when (themePreference.value) {
      ThemePreference.DARK -> ThemePreference.LIGHT
      ThemePreference.LIGHT -> ThemePreference.SYSTEM
      ThemePreference.SYSTEM -> ThemePreference.DARK
    }
    viewModelScope.launch { themePrefs.setThemePreference(next) }
  }

  fun setThemePreference(pref: ThemePreference) {
    viewModelScope.launch { themePrefs.setThemePreference(pref) }
  }

  fun onImagePicked(uri: Uri) {
    viewModelScope.launch {
      val loaded = repository.loadPhotoFromUri(uri)
      if (loaded != null) {
        val (bitmap, name) = loaded
        cancelImageJob()
        _imageState.update {
          it.copy(
            sourceUri = uri,
            sourceLabel = name,
            isSampleImage = false,
            originalPreview = bitmap,
            upscaledPreview = null,
            sourceWidth = bitmap.width,
            sourceHeight = bitmap.height,
            sliderPosition = 0.5f,
            zoom2x = false,
            jobState = ImageJobState.Idle,
          )
        }
      } else {
        _snackbarMessage.value = "Couldn't open photo"
      }
    }
  }

  fun setImageScaleTarget(target: ScaleTarget) {
    _imageState.update { it.copy(scaleTarget = target) }
  }

  fun setTilePreset(preset: TileSizePreset) {
    _imageState.update { it.copy(tilePreset = preset) }
  }

  fun setSharpenStrength(value: Float) {
    _imageState.update { it.copy(sharpenStrength = value.coerceIn(0f, 1f)) }
  }

  fun setSliderPosition(position: Float) {
    _imageState.update { it.copy(sliderPosition = position.coerceIn(0.03f, 0.97f)) }
  }

  fun toggleZoom2x() {
    _imageState.update { it.copy(zoom2x = !it.zoom2x) }
  }

  fun startImageUpscale() {
    val state = _imageState.value
    val source = state.originalPreview ?: return
    if (state.jobState is ImageJobState.Processing) return

    imageJob?.cancel()
    val startMs = SystemClock.elapsedRealtime()
    imageJob = viewModelScope.launch {
      _imageState.update {
        it.copy(
          jobState = ImageJobState.Processing(
            progress = 0.02f,
            currentTile = 0,
            totalTiles = TiledImageUpscaler.computeTileCount(source.width, source.height, state.tilePreset),
            phase = "Tiling ${state.tilePreset.label}px",
            elapsedMs = 0L,
            etaMs = null,
          ),
        )
      }
      try {
        val result = repository.upscaleImage(
          source = source,
          target = state.scaleTarget,
          tilePreset = state.tilePreset,
          sharpenAmount = state.sharpenStrength,
          onProgress = { p ->
            _imageState.update { current ->
              current.copy(
                jobState = ImageJobState.Processing(
                  progress = p.progress,
                  currentTile = p.currentTile,
                  totalTiles = p.totalTiles,
                  phase = "Tile ${p.currentTile}/${p.totalTiles}",
                  elapsedMs = p.elapsedMs,
                  etaMs = p.etaMs,
                ),
              )
            }
          },
        )
        _activeBackend.value = result.backendUsed
        _imageState.update {
          it.copy(
            upscaledPreview = result.previewBitmap,
            sliderPosition = 0.5f,
            jobState = ImageJobState.Completed(
              outputFilePath = result.fullBitmapFile.absolutePath,
              outputWidth = result.outputResolution.width,
              outputHeight = result.outputResolution.height,
              outputBytes = result.fileBytes,
              elapsedMs = result.elapsedMs,
              tileCount = result.tileCount,
              backendUsed = result.backendUsed,
              savedToGallery = false,
            ),
          )
        }
        refreshCacheStats()
      } catch (_: CancellationException) {
        _imageState.update {
          it.copy(jobState = ImageJobState.Cancelled(SystemClock.elapsedRealtime() - startMs))
        }
        refreshCacheStats()
      } catch (t: Throwable) {
        _imageState.update {
          it.copy(jobState = ImageJobState.Error(t.message ?: "Upscale failed"))
        }
      }
    }
  }

  fun cancelImageJob() {
    imageJob?.cancel()
    imageJob = null
  }

  fun saveCompletedImageToGallery() {
    val completed = _imageState.value.jobState as? ImageJobState.Completed ?: return
    viewModelScope.launch {
      val name = "4KForge_${completed.outputWidth}x${completed.outputHeight}_${System.currentTimeMillis()}.jpg"
      val saved = repository.saveOutputToGallery(completed.outputFilePath, name)
      if (saved) {
        _imageState.update { it.copy(jobState = completed.copy(savedToGallery = true)) }
        _snackbarMessage.value = "Saved to Pictures/4KForge"
      } else {
        _snackbarMessage.value = "Save failed"
      }
    }
  }

  fun onVideoPicked(uri: Uri) {
    viewModelScope.launch {
      val meta = repository.probeVideo(uri)
      if (meta == null) {
        _snackbarMessage.value = "Couldn't read video"
        return@launch
      }
      val midFrame = repository.extractVideoFrame(uri, (meta.durationMs * 1000L) / 3L)
      cancelVideoJob()
      _videoState.update {
        it.copy(
          metadata = meta,
          sampleFrameBefore = midFrame ?: it.sampleFrameBefore,
          outputVideoPath = null,
          previewOriginal = true,
          jobState = VideoJobState.Idle,
        )
      }
    }
  }

  fun setVideoScaleTarget(target: ScaleTarget) {
    _videoState.update { it.copy(scaleTarget = target) }
  }

  fun setVideoExportMode(mode: VideoExportMode) {
    _videoState.update { it.copy(exportMode = mode) }
  }

  fun setUseHardwareHevc(enabled: Boolean) {
    _videoState.update { it.copy(useHardwareHevc = enabled) }
  }

  fun toggleVideoPreviewSource(showOriginal: Boolean) {
    _videoState.update { it.copy(previewOriginal = showOriginal) }
  }

  /**
   * Builds a genuine 3-second MP4 from the built-in sample photo and immediately
   * transcodes it to 4K (or highest encoder-supported resolution) so anyone can
   * verify real MP4 4K rendering even without local videos.
   */
  fun generateDemoClipAndRender4k() {
    val vs = _videoState.value
    if (vs.jobState is VideoJobState.Processing || vs.jobState is VideoJobState.PreparingDemo) return
    val sourceBitmap = vs.sampleFrameBefore ?: _imageState.value.originalPreview ?: return

    videoJob?.cancel()
    videoJob = viewModelScope.launch {
      try {
        _videoState.update { it.copy(jobState = VideoJobState.PreparingDemo(0f)) }
        val demoFile = repository.createDemoVideoClip(sourceBitmap) { p ->
          _videoState.update { it.copy(jobState = VideoJobState.PreparingDemo(p)) }
        }
        val demoUri = Uri.fromFile(demoFile)
        val meta = repository.probeVideo(demoUri)?.copy(
          displayName = "Alpine_Demo.mp4",
          isSampleTemplate = false,
        ) ?: return@launch

        _videoState.update {
          it.copy(
            metadata = meta,
            previewOriginal = true,
            outputVideoPath = null,
            jobState = VideoJobState.Idle,
          )
        }
        refreshCacheStats()
        startVideo4kRenderInternal(demoUri, meta)
      } catch (_: CancellationException) {
        _videoState.update { it.copy(jobState = VideoJobState.Cancelled(0L)) }
      } catch (t: Throwable) {
        _videoState.update {
          it.copy(jobState = VideoJobState.Error(t.message ?: "Video encoder error"))
        }
      }
    }
  }

  fun startVideo4kRender() {
    val vs = _videoState.value
    val uri = vs.metadata.uri
    if (uri == null) {
      generateDemoClipAndRender4k()
      return
    }
    if (vs.jobState is VideoJobState.Processing || vs.jobState is VideoJobState.PreparingDemo) return
    videoJob?.cancel()
    videoJob = viewModelScope.launch {
      startVideo4kRenderInternal(uri, vs.metadata)
    }
  }

  private suspend fun startVideo4kRenderInternal(
    inputUri: Uri,
    meta: com.example.model.VideoMetadata,
  ) {
    val vs = _videoState.value
    val startMs = SystemClock.elapsedRealtime()
    val targetRes = TiledImageUpscaler.computeTargetResolution(
      meta.width,
      meta.height,
      vs.scaleTarget,
    )
    val sharpen = if (vs.exportMode == VideoExportMode.AI_FRAMES) 0.72f else 0.42f

    try {
      _videoState.update {
        it.copy(
          jobState = VideoJobState.Processing(
            progress = 0.02f,
            currentFrame = 0,
            totalFrames = 1,
            fps = 0f,
            phase = "Opening ${targetRes.formatted} encoder",
            elapsedMs = 0L,
            etaMs = null,
          ),
        )
      }

      val result = repository.transcodeVideoTo4k(
        inputUri = inputUri,
        targetResolution = targetRes,
        preferHevc = vs.useHardwareHevc,
        sharpenStrength = sharpen,
        onProgress = { p ->
          _videoState.update { state ->
            state.copy(
              jobState = VideoJobState.Processing(
                progress = p.progress,
                currentFrame = p.framesDone,
                totalFrames = p.estimatedTotalFrames,
                fps = p.fps,
                phase = p.phase,
                elapsedMs = p.elapsedMs,
                etaMs = p.etaMs,
              ),
            )
          }
        },
      )

      _videoState.update {
        it.copy(
          outputVideoPath = result.outputFile.absolutePath,
          previewOriginal = false,
          jobState = VideoJobState.Completed(
            outputFilePath = result.outputFile.absolutePath,
            outputResolution = result.outputResolution,
            codecUsed = result.codecLabel,
            framesEncoded = result.framesEncoded,
            fileSizeBytes = result.fileSizeBytes,
            elapsedMs = result.elapsedMs,
            clampedFromRequested = result.clampedFromRequested,
            savedToGallery = false,
          ),
        )
      }
      refreshCacheStats()
    } catch (_: CancellationException) {
      _videoState.update {
        it.copy(jobState = VideoJobState.Cancelled(SystemClock.elapsedRealtime() - startMs))
      }
      refreshCacheStats()
    } catch (t: Throwable) {
      _videoState.update {
        it.copy(jobState = VideoJobState.Error(t.message ?: "4K render failed on this codec"))
      }
    }
  }

  fun cancelVideoJob() {
    videoJob?.cancel()
    videoJob = null
  }

  fun saveCompletedVideoToGallery() {
    val completed = _videoState.value.jobState as? VideoJobState.Completed ?: return
    viewModelScope.launch {
      val name = "4KForge_${completed.outputResolution.width}x${completed.outputResolution.height}_${System.currentTimeMillis()}.mp4"
      val saved = repository.saveVideoToGallery(completed.outputFilePath, name)
      if (saved) {
        _videoState.update { it.copy(jobState = completed.copy(savedToGallery = true)) }
        _snackbarMessage.value = "Saved MP4 to Movies/4KForge"
      } else {
        _snackbarMessage.value = "Could not save MP4"
      }
    }
  }

  fun getVideoCommands(): List<FfmpegCommandStep> {
    val vs = _videoState.value
    val targetRes = TiledImageUpscaler.computeTargetResolution(
      vs.metadata.width,
      vs.metadata.height,
      vs.scaleTarget,
    )
    return FfmpegCommandBuilder.buildPipeline(
      meta = vs.metadata,
      targetResolution = targetRes,
      mode = vs.exportMode,
      useHardwareHevc = vs.useHardwareHevc,
    )
  }

  fun cleanTempCache() {
    viewModelScope.launch {
      val beforeBytes = _cacheStats.value.totalBytes
      val updated = repository.clearCache()
      _cacheStats.value = updated
      val freedMb = String.format("%.1f", (beforeBytes - updated.totalBytes).coerceAtLeast(0L) / (1024f * 1024f))
      _snackbarMessage.value = "Cleared $freedMb MB"
    }
  }

  fun refreshDeviceStats() {
    _capability.value = repository.inspectDevice()
    refreshCacheStats()
  }

  private fun refreshCacheStats() {
    viewModelScope.launch {
      _cacheStats.value = repository.getCacheStats()
    }
  }

  fun notifyMessage(message: String) {
    _snackbarMessage.value = message
  }

  fun clearSnackbar() {
    _snackbarMessage.value = null
  }

  override fun onCleared() {
    imageJob?.cancel()
    videoJob?.cancel()
    repository.releaseNative()
    super.onCleared()
  }
}
