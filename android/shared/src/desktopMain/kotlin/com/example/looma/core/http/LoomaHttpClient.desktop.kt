package com.example.looma.core.http

import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import okhttp3.OkHttpClient

internal class CompositeX509TrustManager(
    private val delegates: List<X509TrustManager>,
) : X509TrustManager {
    init {
        require(delegates.isNotEmpty()) { "CompositeX509TrustManager requires at least one delegate" }
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        var firstError: CertificateException? = null
        for (delegate in delegates) {
            try {
                delegate.checkClientTrusted(chain, authType)
                return
            } catch (e: CertificateException) {
                if (firstError == null) {
                    firstError = e
                } else {
                    firstError.addSuppressed(e)
                }
            }
        }
        throw firstError ?: CertificateException("No trust manager accepted client certificate chain")
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        var firstError: CertificateException? = null
        for (delegate in delegates) {
            try {
                delegate.checkServerTrusted(chain, authType)
                return
            } catch (e: CertificateException) {
                if (firstError == null) {
                    firstError = e
                } else {
                    firstError.addSuppressed(e)
                }
            }
        }
        throw firstError ?: CertificateException("No trust manager accepted server certificate chain")
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> {
        val issuers = LinkedHashSet<X509Certificate>()
        for (delegate in delegates) {
            for (issuer in delegate.acceptedIssuers) {
                issuers.add(issuer)
            }
        }
        return issuers.toTypedArray()
    }
}

internal fun isWindowsOs(osName: String? = System.getProperty("os.name")): Boolean =
    osName.orEmpty().lowercase().contains("win")

private fun loadX509TrustManager(keyStore: KeyStore?): X509TrustManager {
    val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
    factory.init(keyStore)
    return factory.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
        ?: throw IllegalStateException("No X509TrustManager available for keystore")
}

internal fun loadDefaultX509TrustManager(): X509TrustManager = loadX509TrustManager(null)

internal fun loadWindowsRootX509TrustManager(): X509TrustManager {
    val keyStore = KeyStore.getInstance("Windows-ROOT")
    keyStore.load(null, null)
    return loadX509TrustManager(keyStore)
}

internal fun buildDesktopTrustManager(
    isWindows: Boolean = isWindowsOs(),
    defaultTrustManagerProvider: () -> X509TrustManager = ::loadDefaultX509TrustManager,
    windowsRootTrustManagerProvider: () -> X509TrustManager = ::loadWindowsRootX509TrustManager,
): X509TrustManager? {
    if (!isWindows) return null
    val defaultTrustManager = defaultTrustManagerProvider()
    val windowsTrustManager = try {
        windowsRootTrustManagerProvider()
    } catch (_: Exception) {
        null
    }
    return if (windowsTrustManager != null) {
        CompositeX509TrustManager(listOf(defaultTrustManager, windowsTrustManager))
    } else {
        defaultTrustManager
    }
}

internal actual fun configurePlatformOkHttp(builder: OkHttpClient.Builder) {
    val trustManager = try {
        buildDesktopTrustManager()
    } catch (_: Exception) {
        null
    } ?: return
    val sslContext = SSLContext.getInstance("TLS").apply {
        init(null, arrayOf<TrustManager>(trustManager), null)
    }
    builder.sslSocketFactory(sslContext.socketFactory, trustManager)
}
