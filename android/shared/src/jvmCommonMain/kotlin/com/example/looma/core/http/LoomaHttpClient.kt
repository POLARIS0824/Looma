package com.example.looma.core.http

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

internal expect fun configurePlatformOkHttp(builder: OkHttpClient.Builder)

fun createLoomaHttpClient(
    followRedirects: Boolean = false,
    readTimeoutSeconds: Long = 60L,
): HttpClient = HttpClient(OkHttp) {
    this.followRedirects = followRedirects
    expectSuccess = false
    engine {
        config {
            connectTimeout(15, TimeUnit.SECONDS)
            readTimeout(readTimeoutSeconds, TimeUnit.SECONDS)
            writeTimeout(60, TimeUnit.SECONDS)
            callTimeout(0, TimeUnit.SECONDS)
            followRedirects(followRedirects)
            followSslRedirects(followRedirects)
            configurePlatformOkHttp(this)
        }
    }
}
