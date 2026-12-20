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

package com.gratus.mytodo.ai.model

import android.content.Context
import android.os.StatFs
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * Specification for a single downloadable offline AI model artifact.
 */
data class ModelSpec(
    val id: String,
    val displayName: String,
    val fileName: String,
    val downloadUrl: String,
    val expectedSizeBytes: Long,
    val minSizeBytes: Long,
    val magicBytes: ByteArray,
    val expectedSha256: String? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ModelSpec) return false
        return id == other.id &&
            fileName == other.fileName &&
            downloadUrl == other.downloadUrl &&
            expectedSizeBytes == other.expectedSizeBytes &&
            minSizeBytes == other.minSizeBytes &&
            magicBytes.contentEquals(other.magicBytes) &&
            expectedSha256 == other.expectedSha256
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + fileName.hashCode()
        result = 31 * result + downloadUrl.hashCode()
        result = 31 * result + expectedSizeBytes.hashCode()
        result = 31 * result + minSizeBytes.hashCode()
        result = 31 * result + magicBytes.contentHashCode()
        result = 31 * result + (expectedSha256?.hashCode() ?: 0)
        return result
    }
}

/**
 * Result of verifying a downloaded model file on disk.
 */
sealed class ModelVerificationResult {
    data object Valid : ModelVerificationResult()
    data class Invalid(val reason: String) : ModelVerificationResult()
}

/**
 * Centralized configuration for all offline AI models.
 * URLs can be swapped directly here (for example, to GitHub Releases assets) without touching downloader code.
 */
object ModelConfig {
    const val MODELS_DIR_NAME = "ai_models"

    /** Minimum free disk space required before starting model downloads (700 MB safety buffer). */
    const val REQUIRED_FREE_SPACE_BYTES = 700L * 1024L * 1024L

    /** Default Whisper initial prompt guiding Indian English and Hinglish decoding into clean Latin script. */
    const val DEFAULT_HINGLISH_PROMPT =
        "Add tasks, buy groceries, kal shaam ko, meeting at 5 PM, parso subah, high priority, reminder."

    /**
     * Whisper Base Multilingual Q5_1 (~59.7 MB).
     * GGML magic header on disk: 0x67676d6c little-endian ("lmgg" -> 6C 6D 67 67).
     */
    val WHISPER_BASE_Q5_1 = ModelSpec(
        id = "whisper_base_q5_1",
        displayName = "Whisper Base (Speech-to-Text)",
        fileName = "ggml-base-q5_1.bin",
        downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base-q5_1.bin",
        expectedSizeBytes = 59_707_625L,
        minSizeBytes = 55L * 1024L * 1024L,
        magicBytes = byteArrayOf(0x6C, 0x6D, 0x67, 0x67),
        expectedSha256 = null
    )

    /**
     * Qwen2.5-0.5B-Instruct Q4_K_M (~491.4 MB).
     * GGUF magic header on disk: ASCII "GGUF" (47 47 55 46).
     */
    val QWEN_2_5_0_5B_Q4_K_M = ModelSpec(
        id = "qwen_2_5_0_5b_q4_k_m",
        displayName = "Qwen2.5 0.5B (Task Parser)",
        fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
        downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
        expectedSizeBytes = 491_400_032L,
        minSizeBytes = 380L * 1024L * 1024L,
        magicBytes = byteArrayOf(0x47, 0x47, 0x55, 0x46),
        expectedSha256 = null
    )

    val ALL_MODELS: List<ModelSpec> = listOf(WHISPER_BASE_Q5_1, QWEN_2_5_0_5B_Q4_K_M)

    val TOTAL_EXPECTED_BYTES: Long = ALL_MODELS.sumOf { it.expectedSizeBytes }

    fun getModelsDir(context: Context): File = File(context.filesDir, MODELS_DIR_NAME)

    fun getModelFile(context: Context, spec: ModelSpec): File = File(getModelsDir(context), spec.fileName)

    fun getPartFile(context: Context, spec: ModelSpec): File = File(getModelsDir(context), "${spec.fileName}.part")

    fun getTmpFile(context: Context, spec: ModelSpec): File = File(getModelsDir(context), "${spec.fileName}.tmp")

    fun isModelReady(context: Context, spec: ModelSpec): Boolean =
        verifyModelFile(getModelFile(context, spec), spec) is ModelVerificationResult.Valid

    fun areAllModelsReady(context: Context): Boolean = ALL_MODELS.all { isModelReady(context, it) }

    fun getInstalledDiskUsageBytes(context: Context): Long {
        val dir = getModelsDir(context)
        if (!dir.exists()) return 0L
        return dir.listFiles()?.sumOf { file -> if (file.isFile) file.length() else 0L } ?: 0L
    }

    fun getAvailableDiskSpaceBytes(context: Context): Long {
        val stat = StatFs(context.filesDir.absolutePath)
        return stat.availableBlocksLong * stat.blockSizeLong
    }

    fun hasEnoughDiskSpace(context: Context, requiredBytes: Long = REQUIRED_FREE_SPACE_BYTES): Boolean {
        val alreadyOnDisk = getInstalledDiskUsageBytes(context)
        val remainingNeeded = (requiredBytes - alreadyOnDisk).coerceAtLeast(100L * 1024L * 1024L)
        return getAvailableDiskSpaceBytes(context) >= remainingNeeded
    }

    /**
     * Validates a file against [spec] size bounds, magic header bytes, and optional SHA-256 digest.
     */
    fun verifyModelFile(file: File, spec: ModelSpec): ModelVerificationResult {
        if (!file.exists() || !file.isFile) {
            return ModelVerificationResult.Invalid("File not found")
        }
        val length = file.length()
        if (length < spec.minSizeBytes) {
            return ModelVerificationResult.Invalid(
                "File too small (${formatMb(length)} < ${formatMb(spec.minSizeBytes)})"
            )
        }
        if (spec.magicBytes.isNotEmpty()) {
            val header = ByteArray(spec.magicBytes.size)
            val read = try {
                FileInputStream(file).use { input -> input.read(header) }
            } catch (e: Exception) {
                return ModelVerificationResult.Invalid("Could not read file header: ${e.message}")
            }
            if (read != spec.magicBytes.size || !header.contentEquals(spec.magicBytes)) {
                return ModelVerificationResult.Invalid("Invalid model file header")
            }
        }
        val expectedHash = spec.expectedSha256?.trim()?.lowercase()
        if (!expectedHash.isNullOrEmpty()) {
            val actualHash = try {
                computeSha256(file)
            } catch (e: Exception) {
                return ModelVerificationResult.Invalid("Checksum calculation failed: ${e.message}")
            }
            if (actualHash != expectedHash) {
                return ModelVerificationResult.Invalid("SHA-256 mismatch")
            }
        }
        return ModelVerificationResult.Valid
    }

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun formatMb(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(java.util.Locale.US, "%.1f MB", mb)
    }
}
