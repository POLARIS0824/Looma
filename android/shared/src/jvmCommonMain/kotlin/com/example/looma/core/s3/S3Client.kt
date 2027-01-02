package com.example.looma.core.s3

import com.example.looma.core.note.moveAtomicallyWithRetry
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.DEFAULT_PORT
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.URLProtocol
import io.ktor.http.content.OutgoingContent
import io.ktor.http.encodedPath
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.close
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.writeFully
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.CopyOption
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

enum class S3ErrorKind {
    InvalidConfig,
    AuthFailed,
    BucketNotFound,
    ClockSkew,
    NotFound,
    PreconditionFailed,
    RateLimited,
    ServerError,
    ClientError,
    Network,
    InvalidResponse,
    FileTooLarge;

    val isTransient: Boolean
        get() = this == Network || this == RateLimited || this == ServerError
}

class S3Exception(
    val kind: S3ErrorKind,
    val statusCode: Int? = null,
    val s3Code: String? = null,
    override val message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

sealed interface S3PutCondition {
    data object Unconditional : S3PutCondition
    data object IfNotExists : S3PutCondition
    data class IfMatch(val etag: String) : S3PutCondition
}

data class S3ObjectHead(
    val objectKey: String,
    val etag: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
)

data class S3PutResult(
    val objectKey: String,
    val etag: String,
    val sizeBytes: Long,
    val sha256: String,
)

data class S3DownloadResult(
    val objectKey: String,
    val etag: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val sha256: String,
)

class S3Client(
    private val httpClient: HttpClient,
) {
    internal var fileMover: (Path, Path, Array<out CopyOption>) -> Path = { s, t, opts ->
        Files.move(s, t, *opts)
    }
    internal var retrySleeper: (Long) -> Unit = Thread::sleep
    internal var fileInputOpener: (File) -> InputStream = ::FileInputStream
    suspend fun testConnection(
        config: S3EndpointConfig,
        prefix: String,
    ) = withContext(Dispatchers.IO) {
        val probeKey = "$prefix$PROBE_KEY_SUFFIX"
        uploadBytes(
            config = config,
            objectKey = probeKey,
            bytes = PROBE_BYTES,
            contentType = "text/plain",
            condition = S3PutCondition.Unconditional,
        )
        try {
            deleteObject(config, probeKey)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    suspend fun testListAccess(
        config: S3EndpointConfig,
        prefix: String,
    ) = withContext(Dispatchers.IO) {
        listObjectsPage(
            config = config,
            prefix = prefix,
            maxKeys = 1,
        )
        Unit
    }

    suspend fun listAllObjects(
        config: S3EndpointConfig,
        prefix: String,
    ): List<S3ObjectSummary> = withContext(Dispatchers.IO) {
        val objects = mutableListOf<S3ObjectSummary>()
        var continuationToken: String? = null
        val seenTokens = HashSet<String>()

        while (true) {
            coroutineContext.ensureActive()
            val page = listObjectsPage(
                config = config,
                prefix = prefix,
                maxKeys = 1000,
                continuationToken = continuationToken,
            )
            objects += page.objects
            if (!page.isTruncated) break
            val next = page.nextContinuationToken
            if (next.isNullOrEmpty() || !seenTokens.add(next)) {
                throw S3Exception(
                    kind = S3ErrorKind.InvalidResponse,
                    message = "Truncated S3 list response missing valid continuation token",
                )
            }
            continuationToken = next
        }
        objects
    }

    suspend fun headObject(
        config: S3EndpointConfig,
        objectKey: String,
    ): S3ObjectHead? = withContext(Dispatchers.IO) {
        val signed = signRequest {
            S3RequestSigner.sign(
                config = config,
                method = "HEAD",
                objectKey = objectKey,
                payloadSha256 = S3RequestSigner.EMPTY_PAYLOAD_SHA256,
            )
        }
        executeRequest(
            signed = signed,
            configure = { header(HttpHeaders.AcceptEncoding, "identity") },
        ) { response ->
            when {
                response.status == HttpStatusCode.NotFound -> null
                response.status.value in 200..299 -> S3ObjectHead(
                    objectKey = objectKey,
                    etag = normalizeEtag(response.headers[HttpHeaders.ETag]),
                    sizeBytes = response.headers[HttpHeaders.ContentLength]?.toLongOrNull() ?: 0L,
                    lastModifiedMillis = parseHttpDateMillis(response.headers[HttpHeaders.LastModified]),
                )
                else -> throw mapErrorResponse(response)
            }
        }
    }

    suspend fun downloadToFile(
        config: S3EndpointConfig,
        objectKey: String,
        destinationFile: File,
        maxBytes: Long,
        expectedEtag: String? = null,
    ): S3DownloadResult = withContext(Dispatchers.IO) {
        val ifMatch = formatIfMatchHeader(expectedEtag)
        val requestHeaders = if (ifMatch != null) mapOf(HttpHeaders.IfMatch to ifMatch) else emptyMap()
        val signed = signRequest {
            S3RequestSigner.sign(
                config = config,
                method = "GET",
                objectKey = objectKey,
                headers = requestHeaders,
                payloadSha256 = S3RequestSigner.EMPTY_PAYLOAD_SHA256,
            )
        }
        executeRequest(
            signed = signed,
            configure = { header(HttpHeaders.AcceptEncoding, "identity") },
        ) { response ->
            if (response.status.value !in 200..299) {
                throw mapErrorResponse(response)
            }
            val etag = normalizeEtag(response.headers[HttpHeaders.ETag])
            val expectedLength = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
            val lastModifiedMillis = parseHttpDateMillis(response.headers[HttpHeaders.LastModified])
            if (expectedLength != null && expectedLength > maxBytes) {
                throw S3Exception(
                    kind = S3ErrorKind.FileTooLarge,
                    statusCode = response.status.value,
                    message = "File exceeds max size ($maxBytes bytes)",
                )
            }

            val destinationPath = destinationFile.absoluteFile.toPath()
            val parentDir = checkNotNull(destinationPath.parent) { "Destination file has no parent" }
            Files.createDirectories(parentDir)
            val tempPath = Files.createTempFile(parentDir, ".looma-dl-", ".tmp")
            val digest = MessageDigest.getInstance("SHA-256")
            var bytesWritten = 0L

            try {
                val channel = response.bodyAsChannel()
                val buffer = ByteArray(STREAM_BUFFER_SIZE)
                FileOutputStream(tempPath.toFile()).use { output ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = channel.readAvailable(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        bytesWritten += count
                        if (bytesWritten > maxBytes) {
                            throw S3Exception(
                                kind = S3ErrorKind.FileTooLarge,
                                message = "File exceeds max size ($maxBytes bytes)",
                            )
                        }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                    output.flush()
                    output.fd.sync()
                }
                if (expectedLength != null && bytesWritten != expectedLength) {
                    throw S3Exception(
                        kind = S3ErrorKind.InvalidResponse,
                        message = "Incomplete download: expected $expectedLength bytes, received $bytesWritten",
                    )
                }
                coroutineContext.ensureActive()
                moveAtomicallyWithRetry(
                    source = tempPath,
                    target = destinationPath,
                    replaceExisting = true,
                    sleeper = retrySleeper,
                    mover = fileMover,
                )
                S3DownloadResult(
                    objectKey = objectKey,
                    etag = etag,
                    sizeBytes = bytesWritten,
                    lastModifiedMillis = lastModifiedMillis,
                    sha256 = S3RequestSigner.hex(digest.digest()),
                )
            } catch (t: Throwable) {
                runCatching { Files.deleteIfExists(tempPath) }
                throw t
            }
        }
    }

    suspend fun uploadFile(
        config: S3EndpointConfig,
        objectKey: String,
        file: File,
        contentType: String,
        maxBytes: Long,
        condition: S3PutCondition = S3PutCondition.Unconditional,
        mtimeMillis: Long? = null,
        precomputedSha256: String? = null,
        expectedSizeBytes: Long? = null,
    ): S3PutResult = withContext(Dispatchers.IO) {
        if (!file.isFile) {
            throw S3Exception(
                kind = S3ErrorKind.InvalidConfig,
                message = "Upload source is not a file: ${file.name}",
            )
        }
        val currentLength = file.length()
        if (currentLength > maxBytes || (expectedSizeBytes != null && expectedSizeBytes > maxBytes)) {
            throw S3Exception(
                kind = S3ErrorKind.FileTooLarge,
                message = "File exceeds max size ($maxBytes bytes)",
            )
        }
        if (expectedSizeBytes != null && currentLength != expectedSizeBytes) {
            throw IOException("File size changed before upload: expected $expectedSizeBytes bytes, got $currentLength")
        }
        val extraHeaders = if (mtimeMillis != null && mtimeMillis > 0L) {
            mapOf("x-amz-meta-mtime" to String.format(Locale.US, "%.3f", mtimeMillis / 1000.0))
        } else {
            emptyMap()
        }
        val payloadSha256: String
        val sizeBytes: Long
        val body: OutgoingContent
        if (precomputedSha256 != null) {
            payloadSha256 = precomputedSha256
            sizeBytes = expectedSizeBytes ?: currentLength
            body = if (sizeBytes <= IN_MEMORY_UPLOAD_THRESHOLD_BYTES) {
                byteArrayContent(readFileIntoMemory(file, sizeBytes, maxBytes))
            } else {
                fileStreamContent(file, sizeBytes)
            }
        } else {
            val prepared = prepareFileUpload(file, maxBytes)
            if (expectedSizeBytes != null && prepared.sizeBytes != expectedSizeBytes) {
                throw IOException("File size changed before upload: expected $expectedSizeBytes bytes, got ${prepared.sizeBytes}")
            }
            payloadSha256 = prepared.sha256
            sizeBytes = prepared.sizeBytes
            body = if (prepared.inMemoryBytes != null) {
                byteArrayContent(prepared.inMemoryBytes)
            } else {
                fileStreamContent(file, prepared.sizeBytes)
            }
        }
        putObject(
            config = config,
            objectKey = objectKey,
            contentType = contentType,
            condition = condition,
            extraHeaders = extraHeaders,
            payloadSha256 = payloadSha256,
            sizeBytes = sizeBytes,
            body = body,
        )
    }

    suspend fun uploadBytes(
        config: S3EndpointConfig,
        objectKey: String,
        bytes: ByteArray,
        contentType: String,
        condition: S3PutCondition = S3PutCondition.Unconditional,
        extraHeaders: Map<String, String> = emptyMap(),
        precomputedSha256: String? = null,
    ): S3PutResult = withContext(Dispatchers.IO) {
        putObject(
            config = config,
            objectKey = objectKey,
            contentType = contentType,
            condition = condition,
            extraHeaders = extraHeaders,
            payloadSha256 = precomputedSha256 ?: S3RequestSigner.sha256Hex(bytes),
            sizeBytes = bytes.size.toLong(),
            body = byteArrayContent(bytes),
        )
    }

    suspend fun deleteObject(
        config: S3EndpointConfig,
        objectKey: String,
        expectedEtag: String? = null,
    ) = withContext(Dispatchers.IO) {
        if (expectedEtag != null) {
            val normalizedExpected = normalizeEtag(expectedEtag)
            val current = headObject(config, objectKey) ?: return@withContext
            if (normalizedExpected.isEmpty() || !current.etag.equals(normalizedExpected, ignoreCase = true)) {
                throw S3Exception(
                    kind = S3ErrorKind.PreconditionFailed,
                    statusCode = HttpStatusCode.PreconditionFailed.value,
                    s3Code = "PreconditionFailed",
                    message = "Remote object ETag changed before delete",
                )
            }
        }
        val signed = signRequest {
            S3RequestSigner.sign(
                config = config,
                method = "DELETE",
                objectKey = objectKey,
                payloadSha256 = S3RequestSigner.EMPTY_PAYLOAD_SHA256,
            )
        }
        executeRequest(
            signed = signed,
            configure = { header(HttpHeaders.AcceptEncoding, "identity") },
        ) { response ->
            if (response.status == HttpStatusCode.NotFound || response.status.value in 200..299) {
                return@executeRequest
            }
            throw mapErrorResponse(response)
        }
    }

    private suspend fun listObjectsPage(
        config: S3EndpointConfig,
        prefix: String,
        maxKeys: Int,
        continuationToken: String? = null,
    ): ListObjectsPage {
        val query = buildMap {
            put("list-type", "2")
            put("max-keys", maxKeys.toString())
            if (prefix.isNotEmpty()) put("prefix", prefix)
            if (continuationToken != null) put("continuation-token", continuationToken)
        }
        val signed = signRequest {
            S3RequestSigner.sign(
                config = config,
                method = "GET",
                objectKey = null,
                queryParameters = query,
                payloadSha256 = S3RequestSigner.EMPTY_PAYLOAD_SHA256,
            )
        }
        return executeRequest(signed) { response ->
            if (response.status.value !in 200..299) {
                throw mapErrorResponse(response)
            }
            val body = readBoundedText(response, MAX_XML_RESPONSE_BYTES)
            try {
                S3XmlParser.parseListObjectsV2(body)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw S3Exception(
                    kind = S3ErrorKind.InvalidResponse,
                    statusCode = response.status.value,
                    message = e.message ?: "Invalid S3 list response",
                    cause = e,
                )
            }
        }
    }

    private suspend fun putObject(
        config: S3EndpointConfig,
        objectKey: String,
        contentType: String,
        condition: S3PutCondition,
        extraHeaders: Map<String, String>,
        payloadSha256: String,
        sizeBytes: Long,
        body: OutgoingContent,
    ): S3PutResult {
        val requestHeaders = buildPutHeaders(contentType, condition, extraHeaders)
        val signed = signRequest {
            S3RequestSigner.sign(
                config = config,
                method = "PUT",
                objectKey = objectKey,
                headers = requestHeaders,
                payloadSha256 = payloadSha256,
            )
        }
        val putResult = executeRequest(
            signed = signed,
            configure = { setBody(body) },
        ) { response ->
            if (response.status.value !in 200..299) {
                throw mapErrorResponse(response)
            }
            S3PutResult(
                objectKey = objectKey,
                etag = normalizeEtag(response.headers[HttpHeaders.ETag]),
                sizeBytes = sizeBytes,
                sha256 = payloadSha256,
            )
        }
        return if (putResult.etag.isNotBlank()) {
            putResult
        } else {
            putResult.copy(etag = headObject(config, objectKey)?.etag.orEmpty())
        }
    }

    private fun byteArrayContent(bytes: ByteArray): OutgoingContent =
        object : OutgoingContent.ByteArrayContent() {
            override val contentLength: Long = bytes.size.toLong()
            override fun bytes(): ByteArray = bytes
        }

    private fun fileStreamContent(file: File, expectedLength: Long): OutgoingContent =
        object : OutgoingContent.WriteChannelContent() {
            override val contentLength: Long = expectedLength

            override suspend fun writeTo(channel: ByteWriteChannel) {
                try {
                    withContext(Dispatchers.IO) {
                        val buffer = ByteArray(STREAM_BUFFER_SIZE)
                        var remaining = expectedLength
                        fileInputOpener(file).use { input ->
                            while (remaining > 0L) {
                                coroutineContext.ensureActive()
                                val maxRead = minOf(buffer.size.toLong(), remaining).toInt()
                                val count = input.read(buffer, 0, maxRead)
                                if (count < 0) {
                                    throw IOException("File shrank during upload")
                                }
                                if (count > 0) {
                                    channel.writeFully(buffer, startIndex = 0, endIndex = count)
                                    remaining -= count
                                }
                            }
                            if (input.read() >= 0) {
                                throw IOException("File grew during upload")
                            }
                        }
                    }
                } catch (t: Throwable) {
                    channel.close(t)
                    throw t
                }
            }
        }

    private suspend fun readFileIntoMemory(file: File, expectedLength: Long, maxBytes: Long): ByteArray {
        val output = ByteArrayOutputStream(expectedLength.toInt().coerceAtLeast(0))
        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        var remaining = expectedLength
        var total = 0L
        fileInputOpener(file).use { input ->
            while (remaining > 0L) {
                coroutineContext.ensureActive()
                val maxRead = minOf(buffer.size.toLong(), remaining).toInt()
                val count = input.read(buffer, 0, maxRead)
                if (count < 0) {
                    throw IOException("File shrank during upload")
                }
                if (count > 0) {
                    total += count
                    if (total > maxBytes) {
                        throw S3Exception(
                            kind = S3ErrorKind.FileTooLarge,
                            message = "File exceeds max size ($maxBytes bytes)",
                        )
                    }
                    output.write(buffer, 0, count)
                    remaining -= count
                }
            }
            if (input.read() >= 0) {
                if (expectedLength + 1L > maxBytes) {
                    throw S3Exception(
                        kind = S3ErrorKind.FileTooLarge,
                        message = "File exceeds max size ($maxBytes bytes)",
                    )
                }
                throw IOException("File grew during upload")
            }
        }
        return output.toByteArray()
    }

    private suspend fun prepareFileUpload(file: File, maxBytes: Long): PreparedFileUpload {
        val digest = MessageDigest.getInstance("SHA-256")
        val initialLength = file.length()
        var memoryBuffer: ByteArrayOutputStream? = if (initialLength <= IN_MEMORY_UPLOAD_THRESHOLD_BYTES) {
            ByteArrayOutputStream(initialLength.toInt().coerceAtLeast(0))
        } else {
            null
        }
        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        var total = 0L
        fileInputOpener(file).use { input ->
            while (true) {
                coroutineContext.ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                if (count == 0) continue
                total += count
                if (total > maxBytes) {
                    throw S3Exception(
                        kind = S3ErrorKind.FileTooLarge,
                        message = "File exceeds max size ($maxBytes bytes)",
                    )
                }
                digest.update(buffer, 0, count)
                val mem = memoryBuffer
                if (mem != null) {
                    if (total <= IN_MEMORY_UPLOAD_THRESHOLD_BYTES) {
                        mem.write(buffer, 0, count)
                    } else {
                        memoryBuffer = null
                    }
                }
            }
        }
        return PreparedFileUpload(
            sizeBytes = total,
            sha256 = S3RequestSigner.hex(digest.digest()),
            inMemoryBytes = memoryBuffer?.toByteArray(),
        )
    }

    private fun buildPutHeaders(
        contentType: String,
        condition: S3PutCondition,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Map<String, String> = buildMap {
        putAll(extraHeaders)
        put(HttpHeaders.ContentType, contentType)
        when (condition) {
            S3PutCondition.Unconditional -> Unit
            S3PutCondition.IfNotExists -> put(HttpHeaders.IfNoneMatch, "*")
            is S3PutCondition.IfMatch -> {
                val clean = normalizeEtag(condition.etag)
                val headerValue = if (clean == "*") "*" else "\"$clean\""
                put(HttpHeaders.IfMatch, headerValue)
            }
        }
    }

    private inline fun <T> signRequest(block: () -> T): T = try {
        block()
    } catch (e: IllegalArgumentException) {
        throw S3Exception(
            kind = S3ErrorKind.InvalidConfig,
            message = e.message ?: "Invalid S3 configuration",
            cause = e,
        )
    }

    private suspend fun <T> executeRequest(
        signed: SignedS3Request,
        configure: HttpRequestBuilder.() -> Unit = {},
        block: suspend (HttpResponse) -> T,
    ): T {
        try {
            return httpClient.prepareRequest {
                method = HttpMethod.parse(signed.method)
                url {
                    protocol = URLProtocol.createOrDefault(signed.scheme)
                    host = signed.host
                    port = if (signed.effectivePort > 0) signed.effectivePort else DEFAULT_PORT
                    encodedPath = signed.canonicalUri
                    signed.encodedQueryParameters.forEach { (key, value) ->
                        encodedParameters.append(key, value)
                    }
                }
                signed.headers.forEach { (name, value) ->
                    header(name, value)
                }
                configure()
            }.execute(block)
        } catch (e: CancellationException) {
            throw e
        } catch (e: S3Exception) {
            throw e
        } catch (e: IOException) {
            throw S3Exception(
                kind = S3ErrorKind.Network,
                message = e.message ?: "Network error",
                cause = e,
            )
        }
    }

    private suspend fun mapErrorResponse(response: HttpResponse): S3Exception {
        val status = response.status.value
        val bodyText = if (response.call.request.method == HttpMethod.Head) {
            ""
        } else {
            try {
                readBoundedText(response, MAX_ERROR_BODY_BYTES)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ""
            }
        }
        val parsed = S3XmlParser.parseError(bodyText)
        val s3Code = parsed?.code
        val detail = parsed?.message ?: bodyText.trim().take(300)
        val kind = when {
            s3Code == "NoSuchBucket" -> S3ErrorKind.BucketNotFound
            s3Code == "RequestTimeTooSkewed" -> S3ErrorKind.ClockSkew
            status == 401 || status == 403 || s3Code in AUTH_ERROR_CODES -> S3ErrorKind.AuthFailed
            status == 404 || s3Code in NOT_FOUND_ERROR_CODES -> S3ErrorKind.NotFound
            status == 409 || status == 412 || s3Code in PRECONDITION_ERROR_CODES -> S3ErrorKind.PreconditionFailed
            status == 413 || s3Code == "EntityTooLarge" -> S3ErrorKind.FileTooLarge
            status == 429 || s3Code == "SlowDown" -> S3ErrorKind.RateLimited
            status in 500..599 -> S3ErrorKind.ServerError
            s3Code in CONFIG_ERROR_CODES -> S3ErrorKind.InvalidConfig
            else -> S3ErrorKind.ClientError
        }
        val message = listOfNotNull(
            "HTTP $status",
            s3Code,
            detail.takeIf { it.isNotEmpty() },
        ).joinToString(": ")
        return S3Exception(
            kind = kind,
            statusCode = status,
            s3Code = s3Code,
            message = message,
        )
    }

    private suspend fun readBoundedText(response: HttpResponse, maxBytes: Int): String {
        val channel = response.bodyAsChannel()
        val initialCapacity = response.headers[HttpHeaders.ContentLength]
            ?.toIntOrNull()
            ?.coerceIn(0, maxBytes)
            ?: minOf(TEXT_BUFFER_SIZE, maxBytes)
        val buffer = ByteArray(TEXT_BUFFER_SIZE)
        val output = ByteArrayOutputStream(initialCapacity)
        var total = 0
        while (total < maxBytes) {
            coroutineContext.ensureActive()
            val count = channel.readAvailable(buffer)
            if (count < 0) break
            if (count == 0) continue
            val allowed = minOf(count, maxBytes - total)
            output.write(buffer, 0, allowed)
            total += allowed
        }
        return output.toByteArray().toString(Charsets.UTF_8)
    }

    private fun normalizeEtag(raw: String?): String = normalizeS3Etag(raw)

    private fun formatIfMatchHeader(etag: String?): String? {
        val clean = normalizeEtag(etag)
        if (clean.isEmpty()) return null
        return if (clean == "*") "*" else "\"$clean\""
    }

    private fun parseHttpDateMillis(raw: String?): Long {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return 0L
        return runCatching {
            ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
        }.getOrDefault(0L)
    }

    private class PreparedFileUpload(
        val sizeBytes: Long,
        val sha256: String,
        val inMemoryBytes: ByteArray?,
    )

    private companion object {
        const val STREAM_BUFFER_SIZE = 64 * 1024
        const val TEXT_BUFFER_SIZE = 8 * 1024
        const val IN_MEMORY_UPLOAD_THRESHOLD_BYTES = 256 * 1024
        const val MAX_ERROR_BODY_BYTES = 64 * 1024
        const val MAX_XML_RESPONSE_BYTES = 8 * 1024 * 1024
        const val PROBE_KEY_SUFFIX = ".looma-connection-probe"
        val PROBE_BYTES = "looma".toByteArray(Charsets.UTF_8)

        val AUTH_ERROR_CODES = setOf(
            "InvalidAccessKeyId",
            "SignatureDoesNotMatch",
            "AccessDenied",
            "ExpiredToken",
            "InvalidToken",
            "AccountProblem",
            "AllAccessDisabled",
        )
        val NOT_FOUND_ERROR_CODES = setOf("NoSuchKey", "NotFound")
        val PRECONDITION_ERROR_CODES = setOf("PreconditionFailed", "ConditionalRequestConflict")
        val CONFIG_ERROR_CODES = setOf("PermanentRedirect", "AuthorizationHeaderMalformed", "InvalidRegion")
    }
}
