package com.example.looma.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

actual object CredentialCipher {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val KEY_SIZE_BITS = 256
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val MIN_ENVELOPE_BYTES = IV_BYTES + TAG_BITS / 8

    actual fun encrypt(plaintext: String, keyAlias: String): String = try {
        val keyStore = openKeyStore()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        initEncryptCipher(keyStore, cipher, keyAlias)
        val payload = plaintext.toByteArray(Charsets.UTF_8)
        val iv = cipher.iv
        val outputSize = cipher.getOutputSize(payload.size)
        val envelope = ByteArray(iv.size + outputSize)
        iv.copyInto(envelope)
        val written = cipher.doFinal(payload, 0, payload.size, envelope, iv.size)
        val encodedBytes = if (written == outputSize) envelope else envelope.copyOf(iv.size + written)
        Base64.getEncoder().encodeToString(encodedBytes)
    } catch (exception: GeneralSecurityException) {
        throw IOException("Could not encrypt credentials", exception)
    } catch (exception: ProviderException) {
        throw IOException("Could not encrypt credentials", exception)
    } catch (exception: SecurityException) {
        throw IOException("Could not encrypt credentials", exception)
    }

    actual fun decrypt(encoded: String, keyAlias: String): String? {
        if (encoded.isEmpty()) return null
        return try {
            val bytes = Base64.getDecoder().decode(encoded)
            if (bytes.size < MIN_ENVELOPE_BYTES) return null
            val key = openKeyStore().getKey(keyAlias, null) as? SecretKey ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
            cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).toString(Charsets.UTF_8)
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: ProviderException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun initEncryptCipher(keyStore: KeyStore, cipher: Cipher, keyAlias: String) {
        val key = (keyStore.getKey(keyAlias, null) as? SecretKey) ?: synchronized(this) {
            (keyStore.getKey(keyAlias, null) as? SecretKey) ?: generateKey(keyAlias)
        }
        try {
            cipher.init(Cipher.ENCRYPT_MODE, key)
        } catch (_: KeyPermanentlyInvalidatedException) {
            val replacement = synchronized(this) {
                val current = keyStore.getKey(keyAlias, null) as? SecretKey
                if (current != null && current != key) {
                    current
                } else {
                    keyStore.deleteEntry(keyAlias)
                    generateKey(keyAlias)
                }
            }
            cipher.init(Cipher.ENCRYPT_MODE, replacement)
        }
    }

    private fun openKeyStore(): KeyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }

    private fun generateKey(keyAlias: String): SecretKey =
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            .apply {
                init(
                    KeyGenParameterSpec.Builder(
                        keyAlias,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    )
                        .setKeySize(KEY_SIZE_BITS)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .build(),
                )
            }
            .generateKey()
}
