package com.lingolens.overlay.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.lingolens.overlay.model.CaptureStrategy
import com.lingolens.overlay.model.OverlayConfig
import com.lingolens.overlay.model.OverlayThemePreset
import com.lingolens.overlay.model.TextGranularity
import com.lingolens.overlay.model.TrackingProfile
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomizeScreen(
    config: OverlayConfig,
    onUpdateConfig: ((OverlayConfig) -> OverlayConfig) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Overlay & Tracking",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        // Live preview updates immediately as sliders & themes change
        OverlayStylePreviewCard(config = config)

        // 1. Theme Presets (Translucent Grey + Adaptive Contrast)
        SectionCard(title = "Viewing Experience & Contrast") {
            OverlayThemePreset.entries.forEach { preset ->
                val selected = config.themePreset == preset
                Card(
                    onClick = { onUpdateConfig { it.copy(themePreset = preset) } },
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    ),
                    border = BorderStroke(
                        width = if (selected) 1.5.dp else 1.dp,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                    )
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = preset.displayName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = preset.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            SliderRow(
                label = "Translucent Backdrop Opacity",
                valueText = "${(config.backgroundOpacity * 100).roundToInt()}%",
                value = config.backgroundOpacity,
                range = 0.30f..0.96f,
                onChange = { v -> onUpdateConfig { it.copy(backgroundOpacity = v) } }
            )

            SliderRow(
                label = "Translated Text Scale",
                valueText = "${(config.textScale * 100).roundToInt()}%",
                value = config.textScale,
                range = 0.75f..1.40f,
                onChange = { v -> onUpdateConfig { it.copy(textScale = v) } }
            )

            SliderRow(
                label = "Pill Corner Roundness",
                valueText = "${config.cornerRadiusDp.roundToInt()} dp",
                value = config.cornerRadiusDp,
                range = 2f..16f,
                onChange = { v -> onUpdateConfig { it.copy(cornerRadiusDp = v) } }
            )

            ToggleRow(
                title = "Subtle Rim Border",
                subtitle = "Adds a crisp hairline border so grey pills stand out on busy game backgrounds",
                checked = config.showBorderGlow,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(showBorderGlow = checked) } }
            )
        }

        // 2. Fluid Tracking Engine
        SectionCard(title = "Fluid Text Tracking Engine") {
            ToggleRow(
                title = "Fluid Optical-Flow Tracking",
                subtitle = "Tracks scrolling web articles & moving game text at 60–120 FPS between OCR passes",
                checked = config.fluidMotionTrackingEnabled,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(fluidMotionTrackingEnabled = checked) } }
            )

            Text(
                text = "Tracking Responsiveness",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TrackingProfile.entries.forEach { profile ->
                    FilterChip(
                        selected = config.trackingProfile == profile,
                        onClick = { onUpdateConfig { it.copy(trackingProfile = profile) } },
                        label = { Text(profile.displayName) }
                    )
                }
            }

            Text(
                text = "Text Grouping Granularity",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextGranularity.entries.forEach { g ->
                    FilterChip(
                        selected = config.granularity == g,
                        onClick = { onUpdateConfig { it.copy(granularity = g) } },
                        label = { Text(g.displayName) }
                    )
                }
            }

            Text(
                text = "Anti-Feedback Capture Mode",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CaptureStrategy.entries.forEach { strat ->
                    FilterChip(
                        selected = config.captureStrategy == strat,
                        onClick = { onUpdateConfig { it.copy(captureStrategy = strat) } },
                        label = { Text(strat.shortName) }
                    )
                }
            }
        }

        // 3. Usability & Extended Script OCR
        SectionCard(title = "Widget & Smart Filters") {
            ToggleRow(
                title = "Auto-Dim Floating Bubble",
                subtitle = "Fades the floating orb to 42% opacity after 3s idle so it never blocks your view",
                checked = config.autoHideWidgetOpacity,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(autoHideWidgetOpacity = checked) } }
            )
            ToggleRow(
                title = "Skip Already-English Text",
                subtitle = "Avoids covering English buttons, stats, and menus when auto-detecting",
                checked = config.skipEnglishText,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(skipEnglishText = checked) } }
            )
            ToggleRow(
                title = "Use Focus Region Crop",
                subtitle = "Only translate inside your custom dialogue box (adjustable live from the floating widget)",
                checked = config.useFocusRegion,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(useFocusRegion = checked) } }
            )

            Spacer(Modifier.height(4.dp))
            Text(
                text = "Optional: Cloud Vision OCR Key (for Thai, Arabic, Cyrillic, Bengali, Tamil, Greek)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = config.cloudVisionApiKey,
                onValueChange = { key -> onUpdateConfig { it.copy(cloudVisionApiKey = key) } },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Leave blank for 100% free on-device OCR") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                shape = RoundedCornerShape(12.dp)
            )
        }

        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            content()
        }
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                valueText,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
