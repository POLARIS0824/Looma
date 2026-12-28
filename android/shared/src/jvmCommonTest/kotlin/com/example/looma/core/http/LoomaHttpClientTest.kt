package com.example.looma.core.http

import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.head
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test

class LoomaHttpClientTest {
    @Test
    fun clientDisablesRedirectsAndNon2xxExceptionsAndReadsResponses() = runBlocking {
        val requestedPaths = CopyOnWriteArrayList<String>()
        val server = ServerSocket(0, 16, InetAddress.getLoopbackAddress())
        val serverThread = Thread {
            repeat(3) {
                server.accept().use { socket ->
                    val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                    val requestLine = reader.readLine().orEmpty()
                    val path = requestLine.split(' ').getOrNull(1).orEmpty()
                    requestedPaths += path
                    while (true) {
                        val header = reader.readLine()
                        if (header.isNullOrEmpty()) break
                    }
                    val response = when (path) {
                        "/redirect" -> "HTTP/1.1 302 Found\r\nLocation: /target\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        "/missing" -> "HTTP/1.1 404 Not Found\r\nContent-Length: 9\r\nConnection: close\r\n\r\nnot found"
                        else -> "HTTP/1.1 200 OK\r\nX-Test: ok\r\nContent-Length: 5\r\nConnection: close\r\n\r\nhello"
                    }
                    socket.getOutputStream().write(response.toByteArray(Charsets.UTF_8))
                    socket.getOutputStream().flush()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        val client = createLoomaHttpClient()
        try {
            val base = "http://127.0.0.1:${server.localPort}"

            val redirect = client.get("$base/redirect")
            assertEquals(HttpStatusCode.Found, redirect.status)
            assertEquals("/target", redirect.headers[HttpHeaders.Location])

            val missing = client.get("$base/missing")
            assertEquals(HttpStatusCode.NotFound, missing.status)
            assertEquals("not found", missing.bodyAsText())

            val ok = client.get("$base/ok")
            assertEquals(HttpStatusCode.OK, ok.status)
            assertEquals("ok", ok.headers["X-Test"])
            assertEquals("hello", ok.bodyAsText())

            assertEquals(listOf("/redirect", "/missing", "/ok"), requestedPaths.toList())
        } finally {
            client.close()
            server.close()
            serverThread.join(2_000)
        }
    }

    @Test
    fun clientSupportsPutHeadDeleteAndBinaryPayloads() = runBlocking {
        val seenRequests = CopyOnWriteArrayList<String>()
        val receivedBody = ByteArray(4)
        val server = ServerSocket(0, 16, InetAddress.getLoopbackAddress())
        val serverThread = Thread {
            repeat(3) {
                server.accept().use { socket ->
                    val input = socket.getInputStream()
                    val headerBuf = StringBuilder()
                    var prev = -1
                    var cur: Int
                    var contentLength = 0
                    while (true) {
                        cur = input.read()
                        if (cur == -1) break
                        headerBuf.append(cur.toChar())
                        if (headerBuf.endsWith("\r\n\r\n")) break
                        prev = cur
                    }
                    val headerLines = headerBuf.toString().split("\r\n")
                    val requestLine = headerLines.firstOrNull().orEmpty()
                    seenRequests += requestLine.substringBeforeLast(' ')
                    for (line in headerLines) {
                        if (line.startsWith("Content-Length:", ignoreCase = true)) {
                            contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                        }
                    }
                    if (contentLength > 0 && contentLength <= receivedBody.size) {
                        var read = 0
                        while (read < contentLength) {
                            val n = input.read(receivedBody, read, contentLength - read)
                            if (n <= 0) break
                            read += n
                        }
                    }
                    val response = when {
                        requestLine.startsWith("PUT ") ->
                            "HTTP/1.1 200 OK\r\nETag: \"bin-1\"\r\nContent-Length: 4\r\nConnection: close\r\n\r\n".toByteArray() +
                                byteArrayOf(1, 2, 3, 4)
                        requestLine.startsWith("HEAD ") ->
                            "HTTP/1.1 200 OK\r\nContent-Length: 42\r\nX-Head: yes\r\nConnection: close\r\n\r\n".toByteArray()
                        else ->
                            "HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".toByteArray()
                    }
                    socket.getOutputStream().write(response)
                    socket.getOutputStream().flush()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        val client = createLoomaHttpClient()
        try {
            val base = "http://127.0.0.1:${server.localPort}"
            val putPayload = byteArrayOf(0x00, 0x7F, 0x10, 0x20)
            val putResponse = client.put("$base/blob") {
                contentType(ContentType.Application.OctetStream)
                setBody(putPayload)
            }
            assertEquals(HttpStatusCode.OK, putResponse.status)
            assertEquals("\"bin-1\"", putResponse.headers[HttpHeaders.ETag])
            assertArrayEquals(putPayload, receivedBody)
            assertArrayEquals(byteArrayOf(1, 2, 3, 4), putResponse.bodyAsBytes())

            val headResponse = client.head("$base/blob")
            assertEquals(HttpStatusCode.OK, headResponse.status)
            assertEquals("yes", headResponse.headers["X-Head"])

            val deleteResponse = client.delete("$base/blob")
            assertEquals(HttpStatusCode.NoContent, deleteResponse.status)

            assertEquals(listOf("PUT /blob", "HEAD /blob", "DELETE /blob"), seenRequests.toList())
        } finally {
            client.close()
            server.close()
            serverThread.join(2_000)
        }
    }

    @Test
    fun clientPropagatesIoExceptionOnConnectionFailure() = runBlocking {
        val closedServer = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        val port = closedServer.localPort
        closedServer.close()

        val client = createLoomaHttpClient()
        try {
            client.get("http://127.0.0.1:$port/unreachable")
            fail("Expected IOException when connecting to closed port")
        } catch (_: IOException) {
        } finally {
            client.close()
        }
    }

    @Test
    fun clientFollowsRedirectsWhenEnabled() = runBlocking {
        val requestedPaths = CopyOnWriteArrayList<String>()
        val server = ServerSocket(0, 16, InetAddress.getLoopbackAddress())
        val serverThread = Thread {
            repeat(2) {
                server.accept().use { socket ->
                    val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                    val requestLine = reader.readLine().orEmpty()
                    val path = requestLine.split(' ').getOrNull(1).orEmpty()
                    requestedPaths += path
                    while (true) {
                        val header = reader.readLine()
                        if (header.isNullOrEmpty()) break
                    }
                    val response = when (path) {
                        "/redirect" -> "HTTP/1.1 302 Found\r\nLocation: /target\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        else -> "HTTP/1.1 200 OK\r\nContent-Length: 7\r\nConnection: close\r\n\r\npayload"
                    }
                    socket.getOutputStream().write(response.toByteArray(Charsets.UTF_8))
                    socket.getOutputStream().flush()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        val client = createLoomaHttpClient(followRedirects = true, readTimeoutSeconds = 30L)
        try {
            val base = "http://127.0.0.1:${server.localPort}"
            val response = client.get("$base/redirect")
            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals("payload", response.bodyAsText())
            assertEquals(listOf("/redirect", "/target"), requestedPaths.toList())
        } finally {
            client.close()
            server.close()
            serverThread.join(2_000)
        }
    }
}
