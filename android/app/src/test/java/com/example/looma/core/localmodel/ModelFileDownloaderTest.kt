package com.example.looma.core.localmodel

import java.io.BufferedReader
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelFileDownloaderTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private data class RecordedRequest(
        val path: String,
        val headers: Map<String, String>,
    )

    private class LocalHttpServer(
        private val handler: (RecordedRequest, java.io.OutputStream) -> Unit,
    ) : AutoCloseable {
        val requests = CopyOnWriteArrayList<RecordedRequest>()
        private val closed = AtomicBoolean(false)
        private val socket = ServerSocket(0, 32, InetAddress.getLoopbackAddress())
        private val worker = Thread {
            while (!closed.get()) {
                val client = try {
                    socket.accept()
                } catch (_: IOException) {
                    break
                }
                client.use { conn ->
                    val reader = BufferedReader(InputStreamReader(conn.getInputStream()))
                    val requestLine = reader.readLine() ?: return@use
                    val path = requestLine.split(' ').getOrNull(1).orEmpty()
                    val headers = linkedMapOf<String, String>()
                    while (true) {
                        val line = reader.readLine()
                        if (line.isNullOrEmpty()) break
                        val sep = line.indexOf(':')
                        if (sep > 0) {
                            headers[line.substring(0, sep).trim().lowercase()] = line.substring(sep + 1).trim()
                        }
                    }
                    val req = RecordedRequest(path, headers)
                    requests += req
                    handler(req, conn.getOutputStream())
                    conn.getOutputStream().flush()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        val baseUrl: String get() = "http://127.0.0.1:${socket.localPort}"

        override fun close() {
            closed.set(true)
            runCatching { socket.close() }
            worker.join(2_000)
        }
    }

    private fun writeResponse(
        out: java.io.OutputStream,
        status: String,
        headers: Map<String, String> = emptyMap(),
        body: ByteArray = ByteArray(0),
    ) {
        val head = buildString {
            append("HTTP/1.1 ").append(status).append("\r\n")
            for ((k, v) in headers) {
                append(k).append(": ").append(v).append("\r\n")
            }
            append("Connection: close\r\n\r\n")
        }
        out.write(head.toByteArray(Charsets.UTF_8))
        if (body.isNotEmpty()) out.write(body)
    }

    @Test
    fun downloadStreamsFullFileAcceptsUppercaseSha256AndSkipsRedownload() = runBlocking {
        val payload = ByteArray(200_000) { (it * 31 % 251).toByte() }
        val digestUpper = sha256(payload).uppercase()
        val downloader = ModelFileDownloader(tempFolder.newFolder("models"))

        LocalHttpServer { req, out ->
            assertEquals("identity", req.headers["accept-encoding"])
            writeResponse(
                out,
                status = "200 OK",
                headers = mapOf("Content-Length" to payload.size.toString()),
                body = payload,
            )
        }.use { server ->
            val spec = ModelFileSpec(
                fileName = "model.litertlm",
                bytes = payload.size.toLong(),
                sha256 = digestUpper,
                url = "${server.baseUrl}/model.litertlm",
            )
            val progress = mutableListOf<Int>()

            downloader.download(spec) { progress += it }

            assertEquals(1, server.requests.size)
            assertTrue(downloader.exists(spec))
            assertEquals(0, downloader.partialProgress(spec))
            assertEquals(100, progress.last())
            assertTrue(progress.zipWithNext().all { (a, b) -> a <= b })
            val opened = downloader.open(spec)
            assertNotNull(opened)
            assertArrayEquals(payload, opened!!.readBytes())
            assertFalse(File(downloader.file(spec).parentFile, "${spec.fileName}.partial").exists())

            val secondProgress = mutableListOf<Int>()
            downloader.download(spec) { secondProgress += it }
            assertEquals(1, server.requests.size)
            assertEquals(listOf(100), secondProgress)
        }
    }

    @Test
    fun downloadResumesWithRange206AndPublishesValidFile() = runBlocking {
        val payload = ByteArray(100_000) { (it * 17 % 251).toByte() }
        val dir = tempFolder.newFolder("resume")
        val downloader = ModelFileDownloader(dir)
        val offset = 40_000
        File(dir, "m.bin.partial").writeBytes(payload.copyOfRange(0, offset))

        LocalHttpServer { req, out ->
            assertEquals("bytes=$offset-", req.headers["range"])
            val tail = payload.copyOfRange(offset, payload.size)
            writeResponse(
                out,
                status = "206 Partial Content",
                headers = mapOf(
                    "Content-Range" to "bytes $offset-${payload.size - 1}/${payload.size}",
                    "Content-Length" to tail.size.toString(),
                ),
                body = tail,
            )
        }.use { server ->
            val spec = ModelFileSpec("m.bin", payload.size.toLong(), sha256(payload), "${server.baseUrl}/m.bin")
            assertEquals(40, downloader.partialProgress(spec))
            val progress = mutableListOf<Int>()

            downloader.download(spec) { progress += it }

            assertEquals(1, server.requests.size)
            assertEquals(40, progress.first())
            assertEquals(100, progress.last())
            assertArrayEquals(payload, downloader.open(spec)!!.readBytes())
        }
    }

    @Test
    fun downloadFollowsRedirectAndHandlesEofThenResumes() = runBlocking {
        val payload = ByteArray(64_000) { (it % 239).toByte() }
        val dir = tempFolder.newFolder("eof")
        val downloader = ModelFileDownloader(dir)
        val attempts = AtomicInteger(0)

        LocalHttpServer { req, out ->
            if (req.path == "/redirect") {
                writeResponse(out, "302 Found", mapOf("Location" to "/actual", "Content-Length" to "0"))
                return@LocalHttpServer
            }
            val attempt = attempts.incrementAndGet()
            if (attempt == 1) {
                val firstHalf = payload.copyOfRange(0, 32_000)
                writeResponse(
                    out,
                    status = "200 OK",
                    headers = emptyMap(),
                    body = firstHalf,
                )
            } else {
                assertEquals("bytes=32000-", req.headers["range"])
                val secondHalf = payload.copyOfRange(32_000, payload.size)
                writeResponse(
                    out,
                    status = "206 Partial Content",
                    headers = mapOf(
                        "Content-Range" to "bytes 32000-${payload.size - 1}/${payload.size}",
                        "Content-Length" to secondHalf.size.toString(),
                    ),
                    body = secondHalf,
                )
            }
        }.use { server ->
            val spec = ModelFileSpec("r.bin", payload.size.toLong(), sha256(payload), "${server.baseUrl}/redirect")
            try {
                downloader.download(spec) {}
                fail("Expected EOFException on truncated stream")
            } catch (_: EOFException) {
            }

            assertFalse(downloader.exists(spec))
            assertEquals(50, downloader.partialProgress(spec))

            downloader.download(spec) {}
            assertTrue(downloader.exists(spec))
            assertArrayEquals(payload, downloader.open(spec)!!.readBytes())
        }
    }

    @Test
    fun downloadFallsBackOn416BadContentRangeOrCorruptPartialAndAvoidsDoubleFullDownloadOn200() = runBlocking {
        val payload = ByteArray(40_000) { (it * 7 % 251).toByte() }
        val goodHash = sha256(payload)

        val dir416 = tempFolder.newFolder("fallback416")
        val downloader416 = ModelFileDownloader(dir416)
        File(dir416, "a.bin.partial").writeBytes(ByteArray(10_000) { 9 })
        LocalHttpServer { req, out ->
            if (req.headers.containsKey("range")) {
                writeResponse(out, "416 Range Not Satisfiable", mapOf("Content-Length" to "0"))
            } else {
                writeResponse(out, "200 OK", mapOf("Content-Length" to payload.size.toString()), payload)
            }
        }.use { server ->
            val spec = ModelFileSpec("a.bin", payload.size.toLong(), goodHash, "${server.baseUrl}/a.bin")
            downloader416.download(spec) {}
            assertEquals(2, server.requests.size)
            assertArrayEquals(payload, downloader416.open(spec)!!.readBytes())
        }

        val dir416Fail = tempFolder.newFolder("fallback416fail")
        val downloader416Fail = ModelFileDownloader(dir416Fail)
        File(dir416Fail, "b.bin.partial").writeBytes(ByteArray(10_000) { 9 })
        LocalHttpServer { req, out ->
            if (req.headers.containsKey("range")) {
                writeResponse(out, "416 Range Not Satisfiable", mapOf("Content-Length" to "0"))
            } else {
                writeResponse(out, "503 Service Unavailable", mapOf("Content-Length" to "0"))
            }
        }.use { server ->
            val spec = ModelFileSpec("b.bin", payload.size.toLong(), goodHash, "${server.baseUrl}/b.bin")
            try {
                downloader416Fail.download(spec) {}
                fail("Expected IOException on 503 fallback")
            } catch (_: IOException) {
            }
            assertEquals(0, downloader416Fail.partialProgress(spec))
        }

        val dir200Bad = tempFolder.newFolder("fallback200bad")
        val downloader200Bad = ModelFileDownloader(dir200Bad)
        File(dir200Bad, "c.bin.partial").writeBytes(ByteArray(5_000) { 1 })
        val wrongPayload = ByteArray(payload.size) { 0x55 }
        LocalHttpServer { _, out ->
            writeResponse(out, "200 OK", mapOf("Content-Length" to wrongPayload.size.toString()), wrongPayload)
        }.use { server ->
            val spec = ModelFileSpec("c.bin", payload.size.toLong(), goodHash, "${server.baseUrl}/c.bin")
            try {
                downloader200Bad.download(spec) {}
                fail("Expected IOException on invalid digest")
            } catch (_: IOException) {
            }
            assertEquals("Should not download full 200 OK payload twice", 1, server.requests.size)
            assertFalse(downloader200Bad.exists(spec))
        }
    }

    @Test
    fun downloadPublishesExistingValidPartialWithoutNetworkAndDeletesOversizedPartial() = runBlocking {
        val payload = ByteArray(16_384) { (it % 199).toByte() }
        val dir = tempFolder.newFolder("preexisting")
        val downloader = ModelFileDownloader(dir)
        File(dir, "ready.bin.partial").writeBytes(payload)

        LocalHttpServer { _, out ->
            writeResponse(out, "200 OK", mapOf("Content-Length" to payload.size.toString()), payload)
        }.use { server ->
            val readySpec = ModelFileSpec("ready.bin", payload.size.toLong(), sha256(payload), "${server.baseUrl}/ready")
            val progress = mutableListOf<Int>()
            downloader.download(readySpec) { progress += it }
            assertEquals(0, server.requests.size)
            assertEquals(listOf(100), progress)
            assertTrue(downloader.exists(readySpec))

            File(dir, "oversized.bin.partial").writeBytes(ByteArray(payload.size + 100))
            val oversizedSpec = ModelFileSpec("oversized.bin", payload.size.toLong(), sha256(payload), "${server.baseUrl}/over")
            downloader.download(oversizedSpec) {}
            assertEquals(1, server.requests.size)
            assertNull(server.requests.single().headers["range"])
            assertTrue(downloader.exists(oversizedSpec))
        }
    }

    @Test
    fun downloadRejectsOversizedBodyWrongContentLengthAndNonIdentityEncoding() = runBlocking {
        val payload = ByteArray(8_192) { 3 }
        val dir = tempFolder.newFolder("badresponses")
        val downloader = ModelFileDownloader(dir)

        LocalHttpServer { req, out ->
            when (req.path) {
                "/oversize" -> writeResponse(out, "200 OK", emptyMap(), ByteArray(payload.size + 512) { 3 })
                "/badlen" -> writeResponse(out, "200 OK", mapOf("Content-Length" to "${payload.size + 1}"), payload)
                "/gzip" -> writeResponse(
                    out,
                    "200 OK",
                    mapOf("Content-Encoding" to "gzip", "Content-Length" to payload.size.toString()),
                    payload,
                )
                else -> writeResponse(out, "404 Not Found", mapOf("Content-Length" to "0"))
            }
        }.use { server ->
            for (path in listOf("/oversize", "/badlen", "/gzip", "/missing")) {
                val spec = ModelFileSpec(
                    fileName = "${path.removePrefix("/")}.bin",
                    bytes = payload.size.toLong(),
                    sha256 = sha256(payload),
                    url = "${server.baseUrl}$path",
                )
                try {
                    downloader.download(spec) {}
                    fail("Expected IOException for $path")
                } catch (_: IOException) {
                }
                assertFalse(downloader.exists(spec))
            }
        }
    }

    @Test
    fun openReverifiesWhenSpecSha256ChangesAndDeletesCorruptFile() = runBlocking {
        val payload1 = ByteArray(4_096) { 1 }
        val payload2 = ByteArray(4_096) { 2 }
        val dir = tempFolder.newFolder("verify")
        val downloader = ModelFileDownloader(dir)

        val spec1 = ModelFileSpec("shared.bin", payload1.size.toLong(), sha256(payload1), "http://127.0.0.1/unused")
        val spec2 = ModelFileSpec("shared.bin", payload2.size.toLong(), sha256(payload2), "http://127.0.0.1/unused")

        downloader.file(spec1).writeBytes(payload1)
        assertNotNull(downloader.open(spec1))

        assertNull(downloader.open(spec2))
        assertFalse(downloader.file(spec1).exists())
    }

    @Test
    fun deleteRemovesPublishedAndPartialFilesAndRejectsInvalidSpecs() = runBlocking {
        val dir = tempFolder.newFolder("delete")
        val downloader = ModelFileDownloader(dir)
        val payload = ByteArray(1024) { 4 }
        val spec = ModelFileSpec("del.bin", payload.size.toLong(), sha256(payload), "http://127.0.0.1/unused")

        downloader.file(spec).writeBytes(payload)
        File(dir, "del.bin.partial").writeBytes(payload.copyOfRange(0, 512))
        assertTrue(downloader.exists(spec))
        assertEquals(50, downloader.partialProgress(spec))

        downloader.delete(spec)
        assertFalse(downloader.exists(spec))
        assertEquals(0, downloader.partialProgress(spec))
        assertFalse(File(dir, "del.bin.partial").exists())

        val badSpecs = listOf(
            ModelFileSpec("", 10, sha256(ByteArray(10)), "http://127.0.0.1/x"),
            ModelFileSpec("../escape.bin", 10, sha256(ByteArray(10)), "http://127.0.0.1/x"),
            ModelFileSpec("sub/file.bin", 10, sha256(ByteArray(10)), "http://127.0.0.1/x"),
            ModelFileSpec("zero.bin", 0, sha256(ByteArray(0)), "http://127.0.0.1/x"),
            ModelFileSpec("neg.bin", -5, sha256(ByteArray(0)), "http://127.0.0.1/x"),
        )
        for (bad in badSpecs) {
            try {
                downloader.download(bad) {}
                fail("Expected IllegalArgumentException for $bad")
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    @Test
    fun concurrentDownloadsSerializeAndCancellationPreservesPartialWithoutPublishing() = runBlocking {
        val payload = ByteArray(128_000) { (it * 13 % 251).toByte() }
        val dir = tempFolder.newFolder("concurrent")
        val downloader = ModelFileDownloader(dir)

        LocalHttpServer { _, out ->
            writeResponse(out, "200 OK", mapOf("Content-Length" to payload.size.toString()), payload)
        }.use { server ->
            val spec = ModelFileSpec("same.bin", payload.size.toLong(), sha256(payload), "${server.baseUrl}/same")
            coroutineScope {
                listOf(
                    async(Dispatchers.Default) { downloader.download(spec) {} },
                    async(Dispatchers.Default) { downloader.download(spec) {} },
                ).awaitAll()
            }
            assertEquals(1, server.requests.size)
            assertArrayEquals(payload, downloader.open(spec)!!.readBytes())
        }

        val startedStreaming = CompletableDeferred<Unit>()
        val allowFinish = CompletableDeferred<Unit>()
        LocalHttpServer { _, out ->
            val head = "HTTP/1.1 200 OK\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n"
            out.write(head.toByteArray(Charsets.UTF_8))
            out.write(payload, 0, 16_384)
            out.flush()
            runBlocking { allowFinish.await() }
        }.use { server ->
            val cancelSpec = ModelFileSpec("cancel.bin", payload.size.toLong(), sha256(payload), "${server.baseUrl}/cancel")
            val job = launch(Dispatchers.Default) {
                downloader.download(cancelSpec) {
                    if (it > 0) startedStreaming.complete(Unit)
                }
            }
            startedStreaming.await()
            job.cancel(CancellationException("user cancelled"))
            allowFinish.complete(Unit)
            job.join()

            assertFalse(downloader.exists(cancelSpec))
            assertTrue(downloader.partialProgress(cancelSpec) > 0)
        }
    }

    @Test
    fun downloadResumesWithCaseInsensitiveContentRangeWithoutRestarting() = runBlocking {
        val payload = ByteArray(100_000) { (it * 19 % 251).toByte() }
        val dir = tempFolder.newFolder("resume-case")
        val downloader = ModelFileDownloader(dir)
        val offset = 40_000
        File(dir, "m.bin.partial").writeBytes(payload.copyOfRange(0, offset))

        LocalHttpServer { req, out ->
            assertEquals("bytes=$offset-", req.headers["range"])
            val tail = payload.copyOfRange(offset, payload.size)
            writeResponse(
                out,
                status = "206 Partial Content",
                headers = mapOf(
                    "Content-Range" to "Bytes $offset-${payload.size - 1}/${payload.size}",
                    "Content-Length" to tail.size.toString(),
                ),
                body = tail,
            )
        }.use { server ->
            val spec = ModelFileSpec("m.bin", payload.size.toLong(), sha256(payload), "${server.baseUrl}/m.bin")
            downloader.download(spec) {}

            assertEquals(1, server.requests.size)
            assertArrayEquals(payload, downloader.open(spec)!!.readBytes())
        }
    }

    @Test
    fun downloadFailsBeforeNetworkWhenStorageIsInsufficient() = runBlocking {
        val payload = ByteArray(16_384) { 5 }
        val dir = tempFolder.newFolder("nostorage")
        val downloader = ModelFileDownloader(dir).apply {
            availableBytesProvider = { payload.size.toLong() - 1 }
        }

        LocalHttpServer { _, out ->
            writeResponse(out, "200 OK", mapOf("Content-Length" to payload.size.toString()), payload)
        }.use { server ->
            val spec = ModelFileSpec("s.bin", payload.size.toLong(), sha256(payload), "${server.baseUrl}/s.bin")
            try {
                downloader.download(spec) {}
                fail("Expected IOException when storage is insufficient")
            } catch (_: IOException) {
            }
            assertEquals(0, server.requests.size)
            assertFalse(downloader.exists(spec))
        }
    }

    @Test
    fun downloadReconnectsWhenConnectionIsTooSlowAndResumesWithRange() = runBlocking {
        val payload = ByteArray(32_768) { (it * 29 % 251).toByte() }
        val dir = tempFolder.newFolder("slow-reconnect")
        val downloader = ModelFileDownloader(dir).apply {
            slowConnectionPolicy = ModelFileDownloader.SlowConnectionPolicy(
                minBytesPerSecond = 1_000_000L,
                windowMs = 60L,
                maxReconnects = 2,
            )
        }
        val attempts = AtomicInteger(0)

        LocalHttpServer { req, out ->
            val attempt = attempts.incrementAndGet()
            if (attempt == 1) {
                val head = "HTTP/1.1 200 OK\r\n" +
                    "Accept-Ranges: bytes\r\n" +
                    "Content-Length: ${payload.size}\r\n" +
                    "Connection: close\r\n\r\n"
                out.write(head.toByteArray(Charsets.UTF_8))
                var sent = 0
                try {
                    while (sent < payload.size) {
                        val chunk = minOf(1024, payload.size - sent)
                        out.write(payload, sent, chunk)
                        out.flush()
                        sent += chunk
                        Thread.sleep(40)
                    }
                } catch (_: IOException) {
                }
            } else {
                val range = req.headers["range"]
                assertNotNull(range)
                val offset = range!!.removePrefix("bytes=").removeSuffix("-").toInt()
                val tail = payload.copyOfRange(offset, payload.size)
                writeResponse(
                    out,
                    status = "206 Partial Content",
                    headers = mapOf(
                        "Content-Range" to "  BYTES   $offset-${payload.size - 1}/${payload.size}  ",
                        "Content-Length" to tail.size.toString(),
                    ),
                    body = tail,
                )
            }
        }.use { server ->
            val spec = ModelFileSpec("slow.bin", payload.size.toLong(), sha256(payload), "${server.baseUrl}/slow.bin")
            downloader.download(spec) {}

            assertEquals(2, server.requests.size)
            assertTrue(downloader.exists(spec))
            assertArrayEquals(payload, downloader.open(spec)!!.readBytes())
        }
    }
}
