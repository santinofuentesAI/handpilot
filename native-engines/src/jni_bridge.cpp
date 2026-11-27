#include <jni.h>
#include "engine_core.hpp"
#include <string>
#include <vector>

namespace {
std::string to_std_string(JNIEnv* env, jstring str) {
    if (str == nullptr) return "";
    const char* chars = env->GetStringUTFChars(str, nullptr);
    std::string out(chars ? chars : "");
    if (chars) env->ReleaseStringUTFChars(str, chars);
    return out;
}
} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_mobilebot_app_nativebridge_NativeEngineBridge_nativeCreateHost(JNIEnv*, jobject) {
    return reinterpret_cast<jlong>(new mobilebot::NativeEngineHost());
}

JNIEXPORT void JNICALL
Java_com_mobilebot_app_nativebridge_NativeEngineBridge_nativeDestroyHost(JNIEnv*, jobject, jlong ptr) {
    delete reinterpret_cast<mobilebot::NativeEngineHost*>(ptr);
}

JNIEXPORT jboolean JNICALL
Java_com_mobilebot_app_nativebridge_NativeEngineBridge_nativeLoadLlm(
    JNIEnv* env, jobject, jlong ptr, jstring modelPath, jint ctxTokens, jint threads) {
    auto* host = reinterpret_cast<mobilebot::NativeEngineHost*>(ptr);
    if (!host) return JNI_FALSE;
    mobilebot::LlmLoadOptions opts;
    opts.model_path = to_std_string(env, modelPath);
    opts.context_tokens = ctxTokens;
    opts.threads = threads;
    std::string err;
    return host->load_llm(opts, err) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_mobilebot_app_nativebridge_NativeEngineBridge_nativeUnloadLlm(JNIEnv*, jobject, jlong ptr) {
    auto* host = reinterpret_cast<mobilebot::NativeEngineHost*>(ptr);
    if (host) host->unload_llm();
}

JNIEXPORT jboolean JNICALL
Java_com_mobilebot_app_nativebridge_NativeEngineBridge_nativeSaveSnapshot(
    JNIEnv* env, jobject, jlong ptr, jstring path) {
    auto* host = reinterpret_cast<mobilebot::NativeEngineHost*>(ptr);
    if (!host) return JNI_FALSE;
    return host->save_llm_snapshot(to_std_string(env, path)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_mobilebot_app_nativebridge_NativeEngineBridge_nativeGenerateLlm(
    JNIEnv* env, jobject, jlong ptr, jstring prompt, jstring gbnf, jint maxTokens, jfloat temp) {
    auto* host = reinterpret_cast<mobilebot::NativeEngineHost*>(ptr);
    if (!host) return env->NewStringUTF("");
    const std::string res = host->generate_llm(
        to_std_string(env, prompt),
        to_std_string(env, gbnf),
        maxTokens,
        temp,
        nullptr);
    return env->NewStringUTF(res.c_str());
}

JNIEXPORT jboolean JNICALL
Java_com_mobilebot_app_nativebridge_NativeEngineBridge_nativeLoadVlm(
    JNIEnv* env, jobject, jlong ptr, jstring modelPath, jstring mmprojPath, jint ctxTokens, jint threads) {
    auto* host = reinterpret_cast<mobilebot::NativeEngineHost*>(ptr);
    if (!host) return JNI_FALSE;
    mobilebot::VlmLoadOptions opts;
    opts.model_path = to_std_string(env, modelPath);
    opts.mmproj_path = to_std_string(env, mmprojPath);
    opts.context_tokens = ctxTokens;
    opts.threads = threads;
    std::string err;
    return host->load_vlm(opts, err) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_mobilebot_app_nativebridge_NativeEngineBridge_nativeUnloadVlm(JNIEnv*, jobject, jlong ptr) {
    auto* host = reinterpret_cast<mobilebot::NativeEngineHost*>(ptr);
    if (host) host->unload_vlm();
}

JNIEXPORT jstring JNICALL
Java_com_mobilebot_app_nativebridge_NativeEngineBridge_nativeGenerateVlm(
    JNIEnv* env, jobject, jlong ptr, jstring prompt, jstring imagePath, jint maxTokens, jfloat temp) {
    auto* host = reinterpret_cast<mobilebot::NativeEngineHost*>(ptr);
    if (!host) return env->NewStringUTF("");
    const std::string res = host->generate_vlm(
        to_std_string(env, prompt),
        to_std_string(env, imagePath),
        maxTokens,
        temp);
    return env->NewStringUTF(res.c_str());
}

JNIEXPORT jboolean JNICALL
Java_com_mobilebot_app_nativebridge_NativeEngineBridge_nativeRunDiffusion(
    JNIEnv* env,
    jobject,
    jlong ptr,
    jstring modelPath,
    jstring prompt,
    jstring negativePrompt,
    jstring initImagePath,
    jstring outPath,
    jint width,
    jint height,
    jint steps,
    jfloat cfgScale,
    jfloat strength,
    jlong seed,
    jint threads,
    jobject stepCallback) {
    auto* host = reinterpret_cast<mobilebot::NativeEngineHost*>(ptr);
    if (!host) return JNI_FALSE;
    mobilebot::DiffusionRequest req;
    req.model_path = to_std_string(env, modelPath);
    req.prompt = to_std_string(env, prompt);
    req.negative_prompt = to_std_string(env, negativePrompt);
    req.init_image_path = to_std_string(env, initImagePath);
    req.output_png_or_ppm_path = to_std_string(env, outPath);
    req.width = width;
    req.height = height;
    req.steps = steps;
    req.cfg_scale = cfgScale;
    req.strength = strength;
    req.seed = seed;
    req.threads = threads > 0 ? threads : 4;

    jmethodID onStepMethod = nullptr;
    if (stepCallback != nullptr) {
        jclass cls = env->GetObjectClass(stepCallback);
        if (cls != nullptr) {
            onStepMethod = env->GetMethodID(cls, "onStep", "(II)V");
            env->DeleteLocalRef(cls);
        }
    }

    std::string err;
    const bool ok = host->run_diffusion(
        req,
        [&](int step, int total) {
            if (stepCallback != nullptr && onStepMethod != nullptr && !env->ExceptionCheck()) {
                env->CallVoidMethod(stepCallback, onStepMethod, static_cast<jint>(step), static_cast<jint>(total));
            }
        },
        err);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_mobilebot_app_nativebridge_NativeEngineBridge_nativeCancelDiffusion(
    JNIEnv*, jobject, jlong ptr) {
    auto* host = reinterpret_cast<mobilebot::NativeEngineHost*>(ptr);
    if (host) host->cancel_diffusion();
}

JNIEXPORT jstring JNICALL
Java_com_mobilebot_app_nativebridge_NativeEngineBridge_nativeGetLastDiffusionError(
    JNIEnv* env, jobject, jlong ptr) {
    auto* host = reinterpret_cast<mobilebot::NativeEngineHost*>(ptr);
    if (!host) return env->NewStringUTF("");
    const std::string err = host->last_diffusion_error();
    return env->NewStringUTF(err.c_str());
}

JNIEXPORT jfloat JNICALL
Java_com_mobilebot_app_nativebridge_NativeEngineBridge_nativeComputeVadRms(
    JNIEnv* env, jobject, jlong ptr, jshortArray pcm16, jfloat threshold) {
    auto* host = reinterpret_cast<mobilebot::NativeEngineHost*>(ptr);
    if (!host || pcm16 == nullptr) return 0.0f;
    jsize len = env->GetArrayLength(pcm16);
    jshort* data = env->GetShortArrayElements(pcm16, nullptr);
    float res = host->compute_pcm16_rms_vad(reinterpret_cast<const int16_t*>(data), static_cast<size_t>(len), threshold);
    env->ReleaseShortArrayElements(pcm16, data, JNI_ABORT);
    return res;
}

JNIEXPORT jfloatArray JNICALL
Java_com_mobilebot_app_nativebridge_NativeEngineBridge_nativeAnalyzeVadFrame(
    JNIEnv* env, jobject, jlong ptr, jshortArray pcm16, jfloat threshold) {
    jfloatArray outArr = env->NewFloatArray(4);
    if (!outArr) return nullptr;
    float vals[4] = {0.0f, 0.0f, 0.0f, 0.01f};
    auto* host = reinterpret_cast<mobilebot::NativeEngineHost*>(ptr);
    if (host && pcm16 != nullptr) {
        jsize len = env->GetArrayLength(pcm16);
        jshort* data = env->GetShortArrayElements(pcm16, nullptr);
        auto res = host->analyze_vad_frame(reinterpret_cast<const int16_t*>(data), static_cast<size_t>(len), threshold);
        env->ReleaseShortArrayElements(pcm16, data, JNI_ABORT);
        vals[0] = res.rms;
        vals[1] = res.zero_crossing_rate;
        vals[2] = res.speech_detected ? 1.0f : 0.0f;
        vals[3] = res.noise_floor;
    }
    env->SetFloatArrayRegion(outArr, 0, 4, vals);
    return outArr;
}

JNIEXPORT jboolean JNICALL
Java_com_mobilebot_app_nativebridge_NativeEngineBridge_nativeWriteWavPcm16(
    JNIEnv* env, jobject, jstring outPath, jshortArray pcm16, jint sampleRateHz) {
    if (pcm16 == nullptr) return JNI_FALSE;
    jsize len = env->GetArrayLength(pcm16);
    jshort* data = env->GetShortArrayElements(pcm16, nullptr);
    bool ok = mobilebot::NativeEngineHost::write_wav_pcm16(
        to_std_string(env, outPath),
        reinterpret_cast<const int16_t*>(data),
        static_cast<size_t>(len),
        sampleRateHz);
    env->ReleaseShortArrayElements(pcm16, data, JNI_ABORT);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_mobilebot_app_nativebridge_NativeEngineBridge_nativeInitAudioPipeline(
    JNIEnv* env, jobject, jlong ptr, jstring sttDir, jstring ttsDir, jstring vadPath) {
    auto* host = reinterpret_cast<mobilebot::NativeEngineHost*>(ptr);
    if (!host) return JNI_FALSE;
    mobilebot::AudioPipelineConfig cfg;
    cfg.stt_model_dir = to_std_string(env, sttDir);
    cfg.tts_model_dir = to_std_string(env, ttsDir);
    cfg.vad_model_path = to_std_string(env, vadPath);
    return host->init_audio_pipeline(cfg) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_mobilebot_app_nativebridge_NativeEngineBridge_nativeTranscribePcm16(
    JNIEnv* env, jobject, jlong ptr, jshortArray pcm16, jint sampleRateHz) {
    auto* host = reinterpret_cast<mobilebot::NativeEngineHost*>(ptr);
    if (!host || pcm16 == nullptr) return env->NewStringUTF("");
    jsize len = env->GetArrayLength(pcm16);
    jshort* data = env->GetShortArrayElements(pcm16, nullptr);
    std::string text = host->transcribe_pcm16(reinterpret_cast<const int16_t*>(data), static_cast<size_t>(len), sampleRateHz);
    env->ReleaseShortArrayElements(pcm16, data, JNI_ABORT);
    return env->NewStringUTF(text.c_str());
}

JNIEXPORT jboolean JNICALL
Java_com_mobilebot_app_nativebridge_NativeEngineBridge_nativeSynthesizeTtsWav(
    JNIEnv* env, jobject, jlong ptr, jstring text, jstring outWavPath, jfloat speed) {
    auto* host = reinterpret_cast<mobilebot::NativeEngineHost*>(ptr);
    if (!host) return JNI_FALSE;
    return host->synthesize_tts_wav(to_std_string(env, text), to_std_string(env, outWavPath), speed) ? JNI_TRUE : JNI_FALSE;
}

} // extern "C"
