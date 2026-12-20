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

package com.gratus.mytodo.ai.engine

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.UUID

/**
 * Moshi DTOs matching the GBNF-constrained JSON emitted by Qwen2.5-0.5B-Instruct.
 */
@JsonClass(generateAdapter = true)
data class ParsedVoiceTasksResponse(
    val tasks: List<ParsedVoiceTaskDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class ParsedVoiceTaskDto(
    val title: String = "",
    val description: String = "",
    val date: String? = null,
    val time: String? = null,
    @param:Json(name = "reminder_type")
    val reminderType: String? = "notification",
    val priority: Int? = null,
    val category: String? = null,
    val subtasks: List<String> = emptyList()
)

/**
 * Editable task draft shown in the Voice Task Review sheet before committing to Room.
 */
data class VoiceTaskDraft(
    val localId: String = UUID.randomUUID().toString(),
    val selected: Boolean = true,
    val title: String,
    val description: String = "",
    val dateAdded: String, // yyyy-MM-dd
    val reminderTimeMillis: Long? = null,
    val reminderType: String = "notification", // "notification" or "alarm"
    val priority: Int = 1, // 1 = Urgent .. 4 = Low
    val category: String? = null,
    val subTasks: List<String> = emptyList()
)

/**
 * Normalizes and validates raw LLM JSON output onto MustDo's exact Task constraints.
 */
object VoiceTaskSanitizer {
    private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    private val LEADING_FILLER_REGEX = Regex(
        pattern = """^(?:(?:hey|okay|ok|please|uh|um|actually|yaar|bhai|so|well|and|also|then)[,\s]+|(?:can|could)\s+you\s+|(?:please\s+)?remind\s+me\s+(?:to|that)\s+|don['’]?t\s+forget\s+to\s+|remember\s+to\s+|make\s+sure\s+(?:to|that)\s+|(?:i|we)\s+(?:need|have|want|ought)\s+to\s+|(?:i|we)\s+(?:must|should|will|gotta)\s+|(?:i['’]ll|we['’]ll|i['’]m\s+going\s+to|gonna|gotta)\s+|(?:need|have)\s+to\s+|to\s+)""",
        option = RegexOption.IGNORE_CASE
    )

    private val TIME_12H_REGEX = Regex(
        pattern = """\b(1[0-2]|0?[1-9])(?::([0-5]\d)|\.([0-5]\d))?\s*(a\.?m\.?|p\.?m\.?)\b""",
        option = RegexOption.IGNORE_CASE
    )

    private val TIME_24H_REGEX = Regex(
        pattern = """\b([01]?\d|2[0-3]):([0-5]\d)\b"""
    )

    private val HINGLISH_PERIOD_BEFORE_TIME_REGEX = Regex(
        pattern = """\b(subah|morning|dopahar|afternoon|shaam|sham|evening|raat|night)\s+(?:ko\s+|mein\s+|me\s+|at\s+)?(\d{1,2})(?::([0-5]\d))?\s*(?:baje)?\b""",
        option = RegexOption.IGNORE_CASE
    )

    private val HINGLISH_BAJE_REGEX = Regex(
        pattern = """\b(\d{1,2})(?::([0-5]\d))?\s*baje\b""",
        option = RegexOption.IGNORE_CASE
    )

    fun sanitize(
        response: ParsedVoiceTasksResponse,
        defaultDateStr: String,
        defaultPriority: Int,
        allowedCategories: List<String>,
        autoAssignCategory: Boolean,
        zoneId: ZoneId = ZoneId.systemDefault(),
        rawTranscript: String = ""
    ): List<VoiceTaskDraft> {
        val safeDefaultDate = parseValidDate(defaultDateStr) ?: LocalDate.now(zoneId)
        val safeDefaultPriority = defaultPriority.coerceIn(1, 4)
        val nonEmptyCount = response.tasks.count { it.title.trim().isNotEmpty() }

        return response.tasks.mapNotNull { dto ->
            val rawTitle = dto.title.trim()
            if (rawTitle.isEmpty()) return@mapNotNull null

            val cleanTitle = normalizeImperativeTitle(rawTitle)
            if (cleanTitle.isEmpty()) return@mapNotNull null

            val cleanDescription = dto.description.trim()
            val resolvedDate = parseValidDate(dto.date) ?: safeDefaultDate
            val resolvedTime = parseValidTime(dto.time) ?: run {
                val sources = buildList {
                    add(rawTitle)
                    if (cleanDescription.isNotEmpty()) add(cleanDescription)
                    // Only consult the whole utterance for time fallback on single-task commands
                    // so multi-task commands never bleed one task's time onto another.
                    if (nonEmptyCount == 1 && rawTranscript.isNotBlank()) add(rawTranscript)
                }
                extractFallbackTime(sources)
            }

            val reminderMillis = resolvedTime?.let { time ->
                resolvedDate.atTime(time).atZone(zoneId).toInstant().toEpochMilli()
            }

            val resolvedPriority = (dto.priority ?: safeDefaultPriority).coerceIn(1, 4)
            val resolvedReminderType = if (dto.reminderType?.trim().equals("alarm", ignoreCase = true)) {
                "alarm"
            } else {
                "notification"
            }

            val resolvedCategory = if (autoAssignCategory) {
                matchCategory(dto.category, allowedCategories)
            } else {
                null
            }

            val cleanSubTasks = dto.subtasks
                .map { normalizeImperativeTitle(it) }
                .filter { it.isNotEmpty() }
                .distinct()

            VoiceTaskDraft(
                selected = true,
                title = cleanTitle,
                description = cleanDescription,
                dateAdded = resolvedDate.format(DATE_FMT),
                reminderTimeMillis = reminderMillis,
                reminderType = resolvedReminderType,
                priority = resolvedPriority,
                category = resolvedCategory,
                subTasks = cleanSubTasks
            )
        }
    }

    /**
     * Converts conversational phrases like "I need to feed the society dogs" into
     * clean imperative task titles like "Feed the society dogs".
     */
    internal fun normalizeImperativeTitle(raw: String): String {
        var text = raw.trim().replace(Regex("""\s+"""), " ")
        var iterations = 0
        while (iterations < 6) {
            val match = LEADING_FILLER_REGEX.find(text) ?: break
            val stripped = text.substring(match.range.last + 1).trimStart()
            if (stripped.isEmpty()) break
            text = stripped
            iterations++
        }
        text = text.trimEnd(',', ';', '.')
        return text.replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase() else ch.toString()
        }
    }

    /**
     * Deterministic fallback time extractor used only when the LLM leaves "time" null/invalid.
     * Supports 12-hour AM/PM ("10:30 PM", "7am"), 24-hour ("22:30"), and Hinglish ("shaam ko 6 baje").
     */
    internal fun extractFallbackTime(sources: List<String>): LocalTime? {
        for (source in sources) {
            parseTimeFromText(source)?.let { return it }
        }
        return null
    }

    private fun parseTimeFromText(text: String): LocalTime? {
        if (text.isBlank()) return null

        // 1. Explicit 12-hour AM/PM ("10:30 PM", "7 am", "12:15 p.m.")
        TIME_12H_REGEX.find(text)?.let { match ->
            val rawHour = match.groupValues[1].toIntOrNull() ?: return@let
            val minute = (match.groupValues[2].ifEmpty { match.groupValues[3] }).toIntOrNull() ?: 0
            val meridiem = match.groupValues[4].lowercase().replace(".", "")
            val hour24 = when {
                meridiem == "pm" && rawHour < 12 -> rawHour + 12
                meridiem == "am" && rawHour == 12 -> 0
                else -> rawHour
            }
            if (hour24 in 0..23 && minute in 0..59) {
                return LocalTime.of(hour24, minute)
            }
        }

        // 2. Hinglish period + hour ("shaam ko 6 baje", "subah 9:30", "raat 10 baje")
        HINGLISH_PERIOD_BEFORE_TIME_REGEX.find(text)?.let { match ->
            val period = match.groupValues[1].lowercase()
            val rawHour = match.groupValues[2].toIntOrNull() ?: return@let
            val minute = match.groupValues[3].toIntOrNull() ?: 0
            if (rawHour !in 1..12 && rawHour !in 13..23) return@let
            val hour24 = when (period) {
                "subah", "morning" -> if (rawHour == 12) 0 else rawHour
                "dopahar", "afternoon" -> if (rawHour in 1..6) rawHour + 12 else rawHour
                "shaam", "sham", "evening" -> if (rawHour in 1..11) rawHour + 12 else rawHour
                "raat", "night" -> when {
                    rawHour == 12 -> 0
                    rawHour in 1..11 && rawHour >= 7 -> rawHour + 12
                    else -> rawHour
                }
                else -> rawHour
            }
            if (hour24 in 0..23 && minute in 0..59) {
                return LocalTime.of(hour24, minute)
            }
        }

        // 3. Explicit 24-hour HH:MM ("22:30", "09:15")
        TIME_24H_REGEX.find(text)?.let { match ->
            val hour = match.groupValues[1].toIntOrNull() ?: return@let
            val minute = match.groupValues[2].toIntOrNull() ?: return@let
            if (hour in 0..23 && minute in 0..59) {
                return LocalTime.of(hour, minute)
            }
        }

        // 4. Standalone "<N> baje" without period keyword
        HINGLISH_BAJE_REGEX.find(text)?.let { match ->
            val hour = match.groupValues[1].toIntOrNull() ?: return@let
            val minute = match.groupValues[2].toIntOrNull() ?: 0
            if (hour in 0..23 && minute in 0..59) {
                return LocalTime.of(hour, minute)
            }
        }

        return null
    }

    private fun parseValidDate(raw: String?): LocalDate? {
        if (raw.isNullOrBlank()) return null
        return try {
            LocalDate.parse(raw.trim(), DATE_FMT)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    private fun parseValidTime(raw: String?): LocalTime? {
        if (raw.isNullOrBlank()) return null
        return try {
            LocalTime.parse(raw.trim(), TIME_FMT)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    private fun matchCategory(raw: String?, allowedCategories: List<String>): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return null
        return allowedCategories.firstOrNull { it.equals(trimmed, ignoreCase = true) }
    }
}
