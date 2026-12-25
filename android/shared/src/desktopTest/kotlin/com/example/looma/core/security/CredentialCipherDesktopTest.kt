package com.example.looma.core.security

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
}
