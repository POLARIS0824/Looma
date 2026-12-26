package com.example.looma.feature.imagebed.domain

import com.example.looma.core.s3.S3EndpointConfig

enum class ImageUploadTarget {
    LocalAttachment,
    ImageBed,
}

enum class ImageLinkFormat {
    Markdown,
    Html,
    PlainUrl,
    Custom,
}

data class S3ConnectionConfig(
    val endpoint: String = "",
    val region: String = DEFAULT_REGION,
    val bucket: String = "",
    val accessKey: String = "",
    val secretKey: String = "",
    val pathPrefix: String = "",
    val publicBaseUrl: String = "",
    val pathStyle: Boolean = true,
    val publicRead: Boolean = false,
) {
    val isConfigured: Boolean
        get() = endpoint.isNotBlank() &&
            region.isNotBlank() &&
            bucket.isNotBlank() &&
            accessKey.isNotBlank() &&
            secretKey.isNotBlank()

    fun toEndpointConfig(): S3EndpointConfig = S3EndpointConfig(
        endpoint = endpoint,
        region = region,
        bucket = bucket,
        accessKey = accessKey,
        secretKey = secretKey,
        pathStyle = pathStyle,
    )

    override fun toString(): String =
        "S3ConnectionConfig(endpoint=$endpoint, region=$region, bucket=$bucket, " +
            "accessKey=***, secretKey=***, pathPrefix=$pathPrefix, " +
            "publicBaseUrl=$publicBaseUrl, pathStyle=$pathStyle, publicRead=$publicRead)"

    companion object {
        const val DEFAULT_REGION = "auto"
    }
}

data class S3UploadOptions(
    val namingTemplate: String = DEFAULT_NAMING_TEMPLATE,
    val linkFormat: ImageLinkFormat = ImageLinkFormat.Markdown,
    val customLinkTemplate: String = DEFAULT_CUSTOM_LINK_TEMPLATE,
    val urlSuffix: String = "",
    val encodeUrl: Boolean = true,
    val overwriteExisting: Boolean = true,
    val compressEnabled: Boolean = false,
    val compressQuality: Int = DEFAULT_COMPRESS_QUALITY,
    val convertToWebp: Boolean = false,
) {
    companion object {
        const val DEFAULT_NAMING_TEMPLATE = "{sha256}.{extName}"
        const val DEFAULT_CUSTOM_LINK_TEMPLATE = "![{alt}]({url})"
        const val DEFAULT_COMPRESS_QUALITY = 85
        val COMPRESS_QUALITY_RANGE = 10..100
    }
}

data class S3ImageBedConfig(
    val connection: S3ConnectionConfig = S3ConnectionConfig(),
    val options: S3UploadOptions = S3UploadOptions(),
) {
    val isConfigured: Boolean
        get() = connection.isConfigured

    fun toEndpointConfig(): S3EndpointConfig = connection.toEndpointConfig()
}

data class ImageBedSettings(
    val target: ImageUploadTarget = ImageUploadTarget.LocalAttachment,
    val s3: S3ImageBedConfig = S3ImageBedConfig(),
    val s3CredentialsUnavailable: Boolean = false,
)
