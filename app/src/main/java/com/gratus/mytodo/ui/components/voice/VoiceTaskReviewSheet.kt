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

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessAlarm
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sell
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gratus.mytodo.ai.engine.VoiceTaskDraft
import com.gratus.mytodo.ui.components.dialogs.getCategoryIcon
import com.gratus.mytodo.ui.components.home.getPriorityBoxColor
import com.gratus.mytodo.ui.theme.AppFontSizes
import com.gratus.mytodo.ui.theme.SoftTodoTheme
import com.gratus.mytodo.ui.theme.dialogContainerColor
import com.gratus.mytodo.ui.theme.getCategoryAccentColor
import com.gratus.mytodo.ui.theme.getMinimalPriorityColors
import com.gratus.mytodo.ui.utils.DateTimeUtils
import java.util.Calendar
import java.util.Date

/**
 * Confirmation bottom sheet showing the editable raw transcript and parsed task cards
 * before committing them into MustDo's Room database.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceTaskReviewSheet(
    initialTranscript: String,
    initialDrafts: List<VoiceTaskDraft>,
    categories: List<String>,
    colorSchemeType: String,
    onReParse: (String) -> Unit,
    onConfirmAdd: (List<VoiceTaskDraft>) -> Unit,
    onDiscard: () -> Unit
) {
    var showDiscardConfirm by remember { mutableStateOf(false) }

    val requestDiscard: () -> Unit = {
        if (initialDrafts.isNotEmpty()) {
            if (!showDiscardConfirm) showDiscardConfirm = true
        } else {
            onDiscard()
        }
    }

    val currentRequestDiscard by rememberUpdatedState(requestDiscard)

    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { targetValue ->
            if (targetValue == SheetValue.Hidden) {
                currentRequestDiscard()
                false
            } else {
                true
            }
        }
    )

    ModalBottomSheet(
        onDismissRequest = requestDiscard,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.dialogContainerColor,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        VoiceTaskReviewSheetContent(
            initialTranscript = initialTranscript,
            initialDrafts = initialDrafts,
            categories = categories,
            colorSchemeType = colorSchemeType,
            onReParse = onReParse,
            onConfirmAdd = onConfirmAdd,
            onDiscard = requestDiscard
        )
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            containerColor = MaterialTheme.colorScheme.dialogContainerColor,
            shape = RoundedCornerShape(20.dp),
            title = {
                Text(
                    text = "Discard extracted tasks?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Closing now will discard your transcript and ${initialDrafts.size} extracted task(s).",
                    fontSize = AppFontSizes.small,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardConfirm = false
                        onDiscard()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Discard", fontSize = AppFontSizes.small, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirm = false }) {
                    Text("Keep Reviewing", fontSize = AppFontSizes.small)
                }
            }
        )
    }
}

@Composable
fun VoiceTaskReviewSheetContent(
    initialTranscript: String,
    initialDrafts: List<VoiceTaskDraft>,
    categories: List<String>,
    colorSchemeType: String,
    onReParse: (String) -> Unit,
    onConfirmAdd: (List<VoiceTaskDraft>) -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier
) {
    var transcript by remember(initialTranscript) { mutableStateOf(initialTranscript) }
    val drafts = remember(initialDrafts) {
        mutableStateListOf<VoiceTaskDraft>().apply { addAll(initialDrafts) }
    }
    val selectedCount = drafts.count { it.selected && it.title.isNotBlank() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Review Extracted Tasks",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${drafts.size} task(s) detected offline",
                    fontSize = AppFontSizes.extraSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(
                onClick = { onReParse(transcript) },
                enabled = transcript.isNotBlank()
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Re-parse", fontSize = AppFontSizes.extraSmall, fontWeight = FontWeight.Bold)
            }
        }

        OutlinedTextField(
            value = transcript,
            onValueChange = { transcript = it },
            label = { Text("Transcript", fontSize = AppFontSizes.extraSmall) },
            textStyle = MaterialTheme.typography.bodySmall,
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.1f))

        if (drafts.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No tasks extracted. Edit the transcript above and tap Re-parse.",
                    fontSize = AppFontSizes.small,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(drafts, key = { _, item -> item.localId }) { index, draft ->
                    DraftTaskCard(
                        draft = draft,
                        categories = categories,
                        colorSchemeType = colorSchemeType,
                        onUpdate = { updated -> drafts[index] = updated }
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onDiscard,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Discard", fontSize = AppFontSizes.small, fontWeight = FontWeight.SemiBold)
            }
            Button(
                onClick = { onConfirmAdd(drafts.filter { it.selected && it.title.isNotBlank() }) },
                enabled = selectedCount > 0,
                modifier = Modifier.weight(1.4f),
                shape = RoundedCornerShape(12.dp)
            ) {
                val label = if (selectedCount == 1) "Add 1 Task" else "Add $selectedCount Tasks"
                Text(label, fontSize = AppFontSizes.small, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DraftTaskCard(
    draft: VoiceTaskDraft,
    categories: List<String>,
    colorSchemeType: String,
    onUpdate: (VoiceTaskDraft) -> Unit
) {
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()
    var showCategoryMenu by remember { mutableStateOf(false) }

    val priorityColors = if (colorSchemeType == "simple") {
        Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurface,
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
        )
    } else if (colorSchemeType == "minimal") {
        val c = getMinimalPriorityColors(draft.priority, isCompleted = false, isDark = isDark)
        Triple(c.containerColor, c.contentColor, c.borderColor)
    } else {
        Triple(
            getPriorityBoxColor(draft.priority, false),
            Color.Black,
            Color.Transparent
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(
                alpha = if (draft.selected) 0.45f else 0.18f
            )
        ),
        border = BorderStroke(
            width = 1.dp,
            color = if (draft.selected) MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.08f)
        )
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Checkbox(
                    checked = draft.selected,
                    onCheckedChange = { onUpdate(draft.copy(selected = it)) },
                    modifier = Modifier.size(32.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                OutlinedTextField(
                    value = draft.title,
                    onValueChange = { onUpdate(draft.copy(title = it)) },
                    singleLine = true,
                    placeholder = { Text("Task title", fontSize = AppFontSizes.small) },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                )
            }

            if (draft.description.isNotBlank()) {
                OutlinedTextField(
                    value = draft.description,
                    onValueChange = { onUpdate(draft.copy(description = it)) },
                    label = { Text("Notes", fontSize = AppFontSizes.micro) },
                    textStyle = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 38.dp),
                    shape = RoundedCornerShape(10.dp)
                )
            }

            FlowRow(
                modifier = Modifier.padding(start = 38.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Date chip
                val dateCal = remember(draft.dateAdded) {
                    Calendar.getInstance().apply {
                        time = DateTimeUtils.parseDbDate(draft.dateAdded) ?: Date()
                    }
                }
                val dateLabel = when {
                    DateTimeUtils.isToday(dateCal) -> "Today"
                    DateTimeUtils.isTomorrow(dateCal) -> "Tomorrow"
                    DateTimeUtils.isYesterday(dateCal) -> "Yesterday"
                    else -> DateTimeUtils.formatMainHeader(dateCal)
                }
                MetaChip(
                    label = dateLabel,
                    icon = Icons.Default.CalendarToday,
                    onClick = {
                        DatePickerDialog(
                            context,
                            { _, y, m, d ->
                                val newCal = Calendar.getInstance().apply { set(y, m, d) }
                                val newDateStr = DateTimeUtils.formatDbDate(newCal)
                                val updatedReminder = draft.reminderTimeMillis?.let { existing ->
                                    val oldTime = Calendar.getInstance().apply { timeInMillis = existing }
                                    Calendar.getInstance().apply {
                                        set(y, m, d, oldTime.get(Calendar.HOUR_OF_DAY), oldTime.get(Calendar.MINUTE), 0)
                                        set(Calendar.MILLISECOND, 0)
                                    }.timeInMillis
                                }
                                onUpdate(draft.copy(dateAdded = newDateStr, reminderTimeMillis = updatedReminder))
                            },
                            dateCal.get(Calendar.YEAR),
                            dateCal.get(Calendar.MONTH),
                            dateCal.get(Calendar.DAY_OF_MONTH)
                        ).show()
                    }
                )

                // Time chip
                val timeLabel = draft.reminderTimeMillis?.let { DateTimeUtils.formatAlarmTime(context, it) } ?: "Add time"
                MetaChip(
                    label = timeLabel,
                    icon = Icons.Default.Schedule,
                    onClick = {
                        val initCal = Calendar.getInstance().apply {
                            if (draft.reminderTimeMillis != null) timeInMillis = draft.reminderTimeMillis
                        }
                        TimePickerDialog(
                            context,
                            { _, hour, minute ->
                                val target = (dateCal.clone() as Calendar).apply {
                                    set(Calendar.HOUR_OF_DAY, hour)
                                    set(Calendar.MINUTE, minute)
                                    set(Calendar.SECOND, 0)
                                    set(Calendar.MILLISECOND, 0)
                                }
                                onUpdate(draft.copy(reminderTimeMillis = target.timeInMillis))
                            },
                            initCal.get(Calendar.HOUR_OF_DAY),
                            initCal.get(Calendar.MINUTE),
                            DateFormat.is24HourFormat(context)
                        ).show()
                    },
                    onClear = if (draft.reminderTimeMillis != null) {
                        { onUpdate(draft.copy(reminderTimeMillis = null)) }
                    } else null
                )

                // Reminder type toggle chip (shown when time is set)
                if (draft.reminderTimeMillis != null) {
                    val isAlarm = draft.reminderType == "alarm"
                    MetaChip(
                        label = if (isAlarm) "Alarm" else "Notify",
                        icon = if (isAlarm) Icons.Default.AccessAlarm else Icons.Default.Notifications,
                        onClick = {
                            onUpdate(draft.copy(reminderType = if (isAlarm) "notification" else "alarm"))
                        }
                    )
                }

                // Priority cycle chip
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(priorityColors.first)
                        .border(1.dp, priorityColors.third, RoundedCornerShape(8.dp))
                        .clickable {
                            val nextPriority = (draft.priority % 4) + 1
                            onUpdate(draft.copy(priority = nextPriority))
                        }
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "P${draft.priority}",
                        fontSize = AppFontSizes.micro,
                        fontWeight = FontWeight.Bold,
                        color = priorityColors.second
                    )
                }

                // Category selector chip
                Box {
                    val cat = draft.category
                    val catColor = if (cat != null) {
                        getCategoryAccentColor(cat, colorSchemeType, isDark)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    MetaChip(
                        label = cat ?: "No tag",
                        icon = if (cat != null) getCategoryIcon(cat) else Icons.Default.Sell,
                        iconTint = catColor,
                        onClick = { showCategoryMenu = true }
                    )
                    DropdownMenu(
                        expanded = showCategoryMenu,
                        onDismissRequest = { showCategoryMenu = false },
                        containerColor = MaterialTheme.colorScheme.dialogContainerColor
                    ) {
                        DropdownMenuItem(
                            text = { Text("None", fontSize = AppFontSizes.small) },
                            onClick = {
                                onUpdate(draft.copy(category = null))
                                showCategoryMenu = false
                            }
                        )
                        categories.forEach { option ->
                            DropdownMenuItem(
                                leadingIcon = {
                                    Icon(
                                        imageVector = getCategoryIcon(option),
                                        contentDescription = null,
                                        tint = getCategoryAccentColor(option, colorSchemeType, isDark),
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                text = { Text(option, fontSize = AppFontSizes.small) },
                                onClick = {
                                    onUpdate(draft.copy(category = option))
                                    showCategoryMenu = false
                                }
                            )
                        }
                    }
                }
            }

            if (draft.subTasks.isNotEmpty()) {
                Column(
                    modifier = Modifier.padding(start = 38.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    draft.subTasks.forEachIndexed { subIndex, subTitle ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "- $subTitle",
                                fontSize = AppFontSizes.micro,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    val updatedSubs = draft.subTasks.toMutableList().apply { removeAt(subIndex) }
                                    onUpdate(draft.copy(subTasks = updatedSubs))
                                },
                                modifier = Modifier.size(20.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove sub-task",
                                    modifier = Modifier.size(12.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetaChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    onClear: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                shape = RoundedCornerShape(8.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = label,
            fontSize = AppFontSizes.micro,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (onClear != null) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Clear",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(12.dp)
                    .clickable { onClear() }
            )
        }
    }
}

@Preview(showBackground = true, name = "Voice Task Review Sheet")
@Composable
fun VoiceTaskReviewSheetPreview() {
    SoftTodoTheme(colorSchemeType = "minimal") {
        VoiceTaskReviewSheetContent(
            initialTranscript = "Kal shaam ko 6 baje buy groceries milk and eggs, and call boss tomorrow morning 10 AM high priority",
            initialDrafts = listOf(
                VoiceTaskDraft(
                    title = "Buy groceries",
                    dateAdded = "2026-12-21",
                    reminderTimeMillis = System.currentTimeMillis() + 3_600_000L,
                    priority = 2,
                    category = "Errands",
                    subTasks = listOf("Milk", "Eggs")
                ),
                VoiceTaskDraft(
                    title = "Call boss",
                    description = "Project sync",
                    dateAdded = "2026-12-21",
                    priority = 1,
                    category = "Work"
                )
            ),
            categories = listOf("Personal", "Work", "Errands", "Health", "Learning"),
            colorSchemeType = "minimal",
            onReParse = {},
            onConfirmAdd = {},
            onDiscard = {}
        )
    }
}
