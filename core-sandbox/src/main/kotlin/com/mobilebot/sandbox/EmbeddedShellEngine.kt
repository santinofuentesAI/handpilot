package com.mobilebot.sandbox

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

@Serializable
enum class ShellTier {
    AUTO,
    BUILTIN,
    TERMUX,
    COMPANION,
}

@Serializable
data class ShellResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val backendUsed: String,
)

fun interface QuickJsRunner {
    suspend fun evalJs(script: String, workspaceDir: File): ShellResult
}

interface TermuxBridge {
    fun isTermuxAvailable(): Boolean
    suspend fun runCommand(command: String, workingDir: String): ShellResult
}

/**
 * Three-tier mobile execution sandbox:
 * 1) Built-in POSIX utilities (with pipes & redirection) + sandboxed JS engine (no root).
 * 2) Optional Termux / `proot-distro` bridge for power users.
 * 3) Optional Remote Companion Daemon (PC/Docker over Tailscale/LAN).
 */
class EmbeddedShellEngine(
    private val workspace: WorkspaceManager,
    private val quickJsRunner: QuickJsRunner? = SandboxedJsRunner(workspace),
    private val termuxBridge: TermuxBridge? = null,
    private val companionProvider: (() -> RemoteCompanionClient?)? = null,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build(),
) {
    suspend fun execute(
        command: String,
        useTermuxIfAvailable: Boolean = false,
        tier: ShellTier = if (useTermuxIfAvailable) ShellTier.TERMUX else ShellTier.AUTO,
    ): ShellResult {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return ShellResult(0, "", "", "builtin")

        if (trimmed.startsWith("js:")) {
            val code = trimmed.removePrefix("js:").trim()
            return quickJsRunner?.evalJs(code, workspace.workspaceRoot)
                ?: ShellResult(127, "", "Motor JS no inicializado en este entorno.", "builtin")
        }

        if (tier == ShellTier.COMPANION) {
            val companion = companionProvider?.invoke()
                ?: return ShellResult(1, "", "Remote Companion no configurado.", "remote_companion")
            return companion.executeRemote(trimmed)
        }

        if (tier == ShellTier.TERMUX) {
            return if (termuxBridge?.isTermuxAvailable() == true) {
                termuxBridge.runCommand(trimmed, workspace.workspaceRoot.absolutePath)
            } else {
                ShellResult(127, "", "Termux no detectado en el dispositivo; usa Builtin o configura Companion PC.", "termux")
            }
        }

        val res = runPipeline(trimmed)
        if (tier == ShellTier.AUTO && res.exitCode == 127) {
            if (termuxBridge?.isTermuxAvailable() == true) {
                return termuxBridge.runCommand(trimmed, workspace.workspaceRoot.absolutePath)
            }
            companionProvider?.invoke()?.let { companion ->
                return companion.executeRemote(trimmed)
            }
        }
        return res
    }

    private fun runPipeline(rawCmd: String): ShellResult {
        var commandPart = rawCmd
        var redirectFile: String? = null
        var appendMode = false

        val appendIdx = rawCmd.lastIndexOf(">>")
        val overIdx = rawCmd.lastIndexOf('>')
        if (appendIdx > 0 && !isInsideQuotes(rawCmd, appendIdx)) {
            commandPart = rawCmd.substring(0, appendIdx).trim()
            redirectFile = rawCmd.substring(appendIdx + 2).trim().trim('"', '\'')
            appendMode = true
        } else if (overIdx > 0 && !isInsideQuotes(rawCmd, overIdx)) {
            commandPart = rawCmd.substring(0, overIdx).trim()
            redirectFile = rawCmd.substring(overIdx + 1).trim().trim('"', '\'')
        }

        val segments = splitUnquotedPipes(commandPart)
        var pipeInput: String? = null
        var lastResult = ShellResult(0, "", "", "builtin")

        for (seg in segments) {
            lastResult = runSingleCommand(seg.trim(), pipeInput)
            if (lastResult.exitCode != 0) return lastResult
            pipeInput = lastResult.stdout
        }

        if (!redirectFile.isNullOrBlank()) {
            val prev = if (appendMode && runCatching { workspace.resolveSafe(redirectFile).isFile }.getOrDefault(false)) {
                workspace.readText(redirectFile) + "\n"
            } else {
                ""
            }
            workspace.writeText(redirectFile, prev + lastResult.stdout)
            return lastResult.copy(stdout = "escrito -> $redirectFile")
        }
        return lastResult
    }

    private fun runSingleCommand(cmd: String, stdin: String?): ShellResult {
        val parts = tokenizeArgs(cmd)
        if (parts.isEmpty()) return ShellResult(0, "", "", "builtin")
        val op = parts[0]
        val args = parts.drop(1)

        return runCatching {
            when (op) {
                "pwd" -> ShellResult(0, "/", "", "builtin")
                "echo" -> ShellResult(0, args.joinToString(" "), "", "builtin")
                "ls" -> {
                    val recursive = "-R" in args
                    val target = args.firstOrNull { !it.startsWith("-") }.orEmpty()
                    val listing = workspace.list(target, recursive = recursive).joinToString("\n") {
                        val kind = if (it.isDirectory) "dir " else "file"
                        "$kind\t${it.sizeBytes}\t${it.relativePath}"
                    }
                    ShellResult(0, listing, "", "builtin")
                }
                "find" -> {
                    val target = args.firstOrNull { !it.startsWith("-") }?.takeIf { it != "." }.orEmpty()
                    val nameIdx = args.indexOf("-name")
                    val glob = if (nameIdx >= 0) args.getOrNull(nameIdx + 1) else null
                    val rx = glob?.let { Regex("^" + Regex.escape(it).replace("\\*", ".*").replace("\\?", ".") + "$") }
                    val out = workspace.list(target, recursive = true)
                        .filter { rx == null || rx.containsMatchIn(it.relativePath.substringAfterLast('/')) }
                        .joinToString("\n") { it.relativePath }
                    ShellResult(0, out, "", "builtin")
                }
                "cat" -> {
                    val content = if (args.isEmpty() && stdin != null) stdin
                    else {
                        val path = args.firstOrNull() ?: return ShellResult(1, "", "Uso: cat <archivo>", "builtin")
                        workspace.readText(path)
                    }
                    ShellResult(0, content, "", "builtin")
                }
                "touch" -> {
                    val path = args.lastOrNull() ?: return ShellResult(1, "", "Uso: touch <archivo>", "builtin")
                    val f = workspace.resolveSafe(path)
                    if (!f.exists()) workspace.writeText(path, "")
                    ShellResult(0, "ok: $path", "", "builtin")
                }
                "mkdir" -> {
                    val path = args.lastOrNull { !it.startsWith("-") } ?: return ShellResult(1, "", "Uso: mkdir <ruta>", "builtin")
                    workspace.resolveSafe(path).mkdirs()
                    ShellResult(0, "ok: $path", "", "builtin")
                }
                "cp" -> {
                    if (args.size < 2) return ShellResult(1, "", "Uso: cp <origen> <destino>", "builtin")
                    val content = workspace.readText(args[0])
                    workspace.writeText(args[1], content)
                    ShellResult(0, "copiado -> ${args[1]}", "", "builtin")
                }
                "mv" -> {
                    if (args.size < 2) return ShellResult(1, "", "Uso: mv <origen> <destino>", "builtin")
                    val content = workspace.readText(args[0])
                    workspace.writeText(args[1], content)
                    workspace.delete(args[0])
                    ShellResult(0, "movido -> ${args[1]}", "", "builtin")
                }
                "head", "tail" -> {
                    val nIdx = args.indexOf("-n")
                    val count = if (nIdx >= 0) args.getOrNull(nIdx + 1)?.toIntOrNull() ?: 10 else 10
                    val fileArg = args.lastOrNull { !it.startsWith("-") && it != args.getOrNull(nIdx + 1) }
                    val lines = (fileArg?.let { workspace.readText(it) } ?: stdin ?: "").lines()
                    val sliced = if (op == "head") lines.take(count) else lines.takeLast(count)
                    ShellResult(0, sliced.joinToString("\n"), "", "builtin")
                }
                "sort" -> {
                    val desc = "-r" in args
                    val fileArg = args.lastOrNull { !it.startsWith("-") }
                    val lines = (fileArg?.let { workspace.readText(it) } ?: stdin ?: "").lines()
                    val sorted = if (desc) lines.sortedDescending() else lines.sorted()
                    ShellResult(0, sorted.joinToString("\n"), "", "builtin")
                }
                "uniq" -> {
                    val fileArg = args.lastOrNull { !it.startsWith("-") }
                    val lines = (fileArg?.let { workspace.readText(it) } ?: stdin ?: "").lines()
                    val out = buildList {
                        for (line in lines) {
                            if (lastOrNull() != line) add(line)
                        }
                    }
                    ShellResult(0, out.joinToString("\n"), "", "builtin")
                }
                "grep" -> {
                    val ignoreCase = "-i" in args
                    val posArgs = args.filter { !it.startsWith("-") }
                    if (posArgs.isEmpty()) return ShellResult(1, "", "Uso: grep <patron> [archivo]", "builtin")
                    val regex = if (ignoreCase) Regex(posArgs[0], RegexOption.IGNORE_CASE) else Regex(posArgs[0])
                    val text = posArgs.getOrNull(1)?.let { workspace.readText(it) } ?: stdin
                        ?: return ShellResult(1, "", "Uso: grep <patron> <archivo>", "builtin")
                    val out = text.lineSequence()
                        .mapIndexedNotNull { idx, line ->
                            if (regex.containsMatchIn(line)) if (posArgs.size > 1) "${idx + 1}:$line" else line else null
                        }
                        .take(120)
                        .joinToString("\n")
                    ShellResult(0, out, "", "builtin")
                }
                "sed" -> runSed(args, stdin)
                "awk" -> runAwk(args, stdin)
                "wc" -> {
                    val targetArg = args.lastOrNull { !it.startsWith("-") }
                    val text = targetArg?.let { workspace.readText(it) } ?: stdin.orEmpty()
                    val lines = if (text.isEmpty()) 0 else text.lines().size
                    val words = text.trim().split(Regex("\\s+")).count { it.isNotEmpty() }
                    val label = targetArg ?: "<stdin>"
                    ShellResult(0, "$lines $words ${text.toByteArray().size} $label", "", "builtin")
                }
                "diff" -> {
                    if (args.size < 2) return ShellResult(1, "", "Uso: diff <a_file> <b_file>", "builtin")
                    val diffOut = WorkspaceManager.computeLineDiff(
                        workspace.readText(args[0]).lines(),
                        workspace.readText(args[1]).lines(),
                        "--- ${args[0]}",
                        "+++ ${args[1]}",
                    )
                    ShellResult(0, diffOut, "", "builtin")
                }
                "curl" -> runCurl(args)
                "rm" -> {
                    val path = args.lastOrNull() ?: return ShellResult(1, "", "Uso: rm <archivo>", "builtin")
                    val ok = workspace.delete(path)
                    if (ok) ShellResult(0, "eliminado: $path", "", "builtin")
                    else ShellResult(1, "", "No se pudo eliminar: $path", "builtin")
                }
                else -> ShellResult(
                    127,
                    "",
                    "Comando '$op' no disponible en sandbox (soportados: ls, find, cat, touch, mkdir, cp, mv, head, tail, sort, uniq, grep, sed, awk, wc, diff, curl, rm, pwd, echo, js:<codigo>).",
                    "builtin",
                )
            }
        }.getOrElse { err ->
            ShellResult(1, "", err.message ?: "Error en sandbox", "builtin")
        }
    }

    private fun runSed(args: List<String>, stdin: String?): ShellResult {
        val expr = args.firstOrNull { !it.startsWith("-") } ?: return ShellResult(1, "", "Uso: sed 's/a/b/g' [archivo]", "builtin")
        val file = args.getOrNull(1)
        val input = file?.let { workspace.readText(it) } ?: stdin ?: return ShellResult(1, "", "Falta archivo o stdin", "builtin")
        if (!expr.startsWith("s") || expr.length < 4) return ShellResult(1, "", "Expresión sed inválida: $expr", "builtin")
        val delim = expr[1]
        val chunks = expr.substring(2).split(delim)
        if (chunks.size < 2) return ShellResult(1, "", "Formato esperado: s/pat/rep/", "builtin")
        val rx = Regex(chunks[0])
        val rep = chunks[1]
        val global = chunks.getOrNull(2)?.contains('g') == true
        val transformed = input.lines().joinToString("\n") { line ->
            if (global) rx.replace(line, rep) else rx.replaceFirst(line, rep)
        }
        return ShellResult(0, transformed, "", "builtin")
    }

    private fun runAwk(args: List<String>, stdin: String?): ShellResult {
        var sep: Regex? = null
        val positional = mutableListOf<String>()
        var i = 0
        while (i < args.size) {
            when (args[i]) {
                "-F" -> { sep = args.getOrNull(i + 1)?.let { Regex(Regex.escape(it)) }; i += 2 }
                else -> { positional += args[i]; i++ }
            }
        }
        val prog = positional.firstOrNull() ?: return ShellResult(1, "", "Uso: awk '{print $1}' [archivo]", "builtin")
        val input = positional.getOrNull(1)?.let { workspace.readText(it) } ?: stdin ?: return ShellResult(1, "", "Falta archivo o stdin", "builtin")
        val colMatch = Regex("\\$(\\d+)").findAll(prog).mapNotNull { it.groupValues[1].toIntOrNull() }.toList()
        if (colMatch.isEmpty()) return ShellResult(1, "", "Programa awk no soportado: $prog", "builtin")
        val out = input.lines().filter { it.isNotEmpty() }.joinToString("\n") { line ->
            val cols = if (sep != null) line.split(sep!!) else line.trim().split(Regex("\\s+"))
            colMatch.joinToString(" ") { idx ->
                if (idx == 0) line else cols.getOrElse(idx - 1) { "" }
            }
        }
        return ShellResult(0, out, "", "builtin")
    }

    private fun runCurl(args: List<String>): ShellResult {
        val url = args.firstOrNull { it.startsWith("http://") || it.startsWith("https://") }
            ?: return ShellResult(1, "", "Uso: curl https://...", "builtin")
        val req = Request.Builder().url(url).header("User-Agent", "MobileBotSandbox/1.0").build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty().take(32_000)
            return if (resp.isSuccessful) ShellResult(0, body, "", "builtin-curl")
            else ShellResult(1, body, "HTTP ${resp.code}", "builtin-curl")
        }
    }

    private fun splitUnquotedPipes(cmd: String): List<String> {
        val out = mutableListOf<String>()
        var start = 0
        for (i in cmd.indices) {
            if (cmd[i] == '|' && !isInsideQuotes(cmd, i)) {
                out += cmd.substring(start, i)
                start = i + 1
            }
        }
        out += cmd.substring(start)
        return out
    }

    private fun isInsideQuotes(text: String, pos: Int): Boolean {
        var q: Char? = null
        for (i in 0 until pos) {
            val ch = text[i]
            if (q == null && (ch == '"' || ch == '\'')) q = ch
            else if (q == ch) q = null
        }
        return q != null
    }

    private fun tokenizeArgs(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var quote: Char? = null
        for (ch in line) {
            when {
                quote != null -> if (ch == quote) quote = null else cur.append(ch)
                ch == '"' || ch == '\'' -> quote = ch
                ch.isWhitespace() -> if (cur.isNotEmpty()) {
                    out += cur.toString()
                    cur.clear()
                }
                else -> cur.append(ch)
            }
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out
    }
}

/**
 * Client for an optional encrypted LAN/Tailscale Remote Companion Daemon
 * (mirroring desktop `local-exec-daemon` for offloading heavy Linux/Docker/Playwright tasks).
 */
class RemoteCompanionClient(
    private val endpointUrl: String,
    private val authToken: String,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build(),
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    fun pingHealth(): Boolean = runCatching {
        val req = Request.Builder()
            .url("${endpointUrl.trimEnd('/')}/health")
            .apply { if (authToken.isNotBlank()) header("Authorization", "Bearer $authToken") }
            .get()
            .build()
        http.newCall(req).execute().use { it.isSuccessful }
    }.getOrDefault(false)

    fun executeRemote(command: String, cwd: String? = null): ShellResult {
        val payload = buildJsonObject {
            put("command", command)
            if (cwd != null) put("cwd", cwd)
        }.toString()

        val req = Request.Builder()
            .url("${endpointUrl.trimEnd('/')}/exec")
            .header("Authorization", "Bearer $authToken")
            .post(payload.toRequestBody(jsonMedia))
            .build()

        return runCatching {
            http.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                check(resp.isSuccessful) { "Companion HTTP ${resp.code}: $raw" }
                val obj = json.parseToJsonElement(raw).jsonObject
                ShellResult(
                    exitCode = obj["exitCode"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
                    stdout = obj["stdout"]?.jsonPrimitive?.content.orEmpty(),
                    stderr = obj["stderr"]?.jsonPrimitive?.content.orEmpty(),
                    backendUsed = "remote_companion",
                )
            }
        }.getOrElse { err ->
            ShellResult(1, "", "Companion error: ${err.message}", "remote_companion")
        }
    }
}
