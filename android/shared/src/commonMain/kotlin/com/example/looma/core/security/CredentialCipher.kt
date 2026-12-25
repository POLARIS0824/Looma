package com.example.looma.core.security

expect object CredentialCipher {
    fun encrypt(plaintext: String, keyAlias: String): String
    fun decrypt(encoded: String, keyAlias: String): String?
}
