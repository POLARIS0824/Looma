package com.example.looma.core.security

import com.sun.jna.Memory
import com.sun.jna.platform.win32.Crypt32
import com.sun.jna.platform.win32.WinCrypt
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CredentialCipherDesktopTest {
    @Test
    fun encryptAndDecryptRoundTripAcrossPayloads() {
        val payloads = listOf(
            "",
            "sk-live-1234567890",
            """{"openai":"sk-1","anthropic":"sk-ant-2"}""",
            """{"accessKey":"AKIAEXAMPLE","secretKey":"wJalrXUtnFEMI/K7MDENG/bPxRfiCY"}""",
            "中文密钥-🔐-utf8",
        )
        for (payload in payloads) {
            val encoded = CredentialCipher.encrypt(payload, "looma_test_alias")
            assertEquals(payload, CredentialCipher.decrypt(encoded, "looma_test_alias"))
        }
    }

    @Test
    fun mismatchedAliasOrCorruptCiphertextReturnsNull() {
        val secret = "super-secret-token"
        val encoded1 = CredentialCipher.encrypt(secret, "alias_a")
        val encoded2 = CredentialCipher.encrypt(secret, "alias_a")
        assertNotEquals(encoded1, encoded2)

        assertNull(CredentialCipher.decrypt(encoded1, "alias_b"))
        assertNull(CredentialCipher.decrypt("", "alias_a"))
        assertNull(CredentialCipher.decrypt("not-valid-base64!!!", "alias_a"))
        assertNull(CredentialCipher.decrypt(encoded1.dropLast(4) + "AAAA", "alias_a"))
    }

    @Test
    fun windowsDpapiPassesCryptProtectUiForbiddenFlag() {
        var protectFlags: Int? = null
        var unprotectFlags: Int? = null
        val heldBuffers = mutableListOf<Memory>()

        val fakeCrypt32 = Proxy.newProxyInstance(
            Crypt32::class.java.classLoader,
            arrayOf(Crypt32::class.java),
        ) { _, method, args ->
            when (method.name) {
                "CryptProtectData" -> {
                    val dataIn = args[0] as WinCrypt.DATA_BLOB
                    protectFlags = args[5] as Int
                    val dataOut = args[6] as WinCrypt.DATA_BLOB
                    val input = dataIn.getData()
                    val mem = Memory(input.size.toLong()).apply { write(0, input, 0, input.size) }
                    heldBuffers += mem
                    dataOut.cbData = input.size
                    dataOut.pbData = mem
                    true
                }
                "CryptUnprotectData" -> {
                    val dataIn = args[0] as WinCrypt.DATA_BLOB
                    unprotectFlags = args[5] as Int
                    val dataOut = args[6] as WinCrypt.DATA_BLOB
                    val input = dataIn.getData()
                    val mem = Memory(input.size.toLong()).apply { write(0, input, 0, input.size) }
                    heldBuffers += mem
                    dataOut.cbData = input.size
                    dataOut.pbData = mem
                    true
                }
                else -> throw UnsupportedOperationException(method.name)
            }
        } as Crypt32

        val encrypted = CredentialCipher.encryptWindowsDpapi(
            plaintext = "dpapi-secret",
            keyAlias = "alias_dpapi",
            crypt32 = fakeCrypt32,
            freeLocal = {},
        )
        val decrypted = CredentialCipher.decryptWindowsDpapi(
            ciphertext = encrypted,
            keyAlias = "alias_dpapi",
            crypt32 = fakeCrypt32,
            freeLocal = {},
        )

        assertEquals(0x1, CredentialCipher.CRYPTPROTECT_UI_FORBIDDEN)
        assertEquals(CredentialCipher.CRYPTPROTECT_UI_FORBIDDEN, protectFlags)
        assertEquals(CredentialCipher.CRYPTPROTECT_UI_FORBIDDEN, unprotectFlags)
        assertEquals("dpapi-secret", decrypted)
    }
}
