package com.example

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoSizeSelectLarge
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PhotoSizeSelectLarge
import androidx.compose.material.icons.rounded.SettingsBrightness
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.model.AppTab
import com.example.model.ImageJobState
import com.example.model.ThemePreference
import com.example.model.VideoJobState
import com.example.ui.MainViewModel
import com.example.ui.components.LocalStatusIndicator
import com.example.ui.screens.EngineStatusScreen
import com.example.ui.screens.ImageUpscaleScreen
import com.example.ui.screens.VideoUpscaleScreen
import com.example.ui.theme.ForgeOfflineTheme

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      val vm: MainViewModel = viewModel()
      val themePref by vm.themePreference.collectAsStateWithLifecycle()
      ForgeOfflineTheme(themePreference = themePref) {
        ForgeAppRoot(viewModel = vm, themePreference = themePref)
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ForgeAppRoot(
  viewModel: MainViewModel,
  themePreference: ThemePreference,
) {
  val context = LocalContext.current
  val haptics = LocalHapticFeedback.current
  val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
  val imageState by viewModel.imageState.collectAsStateWithLifecycle()
  val videoState by viewModel.videoState.collectAsStateWithLifecycle()
  val capability by viewModel.capability.collectAsStateWithLifecycle()
  val activeBackend by viewModel.activeBackend.collectAsStateWithLifecycle()
  val cacheStats by viewModel.cacheStats.collectAsStateWithLifecycle()
  val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

  val snackbarHostState = remember { SnackbarHostState() }
  val anyBusy = imageState.jobState is ImageJobState.Processing ||
    videoState.jobState is VideoJobState.Processing ||
    videoState.jobState is VideoJobState.PreparingDemo

  LaunchedEffect(snackbarMessage) {
    val msg = snackbarMessage ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(msg)
    viewModel.clearSnackbar()
  }

  val imagePicker = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickVisualMedia(),
  ) { uri -> if (uri != null) viewModel.onImagePicked(uri) }

  val videoPicker = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickVisualMedia(),
  ) { uri -> if (uri != null) viewModel.onVideoPicked(uri) }

  BackHandler(enabled = selectedTab != AppTab.IMAGE) {
    viewModel.selectTab(AppTab.IMAGE)
  }

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val useNavRail = maxWidth >= 600.dp

    Scaffold(
      containerColor = MaterialTheme.colorScheme.background,
      contentWindowInsets = WindowInsets.safeDrawing,
      snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
      topBar = {
        Column {
          TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
              containerColor = MaterialTheme.colorScheme.background,
              titleContentColor = MaterialTheme.colorScheme.onBackground,
            ),
            title = {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Text(
                  text = "4KForge",
                  style = MaterialTheme.typography.headlineSmall,
                )
                LocalStatusIndicator(busy = anyBusy)
              }
            },
            actions = {
              IconButton(
                onClick = {
                  haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                  viewModel.cycleThemePreference()
                },
                modifier = Modifier.testTag("theme_toggle_button"),
              ) {
                Icon(
                  imageVector = when (themePreference) {
                    ThemePreference.DARK -> Icons.Rounded.DarkMode
                    ThemePreference.LIGHT -> Icons.Rounded.LightMode
                    ThemePreference.SYSTEM -> Icons.Rounded.SettingsBrightness
                  },
                  contentDescription = stringResource(R.string.cd_toggle_theme),
                  modifier = Modifier.size(20.dp),
                )
              }
            },
          )
          HorizontalDivider(thickness = 0.75.dp, color = MaterialTheme.colorScheme.outlineVariant)
        }
      },
      bottomBar = {
        if (!useNavRail) {
          StudioBottomBar(
            selectedTab = selectedTab,
            onSelectTab = { tab ->
              haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              viewModel.selectTab(tab)
            },
          )
        }
      },
    ) { innerPadding ->
      Row(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding),
      ) {
        if (useNavRail) {
          NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
            AppTab.entries.forEach { tab ->
              val selected = selectedTab == tab
              NavigationRailItem(
                selected = selected,
                onClick = { viewModel.selectTab(tab) },
                icon = { Icon(tabIcon(tab, selected), contentDescription = tab.label) },
                label = { Text(tab.label) },
                modifier = Modifier.testTag("nav_rail_${tab.name.lowercase()}"),
              )
            }
          }
        }

        AnimatedContent(
          targetState = selectedTab,
          transitionSpec = {
            val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
            (slideInHorizontally(tween(220)) { it / 8 * dir } + fadeIn(tween(180)))
              .togetherWith(slideOutHorizontally(tween(180)) { -it / 10 * dir } + fadeOut(tween(140)))
          },
          label = "tabSlide",
          modifier = Modifier.weight(1f),
        ) { tab ->
          when (tab) {
            AppTab.IMAGE -> ImageUpscaleScreen(
              state = imageState,
              activeBackend = activeBackend,
              onPickPhoto = {
                imagePicker.launch(
                  PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
              },
              onScaleTargetChange = viewModel::setImageScaleTarget,
              onTilePresetChange = viewModel::setTilePreset,
              onSharpenChange = viewModel::setSharpenStrength,
              onSliderPositionChange = viewModel::setSliderPosition,
              onToggleZoom = viewModel::toggleZoom2x,
              onStartUpscale = viewModel::startImageUpscale,
              onCancelUpscale = viewModel::cancelImageJob,
              onSaveToGallery = viewModel::saveCompletedImageToGallery,
            )

            AppTab.VIDEO -> VideoUpscaleScreen(
              state = videoState,
              capability = capability,
              onPickVideo = {
                videoPicker.launch(
                  PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly),
                )
              },
              onScaleTargetChange = viewModel::setVideoScaleTarget,
              onExportModeChange = viewModel::setVideoExportMode,
              onHardwareHevcToggle = viewModel::setUseHardwareHevc,
              onTogglePreviewSource = viewModel::toggleVideoPreviewSource,
              onStartRender4k = viewModel::startVideo4kRender,
              onCancelVideoJob = viewModel::cancelVideoJob,
              onSaveVideoToGallery = viewModel::saveCompletedVideoToGallery,
              onCopyCommands = { text ->
                copyToClipboard(context, "4KForge FFmpeg", text)
                viewModel.notifyMessage("Copied")
              },
            )

            AppTab.ENGINE -> EngineStatusScreen(
              capability = capability,
              activeBackend = activeBackend,
              cacheStats = cacheStats,
              themePreference = themePreference,
              onSelectTheme = viewModel::setThemePreference,
              onRefreshStats = viewModel::refreshDeviceStats,
              onCleanCache = viewModel::cleanTempCache,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun StudioBottomBar(
  selectedTab: AppTab,
  onSelectTab: (AppTab) -> Unit,
) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .background(MaterialTheme.colorScheme.surface)
      .navigationBarsPadding(),
  ) {
    HorizontalDivider(thickness = 0.75.dp, color = MaterialTheme.colorScheme.outlineVariant)
    BoxWithConstraints(
      modifier = Modifier
        .fillMaxWidth()
        .height(62.dp)
        .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
      val tabs = AppTab.entries
      val slotW = maxWidth / tabs.size
      val activeX by animateDpAsState(
        targetValue = slotW * selectedTab.ordinal,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
        label = "navPillX",
      )

      // Smooth sliding background pill
      Box(
        modifier = Modifier
          .offset(x = activeX)
          .width(slotW)
          .fillMaxHeight()
          .padding(horizontal = 4.dp)
          .clip(RoundedCornerShape(10.dp))
          .background(MaterialTheme.colorScheme.surfaceContainerHigh),
      )

      Row(modifier = Modifier.fillMaxSize()) {
        tabs.forEach { tab ->
          val selected = tab == selectedTab
          Column(
            modifier = Modifier
              .weight(1f)
              .fillMaxHeight()
              .clip(RoundedCornerShape(10.dp))
              .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
              ) { onSelectTab(tab) }
              .testTag("nav_tab_${tab.name.lowercase()}"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
          ) {
            Icon(
              imageVector = tabIcon(tab, selected),
              contentDescription = tab.label,
              tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(20.dp),
            )
            Text(
              text = tab.label,
              style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
              ),
              color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
}

private fun tabIcon(tab: AppTab, selected: Boolean) = when (tab) {
  AppTab.IMAGE -> if (selected) Icons.Rounded.PhotoSizeSelectLarge else Icons.Outlined.PhotoSizeSelectLarge
  AppTab.VIDEO -> if (selected) Icons.Rounded.Videocam else Icons.Outlined.Videocam
  AppTab.ENGINE -> if (selected) Icons.Rounded.Tune else Icons.Outlined.Tune
}

private fun copyToClipboard(context: Context, label: String, text: String) {
  val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
  clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
}
