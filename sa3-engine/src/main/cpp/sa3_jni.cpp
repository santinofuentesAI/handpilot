#include <jni.h>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>

#include "libsa3_v1.h"

static bool write_wav_pcm16(const char* path,
                            const float* planar_samples,
                            uint64_t n_frames,
                            uint32_t n_channels,
                            uint32_t sample_rate) {
    if (!path || !planar_samples || n_frames == 0 || n_channels == 0) return false;
    FILE* f = std::fopen(path, "wb");
    if (!f) return false;

    const uint32_t data_bytes = static_cast<uint32_t>(n_frames * n_channels * sizeof(int16_t));
    const uint32_t riff_size = 36u + data_bytes;
    const uint32_t byte_rate = sample_rate * n_channels * sizeof(int16_t);
    const uint16_t block_align = static_cast<uint16_t>(n_channels * sizeof(int16_t));
    const uint16_t bits_per_sample = 16;
    const uint16_t audio_format = 1;
    const uint32_t fmt_size = 16;
    const uint16_t ch = static_cast<uint16_t>(n_channels);

    std::fwrite("RIFF", 1, 4, f);
    std::fwrite(&riff_size, 4, 1, f);
    std::fwrite("WAVE", 1, 4, f);
    std::fwrite("fmt ", 1, 4, f);
    std::fwrite(&fmt_size, 4, 1, f);
    std::fwrite(&audio_format, 2, 1, f);
    std::fwrite(&ch, 2, 1, f);
    std::fwrite(&sample_rate, 4, 1, f);
    std::fwrite(&byte_rate, 4, 1, f);
    std::fwrite(&block_align, 2, 1, f);
    std::fwrite(&bits_per_sample, 2, 1, f);
    std::fwrite("data", 1, 4, f);
    std::fwrite(&data_bytes, 4, 1, f);

    std::vector<int16_t> pcm(n_frames * n_channels);
    for (uint64_t i = 0; i < n_frames; ++i) {
        for (uint32_t c = 0; c < n_channels; ++c) {
            float v = planar_samples[c * n_frames + i];
            if (!std::isfinite(v)) v = 0.0f;
            v = std::max(-1.0f, std::min(1.0f, v));
            pcm[i * n_channels + c] = static_cast<int16_t>(std::lrintf(v * 32767.0f));
        }
    }
    std::fwrite(pcm.data(), sizeof(int16_t), pcm.size(), f);
    std::fclose(f);
    return true;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_mobilebot_sa3_Sa3MusicBridge_nativeGenerateMusicWav(
        JNIEnv* env,
        jobject /*thiz*/,
        jstring jTok,
        jstring jT5,
        jstring jCond,
        jstring jDit,
        jstring jSame,
        jstring jPrompt,
        jdouble durationSec,
        jint steps,
        jlong seed,
        jint threads,
        jstring jOutWav) {
    const sa3_api_v1* api = sa3_get_api(SA3_ABI_VERSION_1);
    if (!api) {
        return env->NewStringUTF("No se pudo inicializar sa3_get_api(SA3_ABI_VERSION_1).");
    }

    auto getStr = [&](jstring s) -> std::string {
        if (!s) return "";
        const char* c = env->GetStringUTFChars(s, nullptr);
        std::string out(c ? c : "");
        if (c) env->ReleaseStringUTFChars(s, c);
        return out;
    };

    const std::string tokPath = getStr(jTok);
    const std::string prompt = getStr(jPrompt);
    const std::string outWav = getStr(jOutWav);
    const size_t slashPos = tokPath.find_last_of('/');
    const std::string modelsDir = slashPos != std::string::npos ? tokPath.substr(0, slashPos) : ".";

    sa3_error_v1 err{};
    err.size = static_cast<uint32_t>(sizeof(err));
    api->error_init(&err);

    sa3_context_config_v1 cfg{};
    cfg.size = static_cast<uint32_t>(sizeof(cfg));
    api->context_config_init(&cfg);
    cfg.models_dir = modelsDir.c_str();
    cfg.variant = "small-music";
    cfg.dit_encoding = "q4_k_m";
    cfg.text_encoder_encoding = "q8_0";
    cfg.autoencoder_encoding = "q4_k_m";
    cfg.device = "cpu";
    cfg.cpu_threads = threads > 0 ? threads : 4;

    sa3_context* ctx = nullptr;
    const sa3_status_v1 createSt = api->context_create(&cfg, &ctx, &err);
    if (createSt != SA3_STATUS_OK_V1 || !ctx) {
        std::string msg = err.message[0]
            ? (std::string(err.message) + " (status=" + std::to_string(static_cast<int>(createSt)) + ")")
            : ("Error cargando modelos Stable Audio 3 (status=" + std::to_string(static_cast<int>(createSt)) + ", dir=" + modelsDir + ").");
        return env->NewStringUTF(msg.c_str());
    }

    sa3_request_v1 req{};
    req.size = static_cast<uint32_t>(sizeof(req));
    api->request_init(&req);
    req.operation = SA3_OPERATION_GENERATE_V1;
    req.prompt = prompt.c_str();
    req.duration_seconds = durationSec > 1.0 ? durationSec : 6.0;
    req.steps = steps > 0 ? steps : 12;
    req.seed = seed;
    req.residency = SA3_RESIDENCY_FRUGAL_V1;

    sa3_result_v1 res{};
    res.size = static_cast<uint32_t>(sizeof(res));
    api->result_init(&res);

    const sa3_status_v1 st = api->generate(ctx, &req, &res, &err);
    if (st != SA3_STATUS_OK_V1 || !res.samples || res.n_samples == 0) {
        std::string msg = err.message[0] ? err.message : "Error generando audio con sa3.cpp.";
        api->result_free(&res);
        api->context_destroy(ctx);
        return env->NewStringUTF(msg.c_str());
    }

    const bool wrote = write_wav_pcm16(outWav.c_str(), res.samples, res.n_samples, res.n_channels, res.sample_rate);
    api->result_free(&res);
    api->context_destroy(ctx);

    if (!wrote) {
        return env->NewStringUTF("No se pudo escribir el archivo WAV de salida.");
    }
    return nullptr;
}
