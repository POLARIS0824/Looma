package com.example.looma.core.security

import android.security.keystore.KeyGenParameterSpec
import java.io.InputStream
import java.io.OutputStream
import java.security.Key
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.SecureRandom
import java.security.Security
import java.security.cert.Certificate
import java.security.spec.AlgorithmParameterSpec
import java.util.Base64
import java.util.Collections
import java.util.Date
import java.util.Enumeration
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import javax.crypto.KeyGeneratorSpi
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class CredentialCipherTest {
    @Before
    fun setUp() {
        InMemoryAndroidKeyStore.clear()
        Security.removeProvider(PROVIDER_NAME)
        Security.insertProviderAt(InMemoryAndroidKeyStoreProvider(), 1)
    }

    @After
    fun tearDown() {
        Security.removeProvider(PROVIDER_NAME)
        InMemoryAndroidKeyStore.clear()
    }

    @Test
    fun encryptAndDecryptRoundTripForAsciiEmptyAndUnicodeText() {
        val alias = "looma_test_roundtrip"
        val samples = listOf(
            "",
            "simple-secret-token-123",
            "中文密钥\n第二行\t带符号!@#\$%",
            "a".repeat(4096),
        )

        for (sample in samples) {
            val encoded = CredentialCipher.encrypt(sample, alias)
            val decoded = CredentialCipher.decrypt(encoded, alias)
            assertEquals(sample, decoded)
        }
    }

    @Test
    fun encryptUsesFreshIvAndProducesValidGcmEnvelope() {
        val alias = "looma_test_iv"
        val first = CredentialCipher.encrypt("same-secret", alias)
        val second = CredentialCipher.encrypt("same-secret", alias)

        assertNotEquals(first, second)
        assertTrue(Base64.getDecoder().decode(first).size >= 12 + 16)
        assertEquals("same-secret", CredentialCipher.decrypt(first, alias))
        assertEquals("same-secret", CredentialCipher.decrypt(second, alias))
    }

    @Test
    fun decryptIsolatesAliasesAndHandlesMissingKey() {
        val encoded = CredentialCipher.encrypt("secret-a", "alias_a")
        CredentialCipher.encrypt("secret-b", "alias_b")

        assertNull(CredentialCipher.decrypt(encoded, "alias_b"))
        assertNull(CredentialCipher.decrypt(encoded, "alias_missing"))
        assertNull(InMemoryAndroidKeyStore.keys["alias_missing"])
    }

    @Test
    fun decryptReturnsNullForMalformedShortOrTamperedPayloads() {
        val alias = "looma_test_tamper"
        val encoded = CredentialCipher.encrypt("sensitive-value", alias)

        assertNull(CredentialCipher.decrypt("", alias))
        assertNull(CredentialCipher.decrypt("not-valid-base64!!!", alias))
        assertNull(CredentialCipher.decrypt(Base64.getEncoder().encodeToString(ByteArray(27)), alias))

        val tampered = Base64.getDecoder().decode(encoded).also { bytes ->
            bytes[bytes.lastIndex] = (bytes[bytes.lastIndex].toInt() xor 0x01).toByte()
        }
        assertNull(CredentialCipher.decrypt(Base64.getEncoder().encodeToString(tampered), alias))
    }

    @Test
    fun decryptRejectsMinimumEnvelopeLengthAndIvTampering() {
        val alias = "looma_test_iv_tamper"
        val encodedEmpty = CredentialCipher.encrypt("", alias)
        val rawEmpty = Base64.getDecoder().decode(encodedEmpty)
        assertEquals(12 + 16, rawEmpty.size)

        val ivTampered = rawEmpty.copyOf().also { bytes ->
            bytes[0] = (bytes[0].toInt() xor 0x01).toByte()
        }
        assertNull(CredentialCipher.decrypt(Base64.getEncoder().encodeToString(ivTampered), alias))
        assertNull(CredentialCipher.decrypt(Base64.getEncoder().encodeToString(ByteArray(28)), alias))
    }

    @Test
    fun encryptAndDecryptWorkAcrossMultipleConcurrentCalls() {
        val alias = "looma_test_concurrent"
        val pool = Executors.newFixedThreadPool(4)
        try {
            val tasks = (0 until 16).map { index ->
                Callable {
                    val plaintext = "secret-payload-$index"
                    val encrypted = CredentialCipher.encrypt(plaintext, alias)
                    val decrypted = CredentialCipher.decrypt(encrypted, alias)
                    assertEquals(plaintext, decrypted)
                }
            }
            pool.invokeAll(tasks).forEach { it.get() }
        } finally {
            pool.shutdownNow()
        }
    }

    private companion object {
        const val PROVIDER_NAME = "AndroidKeyStore"
    }
}

private object InMemoryAndroidKeyStore {
    val keys = ConcurrentHashMap<String, SecretKey>()

    fun clear() {
        keys.clear()
    }
}

@Suppress("DEPRECATION")
private class InMemoryAndroidKeyStoreProvider : Provider("AndroidKeyStore", 1.0, "In-memory test KeyStore") {
    init {
        put("KeyStore.AndroidKeyStore", InMemoryKeyStoreSpi::class.java.name)
        put("KeyGenerator.AES", InMemoryAesKeyGeneratorSpi::class.java.name)
    }
}

class InMemoryKeyStoreSpi : KeyStoreSpi() {
    override fun engineGetKey(alias: String, password: CharArray?): Key? = InMemoryAndroidKeyStore.keys[alias]
    override fun engineGetCertificateChain(alias: String): Array<Certificate>? = null
    override fun engineGetCertificate(alias: String): Certificate? = null
    override fun engineGetCreationDate(alias: String): Date? = null
    override fun engineSetKeyEntry(alias: String, key: Key, password: CharArray?, chain: Array<Certificate>?) {
        if (key is SecretKey) InMemoryAndroidKeyStore.keys[alias] = key
    }
    override fun engineSetKeyEntry(alias: String, key: ByteArray, chain: Array<Certificate>?) = Unit
    override fun engineSetCertificateEntry(alias: String, cert: Certificate) = Unit
    override fun engineDeleteEntry(alias: String) {
        InMemoryAndroidKeyStore.keys.remove(alias)
    }
    override fun engineAliases(): Enumeration<String> = Collections.enumeration(InMemoryAndroidKeyStore.keys.keys)
    override fun engineContainsAlias(alias: String): Boolean = InMemoryAndroidKeyStore.keys.containsKey(alias)
    override fun engineSize(): Int = InMemoryAndroidKeyStore.keys.size
    override fun engineIsKeyEntry(alias: String): Boolean = InMemoryAndroidKeyStore.keys.containsKey(alias)
    override fun engineIsCertificateEntry(alias: String): Boolean = false
    override fun engineGetCertificateAlias(cert: Certificate): String? = null
    override fun engineStore(stream: OutputStream?, password: CharArray?) = Unit
    override fun engineLoad(stream: InputStream?, password: CharArray?) = Unit
}

class InMemoryAesKeyGeneratorSpi : KeyGeneratorSpi() {
    private var alias: String = ""
    private var keySizeBits: Int = 256
    private var random: SecureRandom = SecureRandom()

    override fun engineInit(random: SecureRandom) {
        this.random = random
    }

    override fun engineInit(params: AlgorithmParameterSpec, random: SecureRandom) {
        this.random = random
        val spec = params as KeyGenParameterSpec
        alias = spec.keystoreAlias
        if (spec.keySize > 0) keySizeBits = spec.keySize
    }

    override fun engineInit(keysize: Int, random: SecureRandom) {
        this.keySizeBits = keysize
        this.random = random
    }

    override fun engineGenerateKey(): SecretKey {
        val bytes = ByteArray(keySizeBits / 8).also(random::nextBytes)
        val key = SecretKeySpec(bytes, "AES")
        if (alias.isNotEmpty()) {
            InMemoryAndroidKeyStore.keys[alias] = key
        }
        return key
    }
}
