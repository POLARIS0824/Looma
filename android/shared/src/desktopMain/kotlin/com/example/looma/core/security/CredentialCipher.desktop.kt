package com.example.looma.core.security

import com.example.looma.core.storage.AppPaths
import com.sun.jna.platform.win32.Crypt32
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinCrypt
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

actual object CredentialCipher {
    internal const val CRYPTPROTECT_UI_FORBIDDEN = 0x1
    private const val DPAPI_VERSION: Byte = 1
    private const val FALLBACK_VERSION: Byte = 2
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val MIN_FALLBACK_BYTES = 1 + IV_BYTES + TAG_BITS / 8
    private const val MASTER_KEY_BYTES = 32
    private const val MASTER_KEY_FILE = ".credential_master_key"

    private val secureRandom = SecureRandom()
    private val keyLock = Any()

    @Volatile
    private var cachedFallbackMasterKey: ByteArray? = null

    actual fun encrypt(plaintext: String, keyAlias: String): String {
        val raw = if (isWindows()) {
            encryptWindowsDpapi(plaintext, keyAlias)
        } else {
            encryptFallbackAesGcm(plaintext, keyAlias)
        }
        return Base64.getEncoder().encodeToString(raw)
    }

    actual fun decrypt(encoded: String, keyAlias: String): String? {
        if (encoded.isEmpty()) return null
        val bytes = try {
            Base64.getDecoder().decode(encoded)
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (bytes.isEmpty()) return null
        return if (isWindows()) {
            decryptWindowsDpapi(bytes, keyAlias)
        } else {
            decryptFallbackAesGcm(bytes, keyAlias)
        }
    }

    private fun isWindows(): Boolean =
        System.getProperty("os.name").orEmpty().lowercase().contains("win")

    internal fun encryptWindowsDpapi(
        plaintext: String,
        keyAlias: String,
        crypt32: Crypt32 = Crypt32.INSTANCE,
        freeLocal: (com.sun.jna.Pointer) -> Unit = { Kernel32.INSTANCE.LocalFree(it) },
    ): ByteArray {
        val utf8 = plaintext.toByteArray(Charsets.UTF_8)
        val payload = ByteArray(1 + utf8.size)
        payload[0] = DPAPI_VERSION
        utf8.copyInto(payload, destinationOffset = 1)

        val dataIn = WinCrypt.DATA_BLOB(payload)
        val entropyBytes = keyAlias.toByteArray(Charsets.UTF_8)
        val entropy = if (entropyBytes.isNotEmpty()) WinCrypt.DATA_BLOB(entropyBytes) else null
        val dataOut = WinCrypt.DATA_BLOB()
        val ok = try {
            crypt32.CryptProtectData(
                dataIn,
                null,
                entropy,
                null,
                null,
                CRYPTPROTECT_UI_FORBIDDEN,
                dataOut,
            )
        } catch (t: Throwable) {
            throw IOException("Could not encrypt credentials with Windows DPAPI", t)
        }
        if (!ok) {
            throw IOException("Windows DPAPI CryptProtectData failed with error ${Kernel32.INSTANCE.GetLastError()}")
        }
        return try {
            dataOut.getData() ?: throw IOException("Windows DPAPI returned empty ciphertext")
        } finally {
            dataOut.pbData?.let(freeLocal)
        }
    }

    internal fun decryptWindowsDpapi(
        ciphertext: ByteArray,
        keyAlias: String,
        crypt32: Crypt32 = Crypt32.INSTANCE,
        freeLocal: (com.sun.jna.Pointer) -> Unit = { Kernel32.INSTANCE.LocalFree(it) },
    ): String? {
        val dataIn = WinCrypt.DATA_BLOB(ciphertext)
        val entropyBytes = keyAlias.toByteArray(Charsets.UTF_8)
        val entropy = if (entropyBytes.isNotEmpty()) WinCrypt.DATA_BLOB(entropyBytes) else null
        val dataOut = WinCrypt.DATA_BLOB()
        val ok = try {
            crypt32.CryptUnprotectData(
                dataIn,
                null,
                entropy,
                null,
                null,
                CRYPTPROTECT_UI_FORBIDDEN,
                dataOut,
            )
        } catch (_: Throwable) {
            return null
        }
        if (!ok) return null
        return try {
            val payload = dataOut.getData() ?: return null
            if (payload.isEmpty() || payload[0] != DPAPI_VERSION) return null
            payload.copyOfRange(1, payload.size).toString(Charsets.UTF_8)
        } finally {
            dataOut.pbData?.let(freeLocal)
        }
    }

    private fun encryptFallbackAesGcm(plaintext: String, keyAlias: String): ByteArray = try {
        val key = deriveFallbackAliasKey(keyAlias)
        val iv = ByteArray(IV_BYTES).also(secureRandom::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        val payload = plaintext.toByteArray(Charsets.UTF_8)
        val encrypted = cipher.doFinal(payload)
        ByteArray(1 + iv.size + encrypted.size).also { out ->
            out[0] = FALLBACK_VERSION
            iv.copyInto(out, destinationOffset = 1)
            encrypted.copyInto(out, destinationOffset = 1 + iv.size)
        }
    } catch (exception: GeneralSecurityException) {
        throw IOException("Could not encrypt credentials", exception)
    }

    private fun decryptFallbackAesGcm(bytes: ByteArray, keyAlias: String): String? {
        if (bytes.size < MIN_FALLBACK_BYTES || bytes[0] != FALLBACK_VERSION) return null
        return try {
            val key = deriveFallbackAliasKey(keyAlias)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 1, IV_BYTES))
            cipher.doFinal(bytes, 1 + IV_BYTES, bytes.size - 1 - IV_BYTES).toString(Charsets.UTF_8)
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun deriveFallbackAliasKey(keyAlias: String): SecretKeySpec {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(loadOrCreateFallbackMasterKey(), "HmacSHA256"))
        val derived = mac.doFinal(keyAlias.toByteArray(Charsets.UTF_8))
        return SecretKeySpec(derived, "AES")
    }

    private fun loadOrCreateFallbackMasterKey(): ByteArray {
        cachedFallbackMasterKey?.let { return it }
        return synchronized(keyLock) {
            cachedFallbackMasterKey?.let { return it }
            val keyFile = File(AppPaths.defaultDesktopAppDataDir(), MASTER_KEY_FILE)
            val loaded = if (keyFile.isFile) {
                runCatching { keyFile.readBytes() }.getOrNull()?.takeIf { it.size == MASTER_KEY_BYTES }
            } else {
                null
            }
            val master = loaded ?: ByteArray(MASTER_KEY_BYTES).also { generated ->
                secureRandom.nextBytes(generated)
                runCatching {
                    keyFile.parentFile?.mkdirs()
                    keyFile.writeBytes(generated)
                    runCatching {
                        Files.setPosixFilePermissions(
                            keyFile.toPath(),
                            setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                        )
                    }
                }
            }
            cachedFallbackMasterKey = master
            master
        }
    }
}
