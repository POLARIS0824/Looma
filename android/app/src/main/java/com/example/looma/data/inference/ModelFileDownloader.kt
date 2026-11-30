package com.example.looma.data.inference

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

internal data class ModelFileSpec(
    val fileName: String,
    val bytes: Long,
    val sha256: String,
    val url: String,
)

internal class ModelFileDownloader(private val directory: File) {
    private val mutexes = mutableMapOf<String, Mutex>()
    private val verifiedFileNames = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    private fun mutex(spec: ModelFileSpec): Mutex = synchronized(mutexes) { mutexes.getOrPut(spec.fileName) { Mutex() } }

    fun exists(spec: ModelFileSpec): Boolean {
        val file = targetFile(spec)
        return file.isFile && file.length() == spec.bytes
    }

    fun partialProgress(spec: ModelFileSpec): Int =
        pendingFile(spec).length().toProgress(spec.bytes)

    suspend fun open(spec: ModelFileSpec): File? =
        mutex(spec).withLock { openPublishedModel(spec) }

    suspend fun delete(spec: ModelFileSpec) = mutex(spec).withLock {
        verifiedFileNames.remove(spec.fileName)
        Files.deleteIfExists(targetFile(spec).toPath())
        Files.deleteIfExists(pendingFile(spec).toPath())
    }

    private suspend fun openPublishedModel(spec: ModelFileSpec): File? {
        val file = targetFile(spec)
        if (!exists(spec)) {
            verifiedFileNames.remove(spec.fileName)
            return null
        }
        if (spec.fileName !in verifiedFileNames && !file.hasExpectedDigest(spec.sha256)) {
            Files.deleteIfExists(file.toPath())
            return null
        }
        verifiedFileNames.add(spec.fileName)
        return file
    }

    fun file(spec: ModelFileSpec): File = targetFile(spec)

    suspend fun download(
        spec: ModelFileSpec,
        onProgress: suspend (Int) -> Unit,
    ) = mutex(spec).withLock {
        if (openPublishedModel(spec) != null) {
            onProgress(100)
            return@withLock
        }
        val file = targetFile(spec)
        val pending = pendingFile(spec)
        Files.createDirectories(checkNotNull(file.parentFile).toPath())
        if (pending.length() > spec.bytes) Files.deleteIfExists(pending.toPath())
        if (pending.length() == spec.bytes && publishIfValid(spec)) {
            onProgress(100)
            return@withLock
        }

        val offset = pending.length()
        onProgress(offset.toProgress(spec.bytes))
        HttpClient(OkHttp) {
            engine {
                config {
                    callTimeout(0, TimeUnit.MILLISECONDS)
                    connectTimeout(15_000, TimeUnit.MILLISECONDS)
                    readTimeout(30_000, TimeUnit.MILLISECONDS)
                }
            }
        }.use { client ->
            val published = receive(client, spec, pending, offset, onProgress) && publishIfValid(spec)
            if (!published && (offset == 0L || !receive(client, spec, pending, 0, onProgress) || !publishIfValid(spec))) {
                throw IOException("Invalid model file")
            }
            onProgress(100)
        }
    }

    private suspend fun receive(
        client: HttpClient,
        spec: ModelFileSpec,
        pending: File,
        offset: Long,
        onProgress: suspend (Int) -> Unit,
    ): Boolean = client.prepareGet(spec.url) {
        header(HttpHeaders.AcceptEncoding, "identity")
        if (offset > 0) header(HttpHeaders.Range, "bytes=$offset-")
    }.execute { response ->
        val start = when (response.status) {
            HttpStatusCode.OK -> 0L
            HttpStatusCode.PartialContent -> {
                val expectedRange = "bytes $offset-${spec.bytes - 1}/${spec.bytes}"
                if (offset == 0L) throw IOException("Unexpected model range")
                if (response.headers[HttpHeaders.ContentRange] != expectedRange) return@execute false
                offset
            }
            HttpStatusCode.RequestedRangeNotSatisfiable -> {
                if (offset > 0) return@execute false
                throw IOException("Unexpected model range")
            }
            else -> throw IOException("Model download failed (HTTP ${response.status.value})")
        }
        val encoding = response.headers[HttpHeaders.ContentEncoding]
        val length = response.headers[HttpHeaders.ContentLength]
        if ((encoding != null && !encoding.equals("identity", ignoreCase = true)) ||
            (length != null && length.toLongOrNull() != spec.bytes - start)
        ) {
            if (start > 0) return@execute false
            throw IOException("Unexpected model response")
        }

        val channel = response.bodyAsChannel()
        val context = coroutineContext
        var bytes = start
        var progress = pending.length().toProgress(spec.bytes)
        FileOutputStream(pending, start > 0).use { output ->
            if (start == 0L && progress > 0) {
                progress = 0
                onProgress(progress)
            }
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                context.ensureActive()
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
            }
        }
        if (bytes != spec.bytes) throw EOFException("Model download ended at $bytes of ${spec.bytes} bytes")
        true
    }

    private suspend fun publishIfValid(spec: ModelFileSpec): Boolean {
        val pending = pendingFile(spec)
        val file = targetFile(spec)
        if (!pending.hasExpectedDigest(spec.sha256)) {
            Files.deleteIfExists(pending.toPath())
            return false
        }
        FileOutputStream(pending, true).use { it.fd.sync() }
        coroutineContext.ensureActive()
        Files.move(pending.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        verifiedFileNames.add(spec.fileName)
        return true
    }

    private suspend fun File.hasExpectedDigest(expectedSha256: String): Boolean {
        val digest = MessageDigest.getInstance("SHA-256")
        val context = coroutineContext
        inputStream().use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                context.ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) } == expectedSha256
    }

    private fun targetFile(spec: ModelFileSpec): File = directory.resolve(spec.fileName)

    private fun pendingFile(spec: ModelFileSpec): File = directory.resolve("${spec.fileName}.partial")

    private fun Long.toProgress(totalBytes: Long): Int =
        (coerceIn(0, totalBytes) * 100 / totalBytes).toInt().coerceAtMost(99)

    companion object {
        private const val BUFFER_SIZE = 64 * 1024
    }
}
