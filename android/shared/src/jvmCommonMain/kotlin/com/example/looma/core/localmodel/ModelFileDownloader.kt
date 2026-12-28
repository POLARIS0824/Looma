package com.example.looma.core.localmodel

import com.example.looma.core.note.moveAtomicallyWithRetry
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.readAvailable
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.CopyOption
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class ModelFileSpec(
    val fileName: String,
    val bytes: Long,
    val sha256: String,
    val url: String,
)

class ModelFileDownloader(private val directory: File) {
    private data class VerificationKey(
        val fileName: String,
        val bytes: Long,
        val sha256: String,
    )

    private enum class ReceiveResult {
        CompletedFromStart,
        CompletedFromResume,
        RestartRequired,
        SlowReconnect,
    }

    private sealed interface ContentRange {
        data class Satisfied(val start: Long, val end: Long, val total: Long) : ContentRange
        data class Unsatisfied(val total: Long) : ContentRange
    }

    data class SlowConnectionPolicy(
        val minBytesPerSecond: Long = 100L * 1024,
        val windowMs: Long = 30_000L,
        val maxReconnects: Int = 3,
    )

    private class SlowConnectionDetector(
        private val policy: SlowConnectionPolicy,
        startMs: Long,
    ) {
        private val samples = ArrayDeque<Pair<Long, Long>>().apply { addLast(startMs to 0L) }
        private var totalBytes = 0L

        fun onBytesRead(bytes: Long, nowMs: Long): Boolean {
            totalBytes += bytes
            if (nowMs - samples.last().first >= policy.windowMs / SAMPLES_PER_WINDOW) {
                samples.addLast(nowMs to totalBytes)
            }
            val windowStartMs = nowMs - policy.windowMs
            while (samples.size >= 2 && samples[1].first <= windowStartMs) {
                samples.removeFirst()
            }
            val (baseMs, baseBytes) = samples.first()
            val elapsedMs = nowMs - baseMs
            if (elapsedMs < policy.windowMs) return false
            return (totalBytes - baseBytes) * 1000 < policy.minBytesPerSecond * elapsedMs
        }

        private companion object {
            const val SAMPLES_PER_WINDOW = 10
        }
    }

    var availableBytesProvider: (File) -> Long = { it.usableSpace }
    var slowConnectionPolicy: SlowConnectionPolicy = SlowConnectionPolicy()
    var monotonicTimeMs: () -> Long = { System.nanoTime() / 1_000_000 }
    internal var fileMover: (Path, Path, Array<out CopyOption>) -> Path = { s, t, opts ->
        Files.move(s, t, *opts)
    }
    internal var retrySleeper: (Long) -> Unit = Thread::sleep

    private val mutexes = mutableMapOf<String, Mutex>()
    private val verifiedKeys = mutableSetOf<VerificationKey>()

    private fun mutex(spec: ModelFileSpec): Mutex {
        val name = validateFileName(spec.fileName)
        return synchronized(mutexes) { mutexes.getOrPut(name) { Mutex() } }
    }

    private fun verificationKey(spec: ModelFileSpec): VerificationKey =
        VerificationKey(spec.fileName, spec.bytes, spec.sha256.lowercase())

    private fun clearVerified(fileName: String) {
        synchronized(verifiedKeys) {
            verifiedKeys.removeAll { it.fileName == fileName }
        }
    }

    fun exists(spec: ModelFileSpec): Boolean {
        val file = file(spec)
        return spec.bytes > 0L && file.isFile && file.length() == spec.bytes
    }

    fun partialProgress(spec: ModelFileSpec): Int {
        val pending = pendingFile(spec)
        if (spec.bytes <= 0L) return 0
        return pending.length().toProgress(spec.bytes)
    }

    fun file(spec: ModelFileSpec): File = directory.resolve(validateFileName(spec.fileName))

    suspend fun open(spec: ModelFileSpec): File? =
        mutex(spec).withLock { openPublishedModel(spec) }

    suspend fun delete(spec: ModelFileSpec) = mutex(spec).withLock {
        val file = file(spec)
        val pending = pendingFile(spec)
        withContext(Dispatchers.IO) {
            clearVerified(spec.fileName)
            Files.deleteIfExists(file.toPath())
            Files.deleteIfExists(pending.toPath())
        }
    }

    private suspend fun openPublishedModel(spec: ModelFileSpec): File? {
        val file = file(spec)
        val key = verificationKey(spec)
        return withContext(Dispatchers.IO) {
            if (!exists(spec)) {
                clearVerified(spec.fileName)
                return@withContext null
            }
            val alreadyVerified = synchronized(verifiedKeys) { key in verifiedKeys }
            if (!alreadyVerified && !file.hasExpectedDigest(spec.sha256)) {
                clearVerified(spec.fileName)
                Files.deleteIfExists(file.toPath())
                return@withContext null
            }
            synchronized(verifiedKeys) { verifiedKeys.add(key) }
            file
        }
    }

    suspend fun download(
        spec: ModelFileSpec,
        onProgress: suspend (Int) -> Unit,
    ) {
        validateSpec(spec)
        mutex(spec).withLock {
            if (openPublishedModel(spec) != null) {
                onProgress(100)
                return@withLock
            }
            val file = file(spec)
            val pending = pendingFile(spec)
            val offset = withContext(Dispatchers.IO) {
                Files.createDirectories(checkNotNull(file.parentFile).toPath())
                if (pending.length() > spec.bytes) Files.deleteIfExists(pending.toPath())
                pending.length()
            }
            if (offset == spec.bytes && publishIfValid(spec)) {
                onProgress(100)
                return@withLock
            }

            val resumeOffset = if (offset == spec.bytes) 0L else offset
            val remainingBytes = spec.bytes - resumeOffset
            val availableBytes = withContext(Dispatchers.IO) { availableBytesProvider(directory) }
            if (availableBytes < remainingBytes) {
                throw IOException("Insufficient storage: $remainingBytes bytes needed, $availableBytes bytes available")
            }
            onProgress(resumeOffset.toProgress(spec.bytes))
            HttpClient(OkHttp) {
                engine {
                    config {
                        callTimeout(0, TimeUnit.MILLISECONDS)
                        connectTimeout(15_000, TimeUnit.MILLISECONDS)
                        readTimeout(30_000, TimeUnit.MILLISECONDS)
                    }
                }
            }.use { client ->
                try {
                    downloadWithReconnects(client, spec, pending, resumeOffset, onProgress)
                } catch (e: IOException) {
                    if (isOutOfStorage(e)) {
                        withContext(Dispatchers.IO) { Files.deleteIfExists(pending.toPath()) }
                    }
                    throw e
                }
                onProgress(100)
            }
        }
    }

    private suspend fun downloadWithReconnects(
        client: HttpClient,
        spec: ModelFileSpec,
        pending: File,
        initialOffset: Long,
        onProgress: suspend (Int) -> Unit,
    ) {
        var currentOffset = initialOffset
        var reconnects = 0
        var hasRestarted = false
        while (true) {
            val allowSlowReconnect = reconnects < slowConnectionPolicy.maxReconnects
            when (receive(client, spec, pending, currentOffset, allowSlowReconnect, onProgress)) {
                ReceiveResult.CompletedFromStart -> {
                    if (!publishIfValid(spec)) throw IOException("Invalid model file")
                    return
                }
                ReceiveResult.CompletedFromResume -> {
                    if (publishIfValid(spec)) return
                    if (hasRestarted) throw IOException("Invalid model file")
                    hasRestarted = true
                    currentOffset = 0L
                    reconnects = 0
                }
                ReceiveResult.RestartRequired -> {
                    if (hasRestarted) throw IOException("Invalid model file")
                    hasRestarted = true
                    currentOffset = 0L
                    reconnects = 0
                }
                ReceiveResult.SlowReconnect -> {
                    reconnects++
                    currentOffset = withContext(Dispatchers.IO) { pending.length() }
                }
            }
        }
    }

    private suspend fun receive(
        client: HttpClient,
        spec: ModelFileSpec,
        pending: File,
        offset: Long,
        allowSlowReconnect: Boolean,
        onProgress: suspend (Int) -> Unit,
    ): ReceiveResult = client.prepareGet(spec.url) {
        header(HttpHeaders.AcceptEncoding, "identity")
        if (offset > 0) header(HttpHeaders.Range, "bytes=$offset-")
    }.execute { response ->
        val start = when (response.status) {
            HttpStatusCode.OK -> 0L
            HttpStatusCode.PartialContent -> {
                if (offset == 0L) throw IOException("Unexpected model range")
                val range = parseContentRange(response.headers[HttpHeaders.ContentRange])
                if (range != ContentRange.Satisfied(offset, spec.bytes - 1, spec.bytes)) {
                    withContext(Dispatchers.IO) { Files.deleteIfExists(pending.toPath()) }
                    return@execute ReceiveResult.RestartRequired
                }
                offset
            }
            HttpStatusCode.RequestedRangeNotSatisfiable -> {
                val range = parseContentRange(response.headers[HttpHeaders.ContentRange])
                if (range == ContentRange.Unsatisfied(spec.bytes) && pending.length() == spec.bytes) {
                    return@execute ReceiveResult.CompletedFromResume
                }
                if (offset > 0) {
                    withContext(Dispatchers.IO) { Files.deleteIfExists(pending.toPath()) }
                    return@execute ReceiveResult.RestartRequired
                }
                throw IOException("Unexpected model range")
            }
            else -> throw IOException("Model download failed (HTTP ${response.status.value})")
        }
        val encoding = response.headers[HttpHeaders.ContentEncoding]
        val length = response.headers[HttpHeaders.ContentLength]
        if ((encoding != null && !encoding.equals("identity", ignoreCase = true)) ||
            (length != null && length.toLongOrNull() != spec.bytes - start)
        ) {
            if (start > 0) {
                withContext(Dispatchers.IO) { Files.deleteIfExists(pending.toPath()) }
                return@execute ReceiveResult.RestartRequired
            }
            throw IOException("Unexpected model response")
        }

        val resumable = response.status == HttpStatusCode.PartialContent ||
            response.headers[HttpHeaders.AcceptRanges].equals("bytes", ignoreCase = true)
        val slowDetector = if (allowSlowReconnect && resumable) {
            SlowConnectionDetector(slowConnectionPolicy, monotonicTimeMs())
        } else {
            null
        }

        withContext(Dispatchers.IO) {
            val channel = response.bodyAsChannel()
            var bytes = start
            var progress = pending.length().toProgress(spec.bytes)
            FileOutputStream(pending, start > 0).use { output ->
                if (start == 0L && progress > 0) {
                    progress = 0
                    onProgress(progress)
                }
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    coroutineContext.ensureActive()
                    val count = channel.readAvailable(buffer)
                    if (count < 0) break
                    bytes += count
                    if (bytes > spec.bytes) {
                        output.channel.truncate(start)
                        throw IOException("Model response exceeds its expected size")
                    }
                    output.write(buffer, 0, count)
                    val updated = bytes.toProgress(spec.bytes)
                    if (updated != progress) {
                        progress = updated
                        onProgress(progress)
                    }
                    if (slowDetector?.onBytesRead(count.toLong(), monotonicTimeMs()) == true) {
                        output.flush()
                        return@withContext ReceiveResult.SlowReconnect
                    }
                }
            }
            if (bytes != spec.bytes) throw EOFException("Model download ended at $bytes of ${spec.bytes} bytes")
            if (start == 0L) ReceiveResult.CompletedFromStart else ReceiveResult.CompletedFromResume
        }
    }

    private suspend fun publishIfValid(spec: ModelFileSpec): Boolean {
        val pending = pendingFile(spec)
        val file = file(spec)
        val key = verificationKey(spec)
        return withContext(Dispatchers.IO) {
            if (!pending.hasExpectedDigest(spec.sha256)) {
                Files.deleteIfExists(pending.toPath())
                return@withContext false
            }
            FileOutputStream(pending, true).use { it.fd.sync() }
            coroutineContext.ensureActive()
            moveAtomicallyWithRetry(
                source = pending.toPath(),
                target = file.toPath(),
                replaceExisting = true,
                sleeper = retrySleeper,
                mover = fileMover,
            )
            synchronized(verifiedKeys) {
                verifiedKeys.removeAll { it.fileName == spec.fileName }
                verifiedKeys.add(key)
            }
            true
        }
    }

    private suspend fun File.hasExpectedDigest(expectedSha256: String): Boolean = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        inputStream().use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                coroutineContext.ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            .equals(expectedSha256, ignoreCase = true)
    }

    private fun validateSpec(spec: ModelFileSpec) {
        validateFileName(spec.fileName)
        require(spec.bytes > 0L) { "Model size must be positive" }
    }

    private fun validateFileName(fileName: String): String {
        require(
            fileName.isNotBlank() &&
                fileName != "." &&
                fileName != ".." &&
                '/' !in fileName &&
                '\\' !in fileName &&
                '\u0000' !in fileName,
        ) { "Invalid model file name: $fileName" }
        val base = directory.toPath().toAbsolutePath().normalize()
        val resolved = base.resolve(fileName).normalize()
        require(resolved.parent == base) { "Invalid model file name: $fileName" }
        return fileName
    }

    private fun pendingFile(spec: ModelFileSpec): File =
        directory.resolve("${validateFileName(spec.fileName)}.partial")

    private fun Long.toProgress(totalBytes: Long): Int {
        if (totalBytes <= 0L) return 0
        return (coerceIn(0, totalBytes) * 100 / totalBytes).toInt().coerceAtMost(99)
    }

    private fun parseContentRange(header: String?): ContentRange? {
        val trimmed = header?.trim() ?: return null
        if (!trimmed.startsWith("bytes", ignoreCase = true)) return null
        val afterUnit = trimmed.substring(5)
        if (afterUnit.isEmpty() || !afterUnit[0].isWhitespace()) return null
        val spec = afterUnit.trimStart()
        if (spec.startsWith("*/")) {
            val total = spec.substring(2).trim().toLongOrNull() ?: return null
            return ContentRange.Unsatisfied(total)
        }
        val slashIndex = spec.indexOf('/')
        if (slashIndex <= 0) return null
        val rangePart = spec.substring(0, slashIndex).trim()
        val total = spec.substring(slashIndex + 1).trim().toLongOrNull() ?: return null
        val dashIndex = rangePart.indexOf('-')
        if (dashIndex <= 0) return null
        val start = rangePart.substring(0, dashIndex).trim().toLongOrNull() ?: return null
        val end = rangePart.substring(dashIndex + 1).trim().toLongOrNull() ?: return null
        return ContentRange.Satisfied(start, end, total)
    }

    internal fun isOutOfStorage(e: IOException): Boolean =
        generateSequence<Throwable>(e) { it.cause }
            .any { cause ->
                val message = cause.message ?: return@any false
                OUT_OF_STORAGE_PATTERNS.any { pattern -> message.contains(pattern, ignoreCase = true) }
            }

    companion object {
        private const val BUFFER_SIZE = 64 * 1024
        private val OUT_OF_STORAGE_PATTERNS = listOf(
            "ENOSPC",
            "not enough space",
            "disk full",
            "ERROR_DISK_FULL",
            "no space left",
        )
    }
}
