package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Optical viewfinder corner brackets + smooth sweeping laser scanline while rendering.
 */
@Composable
fun OpticalViewfinderOverlay(
  isScanning: Boolean,
  accentColor: Color,
  modifier: Modifier = Modifier,
) {
  val infinite = rememberInfiniteTransition(label = "viewfinder")
  val scanY by infinite.animateFloat(
    initialValue = 0f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 1900, easing = FastOutSlowInEasing),
      repeatMode = RepeatMode.Reverse,
    ),
    label = "scanY",
  )
  val pulseAlpha by infinite.animateFloat(
    initialValue = 0.45f,
    targetValue = 0.95f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 900, easing = LinearEasing),
      repeatMode = RepeatMode.Reverse,
    ),
    label = "pulseAlpha",
  )

  Canvas(modifier = modifier.fillMaxSize()) {
    val bracketLen = 18.dp.toPx()
    val inset = 12.dp.toPx()
    val strokeW = if (isScanning) 2.2.dp.toPx() else 1.4.dp.toPx()
    val bracketColor = if (isScanning) {
      accentColor.copy(alpha = pulseAlpha)
    } else {
      Color.White.copy(alpha = 0.52f)
    }

    // Top-left
    drawLine(bracketColor, Offset(inset, inset), Offset(inset + bracketLen, inset), strokeW, StrokeCap.Square)
    drawLine(bracketColor, Offset(inset, inset), Offset(inset, inset + bracketLen), strokeW, StrokeCap.Square)
    // Top-right
    drawLine(bracketColor, Offset(size.width - inset, inset), Offset(size.width - inset - bracketLen, inset), strokeW, StrokeCap.Square)
    drawLine(bracketColor, Offset(size.width - inset, inset), Offset(size.width - inset, inset + bracketLen), strokeW, StrokeCap.Square)
    // Bottom-left
    drawLine(bracketColor, Offset(inset, size.height - inset), Offset(inset + bracketLen, size.height - inset), strokeW, StrokeCap.Square)
    drawLine(bracketColor, Offset(inset, size.height - inset), Offset(inset, size.height - inset - bracketLen), strokeW, StrokeCap.Square)
    // Bottom-right
    drawLine(bracketColor, Offset(size.width - inset, size.height - inset), Offset(size.width - inset - bracketLen, size.height - inset), strokeW, StrokeCap.Square)
    drawLine(bracketColor, Offset(size.width - inset, size.height - inset), Offset(size.width - inset, size.height - inset - bracketLen), strokeW, StrokeCap.Square)

    // Laser sweep line during active upscale / video encode
    if (isScanning) {
      val y = scanY * size.height
      val trailHeight = 56.dp.toPx()
      drawRect(
        brush = Brush.verticalGradient(
          colors = listOf(
            Color.Transparent,
            accentColor.copy(alpha = 0.24f),
            Color.Transparent,
          ),
          startY = (y - trailHeight).coerceAtLeast(0f),
          endY = (y + trailHeight).coerceAtMost(size.height),
        ),
        topLeft = Offset(0f, (y - trailHeight).coerceAtLeast(0f)),
        size = androidx.compose.ui.geometry.Size(
          width = size.width,
          height = (trailHeight * 2f).coerceAtMost(size.height),
        ),
      )
      drawLine(
        color = accentColor,
        start = Offset(0f, y),
        end = Offset(size.width, y),
        strokeWidth = 2.dp.toPx(),
      )
    }
  }
}

/**
 * Subtle hardware tally light dot (pulsing amber while rendering, steady green when local/idle).
 */
@Composable
fun TallyDot(
  color: Color,
  pulsing: Boolean,
  modifier: Modifier = Modifier,
) {
  val alpha = if (pulsing) {
    val inf = rememberInfiniteTransition(label = "tally")
    val a by inf.animateFloat(
      initialValue = 0.35f,
      targetValue = 1f,
      animationSpec = infiniteRepeatable(tween(520), RepeatMode.Reverse),
      label = "tallyAlpha",
    )
    a
  } else 1f

  Box(
    modifier = modifier
      .size(7.dp)
      .alpha(alpha)
      .clip(CircleShape)
      .background(color),
  )
}

/**
 * Spring-animated hardware segmented control pill (no clunky M3 FilterChip borders).
 */
@Composable
fun <T> StudioSegmentedControl(
  items: List<T>,
  selected: T,
  label: (T) -> String,
  onSelect: (T) -> Unit,
  enabled: Boolean = true,
  modifier: Modifier = Modifier,
) {
  val haptics = LocalHapticFeedback.current
  val selectedIndex = items.indexOf(selected).coerceAtLeast(0)

  BoxWithConstraints(
    modifier = modifier
      .height(48.dp)
      .clip(RoundedCornerShape(10.dp))
      .background(MaterialTheme.colorScheme.surfaceContainer)
      .padding(3.dp),
  ) {
    val slotWidth = maxWidth / items.size.coerceAtLeast(1)
    val thumbOffset by animateDpAsState(
      targetValue = slotWidth * selectedIndex,
      animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
      label = "segmentOffset",
    )

    // Sliding active indicator
    Box(
      modifier = Modifier
        .offset(x = thumbOffset)
        .width(slotWidth)
        .fillMaxHeight()
        .clip(RoundedCornerShape(8.dp))
        .background(MaterialTheme.colorScheme.surface),
    )

    Row(modifier = Modifier.fillMaxSize()) {
      items.forEach { item ->
        val isSelected = item == selected
        Box(
          contentAlignment = Alignment.Center,
          modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .clip(RoundedCornerShape(8.dp))
            .clickable(
              enabled = enabled,
              interactionSource = remember { MutableInteractionSource() },
              indication = null,
            ) {
              if (!isSelected) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onSelect(item)
              }
            },
        ) {
          Text(
            text = label(item),
            style = MaterialTheme.typography.labelMedium.copy(
              fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (isSelected) {
              MaterialTheme.colorScheme.onSurface
            } else {
              MaterialTheme.colorScheme.onSurfaceVariant
            },
          )
        }
      }
    }
  }
}

/**
 * Rolling vertical counter transition for crisp numeric metrics (frame #, tile #, %).
 */
@Composable
fun AnimatedMetricText(
  text: String,
  style: TextStyle,
  color: Color,
  modifier: Modifier = Modifier,
) {
  AnimatedContent(
    targetState = text,
    transitionSpec = {
      (slideInVertically(tween(180)) { it / 2 } + fadeIn(tween(150)))
        .togetherWith(slideOutVertically(tween(160)) { -it / 2 } + fadeOut(tween(120)))
    },
    label = "metricRoll",
    modifier = modifier,
  ) { value ->
    Text(text = value, style = style, color = color, maxLines = 1)
  }
}
