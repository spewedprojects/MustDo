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

package com.gratus.mytodo.ai.audio

import kotlin.math.sqrt

/**
 * Pure Kotlin helpers for converting 16-bit PCM samples to Whisper's normalized float format
 * and evaluating audio energy / silence thresholds.
 */
object AudioPcmConverter {
    const val SAMPLE_RATE_HZ = 16_000
    const val MAX_DURATION_SECONDS = 60
    const val MAX_SAMPLES = SAMPLE_RATE_HZ * MAX_DURATION_SECONDS
    const val MIN_DURATION_MS = 400L

    /** Minimum peak RMS amplitude required to treat audio as containing speech. */
    const val SILENCE_RMS_THRESHOLD = 0.008f

    /**
     * Converts signed 16-bit PCM samples into normalized floats in [-1.0f, 1.0f].
     */
    fun pcm16ToFloat(pcm: ShortArray, count: Int = pcm.size): FloatArray {
        val safeCount = count.coerceIn(0, pcm.size)
        val out = FloatArray(safeCount)
        for (i in 0 until safeCount) {
            out[i] = (pcm[i] / 32768.0f).coerceIn(-1.0f, 1.0f)
        }
        return out
    }

    /**
     * Computes root-mean-square amplitude in [0.0f, 1.0f] for a 16-bit PCM chunk.
     */
    fun computeRms(pcm: ShortArray, count: Int = pcm.size): Float {
        val safeCount = count.coerceIn(0, pcm.size)
        if (safeCount == 0) return 0f
        var sumSquares = 0.0
        for (i in 0 until safeCount) {
            val norm = pcm[i] / 32768.0
            sumSquares += norm * norm
        }
        return sqrt(sumSquares / safeCount).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Normalizes raw RMS into a lively [0f, 1f] display level suitable for waveform bars.
     */
    fun rmsToVisualLevel(rms: Float): Float {
        if (rms <= 0.001f) return 0f
        return (rms * 5.5f).coerceIn(0f, 1f)
    }

    /**
     * Returns true when audio is too short or contains no meaningful speech energy.
     */
    fun isSilentOrTooShort(
        durationMs: Long,
        peakRms: Float,
        minDurationMs: Long = MIN_DURATION_MS,
        rmsThreshold: Float = SILENCE_RMS_THRESHOLD
    ): Boolean = durationMs < minDurationMs || peakRms < rmsThreshold
}
