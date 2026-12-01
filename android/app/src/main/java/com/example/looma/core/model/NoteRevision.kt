package com.example.looma.core.model

import java.io.InputStream
import java.security.MessageDigest

/**
 * 用 SHA-256 哈希为笔记生成内容指纹，用来标识笔记的当前版本，并安全地表达版本未知的状态
 */
sealed interface NoteRevision {
    data class Known(val sha256: String) : NoteRevision
    data object Unknown : NoteRevision

    companion object {
        fun of(bytes: ByteArray): NoteRevision = Known(
            MessageDigest.getInstance("SHA-256").digest(bytes).toHex(),
        )

        fun of(input: InputStream): NoteRevision {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
            return Known(digest.digest().toHex())
        }

        private fun ByteArray.toHex(): String =
            joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }
}
