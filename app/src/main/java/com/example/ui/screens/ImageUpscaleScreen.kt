package com.example.ui.screens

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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.TiledImageUpscaler
import com.example.model.EngineBackend
import com.example.model.ImageJobState
import com.example.model.ImageWorkspaceState
import com.example.model.ScaleTarget
import com.example.model.TileSizePreset
import com.example.ui.components.BeforeAfterSlider
import com.example.ui.components.SlimRenderBar
import com.example.ui.components.StudioSegmentedControl
import com.example.ui.components.formatBytes
import com.example.ui.components.formatDuration

@Composable
fun ImageUpscaleScreen(
  state: ImageWorkspaceState,
  activeBackend: EngineBackend,
  onPickPhoto: () -> Unit,
  onScaleTargetChange: (ScaleTarget) -> Unit,
  onTilePresetChange: (TileSizePreset) -> Unit,
  onSharpenChange: (Float) -> Unit,
  onSliderPositionChange: (Float) -> Unit,
  onToggleZoom: () -> Unit,
  onStartUpscale: () -> Unit,
  onCancelUpscale: () -> Unit,
  onSaveToGallery: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val haptics = LocalHapticFeedback.current
  var showTuning by remember { mutableStateOf(false) }

  val targetRes = remember(state.sourceWidth, state.sourceHeight, state.scaleTarget) {
    TiledImageUpscaler.computeTargetResolution(state.sourceWidth, state.sourceHeight, state.scaleTarget)
  }
  val tileCount = remember(state.sourceWidth, state.sourceHeight, state.tilePreset) {
    if (state.sourceWidth > 0 && state.sourceHeight > 0) {
      TiledImageUpscaler.computeTileCount(state.sourceWidth, state.sourceHeight, state.tilePreset)
    } else 0
  }
  val isProcessing = state.jobState is ImageJobState.Processing

  val ctaInteraction = remember { MutableInteractionSource() }
  val ctaPressed by ctaInteraction.collectIsPressedAsState()
  val ctaScale by animateFloatAsState(
    targetValue = if (ctaPressed) 0.97f else 1f,
    animationSpec = spring(dampingRatio = 0.65f, stiffness = 500f),
    label = "ctaScale",
  )

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // 1. Viewfinder Viewport
    item {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .widthIn(max = 640.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        BeforeAfterSlider(
          beforeBitmap = state.originalPreview,
          afterBitmap = state.upscaledPreview,
          afterBadgeText = state.scaleTarget.label,
          sliderPosition = state.sliderPosition,
          onSliderPositionChange = onSliderPositionChange,
          zoom2x = state.zoom2x,
          onToggleZoom = onToggleZoom,
          isProcessing = isProcessing,
          modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(4f / 3f),
        )

        // Minimal telemetry readout line (camera LCD style)
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = state.sourceLabel,
              style = MaterialTheme.typography.titleSmall,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = if (state.sourceWidth > 0) {
                "${state.sourceWidth}×${state.sourceHeight}  →  ${targetRes.formatted}  ·  ${tileCount}T  ·  ${activeBackend.badge}"
              } else "Loading…",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
              onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                showTuning = !showTuning
              },
              modifier = Modifier.testTag("toggle_tune_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = "Tuning controls",
                tint = if (showTuning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
              )
            }
            OutlinedButton(
              onClick = onPickPhoto,
              enabled = !isProcessing,
              shape = RoundedCornerShape(8.dp),
              border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outline),
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
              modifier = Modifier.testTag("pick_image_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.AddPhotoAlternate,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
              )
              Spacer(Modifier.width(6.dp))
              Text("Import", style = MaterialTheme.typography.labelMedium)
            }
          }
        }
      }
    }

    // 2. Live render progress / result bar
    item {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .widthIn(max = 640.dp),
      ) {
        AnimatedContent(
          targetState = state.jobState,
          transitionSpec = { (fadeIn() + expandVertically()).togetherWith(fadeOut() + shrinkVertically()) },
          label = "imgJobTransition",
        ) { job ->
          when (job) {
            is ImageJobState.Processing -> {
              SlimRenderBar(
                progress = job.progress,
                label = job.phase,
                meta = "${formatDuration(job.elapsedMs)}  ·  ETA ${job.etaMs?.let(::formatDuration) ?: "--"}  ·  ${state.tilePreset.label}px tiles",
                onCancel = onCancelUpscale,
                cancelTestTag = "cancel_image_button",
              )
            }

            is ImageJobState.Completed -> {
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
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
                      text = "${job.outputWidth}×${job.outputHeight}  ·  ${formatBytes(job.outputBytes)}",
                      style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                      color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                      text = "${job.tileCount} tiles in ${formatDuration(job.elapsedMs)}  ·  Drag slider to compare",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                    )
                  }
                  Spacer(Modifier.width(8.dp))
                  Button(
                    onClick = onSaveToGallery,
                    enabled = !job.savedToGallery,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                      containerColor = MaterialTheme.colorScheme.secondary,
                      contentColor = MaterialTheme.colorScheme.onSecondary,
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("save_gallery_button"),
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

            is ImageJobState.Cancelled -> {
              Text(
                text = "Stopped at ${formatDuration(job.elapsedMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 4.dp),
              )
            }

            is ImageJobState.Error -> {
              Text(
                text = job.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(vertical = 4.dp),
              )
            }

            ImageJobState.Idle -> {}
          }
        }
      }
    }

    // 3. Minimal Scale Switch + Expandable Optical Tuning
    item {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .widthIn(max = 640.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        StudioSegmentedControl(
          items = ScaleTarget.entries,
          selected = state.scaleTarget,
          label = { "${it.label}  ·  ${it.subtitle}" },
          onSelect = onScaleTargetChange,
          enabled = !isProcessing,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("image_scale_segmented"),
        )

        AnimatedVisibility(
          visible = showTuning,
          enter = expandVertically() + fadeIn(),
          exit = shrinkVertically() + fadeOut(),
        ) {
          Column(
            modifier = Modifier.padding(top = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "TILE SIZE",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Text(
                text = "${state.tilePreset.overlapPx}px seam blend  ·  ${state.tilePreset.ramHint}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            StudioSegmentedControl(
              items = TileSizePreset.entries,
              selected = state.tilePreset,
              label = { "${it.label} px" },
              onSelect = onTilePresetChange,
              enabled = !isProcessing,
              modifier = Modifier.fillMaxWidth(),
            )

            if (!activeBackend.isNeuralLoaded) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = "MICRO SHARPEN",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = "${(state.sharpenStrength * 100).toInt()}%",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
              Slider(
                value = state.sharpenStrength,
                onValueChange = onSharpenChange,
                enabled = !isProcessing,
                valueRange = 0f..0.9f,
                modifier = Modifier.testTag("sharpen_slider"),
              )
            }
          }
        }

        // Primary shutter-style action trigger with spring bounce
        Button(
          onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            onStartUpscale()
          },
          enabled = !isProcessing && state.originalPreview != null,
          interactionSource = ctaInteraction,
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .graphicsLayer {
              scaleX = ctaScale
              scaleY = ctaScale
            }
            .testTag("upscale_image_button"),
        ) {
          Text(
            text = if (state.upscaledPreview != null) {
              "Re-render ${state.scaleTarget.label}  ·  ${targetRes.formatted}"
            } else {
              "Upscale ${state.scaleTarget.label}  ·  ${targetRes.formatted}"
            },
            style = MaterialTheme.typography.labelLarge,
          )
        }
      }
    }

    item { Spacer(Modifier.height(10.dp)) }
  }
}
