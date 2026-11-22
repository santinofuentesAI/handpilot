package com.mobilebot.sandbox

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class CoreSandboxTest {

    @Test
    fun `prevents path traversal outside workspace and creates pre-write backup snapshots`(@TempDir tempDir: File) {
        val ws = WorkspaceManager(File(tempDir, "ws"))
        ws.writeText("notes/todo.txt", "v1")
        ws.writeText("notes/todo.txt", "v2")

        assertEquals("v2", ws.readText("notes/todo.txt"))
        val snapDir = File(tempDir, ".snapshots")
        assertTrue(snapDir.listFiles().orEmpty().any { it.name.endsWith("todo.txt.bak") && it.readText() == "v1" })

        assertThrows(IllegalArgumentException::class.java) {
            ws.readText("../../etc/passwd")
        }
    }

    @Test
    fun `runs builtin shell commands safely without root`(@TempDir tempDir: File) = runTest {
        val ws = WorkspaceManager(File(tempDir, "ws"))
        ws.writeText("data.txt", "linea uno\nerror critico\nlinea tres")
        val shell = EmbeddedShellEngine(ws)

        val lsRes = shell.execute("ls")
        assertEquals(0, lsRes.exitCode)
        assertTrue(lsRes.stdout.contains("data.txt"))

        val grepRes = shell.execute("grep error data.txt")
        assertEquals(0, grepRes.exitCode)
        assertTrue(grepRes.stdout.contains("2:error critico"))
    }

    @Test
    fun `executes sandboxed ES6 JS with Rhino fs confinement, blocks Java reflection, runs POSIX pipes, diffs and rolls back snapshots, and connects Companion PC`(@TempDir tempDir: File) = runTest {
        val ws = WorkspaceManager(File(tempDir, "ws"))
        ws.writeText("notes.txt", "beta\nalpha\ngamma")
        val shell = EmbeddedShellEngine(ws)

        // 1. POSIX pipes + sort + redirect >
        val pipeRes = shell.execute("cat notes.txt | sort | head -n 2 > top2.txt")
        assertEquals(0, pipeRes.exitCode)
        assertEquals("alpha\nbeta", ws.readText("top2.txt"))

        // 2. sed & awk
        val sedRes = shell.execute("sed s/alpha/ALPHA/g top2.txt")
        assertEquals("ALPHA\nbeta", sedRes.stdout)
        ws.writeText("csv.txt", "id;total\nu1;45\nu2;90")
        val awkRes = shell.execute("awk -F ; '{print $2}' csv.txt")
        assertTrue(awkRes.stdout.contains("total\n45\n90"))

        // 3. Sandboxed Rhino JS with workspace fs bridge & blocked java.lang.Runtime reflection
        val jsOk = shell.execute("js: fs.writeText('js_out.txt', 'hola ' + fs.list().length); console.log('done'); fs.readText('js_out.txt');")
        assertEquals(0, jsOk.exitCode)
        assertTrue(jsOk.stdout.contains("hola"))

        val jsBlocked = shell.execute("js: java.lang.Runtime.getRuntime()")
        assertEquals(1, jsBlocked.exitCode)

        // 4. Snapshot diff + 1-tap rollback
        ws.writeText("notes.txt", "modificado\nalpha\ngamma")
        val diff = ws.diffAgainstLatestSnapshot("notes.txt")
        assertTrue(diff.contains("-L1: beta"))
        assertTrue(diff.contains("+L1: modificado"))
        ws.rollbackToSnapshot("notes.txt")
        assertEquals("beta\nalpha\ngamma", ws.readText("notes.txt"))

        // 5. Remote Companion client over HTTP + TakeoverDiffTracker
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"exitCode":0,"stdout":"docker ok","stderr":""}"""))
        server.start()
        try {
            val client = RemoteCompanionClient(server.url("/").toString(), "token-123")
            val remoteShell = EmbeddedShellEngine(ws, companionProvider = { client })
            val remRes = remoteShell.execute("uname -a", tier = ShellTier.COMPANION)
            assertEquals(0, remRes.exitCode)
            assertEquals("docker ok", remRes.stdout)
        } finally {
            server.shutdown()
        }

        val tracker = TakeoverSessionTracker()
        tracker.beginTakeover(BrowserViewSnapshot("https://bank.example/login", "Login", "", emptyList()))
        val report = tracker.completeTakeover(BrowserViewSnapshot("https://bank.example/home", "Home", "", listOf(DomInteractiveElement(1, "a", "", "Perfil"))))
        assertTrue(report!!.summary.contains("https://bank.example/login -> https://bank.example/home"))
        assertFalse(report.summary.isBlank())
    }
}
