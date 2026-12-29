package com.example.ui.screens

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.FfmpegCommandBuilder
import com.example.engine.TiledImageUpscaler
import com.example.model.CapabilityLevel
import com.example.model.DeviceCapability
import com.example.model.ScaleTarget
import com.example.model.VideoExportMode
import com.example.model.VideoJobState
import com.example.model.VideoWorkspaceState
import com.example.ui.components.OpticalViewfinderOverlay
import com.example.ui.components.SlimRenderBar
import com.example.ui.components.StatusTag
import com.example.ui.components.StudioSegmentedControl
import com.example.ui.components.TallyDot
import com.example.ui.components.VideoPreviewSurface
import com.example.ui.components.formatBytes
import com.example.ui.components.formatDuration
import java.io.File

@Composable
fun VideoUpscaleScreen(
  state: VideoWorkspaceState,
  capability: DeviceCapability,
  onPickVideo: () -> Unit,
  onScaleTargetChange: (ScaleTarget) -> Unit,
  onExportModeChange: (VideoExportMode) -> Unit,
  onHardwareHevcToggle: (Boolean) -> Unit,
  onTogglePreviewSource: (Boolean) -> Unit,
  onStartRender4k: () -> Unit,
  onCancelVideoJob: () -> Unit,
  onSaveVideoToGallery: () -> Unit,
  onCopyCommands: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val haptics = LocalHapticFeedback.current
  var showCliDrawer by remember { mutableStateOf(false) }

  val meta = state.metadata
  val targetRes = remember(meta.width, meta.height, state.scaleTarget) {
    TiledImageUpscaler.computeTargetResolution(meta.width, meta.height, state.scaleTarget)
  }
  val commands = remember(meta, targetRes, state.exportMode, state.useHardwareHevc) {
    FfmpegCommandBuilder.buildPipeline(meta, targetRes, state.exportMode, state.useHardwareHevc)
  }
  val isBusy = state.jobState is VideoJobState.Processing || state.jobState is VideoJobState.PreparingDemo
  val hasOutput = state.outputVideoPath != null && File(state.outputVideoPath).exists()

  val activeVideoUri: Uri? = remember(state.outputVideoPath, meta.uri, state.previewOriginal) {
    when {
      hasOutput && !state.previewOriginal -> Uri.fromFile(File(state.outputVideoPath!!))
      meta.uri != null -> meta.uri
      else -> null
    }
  }

  val ctaInteraction = remember { MutableInteractionSource() }
  val ctaPressed by ctaInteraction.collectIsPressedAsState()
  val ctaScale by animateFloatAsState(
    targetValue = if (ctaPressed) 0.97f else 1f,
    animationSpec = spring(dampingRatio = 0.65f, stiffness = 500f),
    label = "videoCtaScale",
  )

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // 1. Live Cinema Monitor Viewport (plays real source OR rendered 4K MP4!)
    item {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .widthIn(max = 640.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF050608))
            .border(0.75.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
        ) {
          if (activeVideoUri != null) {
            VideoPreviewSurface(
              videoUri = activeVideoUri,
              modifier = Modifier.fillMaxSize(),
            )
          } else {
            val fallbackFrame = remember(state.sampleFrameBefore) { state.sampleFrameBefore?.asImageBitmap() }
            if (fallbackFrame != null) {
              Image(
                bitmap = fallbackFrame,
                contentDescription = "Preview frame",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
              )
              Box(
                modifier = Modifier
                  .fillMaxSize()
                  .background(Color.Black.copy(alpha = 0.28f)),
              )
            }
          }

          OpticalViewfinderOverlay(
            isScanning = isBusy,
            accentColor = MaterialTheme.colorScheme.primary,
          )

          // Top-left live playback stamp
          val stampLabel = when {
            isBusy -> "ENCODING"
            hasOutput && !state.previewOriginal -> {
              val comp = state.jobState as? VideoJobState.Completed
              "MP4  ·  ${comp?.outputResolution?.formatted ?: targetRes.formatted}"
            }
            meta.uri != null -> "SRC  ·  ${meta.width}×${meta.height}"
            else -> "NO CLIP"
          }
          Row(
            modifier = Modifier
              .align(Alignment.TopStart)
              .padding(16.dp)
              .clip(RoundedCornerShape(4.dp))
              .background(
                if (hasOutput && !state.previewOriginal && !isBusy) {
                  MaterialTheme.colorScheme.primary.copy(alpha = 0.92f)
                } else Color.Black.copy(alpha = 0.6f),
              )
              .padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
          ) {
            if (isBusy) {
              TallyDot(color = MaterialTheme.colorScheme.primary, pulsing = true)
            }
            Text(
              text = stampLabel,
              style = MaterialTheme.typography.labelSmall,
              color = if (hasOutput && !state.previewOriginal && !isBusy) {
                MaterialTheme.colorScheme.onPrimary
              } else Color.White,
            )
          }

          // Top-right quick Source / 4K toggle once rendered
          if (hasOutput && meta.uri != null && !isBusy) {
            Row(
              modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(14.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = 0.65f)),
            ) {
              ToggleChipMini(
                text = "SRC",
                selected = state.previewOriginal,
                onClick = { onTogglePreviewSource(true) },
              )
              ToggleChipMini(
                text = "OUT",
                selected = !state.previewOriginal,
                onClick = { onTogglePreviewSource(false) },
              )
            }
          }
        }

        // Clip meta bar + Import button
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = meta.displayName,
              style = MaterialTheme.typography.titleSmall,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = if (meta.uri != null) {
                "${formatDuration(meta.durationMs)}  ·  ${String.format("%.0f", meta.fps)} fps  ·  ${if (meta.hasAudioTrack) "AAC copy" else "No audio"}  ·  → ${targetRes.formatted}"
              } else {
                "Import a clip or tap Render to test with a 3s 1080p MP4"
              },
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          Spacer(Modifier.width(8.dp))
          OutlinedButton(
            onClick = onPickVideo,
            enabled = !isBusy,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outline),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            modifier = Modifier.testTag("pick_video_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.VideoFile,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text("Import", style = MaterialTheme.typography.labelMedium)
          }
        }
      }
    }

    // 2. Live render progress / completed real MP4 bar
    item {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .widthIn(max = 640.dp),
      ) {
        AnimatedContent(
          targetState = state.jobState,
          transitionSpec = { (fadeIn() + expandVertically()).togetherWith(fadeOut() + shrinkVertically()) },
          label = "vidJobTransition",
        ) { job ->
          when (job) {
            is VideoJobState.PreparingDemo -> {
              SlimRenderBar(
                progress = job.progress,
                label = "Building 1080p source clip",
                meta = "Encoding 72 frames via MediaCodec",
                onCancel = onCancelVideoJob,
                cancelTestTag = "cancel_video_button",
              )
            }

            is VideoJobState.Processing -> {
              SlimRenderBar(
                progress = job.progress,
                label = job.phase,
                meta = "F${job.currentFrame}/${job.totalFrames}  ·  ${String.format("%.1f", job.fps)} fps  ·  ETA ${job.etaMs?.let(::formatDuration) ?: "--"}",
                onCancel = onCancelVideoJob,
                cancelTestTag = "cancel_video_button",
              )
            }

            is VideoJobState.Completed -> {
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = "${job.outputResolution.formatted} ${job.codecUsed}  ·  ${formatBytes(job.fileSizeBytes)}",
                      style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                      color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                      text = buildString {
                        append("${job.framesEncoded} frames in ${formatDuration(job.elapsedMs)}")
                        if (job.clampedFromRequested) append("  ·  capped to device max")
                      },
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                    )
                  }
                  Spacer(Modifier.width(8.dp))
                  Button(
                    onClick = onSaveVideoToGallery,
                    enabled = !job.savedToGallery,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                      containerColor = MaterialTheme.colorScheme.secondary,
                      contentColor = MaterialTheme.colorScheme.onSecondary,
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("save_video_button"),
                  ) {
                    Icon(
                      imageVector = if (job.savedToGallery) Icons.Rounded.Check else Icons.Rounded.Download,
                      contentDescription = null,
                      modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(if (job.savedToGallery) "Saved" else "Save", style = MaterialTheme.typography.labelMedium)
                  }
                }
              }
            }

            is VideoJobState.Cancelled -> {
              Text(
                text = "Render stopped (${formatDuration(job.elapsedMs)})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }

            is VideoJobState.Error -> {
              Text(
                text = job.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
              )
            }

            VideoJobState.Idle -> {}
          }
        }
      }
    }

    // 3. Compact Cinema Export Controls
    item {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .widthIn(max = 640.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        // Inline hardware encoder ceiling strip
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            TallyDot(
              color = when (capability.videoLevel) {
                CapabilityLevel.OPTIMAL -> MaterialTheme.colorScheme.secondary
                CapabilityLevel.CAUTION -> MaterialTheme.colorScheme.tertiary
                CapabilityLevel.LIMITED -> MaterialTheme.colorScheme.error
              },
              pulsing = false,
            )
            Text(
              text = "${capability.totalRamMb / 1024}GB RAM  ·  ${capability.vulkanVersionLabel}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          StatusTag(
            text = "MAX ${capability.maxEncoderRes.formatted} ${capability.maxEncoderCodec}",
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }

        StudioSegmentedControl(
          items = ScaleTarget.entries,
          selected = state.scaleTarget,
          label = { "${it.label}  ·  ${it.subtitle}" },
          onSelect = onScaleTargetChange,
          enabled = !isBusy,
          modifier = Modifier.fillMaxWidth(),
        )

        StudioSegmentedControl(
          items = VideoExportMode.entries,
          selected = state.exportMode,
          label = { it.label },
          onSelect = onExportModeChange,
          enabled = !isBusy,
          modifier = Modifier.fillMaxWidth(),
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "HEVC / H.265 Codec",
              style = MaterialTheme.typography.titleSmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = "Smaller 4K files; falls back to H.264 if unsupported",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Switch(
            checked = state.useHardwareHevc,
            onCheckedChange = onHardwareHevcToggle,
            enabled = !isBusy,
            modifier = Modifier.testTag("hevc_switch"),
          )
        }

        // Primary render button
        Button(
          onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            onStartRender4k()
          },
          enabled = !isBusy,
          interactionSource = ctaInteraction,
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .graphicsLayer {
              scaleX = ctaScale
              scaleY = ctaScale
            }
            .testTag("start_video_job_button"),
        ) {
          Text(
            text = if (meta.uri == null) {
              "Render Demo ${state.scaleTarget.label} MP4"
            } else {
              "Render ${state.scaleTarget.label} MP4  ·  ${targetRes.formatted}"
            },
            style = MaterialTheme.typography.labelLarge,
          )
        }

        // Collapsible FFmpeg CLI drawer (hidden by default so UI stays clean!)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .padding(horizontal = 2.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Terminal,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = "FFmpeg CLI Commands",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Row {
            if (showCliDrawer) {
              IconButton(
                onClick = { onCopyCommands(FfmpegCommandBuilder.joinCommands(commands)) },
                modifier = Modifier.testTag("copy_ffmpeg_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.ContentCopy,
                  contentDescription = "Copy commands",
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(18.dp),
                )
              }
            }
            IconButton(
              onClick = { showCliDrawer = !showCliDrawer },
              modifier = Modifier.testTag("toggle_ffmpeg_drawer"),
            ) {
              Icon(
                imageVector = if (showCliDrawer) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = "Toggle FFmpeg commands",
                modifier = Modifier.size(20.dp),
              )
            }
          }
        }

        AnimatedVisibility(
          visible = showCliDrawer,
          enter = expandVertically() + fadeIn(),
          exit = shrinkVertically() + fadeOut(),
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            commands.forEach { step ->
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Column(
                  modifier = Modifier.padding(10.dp),
                  verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  Text(
                    text = "${step.index}. ${step.title}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                  )
                  Text(
                    text = step.command,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                }
              }
            }
          }
        }
      }
    }

    item { Spacer(Modifier.height(10.dp)) }
  }
}

@Composable
private fun ToggleChipMini(
  text: String,
  selected: Boolean,
  onClick: () -> Unit,
) {
  Surface(
    onClick = onClick,
    shape = RoundedCornerShape(5.dp),
    color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelSmall,
      color = if (selected) MaterialTheme.colorScheme.onPrimary else Color.White,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
    )
  }
}
