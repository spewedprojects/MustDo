/*
 * MustDO
 * Copyright (C) 2026 spewedprojects <rkharat98@live.com>
 */

package com.gratus.mytodo

import com.gratus.mytodo.ai.audio.AudioPcmConverter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioPcmConverterTest {

    @Test
    fun pcm16ToFloat_normalizesBoundaryValues() {
        val pcm = shortArrayOf(Short.MIN_VALUE, -16384, 0, 16384, Short.MAX_VALUE)
        val floats = AudioPcmConverter.pcm16ToFloat(pcm)

        assertEquals(5, floats.size)
        assertEquals(-1.0f, floats[0], 0.0001f)
        assertEquals(-0.5f, floats[1], 0.0001f)
        assertEquals(0.0f, floats[2], 0.0001f)
        assertEquals(0.5f, floats[3], 0.0001f)
        assertTrue(floats[4] in 0.999f..1.0f)
    }

    @Test
    fun pcm16ToFloat_respectsCountParameter() {
        val pcm = shortArrayOf(1000, 2000, 3000, 4000)
        val floats = AudioPcmConverter.pcm16ToFloat(pcm, count = 2)
        assertEquals(2, floats.size)
    }

    @Test
    fun silenceDetection_flagsShortOrQuietAudio() {
        assertTrue(AudioPcmConverter.isSilentOrTooShort(durationMs = 200L, peakRms = 0.2f))
        assertTrue(AudioPcmConverter.isSilentOrTooShort(durationMs = 2000L, peakRms = 0.001f))
        assertFalse(AudioPcmConverter.isSilentOrTooShort(durationMs = 1500L, peakRms = 0.05f))
    }

    @Test
    fun computeRms_returnsZeroForSilenceAndPositiveForTone() {
        val silence = ShortArray(256) { 0 }
        assertEquals(0.0f, AudioPcmConverter.computeRms(silence), 0.00001f)

        val tone = ShortArray(256) { if (it % 2 == 0) 10000 else -10000 }
        val rms = AudioPcmConverter.computeRms(tone)
        assertTrue(rms > 0.25f && rms < 0.35f)
    }
}
