package org.example.app

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Tests the daemon lifecycle management in [QwenDaemon].
 *
 * A fake healthy server verifies the reuse path; the missing-binary path is
 * tested by pointing `user.home` at a temp directory (skipped if `qwen` is
 * on PATH, since the real binary would be spawned).
 */
class QwenDaemonTest {

    private lateinit var server: HttpServer
    private var healthBody: String = """{"status":"ok"}"""
    private var healthStatus: Int = 200

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/health") { exchange ->
            val bytes = healthBody.toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(healthStatus, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    private fun freePort(): Int = server.address.port

    @Test
    fun `baseUrl points to loopback on the configured port`() {
        val daemon = QwenDaemon(port = 4170)
        assertEquals("http://127.0.0.1:4170", daemon.baseUrl)
    }

    @Test
    fun `start reuses an already healthy daemon`() {
        val daemon = QwenDaemon(port = freePort())

        val url = daemon.start()

        assertEquals("http://127.0.0.1:${freePort()}", url)
    }

    @Test
    fun `stop is safe when no process was started`() {
        val daemon = QwenDaemon(port = freePort())
        daemon.stop() // must not throw
    }

    @Test
    fun `start throws when binary is missing and server is unhealthy`() {
        // Unhealthy response: body without "status":"ok".
        healthBody = """{"status":"error"}"""

        val originalHome = System.getProperty("user.home")
        val tempHome = File(System.getProperty("java.io.tmpdir"), "qwen-test-home-${System.nanoTime()}")
        tempHome.mkdirs()
        System.setProperty("user.home", tempHome.absolutePath)
        try {
            // Skip if the real qwen binary is reachable on PATH: it would be spawned.
            val onPath = (System.getenv("PATH") ?: "")
                .split(File.pathSeparator)
                .any { File(it, "qwen").let { f -> f.exists() && f.canExecute() } }
            assumeTrue("qwen binary on PATH; skipping spawn test", !onPath)

            val daemon = QwenDaemon(port = freePort())
            val error = assertFailsWith<RuntimeException> { daemon.start() }
            assertTrue(error.message!!.contains("qwen"))
        } finally {
            System.setProperty("user.home", originalHome)
            tempHome.deleteRecursively()
        }
    }

    @Test
    fun `health endpoint with non-ok body is not reused`() {
        healthBody = """{"status":"degraded"}"""

        val originalHome = System.getProperty("user.home")
        val tempHome = File(System.getProperty("java.io.tmpdir"), "qwen-test-home-${System.nanoTime()}")
        tempHome.mkdirs()
        System.setProperty("user.home", tempHome.absolutePath)
        try {
            val onPath = (System.getenv("PATH") ?: "")
                .split(File.pathSeparator)
                .any { File(it, "qwen").let { f -> f.exists() && f.canExecute() } }
            assumeTrue("qwen binary on PATH; skipping spawn test", !onPath)

            val daemon = QwenDaemon(port = freePort())
            // Not healthy -> tries to spawn -> binary missing -> throws.
            assertFailsWith<RuntimeException> { daemon.start() }
        } finally {
            System.setProperty("user.home", originalHome)
            tempHome.deleteRecursively()
        }
    }
}