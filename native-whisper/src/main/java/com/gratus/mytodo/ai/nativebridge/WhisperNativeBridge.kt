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

package com.gratus.mytodo.ai.nativebridge

/**
 * Isolated JNI wrapper around whisper.cpp.
 * Executes single-shot transcription and immediately frees all native model memory before returning.
 */
object WhisperNativeBridge {
    init {
        System.loadLibrary("whisper_jni")
    }

    /**
     * Loads the Whisper GGML model, transcribes 16 kHz mono PCM floats in [-1.0f, 1.0f],
     * and guarantees whisper_free() before returning.
     *
     * @return Transcribed text, or null on error/cancellation.
     */
    fun transcribe(
        modelPath: String,
        audioData: FloatArray,
        language: String = "en",
        initialPrompt: String = "",
        numThreads: Int = 4
    ): String? {
        val resultBytes = nativeTranscribe(
            modelPathBytes = modelPath.toByteArray(Charsets.UTF_8),
            audioData = audioData,
            languageBytes = language.toByteArray(Charsets.UTF_8),
            initialPromptBytes = initialPrompt.toByteArray(Charsets.UTF_8),
            numThreads = numThreads
        )
        return resultBytes?.toString(Charsets.UTF_8)
    }

    /**
     * Requests cooperative abort of any running native transcription.
     */
    fun cancel() {
        nativeCancel()
    }

    private external fun nativeTranscribe(
        modelPathBytes: ByteArray,
        audioData: FloatArray,
        languageBytes: ByteArray,
        initialPromptBytes: ByteArray,
        numThreads: Int
    ): ByteArray?

    private external fun nativeCancel()
}
