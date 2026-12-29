package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.R
import kotlin.math.roundToInt

/**
 * Handcrafted darkroom optical viewport:
 * - Corner viewfinder reticles + live laser scanline during rendering
 * - Spring-animated comparison handle with tactile haptics
 * - Minimal SRC / 4K stamps + 2× sharpness loupe toggle
 */
@Composable
fun BeforeAfterSlider(
  beforeBitmap: Bitmap?,
  afterBitmap: Bitmap?,
  afterBadgeText: String,
  sliderPosition: Float,
  onSliderPositionChange: (Float) -> Unit,
  zoom2x: Boolean,
  onToggleZoom: () -> Unit,
  isProcessing: Boolean = false,
  modifier: Modifier = Modifier,
) {
  val beforeImage = remember(beforeBitmap) { beforeBitmap?.asImageBitmap() }
  val afterImage = remember(afterBitmap) { afterBitmap?.asImageBitmap() }
  var isDragging by remember { mutableStateOf(false) }
  val haptics = LocalHapticFeedback.current

  val zoomScale by animateFloatAsState(
    targetValue = if (zoom2x) 2.25f else 1f,
    animationSpec = spring(dampingRatio = 0.82f, stiffness = 340f),
    label = "zoomScale",
  )
  val handleScale by animateFloatAsState(
    targetValue = if (isDragging) 1.14f else 1f,
    animationSpec = spring(dampingRatio = 0.65f, stiffness = 460f),
    label = "handleScale",
  )
  val hasComparison = beforeImage != null && afterImage != null
  val sliderDesc = stringResource(R.string.cd_before_after_slider)

  BoxWithConstraints(
    modifier = modifier
      .clip(RoundedCornerShape(10.dp))
      .background(Color(0xFF050608))
      .border(0.75.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
      .semantics { contentDescription = sliderDesc }
      .testTag("before_after_slider")
      .then(
        if (hasComparison && !isProcessing) {
          Modifier
            .pointerInput(Unit) {
              detectTapGestures { offset ->
                if (size.width > 0) {
                  haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                  onSliderPositionChange((offset.x / size.width.toFloat()).coerceIn(0.03f, 0.97f))
                }
              }
            }
            .pointerInput(Unit) {
              detectHorizontalDragGestures(
                onDragStart = {
                  isDragging = true
                  haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
                onDragEnd = { isDragging = false },
                onDragCancel = { isDragging = false },
              ) { change, _ ->
                change.consume()
                if (size.width > 0) {
                  onSliderPositionChange((change.position.x / size.width.toFloat()).coerceIn(0.03f, 0.97f))
                }
              }
            }
        } else {
          Modifier
        },
      ),
  ) {
    val widthPx = with(LocalDensity.current) { maxWidth.toPx() }
    val splitPx = (widthPx * sliderPosition).roundToInt()

    if (afterImage != null) {
      Image(
        bitmap = afterImage,
        contentDescription = afterBadgeText,
        contentScale = ContentScale.Crop,
        modifier = Modifier
          .fillMaxSize()
          .graphicsLayer {
            scaleX = zoomScale
            scaleY = zoomScale
          },
      )
    } else if (beforeImage != null) {
      Image(
        bitmap = beforeImage,
        contentDescription = stringResource(R.string.cd_sample_image),
        contentScale = ContentScale.Crop,
        modifier = Modifier
          .fillMaxSize()
          .graphicsLayer {
            scaleX = zoomScale
            scaleY = zoomScale
          },
      )
    }

    if (beforeImage != null && hasComparison) {
      Image(
        bitmap = beforeImage,
        contentDescription = "Original image",
        contentScale = ContentScale.Crop,
        modifier = Modifier
          .fillMaxSize()
          .drawWithContent {
            clipRect(right = size.width * sliderPosition) {
              this@drawWithContent.drawContent()
            }
          }
          .graphicsLayer {
            scaleX = zoomScale
            scaleY = zoomScale
          },
      )
    }

    // Viewfinder brackets + animated scanline sweep
    OpticalViewfinderOverlay(
      isScanning = isProcessing,
      accentColor = MaterialTheme.colorScheme.primary,
    )

    // Minimal corner stamps
    CameraStamp(
      text = if (hasComparison) "SRC" else "RAW",
      accent = false,
      modifier = Modifier
        .align(Alignment.TopStart)
        .padding(18.dp),
    )

    if (hasComparison) {
      CameraStamp(
        text = afterBadgeText,
        accent = true,
        modifier = Modifier
          .align(Alignment.TopEnd)
          .padding(18.dp),
      )
    }

    // Zoom loupe button (48dp touch target)
    IconButton(
      onClick = {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onToggleZoom()
      },
      colors = IconButtonDefaults.iconButtonColors(
        containerColor = Color.Black.copy(alpha = 0.54f),
        contentColor = Color.White,
      ),
      modifier = Modifier
        .align(Alignment.BottomEnd)
        .padding(10.dp)
        .testTag("zoom_toggle_button"),
    ) {
      Icon(
        imageVector = if (zoom2x) Icons.Rounded.ZoomOut else Icons.Rounded.ZoomIn,
        contentDescription = stringResource(R.string.cd_zoom_toggle),
        modifier = Modifier.size(19.dp),
      )
    }

    if (zoom2x) {
      CameraStamp(
        text = "2.2×",
        accent = true,
        modifier = Modifier
          .align(Alignment.BottomStart)
          .padding(18.dp),
      )
    }

    // Ultra-thin optical hairline divider + spring handle
    if (hasComparison && !isProcessing) {
      Box(
        modifier = Modifier
          .offset { IntOffset(splitPx - 1, 0) }
          .width(1.5.dp)
          .fillMaxHeight()
          .background(Color.White.copy(alpha = 0.92f)),
      )

      Surface(
        shape = CircleShape,
        color = Color(0xFF0E1014).copy(alpha = 0.88f),
        shadowElevation = 4.dp,
        modifier = Modifier
          .align(Alignment.CenterStart)
          .offset { IntOffset((splitPx - with(this@BoxWithConstraints) { 24.dp.toPx() }).roundToInt(), 0) }
          .size(48.dp)
          .graphicsLayer {
            scaleX = handleScale
            scaleY = handleScale
          }
          .border(1.5.dp, Color.White.copy(alpha = 0.9f), CircleShape),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = Icons.Rounded.Code,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(18.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun CameraStamp(
  text: String,
  accent: Boolean,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier
      .clip(RoundedCornerShape(4.dp))
      .background(
        if (accent) MaterialTheme.colorScheme.primary.copy(alpha = 0.92f)
        else Color.Black.copy(alpha = 0.56f),
      )
      .padding(horizontal = 6.dp, vertical = 2.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelSmall,
      color = if (accent) MaterialTheme.colorScheme.onPrimary else Color.White,
    )
  }
}
