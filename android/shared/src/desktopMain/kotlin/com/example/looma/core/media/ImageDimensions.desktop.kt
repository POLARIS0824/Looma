package com.example.looma.core.media

import java.io.File
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedOrigin

actual object ImageDimensions {
    actual fun readLocalFile(path: String): ImageSizePx? = runCatching {
        val file = File(path)
        if (!file.isFile) return@runCatching null
        readBytes(file.readBytes())
    }.getOrNull()

    actual fun readBytes(bytes: ByteArray): ImageSizePx? = runCatching {
        if (bytes.isEmpty()) return@runCatching null
        Data.makeFromBytes(bytes).use(::decodeSize)
    }.getOrNull()

    private fun decodeSize(data: Data): ImageSizePx? = Codec.makeFromData(data).use { codec ->
        val info = codec.imageInfo
        if (info.width <= 0 || info.height <= 0) return null
        val swapped = when (codec.encodedOrigin) {
            EncodedOrigin.LEFT_TOP,
            EncodedOrigin.RIGHT_TOP,
            EncodedOrigin.RIGHT_BOTTOM,
            EncodedOrigin.LEFT_BOTTOM,
            -> true
            else -> false
        }
        if (swapped) ImageSizePx(info.height, info.width) else ImageSizePx(info.width, info.height)
    }
}
