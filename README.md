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

### [⬇️ Descargar HandPilot v0.1.18 APK (Android ARM64)](https://github.com/santinofuentesAI/handpilot/releases/latest)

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
- **Pagos verificables por criptografía (`HandPilot × Code Witness`):** terminal **Modo Blockchain** independiente con 6 compuertas `G0–G5`, árbol Merkle RFC 6962, **Llaves de Sesión programables** y soporte para retos **HTTP 402**.

---

## Novedades Clave en v0.1.18 (Incluye v0.1.15–v0.1.17)

### 1. Estación Neural LAN (Servidor API OpenAI-Compatible en tu Celular)
- Convierte tu teléfono en un servidor local `http://192.168.x.x:8080/v1` compatible con **OpenAI SDK, `curl`, VS Code y scripts** (`GET /health`, `GET /v1/models`, `POST /v1/chat/completions` JSON y SSE `stream: true`).
- Protegido con **Bearer Token en tiempo constante** (con rotación en 1 toque), **bloqueo estricto de IPs fuera de LAN privada/localhost** y botón **Probar Loopback**.
- Disponible en **Ajustes → Más → Terminal → Avanzado → Estación LAN**.

### 2. Bóveda RAG Multi-Documento + Auto-Citas en Chat
- Indexa lotes de archivos (`Varios archivos`), carpetas completas (`Carpeta RAG`) o tu `Workspace` local (`Sync Local`) de forma recursiva con **deduplicación SHA-256** (`pdf`, `epub`, `md`, `txt`, `csv`, `json`, `kt`, `py`, `html`).
- Opción **Auto-citar Bóveda RAG** dentro del chat principal para fundamentar respuestas con citas exactas `[Archivo · Página]`.

### 3. Asistente del Sistema Android + Quick Tile + Widget Noir Craft
- Registrado como **Asistente Digital de Android (`ACTION_ASSIST`)** para invocarse desde el gesto/botón de inicio.
- **Quick Settings Tile (`HandPilot IA`)** en la barra de notificaciones con indicador del **Cerrojo Offline Total**.
- **Widget de inicio** con 3 accesos en 1 toque: **Preguntar**, **Pantalla** y **Chain**.

### 4. Copiloto de Pantalla en 1 Toque (`Pantalla`)
- Desde la barra superior del chat, el Quick Tile o el Widget, lee de forma segura la pantalla activa vía Accesibilidad (manteniendo bloqueados campos `isPassword` y apps bancarias/gestores).
- Detecta **estafas/phishing**, **URLs riesgosas**, **semillas expuestas**, **direcciones Stellar `G...`** y **montos USDC**, con 4 acciones inmediatas: **Resumir**, **Traducir ES**, **Estafa / Phishing** y **Cobro → Chain**.

### 5. Modo Reunión / Clase Offline → Minuta + Tareas + PDF
- En **Crear → Hablar por voz → Reunión**, graba audio continuo o agrega notas rápidas con cronómetro, extrae **resumen ejecutivo**, **acuerdos** y **tareas detectadas**.
- Permite **agendar cada tarea en el Calendario** y exportar la minuta completa a **PDF en Descargas** con 1 toque.

### 6. Modo Blockchain Avanzado (`Code Witness G0–G5` + Soroban UX)
- **Interfaz terminal independiente** (botón **`Chain`** en el chat, botón **`Salir`** + `BackHandler`).
- **Llaves de Sesión Programables:** otorga presupuestos temporales al agente (ej. máx `5.00 USDC / 24h` solo para `HTTP 402`) con revocación en 1 toque.
- **Simulador Pre-Firma:** traduce en español claro qué se va a firmar, el fee estimado (`100 stroops`), el saldo restante de la sesión y advertencias antes de evaluar `G0–G5`.
- **Peaje Autónomo 402:** parsea retos `HTTP 402` (JSON o headers `X-Payment-Required`), sella recurso + factura en `G3` y los somete a **`G0–G5` + raíz Merkle RFC 6962 en `MEMO_HASH`**, con botón **Simular Reto 402**.

### 7. Radar Zero-Leak, Pulso Matutino y Banco de Pruebas Neural
- **Radar de Tráfico Zero-Leak:** firewall saliente activo por dominio, bloqueo permanente por host, **Cerrojo Offline Total (Kill Switch)** y exportación de prueba de privacidad.
- **Pulso Matutino (Solo Lectura):** resumen autónomo local de agenda, notificaciones, gastos OCR y estado `Code Witness G0` con protección térmica y de batería (`<25%` sin cargador).
- **Banco de Pruebas Neural:** 8 pruebas deterministas on-device (anti-alucinación, trampas lógicas, analizador estático JS/Python, router a JS Sandbox, anti-SSRF y consistencia numérica) con calificación **`S/A/B/C`** y telemetría RAM/CPU/`tok/s`.

### 8. Control Silencioso de Voz y OCR
- Captura **OCR de cámara silenciosa por defecto** (sin leer respuestas en voz alta inesperadamente).
- Barra flotante global **Silenciar** mientras el bot habla, botón de altavoz por mensaje y silenciado automático al pasar a segundo plano.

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
| **Gemma 3n E2B** | `Q4_K_M` | 2.89 GB | ~2.65 GB | Alta fidelidad en equipos 8 GB+ |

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
    NDK["native-engines (C++20 JNI · llama.cpp + stable-diffusion.cpp)"]

    UI --> AG & RT & AV & EC & SB & SC & SI
    AG --> RT & EC & SB & SC & SI
    RT --> NDK
```

| Módulo | Responsabilidad |
| :--- | :--- |
| `:app` | UI Jetpack Compose, `BlockchainModeScreen`, Quick Tile, Widget, `ACTION_ASSIST`, SQLite, Voz Android, PDF/OCR |
| `:core-agent` | Orquestación de bots, `PreLlmIntentRouter`, `EpistemicGuard`, `OnDeviceBenchmarkLab` (8 pruebas) |
| `:core-runtime` | Perfilador de RAM, catálogo GGUF/ONNX (LLMs español + imagen + VLM), slots anti-OOM |
| `:core-avatar` | Motor procedural vectorial (25 formas, 53 estados, físicas de resortes) |
| `:core-ecosystem` | `DocumentVaultIndexer`, `LanNeuralStationServer`, `CodeWitnessPaymentGate`, `AutonomousToll402Engine`, `SorobanSessionKeyEngine`, `MorningPulseEngine`, `MeetingMinutesEngine`, `ScreenCopilotAnalyzer` |
| `:core-sandbox` | Workspace aislado, snapshots/diff/rollback, terminal POSIX + JS |
| `:core-security` | `NetworkSafetyGuard` (**Radar Zero-Leak** + **Cerrojo Offline Total**), `PromptGuard`, `BiometricApprovalGate`, `HashChainedAuditLog` |
| `:core-self-improve` | Diario de fallos, reflexión diferida, reglas/instintos y skills versionadas |
| `native-engines` | Motores C++20 JNI (`llama.cpp` + `stable-diffusion.cpp`) |

---

## Descarga e Instalación Rápida

1. Ve a [**Releases → HandPilot**](https://github.com/santinofuentesAI/handpilot/releases/latest).
2. Descarga **`HandPilot-v0.1.18-arm64-v8a.apk`** (recomendado para casi todos los teléfonos Android modernos).
3. Abre el APK en tu celular y acepta instalar aplicaciones de fuentes desconocidas.
4. *(Opcional)* Ve a **Ajustes → Modelos** para descargar modelos offline (por ejemplo **`LFM2 350M`** · `219 MB`, **`Qwen3 0.6B`** · `378 MB` o **`SDXS-512`** · `651 MB`).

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
