package com.lingolens.overlay.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.lingolens.overlay.model.BubbleSizeMode
import com.lingolens.overlay.model.CaptureStrategy
import com.lingolens.overlay.model.ClutterFilterMode
import com.lingolens.overlay.model.OverlayConfig
import com.lingolens.overlay.model.OverlayFontFamily
import com.lingolens.overlay.model.OverlayFontWeight
import com.lingolens.overlay.model.OverlayTextColor
import com.lingolens.overlay.model.OverlayThemePreset
import com.lingolens.overlay.model.TextGranularity
import com.lingolens.overlay.model.TextOutlineStyle
import com.lingolens.overlay.model.TrackingProfile
import kotlin.math.abs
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
            text = "Overlay, Bubbles & Tracking",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        // Live preview updates immediately as bubble fit, fonts, outlines, colors & opacity change
        OverlayStylePreviewCard(config = config)

        // 0. Bubble Sizing & Tight Game UI (Anti-Overlap)
        SectionCard(title = "Bubble Sizing & Tight Game UI (No Overlap)") {
            BubbleSizeMode.entries.forEach { mode ->
                val selected = config.bubbleSizeMode == mode
                Card(
                    onClick = { onUpdateConfig { it.copy(bubbleSizeMode = mode) } },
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
                            text = mode.displayName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = mode.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            SliderRow(
                label = "Adjustable Bubble Size",
                valueText = "${(config.bubbleWidthScale * 100).roundToInt()}%",
                value = config.bubbleWidthScale.coerceIn(0.70f, 1.35f),
                range = 0.70f..1.35f,
                onChange = { v -> onUpdateConfig { it.copy(bubbleWidthScale = v) } }
            )

            Text(
                text = "Clutter & Fine-Print Filter (Hides Tiny Game Legal/ICP Footnotes)",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ClutterFilterMode.entries.forEach { filter ->
                    FilterChip(
                        selected = config.clutterFilter == filter,
                        onClick = { onUpdateConfig { it.copy(clutterFilter = filter) } },
                        label = { Text(filter.displayName) }
                    )
                }
            }

            ToggleRow(
                title = "Tighter UI Translations",
                subtitle = "Cleans stray quotes, collapses repeated echoes, and trims verbose words inside compact buttons",
                checked = config.conciseUiMode,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(conciseUiMode = checked) } }
            )
        }

        // 1. Font & Anti-Bleed Typography Customization
        SectionCard(title = "Font & Readability Customization") {
            Text(
                text = "Font Family",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OverlayFontFamily.entries.forEach { family ->
                    FilterChip(
                        selected = config.fontFamily == family,
                        onClick = { onUpdateConfig { it.copy(fontFamily = family) } },
                        label = { Text(family.displayName) }
                    )
                }
            }

            Text(
                text = "Font Weight",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OverlayFontWeight.entries.forEach { weight ->
                    FilterChip(
                        selected = config.fontWeight == weight,
                        onClick = { onUpdateConfig { it.copy(fontWeight = weight) } },
                        label = { Text(weight.shortName) }
                    )
                }
            }

            Text(
                text = "Text Color",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OverlayTextColor.entries.forEach { tc ->
                    FilterChip(
                        selected = config.textColor == tc,
                        onClick = { onUpdateConfig { it.copy(textColor = tc) } },
                        leadingIcon = tc.argb?.let { argb ->
                            {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(Color(argb))
                                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                )
                            }
                        },
                        label = { Text(tc.shortName) }
                    )
                }
            }

            Text(
                text = "Text Outline (Prevents Ghosting & Bleed-Through)",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextOutlineStyle.entries.forEach { style ->
                    FilterChip(
                        selected = config.outlineStyle == style,
                        onClick = { onUpdateConfig { it.copy(outlineStyle = style) } },
                        label = { Text(style.displayName) }
                    )
                }
            }

            SliderRow(
                label = "Translated Text Scale",
                valueText = "${(config.textScale * 100).roundToInt()}%",
                value = config.textScale,
                range = 0.75f..1.45f,
                onChange = { v -> onUpdateConfig { it.copy(textScale = v) } }
            )
        }

        // 2. Cover Presets & Zero-Bleed Opacity
        SectionCard(title = "Cover Backdrop & Zero-Bleed Opacity") {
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

            val opacityPct = (config.backgroundOpacity * 100).roundToInt()
            SliderRow(
                label = "Cover Backdrop Opacity",
                valueText = if (opacityPct >= 99) "100% (Solid • Zero Bleed)" else "$opacityPct%",
                value = config.backgroundOpacity.coerceIn(0.20f, 1.00f),
                range = 0.20f..1.00f,
                onChange = { v -> onUpdateConfig { it.copy(backgroundOpacity = v) } }
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    1.00f to "100% Solid (Zero Bleed)",
                    0.95f to "95% Crisp",
                    0.82f to "82% Frosted",
                    0.65f to "65% Glass"
                ).forEach { (presetOpacity, label) ->
                    FilterChip(
                        selected = abs(config.backgroundOpacity - presetOpacity) < 0.02f,
                        onClick = { onUpdateConfig { it.copy(backgroundOpacity = presetOpacity) } },
                        label = { Text(label) }
                    )
                }
            }

            SliderRow(
                label = "Cover Padding (Hides Foreign Dots & Accents)",
                valueText = "${config.pillPaddingDp.roundToInt()} dp",
                value = config.pillPaddingDp.coerceIn(1.5f, 10f),
                range = 1.5f..10f,
                onChange = { v -> onUpdateConfig { it.copy(pillPaddingDp = v) } }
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
                subtitle = "Adds a crisp hairline border so pills stand out on busy game backgrounds",
                checked = config.showBorderGlow,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(showBorderGlow = checked) } }
            )
        }

        // 3. Fluid Tracking Engine
        SectionCard(title = "Fluid Text Tracking Engine") {
            ToggleRow(
                title = "60Hz Zero-Copy Fluid Scroll Tracking",
                subtitle = "Direct-buffer 1D-projection + sub-pixel optical flow with non-overshooting 120 Hz interpolation",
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

        // 4. Usability & Optional Cloud Override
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
                text = "Optional: Cloud Vision OCR Key (Not required — all 54 languages including Persian, Arabic, Thai & Cyrillic now use free offline ML Kit + Tesseract 5 OCR)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = config.cloudVisionApiKey,
                onValueChange = { key -> onUpdateConfig { it.copy(cloudVisionApiKey = key) } },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Leave blank for 100% free on-device offline OCR") },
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
