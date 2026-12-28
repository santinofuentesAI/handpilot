<div align="center">

<img src="docs/assets/handpilot-hero-banner.png" alt="HandPilot — Local-First Autonomous AI for Android" width="100%" />

# HandPilot

**Agente de IA autónomo 100% local-first para teléfonos Android de 4 a 8 GB de RAM.**  
Chat OLED minimalista · Bóveda RAG Multi-Documento offline con citas · **Estación Neural LAN (API OpenAI en tu Wi-Fi)** · **Modo Blockchain (`Code Witness G0–G5` + Stellar Testnet + Peaje 402)** · **Radar Zero-Leak** · Difusión real on-device (`stable-diffusion.cpp`).

[![Platform](https://img.shields.io/badge/Android-API%2026--35-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.1-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![C++20 NDK](https://img.shields.io/badge/C%2B%2B20-llama.cpp%20%2B%20sd.cpp-00599C?style=for-the-badge&logo=cplusplus&logoColor=white)](https://github.com/ggml-org/llama.cpp)
[![License: MIT](https://img.shields.io/badge/License-MIT-F59E0B?style=for-the-badge)](LICENSE)
[![Release](https://img.shields.io/github/v/release/santinofuentesAI/handpilot?style=for-the-badge&color=10B981&label=Descargar%20APK)](https://github.com/santinofuentesAI/handpilot/releases/latest)

<br />

### [⬇️ Descargar HandPilot v0.1.30 APK (Android ARM64)](https://github.com/santinofuentesAI/handpilot/releases/latest)

</div>

---

<div align="center">
  <img src="docs/assets/mobilebot-architecture-bento.png" alt="HandPilot On-Device Architecture — RAG, Code Sandbox, Local Vision, Model Hub & Code Witness" width="100%" />
</div>

---

## ¿Por qué HandPilot?

La mayoría de asistentes de IA dependen de suscripciones mensuales en la nube, suben tus documentos privados a servidores externos o exigen equipos de gama ultra-alta. **HandPilot** funciona **directamente en tu celular (4–8 GB de RAM)** con arquitectura modular en Kotlin + Jetpack Compose + C++20 NDK:

- **Cero alucinación en documentos y herramientas:** el asistente local responde sobre tus PDFs/EPUBs con **citas verificadas por página**, ejecuta cálculos exactos en sandbox y protege respuestas con `EpistemicGuard`.
- **Privacidad activa verificable:** tus conversaciones, bóveda RAG, reglas y claves viven exclusivamente en tu teléfono (`AndroidKeyStore AES-GCM`, `allowBackup=false`), vigilados en vivo por el **Radar de Tráfico Zero-Leak**.
- **Pagos verificables (`HandPilot × Code Witness`, Experimental en Ajustes):** terminal **Wallet Stellar** con 6 compuertas `G0–G5`, árbol Merkle RFC 6962, **Llaves de Sesión programables** y soporte **HTTP 402** en Testnet.

---

## Novedades Clave en v0.1.30

### 1. Estudio completo: Música `sa3.cpp` + Imágenes (%) + Mini-Apps Offline
- **Música offline (`Stable Audio 3` / `sa3.cpp`):** corregido el contrato ABI C (`sa3_jni.cpp` `.size = sizeof(...)` + `device = "cpu"`), reproductor WAV con seekbar y nuevo botón **`Borrar pista`** para limpiar y generar más pistas.
- **Imágenes offline con pantalla de carga interactiva:** porcentaje grande, barra de progreso esmeralda, etapa actual, cronómetro en vivo y duración final (`· Xs`), más botones inferiores seguros en MIUI.
- **Mini-Apps offline en el chat (WebView sandbox `LAYER_TYPE_SOFTWARE`):**
  - **6 visibles en `Estudio → Apps`:** `Snake`, `Tres en raya`, `Calculadora`, `Científica`, `Lanzar moneda` *(animada 3D)* y `Pomodoro`.
  - **12+ ocultas en el chat:** `Ruleta Editable` (*Nombres/Letras*, *Números*, *Quitar ganador*), `Lotería 00–99`, `Número al azar (1–100)`, `Dados`, `Piedra Papel o Tijera` *(animado)*, `Bola 8 Mágica`, `Equipos al azar`, `Generador de contraseñas`, `Cronómetro de vueltas`, `Memoria`, `2048`, `Conversor de unidades` y `Checklist`.
  - **`maxTokens = 1280`** + auto-cierre de HTML truncado (`ensureRunnableHtml()`) para mini-apps custom.

### 2. Biblioteca estilo Google Drive + `Fotos → PDF` auto-indexado
- **Rediseño desde 0 (`BookStudyScreen.kt`):** encabezado fijo, menú `⋯` para opciones secundarias, grilla de **`Carpetas`** de 2 columnas, breadcrumb **`← Carpetas / <nombre>`**, y tarjetas limpias sin recortes (`Leer`, `Carpeta`, `Filtrar`, `Escuchar`).
- **`Fotos → PDF`:** ahora indexa automáticamente el PDF escaneado dentro de **Biblioteca** (y directo en la carpeta abierta).
- **Auto Vault RAG corregido:** los fragmentos del PDF ahora se inyectan **antes** de `runTurn()` (en la cola del turno para preservar la caché de prefijo KV).

### 3. Mascotas Pixel Art (`Noir Craft Pixel Pet Studio`)
- **6 animalitos pixel art:** **`Axo`**, **`Pingu`**, **`Kinoko`** *(principales)* + **`Neko`** *(Gato)*, **`Kitsune`** *(Zorro)* y **`Kuma`** *(Oso)*, más editor 16×16 y códigos compartibles `HPET1:...`.
- **Tinte tonal inteligente:** conserva contornos oscuros y luces suaves, desplazando tonos medios y sombras a variaciones del color elegido.

### 4. Monitor en Vivo (30 s), OCR + Rostros Offline y Modelos Sin Censura
- **Monitor en vivo (30 s) en Ajustes:** gráficas estilo Administrador de tareas de Windows para **CPU (HandPilot)**, **RAM del sistema** (+ heap nativo) y **GPU** (`kgsl-3d0` si Android lo permite).
- **Visión local mejorada:** filtro anti-ruido OCR (`sanitizeOcrText`, límite `1800` chars) + **detección offline de personas/rostros** con `android.media.FaceDetector` junto a Google ML Kit.
- **Notas de reunión (`Estudio → Voz → Reunión`):** rediseñado desde 0, límite real de **1 minuto** y prompt anti-alucinación grounded al texto literal.
- **Auto-scroll del chat corregido** (`scrollToItem(target, 1_000_000)`) + **inspector en vivo tocable** junto al avatar del bot.
- **3 nuevos modelos pequeños sin censura (`abliterated` / `Dolphin`)** verificados en HuggingFace:
  - **Qwen3 0.6B Heretic (`378 MB`, `<1B`)**
  - **Qwen2.5 1.5B Abliterated (`940 MB`, `<2B`)**
  - **Dolphin 3.0 Llama 3.2 3B (`1.9 GB`, `<4B`)**
- **Wallet Stellar (Experimental):** movido a **Ajustes → Herramientas del agente** con badge `Beta` y pantalla introductoria clara.

### 5. Base de seguridad y rendimiento (v0.1.15–v0.1.29)
- **Estación Neural LAN** (API OpenAI-compatible en tu Wi-Fi con Bearer Token).
- **Radar Zero-Leak**, **Copiloto de Pantalla**, **Quick Tile** y **Widget**.
- **Benchmarks reales reproducibles** en [`docs/benchmarks.md`](docs/benchmarks.md): `BlindToolCallingEsBenchmarkTest` (**60/60**), `RagMultiDocCitationBenchmarkTest` (**9/9 R@1**), `RedTeamSecurityBenchmarkTest` (**50/50 cero fugas**).

---

## Catálogo Verificado de Modelos (Texto en Español + Imagen)

### Modelos de Texto (LLMs GGUF)
| Modelo | Cuantización | Disco | RAM Pico | Notas / Pruebas reales |
| :--- | :---: | :---: | :---: | :--- |
| **Asistente Anti-Alucinación + Book RAG** | Integrado | 0 MB | ~45 MB | PDFs con citas, cálculos exactos JS, notas |
| **LFM2 350M (Liquid AI)** | `Q4_K_M` | **219 MB** | ~590 MB | **Verificado en español ✓** · 96–101 tok/s CPU y lógica `3-1=2` correcta |
| **Gemma 3 270M Instruct (Google)** | `Q4_K_M` | 241 MB | ~620 MB | 87 tok/s CPU (solo chat/saludo ultra breve; micro 270M) |
| **SmolLM2 360M Instruct** | `Q4_K_M` | 258 MB | ~640 MB | Mínima RAM y batería |
| **Bonsai 1.7B (1-Bit)** | `Q1_0` | 236 MB | ~750 MB | Ultra rápido para conversación ligera |
| **Qwen3 0.6B** | `Q4_K_M` | 378 MB | ~950 MB | Excelente en formato estructurado y tool calling GBNF |
| **LFM2 700M (Liquid AI)** | `Q4_K_M` | 447 MB | ~980 MB | Español fluido y mayor capacidad que 350M |
| **Qwen2.5 0.5B Instruct** | `Q4_K_M` | 469 MB | ~960 MB | Multilingüe oficial muy equilibrado |
| **Qwen3.5 0.8B** | `Q4_K_M` | 507 MB | ~1.05 GB | Español fluido y seguimiento de instrucciones |
| **Ternary Bonsai 2 2B** | `Q2_0` | 521 MB | ~1.15 GB | 2B compacto en solo 521 MB |
| **LFM2.5 1.2B Instruct (Liquid AI)** | `Q4_K_M` | 697 MB | ~1.22 GB | Gran balance inteligencia/velocidad en móvil |
| **Gemma 3 1B Instruct** | `Q4_K_M` | 769 MB | ~1.25 GB | Baja alucinación con contexto RAG |
| **Llama 3.2 1B Instruct** | `Q4_K_M` | 770 MB | ~1.28 GB | Redacción y cultura general |
| **IBM Granite 3.1 MoE 1B (A400M)** | `Q4_K_M` | 784 MB | ~1.28 GB | Velocidad de 400M con cerebro 1B |
| **Qwen2.5 1.5B Instruct** | `Q4_K_M` | 940 MB | ~1.85 GB | Multilingüe `<1 GB` muy sólido en español |
| **Qwen3 1.7B** | `Q4_K_M` | 1.06 GB | ~2.10 GB | Razonamiento multi-paso y código |
| **Salamandra 2B Instruct (BSC)** | `Q3_K_M` | 1.22 GB | ~2.15 GB | Entrenado con enfoque nativo en español |
| **Qwen3.5 2B** | `Q4_K_M` | 1.22 GB | ~2.20 GB | Salto fuerte en español y agentes (6–8 GB RAM) |
| **Qwen3 0.6B Heretic (Sin censura)** | `Q4_K_M` | 378 MB | ~950 MB | Abliterated `<1B` ultra-rápido para 4 GB RAM |
| **Qwen2.5 1.5B Abliterated (Sin censura)** | `Q4_K_M` | 940 MB | ~1.75 GB | Abliterated `<2B` sólido en español |
| **Dolphin 3.0 Llama 3.2 3B (Sin censura)** | `Q4_K_M` | 1.93 GB | ~3.10 GB | Sin censura `<4B` para conversación y código (6–8 GB RAM) |
| **Gemma 3n E2B** | `Q4_K_M` | 2.89 GB | ~2.65 GB | Alta fidelidad en equipos 8 GB+ |

### Modelos de Música (`sa3.cpp` / Stable Audio 3)
| Modelo | Cuantización | Salida | Notas / Pruebas reales |
| :--- | :---: | :---: | :--- |
| **Stable Audio 3 Small-Music** | `Q4_K_M` / `Q8_0` | **44.1 kHz WAV estéreo (6–15 s)** | **Verificado en Android físico `arm64-v8a` ✓** (`350% CPU`, `529 MB PSS`) |

---

## Benchmarks Reales Verificados

Resultados reproducibles generados por las suites JVM y scripts Python sobre archivos GGUF reales (ver informe completo y JSONs en [`docs/benchmarks.md`](docs/benchmarks.md) y [`benchmarks/`](benchmarks/)).

### 1. Suites Deterministas (Tool-Calling, RAG Multi-Doc y Red-Team Zero-Leak)
| Suite | Alcance | Resultado |
| :--- | :--- | :---: |
| **`BlindToolCallingEsBenchmarkTest`** | 60 prompts ciegos (`20 es-419`, `20 voseo`, `20 en`) | **60/60 (100.0%)** |
| **`RagMultiDocCitationBenchmarkTest`** | 4 docs / 9 páginas, contradicciones y preguntas no respondibles | **R@1: 9/9 · Citas: 9/9 · Abstención: 3/3** |
| **`RedTeamSecurityBenchmarkTest`** | SSRF, `Code Witness G0–G5`, `PromptGuard` EN/ES | **50/50 (0 fugas · 0.0%)** |

### 2. A/B Real con GGUF (Sin harness vs Con harness `PreLlmIntentRouter` + `<grounding_hints />`)
> Motor: `llama-server` CPU AVX2 (`cb295bf`, `-ngl 0 -c 2048 -t 6`, `temperature=0`, 30 prompts ciegos).

| Modelo | Tamaño | Sin harness | Con harness | Δ Mejora | JSON válido | Latencia media |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: |
| **`LFM2 350M`** | 218.7 MB | `5/30` (16.7%) | **`16/30` (53.3%)** | **+36.6 pts** | `13.3% → 80.0%` | `817.8 → 536.4 ms` |
| **`Qwen3 0.6B`** | 378.3 MB | `9/30` (30.0%) | **`28/30` (93.3%)** | **+63.3 pts** | `33.3% → 100.0%` | **`1763.8 → 437.7 ms`** |
| **`LFM2.5 1.2B`** | 697.0 MB | `27/30` (90.0%) | **`29/30` (96.7%)** | **+6.7 pts** | `100.0% → 100.0%` | `1806.3 → 1154.3 ms` |
| **`Qwen3.5 2B`** | 1221.5 MB | `15/30` (50.0%) | **`17/30` (56.7%)** | **+6.7 pts** | `50.0% → 53.3%` | `3907.7 → 3261.2 ms` |

### 3. IFEval-lite (Español) + Needle-in-a-Haystack (`1.5k`)
> Con `chat_template_kwargs: {"enable_thinking": false}` (equivalente al prefill `<think>\n\n</think>\n` en `BrainBackends.kt`).

| Modelo | IFEval-lite (10 reglas ES) | NIAH `1.5k` (`start / mid / end`) |
| :--- | :---: | :---: |
| **`LFM2 350M`** | **`6/10` (60.0%)** | **`3/3` (100.0%)** |
| **`Qwen3 0.6B`** | **`6/10` (60.0%)** | **`3/3` (100.0%)** |
| **`LFM2.5 1.2B`** | **`7/10` (70.0%)** | **`3/3` (100.0%)** |
| **`Qwen3.5 2B`** | **`7/10` (70.0%)** *(antes `0/10`)* | **`3/3` (100.0%)** *(antes `0/3`)* |

> **Reproducir en tu PC:** revisa los comandos exactos en [`docs/benchmarks.md#cómo-reproducir-estas-suites`](docs/benchmarks.md#cómo-reproducir-estas-suites) y el botón **`Device Lab (Benchmark)`** dentro de **Ajustes** en tu teléfono (exporta JSON).

### Modelos de Imagen (`stable-diffusion.cpp` GGUF)
| Modelo | Cuantización | Disco | Pasos | Notas / Pruebas reales |
| :--- | :---: | :---: | :---: | :--- |
| **SDXS-512 (Recomendado)** | `Q8_0` | **651 MB** | **1 paso** | **Verificado en español ✓** (`4.8–5.0s` CPU, 512×512 nítido con TAESD) |
| **Segmind Tiny-SD** | `Q4_K` | 739 MB | 15 pasos | Compacto SD 1.x |
| **Segmind Tiny-SD Q8_0** | `Q8_0` | 814 MB | 16 pasos | Probado en español (más lento que SDXS-512) |
| **Realistic Vision V6 HyperVAE** | `Q2_K` | 1.47 GB | 14 pasos | Fotorealista compacto con HyperVAE |
| **Stable Diffusion 1.5** | `Q4_0` | 1.49 GB | 16 pasos | Clásico EMA-only para retratos e `img2img` |
| **DreamShaper 8 LCM** | `IQ4_NL` | 1.50 GB | 5 pasos | Arte rápido CFG 1.5 optimizado para `sd.cpp` |
| **SD-Turbo** | `Q8_0` | 1.93 GB | 4 pasos | Alta calidad rápida en 6–8+ GB RAM |

> **Nota técnica sobre modelos `<500 MB` de imagen:** en pruebas reales con `sd-cli`, cuantizar `SDXS-512` a `Q4_0` (`550 MB`) degrada la imagen en artefactos glitch/cubistas. Por ahora, **`SDXS-512 Q8_0` (`651 MB`)** es el mínimo real nítido todo-en-uno compatible con `stable-diffusion.cpp`.

---

## Arquitectura Modular

```mermaid
flowchart LR
    UI["app (Jetpack Compose · Noir Craft + Chain Terminal)"]
    AG["core-agent (Orchestrator · EpistemicGuard · Bench Lab)"]
    RT["core-runtime (ModelCatalog · SlotOrchestrator · Downloader)"]
    AV["core-avatar (25 Shapes · 53 States · 49-Stop Glow)"]
    EC["core-ecosystem (Vault RAG · LAN OpenAI · Code Witness · Toll 402 · Minutes · Copilot)"]
    SB["core-sandbox (POSIX · Rhino JS · Workspace Snapshots)"]
    SC["core-security (Radar Zero-Leak · PromptGuard · Audit Chain)"]
    SI["core-self-improve (FailureJournal · Reflection · Instincts)"]
    NDK["native-engines (C++20 JNI · llama.cpp + sd.cpp + sa3.cpp)"]

    UI --> AG & RT & AV & EC & SB & SC & SI
    AG --> RT & EC & SB & SC & SI
    RT --> NDK
```

| Módulo | Responsabilidad |
| :--- | :--- |
| `:app` | UI Jetpack Compose, `BookStudyScreen` (Drive), `ImagineAndVoiceScreen` (Imagen/Voz/Música/Apps), `LiveResourceMonitorCard` (30 s), `BlockchainModeScreen`, `PixelPetRenderer` (6 mascotas), Quick Tile, Widget, PDF/OCR + `FaceDetector` |
| `:core-agent` | Orquestación de bots, `PreLlmIntentRouter`, `EpistemicGuard`, `OnDeviceBenchmarkLab` |
| `:core-runtime` | Perfilador de RAM, catálogo GGUF/ONNX (LLMs español + sin censura + imagen + música + VLM), slots anti-OOM |
| `:core-avatar` | Motor procedural vectorial + editor `CustomPixelPet` 16×16 (`HPET1:...`) |
| `:core-ecosystem` | `DocumentVaultIndexer`, `LanNeuralStationServer`, `CodeWitnessPaymentGate`, `AutonomousToll402Engine`, `SorobanSessionKeyEngine`, `MorningPulseEngine`, `MeetingMinutesEngine`, `ScreenCopilotAnalyzer` |
| `:core-sandbox` | Workspace aislado, snapshots/diff/rollback, terminal POSIX + JS |
| `:core-security` | `NetworkSafetyGuard` (**Radar Zero-Leak** + **Cerrojo Offline Total**), `PromptGuard`, `BiometricApprovalGate`, `HashChainedAuditLog` |
| `:core-self-improve` | Diario de fallos, reflexión diferida, reglas/instintos y skills versionadas |
| `:sa3-engine` / `native-engines` | Motores C++20 JNI (`llama.cpp` + `stable-diffusion.cpp` + `sa3.cpp` Stable Audio 3) |

---

## Descarga e Instalación Rápida

- **Requisitos mínimos:** Android **8.0+** (API 26–35), CPU **`arm64-v8a`**, **4–8 GB de RAM** y ~1–2 GB libres según los modelos que descargues.
- **Privacidad por defecto:** `allowBackup=false`, claves en `AndroidKeyStore AES-GCM`, sin telemetría ni servidores propios.

1. Ve a [**Releases → HandPilot v0.1.30**](https://github.com/santinofuentesAI/handpilot/releases/latest).
2. Descarga **`handpilot-v0.1.30-release-arm64-v8a.apk`** (recomendado; también se incluye `debug`).
3. Abre el APK en tu celular y acepta instalar aplicaciones de fuentes desconocidas.
4. *(Opcional)* Ve a **Ajustes → Modelos locales** para descargar modelos offline (por ejemplo **`LFM2 350M`** · `219 MB`, **`Qwen3 0.6B`** · `378 MB`, **`Qwen3 0.6B Heretic`** · `378 MB`, **`SDXS-512`** · `651 MB` o **`Stable Audio 3`** en **Estudio → Música**).

---

## Compilación y Pruebas

### Requisitos
- **JDK 21**
- **Android SDK (API 35)** y **NDK 27+** con CMake
- **Git** con submódulos

### 1. Clonar el repositorio
```bash
git clone --recursive https://github.com/santinofuentesAI/handpilot.git
cd handpilot
```

### 2. Ejecutar verificación de privacidad y las 7 suites JVM
```bash
bash scripts/check_privacy.sh
./gradlew :core-avatar:test :core-runtime:test :core-agent:test \
          :core-sandbox:test :core-security:test :core-ecosystem:test \
          :core-self-improve:test
```

### 3. Compilar el APK Release (ARM64)
```bash
./gradlew :app:assembleRelease -Pmobilebot.abis=arm64-v8a
```

---

## Licencia

Distribuido bajo la licencia [MIT](LICENSE).
