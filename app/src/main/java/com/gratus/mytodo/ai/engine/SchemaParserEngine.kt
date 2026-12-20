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

import com.gratus.mytodo.ai.nativebridge.LlamaNativeBridge
import com.squareup.moshi.Moshi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Abstraction for Stage 2 LLM structured JSON task extraction.
 */
interface TaskSchemaExtractor {
    suspend fun extractTasks(
        modelPath: String,
        transcript: String,
        now: LocalDateTime,
        defaultDateStr: String,
        defaultPriority: Int,
        allowedCategories: List<String>,
        autoAssignCategory: Boolean,
        numThreads: Int,
        customPromptInstructions: String = ""
    ): Result<List<VoiceTaskDraft>>

    fun cancel()
}

/**
 * Offline llama.cpp schema parser using Qwen2.5-0.5B-Instruct and GBNF grammar-constrained decoding.
 */
class SchemaParserEngine(
    private val moshi: Moshi = Moshi.Builder().build()
) : TaskSchemaExtractor {

    private val responseAdapter by lazy {
        moshi.adapter(ParsedVoiceTasksResponse::class.java)
    }

    override suspend fun extractTasks(
        modelPath: String,
        transcript: String,
        now: LocalDateTime,
        defaultDateStr: String,
        defaultPriority: Int,
        allowedCategories: List<String>,
        autoAssignCategory: Boolean,
        numThreads: Int,
        customPromptInstructions: String
    ): Result<List<VoiceTaskDraft>> = withContext(Dispatchers.Default) {
        val cleanedTranscript = transcript.trim()
        if (cleanedTranscript.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Transcript is empty."))
        }

        try {
            val resolvedThreads = InferenceThreadResolver.resolve(numThreads)
            val grammar = TaskSchemaGbnf.buildGrammar(allowedCategories, autoAssignCategory)
            val prompt = buildChatMlPrompt(
                transcript = cleanedTranscript,
                now = now,
                defaultDateStr = defaultDateStr,
                defaultPriority = defaultPriority,
                allowedCategories = allowedCategories,
                autoAssignCategory = autoAssignCategory,
                customPromptInstructions = customPromptInstructions
            )

            val rawJson = LlamaNativeBridge.generateConstrainedJson(
                modelPath = modelPath,
                prompt = prompt,
                gbnfGrammar = grammar,
                nCtx = 2048,
                numThreads = resolvedThreads,
                maxTokens = 768
            ) ?: return@withContext Result.failure(
                IllegalStateException("Task extraction failed or was cancelled.")
            )

            val parsed = parseJson(rawJson)
                ?: return@withContext Result.failure(
                    IllegalStateException("Could not parse extracted task JSON.")
                )

            val sanitized = VoiceTaskSanitizer.sanitize(
                response = parsed,
                defaultDateStr = defaultDateStr,
                defaultPriority = defaultPriority,
                allowedCategories = allowedCategories,
                autoAssignCategory = autoAssignCategory,
                rawTranscript = cleanedTranscript
            )
            Result.success(sanitized)
        } catch (e: UnsatisfiedLinkError) {
            Result.failure(IllegalStateException("Native AI engine unavailable on this device ABI.", e))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    internal fun parseJson(rawJson: String): ParsedVoiceTasksResponse? {
        val trimmed = rawJson.trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start < 0 || end < start) return null
        val jsonSlice = trimmed.substring(start, end + 1)
        return try {
            responseAdapter.fromJson(jsonSlice)
        } catch (_: Exception) {
            null
        }
    }

    override fun cancel() {
        try {
            LlamaNativeBridge.cancel()
        } catch (_: UnsatisfiedLinkError) {
            // Library not loaded yet; nothing to cancel
        }
    }

    companion object {
        const val MAX_CUSTOM_INSTRUCTIONS_LENGTH = 500
        private val ISO_DATE: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
        private val TIME_24H: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

        /**
         * Builds a Qwen2.5 ChatML prompt enriched with pre-computed relative date anchors,
         * imperative title rules, compact few-shot examples, and optional user custom instructions.
         */
        fun buildChatMlPrompt(
            transcript: String,
            now: LocalDateTime,
            defaultDateStr: String,
            defaultPriority: Int,
            allowedCategories: List<String>,
            autoAssignCategory: Boolean,
            customPromptInstructions: String = ""
        ): String {
            val today = now.toLocalDate()
            val todayStr = today.format(ISO_DATE)
            val todayDow = today.dayOfWeek.name.lowercase(Locale.US).replaceFirstChar { it.uppercase() }
            val tomorrowStr = today.plusDays(1).format(ISO_DATE)
            val dayAfterStr = today.plusDays(2).format(ISO_DATE)
            val timeNowStr = now.format(TIME_24H)

            val weekdayMap = (1..7).joinToString(", ") { offset ->
                val d = today.plusDays(offset.toLong())
                val name = d.dayOfWeek.name.lowercase(Locale.US).replaceFirstChar { it.uppercase() }
                "$name=${d.format(ISO_DATE)}"
            }

            val categoryInstruction = if (autoAssignCategory && allowedCategories.isNotEmpty()) {
                "Allowed categories: ${allowedCategories.joinToString(", ")}. Use null if none fit."
            } else {
                "Always set \"category\" to null."
            }

            val safeCustom = customPromptInstructions.trim().take(MAX_CUSTOM_INSTRUCTIONS_LENGTH)
            val customBlock = if (safeCustom.isNotEmpty()) {
                "\nExtra user preferences:\n$safeCustom"
            } else {
                ""
            }

            val exampleCategory1 = if (autoAssignCategory && allowedCategories.any { it.equals("Personal", ignoreCase = true) }) {
                "\"Personal\""
            } else {
                "null"
            }
            val exampleCategory2 = if (autoAssignCategory && allowedCategories.any { it.equals("Errands", ignoreCase = true) }) {
                "\"Errands\""
            } else {
                "null"
            }

            val systemPrompt = """
You extract structured To-Do tasks from spoken English or Hinglish voice commands into strict JSON.
Current local time: $todayDow, $todayStr $timeNowStr.
Date reference table:
- today / aaj = $todayStr
- tomorrow / kal = $tomorrowStr
- day after tomorrow / parso = $dayAfterStr
- upcoming weekdays: $weekdayMap
- if no date is mentioned, use default date: $defaultDateStr

Time rules (ALWAYS fill "time" in 24-hour "HH:MM" whenever a time is spoken):
- English 12-hour AM/PM: "7 AM" -> "07:00", "12:00 AM" -> "00:00", "12:30 PM" -> "12:30", "10:30 PM" -> "22:30".
- Hinglish: "subah 9 baje" -> "09:00", "dopahar 2 baje" -> "14:00", "shaam ko 6 baje" -> "18:00", "raat 10 baje" -> "22:00".
- Never leave "time" as null when a time is mentioned in the command. Only use null if NO time is spoken.

Title & field rules:
- Split rambling multi-task speech (1 to 6+ tasks) into separate objects in "tasks".
- Write every "title" as a crisp, imperative action starting with a verb (e.g. "Feed the society dogs and cats", NOT "I need to feed...").
- Always strip spoken prefixes like "I need to", "I have to", "I want to", "remind me to", "don't forget to", "mujhe ... karna hai", and fillers ("uh", "um", "matlab", "yaar", "actually").
- "description": extra context only, or "" if none.
- "reminder_type": "alarm" if user says alarm/wake me/jagna/utha dena, else "notification".
- "priority": integer 1 to 4 (1=urgent/critical/important, 2=high, 3=medium, 4=low). Default if unspecified: ${defaultPriority.coerceIn(1, 4)}.
- $categoryInstruction
- "subtasks": itemized sub-items (e.g., grocery items) or [].

Examples:
User: I need to feed the society dogs and cats at 10:30 PM
Assistant: {"tasks":[{"title":"Feed the society dogs and cats","description":"","date":"$defaultDateStr","time":"22:30","reminder_type":"notification","priority":${defaultPriority.coerceIn(1, 4)},"category":$exampleCategory1,"subtasks":[]}]}

User: Kal shaam ko 6 baje buy groceries milk and eggs and remind me to call Mom at 9 AM
Assistant: {"tasks":[{"title":"Buy groceries","description":"","date":"$tomorrowStr","time":"18:00","reminder_type":"notification","priority":${defaultPriority.coerceIn(1, 4)},"category":$exampleCategory2,"subtasks":["Milk","Eggs"]},{"title":"Call Mom","description":"","date":"$tomorrowStr","time":"09:00","reminder_type":"notification","priority":${defaultPriority.coerceIn(1, 4)},"category":$exampleCategory1,"subtasks":[]}]}

Output ONLY valid JSON matching the schema.$customBlock
            """.trimIndent()

            return "<|im_start|>system\n$systemPrompt<|im_end|>\n<|im_start|>user\n$transcript<|im_end|>\n<|im_start|>assistant\n"
        }
    }
}
