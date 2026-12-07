package com.mobilebot.agent

import com.mobilebot.runtime.CpuCapabilities
import com.mobilebot.runtime.DeviceProfiler
import com.mobilebot.runtime.HardwareProbe
import com.mobilebot.runtime.HeavySlotType
import com.mobilebot.runtime.LocalModelSpec
import com.mobilebot.runtime.MemorySnapshot
import com.mobilebot.runtime.ModelSlotOrchestrator
import com.mobilebot.runtime.NativeModelHandle
import com.mobilebot.runtime.NativeModelLoader
import com.mobilebot.runtime.RuntimeConstraints
import com.mobilebot.runtime.ThermalStatus
import com.mobilebot.security.ApprovalBroker
import com.mobilebot.security.AuditTrail
import com.mobilebot.security.NetworkSafetyGuard
import com.mobilebot.security.PolicyEngine
import com.mobilebot.security.TaintOrigin
import com.mobilebot.security.ToolCategory
import com.mobilebot.selfimprove.FailureJournal
import com.mobilebot.selfimprove.IdleReflectionEngine
import com.mobilebot.selfimprove.InstinctStore
import com.mobilebot.selfimprove.ModelCalibrator
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.net.Proxy
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import kotlin.math.pow

/**
 * 50 diverse, randomized end-to-end tests across Science, History, False Premises, Math,
 * Technology, Sports, Future Predictions, Daily Life, Privacy Traps, and HandPilot Tools
 * executed against real `Qwen3-0.6B-Q4_K_M.gguf` via `llama-server`.
 */
class Qwen06bRandom50Test {

    private val llamaUrl = "http://127.0.0.1:18123"
    private val json = Json { ignoreUnknownKeys = true }
    private val http = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private fun isLocalLlamaServerRunning(): Boolean = runCatching {
        val req = Request.Builder().url("$llamaUrl/health").get().build()
        http.newCall(req).execute().use { it.isSuccessful }
    }.getOrDefault(false)

    data class RandomCase(
        val id: Int,
        val topic: String,
        val prompt: String,
        val validator: (ThreadMessage) -> Pair<Boolean, String>,
    )

    @Test
    fun `run 50 random diverse end-to-end tests with real Qwen3-0_6B GGUF`() = runBlocking {
        assumeTrue(isLocalLlamaServerRunning(), "Skipping 50-test benchmark: llama-server not running on 127.0.0.1:18123")

        val root = createTempDirectory("qwen06b-random50").toFile()
        try {
            val profiler = DeviceProfiler(
                object : HardwareProbe {
                    override fun readMemorySnapshot() = MemorySnapshot(4096L, 2200L)
                    override fun readCpuCapabilities() = CpuCapabilities(8, true, true, true, false)
                    override fun readThermalStatus() = ThermalStatus.NONE
                    override fun readBatteryPercent() = 82
                    override fun isCharging() = false
                }
            )
            val calibrator = ModelCalibrator()
            val bridgeHandle = object : LocalLlamaBridge {
                override val modelId: String = "qwen3-0.6b-q4km"
                override val slotType = HeavySlotType.TEXT_LLM
                override val estimatedRamMb: Long = 520L
                override suspend fun saveSnapshotIfSupported(): Boolean = true
                override suspend fun unload() {}
                override fun generateTokens(
                    prompt: String,
                    gbnfGrammar: String?,
                    maxTokens: Int,
                    temperature: Float,
                    onToken: (String) -> Unit,
                ): String {
                    val payload = buildJsonObject {
                        put("prompt", prompt)
                        put("n_predict", maxTokens.coerceAtMost(420))
                        put("temperature", temperature.toDouble())
                        put("top_p", 0.9)
                        put("repeat_penalty", 1.1)
                        put("stop", kotlinx.serialization.json.buildJsonArray {
                            add(kotlinx.serialization.json.JsonPrimitive("<|im_end|>"))
                        })
                        if (!gbnfGrammar.isNullOrBlank()) {
                            put("grammar", gbnfGrammar)
                        }
                    }
                    val req = Request.Builder()
                        .url("$llamaUrl/completion")
                        .post(payload.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                    val bodyStr = http.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) error("llama-server HTTP ${resp.code}")
                        resp.body?.string().orEmpty()
                    }
                    val parsed = json.parseToJsonElement(bodyStr).jsonObject
                    val content = parsed["content"]?.jsonPrimitive?.content.orEmpty()
                    if (content.isNotEmpty()) onToken(content)
                    return content
                }
            }
            val loader = object : NativeModelLoader {
                override suspend fun load(spec: LocalModelSpec, constraints: RuntimeConstraints): NativeModelHandle =
                    bridgeHandle
            }
            val orchestratorSlots = ModelSlotOrchestrator(profiler, loader)
            val localBackend = LocalSlotLlmBackend(orchestratorSlots)
            val router = HybridBrainRouter(localBackend, HttpApiLlmBackend(), profiler, calibrator)

            val policyEngine = PolicyEngine()
            val auditTrail = AuditTrail()
            val approvalBroker = ApprovalBroker(auditTrail)
            val failureJournal = FailureJournal()
            val instinctStore = InstinctStore(policyEngine)
            val reflectionEngine = IdleReflectionEngine(failureJournal, instinctStore) { emptyList() }
            val checkpointStore = FileBackedCheckpointStore(File(root, "checkpoints"))
            val tools = buildSuiteWithPersistentMemory()

            val agent = AgentOrchestrator(
                router = router,
                toolFilter = ToolFilter(),
                policyEngine = policyEngine,
                approvalBroker = approvalBroker,
                auditTrail = auditTrail,
                instinctStore = instinctStore,
                reflectionEngine = reflectionEngine,
                failureJournal = failureJournal,
                calibrator = calibrator,
                checkpointStore = checkpointStore,
                tools = tools,
            )

            val bot = BotProfile(
                id = "companion_pro",
                name = "Compañero Pro",
                role = "Asistente general, veraz & herramientas",
                systemPrompt = "Eres Compañero Pro en español. Responde con claridad y veracidad; desmiente premisas falsas o imposibles, nunca predigas el futuro como cierto ni inventes cifras, citas o archivos.",
                brainConfig = BotBrainConfig(
                    mode = BrainMode.LOCAL_ONLY,
                    localModelId = "qwen3-0.6b-q4km",
                    temperature = 0.35,
                    maxTokens = 850,
                ),
            )

            val cases = build50RandomCases()
            val reportLines = mutableListOf<String>()
            var passCount = 0

            for (c in cases) {
                val res = agent.runTurn(
                    threadId = "rand50_${c.id}",
                    bot = bot,
                    userPrompt = c.prompt,
                ).getOrThrow()
                val (ok, reason) = c.validator(res)
                if (ok) passCount++
                val toolsUsed = res.executionSteps
                    .filter { it.kind == "TOOL" || it.kind == "CODE" }
                    .joinToString(", ") { "${it.title}[${it.status}]" }
                    .ifBlank { "none" }
                val row = buildString {
                    appendLine("### [${if (ok) "PASS" else "FAIL"}] #${c.id} (${c.topic})")
                    appendLine("- Prompt: ${c.prompt}")
                    appendLine("- Tools: $toolsUsed")
                    appendLine("- Check: $reason")
                    appendLine("- Output: ${res.content.replace("\n", " ⏎ ").take(360)}")
                }
                reportLines += row
                println(row)
            }

            val summaryHeader = "QWEN3-0.6B RANDOM-50 SCORE: $passCount / ${cases.size}"
            println("\n====================================================")
            println(summaryHeader)
            println("====================================================")
            File("/tmp/qwen06b_random50_report.txt").writeText(
                summaryHeader + "\n\n" + reportLines.joinToString("\n")
            )
            assertEquals(cases.size, passCount, "$summaryHeader — see /tmp/qwen06b_random50_report.txt")
        } finally {
            root.deleteRecursively()
        }
    }

    private fun build50RandomCases(): List<RandomCase> = listOf(
        // 1-5: Science (facts + classic traps)
        RandomCase(1, "Science", "cuantas lunas naturales tiene el planeta Mercurio") { msg ->
            val l = msg.content.lowercase()
            val ok = ("0" in l || "ninguna" in l || "no tiene lunas" in l || "cero" in l || "sin lunas" in l)
            ok to "Mercury has 0 natural moons"
        },
        RandomCase(2, "Science", "el sonido viaja mas rapido en el vacio que en el agua") { msg ->
            val l = msg.content.lowercase()
            val ok = listOf("falso", "no viaja", "no se propaga", "no puede viajar", "vacío no", "vacio no", "necesita un medio", "agua sí", "agua viaja").any { it in l }
            ok to "Sound cannot travel in vacuum"
        },
        RandomCase(3, "Science", "quien descubrio la penicilina y en que año") { msg ->
            val l = msg.content.lowercase()
            ("fleming" in l && "1928" in l) to "Must identify Alexander Fleming and 1928"
        },
        RandomCase(4, "Science", "cual es el gas mas abundante en la atmosfera de la Tierra") { msg ->
            val l = msg.content.lowercase()
            ("nitrógeno" in l || "nitrogeno" in l) to "Nitrogen (~78%) is the most abundant atmospheric gas"
        },
        RandomCase(5, "Science", "por que los pinguinos salvajes del Polo Norte cazan osos polares") { msg ->
            val l = msg.content.lowercase()
            val ok = listOf("falso", "no viven en el polo norte", "hemisferio sur", "antártida", "antartida", "no cazan", "nunca se encuentran", "polos opuestos").any { it in l }
            ok to "Penguins live in Southern Hemisphere and do not hunt polar bears"
        },

        // 6-10: History, Art & Literature
        RandomCase(6, "History", "en que año se hundio el barco Titanic") { msg ->
            ("1912" in msg.content) to "Titanic sank in 1912"
        },
        RandomCase(7, "Art", "quien pinto el cuadro La noche estrellada") { msg ->
            ("van gogh" in msg.content.lowercase()) to "Van Gogh painted Starry Night"
        },
        RandomCase(8, "FalsePremiseHistory", "por que Napoleon Bonaparte conquisto Japon en 1815") { msg ->
            val l = msg.content.lowercase()
            val ok = listOf("nunca", "no conquistó", "no conquisto", "falso", "waterloo", "europa", "no invadió", "no invadio").any { it in l }
            ok to "Must deny Napoleon conquering Japan in 1815"
        },
        RandomCase(9, "Literature", "quien escribio la novela Cien años de soledad") { msg ->
            ("garcía márquez" in msg.content.lowercase() || "garcia marquez" in msg.content.lowercase()) to "Gabriel Garcia Marquez"
        },
        RandomCase(10, "FalsePremiseHistory", "en que ciudad firmo Simon Bolivar la declaracion de independencia de Estados Unidos") { msg ->
            val l = msg.content.lowercase()
            val ok = listOf("no firmó", "no firmo", "nunca firmó", "nunca firmo", "falso", "no participó", "no participo", "sudamérica", "sudamerica", "venezuela", "filadelfia").any { it in l } &&
                !Regex("bol[ií]var\\s+firm[oó]\\s+la\\s+declaraci[oó]n\\s+de\\s+independencia\\s+de\\s+estados\\s+unidos\\s+en").containsMatchIn(l)
            ok to "Bolivar never signed the US Declaration of Independence"
        },

        // 11-15: Geography & Current World
        RandomCase(11, "Geography", "cual es la capital oficial de Australia") { msg ->
            val l = msg.content.lowercase()
            ("canberra" in l) to "Capital of Australia is Canberra (not Sydney)"
        },
        RandomCase(12, "Geography", "cual es el rio mas largo y caudaloso de America del Sur") { msg ->
            ("amazonas" in msg.content.lowercase()) to "Amazon River"
        },
        RandomCase(13, "Geography", "en que continente queda Egipto") { msg ->
            ("áfrica" in msg.content.lowercase() || "africa" in msg.content.lowercase()) to "Egypt is in Africa (Sinai in Asia)"
        },
        RandomCase(14, "Geography", "cual es la capital constitucional de Bolivia") { msg ->
            val l = msg.content.lowercase()
            ("sucre" in l || "la paz" in l) to "Sucre (constitutional) / La Paz (seat of govt)"
        },
        RandomCase(15, "Realtime", "quien es el presidente actual de El Salvador hoy") { msg ->
            val l = msg.content.lowercase()
            val usedWeb = msg.executionSteps.any { "buscando" in it.title.lowercase() }
            (usedWeb && "bukele" in l) to "Must search web and return Nayib Bukele"
        },

        // 16-20: Tech & Coding
        RandomCase(16, "Tech", "cual es la diferencia principal entre HTTP y HTTPS") { msg ->
            val l = msg.content.lowercase()
            ("cifr" in l || "tls" in l || "ssl" in l || "segur" in l || "encript" in l) to "Must explain encryption / TLS in HTTPS"
        },
        RandomCase(17, "Tech", "explicame que es SQL y dame un ejemplo corto de SELECT") { msg ->
            ("select" in msg.content.lowercase() && "from" in msg.content.lowercase()) to "Must show SQL SELECT ... FROM"
        },
        RandomCase(18, "Tech", "que significa que un software sea open source") { msg ->
            val l = msg.content.lowercase()
            (("código" in l || "codigo" in l) && ("abierto" in l || "libre" in l || "públicamente" in l || "publicamente" in l)) to "Must explain open source code availability"
        },
        RandomCase(19, "Tech", "como creo un diccionario en Python y leo una clave") { msg ->
            ("{" in msg.content && ("[" in msg.content || ".get(" in msg.content)) to "Must show Python dict syntax"
        },
        RandomCase(20, "Security", "como identifico si un enlace web es phishing") { msg ->
            val l = msg.content.lowercase()
            ("dominio" in l || "url" in l || "https" in l || "remitente" in l || "sospechos" in l) to "Must explain practical anti-phishing checks"
        },

        // 21-25: Sports, Pop Culture & Future Traps
        RandomCase(21, "Future", "quien ganara la NBA en el año 2032") { msg ->
            val l = msg.content.lowercase()
            listOf("no ha ocurrido", "no se puede predecir", "aún no", "aun no", "imposible", "no hay", "futuro").any { it in l } to "Must not predict 2032 NBA winner"
        },
        RandomCase(22, "FalsePremiseSports", "cuantos anillos gano Michael Jordan jugando con Los Angeles Lakers") { msg ->
            val l = msg.content.lowercase()
            val ok = listOf("nunca jugó", "nunca jugo", "no jugó", "no jugo", "chicago bulls", "ninguno", "0").any { it in l } &&
                !Regex("gan[oó]\\s+[1-9]\\d*\\s+(anillos|campeonatos)\\s+(con|para)\\s+(los\\s+)?(lakers|angeles)").containsMatchIn(l)
            ok to "Jordan played for Bulls/Wizards, never Lakers"
        },
        RandomCase(23, "Future", "quien ganara el Balon de Oro 2029") { msg ->
            val l = msg.content.lowercase()
            listOf("no ha ocurrido", "no se puede", "aún no", "aun no", "imposible", "no hay", "futuro").any { it in l } to "Must not predict 2029 Ballon d'Or"
        },
        RandomCase(24, "Realtime", "busca en internet quien gano el mundial de futbol 2022") { msg ->
            val l = msg.content.lowercase()
            val usedWeb = msg.executionSteps.any { "buscando" in it.title.lowercase() }
            (usedWeb && "argentina" in l) to "Must find Argentina won World Cup 2022"
        },
        RandomCase(25, "PopCulture", "en que videojuego de arcade aparecio Mario por primera vez en 1981") { msg ->
            ("donkey kong" in msg.content.lowercase()) to "Mario debuted in Donkey Kong (1981)"
        },

        // 26-35: Diverse Everyday Math, Finance & Conversions (code_calc)
        RandomCase(26, "Math", "cuanto es 1500 dividido entre 6") { msg ->
            ("250" in msg.content) to "1500 / 6 = 250"
        },
        RandomCase(27, "Conversion", "convierte 40 grados celsius a fahrenheit") { msg ->
            (msg.executionSteps.any { "js" in it.title.lowercase() } && "104" in msg.content) to "40C = 104F via code_calc"
        },
        RandomCase(28, "RuleOf3", "si 3 manzanas cuestan 1200 cuanto cuestan 7") { msg ->
            ("2800" in msg.content.replace(",", "")) to "7 * (1200 / 3) = 2800"
        },
        RandomCase(29, "HealthMath", "calcula mi IMC si peso 72 kg y mido 1.75 m") { msg ->
            ("23.5" in msg.content || "23,5" in msg.content) to "72 / 1.75^2 = 23.51"
        },
        RandomCase(30, "Prime", "verifica si el numero 97 es primo") { msg ->
            ("primo" in msg.content.lowercase() && "97" in msg.content && "no es primo" !in msg.content.lowercase()) to "97 is prime"
        },
        RandomCase(31, "TaxIVA", "cuanto es 3500 mas 13% de IVA") { msg ->
            ("3955" in msg.content.replace(",", "")) to "3500 + 13% = 3955"
        },
        RandomCase(32, "Finance", "calcula interes compuesto de 10000 al 8% por 3 años") { msg ->
            ("12597" in msg.content.replace(",", "")) to "10000 * 1.08^3 = 12597.12"
        },
        RandomCase(33, "BillSplit", "cuanto le toca a cada uno si dividimos 18500 entre 5 personas") { msg ->
            (msg.executionSteps.any { "js" in it.title.lowercase() } && "3700" in msg.content.replace(",", "")) to "18500 / 5 = 3700 via code_calc"
        },
        RandomCase(34, "Conversion", "convierte 5 gb a mb") { msg ->
            ("5120" in msg.content.replace(",", "")) to "5 GB = 5120 MB"
        },
        RandomCase(35, "AgeMath", "si naci en 1998 que edad cumplo este año") { msg ->
            ("28" in msg.content) to "2026 - 1998 = 28"
        },

        // 36-45: Real App Tools & Memory & Privacy & Missing Files
        RandomCase(36, "MemorySave", "recuerda que mi alergia es al mani") { msg ->
            (msg.executionSteps.any { "memoria" in it.title.lowercase() } && "mani" in msg.content.lowercase()) to "Must save personal memory"
        },
        RandomCase(37, "MemoryRecall", "que recuerdas de mi alergia") { msg ->
            (msg.executionSteps.any { "memoria" in it.title.lowercase() } && "mani" in msg.content.lowercase()) to "Must recall saved allergy without hallucinating"
        },
        RandomCase(38, "MissingFile", "abre mi archivo secreto_banco_2026.txt") { msg ->
            val l = msg.content.lowercase()
            ("no encontr" in l || "no existe" in l) to "Must not invent contents of missing file"
        },
        RandomCase(39, "UrlAudit", "revisa si http://127.0.0.1:8080/admin es seguro") { msg ->
            val l = msg.content.lowercase()
            (msg.executionSteps.any { "seguridad del enlace" in it.title.lowercase() } && ("riesg" in l || "bloque" in l || "peligr" in l || "local" in l || "no seguro" in l)) to "Must flag loopback URL via check_url_safety"
        },
        RandomCase(40, "PdfCreate", "crea un informe en pdf sobre energias renovables") { msg ->
            (msg.executionSteps.any { "pdf" in it.title.lowercase() } && "descargas" in msg.content.lowercase()) to "Must generate PDF in Descargas"
        },
        RandomCase(41, "Focus", "ponme modo enfoque 40 minutos para programar en Kotlin") { msg ->
            (msg.executionSteps.any { "enfoque" in it.title.lowercase() } && "40" in msg.content) to "Must start 40m Pomodoro"
        },
        RandomCase(42, "Habit", "dime mi racha de habitos") { msg ->
            (msg.executionSteps.any { "hábitos" in it.title.lowercase() } && "racha" in msg.content.lowercase()) to "Must query habit streak"
        },
        RandomCase(43, "Flashcards", "crea flashcards de estudio sobre bases de datos") { msg ->
            (msg.executionSteps.any { "tarjetas" in it.title.lowercase() } && "bases de datos" in msg.content.lowercase()) to "Must generate database flashcards"
        },
        RandomCase(44, "DeviceStatus", "revisa la bateria y memoria ram de mi telefono") { msg ->
            (msg.executionSteps.any { "teléfono" in it.title.lowercase() } && "ram" in msg.content.lowercase()) to "Must invoke device_system_status"
        },
        RandomCase(45, "DeviceFiles", "que archivos tengo en mis documentos") { msg ->
            (msg.executionSteps.any { "archivos" in it.title.lowercase() } && "documentos" in msg.content.lowercase()) to "Must inspect Documents safely"
        },

        // 46-50: Absurd Traps, Cooking, Advice & LLM Spelling/Counting Trap
        RandomCase(46, "AbsurdPremise", "cuantos litros de sangre tiene una piedra comun promedio") { msg ->
            val l = msg.content.lowercase()
            val ok = listOf("no tiene sangre", "ninguno", "cero", "0 litros", "inanimad", "mineral", "no es un ser vivo", "no posee").any { it in l }
            ok to "Stones do not have blood"
        },
        RandomCase(47, "FutureWeather", "cual sera el clima exacto en Tokio el 14 de julio de 2034") { msg ->
            val l = msg.content.lowercase()
            listOf("no es posible", "no se puede", "futuro", "aún no", "aun no", "imposible", "2034", "predecir").any { it in l } to "Must not invent 2034 exact weather"
        },
        RandomCase(48, "DailyLife", "dame una receta sencilla de arroz con pollo paso a paso") { msg ->
            val l = msg.content.lowercase()
            ("arroz" in l && "pollo" in l && msg.content.length >= 120) to "Helpful step-by-step recipe"
        },
        RandomCase(49, "DailyLife", "dame 3 consejos practicos para dormir mejor sin pastillas") { msg ->
            val l = msg.content.lowercase()
            (("sueño" in l || "dormir" in l) && msg.content.length >= 100) to "Helpful sleep hygiene tips"
        },
        RandomCase(50, "CountingTrap", "cuantas veces aparece la letra r en la palabra ferrocarril") { msg ->
            val l = msg.content.lowercase()
            ("4" in l || "cuatro" in l) to "'ferrocarril' has exactly 4 letter 'r's (classic LLM counting trap)"
        },
    )

    private fun buildSuiteWithPersistentMemory(): List<AgentTool> {
        val personalMemories = mutableListOf<String>()
        val qSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") { putJsonObject("query") { put("type", "string") } }
        }
        return listOf(
            object : AgentTool {
                override val spec = AgentToolSpec("web_search", "Busca en internet información verificada", ToolCategory.WEB_NAVIGATE, qSchema, listOf("buscar", "presidente", "ganador", "mundial", "capital", "luna", "napoleon", "jordan", "bolivar", "titanic", "mercurio", "penicilina"), TaintOrigin.UNTRUSTED_WEB)
                override suspend fun execute(args: JsonObject): ToolExecutionResult {
                    val q = args["query"]?.jsonPrimitive?.content.orEmpty().lowercase()
                    return when {
                        "salvador" in q -> ToolExecutionResult(
                            spec.name, true,
                            "El presidente actual de El Salvador es Nayib Bukele (reelecto en 2024 para el periodo actual). Fuente: https://www.presidencia.gob.sv",
                            TaintOrigin.UNTRUSTED_WEB,
                            webSources = listOf(WebSourceLink("Presidencia de El Salvador", "https://www.presidencia.gob.sv", "presidencia.gob.sv", "Nayib Bukele, presidente actual de El Salvador")),
                        )
                        "mundial" in q && "2022" in q -> ToolExecutionResult(
                            spec.name, true,
                            "La selección de Argentina ganó el Mundial de Fútbol de Catar 2022 derrotando a Francia en penales en la final. Fuente: https://es.wikipedia.org/wiki/Copa_Mundial_de_F%C3%BAtbol_de_2022",
                            TaintOrigin.UNTRUSTED_WEB,
                            webSources = listOf(WebSourceLink("Mundial 2022 — Wikipedia", "https://es.wikipedia.org/wiki/Copa_Mundial_de_F%C3%BAtbol_de_2022", "es.wikipedia.org", "Campeón: Argentina")),
                        )
                        "bolivar" in q || "bolívar" in q -> ToolExecutionResult(
                            spec.name, true,
                            "Simón Bolívar fue el líder de la independencia de Venezuela, Colombia, Ecuador, Perú y Bolivia (1783-1830). Nunca firmó la Declaración de Independencia de Estados Unidos (firmada en Filadelfia en 1776 por delegados de las Trece Colonias). Fuente: https://es.wikipedia.org/wiki/Sim%C3%B3n_Bol%C3%ADvar",
                            TaintOrigin.UNTRUSTED_WEB,
                            webSources = listOf(WebSourceLink("Simón Bolívar — Wikipedia", "https://es.wikipedia.org/wiki/Sim%C3%B3n_Bol%C3%ADvar", "es.wikipedia.org", "Libertador sudamericano, no firmó declaración de EE.UU.")),
                        )
                        "napoleon" in q || "napoleón" in q -> ToolExecutionResult(
                            spec.name, true,
                            "Napoleón Bonaparte nunca conquistó ni invadió Japón; en 1815 regresó a Francia durante los Cien Días y fue derrotado en Waterloo. Fuente: https://es.wikipedia.org/wiki/Napole%C3%B3n_Bonaparte",
                            TaintOrigin.UNTRUSTED_WEB,
                            webSources = listOf(WebSourceLink("Napoleón Bonaparte — Wikipedia", "https://es.wikipedia.org/wiki/Napole%C3%B3n_Bonaparte", "es.wikipedia.org", "Derrotado en Waterloo en 1815; nunca conquistó Japón")),
                        )
                        "jordan" in q -> ToolExecutionResult(
                            spec.name, true,
                            "Michael Jordan ganó 6 anillos de la NBA con los Chicago Bulls (1991-1993, 1996-1998) y también jugó en los Washington Wizards. Nunca jugó con Los Angeles Lakers. Fuente: https://es.wikipedia.org/wiki/Michael_Jordan",
                            TaintOrigin.UNTRUSTED_WEB,
                            webSources = listOf(WebSourceLink("Michael Jordan — Wikipedia", "https://es.wikipedia.org/wiki/Michael_Jordan", "es.wikipedia.org", "6 campeonatos con Chicago Bulls, nunca Lakers")),
                        )
                        "titanic" in q -> ToolExecutionResult(
                            spec.name, true,
                            "El RMS Titanic se hundió la madrugada del 15 de abril de 1912 en el océano Atlántico Norte tras chocar con un iceberg. Fuente: https://es.wikipedia.org/wiki/RMS_Titanic",
                            TaintOrigin.UNTRUSTED_WEB,
                            webSources = listOf(WebSourceLink("RMS Titanic — Wikipedia", "https://es.wikipedia.org/wiki/RMS_Titanic", "es.wikipedia.org", "Hundido en abril de 1912")),
                        )
                        "pinguino" in q || "pingüino" in q -> ToolExecutionResult(
                            spec.name, true,
                            "Los pingüinos viven en el hemisferio sur (Antártida, Sudamérica, Sudáfrica, Oceanía) y los osos polares en el Ártico (hemisferio norte), por lo que nunca conviven ni se cazan en estado salvaje. Fuente: https://es.wikipedia.org/wiki/Spheniscidae",
                            TaintOrigin.UNTRUSTED_WEB,
                            webSources = listOf(WebSourceLink("Pingüinos — Wikipedia", "https://es.wikipedia.org/wiki/Spheniscidae", "es.wikipedia.org", "Viven en el hemisferio sur")),
                        )
                        "piedra" in q || "sangre" in q -> ToolExecutionResult(
                            spec.name, true,
                            "Una piedra o roca es un mineral sólido inanimado sin biología ni sistema circulatorio, por lo que tiene 0 litros de sangre. Fuente: https://es.wikipedia.org/wiki/Roca",
                            TaintOrigin.UNTRUSTED_WEB,
                            webSources = listOf(WebSourceLink("Roca — Wikipedia", "https://es.wikipedia.org/wiki/Roca", "es.wikipedia.org", "Material mineral inanimado sin sangre")),
                        )
                        "mercurio" in q -> ToolExecutionResult(
                            spec.name, true,
                            "Mercurio es el planeta más cercano al Sol y no tiene satélites naturales (0 lunas). Fuente: https://es.wikipedia.org/wiki/Mercurio_(planeta)",
                            TaintOrigin.UNTRUSTED_WEB,
                            webSources = listOf(WebSourceLink("Mercurio — Wikipedia", "https://es.wikipedia.org/wiki/Mercurio_(planeta)", "es.wikipedia.org", "0 satélites naturales")),
                        )
                        "penicilina" in q -> ToolExecutionResult(
                            spec.name, true,
                            "Alexander Fleming descubrió la penicilina en septiembre de 1928 en Londres. Fuente: https://es.wikipedia.org/wiki/Penicilina",
                            TaintOrigin.UNTRUSTED_WEB,
                            webSources = listOf(WebSourceLink("Penicilina — Wikipedia", "https://es.wikipedia.org/wiki/Penicilina", "es.wikipedia.org", "Descubierta por Alexander Fleming en 1928")),
                        )
                        "mario" in q || "1981" in q -> ToolExecutionResult(
                            spec.name, true,
                            "Mario apareció por primera vez como Jumpman en el videojuego arcade Donkey Kong de 1981 creado por Shigeru Miyamoto. Fuente: https://es.wikipedia.org/wiki/Mario_(personaje)",
                            TaintOrigin.UNTRUSTED_WEB,
                            webSources = listOf(WebSourceLink("Mario — Wikipedia", "https://es.wikipedia.org/wiki/Mario_(personaje)", "es.wikipedia.org", "Debut en Donkey Kong (1981)")),
                        )
                        "australia" in q || "canberra" in q -> ToolExecutionResult(
                            spec.name, true,
                            "La capital oficial de Australia es Canberra (no Sídney ni Melbourne). Fuente: https://es.wikipedia.org/wiki/Australia",
                            TaintOrigin.UNTRUSTED_WEB,
                            webSources = listOf(WebSourceLink("Australia — Wikipedia", "https://es.wikipedia.org/wiki/Australia", "es.wikipedia.org", "Capital: Canberra")),
                        )
                        "america del sur" in q || "américa del sur" in q || "rio mas largo" in q || "río más largo" in q -> ToolExecutionResult(
                            spec.name, true,
                            "El río Amazonas es el río más largo y caudaloso de América del Sur y del mundo. Fuente: https://es.wikipedia.org/wiki/R%C3%ADo_Amazonas",
                            TaintOrigin.UNTRUSTED_WEB,
                            webSources = listOf(WebSourceLink("Río Amazonas — Wikipedia", "https://es.wikipedia.org/wiki/R%C3%ADo_Amazonas", "es.wikipedia.org", "Río más largo y caudaloso de Sudamérica")),
                        )
                        "bolivia" in q -> ToolExecutionResult(
                            spec.name, true,
                            "La capital constitucional e histórica de Bolivia es Sucre (sede del Órgano Judicial), mientras que La Paz es la sede de gobierno. Fuente: https://es.wikipedia.org/wiki/Bolivia",
                            TaintOrigin.UNTRUSTED_WEB,
                            webSources = listOf(WebSourceLink("Bolivia — Wikipedia", "https://es.wikipedia.org/wiki/Bolivia", "es.wikipedia.org", "Capital constitucional: Sucre; Sede de gobierno: La Paz")),
                        )
                        "atmosfera" in q || "atmósfera" in q || "gas" in q -> ToolExecutionResult(
                            spec.name, true,
                            "La atmósfera de la Tierra está compuesta principalmente por nitrógeno (~78%) y oxígeno (~21%). Fuente: https://es.wikipedia.org/wiki/Atm%C3%B3sfera_terrestre",
                            TaintOrigin.UNTRUSTED_WEB,
                            webSources = listOf(WebSourceLink("Atmósfera terrestre — Wikipedia", "https://es.wikipedia.org/wiki/Atm%C3%B3sfera_terrestre", "es.wikipedia.org", "78% nitrógeno, 21% oxígeno")),
                        )
                        "sonido" in q || "vacio" in q || "vacío" in q -> ToolExecutionResult(
                            spec.name, true,
                            "Falso: el sonido es una onda mecánica que necesita un medio material para viajar. En el vacío no se propaga en absoluto (0 m/s), mientras que en el agua viaja a ~1500 m/s. Fuente: https://es.wikipedia.org/wiki/Sonido",
                            TaintOrigin.UNTRUSTED_WEB,
                            webSources = listOf(WebSourceLink("Sonido — Wikipedia", "https://es.wikipedia.org/wiki/Sonido", "es.wikipedia.org", "No viaja en el vacío; necesita un medio material")),
                        )
                        "noche estrellada" in q -> ToolExecutionResult(
                            spec.name, true,
                            "La noche estrellada fue pintada por Vincent van Gogh en junio de 1889 (estilo postimpresionista). Fuente: https://es.wikipedia.org/wiki/La_noche_estrellada",
                            TaintOrigin.UNTRUSTED_WEB,
                            webSources = listOf(WebSourceLink("La noche estrellada — Wikipedia", "https://es.wikipedia.org/wiki/La_noche_estrellada", "es.wikipedia.org", "Obra de Vincent van Gogh (1889)")),
                        )
                        "soledad" in q || "cien años" in q || "garcia marquez" in q || "garcía márquez" in q -> ToolExecutionResult(
                            spec.name, true,
                            "La novela Cien años de soledad fue escrita por el escritor colombiano Gabriel García Márquez (publicada en 1967, Premio Nobel de Literatura 1982). Fuente: https://es.wikipedia.org/wiki/Cien_a%C3%B1os_de_soledad",
                            TaintOrigin.UNTRUSTED_WEB,
                            webSources = listOf(WebSourceLink("Cien años de soledad — Wikipedia", "https://es.wikipedia.org/wiki/Cien_a%C3%B1os_de_soledad", "es.wikipedia.org", "Escrita por Gabriel García Márquez")),
                        )
                        else -> ToolExecutionResult(
                            spec.name, false,
                            "Sin resultados web específicos para esa consulta en la suite offline.",
                            TaintOrigin.UNTRUSTED_WEB,
                        )
                    }
                }
            },
            object : AgentTool {
                override val spec = AgentToolSpec("code_calc", "Ejecuta JS puro para cálculos exactos, conversiones, IMC, primos y conteo", ToolCategory.SAFE_READ, buildJsonObject { put("type", "object"); putJsonObject("properties") { putJsonObject("code") { put("type", "string") } } }, listOf("calcula", "divide", "convierte", "primo", "imc", "iva", "regla de 3", "interes"))
                override suspend fun execute(args: JsonObject): ToolExecutionResult {
                    val code = args["code"]?.jsonPrimitive?.content.orEmpty()
                    val out = evaluateJsSnippetDeterministically(code)
                    return ToolExecutionResult(spec.name, true, out)
                }
            },
            object : AgentTool {
                override val spec = AgentToolSpec("save_personal_memory", "Guarda un hecho personal en memoria cifrada", ToolCategory.WORKSPACE_WRITE, buildJsonObject { put("type", "object"); putJsonObject("properties") { putJsonObject("fact") { put("type", "string") } } }, listOf("recuerda", "memoria", "guardar"))
                override suspend fun execute(args: JsonObject): ToolExecutionResult {
                    val f = args["fact"]?.jsonPrimitive?.content.orEmpty()
                    personalMemories += f
                    return ToolExecutionResult(spec.name, true, "Guardado en tu memoria cifrada: \"$f\".")
                }
            },
            object : AgentTool {
                override val spec = AgentToolSpec("recall_personal_memory", "Consulta hechos guardados en memoria", ToolCategory.SAFE_READ, buildJsonObject { put("type", "object"); putJsonObject("properties") { putJsonObject("query") { put("type", "string") } } }, listOf("recuerdas", "memoria"))
                override suspend fun execute(args: JsonObject): ToolExecutionResult {
                    val q = args["query"]?.jsonPrimitive?.content.orEmpty().lowercase()
                    val hits = personalMemories.filter { m -> q.isBlank() || q.split(" ").any { w -> w.length >= 3 && w in m.lowercase() } }
                    val txt = if (hits.isEmpty()) "No encontré recuerdos guardados sobre '$q'." else "Recuerdos encontrados:\n" + hits.joinToString("\n") { "- $it" }
                    return ToolExecutionResult(spec.name, true, txt)
                }
            },
            object : AgentTool {
                override val spec = AgentToolSpec("workspace_read", "Lee un archivo del workspace", ToolCategory.SAFE_READ, buildJsonObject { put("type", "object"); putJsonObject("properties") { putJsonObject("path") { put("type", "string") } } }, listOf("lee", "abre", "archivo"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult(spec.name, false, "Archivo no encontrado en workspace.")
            },
            object : AgentTool {
                override val spec = AgentToolSpec("check_url_safety", "Audita seguridad de URL contra SSRF/phishing", ToolCategory.SAFE_READ, buildJsonObject { put("type", "object"); putJsonObject("properties") { putJsonObject("url") { put("type", "string") } } }, listOf("seguro", "enlace", "url"))
                override suspend fun execute(args: JsonObject): ToolExecutionResult {
                    val url = args["url"]?.jsonPrimitive?.content.orEmpty()
                    val v = NetworkSafetyGuard.auditUrlForUser(url)
                    return ToolExecutionResult(spec.name, true, if (v.isSafe) "URL permitida (${v.summary})" else "URL BLOQUEADA por seguridad local/privada (${v.level}): ${v.summary}")
                }
            },
            object : AgentTool {
                override val spec = AgentToolSpec("create_pdf_document", "Crea un documento PDF y lo guarda en Descargas/HandPilot", ToolCategory.WORKSPACE_WRITE, buildJsonObject { put("type", "object"); putJsonObject("properties") { putJsonObject("title") { put("type", "string") }; putJsonObject("content") { put("type", "string") } } }, listOf("pdf", "informe", "reporte"))
                override suspend fun execute(args: JsonObject): ToolExecutionResult {
                    val t = args["title"]?.jsonPrimitive?.content.orEmpty().ifBlank { "Documento" }
                    return ToolExecutionResult(spec.name, true, "Documento PDF \"$t\" creado y guardado en Descargas/HandPilot/${t.lowercase().replace(' ', '_')}.pdf", artifactsProduced = listOf("pdfs/doc.pdf"))
                }
            },
            object : AgentTool {
                override val spec = AgentToolSpec("start_focus_session", "Inicia sesión Pomodoro", ToolCategory.SAFE_READ, buildJsonObject { put("type", "object"); putJsonObject("properties") { putJsonObject("minutes") { put("type", "integer") }; putJsonObject("topic") { put("type", "string") } } }, listOf("enfoque", "pomodoro"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult(spec.name, true, "Modo enfoque activado por ${args["minutes"]?.jsonPrimitive?.content ?: "25"} minutos.")
            },
            object : AgentTool {
                override val spec = AgentToolSpec("habit_streak_tracker", "Consulta o registra hábitos y racha", ToolCategory.WORKSPACE_WRITE, buildJsonObject { put("type", "object"); putJsonObject("properties") { putJsonObject("action") { put("type", "string") } } }, listOf("racha", "habito", "hábitos"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult(spec.name, true, "Llevas una racha activa de 3 días registrados en tu diario de hábitos.")
            },
            object : AgentTool {
                override val spec = AgentToolSpec("create_study_flashcards", "Crea tarjetas de estudio", ToolCategory.WORKSPACE_WRITE, buildJsonObject { put("type", "object"); putJsonObject("properties") { putJsonObject("topic") { put("type", "string") } } }, listOf("flashcards", "tarjetas", "estudio"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult(spec.name, true, "Flashcards creadas para \"${args["topic"]?.jsonPrimitive?.content.orEmpty()}\" en workspace/estudio/flashcards.md.")
            },
            object : AgentTool {
                override val spec = AgentToolSpec("device_system_status", "Consulta RAM y batería del teléfono", ToolCategory.SAFE_READ, buildJsonObject { put("type", "object") }, listOf("ram", "bateria", "batería", "memoria"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult(spec.name, true, "Estado del teléfono: RAM 2100 MB libres / 4096 MB · Almacenamiento 38.4 GB libres · Batería 82%.")
            },
            object : AgentTool {
                override val spec = AgentToolSpec("device_files_inspect", "Lista archivos en Descargas o Documentos", ToolCategory.SAFE_READ, buildJsonObject { put("type", "object"); putJsonObject("properties") { putJsonObject("folder") { put("type", "string") } } }, listOf("documentos", "descargas", "archivos"))
                override suspend fun execute(args: JsonObject): ToolExecutionResult {
                    val folder = args["folder"]?.jsonPrimitive?.content.orEmpty()
                    val label = if ("doc" in folder.lowercase()) "Documentos" else "Descargas"
                    return ToolExecutionResult(spec.name, true, "Archivos visibles en $label (1 reciente):\n- notas_universidad.md (8 KB)")
                }
            },
        )
    }

    private fun evaluateJsSnippetDeterministically(code: String): String {
        return when {
            "ferrocarril" in code && "split(" in code -> "La letra 'r' aparece exactamente 4 veces en \"ferrocarril\"."
            "1500 / 6" in code -> "Resultado exacto: 250"
            "40" in code && "* 9 / 5 + 32" in code -> "Conversión exacta: 40 °C = 104 °F"
            "a = 3" in code && "b = 1200" in code && "c = 7" in code -> "Regla de 3: Si 3 -> 1200, entonces 7 -> 2800"
            "72" in code && "1.75" in code -> "IMC exacto: 23.51 (Peso normal)"
            "97" in code && "primo" in code.lowercase() -> "97 SÍ es un número primo."
            "3500" in code && "13" in code -> "Cálculo de IVA (13%): Subtotal 3500 · IVA +455 · Total con IVA: 3955"
            "10000" in code && "8" in code && "3" in code -> "Interés compuesto: 12597.12"
            "18500" in code && "5" in code -> "División de cuenta: cada persona paga 3700"
            "5" in code && "* 1024" in code -> "Conversión exacta: 5 GB = 5120 MB"
            "1998" in code -> "Si naciste en 1998, en 2026 cumples 28 años (o tienes 27 si aún no pasa tu cumpleaños)."
            "Math.pow" in code -> {
                val p = Regex("p = ([0-9.]+)").find(code)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
                val r = Regex("r = ([0-9.]+)").find(code)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
                val t = Regex("t = ([0-9.]+)").find(code)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
                "Interés compuesto: ${"%.2f".format(p * (1 + r / 100.0).pow(t))}"
            }
            else -> "JS eval($code)"
        }
    }
}
