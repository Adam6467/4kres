package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.CacheStats
import com.example.model.DeviceCapability
import com.example.model.EngineBackend
import com.example.model.ThemePreference
import com.example.ui.components.StudioSegmentedControl
import com.example.ui.components.TallyDot
import com.example.ui.components.formatBytes

@Composable
fun EngineStatusScreen(
  capability: DeviceCapability,
  activeBackend: EngineBackend,
  cacheStats: CacheStats,
  themePreference: ThemePreference,
  onSelectTheme: (ThemePreference) -> Unit,
  onRefreshStats: () -> Unit,
  onCleanCache: () -> Unit,
  modifier: Modifier = Modifier,
) {
  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(18.dp),
  ) {
    // Theme
    item {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .widthIn(max = 640.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        SectionHeader("APPEARANCE")
        StudioSegmentedControl(
          items = ThemePreference.entries,
          selected = themePreference,
          label = { it.label },
          onSelect = onSelectTheme,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("theme_segmented"),
        )
      }
    }

    // Hardware Spec Group
    item {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .widthIn(max = 640.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          SectionHeader("HARDWARE")
          IconButton(
            onClick = onRefreshStats,
            modifier = Modifier.testTag("refresh_device_stats_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Refresh,
              contentDescription = "Refresh specs",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(18.dp),
            )
          }
        }
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
            SpecRow("Memory", "${capability.availableRamMb} / ${capability.totalRamMb} MB")
            Hairline()
            SpecRow("Vulkan", capability.vulkanVersionLabel)
            Hairline()
            SpecRow("Video Encoder", "${capability.maxEncoderRes.formatted} · ${capability.maxEncoderCodec}")
            Hairline()
            SpecRow("CPU Threads", "${capability.cpuCores} cores")
            Hairline()
            SpecRow("ABI", capability.supportedAbis.firstOrNull() ?: "--")
            Hairline()
            SpecRow("Image Pipeline", activeBackend.title)
          }
        }
      }
    }

    // Storage & Cache Group
    item {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .widthIn(max = 640.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        SectionHeader("TEMP CACHE")
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column {
              Text(
                text = formatBytes(cacheStats.totalBytes),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "${cacheStats.fileCount} cached files",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            OutlinedButton(
              onClick = onCleanCache,
              enabled = cacheStats.fileCount > 0 || cacheStats.totalBytes > 0L,
              shape = RoundedCornerShape(8.dp),
              border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outline),
              modifier = Modifier.testTag("clean_cache_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.CleaningServices,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
              )
              Spacer(Modifier.width(6.dp))
              Text("Clear", style = MaterialTheme.typography.labelMedium)
            }
          }
        }
      }
    }

    // Optional Native Components Group
    item {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .widthIn(max = 640.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        SectionHeader("OPTIONAL NATIVE MODULES")
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
            ModuleRow("NCNN / Vulkan JNI", capability.ncnnCompiled, "cpp/third_party/ncnn/")
            Hairline()
            ModuleRow("Real-ESRGAN FP16", capability.modelWeightsPresent, "assets/models/")
            Hairline()
            ModuleRow("MediaCodec GPU 4K", true, "Built-in")
            Hairline()
            ModuleRow("FFmpegKit CLI", capability.ffmpegLinked, "app/libs/ (optional)")
          }
        }
      }
    }

    item {
      Text(
        text = "No INTERNET permission · All processing stays on device",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(Modifier.height(12.dp))
    }
  }
}

@Composable
private fun SectionHeader(title: String) {
  Text(
    text = title,
    style = MaterialTheme.typography.labelSmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(start = 2.dp),
  )
}

@Composable
private fun SpecRow(label: String, value: String) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = 12.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
      text = value,
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurface,
    )
  }
}

@Composable
private fun ModuleRow(name: String, active: Boolean, path: String) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = 11.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      TallyDot(
        color = if (active) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
        pulsing = false,
      )
      Text(
        text = name,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
    }
    Text(
      text = if (active) "Active" else path,
      style = MaterialTheme.typography.labelSmall,
      color = if (active) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun Hairline() {
  HorizontalDivider(thickness = 0.75.dp, color = MaterialTheme.colorScheme.outlineVariant)
}
