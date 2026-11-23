package com.mobilebot.sandbox

import org.mozilla.javascript.ClassShutter
import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import java.io.File

/**
 * Sandboxed JavaScript ES6+ runtime backed by Mozilla Rhino with strict ClassShutter confinement,
 * execution watchdog, and workspace-scoped `fs` + `console` bindings.
 */
class SandboxedJsRunner(
    private val workspace: WorkspaceManager,
    private val timeoutMs: Long = 5_000L,
) : QuickJsRunner {

    private class BoundedContext(factory: ContextFactory, val deadlineMs: Long) : Context(factory)

    private val sandboxFactory = object : ContextFactory() {
        override fun makeContext(): Context {
            val ctx = BoundedContext(this, System.currentTimeMillis() + timeoutMs)
            ctx.languageVersion = Context.VERSION_ES6
            ctx.optimizationLevel = -1 // Interpreted mode: Android DEX-compatible without bytecode gen
            ctx.instructionObserverThreshold = 10_000
            ctx.setClassShutter(ClassShutter { fullClassName ->
                // Block arbitrary Java reflection; expose only safe runtime bridges we explicitly put into scope
                fullClassName == "java.lang.String" ||
                    fullClassName == "com.mobilebot.sandbox.JsFsBridge" ||
                    fullClassName == "com.mobilebot.sandbox.JsConsoleBridge"
            })
            return ctx
        }

        override fun observeInstructionCount(cx: Context?, instructionCount: Int) {
            val bc = cx as? BoundedContext ?: return
            if (System.currentTimeMillis() > bc.deadlineMs) {
                throw IllegalStateException("Script JS cancelado por timeout (${timeoutMs}ms)")
            }
        }
    }

    override suspend fun evalJs(script: String, workspaceDir: File): ShellResult {
        if (script.length > 32_768) {
            return ShellResult(1, "", "Script JS rechazado por seguridad (máximo 32 KB).", "quickjs-sandbox")
        }
        val output = StringBuilder()
        val cx = sandboxFactory.enterContext()
        return try {
            val scope = cx.initSafeStandardObjects()
            val consoleBridge = JsConsoleBridge(output)
            val fsBridge = JsFsBridge(workspace, cx, scope)
            ScriptableObject.putProperty(scope, "console", Context.javaToJS(consoleBridge, scope))
            ScriptableObject.putProperty(scope, "fs", Context.javaToJS(fsBridge, scope))

            val result = cx.evaluateString(scope, script, "sandbox.js", 1, null)
            val strRes = if (result != null && result !== Context.getUndefinedValue()) {
                Context.toString(result)
            } else {
                ""
            }
            val finalOut = buildString {
                if (output.isNotEmpty()) append(output.toString().trimEnd())
                if (strRes.isNotBlank() && strRes != "undefined") {
                    if (isNotEmpty()) appendLine()
                    append(strRes)
                }
            }
            ShellResult(0, finalOut, "", "quickjs-sandbox")
        } catch (t: Throwable) {
            ShellResult(1, output.toString().trimEnd(), t.message ?: "JS error", "quickjs-sandbox")
        } finally {
            Context.exit()
        }
    }

    /**
     * Pure read-only JavaScript compute sandbox (NO filesystem `fs` binding) for safe
     * automatic math, percentages, unit conversions, and data calculations without approval friction.
     */
    suspend fun evalPureComputeJs(script: String): ShellResult {
        if (script.length > 16_384) {
            return ShellResult(1, "", "Código de cálculo demasiado largo (máximo 16 KB).", "code-calc")
        }
        val output = StringBuilder()
        val cx = sandboxFactory.enterContext()
        return try {
            val scope = cx.initSafeStandardObjects()
            val consoleBridge = JsConsoleBridge(output, maxChars = 16_384)
            ScriptableObject.putProperty(scope, "console", Context.javaToJS(consoleBridge, scope))
            val result = cx.evaluateString(scope, script, "calc.js", 1, null)
            val strRes = if (result != null && result !== Context.getUndefinedValue()) {
                Context.toString(result)
            } else {
                ""
            }
            val finalOut = buildString {
                if (output.isNotEmpty()) append(output.toString().trimEnd())
                if (strRes.isNotBlank() && strRes != "undefined") {
                    if (isNotEmpty()) appendLine()
                    append(strRes)
                }
            }
            ShellResult(0, finalOut, "", "code-calc")
        } catch (t: Throwable) {
            ShellResult(1, output.toString().trimEnd(), t.message ?: "Error en cálculo JS", "code-calc")
        } finally {
            Context.exit()
        }
    }
}

class JsConsoleBridge(
    private val out: StringBuilder,
    private val maxChars: Int = 32_768,
) {
    private fun appendBounded(line: String) {
        if (out.length >= maxChars) return
        val remaining = maxChars - out.length
        if (line.length + 1 <= remaining) {
            out.appendLine(line)
        } else {
            out.append(line.take((remaining - 24).coerceAtLeast(0)))
            out.appendLine("\n...[salida truncada]")
        }
    }

    fun log(vararg args: Any?) {
        appendBounded(args.joinToString(" ") { Context.toString(it) })
    }

    fun error(vararg args: Any?) {
        appendBounded("ERR: " + args.joinToString(" ") { Context.toString(it) })
    }
}

class JsFsBridge(
    private val workspace: WorkspaceManager,
    private val cx: Context,
    private val scope: Scriptable,
) {
    fun readText(path: String): String = workspace.readText(path)
    fun writeText(path: String, content: String): String = workspace.writeText(path, content).relativePath
    fun exists(path: String): Boolean = runCatching { workspace.resolveSafe(path).exists() }.getOrDefault(false)
    fun delete(path: String): Boolean = workspace.delete(path)

    @JvmOverloads
    fun list(dir: String = ""): Scriptable {
        val items: Array<Any> = workspace.list(dir).map { it.relativePath }.toTypedArray()
        return cx.newArray(scope, items)
    }
}
