package com.lingolens.overlay.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lingolens.overlay.compat.DeviceCompat
import com.lingolens.overlay.model.LanguageCatalog
import com.lingolens.overlay.model.OverlayConfig
import com.lingolens.overlay.model.OverlayFontFamily
import com.lingolens.overlay.model.OverlayThemePreset
import com.lingolens.overlay.model.ServiceRuntimeState
import com.lingolens.overlay.model.TextOutlineStyle
import com.lingolens.overlay.ui.PermissionSnapshot
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun DashboardScreen(
    config: OverlayConfig,
    serviceState: ServiceRuntimeState,
    permissions: PermissionSnapshot,
    deviceProfile: DeviceCompat.DeviceProfile,
    downloadedCount: Int,
    selfTestResult: String?,
    lastCrashLog: String?,
    onRequestOverlayPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onRequestBatteryUnrestricted: () -> Unit,
    onLaunchOverlay: () -> Unit,
    onTogglePause: () -> Unit,
    onStopOverlay: () -> Unit,
    onRunSelfTest: () -> Unit,
    onClearCrashLog: () -> Unit
) {
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Header + Compatibility Pill
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Translate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Column {
                    Text(
                        text = "LingoLens v1.3",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Live Overlay • 54 Offline Languages • Zero-Overlap Game UI & 60Hz Tracking",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Smartphone,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.secondary
                    )
                    Text(
                        text = deviceProfile.summaryLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Optional Diagnostics Banner if any error was recorded
        val diagText = serviceState.lastError ?: lastCrashLog
        if (!diagText.isNullOrBlank()) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BugReport,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Last Diagnostic Notice",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFFECACA)
                            )
                        }
                        Row {
                            TextButton(onClick = { clipboard.setText(AnnotatedString(diagText)) }) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Copy")
                            }
                            TextButton(onClick = onClearCrashLog) {
                                Text("Clear")
                            }
                        }
                    }
                    Text(
                        text = diagText.take(420),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = Color(0xFFFEE2E2)
                    )
                }
            }
        }

        // 2. Hero Launch / Live Telemetry Card
        Card(
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(
                width = 1.dp,
                color = if (serviceState.isRunning) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
            )
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        serviceState.isRunning && !serviceState.isPaused -> Color(0xFF34D399)
                                        serviceState.isRunning && serviceState.isPaused -> Color(0xFFFBBF24)
                                        else -> Color(0xFF64748B)
                                    }
                                )
                        )
                        Text(
                            text = when {
                                serviceState.isRunning && !serviceState.isPaused -> "OVERLAY ACTIVE"
                                serviceState.isRunning && serviceState.isPaused -> "OVERLAY PAUSED"
                                else -> "READY"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (serviceState.isRunning) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Text(
                        text = "${LanguageCatalog.shortLabelFor(config.sourceLanguageCode)} → EN",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }

                Text(
                    text = serviceState.statusMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                if (serviceState.isRunning) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TelemetryChip(
                            label = "Tracked",
                            value = "${serviceState.activeTracksCount}",
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryChip(
                            label = "OCR",
                            value = if (serviceState.lastOcrLatencyMs > 0) "${serviceState.lastOcrLatencyMs}ms" else "—",
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryChip(
                            label = "Capture",
                            value = if (serviceState.isSingleAppProjection) "Single App" else "Full Screen",
                            modifier = Modifier.weight(1.2f)
                        )
                    }
                }

                if (!serviceState.isRunning) {
                    Button(
                        onClick = {
                            if (!permissions.canDrawOverlays) {
                                onRequestOverlayPermission()
                            } else {
                                onLaunchOverlay()
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (permissions.canDrawOverlays) "Start Live Overlay & Floating Widget"
                            else "Grant Overlay Permission First",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onTogglePause,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                if (serviceState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentDescription = null
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (serviceState.isPaused) "Resume" else "Pause", fontWeight = FontWeight.SemiBold)
                        }
                        Button(
                            onClick = onStopOverlay,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = Color(0xFFFEE2E2)
                            )
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Stop Overlay", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // Quick 1-tap Offline Translation Self-Test
                OutlinedButton(
                    onClick = onRunSelfTest,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Science, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Test Offline Translation Engine")
                }

                if (!selfTestResult.isNullOrBlank()) {
                    Text(
                        text = selfTestResult,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }

                if (deviceProfile.supportsSingleAppCapture) {
                    Text(
                        text = "Tip for Galaxy S25 Ultra / One UI 9: Pick \"A single app\" (your browser or game) for zero-flicker live overlays, or \"Entire screen\" to translate across multiple apps.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 3. Setup & Permissions Checklist
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Permissions & Samsung One UI Setup",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                PermissionRow(
                    title = "Draw Over Other Apps",
                    subtitle = "Lets translated words and the floating widget sit above games & browsers",
                    granted = permissions.canDrawOverlays,
                    icon = Icons.Rounded.Layers,
                    actionLabel = "Allow",
                    onClick = onRequestOverlayPermission
                )

                PermissionRow(
                    title = "Active Overlay Notification",
                    subtitle = "Keeps live translation running smoothly on Android 13–17",
                    granted = permissions.hasNotifications,
                    icon = Icons.Rounded.NotificationsActive,
                    actionLabel = "Enable",
                    onClick = onRequestNotificationPermission
                )

                PermissionRow(
                    title = "Unrestricted Background Battery",
                    subtitle = "Prevents One UI Sleeping Apps from closing the overlay during long games",
                    granted = permissions.batteryUnrestricted,
                    icon = Icons.Rounded.BatteryChargingFull,
                    actionLabel = "Optimize",
                    onClick = onRequestBatteryUnrestricted
                )

                Text(
                    text = "Offline translation models installed: $downloadedCount • All 54 languages include offline OCR (ML Kit v2 + Tesseract 5 with Persian, Arabic, Thai & Russian pre-bundled).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 4. Live Adaptive Overlay Style Preview Card
        OverlayStylePreviewCard(config = config)

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun TelemetryChip(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    actionLabel: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
            contentDescription = null,
            tint = if (granted) Color(0xFF34D399) else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (!granted) {
            OutlinedButton(
                onClick = onClick,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(actionLabel)
            }
        } else {
            Text(
                text = "Ready",
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFF34D399),
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun OverlayStylePreviewCard(config: OverlayConfig) {
    val opacityPct = (config.backgroundOpacity * 100).roundToInt()
    val bubblePct = (config.bubbleWidthScale * 100).roundToInt()
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Live Preview (${config.bubbleSizeMode.shortName} $bubblePct% • ${config.themePreset.shortName} • $opacityPct%)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Underlying foreign glyphs sit directly behind each pill so you can verify tight fit and zero bleed-through live.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PreviewSceneBox(
                    sceneLabel = "Game Buttons (Dark)",
                    bgBrush = Brush.linearGradient(listOf(Color(0xFF172033), Color(0xFF28193B))),
                    sampledSurfaceColor = Color(0xFF1F1D37),
                    originalSample = "23服三国 • 换区",
                    translatedSample = "S23 Realm • Switch",
                    sceneIsLight = false,
                    config = config,
                    modifier = Modifier.weight(1f)
                )
                PreviewSceneBox(
                    sceneLabel = "Article (Light • Farsi)",
                    bgBrush = Brush.linearGradient(listOf(Color(0xFFF1F5F9), Color(0xFFE2E8F0))),
                    sampledSurfaceColor = Color(0xFFEAEFF5),
                    originalSample = "سلام، به دنیای جدید خوش آمدید",
                    translatedSample = "Welcome to the New World",
                    sceneIsLight = true,
                    config = config,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun PreviewSceneBox(
    sceneLabel: String,
    bgBrush: Brush,
    sampledSurfaceColor: Color,
    originalSample: String,
    translatedSample: String,
    sceneIsLight: Boolean,
    config: OverlayConfig,
    modifier: Modifier = Modifier
) {
    val userOpacity = config.backgroundOpacity.coerceIn(0.20f, 1.00f)
    val effectiveOpacity = when (config.themePreset) {
        OverlayThemePreset.NATIVE_SEAMLESS_COVER -> max(0.96f, userOpacity)
        OverlayThemePreset.MINIMAL_SUBTITLE -> (userOpacity * 0.70f).coerceIn(0.15f, 0.92f)
        else -> userOpacity
    }

    val isLightCover = when (config.themePreset) {
        OverlayThemePreset.NATIVE_SEAMLESS_COVER -> sceneIsLight
        OverlayThemePreset.ADAPTIVE_FROSTED -> sceneIsLight
        OverlayThemePreset.FROSTED_LIGHT_GREY -> true
        else -> false
    }

    val baseBgColor = when (config.themePreset) {
        OverlayThemePreset.NATIVE_SEAMLESS_COVER -> sampledSurfaceColor
        OverlayThemePreset.SOLID_DARK_SLATE -> Color(0xFF161920)
        OverlayThemePreset.GAMING_HIGH_CONTRAST -> Color(0xFF0E1118)
        OverlayThemePreset.MINIMAL_SUBTITLE -> Color(0xFF14171E)
        OverlayThemePreset.FROSTED_LIGHT_GREY -> Color(0xFFE8ECF2)
        OverlayThemePreset.FROSTED_DARK_GREY -> Color(0xFF1C2028)
        OverlayThemePreset.ADAPTIVE_FROSTED -> if (sceneIsLight) Color(0xFFE8ECF2) else Color(0xFF1C2028)
    }

    val pillBg = baseBgColor.copy(alpha = effectiveOpacity)
    val autoText = if (isLightCover) Color(0xFF0C0F16) else Color(0xFFFCFDFF)
    val pillText = config.textColor.argb?.let { Color(it) } ?: autoText
    val pillBorder = when {
        config.themePreset == OverlayThemePreset.NATIVE_SEAMLESS_COVER ->
            if (isLightCover) Color(0xFF64748B).copy(alpha = 0.25f) else Color(0xFF94A3B8).copy(alpha = 0.25f)
        isLightCover -> Color(0xFF475569).copy(alpha = 0.42f)
        else -> Color(0xFFCBD5E1).copy(alpha = 0.40f)
    }

    val composeFontFamily = when (config.fontFamily) {
        OverlayFontFamily.SANS_CLEAN -> FontFamily.SansSerif
        OverlayFontFamily.CONDENSED -> FontFamily.SansSerif
        OverlayFontFamily.SERIF -> FontFamily.Serif
        OverlayFontFamily.MONOSPACE -> FontFamily.Monospace
        OverlayFontFamily.ROUNDED -> FontFamily.Cursive
    }
    val composeFontWeight = FontWeight(config.fontWeight.weightValue)
    val scaleFactor = config.textScale * config.bubbleWidthScale.coerceIn(0.82f, 1.18f)
    val fontSizeSp = (11.5f * scaleFactor).coerceIn(9f, 16.5f).sp

    val effectiveOutline = if (config.themePreset == OverlayThemePreset.MINIMAL_SUBTITLE &&
        config.outlineStyle == TextOutlineStyle.NONE
    ) {
        TextOutlineStyle.CRISP
    } else {
        config.outlineStyle
    }
    val density = LocalDensity.current
    val strokePx = with(density) { effectiveOutline.strokeDp.dp.toPx() }
    val textLum = 0.299f * pillText.red + 0.587f * pillText.green + 0.114f * pillText.blue
    val outlineColor = if (textLum >= 0.42f) Color(0xFF06080D) else Color(0xFFF8FAFC)

    val padBase = config.pillPaddingDp.coerceIn(1.5f, 10f) * config.bubbleSizeMode.padScale
    val padH = padBase.coerceAtLeast(2.5f).dp
    val padV = (padBase * 0.62f).coerceAtLeast(2f).dp

    Box(
        modifier = modifier
            .height(118.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bgBrush)
            .padding(10.dp)
    ) {
        Text(
            text = sceneLabel,
            style = MaterialTheme.typography.labelSmall,
            color = if (sceneIsLight) Color(0xFF475569) else Color(0xFF94A3B8),
            modifier = Modifier.align(Alignment.TopStart)
        )

        // Underlying foreign text directly behind the translated pill so users can test bleed-through!
        Text(
            text = originalSample,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = if (sceneIsLight) Color(0xFF0F172A) else Color(0xFFE2E8F0),
            textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.Center)
        )

        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .clip(RoundedCornerShape(config.cornerRadiusDp.dp))
                .background(pillBg)
                .then(
                    if (config.showBorderGlow) Modifier.border(
                        1.dp,
                        pillBorder,
                        RoundedCornerShape(config.cornerRadiusDp.dp)
                    ) else Modifier
                )
                .padding(horizontal = padH, vertical = padV),
            contentAlignment = Alignment.Center
        ) {
            if (strokePx > 0f) {
                Text(
                    text = translatedSample,
                    style = TextStyle(
                        color = outlineColor,
                        fontSize = fontSizeSp,
                        fontFamily = composeFontFamily,
                        fontWeight = composeFontWeight,
                        textAlign = TextAlign.Center,
                        drawStyle = Stroke(width = strokePx, join = StrokeJoin.Round)
                    )
                )
            }
            Text(
                text = translatedSample,
                style = TextStyle(
                    color = pillText,
                    fontSize = fontSizeSp,
                    fontFamily = composeFontFamily,
                    fontWeight = composeFontWeight,
                    textAlign = TextAlign.Center
                )
            )
        }
    }
}
