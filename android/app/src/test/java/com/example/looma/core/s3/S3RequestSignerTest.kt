package com.example.looma.core.s3

import java.security.MessageDigest
import java.time.Instant
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class S3RequestSignerTest {
    private fun config(
        endpoint: String = "https://s3.example.com",
        region: String = "us-east-1",
        bucket: String = "notes",
        pathStyle: Boolean = true,
    ) = S3EndpointConfig(
        endpoint = endpoint,
        region = region,
        bucket = bucket,
        accessKey = "AKIAIOSFODNN7EXAMPLE",
        secretKey = "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY",
        pathStyle = pathStyle,
    )

    @Test
    fun parseEndpointNormalizesSchemeDefaultPortsAndRejectsInvalidInput() {
        val implicitHttps = S3RequestSigner.parseEndpoint("S3.Example.COM/base/")
        assertEquals("https", implicitHttps.scheme)
        assertEquals("s3.example.com", implicitHttps.host)
        assertEquals(-1, implicitHttps.effectivePort)
        assertEquals("s3.example.com", implicitHttps.hostHeader)
        assertEquals("/base", implicitHttps.basePath)

        val defaultPort = S3RequestSigner.parseEndpoint("https://s3.example.com:443/")
        assertEquals(-1, defaultPort.effectivePort)
        assertEquals("s3.example.com", defaultPort.hostHeader)

        val customPort = S3RequestSigner.parseEndpoint("http://127.0.0.1:9000/s3/")
        assertEquals("http", customPort.scheme)
        assertEquals("127.0.0.1", customPort.host)
        assertEquals(9000, customPort.effectivePort)
        assertEquals("127.0.0.1:9000", customPort.hostHeader)
        assertEquals("/s3", customPort.basePath)

        for (bad in listOf("", "   ", "ftp://s3.example.com", "https://")) {
            try {
                S3RequestSigner.parseEndpoint(bad)
                fail("Expected IllegalArgumentException for '$bad'")
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    @Test
    fun objectUrlHandlesPathStyleVirtualHostedAndKeyEncoding() {
        assertEquals(
            "https://s3.example.com:9000/base/notes/dir/my%20pic%2B1.png",
            S3RequestSigner.objectUrl(
                config(endpoint = "https://s3.example.com:9000/base", pathStyle = true),
                "/dir/my pic+1.png",
            ),
        )
        assertEquals(
            "https://notes.s3.example.com/dir/pic.png",
            S3RequestSigner.objectUrl(
                config(endpoint = "https://s3.example.com", pathStyle = false),
                "dir/pic.png",
            ),
        )
        assertEquals(
            "https://s3.example.com/notes/dir/raw name+1.png",
            S3RequestSigner.objectUrl(
                config(pathStyle = true),
                "/dir/raw name+1.png",
                encodeKey = false,
            ),
        )
    }

    @Test
    fun signProducesDeterministicSigV4HeadersAndSortedQueryString() {
        val fixedNow = Instant.parse("2026-05-10T12:34:56Z")
        val signed1 = S3RequestSigner.sign(
            config = config(endpoint = "https://s3.example.com", pathStyle = true),
            method = "GET",
            objectKey = "folder/hello world.md",
            queryParameters = mapOf(
                "prefix" to "a/b+c ",
                "list-type" to "2",
            ),
            headers = mapOf(
                "X-Custom-Header" to "  one   two  ",
                "Host" to "ignored.example.com",
            ),
            now = fixedNow,
        )
        val signed2 = S3RequestSigner.sign(
            config = config(endpoint = "https://s3.example.com", pathStyle = true),
            method = "GET",
            objectKey = "folder/hello world.md",
            queryParameters = mapOf(
                "list-type" to "2",
                "prefix" to "a/b+c ",
            ),
            headers = mapOf("x-custom-header" to "one two"),
            now = fixedNow,
        )

        assertEquals("/notes/folder/hello%20world.md", signed1.canonicalUri)
        assertEquals(
            "https://s3.example.com/notes/folder/hello%20world.md?list-type=2&prefix=a%2Fb%2Bc%20",
            signed1.url,
        )
        assertEquals("20260510T123456Z", signed1.headers["x-amz-date"])
        assertEquals(S3RequestSigner.EMPTY_PAYLOAD_SHA256, signed1.headers["x-amz-content-sha256"])

        val auth = signed1.headers["Authorization"].orEmpty()
        assertTrue(auth.startsWith("AWS4-HMAC-SHA256 Credential=AKIAIOSFODNN7EXAMPLE/20260510/us-east-1/s3/aws4_request, "))
        assertTrue(auth.contains("SignedHeaders=host;x-amz-content-sha256;x-amz-date;x-custom-header, "))
        assertTrue(auth.matches(Regex(".*Signature=[0-9a-f]{64}$")))
        assertEquals(auth, signed2.headers["Authorization"])
        assertFalse(signed1.headers.keys.any { it.equals("Host", ignoreCase = true) })
    }

    @Test
    fun signSupportsVirtualHostedStyleAndRejectsMissingConfigFields() {
        val signed = S3RequestSigner.sign(
            config = config(endpoint = "https://s3.example.com", bucket = "MyBucket", pathStyle = false),
            method = "HEAD",
            objectKey = "doc.md",
            now = Instant.parse("2026-05-10T00:00:00Z"),
        )
        assertEquals("MyBucket.s3.example.com", signed.host)
        assertEquals("/doc.md", signed.canonicalUri)
        assertEquals("https://MyBucket.s3.example.com/doc.md", signed.url)

        val invalidConfigs = listOf(
            config(bucket = ""),
            config(region = " "),
            config().copy(accessKey = ""),
            config().copy(secretKey = " "),
        )
        for (bad in invalidConfigs) {
            try {
                S3RequestSigner.sign(bad, "GET")
                fail("Expected IllegalArgumentException")
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    @Test
    fun sha256AndRfc3986EncodingHelpersMatchExpectedOutputs() {
        assertEquals(S3RequestSigner.EMPTY_PAYLOAD_SHA256, S3RequestSigner.sha256Hex(ByteArray(0)))
        assertEquals("a/b%20c/%E4%B8%AD%E6%96%87.md", S3RequestSigner.encodePath("a/b c/中文.md"))
        assertEquals("a%2Fb%20c-._~", S3RequestSigner.encodeSegment("a/b c-._~"))
    }

    @Test
    fun parseEndpointNormalizesDefaultHttpPort() {
        val httpDefault = S3RequestSigner.parseEndpoint("http://s3.example.com:80/base/")
        assertEquals("http", httpDefault.scheme)
        assertEquals("s3.example.com", httpDefault.host)
        assertEquals(-1, httpDefault.effectivePort)
        assertEquals("s3.example.com", httpDefault.hostHeader)
        assertEquals("/base", httpDefault.basePath)
    }

    @Test
    fun signSupportsNonEmptyPayloadUnsignedPayloadBasePathAndBucketRoot() {
        val fixedNow = Instant.parse("2026-05-10T12:34:56Z")
        val payload = "binary-payload".toByteArray()
        val payloadHash = S3RequestSigner.sha256Hex(payload)

        val putSigned = S3RequestSigner.sign(
            config = config(endpoint = "https://s3.example.com:9000/s3", pathStyle = true),
            method = "PUT",
            objectKey = "dir/file.bin",
            headers = mapOf("Content-Type" to "application/octet-stream"),
            payloadSha256 = payloadHash,
            now = fixedNow,
        )
        assertEquals(9000, putSigned.effectivePort)
        assertEquals("/s3/notes/dir/file.bin", putSigned.canonicalUri)
        assertEquals("https://s3.example.com:9000/s3/notes/dir/file.bin", putSigned.url)
        assertEquals(payloadHash, putSigned.headers["x-amz-content-sha256"])

        val unsignedSigned = S3RequestSigner.sign(
            config = config(endpoint = "https://s3.example.com/s3", pathStyle = true),
            method = "GET",
            objectKey = null,
            queryParameters = mapOf("list-type" to "2"),
            payloadSha256 = S3RequestSigner.UNSIGNED_PAYLOAD,
            now = fixedNow,
        )
        assertEquals("/s3/notes", unsignedSigned.canonicalUri)
        assertEquals(S3RequestSigner.UNSIGNED_PAYLOAD, unsignedSigned.headers["x-amz-content-sha256"])

        // Independent AWS SigV4 signature verification for putSigned
        val expectedSignature = computeSigV4Signature(
            secretKey = "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY",
            dateStamp = "20260510",
            amzDate = "20260510T123456Z",
            region = "us-east-1",
            method = "PUT",
            canonicalUri = "/s3/notes/dir/file.bin",
            canonicalQuery = "",
            canonicalHeaders = "content-type:application/octet-stream\nhost:s3.example.com:9000\nx-amz-content-sha256:$payloadHash\nx-amz-date:20260510T123456Z\n",
            signedHeaders = "content-type;host;x-amz-content-sha256;x-amz-date",
            payloadHash = payloadHash,
        )
        val actualAuth = putSigned.headers["Authorization"].orEmpty()
        assertTrue(actualAuth.endsWith("Signature=$expectedSignature"))
    }

    private fun computeSigV4Signature(
        secretKey: String,
        dateStamp: String,
        amzDate: String,
        region: String,
        method: String,
        canonicalUri: String,
        canonicalQuery: String,
        canonicalHeaders: String,
        signedHeaders: String,
        payloadHash: String,
    ): String {
        val canonicalRequest = "$method\n$canonicalUri\n$canonicalQuery\n$canonicalHeaders\n$signedHeaders\n$payloadHash"
        val canonicalRequestHash = MessageDigest.getInstance("SHA-256")
            .digest(canonicalRequest.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val scope = "$dateStamp/$region/s3/aws4_request"
        val stringToSign = "AWS4-HMAC-SHA256\n$amzDate\n$scope\n$canonicalRequestHash"
        val kDate = hmacSha256("AWS4$secretKey".toByteArray(Charsets.UTF_8), dateStamp)
        val kRegion = hmacSha256(kDate, region)
        val kService = hmacSha256(kRegion, "s3")
        val kSigning = hmacSha256(kService, "aws4_request")
        return hmacSha256(kSigning, stringToSign).joinToString("") { "%02x".format(it) }
    }

    private fun hmacSha256(key: ByteArray, data: String): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            doFinal(data.toByteArray(Charsets.UTF_8))
        }
}
