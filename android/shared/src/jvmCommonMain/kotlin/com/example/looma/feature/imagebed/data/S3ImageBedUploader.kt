package com.example.looma.feature.imagebed.data

import com.example.looma.core.media.CompressedImage
import com.example.looma.core.media.ImageCompressor
import com.example.looma.core.s3.S3Client
import com.example.looma.core.s3.S3EndpointConfig
import com.example.looma.core.s3.S3ErrorKind
import com.example.looma.core.s3.S3Exception
import com.example.looma.core.s3.S3PutCondition
import com.example.looma.core.s3.S3RequestSigner
import com.example.looma.feature.imagebed.api.ImageInsertFailure
import com.example.looma.feature.imagebed.domain.DetectedImageFormat
import com.example.looma.feature.imagebed.domain.ImageLinkFormatter
import com.example.looma.feature.imagebed.domain.ImageNaming
import com.example.looma.feature.imagebed.domain.ImageNamingContext
import com.example.looma.feature.imagebed.domain.S3ConnectionConfig
import com.example.looma.feature.imagebed.domain.S3ImageBedConfig
import com.example.looma.feature.imagebed.domain.S3UploadOptions
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId

const val MAX_IMAGE_BYTES = com.example.looma.feature.imagebed.api.MAX_IMAGE_BYTES

class ImageBedUploadException(
    val failure: ImageInsertFailure,
    val detail: String? = null,
    cause: Throwable? = null,
) : IOException(detail, cause)

class S3ImageBedUploader(
    private val s3Client: S3Client,
    private val compressor: ImageCompressor = ImageCompressor(),
) {
    suspend fun testConnection(connection: S3ConnectionConfig) {
        if (!connection.isConfigured) {
            throw S3Exception(
                kind = S3ErrorKind.InvalidConfig,
                message = "S3 image bed is not configured",
            )
        }
        val normalizedPrefix = ImageNaming.normalizePrefix(connection.pathPrefix)
            .let { if (it.isEmpty()) "" else "$it/" }
        s3Client.testConnection(
            config = connection.toEndpointConfig(),
            prefix = normalizedPrefix,
        )
    }

    suspend fun uploadDetectedBytes(
        bytes: ByteArray,
        detected: DetectedImageFormat,
        config: S3ImageBedConfig,
        fileName: String? = null,
        noteTitle: String? = null,
    ): String {
        val connection = config.connection
        val options = config.options
        if (!connection.isConfigured) {
            throw ImageBedUploadException(ImageInsertFailure.NotConfigured)
        }

        val finalImage = if (
            (options.compressEnabled || options.convertToWebp) &&
            !(!options.compressEnabled && options.convertToWebp && detected.extension == "webp")
        ) {
            compressor.compress(
                bytes = bytes,
                extension = detected.extension,
                mimeType = detected.mimeType,
                quality = options.compressQuality.coerceIn(S3UploadOptions.COMPRESS_QUALITY_RANGE),
                convertToWebp = options.convertToWebp,
            )
        } else {
            CompressedImage(bytes, detected.extension, detected.mimeType)
        }

        val sha256Hex = S3RequestSigner.sha256Hex(finalImage.bytes)
        val needsMd5 = "{md5}" in options.namingTemplate || "{md5Full}" in options.namingTemplate
        val md5Hex = if (needsMd5) {
            S3RequestSigner.hex(MessageDigest.getInstance("MD5").digest(finalImage.bytes))
        } else {
            ""
        }
        val namingContext = ImageNamingContext(
            originalFileName = fileName,
            extension = finalImage.extension,
            sha256Hex = sha256Hex,
            md5Hex = md5Hex,
            noteName = noteTitle,
            now = Instant.now(),
            zoneId = ZoneId.systemDefault(),
        )
        val baseKey = ImageNaming.buildObjectKey(connection.pathPrefix, options.namingTemplate, namingContext)
        val endpointConfig = connection.toEndpointConfig()
        val extraHeaders = if (connection.publicRead) mapOf("x-amz-acl" to "public-read") else emptyMap()

        val finalKey = uploadWithCollisionHandling(
            endpointConfig = endpointConfig,
            baseKey = baseKey,
            bytes = finalImage.bytes,
            sha256Hex = sha256Hex,
            contentType = finalImage.mimeType,
            overwriteExisting = options.overwriteExisting,
            extraHeaders = extraHeaders,
        )

        val url = ImageLinkFormatter.buildPublicUrl(config, finalKey)
        val alt = ImageNaming.extractFileStem(fileName).orEmpty()
        return ImageLinkFormatter.formatSnippet(
            url = url,
            alt = alt,
            format = options.linkFormat,
            customTemplate = options.customLinkTemplate,
        )
    }

    private suspend fun uploadWithCollisionHandling(
        endpointConfig: S3EndpointConfig,
        baseKey: String,
        bytes: ByteArray,
        sha256Hex: String,
        contentType: String,
        overwriteExisting: Boolean,
        extraHeaders: Map<String, String>,
    ): String {
        if (overwriteExisting) {
            try {
                s3Client.uploadBytes(
                    config = endpointConfig,
                    objectKey = baseKey,
                    bytes = bytes,
                    contentType = contentType,
                    condition = S3PutCondition.Unconditional,
                    extraHeaders = extraHeaders,
                    precomputedSha256 = sha256Hex,
                )
                return baseKey
            } catch (e: S3Exception) {
                throw e.toImageBedUploadException()
            }
        }

        for (attempt in 0..MAX_COLLISION_RETRIES) {
            val candidateKey = if (attempt == 0) baseKey else appendSuffixBeforeExtension(baseKey, attempt)
            try {
                s3Client.uploadBytes(
                    config = endpointConfig,
                    objectKey = candidateKey,
                    bytes = bytes,
                    contentType = contentType,
                    condition = S3PutCondition.IfNotExists,
                    extraHeaders = extraHeaders,
                    precomputedSha256 = sha256Hex,
                )
                return candidateKey
            } catch (e: S3Exception) {
                if (e.kind == S3ErrorKind.PreconditionFailed && attempt < MAX_COLLISION_RETRIES) {
                    continue
                }
                throw e.toImageBedUploadException()
            }
        }
        throw ImageBedUploadException(ImageInsertFailure.Rejected, "Object key already exists after retries")
    }

    private fun appendSuffixBeforeExtension(objectKey: String, suffix: Int): String {
        val lastSlash = objectKey.lastIndexOf('/')
        val dir = if (lastSlash >= 0) objectKey.substring(0, lastSlash + 1) else ""
        val fileName = if (lastSlash >= 0) objectKey.substring(lastSlash + 1) else objectKey
        val lastDot = fileName.lastIndexOf('.')
        val updatedFile = if (lastDot > 0) {
            "${fileName.substring(0, lastDot)}-$suffix${fileName.substring(lastDot)}"
        } else {
            "$fileName-$suffix"
        }
        return "$dir$updatedFile"
    }

    private fun S3Exception.toImageBedUploadException(): ImageBedUploadException {
        val failure = when (kind) {
            S3ErrorKind.InvalidConfig -> ImageInsertFailure.NotConfigured
            S3ErrorKind.FileTooLarge -> ImageInsertFailure.ImageTooLarge
            S3ErrorKind.Network -> ImageInsertFailure.Network
            else -> ImageInsertFailure.Rejected
        }
        return ImageBedUploadException(failure, message, this)
    }

    private companion object {
        const val MAX_COLLISION_RETRIES = 20
    }
}
