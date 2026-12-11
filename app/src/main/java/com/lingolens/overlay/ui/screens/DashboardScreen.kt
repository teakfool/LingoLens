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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lingolens.overlay.compat.DeviceCompat
import com.lingolens.overlay.model.LanguageCatalog
import com.lingolens.overlay.model.OverlayConfig
import com.lingolens.overlay.model.OverlayThemePreset
import com.lingolens.overlay.model.ServiceRuntimeState
import com.lingolens.overlay.ui.PermissionSnapshot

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
                        text = "LingoLens v1.1",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Live Screen Overlay Translator • Bundled 5-Script OCR",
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
                    text = "Offline translation models installed: $downloadedCount • All 5 OCR script engines (Japanese, Chinese, Korean, Devanagari, Latin) are bundled offline.",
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
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Live Appearance Preview (${config.themePreset.shortName})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PreviewSceneBox(
                    sceneLabel = "Game Scene (Dark)",
                    bgBrush = Brush.linearGradient(listOf(Color(0xFF172033), Color(0xFF28193B))),
                    originalSample = "必殺技を発動しますか？",
                    translatedSample = "Activate Ultimate Skill?",
                    sceneIsLight = false,
                    config = config,
                    modifier = Modifier.weight(1f)
                )
                PreviewSceneBox(
                    sceneLabel = "Browser Article (Light)",
                    bgBrush = Brush.linearGradient(listOf(Color(0xFFF1F5F9), Color(0xFFE2E8F0))),
                    originalSample = "오늘의 주요 뉴스 요약",
                    translatedSample = "Today's Top News Summary",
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
    originalSample: String,
    translatedSample: String,
    sceneIsLight: Boolean,
    config: OverlayConfig,
    modifier: Modifier = Modifier
) {
    val useLightPill = when (config.themePreset) {
        OverlayThemePreset.ADAPTIVE_FROSTED -> sceneIsLight
        OverlayThemePreset.FROSTED_LIGHT_GREY -> true
        else -> false
    }
    val pillBg = if (useLightPill) {
        Color(0xFFDDE2EA).copy(alpha = config.backgroundOpacity)
    } else {
        Color(0xFF1E222A).copy(alpha = config.backgroundOpacity)
    }
    val pillText = if (useLightPill) Color(0xFF0F1218) else Color(0xFFF8FAFC)
    val pillBorder = if (useLightPill) Color(0xFF475569).copy(alpha = 0.4f) else Color(0xFFCBD5E1).copy(alpha = 0.35f)

    Box(
        modifier = modifier
            .height(112.dp)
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
        Text(
            text = originalSample,
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFF64748B),
            modifier = Modifier.align(Alignment.BottomStart)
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
                .padding(horizontal = 9.dp, vertical = 5.dp)
        ) {
            Text(
                text = translatedSample,
                color = pillText,
                fontSize = (12f * config.textScale).coerceIn(10f, 16f).sp,
                fontWeight = if (config.themePreset == OverlayThemePreset.GAMING_HIGH_CONTRAST) {
                    FontWeight.Bold
                } else {
                    FontWeight.Medium
                }
            )
        }
    }
}
