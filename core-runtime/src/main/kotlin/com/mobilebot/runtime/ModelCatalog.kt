package com.mobilebot.runtime

import kotlinx.serialization.Serializable

@Serializable
enum class HeavySlotType {
    NONE,
    TEXT_LLM,
    VISION_VLM,
    IMAGE_DIFFUSION,
    AUDIO_PIPELINE,
}

@Serializable
enum class ModelModality {
    TEXT_LLM,
    TOOL_ROUTER_SLM,
    VISION_VLM,
    IMAGE_DIFFUSION,
    AUDIO_STT,
    AUDIO_TTS,
    AUDIO_VAD,
    TEXT_EMBEDDING,
}

@Serializable
enum class CompatibilityStatus {
    /** Fits comfortably within the device's active RAM budget. */
    FLUID,

    /** Can run by strictly unloading any other heavy model first. */
    SWAP_REQUIRED,

    /** Exceeds safe device RAM budget and risks LMKD OOM kill. */
    BLOCKED_OOM_RISK,
}

@Serializable
data class LocalModelSpec(
    val id: String,
    val displayName: String,
    val modality: ModelModality,
    val slotType: HeavySlotType,
    val quantization: String,
    val diskSizeMb: Long,
    val estimatedPeakRamMb: Long,
    val minTier: DeviceTier,
    val supportsToolCalling: Boolean = false,
    val recommendedSteps: Int? = null,
    val recommendedResolution: Int? = null,
    val recommendedCfgScale: Float = 7.0f,
    val downloadUrl: String,
    val companionUrl: String? = null,
    val sha256: String = "",
    val notes: String = "",
    val isBundledStarter: Boolean = false,
    val bestForTasks: List<String> = emptyList(),
    val reliabilityNote: String = "",
)

/**
 * Verified catalog of lightweight on-device models targeted at 4 GB - 8 GB phones.
 */
object ModelCatalog {

    val defaultModels: List<LocalModelSpec> = listOf(
        LocalModelSpec(
            id = "starter-mini-chat",
            displayName = "Asistente Anti-Alucinación (Preinstalado ✓)",
            modality = ModelModality.TEXT_LLM,
            slotType = HeavySlotType.TEXT_LLM,
            quantization = "Built-in",
            diskSizeMb = 1L,
            estimatedPeakRamMb = 48L,
            minTier = DeviceTier.TIER_ULTRA_LITE,
            supportsToolCalling = true,
            downloadUrl = "asset://starter_models/starter-mini-chat.json",
            notes = "Enruta herramientas verificadas sin inventar datos: citas de PDFs/libros, cálculos exactos JS, terminal, OCR y DeepSearch.",
            isBundledStarter = true,
            bestForTasks = listOf("Citas de PDF/EPUB", "Cálculos exactos", "Archivos y terminal", "Búsqueda web"),
            reliabilityNote = "0% alucinación (solo datos verificados)",
        ),
        LocalModelSpec(
            id = "starter-ocr-vision",
            displayName = "Visión Objetos + OCR Google ML Kit ✓",
            modality = ModelModality.VISION_VLM,
            slotType = HeavySlotType.VISION_VLM,
            quantization = "On-Device",
            diskSizeMb = 6L,
            estimatedPeakRamMb = 95L,
            minTier = DeviceTier.TIER_ULTRA_LITE,
            downloadUrl = "asset://starter_models/starter-ocr-vision.json",
            notes = "Identifica objetos/escenas y extrae texto (OCR) de fotos, facturas y apuntes 100% offline sin descargas.",
            isBundledStarter = true,
            bestForTasks = listOf("Detectar objetos en fotos", "Extraer texto OCR", "0 MB descarga"),
            reliabilityNote = "Visión neuronal Google ML Kit local",
        ),
        LocalModelSpec(
            id = "starter-voice-dsp",
            displayName = "Voz Android + VAD C++20 ✓",
            modality = ModelModality.AUDIO_VAD,
            slotType = HeavySlotType.AUDIO_PIPELINE,
            quantization = "C++20/Android",
            diskSizeMb = 1L,
            estimatedPeakRamMb = 64L,
            minTier = DeviceTier.TIER_ULTRA_LITE,
            downloadUrl = "asset://starter_models/starter-voice-dsp.json",
            notes = "Detección de voz en C++20, dictado y lectura en voz alta con interrupción automática listos sin descarga.",
            isBundledStarter = true,
            bestForTasks = listOf("Dictado por voz", "Lectura TTS en español"),
            reliabilityNote = "Baja latencia local",
        ),
        LocalModelSpec(
            id = "bonsai-1.7b-q1_0",
            displayName = "Bonsai 1.7B (1-Bit · 236 MB)",
            modality = ModelModality.TEXT_LLM,
            slotType = HeavySlotType.TEXT_LLM,
            quantization = "Q1_0",
            diskSizeMb = 236L,
            estimatedPeakRamMb = 750L,
            minTier = DeviceTier.TIER_ULTRA_LITE,
            supportsToolCalling = true,
            downloadUrl = "https://huggingface.co/prism-ml/Bonsai-1.7B-gguf/resolve/main/Bonsai-1.7B-Q1_0.gguf",
            notes = "Modelo 1.7B ultra-compacto de 1 bit (PrismML) en solo 236 MB: arranca al instante y vuela en gama baja.",
            bestForTasks = listOf("Mínimo espacio (236 MB)", "Respuestas ultra rápidas", "Chat diario ligero"),
            reliabilityNote = "Cuantización 1-bit Q1_0 (muy veloz; ideal para conversación)",
        ),
        LocalModelSpec(
            id = "qwen3-0.6b-q4km",
            displayName = "Qwen3 0.6B (Ultra-Ligero)",
            modality = ModelModality.TEXT_LLM,
            slotType = HeavySlotType.TEXT_LLM,
            quantization = "Q4_K_M",
            diskSizeMb = 378L,
            estimatedPeakRamMb = 950L,
            minTier = DeviceTier.TIER_ULTRA_LITE,
            supportsToolCalling = true,
            downloadUrl = "https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/resolve/main/Qwen3-0.6B-Q4_K_M.gguf",
            notes = "Ideal para 4 GB RAM; muy rápido para comandos, extracción estructurada y tool calling con GBNF.",
            bestForTasks = listOf("Comandos y JSON", "Chat rápido 4 GB", "Tool calling"),
            reliabilityNote = "Alta precisión en formato y herramientas",
        ),
        LocalModelSpec(
            id = "qwen3.5-0.8b-q4km",
            displayName = "Qwen3.5 0.8B (Nueva Gen · 507 MB)",
            modality = ModelModality.TEXT_LLM,
            slotType = HeavySlotType.TEXT_LLM,
            quantization = "Q4_K_M",
            diskSizeMb = 507L,
            estimatedPeakRamMb = 1050L,
            minTier = DeviceTier.TIER_ULTRA_LITE,
            supportsToolCalling = true,
            downloadUrl = "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/Qwen3.5-0.8B-Q4_K_M.gguf",
            notes = "Nueva generación Qwen3.5 compacta (507 MB) con mejor español, cultura general y seguimiento de instrucciones.",
            bestForTasks = listOf("Preguntas generales", "Español fluido", "Asistente personal"),
            reliabilityNote = "Arquitectura Qwen3.5 optimizada para móvil",
        ),
        LocalModelSpec(
            id = "bonsai-2-2b-q2_0",
            displayName = "Ternary Bonsai 2 2B (521 MB)",
            modality = ModelModality.TEXT_LLM,
            slotType = HeavySlotType.TEXT_LLM,
            quantization = "Q2_0",
            diskSizeMb = 521L,
            estimatedPeakRamMb = 1150L,
            minTier = DeviceTier.TIER_ULTRA_LITE,
            supportsToolCalling = true,
            downloadUrl = "https://huggingface.co/prism-ml/Ternary-Bonsai-2-2B-gguf/resolve/main/Ternary-Bonsai-2-2B-Q2_0.gguf",
            notes = "Modelo ternario 2B (base Qwen3.5) de PrismML en 521 MB: gran balance entre tamaño mínimo y conocimiento general.",
            bestForTasks = listOf("Cultura general", "Resumen y chat", "2B en solo 521 MB"),
            reliabilityNote = "Ternary Bonsai 2 (Q2_0)",
        ),
        LocalModelSpec(
            id = "llama-3.2-1b-q4km",
            displayName = "Llama 3.2 1B Instruct (Meta · 770 MB)",
            modality = ModelModality.TEXT_LLM,
            slotType = HeavySlotType.TEXT_LLM,
            quantization = "Q4_K_M",
            diskSizeMb = 770L,
            estimatedPeakRamMb = 1280L,
            minTier = DeviceTier.TIER_ULTRA_LITE,
            supportsToolCalling = true,
            downloadUrl = "https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            notes = "Modelo oficial de Meta optimizado para teléfonos: sólido en preguntas generales, geografía y redacción.",
            bestForTasks = listOf("Preguntas generales", "Redacción", "Asistente personal"),
            reliabilityNote = "Llama 3.2 móvil (Q4_K_M)",
        ),
        LocalModelSpec(
            id = "gemma-3-1b-it-q40",
            displayName = "Gemma 3 1B Instruct (Recomendado)",
            modality = ModelModality.TEXT_LLM,
            slotType = HeavySlotType.TEXT_LLM,
            quantization = "Q4_K_M",
            diskSizeMb = 769L,
            estimatedPeakRamMb = 1250L,
            minTier = DeviceTier.TIER_ULTRA_LITE,
            supportsToolCalling = true,
            downloadUrl = "https://huggingface.co/ggml-org/gemma-3-1b-it-GGUF/resolve/main/gemma-3-1b-it-Q4_K_M.gguf",
            notes = "Excelente redacción en español y muy fiel al contexto cuando responde sobre tus libros PDF/RAG.",
            bestForTasks = listOf("Estudio RAG con PDFs", "Redacción en español", "Resúmenes fieles"),
            reliabilityNote = "Baja alucinación con contexto RAG",
        ),
        LocalModelSpec(
            id = "qwen3-1.7b-q4km",
            displayName = "Qwen3 1.7B (Equilibrado)",
            modality = ModelModality.TEXT_LLM,
            slotType = HeavySlotType.TEXT_LLM,
            quantization = "Q4_K_M",
            diskSizeMb = 1056L,
            estimatedPeakRamMb = 2100L,
            minTier = DeviceTier.TIER_BALANCED,
            supportsToolCalling = true,
            downloadUrl = "https://huggingface.co/unsloth/Qwen3-1.7B-GGUF/resolve/main/Qwen3-1.7B-Q4_K_M.gguf",
            notes = "Mejor razonamiento multi-paso, programación y análisis profundo en celulares de 6–8 GB.",
            bestForTasks = listOf("Programación", "Razonamiento paso a paso", "Agentes autónomos"),
            reliabilityNote = "Menor alucinación en tareas complejas",
        ),
        LocalModelSpec(
            id = "gemma-3n-e2b-q4km",
            displayName = "Gemma 3n E2B",
            modality = ModelModality.TEXT_LLM,
            slotType = HeavySlotType.TEXT_LLM,
            quantization = "Q4_K_M",
            diskSizeMb = 2887L,
            estimatedPeakRamMb = 2650L,
            minTier = DeviceTier.TIER_BALANCED,
            supportsToolCalling = true,
            downloadUrl = "https://huggingface.co/unsloth/gemma-3n-E2B-it-GGUF/resolve/main/gemma-3n-E2B-it-Q4_K_M.gguf",
            notes = "Arquitectura PLE edge optimizada para dispositivos de 6–8+ GB RAM con respuestas más ricas.",
            bestForTasks = listOf("Análisis extenso", "Escritura creativa", "Preguntas complejas"),
            reliabilityNote = "Alta fidelidad en 6–8+ GB RAM",
        ),
        LocalModelSpec(
            id = "bk-sdm-tiny-q40",
            displayName = "BK-SDM-Tiny (Ligero · 654 MB)",
            modality = ModelModality.IMAGE_DIFFUSION,
            slotType = HeavySlotType.IMAGE_DIFFUSION,
            quantization = "Q4_0",
            diskSizeMb = 654L,
            estimatedPeakRamMb = 1280L,
            minTier = DeviceTier.TIER_ULTRA_LITE,
            recommendedSteps = 6,
            recommendedResolution = 256,
            recommendedCfgScale = 4.5f,
            downloadUrl = "https://huggingface.co/Sashkanik13/bk-sdm-tiny-text2img-gguf/resolve/main/model_q4_0.gguf",
            notes = "Modelo de difusión podado (~323M U-Net + CLIP + VAE en GGUF Q4_0). Usa 6 pasos y 256px para máxima velocidad; para 5–10× más velocidad elige SDXS-512.",
            bestForTasks = listOf("Móviles 4 GB RAM", "Bajo consumo"),
            reliabilityNote = "Difusión real local (stable-diffusion.cpp)",
        ),
        LocalModelSpec(
            id = "sdxs-512-q80",
            displayName = "SDXS-512 Ultra Rápido (1 paso · 651 MB)",
            modality = ModelModality.IMAGE_DIFFUSION,
            slotType = HeavySlotType.IMAGE_DIFFUSION,
            quantization = "Q8_0",
            diskSizeMb = 651L,
            estimatedPeakRamMb = 1420L,
            minTier = DeviceTier.TIER_ULTRA_LITE,
            recommendedSteps = 1,
            recommendedResolution = 512,
            recommendedCfgScale = 1.0f,
            downloadUrl = "https://huggingface.co/concedo/sdxs-512-tinySDdistilled-GGUF/resolve/main/sdxs-512-tinySDdistilled_Q8_0.gguf",
            notes = "Recomendado para móviles: el archivo más ligero y 10× más rápido (1 solo paso nítido a 512×512 con CFG 1.0 y TAE integrado).",
            bestForTasks = listOf("Máxima velocidad (1 paso)", "Gama baja / media 4–8 GB", "Imágenes 512px nítidas"),
            reliabilityNote = "Verificado · 1 paso real (stable-diffusion.cpp)",
        ),
        LocalModelSpec(
            id = "tiny-sd-q4k",
            displayName = "Segmind Tiny-SD (Equilibrado · 739 MB)",
            modality = ModelModality.IMAGE_DIFFUSION,
            slotType = HeavySlotType.IMAGE_DIFFUSION,
            quantization = "Q4_K",
            diskSizeMb = 739L,
            estimatedPeakRamMb = 1520L,
            minTier = DeviceTier.TIER_ULTRA_LITE,
            recommendedSteps = 15,
            recommendedResolution = 512,
            downloadUrl = "https://huggingface.co/turingevo/tiny-sd-gguf/resolve/main/segmind_tiny-sd-q4_K.gguf",
            notes = "Arquitectura SD 1.5 compacta de Segmind en GGUF Q4_K con VAE tiling automático.",
            bestForTasks = listOf("Escenas detalladas 512px", "Balance calidad/peso"),
            reliabilityNote = "Difusión real compacta (GGUF Q4_K)",
        ),
        LocalModelSpec(
            id = "sd15-q40",
            displayName = "Stable Diffusion 1.5 (Clásico · 1.49 GB)",
            modality = ModelModality.IMAGE_DIFFUSION,
            slotType = HeavySlotType.IMAGE_DIFFUSION,
            quantization = "Q4_0",
            diskSizeMb = 1494L,
            estimatedPeakRamMb = 1650L,
            minTier = DeviceTier.TIER_ULTRA_LITE,
            recommendedSteps = 16,
            recommendedResolution = 512,
            downloadUrl = "https://huggingface.co/second-state/stable-diffusion-v1-5-GGUF/resolve/main/stable-diffusion-v1-5-pruned-emaonly-Q4_0.gguf",
            notes = "SD 1.5 real EMA-only Q4_0 con mayor fidelidad de detalles (usa swap exclusivo y VAE tiling).",
            bestForTasks = listOf("Retratos y fotorealismo", "img2img detallado"),
            reliabilityNote = "Estándar SD 1.5 real (GGUF Q4_0)",
        ),
        LocalModelSpec(
            id = "sd-turbo-q80",
            displayName = "SD-Turbo Q8_0 (4-8 pasos · 1.93 GB)",
            modality = ModelModality.IMAGE_DIFFUSION,
            slotType = HeavySlotType.IMAGE_DIFFUSION,
            quantization = "Q8_0",
            diskSizeMb = 1930L,
            estimatedPeakRamMb = 2550L,
            minTier = DeviceTier.TIER_BALANCED,
            recommendedSteps = 4,
            recommendedResolution = 512,
            recommendedCfgScale = 1.0f,
            downloadUrl = "https://huggingface.co/Green-Sky/SD-Turbo-GGUF/resolve/main/sd_turbo-f16-q8_0.gguf",
            notes = "StabilityAI SD-Turbo GGUF real (CFG 1.0, 4–8 pasos) para dispositivos de 6–8+ GB.",
            bestForTasks = listOf("Alta calidad rápida", "Móviles 6–8+ GB RAM"),
            reliabilityNote = "SD 2.x Turbo real (GGUF Q8_0)",
        ),
        LocalModelSpec(
            id = "smolvlm-256m-q8",
            displayName = "SmolVLM 256M Ultra-Lite (Visión)",
            modality = ModelModality.VISION_VLM,
            slotType = HeavySlotType.VISION_VLM,
            quantization = "Q8_0",
            diskSizeMb = 266L,
            estimatedPeakRamMb = 650L,
            minTier = DeviceTier.TIER_ULTRA_LITE,
            downloadUrl = "https://huggingface.co/ggml-org/SmolVLM-256M-Instruct-GGUF/resolve/main/SmolVLM-256M-Instruct-Q8_0.gguf",
            companionUrl = "https://huggingface.co/ggml-org/SmolVLM-256M-Instruct-GGUF/resolve/main/mmproj-SmolVLM-256M-Instruct-Q8_0.gguf",
            notes = "El lector multimodal más liviano (266 MB con proyector mmproj). Ideal para celulares de 4 GB RAM.",
            bestForTasks = listOf("Describir fotos offline", "Identificar objetos", "4 GB RAM"),
            reliabilityNote = "VLM ultra-compacto (SigLIP + 256M)",
        ),
        LocalModelSpec(
            id = "smolvlm-500m-q8",
            displayName = "SmolVLM 500M Vision",
            modality = ModelModality.VISION_VLM,
            slotType = HeavySlotType.VISION_VLM,
            quantization = "Q8_0",
            diskSizeMb = 521L,
            estimatedPeakRamMb = 1050L,
            minTier = DeviceTier.TIER_ULTRA_LITE,
            downloadUrl = "https://huggingface.co/ggml-org/SmolVLM-500M-Instruct-GGUF/resolve/main/SmolVLM-500M-Instruct-Q8_0.gguf",
            companionUrl = "https://huggingface.co/ggml-org/SmolVLM-500M-Instruct-GGUF/resolve/main/mmproj-SmolVLM-500M-Instruct-Q8_0.gguf",
            notes = "Lectura visual equilibrada de fotos, capturas y recibos en gama baja-media (incluye mmproj).",
            bestForTasks = listOf("Capturas y pantallas", "Describir escenas", "Lectura visual rápida"),
            reliabilityNote = "VLM oficial ggml-org (500M Q8_0)",
        ),
        LocalModelSpec(
            id = "qwen25-vl-3b-q4km",
            displayName = "Qwen2.5-VL 3B (Visión + OCR Pro)",
            modality = ModelModality.VISION_VLM,
            slotType = HeavySlotType.VISION_VLM,
            quantization = "Q4_K_M",
            diskSizeMb = 2646L,
            estimatedPeakRamMb = 3100L,
            minTier = DeviceTier.TIER_BALANCED,
            downloadUrl = "https://huggingface.co/ggml-org/Qwen2.5-VL-3B-Instruct-GGUF/resolve/main/Qwen2.5-VL-3B-Instruct-Q4_K_M.gguf",
            companionUrl = "https://huggingface.co/ggml-org/Qwen2.5-VL-3B-Instruct-GGUF/resolve/main/mmproj-Qwen2.5-VL-3B-Instruct-Q8_0.gguf",
            notes = "Excelente entendiendo gráficas, tablas, facturas y fotos detalladas 100% offline (6-8 GB RAM).",
            bestForTasks = listOf("Gráficas y tablas", "Facturas y OCR avanzado", "Fotos detalladas"),
            reliabilityNote = "VLM de alta precisión (3B Q4_K_M)",
        ),
        LocalModelSpec(
            id = "gemma3-4b-vl-q4km",
            displayName = "Google Gemma 3 4B Multimodal",
            modality = ModelModality.VISION_VLM,
            slotType = HeavySlotType.VISION_VLM,
            quantization = "Q4_K_M",
            diskSizeMb = 3186L,
            estimatedPeakRamMb = 3600L,
            minTier = DeviceTier.TIER_BALANCED,
            downloadUrl = "https://huggingface.co/ggml-org/gemma-3-4b-it-GGUF/resolve/main/gemma-3-4b-it-Q4_K_M.gguf",
            companionUrl = "https://huggingface.co/ggml-org/gemma-3-4b-it-GGUF/resolve/main/mmproj-model-f16.gguf",
            notes = "Modelo multimodal oficial de Google (texto + visión SigLIP integrada). Máxima calidad en equipos 8 GB+.",
            bestForTasks = listOf("Razonamiento visual Google", "Análisis profundo de fotos", "Multimodal completo"),
            reliabilityNote = "Google Gemma 3 Vision oficial (Q4_K_M)",
        ),
        LocalModelSpec(
            id = "moonshine-tiny-int8",
            displayName = "Moonshine Tiny ASR",
            modality = ModelModality.AUDIO_STT,
            slotType = HeavySlotType.AUDIO_PIPELINE,
            quantization = "INT8",
            diskSizeMb = 125L,
            estimatedPeakRamMb = 340L,
            minTier = DeviceTier.TIER_ULTRA_LITE,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-moonshine-tiny-en-int8.tar.bz2",
            notes = "Reconocimiento de voz rápido de baja huella RAM.",
        ),
        LocalModelSpec(
            id = "sensevoice-small-int8",
            displayName = "SenseVoice Small (ES/EN)",
            modality = ModelModality.AUDIO_STT,
            slotType = HeavySlotType.AUDIO_PIPELINE,
            quantization = "INT8",
            diskSizeMb = 239L,
            estimatedPeakRamMb = 680L,
            minTier = DeviceTier.TIER_BALANCED,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17.tar.bz2",
            notes = "Multilingüe con excelente soporte español/inglés.",
        ),
        LocalModelSpec(
            id = "piper-vits-es-mx",
            displayName = "Piper VITS Español",
            modality = ModelModality.AUDIO_TTS,
            slotType = HeavySlotType.AUDIO_PIPELINE,
            quantization = "FP16/ONNX",
            diskSizeMb = 62L,
            estimatedPeakRamMb = 180L,
            minTier = DeviceTier.TIER_ULTRA_LITE,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-es_MX-ald-medium.tar.bz2",
            notes = "Síntesis de voz en español con consumo mínimo de RAM (<200 MB).",
        ),
        LocalModelSpec(
            id = "kokoro-82m-int8",
            displayName = "Kokoro 82M High-Quality TTS",
            modality = ModelModality.AUDIO_TTS,
            slotType = HeavySlotType.AUDIO_PIPELINE,
            quantization = "INT8",
            diskSizeMb = 128L,
            estimatedPeakRamMb = 780L,
            minTier = DeviceTier.TIER_BALANCED,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-int8-multi-lang-v1_1.tar.bz2",
            notes = "Calidad neuronal superior para gama media-alta.",
        ),
        LocalModelSpec(
            id = "all-minilm-l6-v2-q8",
            displayName = "MiniLM L6 v2 Embeddings",
            modality = ModelModality.TEXT_EMBEDDING,
            slotType = HeavySlotType.NONE,
            quantization = "INT8",
            diskSizeMb = 28L,
            estimatedPeakRamMb = 90L,
            minTier = DeviceTier.TIER_ULTRA_LITE,
            downloadUrl = "https://huggingface.co/Xenova/all-MiniLM-L6-v2/resolve/main/onnx/model_quantized.onnx",
            notes = "Embeddings locales ligeros para RAG y ToolFilter.",
        ),
    )

    fun evaluateCompatibility(model: LocalModelSpec, profile: DeviceProfile): CompatibilityStatus {
        if (model.isBundledStarter) {
            return CompatibilityStatus.FLUID
        }
        val tierRank = profile.constraints.tier.ordinal
        val minRank = model.minTier.ordinal
        val totalRam = profile.memory.totalRamMb
        val maxBudget = profile.constraints.maxModelRamMb

        // Hard OOM block if model exceeds device tier ceiling or physical budget + swap headroom.
        if (model.estimatedPeakRamMb > maxBudget + 350L || (tierRank < minRank && totalRam <= 4608L && model.estimatedPeakRamMb > 1800L)) {
            return CompatibilityStatus.BLOCKED_OOM_RISK
        }
        if (model.slotType == HeavySlotType.IMAGE_DIFFUSION && profile.constraints.tier != DeviceTier.TIER_PERFORMANCE) {
            return CompatibilityStatus.SWAP_REQUIRED
        }
        if (model.estimatedPeakRamMb <= maxBudget && tierRank >= minRank) {
            return CompatibilityStatus.FLUID
        }
        return CompatibilityStatus.SWAP_REQUIRED
    }

    fun recommendedTextModel(tier: DeviceTier): LocalModelSpec = when (tier) {
        DeviceTier.TIER_ULTRA_LITE -> defaultModels.first { it.id == "qwen3-0.6b-q4km" }
        DeviceTier.TIER_BALANCED -> defaultModels.first { it.id == "qwen3-0.6b-q4km" }
        // Qwen3 1.7B runs 3-4x faster than Gemma 3n E2B (2.89 GB) on budget 8 GB CPUs while staying sharp.
        DeviceTier.TIER_PERFORMANCE -> defaultModels.first { it.id == "qwen3-1.7b-q4km" }
    }

    fun starterTextModel(): LocalModelSpec =
        defaultModels.first { it.id == "starter-mini-chat" }

    fun recommendedDiffusionModel(tier: DeviceTier): LocalModelSpec = when (tier) {
        // SDXS-512 (651 MB, 2 steps, CFG 1.0) is both the smallest file and 10-20x faster than multi-step SD 1.5!
        DeviceTier.TIER_ULTRA_LITE,
        DeviceTier.TIER_BALANCED,
        DeviceTier.TIER_PERFORMANCE -> defaultModels.first { it.id == "sdxs-512-q80" }
    }

    fun recommendedVisionModel(): LocalModelSpec =
        defaultModels.first { it.id == "smolvlm-500m-q8" }

    fun recommendedAudioSttModel(tier: DeviceTier): LocalModelSpec = when (tier) {
        DeviceTier.TIER_ULTRA_LITE -> defaultModels.first { it.id == "moonshine-tiny-int8" }
        DeviceTier.TIER_BALANCED, DeviceTier.TIER_PERFORMANCE -> defaultModels.first { it.id == "sensevoice-small-int8" }
    }

    fun recommendedAudioTtsModel(tier: DeviceTier): LocalModelSpec = when (tier) {
        DeviceTier.TIER_ULTRA_LITE -> defaultModels.first { it.id == "piper-vits-es-mx" }
        DeviceTier.TIER_BALANCED, DeviceTier.TIER_PERFORMANCE -> defaultModels.first { it.id == "kokoro-82m-int8" }
    }
}
