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

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Outcome returned after stopping a voice recording session.
 */
sealed class VoiceCaptureResult {
    data class Success(val pcmFloat: FloatArray, val durationMs: Long) : VoiceCaptureResult() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Success) return false
            return durationMs == other.durationMs && pcmFloat.contentEquals(other.pcmFloat)
        }

        override fun hashCode(): Int {
            var result = pcmFloat.contentHashCode()
            result = 31 * result + durationMs.hashCode()
            return result
        }
    }

    data object SilentAudio : VoiceCaptureResult()
    data class Error(val message: String) : VoiceCaptureResult()
}

/**
 * Manages 16 kHz Mono PCM_16BIT recording via AudioRecord for whisper.cpp consumption.
 * Exposes smoothed real-time amplitude and elapsed recording duration via StateFlows.
 */
class VoiceRecorderManager(
    private val scope: CoroutineScope
) {
    private val _amplitudeFlow = MutableStateFlow(0f)
    val amplitudeFlow: StateFlow<Float> = _amplitudeFlow.asStateFlow()

    private val _elapsedMsFlow = MutableStateFlow(0L)
    val elapsedMsFlow: StateFlow<Long> = _elapsedMsFlow.asStateFlow()

    private val _isRecordingFlow = MutableStateFlow(false)
    val isRecordingFlow: StateFlow<Boolean> = _isRecordingFlow.asStateFlow()

    private var recordJob: Job? = null
    private var activeRecorder: AudioRecord? = null

    @Volatile
    private var stopRequested = false

    @Volatile
    private var discardRequested = false

    /**
     * Begins capturing microphone audio into a bounded in-memory 16 kHz PCM buffer (max 60s).
     * Caller must verify RECORD_AUDIO permission before calling.
     *
     * @param onAutoLimitReached Optional callback fired when recording hits max duration (60s).
     */
    @SuppressLint("MissingPermission")
    fun startRecording(onMaxDurationReached: ((VoiceCaptureResult) -> Unit)? = null): Boolean {
        if (_isRecordingFlow.value) return false

        stopRequested = false
        discardRequested = false
        _amplitudeFlow.value = 0f
        _elapsedMsFlow.value = 0L

        val minBufSize = AudioRecord.getMinBufferSize(
            AudioPcmConverter.SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufSize <= 0) {
            Log.e(TAG, "Invalid AudioRecord buffer size: $minBufSize")
            return false
        }
        val bufferSize = maxOf(minBufSize * 2, CHUNK_SAMPLES * 2)

        val recorder = createRecorder(bufferSize) ?: return false
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            Log.e(TAG, "AudioRecord failed to initialize")
            return false
        }

        try {
            recorder.startRecording()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start recording: ${e.message}", e)
            recorder.release()
            return false
        }

        activeRecorder = recorder
        _isRecordingFlow.value = true

        recordJob = scope.launch(Dispatchers.IO) {
            val captured = ShortArray(AudioPcmConverter.MAX_SAMPLES)
            var totalSamples = 0
            val chunk = ShortArray(CHUNK_SAMPLES)
            var peakRms = 0f
            var smoothedAmp = 0f
            val startTimeMs = System.currentTimeMillis()
            var hitMaxDuration = false

            try {
                while (isActive && !stopRequested && !discardRequested) {
                    val read = recorder.read(chunk, 0, chunk.size)
                    if (read > 0) {
                        val remaining = captured.size - totalSamples
                        val toCopy = minOf(read, remaining)
                        System.arraycopy(chunk, 0, captured, totalSamples, toCopy)
                        totalSamples += toCopy

                        val rms = AudioPcmConverter.computeRms(chunk, read)
                        if (rms > peakRms) peakRms = rms
                        val visual = AudioPcmConverter.rmsToVisualLevel(rms)
                        smoothedAmp = smoothedAmp * 0.65f + visual * 0.35f
                        _amplitudeFlow.value = smoothedAmp
                        _elapsedMsFlow.value = (totalSamples * 1000L) / AudioPcmConverter.SAMPLE_RATE_HZ

                        if (totalSamples >= captured.size) {
                            hitMaxDuration = true
                            break
                        }
                    } else if (read < 0) {
                        Log.w(TAG, "AudioRecord.read returned error code: $read")
                        break
                    }
                }
            } finally {
                safelyReleaseRecorder(recorder)
                activeRecorder = null
                _isRecordingFlow.value = false
                _amplitudeFlow.value = 0f
            }

            if (hitMaxDuration && !stopRequested && !discardRequested) {
                val durationMs = (totalSamples * 1000L) / AudioPcmConverter.SAMPLE_RATE_HZ
                val result = buildResult(captured, totalSamples, durationMs, peakRms)
                lastCompletedResult = result
                withContext(Dispatchers.Main) {
                    onMaxDurationReached?.invoke(result)
                }
            } else {
                val durationMs = maxOf(
                    (totalSamples * 1000L) / AudioPcmConverter.SAMPLE_RATE_HZ,
                    System.currentTimeMillis() - startTimeMs
                )
                lastCompletedResult = if (discardRequested) {
                    VoiceCaptureResult.SilentAudio
                } else {
                    buildResult(captured, totalSamples, durationMs, peakRms)
                }
            }
        }
        return true
    }

    @Volatile
    private var lastCompletedResult: VoiceCaptureResult = VoiceCaptureResult.SilentAudio

    /**
     * Stops recording cleanly and returns normalized PCM float samples ready for whisper.cpp.
     */
    suspend fun stopRecording(): VoiceCaptureResult {
        val job = recordJob ?: return lastCompletedResult
        stopRequested = true
        job.join()
        recordJob = null
        return lastCompletedResult
    }

    /**
     * Aborts and discards any active recording without returning audio samples.
     */
    fun cancelRecording() {
        discardRequested = true
        stopRequested = true
        recordJob?.cancel()
        recordJob = null
        activeRecorder?.let { safelyReleaseRecorder(it) }
        activeRecorder = null
        _isRecordingFlow.value = false
        _amplitudeFlow.value = 0f
        _elapsedMsFlow.value = 0L
    }

    @SuppressLint("MissingPermission")
    private fun createRecorder(bufferSize: Int): AudioRecord? {
        val sources = listOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)
        for (source in sources) {
            try {
                val candidate = AudioRecord(
                    source,
                    AudioPcmConverter.SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
                if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                    return candidate
                }
                candidate.release()
            } catch (e: Exception) {
                Log.w(TAG, "AudioRecord source $source failed: ${e.message}")
            }
        }
        return null
    }

    private fun buildResult(
        captured: ShortArray,
        totalSamples: Int,
        durationMs: Long,
        peakRms: Float
    ): VoiceCaptureResult {
        val actualDurationMs = (totalSamples * 1000L) / AudioPcmConverter.SAMPLE_RATE_HZ
        if (totalSamples == 0 || AudioPcmConverter.isSilentOrTooShort(actualDurationMs, peakRms)) {
            return VoiceCaptureResult.SilentAudio
        }
        val floatPcm = AudioPcmConverter.pcm16ToFloat(captured, totalSamples)
        return VoiceCaptureResult.Success(floatPcm, maxOf(actualDurationMs, durationMs.coerceAtMost(60_000L)))
    }

    private fun safelyReleaseRecorder(recorder: AudioRecord) {
        try {
            if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                recorder.stop()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping AudioRecord: ${e.message}")
        } finally {
            try {
                recorder.release()
            } catch (e: Exception) {
                Log.w(TAG, "Error releasing AudioRecord: ${e.message}")
            }
        }
    }

    companion object {
        private const val TAG = "VoiceRecorderManager"
        private const val CHUNK_SAMPLES = 1024
    }
}
