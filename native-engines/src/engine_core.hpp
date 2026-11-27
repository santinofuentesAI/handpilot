#pragma once

#include <atomic>
#include <cstdint>
#include <functional>
#include <mutex>
#include <string>
#include <vector>

namespace mobilebot {

struct LlmLoadOptions {
    std::string model_path;
    int context_tokens = 2048;
    int threads = 4;
    bool use_mmap = true;
};

struct VlmLoadOptions {
    std::string model_path;
    std::string mmproj_path;
    int context_tokens = 2048;
    int threads = 4;
    bool use_mmap = true;
};

struct DiffusionRequest {
    std::string model_path;
    std::string prompt;
    std::string negative_prompt;
    std::string init_image_path; // Optional PPM/raw input for img2img
    std::string output_png_or_ppm_path;
    int width = 384;
    int height = 384;
    int steps = 4;
    float cfg_scale = 1.5f;
    float strength = 0.65f;
    int64_t seed = 42;
    int threads = 4;
    bool vae_tiling = true;
    bool flash_attention = true;
};

struct VadAnalysis {
    float rms = 0.0f;
    float zero_crossing_rate = 0.0f;
    float noise_floor = 0.01f;
    bool speech_detected = false;
};

struct AudioPipelineConfig {
    std::string stt_model_dir;
    std::string tts_model_dir;
    std::string vad_model_path;
};

struct EngineMemoryStats {
    uint64_t active_llm_bytes = 0;
    uint64_t active_vlm_bytes = 0;
    uint64_t active_diffusion_bytes = 0;
    uint64_t active_audio_bytes = 0;
    uint64_t peak_rss_bytes = 0;
};

/**
 * Native C++20 runtime slot manager enforcing Single-Heavy-Slot mutual exclusion across
 * LLM (llama.cpp), Multimodal Vision (SmolVLM/mtmd), Tiled Diffusion txt2img/img2img (stable-diffusion.cpp),
 * and Audio DSP / Sherpa-ONNX VAD + STT + TTS pipelines.
 */
class NativeEngineHost {
public:
    NativeEngineHost() = default;
    ~NativeEngineHost();

    // Text LLM slot
    bool load_llm(const LlmLoadOptions& opts, std::string& out_error);
    void unload_llm();
    bool is_llm_loaded() const { return llm_loaded_; }
    bool save_llm_snapshot(const std::string& snapshot_path);
    std::string generate_llm(
        const std::string& prompt,
        const std::string& gbnf_grammar,
        int max_tokens,
        float temperature,
        const std::function<void(const std::string&)>& on_token);

    // Multimodal Vision VLM slot (mutually exclusive with LLM & Diffusion)
    bool load_vlm(const VlmLoadOptions& opts, std::string& out_error);
    void unload_vlm();
    bool is_vlm_loaded() const { return vlm_loaded_; }
    std::string generate_vlm(
        const std::string& prompt,
        const std::string& image_path,
        int max_tokens,
        float temperature);

    // Tiled Diffusion slot (txt2img + img2img)
    bool run_diffusion(
        const DiffusionRequest& req,
        const std::function<void(int, int)>& on_step,
        std::string& out_error);
    void cancel_diffusion();
    std::string last_diffusion_error() const;

    // Audio VAD + WAV + Sherpa-ONNX STT/TTS hooks
    bool init_audio_pipeline(const AudioPipelineConfig& cfg);
    void unload_audio_pipeline();
    bool is_audio_ready() const { return audio_ready_; }
    float compute_pcm16_rms_vad(const int16_t* samples, size_t count, float threshold = 0.025f);
    VadAnalysis analyze_vad_frame(const int16_t* samples, size_t count, float threshold = 0.022f);
    static bool write_wav_pcm16(
        const std::string& out_wav_path,
        const int16_t* samples,
        size_t count,
        int sample_rate_hz = 16000);
    std::string transcribe_pcm16(const int16_t* samples, size_t count, int sample_rate_hz = 16000);
    bool synthesize_tts_wav(const std::string& text, const std::string& out_wav_path, float speed = 1.0f);

    EngineMemoryStats stats() const { return stats_; }

    static bool verify_gguf_magic(const std::string& path);

private:
    void unload_heavy_generative_slots();

    bool llm_loaded_ = false;
    bool vlm_loaded_ = false;
    bool audio_ready_ = false;
    float adaptive_noise_floor_ = 0.008f;
    LlmLoadOptions current_llm_opts_{};
    VlmLoadOptions current_vlm_opts_{};
    AudioPipelineConfig current_audio_cfg_{};
    EngineMemoryStats stats_{};
    mutable std::mutex diffusion_mu_;
    void* active_sd_ctx_ = nullptr;
    std::atomic<bool> diffusion_cancel_requested_{false};
    std::string last_diffusion_error_;
};

} // namespace mobilebot
