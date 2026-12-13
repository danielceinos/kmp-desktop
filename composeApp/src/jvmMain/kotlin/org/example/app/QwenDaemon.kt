package org.example.app

import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Manages the Qwen Code daemon (`qwen serve`) lifecycle.
 *
 * The daemon is started as a child process when the app boots and stopped when
 * the app exits. If a daemon is already listening on the port, it is reused.
 */
class QwenDaemon(
    private val port: Int = 4170,
    private val workspace: String = System.getProperty("user.dir"),
) {
    private var process: Process? = null

    val baseUrl: String get() = "http://127.0.0.1:$port"

    /**
     * Starts the daemon (or reuses an existing one) and waits until it is ready.
     *
     * @throws RuntimeException if the daemon does not become healthy in time.
     */
    fun start(): String {
        // Reuse an already-running daemon on the same port.
        if (isHealthy()) {
            println("[QwenDaemon] Daemon ya en ejecución en $baseUrl, reutilizando.")
            return baseUrl
        }

        val binary = findQwenBinary()
            ?: throw RuntimeException(
                "No se encontró el comando 'qwen'. Instálalo con: npm install -g @qwen-code/qwen-code"
            )

        println("[QwenDaemon] Iniciando daemon: $binary serve --no-web --port $port")
        val logFile = File(System.getProperty("user.home"), ".qwen/daemon.log")
        logFile.parentFile?.mkdirs()

        process = ProcessBuilder(
            binary, "serve", "--no-web",
            "--hostname", "127.0.0.1",
            "--port", port.toString(),
            "--workspace", workspace,
        )
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.to(logFile))
            .start()

        // Wait for the health endpoint (up to 30 seconds).
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline) {
            if (isHealthy()) {
                println("[QwenDaemon] Daemon listo en $baseUrl")
                return baseUrl
            }
            Thread.sleep(500)
        }

        throw RuntimeException("El daemon de Qwen Code no respondió en 30 segundos. Revisa ${logFile.absolutePath}")
    }

    /** Stops the daemon process, if this instance started it. */
    fun stop() {
        process?.destroy()
        process = null
    }

    private fun isHealthy(): Boolean {
        return isHealthyOn(baseUrl)
    }

    private fun isHealthyOn(url: String): Boolean {
        return try {
            val conn = URL("$url/health").openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 2000
            conn.readTimeout = 2000
            val status = conn.responseCode
            if (status != 200) return false
            
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            body.contains("\"status\":\"ok\"")
        } catch (e: Exception) {
            false
        }
    }

    /** Looks for the qwen binary in PATH and common install locations. */
    private fun findQwenBinary(): String? {
        // Check common install locations first.
        val home = System.getProperty("user.home")
        val commonPaths = listOf(
            "$home/.npm-global/bin/qwen",
            "/usr/local/bin/qwen",
            "/usr/bin/qwen"
        )
        for (path in commonPaths) {
            val file = File(path)
            if (file.exists() && file.canExecute()) return path
        }
        // Check PATH.
        val pathEnv = System.getenv("PATH") ?: return null
        for (dir in pathEnv.split(File.pathSeparator)) {
            val candidate = File(dir + File.separator + "qwen")
            if (candidate.exists() && candidate.canExecute()) return candidate.absolutePath
        }
        return null
    }
}