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

package com.gratus.mytodo.ui.components.voice

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gratus.mytodo.ai.pipeline.VoicePipelineState
import com.gratus.mytodo.ui.theme.AppFontSizes
import com.gratus.mytodo.ui.theme.SoftTodoTheme
import com.gratus.mytodo.ui.theme.dialogContainerColor
import java.util.Locale

/**
 * Bottom sheet displaying live voice waveform capture, two-stage offline inference progress,
 * and recoverable error states.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceCaptureSheet(
    state: VoicePipelineState,
    amplitude: Float,
    elapsedMs: Long,
    onStopRecording: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onReParseTranscript: (String) -> Unit
) {
    var showCancelConfirm by remember { mutableStateOf(false) }

    val isActiveSession = state is VoicePipelineState.Listening ||
        state is VoicePipelineState.Transcribing ||
        state is VoicePipelineState.ExtractingTasks

    val requestDismiss: () -> Unit = {
        if (isActiveSession) {
            if (!showCancelConfirm) showCancelConfirm = true
        } else {
            onCancel()
        }
    }

    val currentIsActive by rememberUpdatedState(isActiveSession)
    val currentRequestDismiss by rememberUpdatedState(requestDismiss)

    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { targetValue ->
            if (targetValue == SheetValue.Hidden && currentIsActive) {
                currentRequestDismiss()
                false
            } else {
                true
            }
        }
    )

    ModalBottomSheet(
        onDismissRequest = requestDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.dialogContainerColor,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        VoiceCaptureSheetContent(
            state = state,
            amplitude = amplitude,
            elapsedMs = elapsedMs,
            onStopRecording = onStopRecording,
            onCancel = requestDismiss,
            onRetry = onRetry,
            onReParseTranscript = onReParseTranscript,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp)
        )
    }

    if (showCancelConfirm && isActiveSession) {
        val dialogTitle = if (state is VoicePipelineState.Listening) {
            "Cancel recording?"
        } else {
            "Cancel voice processing?"
        }
        val dialogMessage = if (state is VoicePipelineState.Listening) {
            "Your current voice recording will be discarded."
        } else {
            "Offline transcription or task extraction is still running."
        }
        AlertDialog(
            onDismissRequest = { showCancelConfirm = false },
            containerColor = MaterialTheme.colorScheme.dialogContainerColor,
            shape = RoundedCornerShape(20.dp),
            title = {
                Text(
                    text = dialogTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = dialogMessage,
                    fontSize = AppFontSizes.small,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCancelConfirm = false
                        onCancel()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Cancel Session", fontSize = AppFontSizes.small, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCancelConfirm = false }) {
                    Text("Continue", fontSize = AppFontSizes.small)
                }
            }
        )
    }
}

@Composable
fun VoiceCaptureSheetContent(
    state: VoicePipelineState,
    amplitude: Float,
    elapsedMs: Long,
    onStopRecording: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onReParseTranscript: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        when (state) {
            is VoicePipelineState.Listening -> {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(28.dp)
                    )
                }

                Text(
                    text = "Listening...",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    text = formatElapsed(elapsedMs),
                    fontSize = AppFontSizes.title,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                WaveformVisualizer(amplitude = amplitude)

                Text(
                    text = "Speak 1 to 6+ tasks in English or Hinglish. Tap Stop when finished.",
                    fontSize = AppFontSizes.small,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Cancel", fontSize = AppFontSizes.small, fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = onStopRecording,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Stop & Parse", fontSize = AppFontSizes.small, fontWeight = FontWeight.Bold)
                    }
                }
            }

            is VoicePipelineState.Transcribing -> {
                ProcessingStageView(
                    activeStage = 1,
                    title = "Transcribing audio...",
                    subtitle = "Running Whisper Base offline on device.",
                    transcriptPreview = null,
                    onCancel = onCancel
                )
            }

            is VoicePipelineState.ExtractingTasks -> {
                ProcessingStageView(
                    activeStage = 2,
                    title = "Extracting tasks...",
                    subtitle = "Structuring your tasks with Qwen2.5 offline.",
                    transcriptPreview = state.transcript,
                    onCancel = onCancel
                )
            }

            is VoicePipelineState.Error -> {
                Icon(
                    imageVector = Icons.Default.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(44.dp)
                )
                Text(
                    text = "Could not process voice command",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = state.message,
                    fontSize = AppFontSizes.small,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Close", fontSize = AppFontSizes.small)
                    }
                    if (!state.recoverableTranscript.isNullOrBlank()) {
                        Button(
                            onClick = { onReParseTranscript(state.recoverableTranscript) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Retry Parse", fontSize = AppFontSizes.small, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Button(
                            onClick = onRetry,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Try Again", fontSize = AppFontSizes.small, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            else -> Unit
        }
    }
}

@Composable
private fun ProcessingStageView(
    activeStage: Int,
    title: String,
    subtitle: String,
    transcriptPreview: String?,
    onCancel: () -> Unit
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        fontWeight = FontWeight.Bold
    )
    Text(
        text = subtitle,
        fontSize = AppFontSizes.small,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )
    LinearProgressIndicator(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        StageIndicatorRow(
            label = "1. Speech to text (Whisper)",
            done = activeStage > 1,
            active = activeStage == 1
        )
        StageIndicatorRow(
            label = "2. Task extraction (Qwen2.5)",
            done = false,
            active = activeStage == 2
        )
    }

    if (!transcriptPreview.isNullOrBlank()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(12.dp)
                )
                .padding(12.dp)
        ) {
            Text(
                text = "\"$transcriptPreview\"",
                fontSize = AppFontSizes.small,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }

    OutlinedButton(
        onClick = onCancel,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp)
    ) {
        Text("Cancel", fontSize = AppFontSizes.small, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun StageIndicatorRow(
    label: String,
    done: Boolean,
    active: Boolean
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Default.CheckCircle,
            contentDescription = null,
            tint = when {
                done -> MaterialTheme.colorScheme.primary
                active -> MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
            },
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            fontSize = AppFontSizes.extraSmall,
            fontWeight = if (active || done) FontWeight.Bold else FontWeight.Normal,
            color = if (active || done) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        )
    }
}

@Composable
private fun WaveformVisualizer(amplitude: Float) {
    val barWeights = listOf(0.35f, 0.55f, 0.78f, 0.62f, 0.95f, 1.0f, 0.88f, 0.68f, 0.80f, 0.52f, 0.32f)
    Row(
        modifier = Modifier.height(54.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        barWeights.forEach { weight ->
            val targetHeight = (8f + amplitude.coerceIn(0f, 1f) * 44f * weight).dp
            val height by animateDpAsState(
                targetValue = targetHeight,
                animationSpec = tween(durationMillis = 80),
                label = "waveBarHeight"
            )
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height(height)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
    }
}

private fun formatElapsed(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}

@Preview(showBackground = true, name = "Voice Capture - Listening")
@Composable
fun VoiceCaptureListeningPreview() {
    SoftTodoTheme(colorSchemeType = "minimal") {
        VoiceCaptureSheetContent(
            state = VoicePipelineState.Listening,
            amplitude = 0.65f,
            elapsedMs = 12_400L,
            onStopRecording = {},
            onCancel = {},
            onRetry = {},
            onReParseTranscript = {},
            modifier = Modifier.padding(24.dp)
        )
    }
}

@Preview(showBackground = true, name = "Voice Capture - Extracting")
@Composable
fun VoiceCaptureExtractingPreview() {
    SoftTodoTheme(colorSchemeType = "simple") {
        VoiceCaptureSheetContent(
            state = VoicePipelineState.ExtractingTasks("Kal shaam ko 6 baje gym jaana hai and buy milk bread eggs"),
            amplitude = 0f,
            elapsedMs = 0L,
            onStopRecording = {},
            onCancel = {},
            onRetry = {},
            onReParseTranscript = {},
            modifier = Modifier.padding(24.dp)
        )
    }
}
