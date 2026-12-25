package com.example.looma.core.media

import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream

actual object ImageDimensions {
    actual fun readLocalFile(path: String): ImageSizePx? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        val rotation = when (bounds.outMimeType) {
            "image/jpeg", "image/webp", "image/heic", "image/heif" ->
                runCatching { ExifInterface(path).rotationDegrees }.getOrDefault(0)
            else -> 0
        }
        orientedSize(bounds.outWidth, bounds.outHeight, rotation)
    }.getOrNull()

    actual fun readBytes(bytes: ByteArray): ImageSizePx? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        val rotation = when (bounds.outMimeType) {
            "image/jpeg", "image/webp", "image/heic", "image/heif" ->
                runCatching { ExifInterface(ByteArrayInputStream(bytes)).rotationDegrees }.getOrDefault(0)
            else -> 0
        }
        orientedSize(bounds.outWidth, bounds.outHeight, rotation)
    }.getOrNull()

    private fun orientedSize(width: Int, height: Int, rotationDegrees: Int): ImageSizePx =
        if (rotationDegrees % 180 == 0) ImageSizePx(width, height) else ImageSizePx(height, width)
}
