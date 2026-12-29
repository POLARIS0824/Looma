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
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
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

internal sealed interface SingleInstanceIpcRequest {
    data object Activate : SingleInstanceIpcRequest
    data class Open(val path: String) : SingleInstanceIpcRequest
}

class DesktopSingleInstanceGuard private constructor(
    private val fileChannel: FileChannel,
    private val fileLock: FileLock,
    private val serverSocket: ServerSocket,
    private val activationFile: File,
    internal val endpoint: ActivationEndpoint,
    private val socketTimeoutMs: Int,
    onActivate: (() -> Unit)?,
    onOpenFile: ((String) -> Unit)?,
) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    private val pendingActivation = AtomicBoolean(false)
    private val drainingOpenFiles = AtomicBoolean(false)
    private val pendingOpenLock = Any()
    private val pendingOpenFiles = ArrayDeque<String>()
    private val onActivateRef = AtomicReference<(() -> Unit)?>(onActivate)
    private val onOpenFileRef = AtomicReference<((String) -> Unit)?>(onOpenFile)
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

    fun setOnOpenFile(callback: ((String) -> Unit)?) {
        onOpenFileRef.set(callback)
        flushPendingOpenFiles()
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
                val request = parseIpcRequest(line, endpoint.token)
                when (request) {
                    is SingleInstanceIpcRequest.Activate -> {
                        pendingActivation.set(true)
                    }
                    is SingleInstanceIpcRequest.Open -> {
                        pendingActivation.set(true)
                        synchronized(pendingOpenLock) {
                            pendingOpenFiles.addLast(request.path)
                        }
                    }
                    null -> Unit
                }
                val response = if (request != null) "$RESPONSE_OK\n" else "$RESPONSE_ERR\n"
                runCatching {
                    socket.getOutputStream().write(response.toByteArray(StandardCharsets.UTF_8))
                    socket.getOutputStream().flush()
                }
                if (request != null) {
                    flushPendingActivation()
                    if (request is SingleInstanceIpcRequest.Open) {
                        flushPendingOpenFiles()
                    }
                }
            }
        } catch (_: IOException) {
        }
    }

    private fun flushPendingActivation() {
        val callback = onActivateRef.get() ?: return
        if (pendingActivation.compareAndSet(true, false)) {
            runCatching { callback() }
        }
    }

    private fun flushPendingOpenFiles() {
        if (!drainingOpenFiles.compareAndSet(false, true)) return
        try {
            while (true) {
                val callback = onOpenFileRef.get() ?: return
                val next = synchronized(pendingOpenLock) {
                    pendingOpenFiles.removeFirstOrNull()
                } ?: break
                runCatching { callback(next) }
            }
        } finally {
            drainingOpenFiles.set(false)
            if (onOpenFileRef.get() != null) {
                val hasMore = synchronized(pendingOpenLock) { pendingOpenFiles.isNotEmpty() }
                if (hasMore) {
                    flushPendingOpenFiles()
                }
            }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        onActivateRef.set(null)
        onOpenFileRef.set(null)
        synchronized(pendingOpenLock) {
            pendingOpenFiles.clear()
        }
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
        internal const val MAX_REQUEST_BYTES = 8_192
        private const val COMMAND_ACTIVATE = "ACTIVATE"
        private const val COMMAND_OPEN = "OPEN"
        private const val RESPONSE_OK = "OK"
        private const val RESPONSE_ERR = "ERR"
        private const val TOKEN_BYTE_LENGTH = 32
        private const val SECONDARY_READ_ATTEMPTS = 4
        private const val SECONDARY_RETRY_DELAY_MS = 50L
        private const val CLOSE_JOIN_TIMEOUT_MS = 500L
        private const val IPC_THREAD_NAME = "looma-single-instance-ipc"

        private val secureRandom = SecureRandom()

        fun tryAcquireOrActivate(
            baseDir: File,
            socketTimeoutMs: Int = DEFAULT_SOCKET_TIMEOUT_MS,
            filesToOpen: List<File> = emptyList(),
            onActivate: (() -> Unit)? = null,
            onOpenFile: ((String) -> Unit)? = null,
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
                val activated = if (filesToOpen.isNotEmpty()) {
                    sendOpenFilesToPrimary(
                        activationFile = activationFile,
                        filesToOpen = filesToOpen,
                        socketTimeoutMs = socketTimeoutMs,
                    ) || sendActivateToPrimary(
                        activationFile = activationFile,
                        socketTimeoutMs = socketTimeoutMs,
                    )
                } else {
                    sendActivateToPrimary(
                        activationFile = activationFile,
                        socketTimeoutMs = socketTimeoutMs,
                    )
                }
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
                        onOpenFile = onOpenFile,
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

        internal fun encodeOpenPath(path: String): String =
            Base64.getEncoder().encodeToString(path.toByteArray(StandardCharsets.UTF_8))

        internal fun decodeOpenPath(encoded: String): String? {
            if (encoded.isEmpty()) return null
            if (encoded.any { it.isWhitespace() || Character.isISOControl(it) }) return null
            val decodedBytes = runCatching { Base64.getDecoder().decode(encoded) }.getOrNull() ?: return null
            if (decodedBytes.isEmpty()) return null
            val decoded = runCatching {
                StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(decodedBytes))
                    .toString()
            }.getOrNull() ?: return null
            if (decoded.isBlank()) return null
            if (decoded.any { Character.isISOControl(it) }) return null
            return decoded
        }

        internal fun sendActivateRequest(
            port: Int,
            token: String,
            socketTimeoutMs: Int = DEFAULT_SOCKET_TIMEOUT_MS,
        ): Boolean = sendLineRequest(
            port = port,
            payload = "$COMMAND_ACTIVATE $token\n".toByteArray(StandardCharsets.UTF_8),
            socketTimeoutMs = socketTimeoutMs,
        )

        internal fun sendOpenFileRequest(
            port: Int,
            token: String,
            filePath: String,
            socketTimeoutMs: Int = DEFAULT_SOCKET_TIMEOUT_MS,
        ): Boolean {
            if (filePath.isBlank() || filePath.any { Character.isISOControl(it) }) return false
            val encoded = encodeOpenPath(filePath)
            val payload = "$COMMAND_OPEN $token $encoded\n".toByteArray(StandardCharsets.UTF_8)
            if (payload.size > MAX_REQUEST_BYTES) return false
            return sendLineRequest(
                port = port,
                payload = payload,
                socketTimeoutMs = socketTimeoutMs,
            )
        }

        private fun sendLineRequest(
            port: Int,
            payload: ByteArray,
            socketTimeoutMs: Int,
        ): Boolean = runCatching {
            Socket().use { socket ->
                socket.connect(
                    InetSocketAddress(InetAddress.getLoopbackAddress(), port),
                    socketTimeoutMs,
                )
                socket.soTimeout = socketTimeoutMs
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

        private fun sendOpenFilesToPrimary(
            activationFile: File,
            filesToOpen: List<File>,
            socketTimeoutMs: Int,
        ): Boolean {
            val paths = filesToOpen.map { file ->
                runCatching { file.canonicalFile.path }.getOrElse { file.absolutePath }
            }
            repeat(SECONDARY_READ_ATTEMPTS) { attempt ->
                val endpoint = readActivationEndpoint(activationFile)
                if (endpoint != null) {
                    var anySent = false
                    for (path in paths) {
                        if (sendOpenFileRequest(endpoint.port, endpoint.token, path, socketTimeoutMs)) {
                            anySent = true
                        }
                    }
                    if (anySent) {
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

        internal fun parseIpcRequest(line: String, expectedToken: String): SingleInstanceIpcRequest? {
            val activatePrefix = "$COMMAND_ACTIVATE "
            if (line.startsWith(activatePrefix)) {
                val provided = line.substring(activatePrefix.length)
                if (provided.isEmpty()) return null
                return if (constantTimeEquals(expectedToken, provided)) {
                    SingleInstanceIpcRequest.Activate
                } else {
                    null
                }
            }
            val openPrefix = "$COMMAND_OPEN "
            if (line.startsWith(openPrefix)) {
                val rest = line.substring(openPrefix.length)
                val separatorIndex = rest.indexOf(' ')
                if (separatorIndex <= 0) return null
                val providedToken = rest.substring(0, separatorIndex)
                val encodedPath = rest.substring(separatorIndex + 1)
                if (!constantTimeEquals(expectedToken, providedToken)) return null
                val decodedPath = decodeOpenPath(encodedPath) ?: return null
                return SingleInstanceIpcRequest.Open(decodedPath)
            }
            return null
        }

        private fun constantTimeEquals(expected: String, provided: String): Boolean =
            MessageDigest.isEqual(
                expected.toByteArray(StandardCharsets.UTF_8),
                provided.toByteArray(StandardCharsets.UTF_8),
            )

        private fun readBoundedLine(input: InputStream, maxBytes: Int): String? {
            val buffer = ByteArrayOutputStream()
            var count = 0
            while (count < maxBytes) {
                val b = input.read()
                if (b == -1) {
                    if (count == 0) return null
                    return String(buffer.toByteArray(), StandardCharsets.UTF_8)
                }
                if (b == '\n'.code) {
                    return String(buffer.toByteArray(), StandardCharsets.UTF_8)
                }
                if (b != '\r'.code) {
                    buffer.write(b)
                }
                count++
            }
            val overflow = input.read()
            if (overflow == -1 || overflow == '\n'.code) {
                return String(buffer.toByteArray(), StandardCharsets.UTF_8)
            }
            return ""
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
