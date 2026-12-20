/*
 * MustDO
 * Copyright (C) 2026 spewedprojects <rkharat98@live.com>
 */

package com.gratus.mytodo

import com.gratus.mytodo.ai.model.ModelConfig
import com.gratus.mytodo.ai.model.ModelSpec
import com.gratus.mytodo.ai.model.ModelVerificationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.FileOutputStream

class ModelConfigVerificationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun verifyModelFile_rejectsMissingFile() {
        val missing = tempFolder.root.resolve("missing.bin")
        val spec = testSpec(magic = byteArrayOf(0x6C, 0x6D, 0x67, 0x67), minBytes = 8L)
        val result = ModelConfig.verifyModelFile(missing, spec)
        assertTrue(result is ModelVerificationResult.Invalid)
    }

    @Test
    fun verifyModelFile_rejectsTooSmallFile() {
        val file = tempFolder.newFile("tiny.bin")
        file.writeBytes(byteArrayOf(0x6C, 0x6D, 0x67, 0x67, 0x00))
        val spec = testSpec(magic = byteArrayOf(0x6C, 0x6D, 0x67, 0x67), minBytes = 16L)
        val result = ModelConfig.verifyModelFile(file, spec)
        assertTrue(result is ModelVerificationResult.Invalid)
    }

    @Test
    fun verifyModelFile_rejectsWrongMagicHeader() {
        val file = tempFolder.newFile("bad_header.gguf")
        file.writeBytes("NOPE_1234567890".toByteArray())
        val spec = testSpec(magic = ModelConfig.QWEN_2_5_0_5B_Q4_K_M.magicBytes, minBytes = 8L)
        val result = ModelConfig.verifyModelFile(file, spec)
        assertTrue(result is ModelVerificationResult.Invalid)
    }

    @Test
    fun verifyModelFile_acceptsValidGgmlHeaderAndSha256() {
        val file = tempFolder.newFile("valid_whisper.bin")
        val payload = byteArrayOf(0x6C, 0x6D, 0x67, 0x67) + ByteArray(64) { 7 }
        FileOutputStream(file).use { it.write(payload) }
        val expectedHash = ModelConfig.computeSha256(file)
        val spec = testSpec(
            magic = ModelConfig.WHISPER_BASE_Q5_1.magicBytes,
            minBytes = 32L,
            sha256 = expectedHash
        )
        assertEquals(ModelVerificationResult.Valid, ModelConfig.verifyModelFile(file, spec))
    }

    @Test
    fun verifyModelFile_rejectsSha256Mismatch() {
        val file = tempFolder.newFile("tampered.gguf")
        file.writeBytes(byteArrayOf(0x47, 0x47, 0x55, 0x46) + ByteArray(32) { 1 })
        val spec = testSpec(
            magic = ModelConfig.QWEN_2_5_0_5B_Q4_K_M.magicBytes,
            minBytes = 16L,
            sha256 = "0".repeat(64)
        )
        assertTrue(ModelConfig.verifyModelFile(file, spec) is ModelVerificationResult.Invalid)
    }

    @Test
    fun modelConfig_containsValidPublicResolveUrls() {
        assertTrue(ModelConfig.WHISPER_BASE_Q5_1.downloadUrl.startsWith("https://huggingface.co/"))
        assertTrue(ModelConfig.WHISPER_BASE_Q5_1.downloadUrl.contains("/resolve/main/ggml-base-q5_1.bin"))
        assertTrue(ModelConfig.QWEN_2_5_0_5B_Q4_K_M.downloadUrl.startsWith("https://huggingface.co/"))
        assertTrue(ModelConfig.QWEN_2_5_0_5B_Q4_K_M.downloadUrl.contains("/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf"))
    }

    private fun testSpec(magic: ByteArray, minBytes: Long, sha256: String? = null) = ModelSpec(
        id = "test",
        displayName = "Test Model",
        fileName = "test.bin",
        downloadUrl = "https://example.com/test.bin",
        expectedSizeBytes = 100L,
        minSizeBytes = minBytes,
        magicBytes = magic,
        expectedSha256 = sha256
    )
}
