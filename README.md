<div align="center">

<img src="docs/assets/handpilot-hero-banner.png" alt="HandPilot — Local-First Autonomous AI for Android" width="100%" />

# HandPilot

**Agente de IA autónomo 100% local-first para teléfonos Android de 4 a 8 GB de RAM.**  
Chat OLED minimalista · Estudio de PDFs/EPUBs offline con citas por página · Difusión real de imágenes on-device (`stable-diffusion.cpp`) · Avatares procedurales interactivos.

[![Platform](https://img.shields.io/badge/Android-API%2026--35-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.1-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![C++20 NDK](https://img.shields.io/badge/C%2B%2B20-llama.cpp%20%2B%20sd.cpp-00599C?style=for-the-badge&logo=cplusplus&logoColor=white)](https://github.com/ggml-org/llama.cpp)
[![License: MIT](https://img.shields.io/badge/License-MIT-F59E0B?style=for-the-badge)](LICENSE)
[![Release](https://img.shields.io/github/v/release/santinofuentesAI/handpilot?style=for-the-badge&color=10B981&label=Descargar%20APK)](https://github.com/santinofuentesAI/handpilot/releases/latest)

<br />

### [⬇️ Descargar HandPilot v0.1.0 APK (Android ARM64)](https://github.com/santinofuentesAI/handpilot/releases/latest)

</div>

---

<div align="center">
  <img src="docs/assets/mobilebot-architecture-bento.png" alt="HandPilot On-Device Architecture — RAG, Code Sandbox, Local Vision & Model Hub" width="100%" />
</div>

---

## ¿Por qué HandPilot?

La mayoría de asistentes de IA dependen de suscripciones mensuales en la nube, suben tus documentos privados a servidores externos o exigen equipos de gama ultra-alta. **HandPilot** está diseñado desde cero para funcionar **directamente en tu celular (4–8 GB de RAM)** con arquitectura modular en Kotlin + Jetpack Compose + C++20 NDK:

- **Cero alucinación en documentos y herramientas:** el asistente local integrado responde sobre tus PDFs/EPUBs con **citas verificadas por página**, ejecuta cálculos exactos en sandbox y nunca inventa hechos cuando no tiene evidencia.
- **Privacidad total en SQLite:** tus conversaciones, biblioteca RAG, aprendizajes, reglas y auditoría viven exclusivamente en el almacenamiento local del dispositivo.
- **Diseño Obsidian Studio:** interfaz limpia, oscura, guiada y coherente en todas las pantallas.

---

## Características Principales

### 1. Chat Inteligente + Documentos en 1 Toque
- **Diseño limpio OLED minimalista:** menú lateral (`☰`) con todos tus bots personalizados (cada uno con su propio chat independiente), avatar animado centrado al iniciar y compositor flotante minimalista.
- **Sube PDFs, EPUBs, TXT o Markdown directo en el chat:** al adjuntar un documento desde el botón 📄, se indexa 100% offline y habilita una barra de acciones rápidas:
  - **`Resumir`** · **`Puntos clave`** · **`Tarjetas`** · **`Quiz`** · **`Exportar guía PDF`**
- **Acciones en cada respuesta:** copiar al portapapeles, guardar como nota local (`notas/*.md`), compartir a WhatsApp/Telegram/correo y lectura por voz (TTS).

### 2. Estudio Local de Libros y Documentos (Offline Book RAG)
- Extracción local de texto con `pdfbox-android`, soporte para `PDF`, `EPUB`, `TXT` y `Markdown`.
- Búsqueda híbrida **embeddings locales 384D + BM25 IDF** persistidos en SQLite v2.
- Generación de **respuestas con citas exactas por página**, **tarjetas de repaso interactivas**, **quizzes** y **exportación de guías de estudio a PDF**.

### 3. Avatares Procedurales Vectoriales (202 KB)
- Motor propio en `:core-avatar` sin dependencias gráficas pesadas ni videos pre-renderizados.
- **25 siluetas centradas y normalizadas** (`Esfera`, `Squircle`, `Gema`, `Hexágono`, `Nube`, `Flor`, `Corazón`, `Escudo`, etc.), **53 estados de ciclo de vida**, **13 morphs animados**, ojos pseudo-3D con seguimiento táctil y **glow radial de 49 paradas**.
- **Creador de bots personalizado:** elige nombre, rol, prompt de sistema, paleta RGB completa y silueta con vista previa en vivo.

### 4. Hub Interactivo de Modelos Neurales (GGUF / ONNX)
- **Pack Recomendado en 1 toque** adaptado automáticamente a la RAM de tu teléfono.
- Descarga resiliente con **progreso en MB y porcentaje**, **cancelación en vivo**, **reintento ante errores**, botón **Activar** directo al bot actual y **Borrar** para liberar almacenamiento.
- **Orquestador anti-OOM:** evalúa compatibilidad (`Fluido`, `Swap seguro`, `Excede RAM`) antes de descargar o cargar un modelo.

### 5. Generación Real de Imágenes On-Device (`stable-diffusion.cpp`)
- Integración nativa en C++20 JNI con [`leejet/stable-diffusion.cpp`](https://github.com/leejet/stable-diffusion.cpp) (`mmap`, `vae_tiling`, `diffusion_flash_attn`, soporte `txt2img` e `img2img`).
- Modelos GGUF optimizados para teléfonos de bajos recursos (`BK-SDM-Tiny Q4_0`, `SDXS-512 Q8_0`, `Tiny-SD Q4_K`, `SD 1.5 Q4_0`, `SD-Turbo Q8_0`).

### 6. Productividad, Sandbox y Privacidad Local
- **Presentaciones offline (`.pptx` y `.pdf`)** con plantillas en 1 toque (*Resumen Ejecutivo*, *Guía de Estudio*, *Pitch de Producto*).
- **Explorador de archivos local** con historial de versiones, diff, rollback e indexación en 1 toque hacia el Book RAG.
- **Terminal Sandbox multicapa** (POSIX + JavaScript Rhino ES6 + Termux + Companion PC) y navegador WebView con grabación de tareas.
- **Seguridad, Trazabilidad y Harness Pre-LLM:** escudo `PromptGuard` contra *prompt injection* y fuga de tokens, **log de auditoría encadenado con SHA-256 (`HashChainedAuditLog`)** resistente a manipulación en disco, **router determinista pre-LLM (`PreLlmIntentRouter`)** que extrae fechas/horas 24h/porcentajes/rutas y recorta el menú de tools antes de llamar a modelos pequeños (`0.6B–1.7B`), aprobaciones *Human-in-the-Loop*, bóveda OAuth 2.0 PKCE en `AndroidKeyStore AES-256`, rutinas con `WorkManager` y conectores MCP.

---

## Catálogo de Modelos y RAM Recomendada

| Modelo | Modalidad | Cuantización | Disco | RAM Pico | Ideal para |
| :--- | :--- | :---: | :---: | :---: | :--- |
| **Asistente Anti-Alucinación + Book RAG** | Integrado | Local | 0 MB | ~45 MB | PDFs con citas, cálculos exactos, notas |
| **Qwen3 0.6B** | Texto LLM | `Q4_K_M` | 378 MB | ~650 MB | Chat ultra-rápido en teléfonos de 4 GB |
| **Gemma 3 1B IT** | Texto LLM | `Q4_K_M` | 769 MB | ~1.2 GB | Resúmenes limpios y redacción diaria |
| **Qwen3 1.7B** | Texto LLM | `Q4_K_M` | 1056 MB | ~1.7 GB | Razonamiento estructurado y código |
| **BK-SDM-Tiny** | Imagen GGUF | `Q4_0` | 654 MB | ~1.1 GB | Arte rápido en equipos de 4–6 GB |
| **SDXS-512** | Imagen GGUF | `Q8_0` | 651 MB | ~1.2 GB | Generación en pocos pasos (512px) |
| **Tiny-SD** | Imagen GGUF | `Q4_K` | 739 MB | ~1.3 GB | Balance calidad/velocidad offline |

---

## Arquitectura Modular

```mermaid
flowchart LR
    UI["app (Jetpack Compose · Obsidian Studio)"]
    AG["core-agent (Orchestrator · Anti-Hallucination)"]
    RT["core-runtime (ModelCatalog · SlotOrchestrator · Downloader)"]
    AV["core-avatar (25 Shapes · 53 States · 49-Stop Glow)"]
    EC["core-ecosystem (Book RAG · Slides PPTX/PDF · Routines · MCP)"]
    SB["core-sandbox (POSIX · Rhino JS · Workspace Snapshots)"]
    SC["core-security (PromptGuard · ApprovalBroker · Audit Log)"]
    SI["core-self-improve (FailureJournal · Reflection · Instincts)"]
    NDK["native-engines (C++20 JNI · stable-diffusion.cpp)"]

    UI --> AG & RT & AV & EC & SB & SC & SI
    AG --> RT & EC & SB & SC & SI
    RT --> NDK
```

| Módulo | Responsabilidad |
| :--- | :--- |
| `:app` | UI Jetpack Compose, `MobileBotViewModel`, SQLite, Voz Android, PDF/OCR, JNI |
| `:core-agent` | Orquestación de bots, `PreLlmIntentRouter` (extracción determinista + recorte de tools), asistente anti-alucinación |
| `:core-runtime` | Perfilador de RAM, catálogo GGUF/ONNX, descargador resiliente, slots anti-OOM, `PersistentTaskQueue` crash-safe |
| `:core-avatar` | Motor procedural vectorial (25 formas, 53 estados, físicas de resortes 120 Hz) |
| `:core-ecosystem` | Book RAG (384D + BM25), flashcards, quiz, exportador PPTX/PDF, rutinas, `NightShiftBriefingEngine`, MCP, OAuth |
| `:core-sandbox` | Workspace aislado, snapshots/diff/rollback, terminal POSIX + JS |
| `:core-security` | `PromptGuard`, `BiometricApprovalGate` (TOCTOU-safe), `HashChainedAuditLog` (SHA-256), control de taint |
| `:core-self-improve` | Diario de fallos, reflexión diferida, reglas/instintos y skills versionadas |
| `native-engines` | Motor C++20 JNI + submódulo `stable-diffusion.cpp` |

---

## Descarga e Instalación Rápida (Sin compilar)

1. Ve a [**Releases → HandPilot**](https://github.com/santinofuentesAI/handpilot/releases/latest).
2. Descarga **`HandPilot-arm64-v8a.apk`** (recomendado para casi todos los teléfonos Android modernos) o **`MobileBot-v0.1.0-universal.apk`** si usas emulador `x86_64`.
3. Abre el APK en tu celular y acepta instalar aplicaciones de fuentes desconocidas.
4. *(Opcional)* Dentro de la app, ve a **Ajustes → Modelos** para descargar modelos offline (por ejemplo **Qwen3 0.6B** · 378 MB o **SDXS-512** · 651 MB) o úsala desde el primer segundo con el asistente integrado, cálculo JS, visión/OCR ML Kit y Book RAG.

---

## Compilación y Pruebas

### Requisitos
- **JDK 21**
- **Android SDK (API 35)** y **NDK 27+** con CMake
- **Git** con submódulos

### 1. Clonar el repositorio (incluyendo `stable-diffusion.cpp`)
```bash
git clone --recursive https://github.com/santinofuentesAI/handpilot.git
cd handpilot
```

### 2. Ejecutar todas las pruebas funcionales JVM (7 módulos)
```bash
./gradlew :core-avatar:test :core-runtime:test :core-agent:test \
          :core-sandbox:test :core-security:test :core-ecosystem:test \
          :core-self-improve:test
```

### 3. Compilar el APK Debug
```bash
./gradlew :app:assembleDebug
```
El APK quedará generado en `app/build/outputs/apk/debug/app-debug.apk`.

---

## Licencia

Distribuido bajo la [**Licencia MIT**](LICENSE) — Copyright © 2026 [@santinofuentesAI](https://github.com/santinofuentesAI).  
Integra [`ggml-org/llama.cpp`](https://github.com/ggml-org/llama.cpp) y [`leejet/stable-diffusion.cpp`](https://github.com/leejet/stable-diffusion.cpp) como submódulos nativos bajo sus respectivas licencias MIT.

---

## Capturas de la App

<div align="center">
<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/assets/screenshots/mobilebot_chat_home.png" alt="Chat OLED y Avatar Procedural" width="280" /><br />
      <sub><b>Chat OLED + Avatar Procedural</b></sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/assets/screenshots/mobilebot_code_sandbox.png" alt="Planificación y Código JS en Sandbox" width="280" /><br />
      <sub><b>Planificación y Código JS en Sandbox</b></sub>
    </td>
  </tr>
</table>
</div>
