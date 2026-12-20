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

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.gratus.mytodo.MainActivity
import com.gratus.mytodo.R
import com.gratus.mytodo.ai.model.ModelConfig
import com.gratus.mytodo.ai.model.ModelSpec
import com.gratus.mytodo.ai.model.ModelVerificationResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * WorkManager Foreground CoroutineWorker that downloads Whisper and Qwen2.5 models
 * with HTTP Range/Resume support (.part -> verify -> .tmp -> atomic rename).
 */
class ModelDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        ensureNotificationChannel()

        val modelsDir = ModelConfig.getModelsDir(applicationContext)
        if (!modelsDir.exists() && !modelsDir.mkdirs()) {
            return@withContext failure("Unable to create model storage directory.")
        }

        val modelsToVerify = ModelConfig.ALL_MODELS
        val alreadyReady = modelsToVerify.all { ModelConfig.isModelReady(applicationContext, it) }
        if (alreadyReady) {
            return@withContext Result.success(
                workDataOf(
                    KEY_PROGRESS_PERCENT to 100,
                    KEY_DOWNLOADED_BYTES to ModelConfig.TOTAL_EXPECTED_BYTES,
                    KEY_TOTAL_BYTES to ModelConfig.TOTAL_EXPECTED_BYTES,
                    KEY_STATUS_MESSAGE to "Models ready"
                )
            )
        }

        if (!ModelConfig.hasEnoughDiskSpace(applicationContext)) {
            val available = ModelConfig.formatMb(ModelConfig.getAvailableDiskSpaceBytes(applicationContext))
            return@withContext failure("Not enough free storage ($available available). Need at least 700 MB.")
        }

        // Compute baseline bytes from already-complete models
        val totalExpectedBytes = modelsToVerify.sumOf { it.expectedSizeBytes }
        var completedBytesBeforeCurrent = 0L

        try {
            updateForegroundAndProgress(
                downloadedBytes = 0L,
                totalBytes = totalExpectedBytes,
                statusMessage = "Preparing offline AI download..."
            )

            for (spec in modelsToVerify) {
                if (isStopped) {
                    throw CancellationException("Download cancelled")
                }

                val targetFile = ModelConfig.getModelFile(applicationContext, spec)
                if (ModelConfig.verifyModelFile(targetFile, spec) is ModelVerificationResult.Valid) {
                    completedBytesBeforeCurrent += spec.expectedSizeBytes
                    updateForegroundAndProgress(
                        downloadedBytes = completedBytesBeforeCurrent,
                        totalBytes = totalExpectedBytes,
                        statusMessage = "${spec.displayName} verified"
                    )
                    continue
                }

                downloadAndVerifyModel(
                    spec = spec,
                    completedBytesBeforeCurrent = completedBytesBeforeCurrent,
                    totalExpectedBytes = totalExpectedBytes
                )
                completedBytesBeforeCurrent += spec.expectedSizeBytes
            }

            updateForegroundAndProgress(
                downloadedBytes = totalExpectedBytes,
                totalBytes = totalExpectedBytes,
                statusMessage = "Offline AI models ready"
            )

            Result.success(
                workDataOf(
                    KEY_PROGRESS_PERCENT to 100,
                    KEY_DOWNLOADED_BYTES to totalExpectedBytes,
                    KEY_TOTAL_BYTES to totalExpectedBytes,
                    KEY_STATUS_MESSAGE to "Offline AI models ready"
                )
            )
        } catch (ce: CancellationException) {
            Log.i(TAG, "Model download cancelled; keeping .part files for resume.")
            throw ce
        } catch (ioe: IOException) {
            Log.e(TAG, "Network or IO error during model download: ${ioe.message}", ioe)
            failure("Network error: ${ioe.message ?: "Connection interrupted"}. Tap Resume to continue.")
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error during model download: ${e.message}", e)
            failure(e.message ?: "Failed to download offline AI models.")
        }
    }

    private suspend fun downloadAndVerifyModel(
        spec: ModelSpec,
        completedBytesBeforeCurrent: Long,
        totalExpectedBytes: Long
    ) {
        val partFile = ModelConfig.getPartFile(applicationContext, spec)
        val tmpFile = ModelConfig.getTmpFile(applicationContext, spec)
        val finalFile = ModelConfig.getModelFile(applicationContext, spec)

        // If a prior run left a valid .part file that only missed final rename, verify and promote it
        if (ModelConfig.verifyModelFile(partFile, spec) is ModelVerificationResult.Valid) {
            promoteAtomically(partFile, tmpFile, finalFile, spec)
            return
        }

        val existingBytes = if (partFile.exists()) partFile.length() else 0L
        val requestBuilder = Request.Builder()
            .url(spec.downloadUrl)
            .header("User-Agent", "MustDo-Android/OfflineVoice")

        if (existingBytes > 0L) {
            requestBuilder.header("Range", "bytes=$existingBytes-")
        }

        var restartedOnce = false
        while (true) {
            val request = requestBuilder.build()
            httpClient.newCall(request).execute().use { response ->
                when (response.code) {
                    416 -> {
                        // Range not satisfiable: either complete already or corrupt partial file
                        if (ModelConfig.verifyModelFile(partFile, spec) is ModelVerificationResult.Valid) {
                            promoteAtomically(partFile, tmpFile, finalFile, spec)
                            return
                        }
                        if (restartedOnce) {
                            throw IOException("Server rejected resume range for ${spec.fileName} (HTTP 416)")
                        }
                        restartedOnce = true
                        partFile.delete()
                        requestBuilder.removeHeader("Range")
                    }

                    200, 206 -> {
                        val isResuming = response.code == 206 && existingBytes > 0L && !restartedOnce
                        val body = response.body ?: throw IOException("Empty response body for ${spec.fileName}")
                        var bytesWritten = if (isResuming) existingBytes else 0L

                        if (!isResuming && partFile.exists()) {
                            partFile.delete()
                        }

                        var lastReportTimeMs = 0L
                        body.byteStream().use { input ->
                            FileOutputStream(partFile, isResuming).use { output ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    if (isStopped) {
                                        throw CancellationException("Download cancelled")
                                    }
                                    val read = input.read(buffer)
                                    if (read == -1) break
                                    output.write(buffer, 0, read)
                                    bytesWritten += read

                                    val now = System.currentTimeMillis()
                                    if (now - lastReportTimeMs >= PROGRESS_THROTTLE_MS) {
                                        lastReportTimeMs = now
                                        val aggregate = (completedBytesBeforeCurrent + bytesWritten)
                                            .coerceAtMost(totalExpectedBytes)
                                        updateForegroundAndProgress(
                                            downloadedBytes = aggregate,
                                            totalBytes = totalExpectedBytes,
                                            statusMessage = "Downloading ${spec.displayName}..."
                                        )
                                    }
                                }
                                output.flush()
                            }
                        }

                        val verification = ModelConfig.verifyModelFile(partFile, spec)
                        if (verification is ModelVerificationResult.Invalid) {
                            partFile.delete()
                            throw IOException("${spec.displayName} failed verification: ${verification.reason}")
                        }

                        promoteAtomically(partFile, tmpFile, finalFile, spec)
                        return
                    }

                    else -> {
                        throw IOException("Failed to download ${spec.fileName} (HTTP ${response.code})")
                    }
                }
            }
        }
    }

    /**
     * Performs safe atomic staging: .part -> .tmp -> final model path.
     */
    private fun promoteAtomically(partFile: File, tmpFile: File, finalFile: File, spec: ModelSpec) {
        if (tmpFile.exists()) tmpFile.delete()
        if (!partFile.renameTo(tmpFile)) {
            partFile.copyTo(tmpFile, overwrite = true)
            partFile.delete()
        }
        val check = ModelConfig.verifyModelFile(tmpFile, spec)
        if (check is ModelVerificationResult.Invalid) {
            tmpFile.delete()
            throw IOException("Verification failed before finalizing ${spec.fileName}: ${check.reason}")
        }
        if (finalFile.exists()) finalFile.delete()
        if (!tmpFile.renameTo(finalFile)) {
            tmpFile.copyTo(finalFile, overwrite = true)
            tmpFile.delete()
        }
    }

    private suspend fun updateForegroundAndProgress(
        downloadedBytes: Long,
        totalBytes: Long,
        statusMessage: String
    ) {
        val percent = if (totalBytes > 0L) {
            ((downloadedBytes.toDouble() / totalBytes.toDouble()) * 100.0).toInt().coerceIn(0, 100)
        } else 0

        setProgress(
            workDataOf(
                KEY_PROGRESS_PERCENT to percent,
                KEY_DOWNLOADED_BYTES to downloadedBytes,
                KEY_TOTAL_BYTES to totalBytes,
                KEY_STATUS_MESSAGE to statusMessage
            )
        )

        try {
            setForeground(createForegroundInfo(percent, downloadedBytes, totalBytes, statusMessage))
        } catch (e: Exception) {
            Log.w(TAG, "Unable to promote worker to foreground: ${e.message}")
        }
    }

    private fun createForegroundInfo(
        percent: Int,
        downloadedBytes: Long,
        totalBytes: Long,
        statusMessage: String
    ): ForegroundInfo {
        val notification = buildNotification(percent, downloadedBytes, totalBytes, statusMessage)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(
        percent: Int,
        downloadedBytes: Long,
        totalBytes: Long,
        statusMessage: String
    ): Notification {
        val launchIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            applicationContext,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val progressText = "${ModelConfig.formatMb(downloadedBytes)} / ${ModelConfig.formatMb(totalBytes)}"

        return NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.icon_v3_notif)
            .setContentTitle(statusMessage)
            .setContentText(progressText)
            .setProgress(100, percent, percent == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentPendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun ensureNotificationChannel() {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Offline AI Model Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows progress while downloading offline voice AI models"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun failure(message: String): Result = Result.failure(
        workDataOf(
            KEY_ERROR_MESSAGE to message,
            KEY_STATUS_MESSAGE to "Download paused"
        )
    )

    companion object {
        private const val TAG = "ModelDownloadWorker"
        const val UNIQUE_WORK_NAME = "offline_ai_model_download"
        const val CHANNEL_ID = "ai_model_downloads"
        const val NOTIFICATION_ID = 4401
        private const val PROGRESS_THROTTLE_MS = 250L

        const val KEY_PROGRESS_PERCENT = "progress_percent"
        const val KEY_DOWNLOADED_BYTES = "downloaded_bytes"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_STATUS_MESSAGE = "status_message"
        const val KEY_ERROR_MESSAGE = "error_message"
    }
}
