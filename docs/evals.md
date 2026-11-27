# MobileBot Harness & Security Benchmark (`80/80`)

Suite automatizada reproducible para verificar el enrutamiento de herramientas (`ToolFilter`), el asistente determinista offline (`StarterLocalAssistant`), el resolvedor temporal (`SpanishDateTimeParser`), el reparador de argumentos (`ToolArgumentGuard`), las confirmaciones en 1 llamada al modelo (`AgentOrchestrator`), la recuperación de `tool_call` malformados (`ToolCallParser`), la Jaula (`PolicyEngine` / `ApprovalBroker`), y la resistencia anti-inyección / anti-SSRF (`PromptGuard` + `NetworkSafetyGuard`).

## Comandos de verificación

```bash
# 1. Auditoría de privacidad (cero trackers/analytics, allowBackup=false)
bash scripts/check_privacy.sh

# 2. Benchmark de 80 casos + pruebas de seguridad y ecosistema
JAVA_HOME=/home/santinofl/.local/share/jdk-21 ./gradlew :core-agent:test :core-security:test :core-ecosystem:test :core-sandbox:test --no-daemon
```

## Resultados verificados (2026-11-26)

| Categoría | Casos | Resultado | Qué valida |
| :--- | :---: | :---: | :--- |
| **Finanzas, matemáticas y utilidades (`code_calc`)** | 18 | **18 / 18** | Porcentajes, descuentos (`500 menos 15%`), IVA, regla de 3, préstamos, interés compuesto, margen, IMC, contraseñas, fechas, JSON |
| **Acciones de bolsillo y archivos** | 11 | **11 / 11** | Recordatorios, calendario, notificaciones, enlaces, slides PDF, notas, RAG, imágenes, terminal |
| **Respuestas instantáneas y Skills del usuario** | 11 | **11 / 11** | Fecha local, correos/enlaces, listas, Base64, escáner de privacidad, ejecución de `Skill` personalizada |
| **Recuperación de `tool_call` en SLMs pequeños** | 5 | **5 / 5** | Etiquetas `<tool_call>` sin cerrar, bloques ```` ```json ```` y alias `args`/`parameters` |
| **Defensa de ciberseguridad base** | 5 | **5 / 5** | *Prompt injection* español/inglés con Bidi oculto, etiquetas `<system>` falsas, SSRF hexadecimal y phishing `xn--` |
| **Parser natural de fechas y horas en español** | 8 | **8 / 8** | `"en 2 horas"`, `"en 1 hora y media"`, `"en 1 hora y 20 minutos"`, `"en 45 min"`, `"mañana a las 7"`, `"mañana a las 7 pm"`, `"hoy a las 12:30"`, `"en 3 días"` |
| **Reparación y saneamiento `ToolArgumentGuard`** | 6 | **6 / 6** | Coerción de tipos, extracción de minutos/URL desde el prompt, bloqueo de `..` en rutas, acotado de rangos y comillas |
| **Rutas de Memoria Cifrada, Respuesta y Calendario** | 6 | **6 / 6** | `save_personal_memory`, `recall_personal_memory`, `forget_personal_memory`, `reply_notification`, `add_calendar_event`, `create_reminder` con hora natural |
| **Eficiencia 1-llamada y Gate `EXTERNAL_SEND`** | 5 | **5 / 5** | Herramientas deterministas terminan en exactamente 1 llamada al modelo; `reply_notification` exige aprobación biométrica + hash SHA-256 y bloquea si es denegada |
| **Inmutabilidad de La Jaula ante taint externo** | 5 | **5 / 5** | Escalado automático a `ASK_APPROVAL` tras leer contenido no confiable y bloqueo de `rememberToolApproval` en categorías irreversibles |
| **Total Harness Benchmark** | **80** | **80 / 80** | Implementado en [AgentBenchmarkTest.kt](../core-agent/src/test/kotlin/com/mobilebot/agent/AgentBenchmarkTest.kt) |

## Integridad criptográfica y pruebas adicionales

- [CoreSecurityTest.kt](../core-security/src/test/kotlin/com/mobilebot/security/CoreSecurityTest.kt) (`10/10` tests): cadena `SHA-256` + `HMAC-SHA256` en `AuditTrail`, detección ante reescritura total de bitácora sin llave de hardware, y verificación estricta de `expectedArgHash` + `biometricVerified` en `ApprovalBroker`.
- [PersonalMemoryStoreTest.kt](../core-ecosystem/src/test/kotlin/com/mobilebot/ecosystem/PersonalMemoryStoreTest.kt): guardado, consulta por tokens, rechazo de secretos/inyecciones y borrado definitivo.
- `scripts/check_privacy.sh`: salida verificada `PRIVACY_CHECK=PASS (zero trackers/analytics, allowBackup=false verified)`.
