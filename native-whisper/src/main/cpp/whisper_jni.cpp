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

#include <jni.h>
#include <android/log.h>

#include <atomic>
#include <cctype>
#include <cstring>
#include <string>
#include <vector>

#include "whisper.h"

#define LOG_TAG "WhisperJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

std::atomic<bool> g_cancel_requested{false};

bool whisper_abort_callback(void * user_data) {
    auto * flag = static_cast<std::atomic<bool> *>(user_data);
    return flag != nullptr && flag->load(std::memory_order_relaxed);
}

struct WhisperContextGuard {
    whisper_context * ctx = nullptr;
    explicit WhisperContextGuard(whisper_context * c) : ctx(c) {}
    ~WhisperContextGuard() {
        if (ctx != nullptr) {
            whisper_free(ctx);
            LOGI("Whisper context freed");
            ctx = nullptr;
        }
    }
    WhisperContextGuard(const WhisperContextGuard &) = delete;
    WhisperContextGuard & operator=(const WhisperContextGuard &) = delete;
};

std::string trim_copy(const std::string & input) {
    size_t start = 0;
    while (start < input.size() && std::isspace(static_cast<unsigned char>(input[start]))) {
        ++start;
    }
    size_t end = input.size();
    while (end > start && std::isspace(static_cast<unsigned char>(input[end - 1]))) {
        --end;
    }
    return input.substr(start, end - start);
}

std::string bytes_to_string(JNIEnv * env, jbyteArray array) {
    if (array == nullptr) return {};
    const jsize len = env->GetArrayLength(array);
    if (len <= 0) return {};
    std::string out(static_cast<size_t>(len), '\0');
    env->GetByteArrayRegion(array, 0, len, reinterpret_cast<jbyte *>(out.data()));
    return out;
}

jbyteArray string_to_bytes(JNIEnv * env, const std::string & str) {
    jbyteArray out = env->NewByteArray(static_cast<jsize>(str.size()));
    if (out != nullptr && !str.empty()) {
        env->SetByteArrayRegion(out, 0, static_cast<jsize>(str.size()),
                                reinterpret_cast<const jbyte *>(str.data()));
    }
    return out;
}

} // namespace

extern "C" JNIEXPORT void JNICALL
Java_com_gratus_mytodo_ai_nativebridge_WhisperNativeBridge_nativeCancel(
        JNIEnv * /*env*/,
        jobject /*thiz*/) {
    g_cancel_requested.store(true, std::memory_order_relaxed);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_gratus_mytodo_ai_nativebridge_WhisperNativeBridge_nativeTranscribe(
        JNIEnv * env,
        jobject /*thiz*/,
        jbyteArray model_path_bytes,
        jfloatArray audio_data,
        jbyteArray language_bytes,
        jbyteArray initial_prompt_bytes,
        jint num_threads) {
    g_cancel_requested.store(false, std::memory_order_relaxed);

    const std::string model_path = bytes_to_string(env, model_path_bytes);
    const std::string language = bytes_to_string(env, language_bytes);
    const std::string initial_prompt = bytes_to_string(env, initial_prompt_bytes);

    if (model_path.empty() || audio_data == nullptr) {
        LOGE("Invalid arguments: empty model path or null audio data");
        return nullptr;
    }

    const jsize n_samples = env->GetArrayLength(audio_data);
    if (n_samples <= 0) {
        LOGE("Audio array is empty");
        return string_to_bytes(env, "");
    }

    std::vector<float> pcm(static_cast<size_t>(n_samples));
    env->GetFloatArrayRegion(audio_data, 0, n_samples, pcm.data());

    whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;

    LOGI("Loading Whisper model: %s (%d samples, %d threads)", model_path.c_str(), n_samples, num_threads);
    whisper_context * raw_ctx = whisper_init_from_file_with_params(model_path.c_str(), cparams);
    if (raw_ctx == nullptr) {
        LOGE("Failed to initialize Whisper context from %s", model_path.c_str());
        return nullptr;
    }

    // RAII guard ensures whisper_free() is always called before returning
    WhisperContextGuard guard(raw_ctx);

    whisper_full_params wparams = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    wparams.n_threads = num_threads > 0 ? num_threads : 4;
    wparams.translate = false;
    wparams.no_context = true;
    wparams.no_timestamps = true;
    wparams.single_segment = false;
    wparams.print_special = false;
    wparams.print_progress = false;
    wparams.print_realtime = false;
    wparams.print_timestamps = false;
    wparams.suppress_blank = true;
    wparams.suppress_nst = true;
    wparams.language = language.empty() ? "en" : language.c_str();
    wparams.detect_language = false;
    wparams.initial_prompt = initial_prompt.empty() ? nullptr : initial_prompt.c_str();
    wparams.abort_callback = whisper_abort_callback;
    wparams.abort_callback_user_data = &g_cancel_requested;

    const int rc = whisper_full(guard.ctx, wparams, pcm.data(), static_cast<int>(pcm.size()));
    if (rc != 0 || g_cancel_requested.load(std::memory_order_relaxed)) {
        LOGE("whisper_full failed or cancelled (rc=%d)", rc);
        return nullptr;
    }

    const int n_segments = whisper_full_n_segments(guard.ctx);
    std::string transcript;
    for (int i = 0; i < n_segments; ++i) {
        const char * text = whisper_full_get_segment_text(guard.ctx, i);
        if (text != nullptr) {
            const std::string seg = trim_copy(text);
            if (!seg.empty()) {
                if (!transcript.empty()) {
                    transcript.push_back(' ');
                }
                transcript.append(seg);
            }
        }
    }

    LOGI("Transcription complete (%d segments, %zu chars)", n_segments, transcript.size());
    return string_to_bytes(env, transcript);
}
