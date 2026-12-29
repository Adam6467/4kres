package com.example.ui.components

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Clean, chrome-free looping MP4 player using TextureView + MediaPlayer so users
 * can directly play back both their source clip and the real rendered 4K MP4.
 */
@Composable
fun VideoPreviewSurface(
  videoUri: Uri,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  var isPlaying by remember(videoUri) { mutableStateOf(true) }
  var isMuted by remember { mutableStateOf(true) }
  var showPlayBadge by remember(videoUri) { mutableStateOf(false) }
  var playerRef by remember(videoUri) { mutableStateOf<MediaPlayer?>(null) }

  DisposableEffect(videoUri) {
    onDispose {
      try {
        playerRef?.stop()
      } catch (_: Throwable) {}
      try {
        playerRef?.release()
      } catch (_: Throwable) {}
      playerRef = null
    }
  }

  Box(
    modifier = modifier
      .background(Color.Black)
      .clickable {
        val mp = playerRef ?: return@clickable
        if (mp.isPlaying) {
          mp.pause()
          isPlaying = false
          showPlayBadge = true
        } else {
          mp.start()
          isPlaying = true
          showPlayBadge = false
        }
      },
  ) {
    AndroidView(
      factory = { ctx ->
        TextureView(ctx).apply {
          surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
              preparePlayer(this@apply, st, videoUri, isMuted) { mp ->
                playerRef = mp
                isPlaying = true
              }
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
              playerRef?.let { mp -> applyCenterCrop(this@apply, mp.videoWidth, mp.videoHeight) }
            }

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
              try {
                playerRef?.release()
              } catch (_: Throwable) {}
              playerRef = null
              return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
          }
        }
      },
      update = { view ->
        val currentTag = view.tag as? Uri
        if (currentTag != videoUri && view.isAvailable && view.surfaceTexture != null) {
          view.tag = videoUri
          try {
            playerRef?.release()
          } catch (_: Throwable) {}
          preparePlayer(view, view.surfaceTexture!!, videoUri, isMuted) { mp ->
            playerRef = mp
            isPlaying = true
          }
        }
      },
      modifier = Modifier.fillMaxSize(),
    )

    // Minimalist pause indicator
    AnimatedVisibility(
      visible = showPlayBadge || !isPlaying,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier.align(Alignment.Center),
    ) {
      Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
          .size(56.dp)
          .clip(CircleShape)
          .background(Color.Black.copy(alpha = 0.58f)),
      ) {
        Icon(
          imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
          contentDescription = null,
          tint = Color.White,
          modifier = Modifier.size(30.dp),
        )
      }
    }

    // Compact mute toggle (48dp touch target preserved)
    IconButton(
      onClick = {
        isMuted = !isMuted
        val vol = if (isMuted) 0f else 1f
        playerRef?.setVolume(vol, vol)
      },
      colors = IconButtonDefaults.iconButtonColors(
        containerColor = Color.Black.copy(alpha = 0.52f),
        contentColor = Color.White,
      ),
      modifier = Modifier
        .align(Alignment.BottomEnd)
        .padding(6.dp),
    ) {
      Icon(
        imageVector = if (isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
        contentDescription = "Toggle audio mute",
        modifier = Modifier.size(18.dp),
      )
    }
  }
}

private fun preparePlayer(
  view: TextureView,
  st: SurfaceTexture,
  uri: Uri,
  muted: Boolean,
  onReady: (MediaPlayer) -> Unit,
) {
  view.tag = uri
  val mp = MediaPlayer()
  try {
    mp.setDataSource(view.context, uri)
    mp.setSurface(Surface(st))
    mp.isLooping = true
    val vol = if (muted) 0f else 1f
    mp.setVolume(vol, vol)
    mp.setOnVideoSizeChangedListener { _, vw, vh ->
      applyCenterCrop(view, vw, vh)
    }
    mp.setOnPreparedListener {
      it.start()
      onReady(it)
    }
    mp.setOnErrorListener { _, _, _ -> true }
    mp.prepareAsync()
  } catch (_: Throwable) {
    try { mp.release() } catch (_: Throwable) {}
  }
}

private fun applyCenterCrop(view: TextureView, videoW: Int, videoH: Int) {
  if (videoW <= 0 || videoH <= 0 || view.width <= 0 || view.height <= 0) return
  val viewRatio = view.width.toFloat() / view.height.toFloat()
  val videoRatio = videoW.toFloat() / videoH.toFloat()
  val scaleX: Float
  val scaleY: Float
  if (videoRatio > viewRatio) {
    scaleX = videoRatio / viewRatio
    scaleY = 1f
  } else {
    scaleX = 1f
    scaleY = viewRatio / videoRatio
  }
  val matrix = Matrix()
  matrix.setScale(scaleX, scaleY, view.width / 2f, view.height / 2f)
  view.setTransform(matrix)
}
