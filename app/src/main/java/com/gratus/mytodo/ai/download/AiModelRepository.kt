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

package com.gratus.mytodo.ai.download

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.gratus.mytodo.ai.model.ModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * UI-observable state for offline AI model availability and download progress.
 */
data class ModelDownloadState(
    val downloading: Boolean = false,
    val progressPercent: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = ModelConfig.TOTAL_EXPECTED_BYTES,
    val statusMessage: String = "Not installed",
    val error: String? = null,
    val whisperReady: Boolean = false,
    val llmReady: Boolean = false,
    val ready: Boolean = false,
    val hasPartialDownload: Boolean = false,
    val diskUsageBytes: Long = 0L
)

/**
 * Coordinates WorkManager downloads, local disk verification, and model deletion.
 */
class AiModelRepository(
    context: Context,
    private val scope: CoroutineScope
) {
    private val appContext = context.applicationContext
    private val workManager = WorkManager.getInstance(appContext)

    private val _downloadState = MutableStateFlow(computeDiskState())
    val downloadState: StateFlow<ModelDownloadState> = _downloadState.asStateFlow()

    private var observerJob: Job? = null

    init {
        observeDownloadWork()
    }

    private fun observeDownloadWork() {
        observerJob?.cancel()
        observerJob = scope.launch {
            workManager
                .getWorkInfosForUniqueWorkFlow(ModelDownloadWorker.UNIQUE_WORK_NAME)
                .collect { workInfos ->
                    val info = workInfos.firstOrNull()
                    if (info == null) {
                        _downloadState.value = computeDiskState()
                        return@collect
                    }

                    when (info.state) {
                        WorkInfo.State.ENQUEUED,
                        WorkInfo.State.BLOCKED -> {
                            val disk = computeDiskState()
                            _downloadState.value = disk.copy(
                                downloading = true,
                                error = null,
                                statusMessage = "Waiting for network connection..."
                            )
                        }

                        WorkInfo.State.RUNNING -> {
                            val progress = info.progress
                            val disk = computeDiskState()
                            val downloaded = progress.getLong(
                                ModelDownloadWorker.KEY_DOWNLOADED_BYTES,
                                disk.diskUsageBytes
                            )
                            val total = progress.getLong(
                                ModelDownloadWorker.KEY_TOTAL_BYTES,
                                ModelConfig.TOTAL_EXPECTED_BYTES
                            )
                            val percent = progress.getInt(
                                ModelDownloadWorker.KEY_PROGRESS_PERCENT,
                                if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
                            )
                            val status = progress.getString(ModelDownloadWorker.KEY_STATUS_MESSAGE)
                                ?: "Downloading offline AI models..."
                            _downloadState.value = disk.copy(
                                downloading = true,
                                progressPercent = percent,
                                downloadedBytes = downloaded,
                                totalBytes = total,
                                statusMessage = status,
                                error = null
                            )
                        }

                        WorkInfo.State.SUCCEEDED -> {
                            _downloadState.value = computeDiskState()
                        }

                        WorkInfo.State.FAILED -> {
                            val errorMsg = info.outputData.getString(ModelDownloadWorker.KEY_ERROR_MESSAGE)
                                ?: "Download failed. Tap Retry to resume."
                            _downloadState.value = computeDiskState().copy(
                                downloading = false,
                                error = errorMsg,
                                statusMessage = "Download paused"
                            )
                        }

                        WorkInfo.State.CANCELLED -> {
                            _downloadState.value = computeDiskState().copy(
                                downloading = false,
                                error = null,
                                statusMessage = if (hasAnyPartFile()) "Download paused" else "Not installed"
                            )
                        }
                    }
                }
        }
    }

    /**
     * Starts or resumes downloading both offline AI models via WorkManager foreground service.
     */
    fun startOrResumeDownload() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniqueWork(
            ModelDownloadWorker.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    /**
     * Cancels any active or queued model download while preserving partial files for resume.
     */
    fun cancelDownload() {
        workManager.cancelUniqueWork(ModelDownloadWorker.UNIQUE_WORK_NAME)
    }

    /**
     * Cancels active downloads and deletes all model artifacts, partial files, and temporary files.
     */
    fun deleteAllModels() {
        workManager.cancelUniqueWork(ModelDownloadWorker.UNIQUE_WORK_NAME)
        scope.launch(Dispatchers.IO) {
            val dir = ModelConfig.getModelsDir(appContext)
            if (dir.exists()) {
                dir.deleteRecursively()
            }
            _downloadState.value = computeDiskState()
        }
    }

    /**
     * Re-verifies models on disk and updates [downloadState].
     */
    fun refreshModelStatus() {
        scope.launch(Dispatchers.IO) {
            if (!_downloadState.value.downloading) {
                _downloadState.value = computeDiskState()
            }
        }
    }

    private fun hasAnyPartFile(): Boolean =
        ModelConfig.ALL_MODELS.any { ModelConfig.getPartFile(appContext, it).exists() }

    private fun computeDiskState(): ModelDownloadState {
        val whisperReady = ModelConfig.isModelReady(appContext, ModelConfig.WHISPER_BASE_Q5_1)
        val llmReady = ModelConfig.isModelReady(appContext, ModelConfig.QWEN_2_5_0_5B_Q4_K_M)
        val allReady = whisperReady && llmReady
        val usage = ModelConfig.getInstalledDiskUsageBytes(appContext)
        val partial = !allReady && (hasAnyPartFile() || whisperReady || llmReady)
        val total = ModelConfig.TOTAL_EXPECTED_BYTES
        val percent = when {
            allReady -> 100
            total > 0L -> ((usage * 100L) / total).toInt().coerceIn(0, 99)
            else -> 0
        }
        val status = when {
            allReady -> "Ready (~${ModelConfig.formatMb(usage)} on device)"
            partial -> "Partially downloaded (${ModelConfig.formatMb(usage)})"
            else -> "Not installed (~550 MB required)"
        }
        return ModelDownloadState(
            downloading = false,
            progressPercent = percent,
            downloadedBytes = if (allReady) total else usage.coerceAtMost(total),
            totalBytes = total,
            statusMessage = status,
            error = null,
            whisperReady = whisperReady,
            llmReady = llmReady,
            ready = allReady,
            hasPartialDownload = partial,
            diskUsageBytes = usage
        )
    }

    fun release() {
        observerJob?.cancel()
        observerJob = null
    }
}
