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

import com.gratus.mytodo.ai.model.ModelConfig
import com.gratus.mytodo.ai.nativebridge.WhisperNativeBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Abstraction for Stage 1 speech-to-text transcription (allows clean unit testing of the pipeline).
 */
interface SpeechTranscriber {
    suspend fun transcribe(
        modelPath: String,
        audioData: FloatArray,
        hinglishBoostEnabled: Boolean,
        numThreads: Int
    ): Result<String>

    fun cancel()
}

/**
 * Thread-count resolver tuned for mobile big.LITTLE ARM cores.
 */
object InferenceThreadResolver {
    fun resolve(configuredThreads: Int): Int {
        if (configuredThreads > 0) return configuredThreads.coerceIn(1, 8)
        val cores = Runtime.getRuntime().availableProcessors()
        return when {
            cores >= 8 -> 4
            cores >= 4 -> 4
            else -> maxOf(1, cores)
        }
    }
}

/**
 * Offline whisper.cpp engine configured to transcribe English, Indian English,
 * and Hinglish voice commands into clean Latin script.
 */
class WhisperEngine : SpeechTranscriber {
    override suspend fun transcribe(
        modelPath: String,
        audioData: FloatArray,
        hinglishBoostEnabled: Boolean,
        numThreads: Int
    ): Result<String> = withContext(Dispatchers.Default) {
        try {
            val resolvedThreads = InferenceThreadResolver.resolve(numThreads)
            val initialPrompt = if (hinglishBoostEnabled) ModelConfig.DEFAULT_HINGLISH_PROMPT else ""
            val transcript = WhisperNativeBridge.transcribe(
                modelPath = modelPath,
                audioData = audioData,
                language = "en",
                initialPrompt = initialPrompt,
                numThreads = resolvedThreads
            )
            when {
                transcript == null -> Result.failure(IllegalStateException("Transcription failed or was cancelled."))
                transcript.isBlank() -> Result.failure(IllegalStateException("No speech detected. Please try speaking clearly."))
                else -> Result.success(transcript.trim())
            }
        } catch (e: UnsatisfiedLinkError) {
            Result.failure(IllegalStateException("Native speech engine unavailable on this device ABI.", e))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override fun cancel() {
        try {
            WhisperNativeBridge.cancel()
        } catch (_: UnsatisfiedLinkError) {
            // Library not loaded yet; nothing to cancel
        }
    }
}
