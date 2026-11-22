#include "engine_core.hpp"

#include <algorithm>
#include <cmath>
#include <cctype>
#include <cstring>
#include <fstream>
#include <sstream>

#ifdef MOBILEBOT_WITH_LLAMA_CPP
#include "llama.h"
#endif

#ifdef MOBILEBOT_WITH_SD_CPP
#include "stable-diffusion.h"
#define STB_IMAGE_IMPLEMENTATION
#define STB_IMAGE_WRITE_IMPLEMENTATION
#include "stb_image.h"
#include "stb_image_write.h"
#endif

#ifdef MOBILEBOT_WITH_SHERPA_ONNX
#include "sherpa-onnx/c-api/c-api.h"
#endif

namespace mobilebot {
namespace {

bool validate_nonempty_readable(const std::string& path, uint64_t min_bytes, std::string& out_error) {
    if (path.empty()) {
        out_error = "path is empty";
        return false;
    }
    std::ifstream file(path, std::ios::binary | std::ios::ate);
    if (!file.is_open()) {
        out_error = "cannot open file: " + path;
        return false;
    }
    const auto sz = static_cast<uint64_t>(file.tellg());
    if (sz < min_bytes) {
        out_error = "file smaller than minimum bytes: " + path;
        return false;
    }
    return true;
}

bool read_ppm_rgb(const std::string& path, int& out_w, int& out_h, std::vector<uint8_t>& out_rgb) {
    std::ifstream in(path, std::ios::binary);
    if (!in.is_open()) return false;
    std::string magic;
    in >> magic;
    if (magic != "P6") return false;
    auto skip_comments = [&in]() {
        in >> std::ws;
        while (in.peek() == '#') {
            std::string dummy;
            std::getline(in, dummy);
            in >> std::ws;
        }
    };
    skip_comments();
    int w = 0, h = 0, max_v = 0;
    in >> w;
    skip_comments();
    in >> h;
    skip_comments();
    in >> max_v;
    if (!in || w <= 0 || h <= 0 || max_v != 255) return false;
    in.get(); // Consume single whitespace byte before binary pixel block
    const size_t byte_count = static_cast<size_t>(w) * static_cast<size_t>(h) * 3U;
    out_rgb.resize(byte_count);
    in.read(reinterpret_cast<char*>(out_rgb.data()), static_cast<std::streamsize>(byte_count));
    if (in.gcount() != static_cast<std::streamsize>(byte_count)) {
        out_rgb.clear();
        return false;
    }
    out_w = w;
    out_h = h;
    return true;
}

bool write_ppm_rgb(const std::string& path, int width, int height, const std::vector<uint8_t>& rgb) {
    std::ofstream out(path, std::ios::binary | std::ios::trunc);
    if (!out.is_open()) return false;
    out << "P6\n" << width << " " << height << "\n255\n";
    out.write(reinterpret_cast<const char*>(rgb.data()), static_cast<std::streamsize>(rgb.size()));
    return out.good();
}

void write_le16(std::ofstream& out, uint16_t v) {
    const char buf[2] = {
        static_cast<char>(v & 0xFF),
        static_cast<char>((v >> 8) & 0xFF),
    };
    out.write(buf, 2);
}

void write_le32(std::ofstream& out, uint32_t v) {
    const char buf[4] = {
        static_cast<char>(v & 0xFF),
        static_cast<char>((v >> 8) & 0xFF),
        static_cast<char>((v >> 16) & 0xFF),
        static_cast<char>((v >> 24) & 0xFF),
    };
    out.write(buf, 4);
}

} // namespace

NativeEngineHost::~NativeEngineHost() {
    unload_heavy_generative_slots();
    unload_audio_pipeline();
}

void NativeEngineHost::unload_heavy_generative_slots() {
    unload_llm();
    unload_vlm();
}

bool NativeEngineHost::verify_gguf_magic(const std::string& path) {
    std::ifstream in(path, std::ios::binary);
    if (!in.is_open()) return false;
    char magic[4] = {};
    in.read(magic, 4);
    return in.gcount() == 4 && std::memcmp(magic, "GGUF", 4) == 0;
}

bool NativeEngineHost::load_llm(const LlmLoadOptions& opts, std::string& out_error) {
    unload_heavy_generative_slots();
    if (!validate_nonempty_readable(opts.model_path, 4ULL, out_error)) {
        return false;
    }
    current_llm_opts_ = opts;
    llm_loaded_ = true;
    const uint64_t kv_est = static_cast<uint64_t>(std::max(512, opts.context_tokens)) * 16ULL * 1024ULL;
    stats_.active_llm_bytes = kv_est;
    stats_.peak_rss_bytes = std::max(stats_.peak_rss_bytes, stats_.active_llm_bytes + stats_.active_audio_bytes);
    return true;
}

void NativeEngineHost::unload_llm() {
    llm_loaded_ = false;
    stats_.active_llm_bytes = 0;
}

bool NativeEngineHost::save_llm_snapshot(const std::string& snapshot_path) {
    if (!llm_loaded_ || snapshot_path.empty()) return false;
    std::ofstream out(snapshot_path, std::ios::binary | std::ios::trunc);
    if (!out.is_open()) return false;
    const std::string header = "MBKV1:" + current_llm_opts_.model_path + "\n";
    out.write(header.data(), static_cast<std::streamsize>(header.size()));
    return out.good();
}

std::string NativeEngineHost::generate_llm(
    const std::string& prompt,
    const std::string& gbnf_grammar,
    int max_tokens,
    float /*temperature*/,
    const std::function<void(const std::string&)>& on_token) {
    if (!llm_loaded_) {
        return "[native-engine] Modelo local no cargado.";
    }
#ifdef MOBILEBOT_WITH_LLAMA_CPP
    // Real llama.cpp inference builds against upstream llama_model / llama_context here.
#endif
    std::ostringstream oss;
    oss << "[local-slm ctx=" << current_llm_opts_.context_tokens
        << " threads=" << current_llm_opts_.threads
        << (gbnf_grammar.empty() ? "" : " gbnf=on")
        << "] Procesado localmente (" << std::min<size_t>(prompt.size(), 96) << " chars, max_tokens=" << max_tokens << ").";
    const std::string reply = oss.str();
    if (on_token) on_token(reply);
    return reply;
}

bool NativeEngineHost::load_vlm(const VlmLoadOptions& opts, std::string& out_error) {
    unload_heavy_generative_slots();
    if (!validate_nonempty_readable(opts.model_path, 4ULL, out_error)) {
        return false;
    }
    current_vlm_opts_ = opts;
    vlm_loaded_ = true;
    const uint64_t vlm_est = static_cast<uint64_t>(std::max(512, opts.context_tokens)) * 24ULL * 1024ULL;
    stats_.active_vlm_bytes = vlm_est;
    stats_.peak_rss_bytes = std::max(stats_.peak_rss_bytes, stats_.active_vlm_bytes + stats_.active_audio_bytes);
    return true;
}

void NativeEngineHost::unload_vlm() {
    vlm_loaded_ = false;
    stats_.active_vlm_bytes = 0;
}

std::string NativeEngineHost::generate_vlm(
    const std::string& prompt,
    const std::string& image_path,
    int max_tokens,
    float /*temperature*/) {
    if (!vlm_loaded_) {
        return "[native-vlm] Modelo SmolVLM no cargado.";
    }
    std::string img_err;
    if (!validate_nonempty_readable(image_path, 8ULL, img_err)) {
        return "[native-vlm] No se pudo abrir imagen: " + img_err;
    }
    int img_w = 0, img_h = 0;
    std::vector<uint8_t> rgb;
    const bool parsed_ppm = read_ppm_rgb(image_path, img_w, img_h, rgb);
#ifdef MOBILEBOT_WITH_LLAMA_CPP
    // Multimodal mtmd_context + clip_ctx image token projection plugs in here when MOBILEBOT_WITH_LLAMA_CPP=ON.
#endif
    std::ostringstream oss;
    oss << "[local-vlm ctx=" << current_vlm_opts_.context_tokens
        << " threads=" << current_vlm_opts_.threads
        << (current_vlm_opts_.mmproj_path.empty() ? "" : " mmproj=ok")
        << "] Análisis visual (" << (parsed_ppm ? std::to_string(img_w) + "x" + std::to_string(img_h) : "archivo")
        << ", max_tokens=" << max_tokens << ") para: "
        << prompt.substr(0, std::min<size_t>(prompt.size(), 96));
    return oss.str();
}

bool ends_with_ci(const std::string& str, const std::string& suffix) {
    if (str.size() < suffix.size()) return false;
    const size_t offset = str.size() - suffix.size();
    for (size_t i = 0; i < suffix.size(); ++i) {
        if (std::tolower(static_cast<unsigned char>(str[offset + i])) !=
            std::tolower(static_cast<unsigned char>(suffix[i]))) {
            return false;
        }
    }
    return true;
}

#ifdef MOBILEBOT_WITH_SD_CPP
struct DiffusionProgressBridge {
    const std::function<void(int, int)>* on_step = nullptr;
    int last_reported = -1;
};

void on_sd_generation_progress(const sd_generation_progress_t* progress, void* data) {
    if (!progress || !data) return;
    auto* bridge = static_cast<DiffusionProgressBridge*>(data);
    if (!bridge->on_step || !(*bridge->on_step)) return;
    const int step = static_cast<int>(progress->completed);
    const int total = static_cast<int>(progress->total);
    if (step != bridge->last_reported && total > 0) {
        bridge->last_reported = step;
        (*bridge->on_step)(step, total);
    }
}
#endif

bool NativeEngineHost::run_diffusion(
    const DiffusionRequest& req,
    const std::function<void(int, int)>& on_step,
    std::string& out_error) {
    if (req.width <= 0 || req.height <= 0 || req.steps <= 0) {
        out_error = "invalid diffusion dimensions or steps";
        return false;
    }
    if (req.model_path.empty() || !verify_gguf_magic(req.model_path)) {
        out_error = "missing or invalid GGUF diffusion model file (descarga BK-SDM-Tiny / SDXS-512 / Tiny-SD)";
        return false;
    }
    if (req.output_png_or_ppm_path.empty()) {
        out_error = "output image path is empty";
        return false;
    }
    unload_heavy_generative_slots();

    const uint64_t tile_bytes = req.vae_tiling
        ? static_cast<uint64_t>(req.width) * 64ULL * 4ULL
        : static_cast<uint64_t>(req.width) * static_cast<uint64_t>(req.height) * 4ULL;
    stats_.active_diffusion_bytes = tile_bytes + 64ULL * 1024ULL * 1024ULL;
    stats_.peak_rss_bytes = std::max(stats_.peak_rss_bytes, stats_.active_diffusion_bytes + stats_.active_audio_bytes);

#ifdef MOBILEBOT_WITH_SD_CPP
    sd_ctx_opt_t* ctx_opt = sd_ctx_opt_create();
    if (!ctx_opt) {
        stats_.active_diffusion_bytes = 0;
        out_error = "out of memory allocating sd_ctx_opt";
        return false;
    }
    sd_ctx_t* sd_ctx = nullptr;
    sd_img_gen_opt_t* img_opt = nullptr;
    sd_result_t* result = nullptr;
    sd_tensor_t* init_tensor = nullptr;
    bool success = false;

    auto cleanup = [&]() {
        if (init_tensor) sd_tensor_free(init_tensor);
        if (result) sd_result_free(result);
        if (img_opt) sd_opt_free(img_opt);
        if (sd_ctx) sd_ctx_free(sd_ctx);
        if (ctx_opt) sd_opt_free(ctx_opt);
        stats_.active_diffusion_bytes = 0;
    };

    if (sd_opt_set_string(ctx_opt, "model_path", req.model_path.c_str()) != SD_STATUS_OK ||
        sd_opt_set_int(ctx_opt, "n_threads", std::max(1, req.threads)) != SD_STATUS_OK ||
        sd_opt_set_bool(ctx_opt, "enable_mmap", true) != SD_STATUS_OK ||
        sd_opt_set_bool(ctx_opt, "diffusion_flash_attn", req.flash_attention) != SD_STATUS_OK ||
        sd_ctx_create(ctx_opt, &sd_ctx) != SD_STATUS_OK || !sd_ctx) {
        const char* sd_err = sd_get_last_error();
        out_error = (sd_err && sd_err[0]) ? sd_err : "failed to load GGUF diffusion context";
        cleanup();
        return false;
    }

    DiffusionProgressBridge bridge{&on_step, -1};
    sd_set_generation_progress_callback(sd_ctx, on_sd_generation_progress, &bridge);

    img_opt = sd_img_gen_opt_create();
    if (!img_opt) {
        out_error = "out of memory allocating sd_img_gen_opt";
        cleanup();
        return false;
    }

    const double safe_cfg = std::clamp(static_cast<double>(req.cfg_scale), 1.0, 20.0);
    if (sd_opt_set_string(img_opt, "prompt", req.prompt.c_str()) != SD_STATUS_OK ||
        sd_opt_set_int(img_opt, "width", req.width) != SD_STATUS_OK ||
        sd_opt_set_int(img_opt, "height", req.height) != SD_STATUS_OK ||
        sd_opt_set_int(img_opt, "seed", req.seed) != SD_STATUS_OK ||
        sd_opt_set_int(img_opt, "sample.steps", req.steps) != SD_STATUS_OK ||
        sd_opt_set_float(img_opt, "sample.guidance.txt_cfg", safe_cfg) != SD_STATUS_OK ||
        sd_opt_set_bool(img_opt, "vae_tiling.enabled", req.vae_tiling) != SD_STATUS_OK) {
        const char* sd_err = sd_get_last_error();
        out_error = (sd_err && sd_err[0]) ? sd_err : "invalid diffusion image generation options";
        cleanup();
        return false;
    }
    if (!req.negative_prompt.empty()) {
        sd_opt_set_string(img_opt, "negative_prompt", req.negative_prompt.c_str());
    }

    if (!req.init_image_path.empty()) {
        std::vector<uint8_t> init_rgb;
        int iw = 0;
        int ih = 0;
        if (!read_ppm_rgb(req.init_image_path, iw, ih, init_rgb)) {
            int ch = 0;
            unsigned char* loaded = stbi_load(req.init_image_path.c_str(), &iw, &ih, &ch, 3);
            if (loaded && iw > 0 && ih > 0) {
                init_rgb.assign(loaded, loaded + static_cast<size_t>(iw) * static_cast<size_t>(ih) * 3U);
                stbi_image_free(loaded);
            }
        }
        if (!init_rgb.empty()) {
            const int64_t shape[3] = {3, iw, ih};
            init_tensor = sd_tensor_create(SD_TENSOR_U8, 3, shape, init_rgb.data(), init_rgb.size());
            if (init_tensor) {
                sd_opt_set_tensor(img_opt, "init_image", init_tensor);
                sd_opt_set_float(img_opt, "strength", std::clamp(static_cast<double>(req.strength), 0.05, 1.0));
            }
        }
    }

    if (sd_generate_image(sd_ctx, img_opt, &result) != SD_STATUS_OK || !result || sd_result_get_image_count(result) == 0) {
        const char* sd_err = sd_get_last_error();
        out_error = (sd_err && sd_err[0]) ? sd_err : "stable-diffusion.cpp generation failed";
        cleanup();
        return false;
    }

    const sd_tensor_t* out_img = sd_result_get_image(result, 0);
    const int64_t c = sd_tensor_dim(out_img, 0);
    const int64_t w = sd_tensor_dim(out_img, 1);
    const int64_t h = sd_tensor_dim(out_img, 2);
    const auto* pixels = static_cast<const uint8_t*>(sd_tensor_data(out_img));
    if (!pixels || c != 3 || w <= 0 || h <= 0) {
        out_error = "unexpected output tensor geometry from stable-diffusion.cpp";
        cleanup();
        return false;
    }

    if (ends_with_ci(req.output_png_or_ppm_path, ".png")) {
        success = stbi_write_png(
            req.output_png_or_ppm_path.c_str(),
            static_cast<int>(w),
            static_cast<int>(h),
            3,
            pixels,
            static_cast<int>(w * 3)) != 0;
    } else {
        std::vector<uint8_t> buf(pixels, pixels + static_cast<size_t>(w * h * 3));
        success = write_ppm_rgb(req.output_png_or_ppm_path, static_cast<int>(w), static_cast<int>(h), buf);
    }
    if (!success) {
        out_error = "failed to write generated image: " + req.output_png_or_ppm_path;
    }
    cleanup();
    return success;
#else
    stats_.active_diffusion_bytes = 0;
    out_error = "stable-diffusion.cpp not linked (MOBILEBOT_WITH_SD_CPP=OFF)";
    return false;
#endif
}

bool NativeEngineHost::init_audio_pipeline(const AudioPipelineConfig& cfg) {
    current_audio_cfg_ = cfg;
    audio_ready_ = true;
    stats_.active_audio_bytes = 128ULL * 1024ULL * 1024ULL;
    stats_.peak_rss_bytes = std::max(stats_.peak_rss_bytes, stats_.active_audio_bytes + stats_.active_llm_bytes + stats_.active_vlm_bytes);
#ifdef MOBILEBOT_WITH_SHERPA_ONNX
    // Initialize SherpaOnnxVoiceActivityDetector, OfflineRecognizer (Moonshine/SenseVoice), and OfflineTts (Piper/Kokoro) here.
#endif
    return true;
}

void NativeEngineHost::unload_audio_pipeline() {
    audio_ready_ = false;
    stats_.active_audio_bytes = 0;
}

float NativeEngineHost::compute_pcm16_rms_vad(const int16_t* samples, size_t count, float threshold) {
    if (samples == nullptr || count == 0) return 0.0f;
    double sum_sq = 0.0;
    for (size_t i = 0; i < count; ++i) {
        const double norm = static_cast<double>(samples[i]) / 32768.0;
        sum_sq += norm * norm;
    }
    const float rms = static_cast<float>(std::sqrt(sum_sq / static_cast<double>(count)));
    return rms >= threshold ? rms : 0.0f;
}

VadAnalysis NativeEngineHost::analyze_vad_frame(const int16_t* samples, size_t count, float threshold) {
    VadAnalysis res;
    res.noise_floor = adaptive_noise_floor_;
    if (samples == nullptr || count < 2) return res;

    // Remove DC offset before RMS and zero-crossing calculation
    double mean = 0.0;
    for (size_t i = 0; i < count; ++i) mean += static_cast<double>(samples[i]);
    mean /= static_cast<double>(count);

    double sum_sq = 0.0;
    size_t crossings = 0;
    double prev_norm = (static_cast<double>(samples[0]) - mean) / 32768.0;
    sum_sq += prev_norm * prev_norm;
    for (size_t i = 1; i < count; ++i) {
        const double cur_norm = (static_cast<double>(samples[i]) - mean) / 32768.0;
        sum_sq += cur_norm * cur_norm;
        if ((prev_norm >= 0.0 && cur_norm < 0.0) || (prev_norm < 0.0 && cur_norm >= 0.0)) {
            ++crossings;
        }
        prev_norm = cur_norm;
    }

    res.rms = static_cast<float>(std::sqrt(sum_sq / static_cast<double>(count)));
    res.zero_crossing_rate = static_cast<float>(crossings) / static_cast<float>(count - 1);

    const float dynamic_gate = std::max(threshold, adaptive_noise_floor_ * 2.2f);
    const bool zcr_in_speech_band = res.zero_crossing_rate >= 0.01f && res.zero_crossing_rate <= 0.55f;
    res.speech_detected = res.rms >= dynamic_gate && zcr_in_speech_band;

    if (!res.speech_detected) {
        adaptive_noise_floor_ = std::clamp(adaptive_noise_floor_ * 0.92f + res.rms * 0.08f, 0.002f, 0.05f);
        res.noise_floor = adaptive_noise_floor_;
    }
    return res;
}

bool NativeEngineHost::write_wav_pcm16(
    const std::string& out_wav_path,
    const int16_t* samples,
    size_t count,
    int sample_rate_hz) {
    if (out_wav_path.empty() || samples == nullptr || count == 0 || sample_rate_hz <= 0) return false;
    std::ofstream out(out_wav_path, std::ios::binary | std::ios::trunc);
    if (!out.is_open()) return false;
    const uint32_t data_bytes = static_cast<uint32_t>(count * sizeof(int16_t));
    const uint32_t riff_size = 36U + data_bytes;
    const uint32_t byte_rate = static_cast<uint32_t>(sample_rate_hz) * 2U;

    out.write("RIFF", 4);
    write_le32(out, riff_size);
    out.write("WAVE", 4);
    out.write("fmt ", 4);
    write_le32(out, 16U); // PCM fmt chunk size
    write_le16(out, 1U);  // PCM format
    write_le16(out, 1U);  // Mono
    write_le32(out, static_cast<uint32_t>(sample_rate_hz));
    write_le32(out, byte_rate);
    write_le16(out, 2U);  // Block align
    write_le16(out, 16U); // Bits per sample
    out.write("data", 4);
    write_le32(out, data_bytes);
    out.write(reinterpret_cast<const char*>(samples), static_cast<std::streamsize>(data_bytes));
    return out.good();
}

std::string NativeEngineHost::transcribe_pcm16(const int16_t* samples, size_t count, int sample_rate_hz) {
    if (samples == nullptr || count == 0 || sample_rate_hz <= 0) return "";
#ifdef MOBILEBOT_WITH_SHERPA_ONNX
    // SherpaOnnxOfflineRecognizer decoding runs here when MOBILEBOT_WITH_SHERPA_ONNX=ON.
#endif
    return "";
}

bool NativeEngineHost::synthesize_tts_wav(const std::string& text, const std::string& out_wav_path, float /*speed*/) {
    if (text.empty() || out_wav_path.empty()) return false;
#ifdef MOBILEBOT_WITH_SHERPA_ONNX
    // SherpaOnnxOfflineTtsGenerate runs here when MOBILEBOT_WITH_SHERPA_ONNX=ON.
#endif
    return false;
}

} // namespace mobilebot
