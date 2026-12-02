package com.example.looma.core.s3

import java.net.URI
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class SignedS3Request(
    val method: String,
    val scheme: String,
    val host: String,
    val effectivePort: Int,
    val canonicalUri: String,
    val encodedQueryParameters: Map<String, String>,
    val url: String,
    val headers: Map<String, String>,
)

object S3RequestSigner {
    const val EMPTY_PAYLOAD_SHA256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
    const val UNSIGNED_PAYLOAD = "UNSIGNED-PAYLOAD"

    private const val ALGORITHM = "AWS4-HMAC-SHA256"
    private const val HMAC_SHA256 = "HmacSHA256"
    private const val SERVICE = "s3"
    private const val TERMINATOR = "aws4_request"

    private val LOWER_HEX = "0123456789abcdef".toCharArray()
    private val UPPER_HEX = "0123456789ABCDEF".toCharArray()

    private val amzDateFormatter = DateTimeFormatter
        .ofPattern("yyyyMMdd'T'HHmmss'Z'")
        .withZone(ZoneOffset.UTC)

    data class Endpoint(
        val scheme: String,
        val host: String,
        val port: Int,
        val basePath: String,
    ) {
        val effectivePort: Int
            get() = when {
                port <= 0 -> -1
                scheme.equals("https", ignoreCase = true) && port == 443 -> -1
                scheme.equals("http", ignoreCase = true) && port == 80 -> -1
                else -> port
            }

        val hostHeader: String
            get() = if (effectivePort > 0) "$host:$effectivePort" else host
    }

    fun parseEndpoint(raw: String): Endpoint {
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty()) { "the S3 endpoint is empty" }
        val normalized = if ("://" in trimmed) trimmed else "https://$trimmed"
        val uri = URI.create(normalized)
        val scheme = (uri.scheme ?: "https").lowercase(Locale.ROOT)
        require(scheme == "http" || scheme == "https") { "unsupported S3 endpoint scheme: $scheme" }
        val host = requireNotNull(
            uri.host?.takeIf { it.isNotBlank() }?.lowercase(Locale.ROOT),
        ) { "the S3 endpoint has no host" }
        return Endpoint(
            scheme = scheme,
            host = host,
            port = uri.port,
            basePath = uri.path.orEmpty().trimEnd('/'),
        )
    }

    fun objectUrl(
        config: S3EndpointConfig,
        objectKey: String,
        encodeKey: Boolean = true,
    ): String {
        val parsed = parseEndpoint(config.endpoint)
        val bucket = config.bucket.trim()
        require(bucket.isNotEmpty()) { "the S3 bucket is empty" }
        val cleanKey = objectKey.trimStart('/')
        val formattedKey = if (encodeKey) encodePath(cleanKey) else cleanKey
        val encodedBase = if (parsed.basePath.isEmpty()) "" else encodePath(parsed.basePath)
        val encodedBucket = encodeSegment(bucket)
        return if (config.pathStyle) {
            "${parsed.scheme}://${parsed.hostHeader}$encodedBase/$encodedBucket/$formattedKey"
        } else {
            "${parsed.scheme}://$encodedBucket.${parsed.hostHeader}$encodedBase/$formattedKey"
        }
    }

    fun sign(
        config: S3EndpointConfig,
        method: String,
        objectKey: String? = null,
        queryParameters: Map<String, String> = emptyMap(),
        headers: Map<String, String> = emptyMap(),
        payloadSha256: String = EMPTY_PAYLOAD_SHA256,
        now: Instant = Instant.now(),
    ): SignedS3Request {
        val parsed = parseEndpoint(config.endpoint)
        val bucket = config.bucket.trim()
        require(bucket.isNotEmpty()) { "the S3 bucket is empty" }
        val region = config.region.trim()
        require(region.isNotEmpty()) { "the S3 region is empty" }
        val accessKey = config.accessKey.trim()
        require(accessKey.isNotEmpty()) { "the S3 access key is empty" }
        require(config.secretKey.isNotBlank()) { "the S3 secret key is empty" }

        val normalizedMethod = method.trim().uppercase(Locale.ROOT)
        val requestHost = if (config.pathStyle) parsed.host else "$bucket.${parsed.host}"
        val hostHeader = if (parsed.effectivePort > 0) "$requestHost:${parsed.effectivePort}" else requestHost
        val cleanKey = objectKey?.trimStart('/')?.takeIf { it.isNotEmpty() }
        val rawPath = if (config.pathStyle) {
            if (cleanKey != null) "${parsed.basePath}/$bucket/$cleanKey" else "${parsed.basePath}/$bucket"
        } else {
            if (cleanKey != null) "${parsed.basePath}/$cleanKey" else parsed.basePath.ifEmpty { "/" }
        }
        val canonicalUri = encodePath(rawPath)

        val encodedQueryParameters: Map<String, String>
        val canonicalQueryString: String
        if (queryParameters.isEmpty()) {
            encodedQueryParameters = emptyMap()
            canonicalQueryString = ""
        } else {
            val sortedQueryPairs = queryParameters.entries
                .map { (key, value) -> encodeSegment(key) to encodeSegment(value) }
                .sortedWith(compareBy({ it.first }, { it.second }))
            encodedQueryParameters = LinkedHashMap<String, String>(sortedQueryPairs.size).apply {
                for ((key, value) in sortedQueryPairs) {
                    put(key, value)
                }
            }
            canonicalQueryString = buildString {
                sortedQueryPairs.forEachIndexed { index, (key, value) ->
                    if (index > 0) append('&')
                    append(key).append('=').append(value)
                }
            }
        }

        val url = buildString {
            append(parsed.scheme).append("://").append(hostHeader).append(canonicalUri)
            if (canonicalQueryString.isNotEmpty()) {
                append('?').append(canonicalQueryString)
            }
        }

        val timestamp = amzDateFormatter.format(now)
        val dateStamp = timestamp.substring(0, 8)

        val signedHeaderValues = sortedMapOf(
            "host" to hostHeader,
            "x-amz-content-sha256" to payloadSha256,
            "x-amz-date" to timestamp,
        )
        val outgoingHeaders = LinkedHashMap<String, String>(headers.size + 3)
        for ((rawName, rawValue) in headers) {
            val trimmedName = rawName.trim()
            val lowerName = trimmedName.lowercase(Locale.ROOT)
            if (lowerName.isEmpty() || lowerName == "authorization" || signedHeaderValues.containsKey(lowerName)) {
                continue
            }
            val normalizedValue = normalizeHeaderValue(rawValue)
            signedHeaderValues[lowerName] = normalizedValue
            outgoingHeaders[trimmedName] = normalizedValue
        }

        val signedHeaders = signedHeaderValues.keys.joinToString(";")
        val canonicalRequest = buildString {
            append(normalizedMethod).append('\n')
            append(canonicalUri).append('\n')
            append(canonicalQueryString).append('\n')
            for ((name, value) in signedHeaderValues) {
                append(name).append(':').append(value).append('\n')
            }
            append('\n')
            append(signedHeaders).append('\n')
            append(payloadSha256)
        }

        val scope = "$dateStamp/$region/$SERVICE/$TERMINATOR"
        val stringToSign = buildString {
            append(ALGORITHM).append('\n')
            append(timestamp).append('\n')
            append(scope).append('\n')
            append(sha256Hex(canonicalRequest.toByteArray(Charsets.UTF_8)))
        }

        val mac = Mac.getInstance(HMAC_SHA256)
        var signingKey = ("AWS4" + config.secretKey).toByteArray(Charsets.UTF_8)
        signingKey = hmacSha256(mac, signingKey, dateStamp)
        signingKey = hmacSha256(mac, signingKey, region)
        signingKey = hmacSha256(mac, signingKey, SERVICE)
        signingKey = hmacSha256(mac, signingKey, TERMINATOR)
        val signature = hex(hmacSha256(mac, signingKey, stringToSign))
        val authorization =
            "$ALGORITHM Credential=$accessKey/$scope, " +
                "SignedHeaders=$signedHeaders, Signature=$signature"

        outgoingHeaders["x-amz-content-sha256"] = payloadSha256
        outgoingHeaders["x-amz-date"] = timestamp
        outgoingHeaders["Authorization"] = authorization

        return SignedS3Request(
            method = normalizedMethod,
            scheme = parsed.scheme,
            host = requestHost,
            effectivePort = parsed.effectivePort,
            canonicalUri = canonicalUri,
            encodedQueryParameters = encodedQueryParameters,
            url = url,
            headers = outgoingHeaders,
        )
    }

    fun sha256Hex(bytes: ByteArray): String =
        hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    fun hex(bytes: ByteArray): String {
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val value = bytes[i].toInt() and 0xFF
            chars[i * 2] = LOWER_HEX[value ushr 4]
            chars[i * 2 + 1] = LOWER_HEX[value and 0x0F]
        }
        return String(chars)
    }

    fun encodePath(path: String): String =
        percentEncode(path, encodeSlash = false)

    fun encodeSegment(segment: String): String =
        percentEncode(segment, encodeSlash = true)

    private fun percentEncode(input: String, encodeSlash: Boolean): String {
        if (input.isEmpty()) return ""
        var needsEncoding = false
        for (i in 0 until input.length) {
            val ch = input[i]
            if (!isUnreserved(ch) && (encodeSlash || ch != '/')) {
                needsEncoding = true
                break
            }
        }
        if (!needsEncoding) return input

        val bytes = input.toByteArray(Charsets.UTF_8)
        val builder = StringBuilder(bytes.size + 16)
        for (byte in bytes) {
            val value = byte.toInt() and 0xFF
            val ch = value.toChar()
            if (isUnreserved(ch) || (!encodeSlash && ch == '/')) {
                builder.append(ch)
            } else {
                builder.append('%')
                builder.append(UPPER_HEX[value ushr 4])
                builder.append(UPPER_HEX[value and 0x0F])
            }
        }
        return builder.toString()
    }

    private fun isUnreserved(ch: Char): Boolean =
        ch in 'A'..'Z' ||
            ch in 'a'..'z' ||
            ch in '0'..'9' ||
            ch == '-' ||
            ch == '.' ||
            ch == '_' ||
            ch == '~'

    private fun normalizeHeaderValue(raw: String): String {
        var start = 0
        var end = raw.length
        while (start < end && raw[start].isWhitespace()) start++
        while (end > start && raw[end - 1].isWhitespace()) end--
        if (start == end) return ""

        var hasExtraWhitespace = false
        var prevSpace = false
        for (i in start until end) {
            val ch = raw[i]
            if (ch.isWhitespace()) {
                if (ch != ' ' || prevSpace) {
                    hasExtraWhitespace = true
                    break
                }
                prevSpace = true
            } else {
                prevSpace = false
            }
        }
        if (!hasExtraWhitespace) {
            return if (start == 0 && end == raw.length) raw else raw.substring(start, end)
        }

        val builder = StringBuilder(end - start)
        var inWhitespace = false
        for (i in start until end) {
            val ch = raw[i]
            if (ch.isWhitespace()) {
                if (!inWhitespace) {
                    builder.append(' ')
                    inWhitespace = true
                }
            } else {
                builder.append(ch)
                inWhitespace = false
            }
        }
        return builder.toString()
    }

    private fun hmacSha256(mac: Mac, key: ByteArray, value: String): ByteArray {
        mac.init(SecretKeySpec(key, HMAC_SHA256))
        return mac.doFinal(value.toByteArray(Charsets.UTF_8))
    }
}
