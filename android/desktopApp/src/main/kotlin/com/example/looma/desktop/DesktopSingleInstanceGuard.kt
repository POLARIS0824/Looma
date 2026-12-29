package com.example.looma.desktop

import java.awt.Frame
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

sealed interface SingleInstanceResult {
    data class Primary(val guard: DesktopSingleInstanceGuard) : SingleInstanceResult
    data class Secondary(val activated: Boolean) : SingleInstanceResult
}

internal data class ActivationEndpoint(
    val port: Int,
    val token: String,
)

class DesktopSingleInstanceGuard private constructor(
    private val fileChannel: FileChannel,
    private val fileLock: FileLock,
    private val serverSocket: ServerSocket,
    private val activationFile: File,
    internal val endpoint: ActivationEndpoint,
    private val socketTimeoutMs: Int,
    onActivate: (() -> Unit)?,
) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    private val pendingActivation = AtomicBoolean(false)
    private val onActivateRef = AtomicReference<(() -> Unit)?>(onActivate)
    private val acceptThread: Thread

    val port: Int
        get() = endpoint.port

    init {
        acceptThread = Thread(::acceptLoop, IPC_THREAD_NAME).apply {
            isDaemon = true
            start()
        }
    }

    fun setOnActivate(callback: (() -> Unit)?) {
        onActivateRef.set(callback)
        flushPendingActivation()
    }

    private fun acceptLoop() {
        while (!closed.get() && !serverSocket.isClosed) {
            val client = try {
                serverSocket.accept()
            } catch (_: IOException) {
                break
            }
            handleClient(client)
        }
    }

    private fun handleClient(client: Socket) {
        try {
            client.use { socket ->
                socket.soTimeout = socketTimeoutMs
                val line = readBoundedLine(socket.getInputStream(), MAX_REQUEST_BYTES) ?: return
                val valid = isValidActivateRequest(line, endpoint.token)
                if (valid) {
                    pendingActivation.set(true)
                }
                val response = if (valid) "$RESPONSE_OK\n" else "$RESPONSE_ERR\n"
                runCatching {
                    socket.getOutputStream().write(response.toByteArray(StandardCharsets.UTF_8))
                    socket.getOutputStream().flush()
                }
                if (valid) {
                    flushPendingActivation()
                }
            }
        } catch (_: IOException) {
            // Ignore malformed, timed-out, or aborted local client connections.
        }
    }

    private fun flushPendingActivation() {
        val callback = onActivateRef.get() ?: return
        if (pendingActivation.compareAndSet(true, false)) {
            runCatching { callback() }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        onActivateRef.set(null)
        runCatching { serverSocket.close() }
        acceptThread.interrupt()
        runCatching { acceptThread.join(CLOSE_JOIN_TIMEOUT_MS) }
        runCatching { activationFile.delete() }
        runCatching { fileLock.release() }
        runCatching { fileChannel.close() }
    }

    companion object {
        const val LOCK_FILE_NAME = "instance.lock"
        const val ACTIVATION_FILE_NAME = "instance.activation"
        const val DEFAULT_SOCKET_TIMEOUT_MS = 1_000
        private const val COMMAND_ACTIVATE = "ACTIVATE"
        private const val RESPONSE_OK = "OK"
        private const val RESPONSE_ERR = "ERR"
        private const val TOKEN_BYTE_LENGTH = 32
        private const val MAX_REQUEST_BYTES = 512
        private const val SECONDARY_READ_ATTEMPTS = 4
        private const val SECONDARY_RETRY_DELAY_MS = 50L
        private const val CLOSE_JOIN_TIMEOUT_MS = 500L
        private const val IPC_THREAD_NAME = "looma-single-instance-ipc"

        private val secureRandom = SecureRandom()

        fun tryAcquireOrActivate(
            baseDir: File,
            socketTimeoutMs: Int = DEFAULT_SOCKET_TIMEOUT_MS,
            onActivate: (() -> Unit)? = null,
        ): SingleInstanceResult {
            require(socketTimeoutMs in 1..DEFAULT_SOCKET_TIMEOUT_MS) {
                "socketTimeoutMs must be between 1 and $DEFAULT_SOCKET_TIMEOUT_MS ms"
            }
            baseDir.mkdirs()
            val lockFile = File(baseDir, LOCK_FILE_NAME)
            val activationFile = File(baseDir, ACTIVATION_FILE_NAME)

            val channel = FileChannel.open(
                lockFile.toPath(),
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE,
            )

            val lock = try {
                channel.tryLock()
            } catch (_: OverlappingFileLockException) {
                null
            } catch (e: IOException) {
                runCatching { channel.close() }
                throw e
            }

            if (lock == null) {
                runCatching { channel.close() }
                val activated = sendActivateToPrimary(
                    activationFile = activationFile,
                    socketTimeoutMs = socketTimeoutMs,
                )
                return SingleInstanceResult.Secondary(activated = activated)
            }

            var serverSocket: ServerSocket? = null
            try {
                serverSocket = ServerSocket().apply {
                    bind(InetSocketAddress(InetAddress.getLoopbackAddress(), 0))
                }
                val endpoint = ActivationEndpoint(
                    port = serverSocket.localPort,
                    token = generateToken(),
                )
                writeActivationEndpoint(activationFile, endpoint)
                return SingleInstanceResult.Primary(
                    DesktopSingleInstanceGuard(
                        fileChannel = channel,
                        fileLock = lock,
                        serverSocket = serverSocket,
                        activationFile = activationFile,
                        endpoint = endpoint,
                        socketTimeoutMs = socketTimeoutMs,
                        onActivate = onActivate,
                    ),
                )
            } catch (t: Throwable) {
                runCatching { serverSocket?.close() }
                runCatching { lock.release() }
                runCatching { channel.close() }
                throw t
            }
        }

        internal fun readActivationEndpoint(activationFile: File): ActivationEndpoint? {
            if (!activationFile.isFile) return null
            val text = runCatching { activationFile.readText(StandardCharsets.UTF_8) }.getOrNull() ?: return null
            var port: Int? = null
            var token: String? = null
            for (rawLine in text.lineSequence()) {
                val line = rawLine.trim()
                when {
                    line.startsWith("port=") -> port = line.substringAfter("port=").trim().toIntOrNull()
                    line.startsWith("token=") -> token = line.substringAfter("token=").trim()
                }
            }
            val validPort = port?.takeIf { it in 1..65_535 } ?: return null
            val validToken = token?.takeIf { it.isNotEmpty() } ?: return null
            return ActivationEndpoint(port = validPort, token = validToken)
        }

        internal fun sendActivateRequest(
            port: Int,
            token: String,
            socketTimeoutMs: Int = DEFAULT_SOCKET_TIMEOUT_MS,
        ): Boolean = runCatching {
            Socket().use { socket ->
                socket.connect(
                    InetSocketAddress(InetAddress.getLoopbackAddress(), port),
                    socketTimeoutMs,
                )
                socket.soTimeout = socketTimeoutMs
                val payload = "$COMMAND_ACTIVATE $token\n".toByteArray(StandardCharsets.UTF_8)
                socket.getOutputStream().write(payload)
                socket.getOutputStream().flush()
                val response = readBoundedLine(socket.getInputStream(), MAX_REQUEST_BYTES)
                response == RESPONSE_OK
            }
        }.getOrDefault(false)

        private fun sendActivateToPrimary(
            activationFile: File,
            socketTimeoutMs: Int,
        ): Boolean {
            repeat(SECONDARY_READ_ATTEMPTS) { attempt ->
                val endpoint = readActivationEndpoint(activationFile)
                if (endpoint != null) {
                    if (sendActivateRequest(endpoint.port, endpoint.token, socketTimeoutMs)) {
                        return true
                    }
                }
                if (attempt + 1 < SECONDARY_READ_ATTEMPTS) {
                    runCatching { Thread.sleep(SECONDARY_RETRY_DELAY_MS) }
                }
            }
            return false
        }

        private fun writeActivationEndpoint(activationFile: File, endpoint: ActivationEndpoint) {
            val payload = "port=${endpoint.port}\ntoken=${endpoint.token}\n"
            val parent = activationFile.parentFile ?: File(".")
            val tempFile = File(parent, "${activationFile.name}.tmp")
            val writtenViaTemp = runCatching {
                tempFile.writeText(payload, StandardCharsets.UTF_8)
                restrictPosixPermissions(tempFile)
                Files.move(
                    tempFile.toPath(),
                    activationFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
                true
            }.getOrDefault(false)
            if (!writtenViaTemp) {
                runCatching { tempFile.delete() }
                activationFile.writeText(payload, StandardCharsets.UTF_8)
                restrictPosixPermissions(activationFile)
            }
        }

        private fun restrictPosixPermissions(file: File) {
            runCatching {
                Files.setPosixFilePermissions(
                    file.toPath(),
                    PosixFilePermissions.fromString("rw-------"),
                )
            }
        }

        private fun generateToken(): String {
            val bytes = ByteArray(TOKEN_BYTE_LENGTH)
            secureRandom.nextBytes(bytes)
            val chars = CharArray(bytes.size * 2)
            val hex = "0123456789abcdef"
            for (i in bytes.indices) {
                val value = bytes[i].toInt() and 0xFF
                chars[i * 2] = hex[value ushr 4]
                chars[i * 2 + 1] = hex[value and 0x0F]
            }
            return String(chars)
        }

        private fun isValidActivateRequest(line: String, expectedToken: String): Boolean {
            val prefix = "$COMMAND_ACTIVATE "
            if (!line.startsWith(prefix)) return false
            val provided = line.substring(prefix.length)
            if (provided.isEmpty()) return false
            return MessageDigest.isEqual(
                expectedToken.toByteArray(StandardCharsets.UTF_8),
                provided.toByteArray(StandardCharsets.UTF_8),
            )
        }

        private fun readBoundedLine(input: InputStream, maxBytes: Int): String? {
            val buffer = ByteArrayOutputStream()
            var count = 0
            while (count < maxBytes) {
                val b = input.read()
                if (b == -1) {
                    if (count == 0) return null
                    break
                }
                if (b == '\n'.code) {
                    break
                }
                if (b != '\r'.code) {
                    buffer.write(b)
                }
                count++
            }
            return String(buffer.toByteArray(), StandardCharsets.UTF_8)
        }
    }
}

internal class DesktopShutdownCoordinator(
    private val cancelAppScope: () -> Unit,
    private val closeDesktopApp: () -> Unit,
    private val closeSingleInstance: () -> Unit,
    private val exitApplication: () -> Unit,
    private val awaitAppScope: (suspend () -> Unit)? = null,
    private val appScopeDrainTimeoutMs: Long = DEFAULT_APP_SCOPE_DRAIN_TIMEOUT_MS,
) {
    private val shutdownStarted = AtomicBoolean(false)

    fun quit() {
        if (!shutdownStarted.compareAndSet(false, true)) return
        runCatching { cancelAppScope() }
        val await = awaitAppScope
        if (await != null && appScopeDrainTimeoutMs > 0L) {
            runCatching {
                runBlocking {
                    withTimeoutOrNull(appScopeDrainTimeoutMs) {
                        await()
                    }
                }
            }
        }
        runCatching { closeDesktopApp() }
        runCatching { closeSingleInstance() }
        exitApplication()
    }

    companion object {
        const val DEFAULT_APP_SCOPE_DRAIN_TIMEOUT_MS = 1_500L
    }
}

internal fun restoreDesktopWindow(
    awtWindow: Frame?,
    showWindow: () -> Unit,
    clearMinimized: () -> Unit,
) {
    showWindow()
    clearMinimized()
    if (awtWindow != null) {
        val state = awtWindow.extendedState
        if ((state and Frame.ICONIFIED) != 0) {
            awtWindow.extendedState = state and Frame.ICONIFIED.inv()
        }
        if (!awtWindow.isVisible) {
            awtWindow.isVisible = true
        }
        awtWindow.toFront()
        awtWindow.requestFocus()
    }
}
