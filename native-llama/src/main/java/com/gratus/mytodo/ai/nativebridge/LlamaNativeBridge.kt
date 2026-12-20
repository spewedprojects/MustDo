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
 * Isolated JNI wrapper around llama.cpp.
 * Runs GBNF grammar-constrained JSON generation and guarantees all native memory is freed before returning.
 */
object LlamaNativeBridge {
    init {
        System.loadLibrary("llama_jni")
    }

    /**
     * Loads the GGUF model, runs grammar-constrained generation, and frees context & model before returning.
     *
     * @return Generated JSON string, or null on error/cancellation.
     */
    fun generateConstrainedJson(
        modelPath: String,
        prompt: String,
        gbnfGrammar: String,
        nCtx: Int = 2048,
        numThreads: Int = 4,
        maxTokens: Int = 768
    ): String? {
        val resultBytes = nativeGenerateConstrainedJson(
            modelPathBytes = modelPath.toByteArray(Charsets.UTF_8),
            promptBytes = prompt.toByteArray(Charsets.UTF_8),
            gbnfGrammarBytes = gbnfGrammar.toByteArray(Charsets.UTF_8),
            nCtx = nCtx,
            numThreads = numThreads,
            maxTokens = maxTokens
        )
        return resultBytes?.toString(Charsets.UTF_8)
    }

    /**
     * Requests cooperative abort of any running native generation.
     */
    fun cancel() {
        nativeCancel()
    }

    private external fun nativeGenerateConstrainedJson(
        modelPathBytes: ByteArray,
        promptBytes: ByteArray,
        gbnfGrammarBytes: ByteArray,
        nCtx: Int,
        numThreads: Int,
        maxTokens: Int
    ): ByteArray?

    private external fun nativeCancel()
}
