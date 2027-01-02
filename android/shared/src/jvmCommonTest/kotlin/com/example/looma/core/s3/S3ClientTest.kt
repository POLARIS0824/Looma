package com.example.looma.core.s3

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.readAvailable
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.CopyOption
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class S3ClientTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val validConfig = S3EndpointConfig(
        endpoint = "https://s3.example.com",
        region = "us-east-1",
        bucket = "notes",
        accessKey = "AKIAEXAMPLE",
        secretKey = "secret-key",
        pathStyle = true,
    )

    private fun clientWith(handler: suspend MockRequestHandleScope.(HttpRequestData) -> io.ktor.client.request.HttpResponseData): S3Client {
        val engine = MockEngine { request -> handler(request) }
        val http = HttpClient(engine) {
            expectSuccess = false
            followRedirects = false
        }
        return S3Client(http)
    }

    @Test
    fun errorKindIsTransientMatchesExpectedSubset() {
        val transient = setOf(S3ErrorKind.Network, S3ErrorKind.RateLimited, S3ErrorKind.ServerError)
        for (kind in S3ErrorKind.entries) {
            assertEquals("Unexpected isTransient for $kind", kind in transient, kind.isTransient)
        }
    }

    @Test
    fun testConnectionProbesUploadAndIgnoresDeleteDenial() = runTest {
        val methods = mutableListOf<HttpMethod>()
        val probePaths = mutableListOf<String>()
        val client = clientWith { request ->
            methods += request.method
            when (request.method) {
                HttpMethod.Put -> {
                    probePaths += request.url.encodedPath
                    respond(
                        content = "",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ETag to listOf("\"etag-1\"")),
                    )
                }
                HttpMethod.Delete -> respond(content = "", status = HttpStatusCode.NoContent)
                else -> error("Unexpected method ${request.method}")
            }
        }

        client.testConnection(validConfig, prefix = "vault/")
        assertEquals(listOf(HttpMethod.Put, HttpMethod.Delete), methods)
        assertEquals(listOf("/notes/vault/.looma-connection-probe"), probePaths)

        try {
            client.testConnection(validConfig.copy(bucket = ""), prefix = "")
            fail("Expected InvalidConfig")
        } catch (e: S3Exception) {
            assertEquals(S3ErrorKind.InvalidConfig, e.kind)
        }
        assertEquals(2, methods.size)

        val uploadOnlyClient = clientWith { request ->
            if (request.method == HttpMethod.Put) {
                respond(
                    content = "",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ETag to listOf("\"etag-1\"")),
                )
            } else {
                respond(
                    content = "<Error><Code>AccessDenied</Code></Error>",
                    status = HttpStatusCode.Forbidden,
                )
            }
        }
        uploadOnlyClient.testConnection(validConfig, prefix = "")

        val deniedClient = clientWith {
            respond(
                content = "<Error><Code>AccessDenied</Code></Error>",
                status = HttpStatusCode.Forbidden,
            )
        }
        try {
            deniedClient.testConnection(validConfig, prefix = "")
            fail("Expected AuthFailed")
        } catch (e: S3Exception) {
            assertEquals(S3ErrorKind.AuthFailed, e.kind)
        }
    }

    @Test
    fun testListAccessRequestsListObjectsV2WithMaxKeysOneAndMapsErrors() = runTest {
        val capturedMethods = mutableListOf<HttpMethod>()
        val capturedListType = mutableListOf<String?>()
        val capturedMaxKeys = mutableListOf<String?>()
        val capturedPrefix = mutableListOf<String?>()
        val okClient = clientWith { request ->
            capturedMethods += request.method
            capturedListType += request.url.parameters["list-type"]
            capturedMaxKeys += request.url.parameters["max-keys"]
            capturedPrefix += request.url.parameters["prefix"]
            respond(
                content = "<ListBucketResult><IsTruncated>false</IsTruncated></ListBucketResult>",
                status = HttpStatusCode.OK,
            )
        }

        okClient.testListAccess(validConfig, prefix = "vault/")
        assertEquals(listOf(HttpMethod.Get), capturedMethods)
        assertEquals(listOf("2"), capturedListType)
        assertEquals(listOf("1"), capturedMaxKeys)
        assertEquals(listOf("vault/"), capturedPrefix)

        val authDeniedClient = clientWith {
            respond(
                content = "<Error><Code>AccessDenied</Code></Error>",
                status = HttpStatusCode.Forbidden,
            )
        }
        try {
            authDeniedClient.testListAccess(validConfig, prefix = "vault/")
            fail("Expected AuthFailed")
        } catch (e: S3Exception) {
            assertEquals(S3ErrorKind.AuthFailed, e.kind)
        }

        val missingBucketClient = clientWith {
            respond(
                content = "<Error><Code>NoSuchBucket</Code></Error>",
                status = HttpStatusCode.NotFound,
            )
        }
        try {
            missingBucketClient.testListAccess(validConfig, prefix = "vault/")
            fail("Expected BucketNotFound")
        } catch (e: S3Exception) {
            assertEquals(S3ErrorKind.BucketNotFound, e.kind)
        }
    }

    @Test
    fun listAllObjectsPaginatesAcrossPagesAndRejectsBrokenContinuation() = runTest {
        val seenTokens = mutableListOf<String?>()
        val client = clientWith { request ->
            val token = request.url.parameters["continuation-token"]
            seenTokens += token
            if (token == null) {
                respond(
                    content = """
                        <ListBucketResult>
                          <IsTruncated>true</IsTruncated>
                          <NextContinuationToken>page+2/=</NextContinuationToken>
                          <Contents><Key>a.md</Key><ETag>"e1"</ETag><Size>10</Size><LastModified>2026-05-10T00:00:00Z</LastModified></Contents>
                        </ListBucketResult>
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                )
            } else {
                respond(
                    content = """
                        <ListBucketResult>
                          <IsTruncated>false</IsTruncated>
                          <Contents><Key>b.md</Key><ETag>"e2"</ETag><Size>20</Size><LastModified>2026-05-10T00:01:00Z</LastModified></Contents>
                        </ListBucketResult>
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                )
            }
        }

        val objects = client.listAllObjects(validConfig, prefix = "notes/")
        assertEquals(listOf(null, "page+2/="), seenTokens)
        assertEquals(listOf("a.md", "b.md"), objects.map { it.key })

        val stuckClient = clientWith {
            respond(
                content = "<ListBucketResult><IsTruncated>true</IsTruncated></ListBucketResult>",
                status = HttpStatusCode.OK,
            )
        }
        try {
            stuckClient.listAllObjects(validConfig, prefix = "")
            fail("Expected InvalidResponse when truncated without token")
        } catch (e: S3Exception) {
            assertEquals(S3ErrorKind.InvalidResponse, e.kind)
        }
    }

    @Test
    fun headObjectParsesMetadataAndReturnsNullOn404() = runTest {
        val client = clientWith { request ->
            if (request.url.encodedPath.endsWith("/found.md")) {
                respond(
                    content = "",
                    status = HttpStatusCode.OK,
                    headers = headersOf(
                        HttpHeaders.ETag to listOf("\"etag-1\""),
                        HttpHeaders.ContentLength to listOf("128"),
                        HttpHeaders.LastModified to listOf("Sun, 10 May 2026 08:00:00 GMT"),
                    ),
                )
            } else {
                respond(content = "", status = HttpStatusCode.NotFound)
            }
        }

        val head = client.headObject(validConfig, "found.md")
        assertNotNull(head)
        assertEquals("found.md", head?.objectKey)
        assertEquals("etag-1", head?.etag)
        assertEquals(128L, head?.sizeBytes)
        assertTrue((head?.lastModifiedMillis ?: 0L) > 0L)

        assertNull(client.headObject(validConfig, "missing.md"))
    }

    @Test
    fun downloadToFileWritesContentChecksLimitsAndCleansUpTempFiles() = runTest {
        val payload = "hello from s3".toByteArray(Charsets.UTF_8)
        var capturedIfMatch: String? = null
        val client = clientWith { request ->
            capturedIfMatch = request.headers[HttpHeaders.IfMatch]
            respond(
                content = payload,
                status = HttpStatusCode.OK,
                headers = headersOf(
                    HttpHeaders.ETag to listOf("\"dl-etag\""),
                    HttpHeaders.ContentLength to listOf(payload.size.toString()),
                ),
            )
        }

        val dest = File(tempFolder.root, "nested/note.md")
        val result = client.downloadToFile(
            config = validConfig,
            objectKey = "nested/note.md",
            destinationFile = dest,
            maxBytes = 1024,
            expectedEtag = "dl-etag",
        )
        assertEquals("\"dl-etag\"", capturedIfMatch)
        assertEquals("hello from s3", dest.readText())
        assertEquals("dl-etag", result.etag)
        assertEquals(payload.size.toLong(), result.sizeBytes)
        assertEquals(S3RequestSigner.sha256Hex(payload), result.sha256)

        val tooLargeDest = File(tempFolder.root, "large/big.md")
        try {
            client.downloadToFile(
                config = validConfig,
                objectKey = "nested/note.md",
                destinationFile = tooLargeDest,
                maxBytes = 4,
            )
            fail("Expected FileTooLarge")
        } catch (e: S3Exception) {
            assertEquals(S3ErrorKind.FileTooLarge, e.kind)
        }
        assertFalse(tooLargeDest.exists())
        assertTrue(tooLargeDest.parentFile?.listFiles().orEmpty().none { it.name.startsWith(".looma-dl-") })
    }

    @Test
    fun uploadFileAndUploadBytesSendConditionHeadersFallbackToHeadAndEnforceMaxBytes() = runTest {
        val file = tempFolder.newFile("sample.md").apply { writeText("upload-body") }
        val seenMethods = mutableListOf<HttpMethod>()
        val seenHeaders = mutableMapOf<String, String?>()

        val client = clientWith { request ->
            seenMethods += request.method
            if (request.method == HttpMethod.Put) {
                seenHeaders["If-None-Match"] = request.headers[HttpHeaders.IfNoneMatch]
                seenHeaders["If-Match"] = request.headers[HttpHeaders.IfMatch]
                seenHeaders["x-amz-meta-mtime"] = request.headers["x-amz-meta-mtime"]
                seenHeaders["x-extra"] = request.headers["x-extra"]
                assertEquals("upload-body", request.body.toByteArray().toString(Charsets.UTF_8))
                respond(content = "", status = HttpStatusCode.OK)
            } else {
                respond(
                    content = "",
                    status = HttpStatusCode.OK,
                    headers = headersOf(
                        HttpHeaders.ETag to listOf("\"head-etag\""),
                        HttpHeaders.ContentLength to listOf(file.length().toString()),
                    ),
                )
            }
        }

        val putResult = client.uploadFile(
            config = validConfig,
            objectKey = "sample.md",
            file = file,
            contentType = ContentType.Text.Plain.toString(),
            maxBytes = 1024,
            condition = S3PutCondition.IfNotExists,
            mtimeMillis = 1_700_000_000_500L,
        )
        assertEquals(listOf(HttpMethod.Put, HttpMethod.Head), seenMethods)
        assertEquals("*", seenHeaders["If-None-Match"])
        assertEquals("1700000000.500", seenHeaders["x-amz-meta-mtime"])
        assertEquals("head-etag", putResult.etag)
        assertEquals(S3RequestSigner.sha256Hex("upload-body".toByteArray()), putResult.sha256)

        try {
            client.uploadFile(
                config = validConfig,
                objectKey = "sample.md",
                file = file,
                contentType = ContentType.Text.Plain.toString(),
                maxBytes = 4,
            )
            fail("Expected FileTooLarge")
        } catch (e: S3Exception) {
            assertEquals(S3ErrorKind.FileTooLarge, e.kind)
            assertEquals("File exceeds max size (4 bytes)", e.message)
        }

        val bytesResult = client.uploadBytes(
            config = validConfig,
            objectKey = "sample.md",
            bytes = "upload-body".toByteArray(),
            contentType = ContentType.Text.Plain.toString(),
            condition = S3PutCondition.IfMatch("old-etag"),
            extraHeaders = mapOf("x-extra" to "val"),
        )
        assertEquals("\"old-etag\"", seenHeaders["If-Match"])
        assertEquals("val", seenHeaders["x-extra"])
        assertEquals("head-etag", bytesResult.etag)
    }

    @Test
    fun deleteObjectChecksExpectedEtagBeforeDeleting() = runTest {
        val methods = mutableListOf<HttpMethod>()
        val client = clientWith { request ->
            methods += request.method
            when (request.method) {
                HttpMethod.Head -> respond(
                    content = "",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ETag to listOf("\"etag-match\"")),
                )
                HttpMethod.Delete -> respond(content = "", status = HttpStatusCode.NoContent)
                else -> error("Unexpected method ${request.method}")
            }
        }

        try {
            client.deleteObject(validConfig, "doc.md", expectedEtag = "etag-other")
            fail("Expected PreconditionFailed")
        } catch (e: S3Exception) {
            assertEquals(S3ErrorKind.PreconditionFailed, e.kind)
        }
        assertEquals(listOf(HttpMethod.Head), methods)

        methods.clear()
        client.deleteObject(validConfig, "doc.md", expectedEtag = "ETAG-MATCH")
        assertEquals(listOf(HttpMethod.Head, HttpMethod.Delete), methods)

        methods.clear()
        client.deleteObject(validConfig, "doc.md", expectedEtag = null)
        assertEquals(listOf(HttpMethod.Delete), methods)
    }

    @Test
    fun errorMappingCoversS3CodesNetworkFailuresAndPreservesCancellation() = runTest {
        val cases = listOf(
            Triple(HttpStatusCode.NotFound, "<Error><Code>NoSuchBucket</Code></Error>", S3ErrorKind.BucketNotFound),
            Triple(HttpStatusCode.Forbidden, "<Error><Code>RequestTimeTooSkewed</Code></Error>", S3ErrorKind.ClockSkew),
            Triple(HttpStatusCode.Forbidden, "<Error><Code>AccessDenied</Code></Error>", S3ErrorKind.AuthFailed),
            Triple(HttpStatusCode.NotFound, "<Error><Code>NoSuchKey</Code></Error>", S3ErrorKind.NotFound),
            Triple(HttpStatusCode.PreconditionFailed, "", S3ErrorKind.PreconditionFailed),
            Triple(HttpStatusCode.PayloadTooLarge, "", S3ErrorKind.FileTooLarge),
            Triple(HttpStatusCode.TooManyRequests, "", S3ErrorKind.RateLimited),
            Triple(HttpStatusCode.InternalServerError, "", S3ErrorKind.ServerError),
            Triple(HttpStatusCode.BadRequest, "", S3ErrorKind.ClientError),
        )

        for ((status, body, expectedKind) in cases) {
            val client = clientWith { respond(content = body, status = status) }
            try {
                client.testConnection(validConfig, prefix = "")
                fail("Expected S3Exception($expectedKind) for $status")
            } catch (e: S3Exception) {
                assertEquals("Wrong kind for $status / $body", expectedKind, e.kind)
            }
        }

        val networkClient = clientWith { throw IOException("connection reset") }
        try {
            networkClient.testConnection(validConfig, prefix = "")
            fail("Expected Network")
        } catch (e: S3Exception) {
            assertEquals(S3ErrorKind.Network, e.kind)
        }

        val cancelClient = clientWith { throw CancellationException("cancelled") }
        try {
            cancelClient.testConnection(validConfig, prefix = "")
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
        }
    }

    @Test
    fun listAllObjectsHandlesEmptyBucketAndPropagatesMidPaginationFailure() = runTest {
        val emptyClient = clientWith {
            respond(
                content = "<ListBucketResult><IsTruncated>false</IsTruncated></ListBucketResult>",
                status = HttpStatusCode.OK,
            )
        }
        assertTrue(emptyClient.listAllObjects(validConfig, prefix = "empty/").isEmpty())

        val partialFailClient = clientWith { request ->
            if (request.url.parameters["continuation-token"] == null) {
                respond(
                    content = """
                        <ListBucketResult>
                          <IsTruncated>true</IsTruncated>
                          <NextContinuationToken>tok-2</NextContinuationToken>
                          <Contents><Key>a.md</Key><ETag>"e1"</ETag><Size>1</Size><LastModified>2026-05-10T00:00:00Z</LastModified></Contents>
                        </ListBucketResult>
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                )
            } else {
                respond(content = "", status = HttpStatusCode.InternalServerError)
            }
        }
        try {
            partialFailClient.listAllObjects(validConfig, prefix = "")
            fail("Expected ServerError on second page")
        } catch (e: S3Exception) {
            assertEquals(S3ErrorKind.ServerError, e.kind)
        }
    }

    @Test
    fun headObjectHandlesMissingHeadersAndThrowsMappedErrorOnNon404Failure() = runTest {
        val minimalHeadClient = clientWith {
            respond(content = "", status = HttpStatusCode.OK)
        }
        val head = minimalHeadClient.headObject(validConfig, "bare.md")
        assertNotNull(head)
        assertEquals("bare.md", head?.objectKey)
        assertEquals("", head?.etag)
        assertEquals(0L, head?.sizeBytes)
        assertEquals(0L, head?.lastModifiedMillis)

        val forbiddenClient = clientWith {
            respond(
                content = "<Error><Code>AccessDenied</Code></Error>",
                status = HttpStatusCode.Forbidden,
            )
        }
        try {
            forbiddenClient.headObject(validConfig, "secret.md")
            fail("Expected AuthFailed")
        } catch (e: S3Exception) {
            assertEquals(S3ErrorKind.AuthFailed, e.kind)
        }
    }

    @Test
    fun downloadToFileEnforcesMaxBytesWithoutContentLengthAndPreservesExistingFileOnFailure() = runTest {
        val dest = File(tempFolder.root, "existing/note.md").apply {
            parentFile?.mkdirs()
            writeText("keep-existing-content")
        }
        val client = clientWith {
            respond(
                content = "payload-longer-than-limit".toByteArray(),
                status = HttpStatusCode.OK,
                // Omit Content-Length to exercise streaming byte limit
            )
        }
        try {
            client.downloadToFile(
                config = validConfig,
                objectKey = "existing/note.md",
                destinationFile = dest,
                maxBytes = 5,
            )
            fail("Expected FileTooLarge")
        } catch (e: S3Exception) {
            assertEquals(S3ErrorKind.FileTooLarge, e.kind)
        }
        assertEquals("keep-existing-content", dest.readText())
        assertTrue(dest.parentFile?.listFiles().orEmpty().none { it.name.startsWith(".looma-dl-") })
    }

    @Test
    fun uploadSkipsHeadWhenPutReturnsEtagHandlesEmptyBytesAndRejectsMissingFile() = runTest {
        val seenMethods = mutableListOf<HttpMethod>()
        val client = clientWith { request ->
            seenMethods += request.method
            respond(
                content = "",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ETag to listOf("\"direct-put-etag\"")),
            )
        }

        val result = client.uploadBytes(
            config = validConfig,
            objectKey = "empty.md",
            bytes = ByteArray(0),
            contentType = ContentType.Text.Plain.toString(),
        )
        assertEquals(listOf(HttpMethod.Put), seenMethods)
        assertEquals("direct-put-etag", result.etag)
        assertEquals(0L, result.sizeBytes)
        assertEquals(S3RequestSigner.EMPTY_PAYLOAD_SHA256, result.sha256)

        val missingFile = File(tempFolder.root, "does-not-exist.md")
        try {
            client.uploadFile(
                config = validConfig,
                objectKey = "missing.md",
                file = missingFile,
                contentType = ContentType.Text.Plain.toString(),
                maxBytes = 1024,
            )
            fail("Expected IOException/S3Exception for missing file")
        } catch (_: IOException) {
        }

        val preconditionClient = clientWith {
            respond(content = "", status = HttpStatusCode.PreconditionFailed)
        }
        try {
            preconditionClient.uploadBytes(
                config = validConfig,
                objectKey = "conflict.md",
                bytes = "data".toByteArray(),
                contentType = ContentType.Text.Plain.toString(),
                condition = S3PutCondition.IfMatch("stale-etag"),
            )
            fail("Expected PreconditionFailed")
        } catch (e: S3Exception) {
            assertEquals(S3ErrorKind.PreconditionFailed, e.kind)
        }
    }

    @Test
    fun deleteObjectSupports200OkAndMapsErrorResponses() = runTest {
        val okClient = clientWith {
            respond(content = "", status = HttpStatusCode.OK)
        }
        okClient.deleteObject(validConfig, "doc.md")

        val forbiddenClient = clientWith {
            respond(content = "<Error><Code>AccessDenied</Code></Error>", status = HttpStatusCode.Forbidden)
        }
        try {
            forbiddenClient.deleteObject(validConfig, "doc.md")
            fail("Expected AuthFailed")
        } catch (e: S3Exception) {
            assertEquals(S3ErrorKind.AuthFailed, e.kind)
        }
    }

    @Test
    fun headObjectSendsIdentityAcceptEncodingAndStripsWeakEtagPrefix() = runTest {
        val capturedAcceptEncoding = mutableListOf<String?>()
        val client = clientWith { request ->
            capturedAcceptEncoding += request.headers[HttpHeaders.AcceptEncoding]
            val etagHeader = when {
                request.url.encodedPath.endsWith("/upper.md") -> "W/\"abc123\""
                request.url.encodedPath.endsWith("/lower.md") -> "w/\"abc123\""
                else -> error("Unexpected path ${request.url.encodedPath}")
            }
            respond(
                content = "",
                status = HttpStatusCode.OK,
                headers = headersOf(
                    HttpHeaders.ETag to listOf(etagHeader),
                    HttpHeaders.ContentLength to listOf("64"),
                ),
            )
        }

        val upper = client.headObject(validConfig, "upper.md")
        val lower = client.headObject(validConfig, "lower.md")

        assertEquals(listOf("identity", "identity"), capturedAcceptEncoding)
        assertEquals("abc123", upper?.etag)
        assertEquals("abc123", lower?.etag)
    }

    @Test
    fun deleteObjectWithExpectedEtagAcceptsMatchingWeakEtagAndSendsIdentityHeader() = runTest {
        val capturedRequests = mutableListOf<Pair<HttpMethod, String?>>()
        val client = clientWith { request ->
            capturedRequests += request.method to request.headers[HttpHeaders.AcceptEncoding]
            when (request.method) {
                HttpMethod.Head -> respond(
                    content = "",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ETag to listOf("W/\"abc123\"")),
                )
                HttpMethod.Delete -> respond(content = "", status = HttpStatusCode.NoContent)
                else -> error("Unexpected method ${request.method}")
            }
        }

        client.deleteObject(validConfig, "doc.md", expectedEtag = "abc123")
        assertEquals(
            listOf(HttpMethod.Head to "identity", HttpMethod.Delete to "identity"),
            capturedRequests,
        )
    }

    @Test
    fun deleteObjectRejectsBlankOrWeakEmptyExpectedEtagWithoutDeleting() = runTest {
        val methods = mutableListOf<HttpMethod>()
        val client = clientWith { request ->
            methods += request.method
            when (request.method) {
                HttpMethod.Head -> respond(
                    content = "",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ETag to listOf("\"\"")),
                )
                HttpMethod.Delete -> respond(content = "", status = HttpStatusCode.NoContent)
                else -> error("Unexpected method ${request.method}")
            }
        }

        for (invalidExpectedEtag in listOf("", "W/\"\"", "w/\"\"", "   ")) {
            methods.clear()
            try {
                client.deleteObject(validConfig, "doc.md", expectedEtag = invalidExpectedEtag)
                fail("Expected PreconditionFailed for expectedEtag=$invalidExpectedEtag")
            } catch (e: S3Exception) {
                assertEquals(S3ErrorKind.PreconditionFailed, e.kind)
            }
            assertEquals(listOf(HttpMethod.Head), methods)
        }
    }

    @Test
    fun deleteObjectRejectsMismatchedWeakEtagWithoutDeleting() = runTest {
        val methods = mutableListOf<HttpMethod>()
        val client = clientWith { request ->
            methods += request.method
            when (request.method) {
                HttpMethod.Head -> respond(
                    content = "",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ETag to listOf("W/\"other\"")),
                )
                HttpMethod.Delete -> respond(content = "", status = HttpStatusCode.NoContent)
                else -> error("Unexpected method ${request.method}")
            }
        }

        try {
            client.deleteObject(validConfig, "doc.md", expectedEtag = "abc123")
            fail("Expected PreconditionFailed")
        } catch (e: S3Exception) {
            assertEquals(S3ErrorKind.PreconditionFailed, e.kind)
        }
        assertEquals(listOf(HttpMethod.Head), methods)
    }

    @Test
    fun downloadToFileRetriesTransientAccessDeniedAndFallsBackOnAtomicMoveNotSupported() = runTest {
        val payload = "retried-download-payload".toByteArray(Charsets.UTF_8)
        val dest = File(tempFolder.root, "retry/note.md").apply {
            parentFile?.mkdirs()
            writeText("old-content")
        }
        val sleeps = mutableListOf<Long>()
        val seenOptions = mutableListOf<List<CopyOption>>()
        var attempts = 0
        val client = clientWith {
            respond(
                content = payload,
                status = HttpStatusCode.OK,
                headers = headersOf(
                    HttpHeaders.ETag to listOf("\"retry-etag\""),
                    HttpHeaders.ContentLength to listOf(payload.size.toString()),
                ),
            )
        }.apply {
            retrySleeper = { sleeps += it }
            fileMover = { s, t, opts ->
                seenOptions += opts.toList()
                attempts++
                when (attempts) {
                    1, 2 -> throw AccessDeniedException(s.toString(), t.toString(), "locked")
                    3 -> {
                        assertTrue(StandardCopyOption.ATOMIC_MOVE in opts)
                        throw AtomicMoveNotSupportedException(s.toString(), t.toString(), "unsupported")
                    }
                    else -> Files.move(s, t, *opts)
                }
            }
        }

        val result = client.downloadToFile(
            config = validConfig,
            objectKey = "retry/note.md",
            destinationFile = dest,
            maxBytes = 1024,
        )

        assertEquals(4, attempts)
        assertEquals(listOf(20L, 40L), sleeps)
        assertEquals(listOf(StandardCopyOption.REPLACE_EXISTING), seenOptions.last())
        assertEquals("retried-download-payload", dest.readText())
        assertEquals("retry-etag", result.etag)
        assertEquals(S3RequestSigner.sha256Hex(payload), result.sha256)
        assertTrue(dest.parentFile?.listFiles().orEmpty().none { it.name.startsWith(".looma-dl-") })
    }

    @Test
    fun downloadToFileDeletesTempFileWhenAccessDeniedRetriesExhaust() = runTest {
        val payload = "locked-payload".toByteArray(Charsets.UTF_8)
        val dest = File(tempFolder.root, "exhausted/note.md").apply {
            parentFile?.mkdirs()
            writeText("preserve-existing")
        }
        val sleeps = mutableListOf<Long>()
        var attempts = 0
        val client = clientWith {
            respond(
                content = payload,
                status = HttpStatusCode.OK,
                headers = headersOf(
                    HttpHeaders.ETag to listOf("\"etag-lock\""),
                    HttpHeaders.ContentLength to listOf(payload.size.toString()),
                ),
            )
        }.apply {
            retrySleeper = { sleeps += it }
            fileMover = { s, t, _ ->
                attempts++
                throw AccessDeniedException(s.toString(), t.toString(), "persistent lock")
            }
        }

        try {
            client.downloadToFile(
                config = validConfig,
                objectKey = "exhausted/note.md",
                destinationFile = dest,
                maxBytes = 1024,
            )
            fail("Expected S3Exception wrapping AccessDeniedException")
        } catch (e: S3Exception) {
            assertEquals(S3ErrorKind.Network, e.kind)
            assertTrue(e.cause is AccessDeniedException)
        }

        assertEquals(5, attempts)
        assertEquals(listOf(20L, 40L, 80L, 160L), sleeps)
        assertEquals("preserve-existing", dest.readText())
        assertTrue(dest.parentFile?.listFiles().orEmpty().none { it.name.startsWith(".looma-dl-") })
    }

    @Test
    fun uploadFileWithPrecomputedSha256SkipsPrepareFileUploadAndReadsOnceForSmallAndLargeFiles() = runTest {
        val smallBytes = "small-precomputed-payload".toByteArray(Charsets.UTF_8)
        val smallFile = tempFolder.newFile("small.md").apply { writeBytes(smallBytes) }
        val largeBytes = ByteArray(320 * 1024) { (it % 251).toByte() }
        val largeFile = tempFolder.newFile("large.bin").apply { writeBytes(largeBytes) }

        val sentinelSmallSha = "a".repeat(64)
        val sentinelLargeSha = "b".repeat(64)
        val capturedShaHeaders = mutableListOf<String?>()
        val capturedBodies = mutableListOf<ByteArray>()
        var fileOpenCount = 0

        val client = clientWith { request ->
            capturedShaHeaders += request.headers["x-amz-content-sha256"]
            capturedBodies += request.body.toByteArray()
            respond(
                content = "",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ETag to listOf("\"etag-ok\"")),
            )
        }.apply {
            fileInputOpener = { file ->
                fileOpenCount++
                FileInputStream(file)
            }
        }

        val smallResult = client.uploadFile(
            config = validConfig,
            objectKey = "small.md",
            file = smallFile,
            contentType = ContentType.Text.Plain.toString(),
            maxBytes = 1024 * 1024,
            precomputedSha256 = sentinelSmallSha,
            expectedSizeBytes = smallBytes.size.toLong(),
        )
        assertEquals(1, fileOpenCount)
        assertEquals(sentinelSmallSha, smallResult.sha256)
        assertEquals(smallBytes.size.toLong(), smallResult.sizeBytes)
        assertEquals(sentinelSmallSha, capturedShaHeaders[0])
        assertTrue(smallBytes.contentEquals(capturedBodies[0]))

        fileOpenCount = 0
        val largeResult = client.uploadFile(
            config = validConfig,
            objectKey = "large.bin",
            file = largeFile,
            contentType = ContentType.Application.OctetStream.toString(),
            maxBytes = 1024 * 1024,
            precomputedSha256 = sentinelLargeSha,
            expectedSizeBytes = largeBytes.size.toLong(),
        )
        assertEquals(1, fileOpenCount)
        assertEquals(sentinelLargeSha, largeResult.sha256)
        assertEquals(largeBytes.size.toLong(), largeResult.sizeBytes)
        assertEquals(sentinelLargeSha, capturedShaHeaders[1])
        assertTrue(largeBytes.contentEquals(capturedBodies[1]))

        fileOpenCount = 0
        val unoptimizedLargeResult = client.uploadFile(
            config = validConfig,
            objectKey = "large-unoptimized.bin",
            file = largeFile,
            contentType = ContentType.Application.OctetStream.toString(),
            maxBytes = 1024 * 1024,
        )
        assertEquals(2, fileOpenCount)
        assertEquals(S3RequestSigner.sha256Hex(largeBytes), unoptimizedLargeResult.sha256)
    }

    @Test
    fun uploadFileWithPrecomputedSha256EnforcesMaxBytesAndDetectsFileSizeDrift() = runTest {
        val smallBytes = "0123456789".toByteArray(Charsets.UTF_8)
        val smallFile = tempFolder.newFile("drift-small.md").apply { writeBytes(smallBytes) }
        val largeBytes = ByteArray(300 * 1024) { (it % 199).toByte() }
        val largeFile = tempFolder.newFile("drift-large.bin").apply { writeBytes(largeBytes) }
        val shaSmall = S3RequestSigner.sha256Hex(smallBytes)
        val shaLarge = S3RequestSigner.sha256Hex(largeBytes)

        var httpCalls = 0
        val client = clientWith { request ->
            httpCalls++
            when (val body = request.body) {
                is OutgoingContent.WriteChannelContent -> {
                    val channel = ByteChannel(autoFlush = true)
                    coroutineScope {
                        val reader = launch {
                            val buf = ByteArray(8192)
                            while (!channel.isClosedForRead) {
                                if (channel.readAvailable(buf) < 0) break
                            }
                        }
                        try {
                            body.writeTo(channel)
                            channel.flushAndClose()
                        } finally {
                            reader.cancel()
                        }
                    }
                }
                else -> body.toByteArray()
            }
            respond(
                content = "",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ETag to listOf("\"etag-drift\"")),
            )
        }

        try {
            client.uploadFile(
                config = validConfig,
                objectKey = "drift-small.md",
                file = smallFile,
                contentType = ContentType.Text.Plain.toString(),
                maxBytes = 5,
                precomputedSha256 = shaSmall,
                expectedSizeBytes = smallBytes.size.toLong(),
            )
            fail("Expected FileTooLarge")
        } catch (e: S3Exception) {
            assertEquals(S3ErrorKind.FileTooLarge, e.kind)
        }
        assertEquals(0, httpCalls)

        try {
            client.uploadFile(
                config = validConfig,
                objectKey = "drift-small.md",
                file = smallFile,
                contentType = ContentType.Text.Plain.toString(),
                maxBytes = 1024,
                precomputedSha256 = shaSmall,
                expectedSizeBytes = smallBytes.size.toLong() + 1L,
            )
            fail("Expected IOException for pre-upload size drift")
        } catch (_: IOException) {
        }
        assertEquals(0, httpCalls)

        client.fileInputOpener = { ByteArrayInputStream(smallBytes.copyOf(smallBytes.size - 2)) }
        try {
            client.uploadFile(
                config = validConfig,
                objectKey = "drift-small.md",
                file = smallFile,
                contentType = ContentType.Text.Plain.toString(),
                maxBytes = 1024,
                precomputedSha256 = shaSmall,
                expectedSizeBytes = smallBytes.size.toLong(),
            )
            fail("Expected IOException for shrunk small file")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().contains("shrank"))
        }

        client.fileInputOpener = { ByteArrayInputStream(smallBytes + byteArrayOf(42)) }
        try {
            client.uploadFile(
                config = validConfig,
                objectKey = "drift-small.md",
                file = smallFile,
                contentType = ContentType.Text.Plain.toString(),
                maxBytes = 1024,
                precomputedSha256 = shaSmall,
                expectedSizeBytes = smallBytes.size.toLong(),
            )
            fail("Expected IOException for grown small file")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().contains("grew"))
        }

        client.fileInputOpener = { ByteArrayInputStream(largeBytes.copyOf(largeBytes.size - 16)) }
        try {
            client.uploadFile(
                config = validConfig,
                objectKey = "drift-large.bin",
                file = largeFile,
                contentType = ContentType.Application.OctetStream.toString(),
                maxBytes = 1024 * 1024,
                precomputedSha256 = shaLarge,
                expectedSizeBytes = largeBytes.size.toLong(),
            )
            fail("Expected IOException for shrunk large file")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().contains("shrank"))
        }

        client.fileInputOpener = { ByteArrayInputStream(largeBytes + byteArrayOf(1, 2, 3)) }
        try {
            client.uploadFile(
                config = validConfig,
                objectKey = "drift-large.bin",
                file = largeFile,
                contentType = ContentType.Application.OctetStream.toString(),
                maxBytes = 1024 * 1024,
                precomputedSha256 = shaLarge,
                expectedSizeBytes = largeBytes.size.toLong(),
            )
            fail("Expected IOException for grown large file")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().contains("grew"))
        }
    }
}
