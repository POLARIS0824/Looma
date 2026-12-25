package com.example.looma.core.s3

data class S3EndpointConfig(
    val endpoint: String,
    val region: String,
    val bucket: String,
    val accessKey: String,
    val secretKey: String,
    val pathStyle: Boolean,
) {
    val isConfigured: Boolean
        get() = endpoint.isNotBlank() &&
            region.isNotBlank() &&
            bucket.isNotBlank() &&
            accessKey.isNotBlank() &&
            secretKey.isNotBlank()

    override fun toString(): String =
        "S3EndpointConfig(endpoint=$endpoint, region=$region, bucket=$bucket, " +
            "accessKey=***, secretKey=***, pathStyle=$pathStyle)"
}
