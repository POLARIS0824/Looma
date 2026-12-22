package com.example.looma.core.s3

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

class S3ConnectionProbeRegressionTest {
    private val config = S3EndpointConfig(
        endpoint = "https://s3.example.com",
        region = "us-east-1",
        bucket = "notes",
        accessKey = "AKIA",
        secretKey = "secret",
        pathStyle = true,
    )

    @Before
    fun requireBugReproOptIn() {
        assumeTrue("set LOOMA_REPRO_BUGS=1 to run bug reproduction tests", System.getenv("LOOMA_REPRO_BUGS") == "1")
    }

    @Test
    fun testConnectionSucceedsWithUploadOnlyCredentials() = runTest {
        val methods = mutableListOf<HttpMethod>()
        val storedObjects: MutableSet<String> = ConcurrentHashMap.newKeySet()
        val accessDeniedXml = "<Error><Code>AccessDenied</Code><Message>Access Denied</Message></Error>"
        val xmlHeaders = headersOf(HttpHeaders.ContentType to listOf("application/xml"))
        val engine = MockEngine { request ->
            methods += request.method
            when (request.method) {
                HttpMethod.Put -> {
                    storedObjects += request.url.encodedPath
                    respond(
                        content = "",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ETag to listOf("\"etag-1\"")),
                    )
                }
                HttpMethod.Delete -> {
                    storedObjects -= request.url.encodedPath
                    respond(
                        content = "",
                        status = HttpStatusCode.NoContent,
                    )
                }
                HttpMethod.Head -> when {
                    request.url.encodedPath in storedObjects -> respond(
                        content = "",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ETag to listOf("\"etag-1\"")),
                    )
                    request.url.encodedPath.startsWith("/notes/") -> respond(
                        content = "",
                        status = HttpStatusCode.NotFound,
                    )
                    else -> respond(
                        content = accessDeniedXml,
                        status = HttpStatusCode.Forbidden,
                        headers = xmlHeaders,
                    )
                }
                else -> respond(
                    content = accessDeniedXml,
                    status = HttpStatusCode.Forbidden,
                    headers = xmlHeaders,
                )
            }
        }
        val client = S3Client(
            HttpClient(engine) {
                expectSuccess = false
                followRedirects = false
            },
        )

        try {
            client.testConnection(config, prefix = "images/")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail("testConnection must work with upload-only credentials but failed: $e")
        }

        assertTrue("Expected testConnection to probe upload access with PUT, saw $methods", methods.contains(HttpMethod.Put))
    }
}
