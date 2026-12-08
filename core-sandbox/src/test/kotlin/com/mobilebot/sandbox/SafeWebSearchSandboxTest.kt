package com.mobilebot.sandbox

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SafeWebSearchSandboxTest {

    @Test
    fun `search strips scripts, blocks malicious SSRF targets, and returns clickable safe sources`() = runTest {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/html/") -> {
                        val safePageUrl = server.url("/article/costa-rica").toString()
                        val ssrfTarget = "http://169.254.169.254/latest/meta-data/"
                        val html = """
                            <html><body>
                              <a class="result__a" href="$ssrfTarget">Metadata Maliciosa</a>
                              <div class="result__snippet">Secretos</div>
                              <a class="result__a" href="$safePageUrl">Costa Rica Info</a>
                              <div class="result__snippet">País de Centroamérica</div>
                            </body></html>
                        """.trimIndent()
                        MockResponse()
                            .addHeader("Content-Type", "text/html; charset=utf-8")
                            .setBody(html)
                    }
                    path == "/article/costa-rica" -> {
                        MockResponse()
                            .addHeader("Content-Type", "text/html; charset=utf-8")
                            .setBody(
                                """
                                <html>
                                  <head><title>Costa Rica - Guía</title><script>alert('xss')</script></head>
                                  <body><p>Costa Rica es un país democrático de Centroamérica.</p></body>
                                </html>
                                """.trimIndent()
                            )
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val baseUrl = server.url("/").toString().trimEnd('/')
            val sandbox = SafeWebSearchSandbox(
                searchEndpointBase = baseUrl,
                wikipediaEndpointBase = baseUrl,
                allowLoopbackForTest = true,
            )
            val result = sandbox.search("Costa Rica", maxResults = 4)
            assertEquals(1, result.blockedCount)
            assertEquals(1, result.sources.size)
            assertEquals("Costa Rica - Guía", result.sources.first().title)
            assertTrue(result.sources.first().snippet.contains("Centroamérica"))
            assertFalse("alert(" in result.summaryForModel)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `fetchPage blocks cleartext HTTP and SSRF metadata in production mode`() = runTest {
        val sandbox = SafeWebSearchSandbox()
        val blockedHttp = sandbox.fetchPage("http://example.com/test")
        assertFalse(blockedHttp.success)
        assertTrue(!blockedHttp.blockedReason.isNullOrBlank())

        val blockedMetadata = sandbox.fetchPage("https://169.254.169.254/latest/meta-data/")
        assertFalse(blockedMetadata.success)

        val blockedHomograph = sandbox.fetchPage("https://xn--pple-43d.com/login")
        assertFalse(blockedHomograph.success)
    }

    @Test
    fun `cleanKeywordsForEncyclopedia strips Spanish question filler words cleanly`() {
        val sandbox = SafeWebSearchSandbox()
        val cleaned = sandbox.cleanKeywordsForEncyclopedia("¿Cuál es la capital oficial de Australia hoy?")
        assertEquals("capital Australia", cleaned)
    }
}
