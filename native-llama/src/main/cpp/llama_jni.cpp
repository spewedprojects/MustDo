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

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

#include "llama.h"

#define LOG_TAG "LlamaJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

std::atomic<bool> g_cancel_requested{false};
std::once_flag g_backend_init_flag;

bool llama_abort_callback(void * user_data) {
    auto * flag = static_cast<std::atomic<bool> *>(user_data);
    return flag != nullptr && flag->load(std::memory_order_relaxed);
}

struct ModelGuard {
    llama_model * model = nullptr;
    explicit ModelGuard(llama_model * m) : model(m) {}
    ~ModelGuard() {
        if (model != nullptr) {
            llama_model_free(model);
            LOGI("Llama model freed");
            model = nullptr;
        }
    }
    ModelGuard(const ModelGuard &) = delete;
    ModelGuard & operator=(const ModelGuard &) = delete;
};

struct ContextGuard {
    llama_context * ctx = nullptr;
    explicit ContextGuard(llama_context * c) : ctx(c) {}
    ~ContextGuard() {
        if (ctx != nullptr) {
            llama_free(ctx);
            LOGI("Llama context freed");
            ctx = nullptr;
        }
    }
    ContextGuard(const ContextGuard &) = delete;
    ContextGuard & operator=(const ContextGuard &) = delete;
};

struct SamplerGuard {
    llama_sampler * smpl = nullptr;
    explicit SamplerGuard(llama_sampler * s) : smpl(s) {}
    ~SamplerGuard() {
        if (smpl != nullptr) {
            llama_sampler_free(smpl);
            smpl = nullptr;
        }
    }
    SamplerGuard(const SamplerGuard &) = delete;
    SamplerGuard & operator=(const SamplerGuard &) = delete;
};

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

std::vector<llama_token> tokenize_prompt(const llama_vocab * vocab, const std::string & prompt) {
    const int32_t max_tokens = static_cast<int32_t>(prompt.size()) + 16;
    std::vector<llama_token> tokens(static_cast<size_t>(max_tokens));
    int32_t n = llama_tokenize(
        vocab,
        prompt.c_str(),
        static_cast<int32_t>(prompt.size()),
        tokens.data(),
        static_cast<int32_t>(tokens.size()),
        true,
        true
    );
    if (n < 0) {
        tokens.resize(static_cast<size_t>(-n));
        n = llama_tokenize(
            vocab,
            prompt.c_str(),
            static_cast<int32_t>(prompt.size()),
            tokens.data(),
            static_cast<int32_t>(tokens.size()),
            true,
            true
        );
    }
    if (n < 0) {
        return {};
    }
    tokens.resize(static_cast<size_t>(n));
    return tokens;
}

} // namespace

extern "C" JNIEXPORT void JNICALL
Java_com_gratus_mytodo_ai_nativebridge_LlamaNativeBridge_nativeCancel(
        JNIEnv * /*env*/,
        jobject /*thiz*/) {
    g_cancel_requested.store(true, std::memory_order_relaxed);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_gratus_mytodo_ai_nativebridge_LlamaNativeBridge_nativeGenerateConstrainedJson(
        JNIEnv * env,
        jobject /*thiz*/,
        jbyteArray model_path_bytes,
        jbyteArray prompt_bytes,
        jbyteArray gbnf_grammar_bytes,
        jint n_ctx,
        jint num_threads,
        jint max_tokens) {
    g_cancel_requested.store(false, std::memory_order_relaxed);

    const std::string model_path = bytes_to_string(env, model_path_bytes);
    const std::string prompt = bytes_to_string(env, prompt_bytes);
    const std::string grammar_str = bytes_to_string(env, gbnf_grammar_bytes);

    if (model_path.empty() || prompt.empty()) {
        LOGE("Invalid arguments: empty model path or prompt");
        return nullptr;
    }

    std::call_once(g_backend_init_flag, []() {
        llama_backend_init();
        LOGI("Llama backend initialized");
    });

    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0;

    LOGI("Loading Llama model: %s", model_path.c_str());
    llama_model * raw_model = llama_model_load_from_file(model_path.c_str(), mparams);
    if (raw_model == nullptr) {
        LOGE("Failed to load Llama model from %s", model_path.c_str());
        return nullptr;
    }
    ModelGuard model_guard(raw_model);

    const llama_vocab * vocab = llama_model_get_vocab(model_guard.model);
    if (vocab == nullptr) {
        LOGE("Failed to retrieve model vocab");
        return nullptr;
    }

    const int32_t resolved_ctx = n_ctx > 0 ? n_ctx : 2048;
    const int32_t resolved_threads = num_threads > 0 ? num_threads : 4;
    const int32_t batch_cap = std::min<int32_t>(512, resolved_ctx);

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = static_cast<uint32_t>(resolved_ctx);
    cparams.n_batch = static_cast<uint32_t>(batch_cap);
    cparams.n_ubatch = static_cast<uint32_t>(batch_cap);
    cparams.n_threads = resolved_threads;
    cparams.n_threads_batch = resolved_threads;
    cparams.no_perf = true;
    cparams.abort_callback = llama_abort_callback;
    cparams.abort_callback_data = &g_cancel_requested;

    llama_context * raw_ctx = llama_init_from_model(model_guard.model, cparams);
    if (raw_ctx == nullptr) {
        LOGE("Failed to create Llama context");
        return nullptr;
    }
    ContextGuard ctx_guard(raw_ctx);

    std::vector<llama_token> prompt_tokens = tokenize_prompt(vocab, prompt);
    if (prompt_tokens.empty()) {
        LOGE("Tokenization failed or produced 0 tokens");
        return nullptr;
    }

    const int32_t max_prompt_tokens = resolved_ctx - 64;
    if (static_cast<int32_t>(prompt_tokens.size()) > max_prompt_tokens) {
        LOGE("Prompt too long (%zu tokens > %d)", prompt_tokens.size(), max_prompt_tokens);
        return nullptr;
    }

    // Build grammar-constrained greedy sampler chain
    llama_sampler_chain_params sparams = llama_sampler_chain_default_params();
    sparams.no_perf = true;
    llama_sampler * raw_smpl = llama_sampler_chain_init(sparams);
    if (raw_smpl == nullptr) {
        LOGE("Failed to initialize sampler chain");
        return nullptr;
    }
    SamplerGuard smpl_guard(raw_smpl);

    if (!grammar_str.empty()) {
        llama_sampler * grammar_smpl = llama_sampler_init_grammar(vocab, grammar_str.c_str(), "root");
        if (grammar_smpl == nullptr) {
            LOGE("Failed to compile GBNF grammar");
            return nullptr;
        }
        llama_sampler_chain_add(smpl_guard.smpl, grammar_smpl);
    }
    llama_sampler_chain_add(smpl_guard.smpl, llama_sampler_init_greedy());

    // Evaluate prompt in chunks of batch_cap
    const int32_t n_prompt = static_cast<int32_t>(prompt_tokens.size());
    for (int32_t offset = 0; offset < n_prompt; offset += batch_cap) {
        if (g_cancel_requested.load(std::memory_order_relaxed)) {
            LOGI("Llama cancelled during prompt evaluation");
            return nullptr;
        }
        const int32_t chunk = std::min<int32_t>(batch_cap, n_prompt - offset);
        llama_batch batch = llama_batch_get_one(prompt_tokens.data() + offset, chunk);
        const int32_t rc = llama_decode(ctx_guard.ctx, batch);
        if (rc != 0) {
            LOGE("llama_decode failed during prompt eval (rc=%d, offset=%d)", rc, offset);
            return nullptr;
        }
    }

    // Generation loop
    const int32_t available_ctx = resolved_ctx - n_prompt;
    const int32_t token_budget = std::max<int32_t>(1, std::min<int32_t>(max_tokens > 0 ? max_tokens : 768, available_ctx));
    std::string output;
    output.reserve(512);
    std::string piece_buf(128, '\0');

    for (int32_t generated = 0; generated < token_budget; ++generated) {
        if (g_cancel_requested.load(std::memory_order_relaxed)) {
            LOGI("Llama cancelled during token generation");
            return nullptr;
        }

        // Note: llama_sampler_sample() in llama.cpp b5092 already calls llama_sampler_accept()
        llama_token next_token = llama_sampler_sample(smpl_guard.smpl, ctx_guard.ctx, -1);

        if (llama_vocab_is_eog(vocab, next_token)) {
            break;
        }

        int32_t n_bytes = llama_token_to_piece(
            vocab,
            next_token,
            piece_buf.data(),
            static_cast<int32_t>(piece_buf.size()),
            0,
            false
        );
        if (n_bytes < 0) {
            piece_buf.resize(static_cast<size_t>(-n_bytes));
            n_bytes = llama_token_to_piece(
                vocab,
                next_token,
                piece_buf.data(),
                static_cast<int32_t>(piece_buf.size()),
                0,
                false
            );
        }
        if (n_bytes > 0) {
            output.append(piece_buf.data(), static_cast<size_t>(n_bytes));
        }

        llama_batch next_batch = llama_batch_get_one(&next_token, 1);
        const int32_t rc = llama_decode(ctx_guard.ctx, next_batch);
        if (rc != 0) {
            LOGE("llama_decode failed during generation step %d (rc=%d)", generated, rc);
            break;
        }
    }

    LOGI("Llama generation complete (%zu chars)", output.size());
    return string_to_bytes(env, output);
}
