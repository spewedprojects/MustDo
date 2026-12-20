/*
 * MustDO
 * Copyright (C) 2026 spewedprojects <rkharat98@live.com>
 *
 * This file is part of MustDo Application.
 *
 * MustDo is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, version 3 of the License.
 */

package com.gratus.mytodo.ui.components.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gratus.mytodo.ai.download.ModelDownloadState
import com.gratus.mytodo.ai.model.ModelConfig
import com.gratus.mytodo.ui.theme.AppFontSizes
import com.gratus.mytodo.ui.theme.SoftTodoTheme
import com.gratus.mytodo.ui.theme.dialogContainerColor
import com.gratus.mytodo.R

/**
 * Experimental settings section housing Offline AI Voice Commands toggle,
 * model download/deletion manager, and runtime inference configurables.
 */
@Composable
fun ExperimentalSettingsCard(
    colorSchemeType: String,
    isEnabled: Boolean,
    downloadState: ModelDownloadState,
    micMode: String,
    inferenceThreads: Int,
    hinglishBoostEnabled: Boolean,
    autoCategoryEnabled: Boolean,
    defaultPriority: Int,
    customPromptInstructions: String = "",
    onEnabledChange: (Boolean) -> Unit,
    onDownloadClick: () -> Unit,
    onCancelDownloadClick: () -> Unit,
    onDeleteModelsClick: () -> Unit,
    onMicModeChange: (String) -> Unit,
    onThreadsChange: (Int) -> Unit,
    onHinglishBoostChange: (Boolean) -> Unit,
    onAutoCategoryChange: (Boolean) -> Unit,
    onDefaultPriorityChange: (Int) -> Unit,
    onCustomPromptInstructionsChange: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val isDark = isSystemInDarkTheme()

    val cardBorder = when (colorSchemeType) {
        "simple" -> BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
        "system" -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.15f))
        else -> null
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = cardBorder
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Science,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Experimental",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.1f))

            // Master enable/disable toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.aimic_24dp),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .size(22.dp)
                            .align(Alignment.Top)
                    )
                    Column {
                        Text(
                            text = "Offline AI Voice Commands",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Speak 1 to 6+ tasks in English or Hinglish. Inference runs 100% offline using local models (~550 MB total download).",
                            fontSize = AppFontSizes.small,
                            lineHeight = 18.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = isEnabled,
                    onCheckedChange = onEnabledChange
                )
            }

            // Show model manager whenever enabled OR models/partial files are occupying storage
            val showModelManager = isEnabled || downloadState.downloading || downloadState.diskUsageBytes > 0L
            AnimatedVisibility(
                visible = showModelManager,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.08f))

                    ModelManagerBox(
                        colorSchemeType = colorSchemeType,
                        isDark = isDark,
                        downloadState = downloadState,
                        onDownloadClick = onDownloadClick,
                        onCancelDownloadClick = onCancelDownloadClick,
                        onRequestDeleteClick = { showDeleteConfirm = true }
                    )
                }
            }

            // Configurables (only when feature is enabled)
            AnimatedVisibility(
                visible = isEnabled,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.08f))

                    OptionSelectorSection(
                        title = "Mic Interaction",
                        options = listOf("tap" to "Tap to Toggle", "hold" to "Hold to Talk"),
                        selectedValue = micMode,
                        onSelect = onMicModeChange
                    )

                    OptionSelectorSection(
                        title = "Inference Threads",
                        subtitle = "Higher threads run faster but use more battery.",
                        options = listOf(0 to "Auto", 2 to "2", 4 to "4", 6 to "6"),
                        selectedValue = inferenceThreads,
                        onSelect = onThreadsChange
                    )

                    OptionSelectorSection(
                        title = "Default Voice Priority",
                        options = listOf(0 to "Last", 1 to "P1", 2 to "P2", 3 to "P3", 4 to "P4"),
                        selectedValue = defaultPriority,
                        onSelect = onDefaultPriorityChange
                    )

                    CompactToggleRow(
                        title = "Hinglish Vocabulary Hint",
                        subtitle = "Primes Whisper for Latin-script Hinglish words (kal, parso, shaam, subah).",
                        checked = hinglishBoostEnabled,
                        onCheckedChange = onHinglishBoostChange
                    )

                    CompactToggleRow(
                        title = "Auto-Assign Categories",
                        subtitle = "Let the offline LLM map spoken tasks to your existing categories.",
                        checked = autoCategoryEnabled,
                        onCheckedChange = onAutoCategoryChange
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Custom Prompt Instructions (Optional)",
                                fontSize = AppFontSizes.medium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (customPromptInstructions.isNotEmpty()) {
                                TextButton(onClick = { onCustomPromptInstructionsChange("") }) {
                                    Text("Clear", fontSize = AppFontSizes.micro)
                                }
                            }
                        }
                        Text(
                            text = "Appended to the built-in system prompt for task style or rules (max 500 chars).",
                            fontSize = AppFontSizes.micro,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                        )
                        OutlinedTextField(
                            value = customPromptInstructions,
                            onValueChange = { onCustomPromptInstructionsChange(it.take(500)) },
                            placeholder = {
                                Text(
                                    text = "e.g. Keep titles under 5 words. Mark medicine reminders as alarms.",
                                    fontSize = AppFontSizes.extraSmall
                                )
                            },
                            textStyle = MaterialTheme.typography.bodySmall,
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        )
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = MaterialTheme.colorScheme.dialogContainerColor,
            shape = RoundedCornerShape(20.dp),
            title = {
                Text(
                    text = "Delete Offline AI Models?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "This removes the downloaded Whisper and Qwen2.5 models (${ModelConfig.formatMb(downloadState.diskUsageBytes)}) from device storage. Your tasks are unaffected.",
                    fontSize = AppFontSizes.small,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteModelsClick()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Delete", fontSize = AppFontSizes.small, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel", fontSize = AppFontSizes.small)
                }
            }
        )
    }
}

@Composable
private fun ModelManagerBox(
    colorSchemeType: String,
    isDark: Boolean,
    downloadState: ModelDownloadState,
    onDownloadClick: () -> Unit,
    onCancelDownloadClick: () -> Unit,
    onRequestDeleteClick: () -> Unit
) {
    val badgeColors = when {
        colorSchemeType == "simple" -> {
            MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurface
        }
        downloadState.ready -> {
            if (isDark) Color(0xFF1B3A23) to Color(0xFF81C784) else Color(0xFFE8F5E9) to Color(0xFF2E7D32)
        }
        downloadState.error != null -> {
            if (isDark) Color(0xFF3E1C1E) to Color(0xFFEF9A9A) else Color(0xFFFFEBEE) to Color(0xFFC62828)
        }
        downloadState.downloading -> {
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        }
        else -> {
            MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
        }
    }

    val badgeLabel = when {
        downloadState.ready -> "Ready"
        downloadState.downloading -> "${downloadState.progressPercent}%"
        downloadState.error != null -> "Error"
        downloadState.hasPartialDownload -> "Paused"
        else -> "Not Installed"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f),
                shape = RoundedCornerShape(14.dp)
            )
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Offline AI Models",
                    fontSize = AppFontSizes.medium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Whisper Base (~59.7 MB) + Qwen2.5 0.5B (~491.4 MB)",
                    fontSize = AppFontSizes.micro,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(badgeColors.first)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = badgeLabel,
                    color = badgeColors.second,
                    fontSize = AppFontSizes.micro,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (downloadState.downloading || downloadState.hasPartialDownload) {
            val fraction = (downloadState.progressPercent / 100f).coerceIn(0f, 1f)
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = downloadState.statusMessage,
                    fontSize = AppFontSizes.micro,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${ModelConfig.formatMb(downloadState.downloadedBytes)} / ${ModelConfig.formatMb(downloadState.totalBytes)}",
                    fontSize = AppFontSizes.micro,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        } else {
            Text(
                text = downloadState.statusMessage,
                fontSize = AppFontSizes.micro,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (!downloadState.error.isNullOrBlank()) {
            Text(
                text = downloadState.error,
                fontSize = AppFontSizes.micro,
                color = MaterialTheme.colorScheme.error,
                lineHeight = 16.sp
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when {
                downloadState.downloading -> {
                    OutlinedButton(
                        onClick = onCancelDownloadClick,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Cancel Download", fontSize = AppFontSizes.small, fontWeight = FontWeight.SemiBold)
                    }
                }

                !downloadState.ready -> {
                    Button(
                        onClick = onDownloadClick,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        val label = when {
                            downloadState.error != null -> "Retry Download"
                            downloadState.hasPartialDownload -> "Resume Download"
                            else -> "Download Models"
                        }
                        Text(label, fontSize = AppFontSizes.small, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (downloadState.diskUsageBytes > 0L && !downloadState.downloading) {
                OutlinedButton(
                    onClick = onRequestDeleteClick,
                    modifier = if (downloadState.ready) Modifier.fillMaxWidth() else Modifier,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (downloadState.ready) "Delete Offline AI Models" else "Delete",
                        fontSize = AppFontSizes.small,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun <T> OptionSelectorSection(
    title: String,
    options: List<Pair<T, String>>,
    selectedValue: T,
    onSelect: (T) -> Unit,
    subtitle: String? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                fontSize = AppFontSizes.micro,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { (value, label) ->
                val isSelected = selectedValue == value
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                        )
                        .border(
                            width = 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable { onSelect(value) }
                        .padding(vertical = 9.dp, horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = AppFontSizes.extraSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = AppFontSizes.medium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                fontSize = AppFontSizes.micro,
                lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Preview(showBackground = true, name = "Experimental Card - Not Installed")
@Composable
fun ExperimentalSettingsCardNotInstalledPreview() {
    SoftTodoTheme(colorSchemeType = "minimal") {
        ExperimentalSettingsCard(
            colorSchemeType = "minimal",
            isEnabled = true,
            downloadState = ModelDownloadState(),
            micMode = "tap",
            inferenceThreads = 0,
            hinglishBoostEnabled = true,
            autoCategoryEnabled = true,
            defaultPriority = 0,
            onEnabledChange = {},
            onDownloadClick = {},
            onCancelDownloadClick = {},
            onDeleteModelsClick = {},
            onMicModeChange = {},
            onThreadsChange = {},
            onHinglishBoostChange = {},
            onAutoCategoryChange = {},
            onDefaultPriorityChange = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(showBackground = true, name = "Experimental Card - Downloading")
@Composable
fun ExperimentalSettingsCardDownloadingPreview() {
    SoftTodoTheme(colorSchemeType = "simple") {
        ExperimentalSettingsCard(
            colorSchemeType = "simple",
            isEnabled = true,
            downloadState = ModelDownloadState(
                downloading = true,
                progressPercent = 42,
                downloadedBytes = 231_000_000L,
                totalBytes = ModelConfig.TOTAL_EXPECTED_BYTES,
                statusMessage = "Downloading Qwen2.5 0.5B...",
                diskUsageBytes = 231_000_000L
            ),
            micMode = "hold",
            inferenceThreads = 4,
            hinglishBoostEnabled = true,
            autoCategoryEnabled = true,
            defaultPriority = 1,
            onEnabledChange = {},
            onDownloadClick = {},
            onCancelDownloadClick = {},
            onDeleteModelsClick = {},
            onMicModeChange = {},
            onThreadsChange = {},
            onHinglishBoostChange = {},
            onAutoCategoryChange = {},
            onDefaultPriorityChange = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(showBackground = true, name = "Experimental Card - Ready")
@Composable
fun ExperimentalSettingsCardReadyPreview() {
    SoftTodoTheme(colorSchemeType = "minimal") {
        ExperimentalSettingsCard(
            colorSchemeType = "minimal",
            isEnabled = true,
            downloadState = ModelDownloadState(
                ready = true,
                whisperReady = true,
                llmReady = true,
                progressPercent = 100,
                downloadedBytes = ModelConfig.TOTAL_EXPECTED_BYTES,
                totalBytes = ModelConfig.TOTAL_EXPECTED_BYTES,
                statusMessage = "Ready (~525.6 MB on device)",
                diskUsageBytes = ModelConfig.TOTAL_EXPECTED_BYTES
            ),
            micMode = "tap",
            inferenceThreads = 0,
            hinglishBoostEnabled = true,
            autoCategoryEnabled = true,
            defaultPriority = 0,
            onEnabledChange = {},
            onDownloadClick = {},
            onCancelDownloadClick = {},
            onDeleteModelsClick = {},
            onMicModeChange = {},
            onThreadsChange = {},
            onHinglishBoostChange = {},
            onAutoCategoryChange = {},
            onDefaultPriorityChange = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}
