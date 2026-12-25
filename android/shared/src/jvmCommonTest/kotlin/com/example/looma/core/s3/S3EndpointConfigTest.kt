package com.example.looma.core.s3

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class S3EndpointConfigTest {
    private fun validConfig(pathStyle: Boolean = true) = S3EndpointConfig(
        endpoint = "https://s3.example.com",
        region = "us-east-1",
        bucket = "looma-bucket",
        accessKey = "AKIAEXAMPLE",
        secretKey = "secret-key",
        pathStyle = pathStyle,
    )

    @Test
    fun isConfiguredRequiresAllFiveCredentialsAndEndpointFields() {
        assertTrue(validConfig(pathStyle = true).isConfigured)
        assertTrue(validConfig(pathStyle = false).isConfigured)

        assertFalse(validConfig().copy(endpoint = "   ").isConfigured)
        assertFalse(validConfig().copy(region = "").isConfigured)
        assertFalse(validConfig().copy(bucket = " ").isConfigured)
        assertFalse(validConfig().copy(accessKey = "").isConfigured)
        assertFalse(validConfig().copy(secretKey = "\t").isConfigured)
    }
}
