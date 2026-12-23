package com.example.looma.core.s3

import java.io.IOException
import java.io.StringReader
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import javax.xml.XMLConstants
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

data class S3ObjectSummary(
    val key: String,
    val etag: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
)

data class ListObjectsPage(
    val objects: List<S3ObjectSummary>,
    val isTruncated: Boolean,
    val nextContinuationToken: String?,
)

data class S3ErrorPayload(
    val code: String?,
    val message: String?,
)

object S3XmlParser {
    fun parseListObjectsV2(
        xml: String,
        factory: SAXParserFactory = SAXParserFactory.newInstance(),
    ): ListObjectsPage {
        val objects = mutableListOf<S3ObjectSummary>()
        var isTruncated = false
        var nextContinuationToken: String? = null
        var seenRoot = false
        var inContents = false
        var captureText = false
        var depth = 0

        var currentKey: String? = null
        var currentEtag: String? = null
        var currentSize = 0L
        var currentLastModified = 0L

        val text = StringBuilder()

        val handler = object : DefaultHandler() {
            override fun resolveEntity(publicId: String?, systemId: String?): InputSource =
                InputSource(StringReader(""))

            override fun startElement(
                uri: String?,
                localName: String?,
                qName: String?,
                attributes: Attributes?,
            ) {
                val name = elementName(localName, qName)
                captureText = false
                when (depth) {
                    0 -> if (name == "ListBucketResult") {
                        seenRoot = true
                    }
                    1 -> if (seenRoot) {
                        when (name) {
                            "Contents" -> {
                                inContents = true
                                currentKey = null
                                currentEtag = null
                                currentSize = 0L
                                currentLastModified = 0L
                            }
                            "IsTruncated", "NextContinuationToken" -> captureText = true
                        }
                    }
                    2 -> if (inContents) {
                        when (name) {
                            "Key", "ETag", "Size", "LastModified" -> captureText = true
                        }
                    }
                }
                depth++
                text.setLength(0)
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (captureText) {
                    text.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val name = elementName(localName, qName)
                depth--
                when {
                    seenRoot && depth == 1 -> when (name) {
                        "IsTruncated" -> {
                            isTruncated = text.toString().trim().equals("true", ignoreCase = true)
                        }
                        "NextContinuationToken" -> {
                            nextContinuationToken = text.toString().trim().takeIf { it.isNotEmpty() }
                        }
                        "Contents" -> {
                            val key = currentKey
                            if (!key.isNullOrEmpty()) {
                                objects += S3ObjectSummary(
                                    key = key,
                                    etag = currentEtag.orEmpty(),
                                    sizeBytes = currentSize,
                                    lastModifiedMillis = currentLastModified,
                                )
                            }
                            inContents = false
                        }
                    }
                    inContents && depth == 2 -> when (name) {
                        "Key" -> currentKey = text.toString()
                        "ETag" -> currentEtag = normalizeS3Etag(text.toString())
                        "Size" -> currentSize = text.toString().trim().toLongOrNull() ?: 0L
                        "LastModified" -> currentLastModified = parseIsoMillis(text.toString().trim())
                    }
                }
                captureText = false
                text.setLength(0)
            }
        }

        createSaxParser(factory).parse(InputSource(StringReader(xml)), handler)
        if (!seenRoot) {
            throw IOException("Unexpected S3 ListObjectsV2 XML response")
        }
        return ListObjectsPage(
            objects = objects,
            isTruncated = isTruncated,
            nextContinuationToken = nextContinuationToken,
        )
    }

    fun parseError(
        xml: String,
        factory: SAXParserFactory = SAXParserFactory.newInstance(),
    ): S3ErrorPayload? {
        if (xml.isBlank()) return null
        return runCatching {
            var seenError = false
            var captureText = false
            var depth = 0
            var code: String? = null
            var message: String? = null
            val text = StringBuilder()

            val handler = object : DefaultHandler() {
                override fun resolveEntity(publicId: String?, systemId: String?): InputSource =
                    InputSource(StringReader(""))

                override fun startElement(
                    uri: String?,
                    localName: String?,
                    qName: String?,
                    attributes: Attributes?,
                ) {
                    val name = elementName(localName, qName)
                    captureText = false
                    when (depth) {
                        0 -> if (name == "Error") {
                            seenError = true
                        }
                        1 -> if (seenError && (name == "Code" || name == "Message")) {
                            captureText = true
                        }
                    }
                    depth++
                    text.setLength(0)
                }

                override fun characters(ch: CharArray, start: Int, length: Int) {
                    if (captureText) {
                        text.append(ch, start, length)
                    }
                }

                override fun endElement(uri: String?, localName: String?, qName: String?) {
                    val name = elementName(localName, qName)
                    depth--
                    if (seenError && depth == 1) {
                        when (name) {
                            "Code" -> code = text.toString().trim().takeIf { it.isNotEmpty() }
                            "Message" -> message = text.toString().trim().takeIf { it.isNotEmpty() }
                        }
                    }
                    captureText = false
                    text.setLength(0)
                }
            }

            createSaxParser(factory).parse(InputSource(StringReader(xml)), handler)
            if (!seenError) null else S3ErrorPayload(code, message)
        }.getOrNull()
    }

    private fun createSaxParser(factory: SAXParserFactory) = factory.apply {
        isNamespaceAware = true
        isValidating = false
        runCatching { isXIncludeAware = false }
        runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
    }.newSAXParser()

    private fun elementName(localName: String?, qName: String?): String =
        localName?.takeIf { it.isNotEmpty() }
            ?: qName.orEmpty().substringAfter(':')

    private fun parseIsoMillis(raw: String): Long {
        if (raw.isEmpty()) return 0L
        return if (raw.endsWith('Z')) {
            runCatching { Instant.parse(raw).toEpochMilli() }.getOrDefault(0L)
        } else {
            runCatching {
                OffsetDateTime.parse(raw, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant().toEpochMilli()
            }.getOrElse {
                runCatching { Instant.parse(raw).toEpochMilli() }.getOrDefault(0L)
            }
        }
    }
}

internal fun normalizeS3Etag(raw: String?): String {
    val trimmed = raw?.trim().orEmpty()
    val withoutWeak = if (trimmed.startsWith("W/", ignoreCase = true)) {
        trimmed.substring(2).trimStart()
    } else {
        trimmed
    }
    return withoutWeak.trim('"')
}
