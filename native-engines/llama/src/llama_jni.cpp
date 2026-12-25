#include <jni.h>
#include <android/log.h>
#include "llama.h"

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

#define LOG_TAG "MobileBotLlama"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

std::once_flag g_backend_init_flag;

std::string to_std_string(JNIEnv* env, jstring str) {
    if (str == nullptr) return "";
    const char* chars = env->GetStringUTFChars(str, nullptr);
    std::string out(chars ? chars : "");
    if (chars) env->ReleaseStringUTFChars(str, chars);
    return out;
}

// Safely create a jstring from arbitrary UTF-8 bytes (replacing any malformed byte sequence
// so Android's strict JNI NewStringUTF check never aborts the process).
jstring safe_new_jstring(JNIEnv* env, const std::string& utf8) {
    std::string clean;
    clean.reserve(utf8.size());
    const size_t n = utf8.size();
    size_t i = 0;
    while (i < n) {
        const unsigned char c = static_cast<unsigned char>(utf8[i]);
        if (c < 0x80) {
            if (c != 0) clean.push_back(static_cast<char>(c));
            i += 1;
        } else if ((c & 0xE0) == 0xC0 && i + 1 < n &&
                   (static_cast<unsigned char>(utf8[i + 1]) & 0xC0) == 0x80) {
            clean.append(utf8, i, 2);
            i += 2;
        } else if ((c & 0xF0) == 0xE0 && i + 2 < n &&
                   (static_cast<unsigned char>(utf8[i + 1]) & 0xC0) == 0x80 &&
                   (static_cast<unsigned char>(utf8[i + 2]) & 0xC0) == 0x80) {
            clean.append(utf8, i, 3);
            i += 3;
        } else if ((c & 0xF8) == 0xF0 && i + 3 < n &&
                   (static_cast<unsigned char>(utf8[i + 1]) & 0xC0) == 0x80 &&
                   (static_cast<unsigned char>(utf8[i + 2]) & 0xC0) == 0x80 &&
                   (static_cast<unsigned char>(utf8[i + 3]) & 0xC0) == 0x80) {
            clean.append(utf8, i, 4);
            i += 4;
        } else {
            i += 1;
        }
    }
    return env->NewStringUTF(clean.c_str());
}

// Returns number of trailing incomplete UTF-8 bytes at the end of a streaming buffer.
size_t trailing_incomplete_utf8(const std::string& buf) {
    if (buf.empty()) return 0;
    size_t i = buf.size();
    while (i > 0 && (static_cast<unsigned char>(buf[i - 1]) & 0xC0) == 0x80) {
        --i;
        if (buf.size() - i >= 3) break;
    }
    if (i == 0) return buf.size();
    const unsigned char lead = static_cast<unsigned char>(buf[i - 1]);
    size_t expected = 1;
    if ((lead & 0x80) == 0) expected = 1;
    else if ((lead & 0xE0) == 0xC0) expected = 2;
    else if ((lead & 0xF0) == 0xE0) expected = 3;
    else if ((lead & 0xF8) == 0xF0) expected = 4;
    else return 0;
    const size_t have = buf.size() - (i - 1);
    return (have < expected) ? have : 0;
}

bool ends_with_stop_marker(const std::string& text, std::string& matched_marker) {
    static const char* kStops[] = {
        "<|im_end|>",
        "<end_of_turn>",
        "<|eot_id|>",
        "</s>",
    };
    for (const char* m : kStops) {
        const size_t len = std::strlen(m);
        if (text.size() >= len && text.compare(text.size() - len, len, m) == 0) {
            matched_marker = m;
            return true;
        }
    }
    return false;
}

struct LlamaHost {
    std::mutex mu;
    llama_model* model = nullptr;
    llama_context* ctx = nullptr;
    const llama_vocab* vocab = nullptr;
    int32_t n_ctx = 2048;
    int32_t n_threads = 4;
    std::string loaded_path;
    std::vector<llama_token> last_tokens;
    std::atomic<bool> cancel_requested{false};
    double last_ttft_ms = 0.0;
    double last_tok_per_sec = 0.0;
    double last_cached_prefix = 0.0;

    ~LlamaHost() {
        unload_locked();
    }

    void unload_locked() {
        if (ctx != nullptr) {
            llama_free(ctx);
            ctx = nullptr;
        }
        if (model != nullptr) {
            llama_model_free(model);
            model = nullptr;
        }
        vocab = nullptr;
        loaded_path.clear();
        last_tokens.clear();
    }

    bool load(const std::string& model_path, int32_t ctx_tokens, int32_t threads) {
        std::lock_guard<std::mutex> lock(mu);
        if (model != nullptr && ctx != nullptr && loaded_path == model_path) {
            return true;
        }
        unload_locked();

        llama_model_params mparams = llama_model_default_params();
        mparams.n_gpu_layers = 0; // Safe universal CPU execution across all 4-8GB Android devices

        model = llama_model_load_from_file(model_path.c_str(), mparams);
        if (model == nullptr) {
            LOGE("Failed to load GGUF model: %s", model_path.c_str());
            return false;
        }

        vocab = llama_model_get_vocab(model);
        n_ctx = std::clamp<int32_t>(ctx_tokens, 512, 4096);
        // Cap at 4 threads on mobile big.LITTLE SoCs so ggml stays on big/mid cores
        n_threads = std::clamp<int32_t>(threads, 1, 4);

        llama_context_params cparams = llama_context_default_params();
        cparams.n_ctx = static_cast<uint32_t>(n_ctx);
        // Smaller micro-batch on compact contexts cuts peak RAM & cache thrashing on budget SoCs
        const uint32_t batch_size = (n_ctx <= 1536) ? 256u : 512u;
        cparams.n_batch = batch_size;
        cparams.n_ubatch = batch_size;
        cparams.n_threads = n_threads;
        cparams.n_threads_batch = std::clamp<int32_t>(threads, 2, 4);
        cparams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_ENABLED;
        // Quantized Q8_0 KV cache halves memory bandwidth during decode on budget LPDDR4X phones
        cparams.type_k = GGML_TYPE_Q8_0;
        cparams.type_v = GGML_TYPE_Q8_0;

        ctx = llama_init_from_model(model, cparams);
        if (ctx == nullptr) {
            // Safe fallback if model architecture rejects Q8_0 KV cache or flash attention
            LOGI("Retrying llama_context with default KV cache types (n_ctx=%d)", n_ctx);
            cparams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_AUTO;
            cparams.type_k = GGML_TYPE_F16;
            cparams.type_v = GGML_TYPE_F16;
            ctx = llama_init_from_model(model, cparams);
        }
        if (ctx == nullptr) {
            LOGE("Failed to create llama_context (n_ctx=%d)", n_ctx);
            unload_locked();
            return false;
        }

        loaded_path = model_path;
        LOGI("Loaded GGUF model OK: %s (ctx=%d, threads=%d)", model_path.c_str(), n_ctx, n_threads);
        return true;
    }

    void unload() {
        std::lock_guard<std::mutex> lock(mu);
        unload_locked();
    }

    bool save_snapshot(const std::string& path) {
        std::lock_guard<std::mutex> lock(mu);
        if (ctx == nullptr || path.empty()) return false;
        return llama_state_save_file(ctx, path.c_str(), last_tokens.data(), last_tokens.size());
    }

    bool restore_snapshot(const std::string& path) {
        std::lock_guard<std::mutex> lock(mu);
        if (ctx == nullptr || path.empty()) return false;
        std::vector<llama_token> restored(static_cast<size_t>(std::max(1, n_ctx)));
        size_t restored_count = 0;
        const bool ok = llama_state_load_file(
            ctx,
            path.c_str(),
            restored.data(),
            restored.size(),
            &restored_count);
        if (!ok) {
            LOGE("Failed to restore KV snapshot: %s", path.c_str());
            return false;
        }
        restored.resize(std::min(restored_count, restored.size()));
        last_tokens = std::move(restored);
        LOGI("Restored KV snapshot OK: %s (%zu tokens)", path.c_str(), last_tokens.size());
        return true;
    }

    std::vector<double> get_last_metrics() {
        std::lock_guard<std::mutex> lock(mu);
        return { last_ttft_ms, last_tok_per_sec, last_cached_prefix };
    }

    std::string generate(
        JNIEnv* env,
        const std::string& prompt,
        const std::string& gbnf_grammar,
        int32_t max_tokens,
        float temperature,
        jobject token_callback) {

        std::lock_guard<std::mutex> lock(mu);
        cancel_requested.store(false);
        if (ctx == nullptr || model == nullptr || vocab == nullptr) {
            return "";
        }

        jmethodID onTokenMethod = nullptr;
        if (token_callback != nullptr && env != nullptr) {
            jclass cls = env->GetObjectClass(token_callback);
            if (cls != nullptr) {
                onTokenMethod = env->GetMethodID(cls, "onToken", "(Ljava/lang/String;)V");
                env->DeleteLocalRef(cls);
            }
        }

        // Tokenize prompt first so we can reuse the shared KV-cache prefix across turns
        int32_t needed = -llama_tokenize(
            vocab,
            prompt.c_str(),
            static_cast<int32_t>(prompt.size()),
            nullptr,
            0,
            true,
            true);
        if (needed <= 0) {
            LOGE("Tokenization failed for prompt (%zu bytes)", prompt.size());
            return "";
        }

        std::vector<llama_token> prompt_tokens(static_cast<size_t>(needed));
        int32_t n_prompt = llama_tokenize(
            vocab,
            prompt.c_str(),
            static_cast<int32_t>(prompt.size()),
            prompt_tokens.data(),
            static_cast<int32_t>(prompt_tokens.size()),
            true,
            true);
        if (n_prompt <= 0) return "";
        prompt_tokens.resize(static_cast<size_t>(n_prompt));

        const auto gen_start = std::chrono::steady_clock::now();
        // Guard against context overflow: ALWAYS preserve system prompt head + most recent tail
        // so anti-hallucination guardrails and KV-cache prefix reuse survive long conversations.
        const int32_t max_prompt = std::max<int32_t>(256, n_ctx - std::clamp<int32_t>(max_tokens, 64, 1024));
        if (static_cast<int32_t>(prompt_tokens.size()) > max_prompt) {
            const size_t max_head_budget = std::min<size_t>(
                static_cast<size_t>(max_prompt / 3),
                static_cast<size_t>(384));
            size_t head_keep = max_head_budget;
            std::string scan_buf;
            scan_buf.reserve(max_head_budget * 6);
            for (size_t i = 0; i < std::min(prompt_tokens.size(), max_head_budget); ++i) {
                char pbuf[64];
                const int32_t plen = llama_token_to_piece(vocab, prompt_tokens[i], pbuf, sizeof(pbuf), 0, false);
                if (plen > 0) {
                    scan_buf.append(pbuf, static_cast<size_t>(std::min<int32_t>(plen, static_cast<int32_t>(sizeof(pbuf)))));
                    if (scan_buf.find("<|im_end|>") != std::string::npos ||
                        scan_buf.find("<end_of_turn>") != std::string::npos ||
                        scan_buf.find("<|eot_id|>") != std::string::npos) {
                        head_keep = i + 1;
                        break;
                    }
                }
            }
            const size_t tail_keep = static_cast<size_t>(max_prompt) - head_keep;
            if (head_keep < prompt_tokens.size() && tail_keep < prompt_tokens.size() - head_keep) {
                const size_t drop_end = prompt_tokens.size() - tail_keep;
                prompt_tokens.erase(
                    prompt_tokens.begin() + static_cast<std::ptrdiff_t>(head_keep),
                    prompt_tokens.begin() + static_cast<std::ptrdiff_t>(drop_end));
                LOGI("Context trimmed safely: preserved system_head=%zu tail=%zu total=%zu",
                     head_keep, tail_keep, prompt_tokens.size());
            }
        }

        // Reuse matching KV-cache prefix so the system prompt + prior turns are NOT re-evaluated every message!
        llama_memory_t mem = llama_get_memory(ctx);
        size_t common_prefix = 0;
        const size_t max_shared = std::min(last_tokens.size(), prompt_tokens.size());
        while (common_prefix < max_shared && last_tokens[common_prefix] == prompt_tokens[common_prefix]) {
            ++common_prefix;
        }
        // Always re-evaluate at least the final prompt token so logits are freshly available
        if (common_prefix >= prompt_tokens.size() && !prompt_tokens.empty()) {
            common_prefix = prompt_tokens.size() - 1;
        }

        if (common_prefix > 0) {
            if (!llama_memory_seq_rm(mem, 0, static_cast<llama_pos>(common_prefix), -1)) {
                llama_memory_clear(mem, true);
                common_prefix = 0;
            }
        } else {
            llama_memory_clear(mem, true);
        }

        last_cached_prefix = static_cast<double>(common_prefix);
        LOGI(
            "Prompt prefill: total=%zu cached_prefix=%zu eval=%zu",
            prompt_tokens.size(),
            common_prefix,
            prompt_tokens.size() - common_prefix);

        // Evaluate only the uncached prompt suffix in compact micro-batches
        const int32_t batch_cap = (n_ctx <= 1536) ? 256 : 512;
        llama_batch batch = llama_batch_init(batch_cap, 0, 1);
        int32_t pos = static_cast<int32_t>(common_prefix);
        bool prefill_aborted = false;
        for (size_t offset = common_prefix; offset < prompt_tokens.size(); offset += static_cast<size_t>(batch_cap)) {
            if (cancel_requested.load()) {
                prefill_aborted = true;
                break;
            }
            const int32_t chunk = static_cast<int32_t>(
                std::min<size_t>(static_cast<size_t>(batch_cap), prompt_tokens.size() - offset));
            batch.n_tokens = chunk;
            for (int32_t i = 0; i < chunk; ++i) {
                batch.token[i] = prompt_tokens[offset + static_cast<size_t>(i)];
                batch.pos[i] = pos + i;
                batch.n_seq_id[i] = 1;
                batch.seq_id[i][0] = 0;
                batch.logits[i] = (offset + static_cast<size_t>(i) == prompt_tokens.size() - 1) ? 1 : 0;
            }
            if (llama_decode(ctx, batch) != 0) {
                LOGE("llama_decode failed during prompt prefill at pos=%d", pos);
                llama_memory_clear(mem, true);
                last_tokens.clear();
                llama_batch_free(batch);
                return "";
            }
            pos += chunk;
        }
        if (prefill_aborted) {
            llama_memory_clear(mem, true);
            last_tokens.clear();
            llama_batch_free(batch);
            return "";
        }

        // Configure fast sampler chain:
        // 1) ALWAYS apply top-k(40) FIRST so penalties/grammar never scan all 150K-256K vocab tokens!
        // 2) Greedy fast-path for low-temp tool calls / factual verification (0 randomness, faster decode)
        // 3) Lazy GBNF grammar activates ONLY if the model emits "<tool_call>" (0% overhead on normal text)
        llama_sampler_chain_params sparams = llama_sampler_chain_default_params();
        llama_sampler* smpl = llama_sampler_chain_init(sparams);
        const bool use_greedy = (temperature <= 0.12f);
        llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
        if (!use_greedy) {
            llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.90f, 1));
            llama_sampler_chain_add(smpl, llama_sampler_init_penalties(llama_vocab_n_tokens(vocab), 64, 1.12f, 0.0f, 0.0f));
        } else {
            llama_sampler_chain_add(smpl, llama_sampler_init_penalties(llama_vocab_n_tokens(vocab), 48, 1.06f, 0.0f, 0.0f));
        }
        if (!gbnf_grammar.empty() && gbnf_grammar.find("<tool_call>") != std::string::npos) {
            static const char* kToolTriggers[] = { "<tool_call>" };
            llama_sampler* gbnf_smpl = llama_sampler_init_grammar_lazy_patterns(
                vocab,
                gbnf_grammar.c_str(),
                "root",
                kToolTriggers,
                1,
                nullptr,
                0);
            if (gbnf_smpl != nullptr) {
                llama_sampler_chain_add(smpl, gbnf_smpl);
            }
        }
        if (use_greedy) {
            llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
        } else {
            const float safe_temp = std::clamp(temperature, 0.13f, 1.5f);
            llama_sampler_chain_add(smpl, llama_sampler_init_temp(safe_temp));
            llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
        }

        last_tokens = prompt_tokens;
        std::string full_output;
        std::string pending_utf8;
        const int32_t safe_max_tokens = std::clamp<int32_t>(max_tokens, 32, 1024);
        int32_t generated_tokens = 0;
        bool first_token_recorded = false;
        auto decode_start = gen_start;

        for (int32_t step = 0; step < safe_max_tokens; ++step) {
            if (cancel_requested.load() || pos >= n_ctx - 4) break;

            const llama_token next_tok = llama_sampler_sample(smpl, ctx, -1);
            llama_sampler_accept(smpl, next_tok);
            if (!first_token_recorded) {
                const auto now = std::chrono::steady_clock::now();
                last_ttft_ms = std::chrono::duration<double, std::milli>(now - gen_start).count();
                decode_start = now;
                first_token_recorded = true;
            }
            ++generated_tokens;

            if (llama_vocab_is_eog(vocab, next_tok)) {
                break;
            }

            char piece_buf[256];
            const int32_t piece_len = llama_token_to_piece(vocab, next_tok, piece_buf, sizeof(piece_buf), 0, false);
            if (piece_len > 0) {
                const int32_t clamped = std::min<int32_t>(piece_len, static_cast<int32_t>(sizeof(piece_buf)));
                full_output.append(piece_buf, static_cast<size_t>(clamped));
                pending_utf8.append(piece_buf, static_cast<size_t>(clamped));

                // Stream complete UTF-8 pieces back to Kotlin UI
                const size_t incomplete = trailing_incomplete_utf8(pending_utf8);
                if (pending_utf8.size() > incomplete && token_callback != nullptr && onTokenMethod != nullptr && !env->ExceptionCheck()) {
                    const std::string ready = pending_utf8.substr(0, pending_utf8.size() - incomplete);
                    pending_utf8.erase(0, pending_utf8.size() - incomplete);
                    jstring jpiece = safe_new_jstring(env, ready);
                    if (jpiece != nullptr) {
                        env->CallVoidMethod(token_callback, onTokenMethod, jpiece);
                        env->DeleteLocalRef(jpiece);
                    }
                }
            }

            std::string matched_stop;
            if (ends_with_stop_marker(full_output, matched_stop)) {
                full_output.erase(full_output.size() - matched_stop.size());
                break;
            }

            batch.n_tokens = 1;
            batch.token[0] = next_tok;
            batch.pos[0] = pos;
            batch.n_seq_id[0] = 1;
            batch.seq_id[0][0] = 0;
            batch.logits[0] = 1;
            if (llama_decode(ctx, batch) != 0) {
                LOGE("llama_decode failed during generation step=%d", step);
                llama_memory_clear(mem, true);
                last_tokens.clear();
                break;
            }
            last_tokens.push_back(next_tok);
            ++pos;
        }

        if (!pending_utf8.empty() && token_callback != nullptr && onTokenMethod != nullptr && !env->ExceptionCheck()) {
            jstring jpiece = safe_new_jstring(env, pending_utf8);
            if (jpiece != nullptr) {
                env->CallVoidMethod(token_callback, onTokenMethod, jpiece);
                env->DeleteLocalRef(jpiece);
            }
        }

        if (generated_tokens > 0) {
            const double decode_sec = std::chrono::duration<double>(std::chrono::steady_clock::now() - decode_start).count();
            last_tok_per_sec = (decode_sec > 0.001) ? (static_cast<double>(generated_tokens) / decode_sec) : 0.0;
        }
        llama_sampler_free(smpl);
        llama_batch_free(batch);
        return full_output;
    }
};

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_mobilebot_llama_NativeLlamaEngine_nativeCreate(JNIEnv*, jobject) {
    std::call_once(g_backend_init_flag, []() {
        llama_backend_init();
    });
    return reinterpret_cast<jlong>(new LlamaHost());
}

JNIEXPORT void JNICALL
Java_com_mobilebot_llama_NativeLlamaEngine_nativeDestroy(JNIEnv*, jobject, jlong ptr) {
    delete reinterpret_cast<LlamaHost*>(ptr);
}

JNIEXPORT jboolean JNICALL
Java_com_mobilebot_llama_NativeLlamaEngine_nativeLoadModel(
    JNIEnv* env, jobject, jlong ptr, jstring modelPath, jint ctxTokens, jint threads) {
    auto* host = reinterpret_cast<LlamaHost*>(ptr);
    if (!host) return JNI_FALSE;
    return host->load(to_std_string(env, modelPath), ctxTokens, threads) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_mobilebot_llama_NativeLlamaEngine_nativeUnloadModel(JNIEnv*, jobject, jlong ptr) {
    auto* host = reinterpret_cast<LlamaHost*>(ptr);
    if (host) host->unload();
}

JNIEXPORT jboolean JNICALL
Java_com_mobilebot_llama_NativeLlamaEngine_nativeSaveSnapshot(
    JNIEnv* env, jobject, jlong ptr, jstring path) {
    auto* host = reinterpret_cast<LlamaHost*>(ptr);
    if (!host) return JNI_FALSE;
    return host->save_snapshot(to_std_string(env, path)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_mobilebot_llama_NativeLlamaEngine_nativeRestoreSnapshot(
    JNIEnv* env, jobject, jlong ptr, jstring path) {
    auto* host = reinterpret_cast<LlamaHost*>(ptr);
    if (!host) return JNI_FALSE;
    return host->restore_snapshot(to_std_string(env, path)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jdoubleArray JNICALL
Java_com_mobilebot_llama_NativeLlamaEngine_nativeGetLastMetrics(
    JNIEnv* env, jobject, jlong ptr) {
    jdoubleArray out = env->NewDoubleArray(3);
    if (!out) return nullptr;
    auto* host = reinterpret_cast<LlamaHost*>(ptr);
    const std::vector<double> vals = host ? host->get_last_metrics() : std::vector<double>{0.0, 0.0, 0.0};
    env->SetDoubleArrayRegion(out, 0, 3, vals.data());
    return out;
}

JNIEXPORT void JNICALL
Java_com_mobilebot_llama_NativeLlamaEngine_nativeCancel(JNIEnv*, jobject, jlong ptr) {
    auto* host = reinterpret_cast<LlamaHost*>(ptr);
    if (host) host->cancel_requested.store(true);
}

JNIEXPORT jstring JNICALL
Java_com_mobilebot_llama_NativeLlamaEngine_nativeGenerate(
    JNIEnv* env,
    jobject,
    jlong ptr,
    jstring prompt,
    jstring gbnfGrammar,
    jint maxTokens,
    jfloat temperature,
    jobject tokenCallback) {
    auto* host = reinterpret_cast<LlamaHost*>(ptr);
    if (!host) return env->NewStringUTF("");
    const std::string out = host->generate(
        env,
        to_std_string(env, prompt),
        to_std_string(env, gbnfGrammar),
        maxTokens,
        temperature,
        tokenCallback);
    return safe_new_jstring(env, out);
}

} // extern "C"
