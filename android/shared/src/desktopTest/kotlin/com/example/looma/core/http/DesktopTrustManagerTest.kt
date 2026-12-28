package com.example.looma.core.http

import java.security.KeyStoreException
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.X509TrustManager
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DesktopTrustManagerTest {
    private class StubTrustManager(
        private val trustedServerAuthTypes: Set<String> = emptySet(),
        private val trustedClientAuthTypes: Set<String> = emptySet(),
        private val issuers: Array<X509Certificate> = emptyArray(),
    ) : X509TrustManager {
        var serverChecks: Int = 0
        var clientChecks: Int = 0

        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            clientChecks++
            if (authType !in trustedClientAuthTypes) {
                throw CertificateException("Untrusted client: $authType")
            }
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            serverChecks++
            if (authType !in trustedServerAuthTypes) {
                throw CertificateException("Untrusted server: $authType")
            }
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = issuers
    }

    @Test
    fun compositeTrustManagerDelegatesServerAndClientChecksAcrossStores() {
        val defaultTm = StubTrustManager(
            trustedServerAuthTypes = setOf("PUBLIC_CA"),
            trustedClientAuthTypes = setOf("CLIENT_A"),
        )
        val windowsTm = StubTrustManager(
            trustedServerAuthTypes = setOf("CORP_CA"),
            trustedClientAuthTypes = setOf("CLIENT_B"),
        )
        val composite = CompositeX509TrustManager(listOf(defaultTm, windowsTm))

        composite.checkServerTrusted(emptyArray(), "PUBLIC_CA")
        assertEquals(1, defaultTm.serverChecks)
        assertEquals(0, windowsTm.serverChecks)

        composite.checkServerTrusted(emptyArray(), "CORP_CA")
        assertEquals(2, defaultTm.serverChecks)
        assertEquals(1, windowsTm.serverChecks)

        composite.checkClientTrusted(emptyArray(), "CLIENT_B")
        assertEquals(1, defaultTm.clientChecks)
        assertEquals(1, windowsTm.clientChecks)
    }

    @Test
    fun compositeTrustManagerRejectsWhenAllDelegatesReject() {
        val first = StubTrustManager()
        val second = StubTrustManager()
        val composite = CompositeX509TrustManager(listOf(first, second))

        try {
            composite.checkServerTrusted(emptyArray(), "UNTRUSTED")
            fail("Expected CertificateException when all delegates reject server certificate")
        } catch (e: CertificateException) {
            assertEquals(1, e.suppressed.size)
            assertTrue(e.suppressed.single() is CertificateException)
        }

        try {
            composite.checkClientTrusted(emptyArray(), "UNTRUSTED")
            fail("Expected CertificateException when all delegates reject client certificate")
        } catch (e: CertificateException) {
            assertEquals(1, e.suppressed.size)
            assertTrue(e.suppressed.single() is CertificateException)
        }
    }

    @Test
    fun compositeTrustManagerMergesAndDeduplicatesAcceptedIssuers() {
        val systemIssuers = loadDefaultX509TrustManager().acceptedIssuers
        assertTrue("Expected JVM cacerts to contain at least 2 issuers", systemIssuers.size >= 2)
        val certA = systemIssuers[0]
        val certB = systemIssuers[1]

        val first = StubTrustManager(issuers = arrayOf(certA))
        val second = StubTrustManager(issuers = arrayOf(certA, certB))
        val composite = CompositeX509TrustManager(listOf(first, second))

        assertArrayEquals(arrayOf(certA, certB), composite.acceptedIssuers)
    }

    @Test
    fun buildDesktopTrustManagerReturnsNullOnNonWindows() {
        val result = buildDesktopTrustManager(
            isWindows = false,
            defaultTrustManagerProvider = { fail("Should not load default trust manager on non-Windows") as Nothing },
            windowsRootTrustManagerProvider = { fail("Should not load Windows-ROOT on non-Windows") as Nothing },
        )
        assertNull(result)
    }

    @Test
    fun buildDesktopTrustManagerComposesBothStoresOnWindows() {
        val defaultTm = StubTrustManager(trustedServerAuthTypes = setOf("JVM_CA"))
        val windowsTm = StubTrustManager(trustedServerAuthTypes = setOf("WIN_CA"))

        val result = buildDesktopTrustManager(
            isWindows = true,
            defaultTrustManagerProvider = { defaultTm },
            windowsRootTrustManagerProvider = { windowsTm },
        )

        assertTrue(result is CompositeX509TrustManager)
        result!!.checkServerTrusted(emptyArray(), "JVM_CA")
        result.checkServerTrusted(emptyArray(), "WIN_CA")
        try {
            result.checkServerTrusted(emptyArray(), "UNKNOWN_CA")
            fail("Expected unknown CA to be rejected")
        } catch (_: CertificateException) {
        }
    }

    @Test
    fun buildDesktopTrustManagerFallsBackToDefaultWhenWindowsRootFails() {
        val defaultTm = StubTrustManager(trustedServerAuthTypes = setOf("JVM_CA"))

        val result = buildDesktopTrustManager(
            isWindows = true,
            defaultTrustManagerProvider = { defaultTm },
            windowsRootTrustManagerProvider = { throw KeyStoreException("Windows-ROOT unavailable") },
        )

        assertSame(defaultTm, result)
    }
}
