package com.example.looma.core.media

object ImageFormatUtils {
    fun isWebpHeader(bytes: ByteArray): Boolean =
        bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()

    fun isAnimatedWebp(bytes: ByteArray): Boolean {
        if (bytes.size < 16 || !isWebpHeader(bytes)) return false
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val c0 = bytes[offset].toInt() and 0xFF
            val c1 = bytes[offset + 1].toInt() and 0xFF
            val c2 = bytes[offset + 2].toInt() and 0xFF
            val c3 = bytes[offset + 3].toInt() and 0xFF
            val chunkSize = (bytes[offset + 4].toInt() and 0xFF) or
                ((bytes[offset + 5].toInt() and 0xFF) shl 8) or
                ((bytes[offset + 6].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 7].toInt() and 0xFF) shl 24)
            if (chunkSize < 0) return false
            val payloadStart = offset + 8
            if (c0 == 'V'.code && c1 == 'P'.code && c2 == '8'.code && c3 == 'X'.code) {
                if (chunkSize >= 1 && payloadStart < bytes.size && (bytes[payloadStart].toInt() and 0x02) != 0) {
                    return true
                }
            } else if (c0 == 'A'.code && c1 == 'N'.code && c2 == 'I'.code && c3 == 'M'.code) {
                return true
            }
            val paddedSize = chunkSize.toLong() + (chunkSize.toLong() and 1L)
            val nextOffset = payloadStart.toLong() + paddedSize
            if (nextOffset <= offset || nextOffset > bytes.size.toLong()) break
            offset = nextOffset.toInt()
        }
        return false
    }
}
