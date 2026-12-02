package com.mobilebot.sandbox

import com.mobilebot.agent.AgentTool
import com.mobilebot.agent.AgentToolSpec
import com.mobilebot.agent.ToolExecutionResult
import com.mobilebot.agent.WebSourceLink
import com.mobilebot.security.TaintOrigin
import com.mobilebot.security.ToolCategory
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Factory producing built-in MobileBot sandbox tools (`workspace_*`, `shell_exec`, `browser_*`).
 */
object SandboxToolRegistry {

    fun buildTools(
        workspace: WorkspaceManager,
        shell: EmbeddedShellEngine,
        browser: MobileBrowserController? = null,
        webSandbox: SafeWebSearchSandbox = SafeWebSearchSandbox(),
    ): List<AgentTool> {
        val list = mutableListOf<AgentTool>(
            object : AgentTool {
                override val spec = AgentToolSpec(
                    name = "workspace_list",
                    description = "Lista archivos y carpetas en el workspace compartido",
                    category = ToolCategory.SAFE_READ,
                    parametersSchema = objSchema("path" to "string"),
                    keywords = listOf("archivos", "listar", "carpeta", "ls", "files"),
                )

                override suspend fun execute(args: JsonObject): ToolExecutionResult {
                    val path = args["path"]?.jsonPrimitive?.content.orEmpty()
                    val entries = workspace.list(path).joinToString("\n") { "${if (it.isDirectory) "DIR" else "FILE"} ${it.relativePath} (${it.sizeBytes}B)" }
                    return ToolExecutionResult(spec.name, true, entries.ifEmpty { "(vacío)" })
                }
            },
            object : AgentTool {
                override val spec = AgentToolSpec(
                    name = "workspace_read",
                    description = "Lee el contenido de un archivo del workspace",
                    category = ToolCategory.SAFE_READ,
                    parametersSchema = objSchema("path" to "string", required = listOf("path")),
                    keywords = listOf("leer", "archivo", "read", "cat"),
                )

                override suspend fun execute(args: JsonObject): ToolExecutionResult {
                    val path = args["path"]?.jsonPrimitive?.content.orEmpty()
                    return runCatching {
                        ToolExecutionResult(spec.name, true, workspace.readText(path))
                    }.getOrElse {
                        ToolExecutionResult(spec.name, false, it.message ?: "Error leyendo $path")
                    }
                }
            },
            object : AgentTool {
                override val spec = AgentToolSpec(
                    name = "workspace_write",
                    description = "Crea o actualiza un archivo de texto en el workspace",
                    category = ToolCategory.WORKSPACE_WRITE,
                    parametersSchema = objSchema("path" to "string", "content" to "string", required = listOf("path", "content")),
                    keywords = listOf("escribir", "guardar", "crear", "archivo", "write"),
                )

                override suspend fun execute(args: JsonObject): ToolExecutionResult {
                    val path = args["path"]?.jsonPrimitive?.content.orEmpty()
                    val content = args["content"]?.jsonPrimitive?.content.orEmpty()
                    return runCatching {
                        val info = workspace.writeText(path, content)
                        ToolExecutionResult(spec.name, true, "Guardado ${info.relativePath} (${info.sizeBytes}B)", artifactsProduced = listOf(info.relativePath))
                    }.getOrElse {
                        ToolExecutionResult(spec.name, false, it.message ?: "Error escribiendo $path")
                    }
                }
            },
            object : AgentTool {
                override val spec = AgentToolSpec(
                    name = "code_calc",
                    description = "Ejecuta código JavaScript puro en sandbox sin acceso a archivos para cálculos exactos, porcentajes, conversiones y estadísticas",
                    category = ToolCategory.SAFE_READ,
                    parametersSchema = objSchema("code" to "string", required = listOf("code")),
                    keywords = listOf(
                        "calcula", "cuanto", "cuánto", "porcentaje", "descuento", "propina", "convierte",
                        "km", "millas", "kg", "libras", "celsius", "fahrenheit", "raiz", "raíz",
                        "promedio", "suma", "codigo", "código", "js", "math", "resuelve",
                    ),
                )

                private val pureJs = SandboxedJsRunner(workspace, timeoutMs = 3_000L)

                override suspend fun execute(args: JsonObject): ToolExecutionResult {
                    val code = args["code"]?.jsonPrimitive?.content.orEmpty().trim()
                    if (code.isBlank()) {
                        return ToolExecutionResult(spec.name, false, "No se recibió código para calcular.")
                    }
                    val res = pureJs.evalPureComputeJs(code)
                    val out = listOf(res.stdout, res.stderr).filter { it.isNotBlank() }.joinToString("\n")
                    return ToolExecutionResult(spec.name, res.exitCode == 0, out.ifBlank { "(sin resultado)" })
                }
            },
            object : AgentTool {
                override val spec = AgentToolSpec(
                    name = "shell_exec",
                    description = "Ejecuta un comando en el sandbox terminal o QuickJS (js:...)",
                    category = ToolCategory.SHELL_EXEC,
                    parametersSchema = objSchema("command" to "string", required = listOf("command")),
                    keywords = listOf("terminal", "comando", "shell", "script", "bash", "js"),
                )

                override suspend fun execute(args: JsonObject): ToolExecutionResult {
                    val cmd = args["command"]?.jsonPrimitive?.content.orEmpty()
                    val res = shell.execute(cmd)
                    val text = buildString {
                        if (res.stdout.isNotBlank()) appendLine(res.stdout)
                        if (res.stderr.isNotBlank()) appendLine("ERR: ${res.stderr}")
                    }.ifBlank { "exit=${res.exitCode}" }
                    return ToolExecutionResult(spec.name, res.exitCode == 0, text)
                }
            },
            object : AgentTool {
                override val spec = AgentToolSpec(
                    name = "workspace_diff",
                    description = "Muestra las diferencias entre un archivo y su último snapshot de respaldo",
                    category = ToolCategory.SAFE_READ,
                    parametersSchema = objSchema("path" to "string", required = listOf("path")),
                    keywords = listOf("diff", "cambios", "snapshot", "historial"),
                )

                override suspend fun execute(args: JsonObject): ToolExecutionResult {
                    val path = args["path"]?.jsonPrimitive?.content.orEmpty()
                    return ToolExecutionResult(spec.name, true, workspace.diffAgainstLatestSnapshot(path))
                }
            },
            object : AgentTool {
                override val spec = AgentToolSpec(
                    name = "workspace_rollback",
                    description = "Restaura un archivo del workspace a su snapshot anterior",
                    category = ToolCategory.WORKSPACE_WRITE,
                    parametersSchema = objSchema("path" to "string", required = listOf("path")),
                    keywords = listOf("revertir", "rollback", "restaurar", "deshacer"),
                )

                override suspend fun execute(args: JsonObject): ToolExecutionResult {
                    val path = args["path"]?.jsonPrimitive?.content.orEmpty()
                    return runCatching {
                        val info = workspace.rollbackToSnapshot(path)
                        ToolExecutionResult(spec.name, true, "Revertido ${info.relativePath} (${info.sizeBytes}B)")
                    }.getOrElse { err ->
                        ToolExecutionResult(spec.name, false, err.message ?: "No se pudo revertir $path")
                    }
                }
            },
            object : AgentTool {
                override val spec = AgentToolSpec(
                    name = "web_search",
                    description = "Busca información actual en internet dentro de un sandbox seguro anti-SSRF/anti-phishing y devuelve fuentes verificadas",
                    category = ToolCategory.WEB_NAVIGATE,
                    parametersSchema = objSchema("query" to "string", required = listOf("query")),
                    keywords = listOf(
                        "busca", "buscar", "internet", "web", "noticias", "actualidad", "precio",
                        "clima", "reciente", "investiga", "wikipedia", "google", "fuentes",
                    ),
                    taintOutput = TaintOrigin.UNTRUSTED_WEB,
                )

                override suspend fun execute(args: JsonObject): ToolExecutionResult {
                    val query = args["query"]?.jsonPrimitive?.content.orEmpty().trim()
                    if (query.isBlank()) {
                        return ToolExecutionResult(spec.name, false, "Indica qué deseas buscar en internet.", TaintOrigin.UNTRUSTED_WEB)
                    }
                    val resp = webSandbox.search(query, maxResults = 4)
                    return ToolExecutionResult(
                        toolName = spec.name,
                        success = resp.sources.isNotEmpty(),
                        output = resp.summaryForModel,
                        taint = TaintOrigin.UNTRUSTED_WEB,
                        webSources = resp.sources,
                    )
                }
            },
            object : AgentTool {
                override val spec = AgentToolSpec(
                    name = "web_fetch",
                    description = "Lee el texto seguro de una página web HTTPS concreta en sandbox (sin scripts ni acceso local)",
                    category = ToolCategory.WEB_NAVIGATE,
                    parametersSchema = objSchema("url" to "string", required = listOf("url")),
                    keywords = listOf("lee", "abre", "url", "enlace", "pagina", "página", "sitio", "https"),
                    taintOutput = TaintOrigin.UNTRUSTED_WEB,
                )

                override suspend fun execute(args: JsonObject): ToolExecutionResult {
                    val url = args["url"]?.jsonPrimitive?.content.orEmpty().trim()
                    if (url.isBlank()) {
                        return ToolExecutionResult(spec.name, false, "Falta la URL HTTPS a consultar.", TaintOrigin.UNTRUSTED_WEB)
                    }
                    val page = webSandbox.fetchPage(url, maxChars = 2500)
                    return if (page.success) {
                        ToolExecutionResult(
                            toolName = spec.name,
                            success = true,
                            output = "Título: ${page.title}\nURL: ${page.url}\n\n${page.cleanText}",
                            taint = TaintOrigin.UNTRUSTED_WEB,
                            webSources = listOf(
                                WebSourceLink(
                                    title = page.title,
                                    url = page.url,
                                    domain = page.domain,
                                    snippet = page.cleanText.take(260),
                                )
                            ),
                        )
                    } else {
                        ToolExecutionResult(
                            toolName = spec.name,
                            success = false,
                            output = "Página bloqueada o inaccesible: ${page.blockedReason ?: "error"}",
                            taint = TaintOrigin.UNTRUSTED_WEB,
                        )
                    }
                }
            },
        )

        if (browser != null) {
            list += object : AgentTool {
                override val spec = AgentToolSpec(
                    name = "browser_open",
                    description = "Abre una URL en el navegador del bot y devuelve elementos interactivos",
                    category = ToolCategory.WEB_NAVIGATE,
                    parametersSchema = objSchema("url" to "string", required = listOf("url")),
                    keywords = listOf("navegar", "web", "abrir", "url", "pagina", "browser"),
                    taintOutput = TaintOrigin.UNTRUSTED_WEB,
                )

                override suspend fun execute(args: JsonObject): ToolExecutionResult {
                    val url = args["url"]?.jsonPrimitive?.content.orEmpty()
                    val snap = browser.navigate(url)
                    return ToolExecutionResult(spec.name, true, formatBrowserSnap(snap), taint = TaintOrigin.UNTRUSTED_WEB)
                }
            }
            list += object : AgentTool {
                override val spec = AgentToolSpec(
                    name = "browser_click",
                    description = "Hace clic en un elemento interactivo del navegador por refId",
                    category = ToolCategory.WEB_NAVIGATE,
                    parametersSchema = objSchema("refId" to "integer", required = listOf("refId")),
                    keywords = listOf("clic", "click", "boton", "link", "navegador"),
                    taintOutput = TaintOrigin.UNTRUSTED_WEB,
                )

                override suspend fun execute(args: JsonObject): ToolExecutionResult {
                    val ref = args["refId"]?.jsonPrimitive?.intOrNull
                        ?: return ToolExecutionResult(spec.name, false, "Falta refId entero")
                    val snap = browser.clickRef(ref)
                    return ToolExecutionResult(spec.name, true, formatBrowserSnap(snap), taint = TaintOrigin.UNTRUSTED_WEB)
                }
            }
            list += object : AgentTool {
                override val spec = AgentToolSpec(
                    name = "browser_type",
                    description = "Escribe texto en un campo del navegador identificado por refId",
                    category = ToolCategory.WEB_NAVIGATE,
                    parametersSchema = objSchema("refId" to "integer", "text" to "string", required = listOf("refId", "text")),
                    keywords = listOf("escribir", "campo", "input", "type", "navegador"),
                    taintOutput = TaintOrigin.UNTRUSTED_WEB,
                )

                override suspend fun execute(args: JsonObject): ToolExecutionResult {
                    val ref = args["refId"]?.jsonPrimitive?.intOrNull
                        ?: return ToolExecutionResult(spec.name, false, "Falta refId entero")
                    val text = args["text"]?.jsonPrimitive?.content.orEmpty()
                    val snap = browser.typeRef(ref, text)
                    return ToolExecutionResult(spec.name, true, formatBrowserSnap(snap), taint = TaintOrigin.UNTRUSTED_WEB)
                }
            }
            list += object : AgentTool {
                override val spec = AgentToolSpec(
                    name = "browser_extract",
                    description = "Extrae el texto legible de la página abierta actualmente",
                    category = ToolCategory.WEB_NAVIGATE,
                    parametersSchema = objSchema(),
                    keywords = listOf("extraer", "leer", "texto", "pagina", "web"),
                    taintOutput = TaintOrigin.UNTRUSTED_WEB,
                )

                override suspend fun execute(args: JsonObject): ToolExecutionResult {
                    val text = browser.extractReadableText()
                    return ToolExecutionResult(spec.name, true, text, taint = TaintOrigin.UNTRUSTED_WEB)
                }
            }
        }
        return list
    }

    private fun formatBrowserSnap(snap: BrowserViewSnapshot): String = buildString {
        appendLine("URL: ${snap.url}")
        appendLine("Título: ${snap.title}")
        appendLine("Elementos:")
        snap.elements.take(25).forEach { el ->
            appendLine("  [${el.refId}] <${el.tag}> ${el.label}")
        }
        appendLine("Texto: ${snap.visibleTextSnippet.take(900)}")
    }

    private fun objSchema(vararg props: Pair<String, String>, required: List<String> = emptyList()): JsonObject =
        buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                for ((k, t) in props) {
                    putJsonObject(k) { put("type", t) }
                }
            }
            if (required.isNotEmpty()) {
                putJsonArray("required") { required.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
            }
        }
}
