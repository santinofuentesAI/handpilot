# MobileBot Harness & Security Benchmark (`50/50`)

Suite automatizada reproducible para verificar el enrutamiento de herramientas (`ToolFilter`), el asistente determinista offline (`StarterLocalAssistant`), la recuperación de `tool_call` malformados de modelos GGUF pequeños (`ToolCallParser`), y las defensas de ciberseguridad (`PromptGuard` + `NetworkSafetyGuard`).

## Comando de ejecución

```bash
JAVA_HOME=/home/santinofl/.local/share/jdk-21 ./gradlew :core-agent:test :core-security:test --no-daemon
```

## Resultados verificados (2026-11-26)

| Categoría | Casos | Resultado | Qué valida |
| :--- | :---: | :---: | :--- |
| **Finanzas, matemáticas y utilidades (`code_calc`)** | 18 | **18 / 18** | Porcentajes, descuentos (`500 menos 15%`), IVA, regla de 3, préstamos, interés compuesto, margen, IMC, contraseñas, fechas, JSON |
| **Acciones de bolsillo y archivos** | 11 | **11 / 11** | Recordatorios (`create_reminder`), calendario (`read_calendar_events`), notificaciones (`read_recent_notifications`), enlaces (`check_url_safety`), slides PDF, notas, RAG, imágenes, terminal |
| **Respuestas instantáneas y Skills del usuario** | 11 | **11 / 11** | Fecha local, correos/enlaces, listas, Base64, escáner de privacidad, ejecución de `Skill` personalizada |
| **Recuperación de `tool_call` en SLMs pequeños** | 5 | **5 / 5** | Etiquetas `<tool_call>` sin cerrar, bloques ```` ```json ```` y alias `args`/`parameters` |
| **Defensa de ciberseguridad** | 5 | **5 / 5** | *Prompt injection* español/inglés con Bidi oculto, etiquetas `<system>` falsas, SSRF hexadecimal y phishing `xn--` |
| **Total Harness Benchmark** | **50** | **50 / 50** | Implementado en [AgentBenchmarkTest.kt](../core-agent/src/test/kotlin/com/mobilebot/agent/AgentBenchmarkTest.kt) |

## Integridad criptográfica y pruebas de módulo de seguridad

En [CoreSecurityTest.kt](../core-security/src/test/kotlin/com/mobilebot/security/CoreSecurityTest.kt) se verifica además:
- Cadena SHA-256 en `AuditTrail` (`prevHash` → `entryHash` + detección inmediata de manipulación de cualquier registro).
- Vinculación de cada aprobación humana (`ApprovalBroker`) al hash SHA-256 de los argumentos exactos solicitados.
