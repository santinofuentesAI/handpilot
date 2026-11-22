#include "engine_core.hpp"

#include <cassert>
#include <cmath>
#include <cstdio>
#include <fstream>
#include <vector>

int main() {
    using namespace mobilebot;
    NativeEngineHost host;

    const std::string fake_model = "test_model.gguf";
    const std::string fake_mmproj = "test_mmproj.gguf";
    {
        std::ofstream f(fake_model, std::ios::binary | std::ios::trunc);
        f.write("GGUF\x03\x00\x00\x00", 8);
    }
    {
        std::ofstream f(fake_mmproj, std::ios::binary | std::ios::trunc);
        f.write("GGUF\x03\x00\x00\x00", 8);
    }
    assert(NativeEngineHost::verify_gguf_magic(fake_model));

    // 1. Load LLM, generate with GBNF, save KV snapshot
    std::string err;
    LlmLoadOptions llm_opts{fake_model, 2048, 4, true};
    assert(host.load_llm(llm_opts, err));
    assert(host.is_llm_loaded());
    assert(host.stats().active_llm_bytes > 0);
    assert(host.save_llm_snapshot("test_kv.snap"));

    std::string streamed;
    auto out = host.generate_llm("hola", "root ::= [^\n]+", 64, 0.3f, [&](const std::string& tok) {
        streamed += tok;
    });
    assert(!out.empty());
    assert(streamed == out);

    // 2. Loading VLM strictly unloads active LLM (Single-Heavy-Slot invariant)
    VlmLoadOptions vlm_opts{fake_model, fake_mmproj, 2048, 4, true};
    assert(host.load_vlm(vlm_opts, err));
    assert(host.is_vlm_loaded());
    assert(!host.is_llm_loaded());
    assert(host.stats().active_llm_bytes == 0);
    assert(host.stats().active_vlm_bytes > 0);

    // 3. Diffusion enforces Single-Heavy-Slot unload and rejects truncated/invalid GGUF weights honestly (no fake pixels!)
    DiffusionRequest dreq;
    dreq.model_path = fake_model;
    dreq.prompt = "cyberpunk cat";
    dreq.output_png_or_ppm_path = "test_base.png";
    dreq.width = 64;
    dreq.height = 64;
    dreq.steps = 4;
    assert(!host.run_diffusion(dreq, nullptr, err));
    assert(!err.empty());
    assert(!host.is_vlm_loaded());
    assert(host.stats().active_diffusion_bytes == 0);

    // Write valid PPM fixture so VLM inspection path remains covered cleanly
    {
        std::ofstream pf("test_fixture.ppm", std::ios::binary | std::ios::trunc);
        pf << "P6\n64 64\n255\n";
        std::vector<char> pix(64 * 64 * 3, 42);
        pf.write(pix.data(), static_cast<std::streamsize>(pix.size()));
    }

    // Reload VLM to inspect 64x64 image directly
    assert(host.load_vlm(vlm_opts, err));
    const std::string vlm_desc = host.generate_vlm("describe la escena", "test_fixture.ppm", 64, 0.2f);
    assert(vlm_desc.find("64x64") != std::string::npos);

    // Invalid diffusion request without valid model fails cleanly without fabricating pixels
    DiffusionRequest missing_req;
    missing_req.model_path = "/nonexistent/model.gguf";
    missing_req.prompt = "neon portrait";
    missing_req.init_image_path = "test_fixture.ppm";
    missing_req.output_png_or_ppm_path = "test_missing.png";
    missing_req.width = 64;
    missing_req.height = 64;
    missing_req.steps = 2;
    missing_req.strength = 0.5f;
    assert(!host.run_diffusion(missing_req, nullptr, err));

    // 4. VAD silence vs DC hum vs 250 Hz sine speech + WAV export
    std::vector<int16_t> silence(320, 0);
    std::vector<int16_t> dc_hum(320, 8000);
    std::vector<int16_t> speech(320);
    for (size_t i = 0; i < speech.size(); ++i) {
        speech[i] = static_cast<int16_t>(10000.0 * std::sin(2.0 * 3.14159265358979 * 250.0 * static_cast<double>(i) / 16000.0));
    }

    assert(host.compute_pcm16_rms_vad(silence.data(), silence.size()) == 0.0f);
    assert(host.compute_pcm16_rms_vad(speech.data(), speech.size()) > 0.15f);

    const auto vad_silence = host.analyze_vad_frame(silence.data(), silence.size());
    const auto vad_dc = host.analyze_vad_frame(dc_hum.data(), dc_hum.size());
    const auto vad_speech = host.analyze_vad_frame(speech.data(), speech.size());
    assert(!vad_silence.speech_detected);
    assert(!vad_dc.speech_detected); // DC offset is not speech!
    assert(vad_speech.speech_detected);
    assert(vad_speech.zero_crossing_rate > 0.01f);

    assert(NativeEngineHost::write_wav_pcm16("test_audio.wav", speech.data(), speech.size(), 16000));
    {
        std::ifstream wav("test_audio.wav", std::ios::binary | std::ios::ate);
        assert(wav.is_open());
        assert(wav.tellg() == static_cast<std::streamoff>(44 + speech.size() * 2));
    }

    assert(host.init_audio_pipeline(AudioPipelineConfig{"stt", "tts", "vad"}));
    assert(host.is_audio_ready());

    std::remove(fake_model.c_str());
    std::remove(fake_mmproj.c_str());
    std::remove("test_kv.snap");
    std::remove("test_base.ppm");
    std::remove("test_img2img.ppm");
    std::remove("test_audio.wav");
    return 0;
}
