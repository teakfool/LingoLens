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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lingolens.overlay.model.LanguageCatalog
import com.lingolens.overlay.model.LanguageRegion
import com.lingolens.overlay.model.OcrScript
import com.lingolens.overlay.model.OverlayConfig
import com.lingolens.overlay.model.SupportedLanguage

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LanguagesScreen(
    config: OverlayConfig,
    downloadedModels: Set<String>,
    downloadingModels: Set<String>,
    packMessage: String?,
    onSelectSourceLanguage: (String) -> Unit,
    onSelectAutoAsiaScript: (OcrScript) -> Unit,
    onDownloadModel: (String) -> Unit,
    onDeleteModel: (String) -> Unit,
    onDownloadCoreAsianPack: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var selectedRegion by remember { mutableStateOf<LanguageRegion?>(null) }

    val filteredLanguages = remember(query, selectedRegion) {
        LanguageCatalog.allLanguages.filter { lang ->
            val matchesRegion = selectedRegion == null || lang.region == selectedRegion
            val matchesQuery = query.isBlank() ||
                lang.name.contains(query, ignoreCase = true) ||
                lang.nativeName.contains(query, ignoreCase = true) ||
                lang.code.equals(query.trim(), ignoreCase = true)
            matchesRegion && matchesQuery
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Languages → English",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "All 54 languages include on-device offline OCR (ML Kit v2 + Tesseract 5) and offline neural translation to English.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Core Asian 1-Tap Offline Pack Card
        item {
            val installedCoreCount = LanguageCatalog.CORE_ASIAN_PACK_CODES.count { it in downloadedModels }
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Major Asian Offline Pack",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "$installedCoreCount / 6 ready",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = "Japanese, Chinese, Korean, Hindi, Vietnamese & Indonesian — instant offline translation over games & articles.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onDownloadCoreAsianPack,
                        enabled = downloadingModels.isEmpty(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (installedCoreCount == 6) "Verify Asian Pack Ready"
                            else "Download Core Asian Pack",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (!packMessage.isNullOrBlank()) {
                        Text(
                            text = packMessage,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // Auto-Detect Card
        item {
            val isAuto = config.sourceLanguageCode == LanguageCatalog.AUTO_DETECT_CODE
            Card(
                onClick = { onSelectSourceLanguage(LanguageCatalog.AUTO_DETECT_CODE) },
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(
                    width = if (isAuto) 1.5.dp else 1.dp,
                    color = if (isAuto) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                )
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-Detect Language", fontWeight = FontWeight.Bold)
                            Text(
                                "Auto-identifies Asian, Persian/Arabic, Thai, Cyrillic & Latin scripts",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isAuto) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }

                    if (isAuto) {
                        Text(
                            text = "Primary Asian OCR Script (also recognizes Latin/European & downloaded Tesseract scripts):",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                OcrScript.JAPANESE,
                                OcrScript.CHINESE,
                                OcrScript.KOREAN,
                                OcrScript.DEVANAGARI,
                                OcrScript.LATIN
                            ).forEach { script ->
                                FilterChip(
                                    selected = config.autoDetectPrimaryAsiaScript == script,
                                    onClick = { onSelectAutoAsiaScript(script) },
                                    label = { Text(script.displayName) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Search & Region filter chips (Asia-First!)
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search Persian (Farsi), Japanese, Korean, Arabic, Thai…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp)
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = selectedRegion == null,
                    onClick = { selectedRegion = null },
                    label = { Text("All (${LanguageCatalog.allLanguages.size})") }
                )
                LanguageRegion.entries.forEach { region ->
                    FilterChip(
                        selected = selectedRegion == region,
                        onClick = { selectedRegion = if (selectedRegion == region) null else region },
                        label = {
                            Text(
                                when (region) {
                                    LanguageRegion.ASIA_PRIORITY -> "Major Asia"
                                    LanguageRegion.ASIA_EXTENDED -> "More Asia & ME"
                                    LanguageRegion.EUROPE_AMERICAS -> "Europe & Americas"
                                    LanguageRegion.GLOBAL_OTHER -> "Global"
                                }
                            )
                        }
                    )
                }
            }
        }

        // Grouped Language Rows
        val grouped = filteredLanguages.groupBy { it.region }
        for (region in LanguageRegion.entries) {
            val langs = grouped[region].orEmpty()
            if (langs.isEmpty()) continue

            item(key = "header_${region.name}") {
                Text(
                    text = region.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            items(langs, key = { it.code }) { lang ->
                LanguageRowCard(
                    lang = lang,
                    isSelected = config.sourceLanguageCode == lang.code,
                    isDownloaded = lang.mlKitTranslateCode in downloadedModels,
                    isDownloading = lang.mlKitTranslateCode in downloadingModels,
                    onSelect = { onSelectSourceLanguage(lang.code) },
                    onDownload = { onDownloadModel(lang.mlKitTranslateCode) },
                    onDelete = { onDeleteModel(lang.mlKitTranslateCode) }
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun LanguageRowCard(
    lang: SupportedLanguage,
    isSelected: Boolean,
    isDownloaded: Boolean,
    isDownloading: Boolean,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        onClick = onSelect,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
            ) {
                Text(
                    text = lang.flagBadge,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                    fontWeight = FontWeight.Bold,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = lang.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = buildString {
                        append(lang.nativeName)
                        append(" • ")
                        val tessCode = lang.tesseractCode
                        when {
                            tessCode == null -> append("Offline OCR (ML Kit)")
                            tessCode in LanguageCatalog.BUNDLED_TESSDATA_CODES -> append("Offline OCR (Tesseract 5 • Bundled)")
                            else -> append("Offline OCR (Tesseract 5)")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            when {
                isDownloading -> {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                }
                isDownloaded -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Installed offline",
                            tint = Color(0xFF34D399),
                            modifier = Modifier.size(20.dp)
                        )
                        IconButton(onClick = onDelete) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Remove model",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                else -> {
                    IconButton(onClick = onDownload) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = "Download offline model",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}
