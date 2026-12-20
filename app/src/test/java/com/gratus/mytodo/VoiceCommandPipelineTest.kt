/*
 * MustDO
 * Copyright (C) 2026 spewedprojects <rkharat98@live.com>
 */

package com.gratus.mytodo

import com.gratus.mytodo.ai.engine.SpeechTranscriber
import com.gratus.mytodo.ai.engine.TaskSchemaExtractor
import com.gratus.mytodo.ai.engine.VoiceTaskDraft
import com.gratus.mytodo.ai.pipeline.VoiceCommandPipeline
import com.gratus.mytodo.ai.pipeline.VoicePipelineConfig
import com.gratus.mytodo.ai.pipeline.VoicePipelineState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class VoiceCommandPipelineTest {

    private val testConfig = VoicePipelineConfig(
        whisperModelPath = "/tmp/whisper.bin",
        llmModelPath = "/tmp/qwen.gguf",
        defaultDateStr = "2026-12-20",
        defaultPriority = 1,
        allowedCategories = listOf("Work", "Personal", "Errands"),
        autoAssignCategory = true,
        hinglishBoostEnabled = true,
        numThreads = 4
    )

    @Test
    fun processAudio_runsWhisperStrictlyBeforeLlama() = runTest {
        val events = mutableListOf<String>()
        var whisperActive = false
        var overlapDetected = false

        val fakeWhisper = object : SpeechTranscriber {
            override suspend fun transcribe(
                modelPath: String,
                audioData: FloatArray,
                hinglishBoostEnabled: Boolean,
                numThreads: Int
            ): Result<String> {
                whisperActive = true
                events.add("whisper_start")
                events.add("whisper_end")
                whisperActive = false
                return Result.success("Kal shaam ko gym and buy milk")
            }

            override fun cancel() {}
        }

        val fakeLlama = object : TaskSchemaExtractor {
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
            ): Result<List<VoiceTaskDraft>> {
                if (whisperActive) overlapDetected = true
                events.add("llama_start")
                events.add("llama_end")
                return Result.success(
                    listOf(
                        VoiceTaskDraft(title = "Gym", dateAdded = "2026-12-21", priority = 2, category = "Personal"),
                        VoiceTaskDraft(title = "Buy milk", dateAdded = "2026-12-21", priority = 3, category = "Errands")
                    )
                )
            }

            override fun cancel() {}
        }

        val pipeline = VoiceCommandPipeline(
            transcriber = fakeWhisper,
            extractor = fakeLlama,
            clock = { LocalDateTime.of(2026, 12, 20, 21, 0) }
        )

        pipeline.processAudio(FloatArray(16000) { 0.1f }, testConfig)

        assertTrue(!overlapDetected)
        assertEquals(listOf("whisper_start", "whisper_end", "llama_start", "llama_end"), events)
        val finalState = pipeline.state.value
        assertTrue(finalState is VoicePipelineState.ReviewReady)
        assertEquals(2, (finalState as VoicePipelineState.ReviewReady).tasks.size)
    }

    @Test
    fun processAudio_stopsBeforeLlamaWhenWhisperFails() = runTest {
        var llamaCalled = false

        val failingWhisper = object : SpeechTranscriber {
            override suspend fun transcribe(
                modelPath: String,
                audioData: FloatArray,
                hinglishBoostEnabled: Boolean,
                numThreads: Int
            ): Result<String> = Result.failure(IllegalStateException("No speech detected"))

            override fun cancel() {}
        }

        val fakeLlama = object : TaskSchemaExtractor {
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
            ): Result<List<VoiceTaskDraft>> {
                llamaCalled = true
                return Result.success(emptyList())
            }

            override fun cancel() {}
        }

        val pipeline = VoiceCommandPipeline(transcriber = failingWhisper, extractor = fakeLlama)
        pipeline.processAudio(FloatArray(16000), testConfig)

        assertTrue(!llamaCalled)
        assertTrue(pipeline.state.value is VoicePipelineState.Error)
    }

    @Test
    fun reExtractFromTranscript_runsOnlyLlama() = runTest {
        var whisperCalled = false
        var llamaTranscript = ""
        var capturedCustomInstructions = ""

        val fakeWhisper = object : SpeechTranscriber {
            override suspend fun transcribe(
                modelPath: String,
                audioData: FloatArray,
                hinglishBoostEnabled: Boolean,
                numThreads: Int
            ): Result<String> {
                whisperCalled = true
                return Result.success("unused")
            }

            override fun cancel() {}
        }

        val fakeLlama = object : TaskSchemaExtractor {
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
            ): Result<List<VoiceTaskDraft>> {
                llamaTranscript = transcript
                capturedCustomInstructions = customPromptInstructions
                return Result.success(listOf(VoiceTaskDraft(title = "Call Mom", dateAdded = "2026-12-20")))
            }

            override fun cancel() {}
        }

        val pipeline = VoiceCommandPipeline(transcriber = fakeWhisper, extractor = fakeLlama)
        pipeline.reExtractFromTranscript(
            "Call mom at 8 PM",
            testConfig.copy(customPromptInstructions = "Keep titles concise.")
        )

        assertTrue(!whisperCalled)
        assertEquals("Call mom at 8 PM", llamaTranscript)
        assertEquals("Keep titles concise.", capturedCustomInstructions)
        assertTrue(pipeline.state.value is VoicePipelineState.ReviewReady)
    }
}
