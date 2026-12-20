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

package com.gratus.mytodo.ai.pipeline

import com.gratus.mytodo.ai.engine.SchemaParserEngine
import com.gratus.mytodo.ai.engine.SpeechTranscriber
import com.gratus.mytodo.ai.engine.TaskSchemaExtractor
import com.gratus.mytodo.ai.engine.VoiceTaskDraft
import com.gratus.mytodo.ai.engine.WhisperEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDateTime

/**
 * High-level state machine for the offline voice-to-task capture and inference workflow.
 */
sealed class VoicePipelineState {
    data object Idle : VoicePipelineState()
    data object Listening : VoicePipelineState()
    data object Transcribing : VoicePipelineState()
    data class ExtractingTasks(val transcript: String) : VoicePipelineState()
    data class ReviewReady(val transcript: String, val tasks: List<VoiceTaskDraft>) : VoicePipelineState()
    data class Error(val message: String, val recoverableTranscript: String? = null) : VoicePipelineState()
}

/**
 * Runtime configuration passed into a single pipeline execution.
 */
data class VoicePipelineConfig(
    val whisperModelPath: String,
    val llmModelPath: String,
    val defaultDateStr: String,
    val defaultPriority: Int,
    val allowedCategories: List<String>,
    val autoAssignCategory: Boolean,
    val hinglishBoostEnabled: Boolean,
    val numThreads: Int,
    val customPromptInstructions: String = ""
)

/**
 * Orchestrates strict sequential memory lifecycle:
 * Stage 1 (Whisper load -> transcribe -> free) MUST finish completely before
 * Stage 2 (Llama load -> GBNF JSON -> free) begins, preventing OOM on mobile devices.
 */
class VoiceCommandPipeline(
    private val transcriber: SpeechTranscriber = WhisperEngine(),
    private val extractor: TaskSchemaExtractor = SchemaParserEngine(),
    private val clock: () -> LocalDateTime = { LocalDateTime.now() }
) {
    private val executionMutex = Mutex()

    private val _state = MutableStateFlow<VoicePipelineState>(VoicePipelineState.Idle)
    val state: StateFlow<VoicePipelineState> = _state.asStateFlow()

    fun setListening() {
        _state.value = VoicePipelineState.Listening
    }

    fun setError(message: String, recoverableTranscript: String? = null) {
        _state.value = VoicePipelineState.Error(message, recoverableTranscript)
    }

    fun reset() {
        _state.value = VoicePipelineState.Idle
    }

    /**
     * Runs Stage 1 (Whisper) followed strictly sequentially by Stage 2 (Qwen2.5).
     */
    suspend fun processAudio(
        audioData: FloatArray,
        config: VoicePipelineConfig
    ) {
        executionMutex.withLock {
            try {
                _state.value = VoicePipelineState.Transcribing

                val transcriptResult = transcriber.transcribe(
                    modelPath = config.whisperModelPath,
                    audioData = audioData,
                    hinglishBoostEnabled = config.hinglishBoostEnabled,
                    numThreads = config.numThreads
                )
                val transcript = transcriptResult.getOrElse { error ->
                    _state.value = VoicePipelineState.Error(
                        message = error.message ?: "Failed to transcribe audio."
                    )
                    return
                }

                runExtractionStage(transcript, config)
            } catch (ce: CancellationException) {
                _state.value = VoicePipelineState.Idle
                throw ce
            } catch (e: Exception) {
                _state.value = VoicePipelineState.Error(e.message ?: "Voice processing failed.")
            }
        }
    }

    /**
     * Re-runs ONLY Stage 2 (Qwen2.5) when the user edits the raw transcript in the review sheet.
     */
    suspend fun reExtractFromTranscript(
        transcript: String,
        config: VoicePipelineConfig
    ) {
        executionMutex.withLock {
            try {
                runExtractionStage(transcript.trim(), config)
            } catch (ce: CancellationException) {
                _state.value = VoicePipelineState.Idle
                throw ce
            } catch (e: Exception) {
                _state.value = VoicePipelineState.Error(
                    message = e.message ?: "Failed to re-parse transcript.",
                    recoverableTranscript = transcript
                )
            }
        }
    }

    private suspend fun runExtractionStage(
        transcript: String,
        config: VoicePipelineConfig
    ) {
        _state.value = VoicePipelineState.ExtractingTasks(transcript)

        val extractResult = extractor.extractTasks(
            modelPath = config.llmModelPath,
            transcript = transcript,
            now = clock(),
            defaultDateStr = config.defaultDateStr,
            defaultPriority = config.defaultPriority,
            allowedCategories = config.allowedCategories,
            autoAssignCategory = config.autoAssignCategory,
            numThreads = config.numThreads,
            customPromptInstructions = config.customPromptInstructions
        )

        val tasks = extractResult.getOrElse { error ->
            _state.value = VoicePipelineState.Error(
                message = error.message ?: "Could not extract tasks from transcript.",
                recoverableTranscript = transcript
            )
            return
        }

        _state.value = VoicePipelineState.ReviewReady(transcript, tasks)
    }

    fun cancelActiveInference() {
        transcriber.cancel()
        extractor.cancel()
        if (_state.value is VoicePipelineState.Listening ||
            _state.value is VoicePipelineState.Transcribing ||
            _state.value is VoicePipelineState.ExtractingTasks
        ) {
            _state.value = VoicePipelineState.Idle
        }
    }
}
