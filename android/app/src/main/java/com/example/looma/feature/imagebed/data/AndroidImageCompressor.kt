package com.example.looma.feature.imagebed.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.example.looma.feature.imagebed.domain.DetectedImageFormat
import com.example.looma.feature.imagebed.domain.ImageFormatSniffer
import com.example.looma.feature.imagebed.domain.S3UploadOptions
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

data class CompressedImage(
    val bytes: ByteArray,
    val extension: String,
    val mimeType: String,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CompressedImage) return false
        return bytes.contentEquals(other.bytes) &&
            extension == other.extension &&
            mimeType == other.mimeType
    }

    override fun hashCode(): Int {
        var result = bytes.contentHashCode()
        result = 31 * result + extension.hashCode()
        result = 31 * result + mimeType.hashCode()
        return result
    }
}

class AndroidImageCompressor {
    fun compress(
        bytes: ByteArray,
        format: DetectedImageFormat,
        quality: Int,
        convertToWebp: Boolean,
    ): CompressedImage {
        val original = CompressedImage(bytes, format.extension, format.mimeType)
        if (format.extension == "gif") return original
        if (format.extension == "webp" && ImageFormatSniffer.isAnimatedWebp(bytes)) return original
        if (!convertToWebp && (format.extension == "bmp" || format.extension == "png")) return original

        val clampedQuality = quality.coerceIn(S3UploadOptions.COMPRESS_QUALITY_RANGE)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        } catch (_: Exception) {
            return original
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return original

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, MAX_DIMENSION_PX)
        }
        val decoded = try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
        } catch (_: OutOfMemoryError) {
            return original
        } catch (_: Exception) {
            return original
        } ?: return original

        var activeBitmap = decoded
        return try {
            val matrix = exifMatrix(bytes)
            if (!matrix.isIdentity) {
                val oriented = Bitmap.createBitmap(
                    decoded,
                    0,
                    0,
                    decoded.width,
                    decoded.height,
                    matrix,
                    true,
                )
                if (oriented !== decoded) {
                    decoded.recycle()
                    activeBitmap = oriented
                }
            }

            val target = if (convertToWebp) {
                Triple(webpFormat(), "webp", "image/webp")
            } else {
                when (format.extension) {
                    "jpg", "jpeg" -> Triple(Bitmap.CompressFormat.JPEG, "jpg", "image/jpeg")
                    "webp" -> Triple(webpFormat(), "webp", "image/webp")
                    else -> return original
                }
            }
            val output = ByteArrayOutputStream()
            val ok = activeBitmap.compress(target.first, clampedQuality, output)
            if (!ok) return original
            val compressedBytes = output.toByteArray()
            if (compressedBytes.isEmpty()) return original
            if (!convertToWebp && compressedBytes.size >= bytes.size) {
                return original
            }
            CompressedImage(compressedBytes, target.second, target.third)
        } catch (_: OutOfMemoryError) {
            original
        } catch (_: Exception) {
            original
        } finally {
            if (!activeBitmap.isRecycled) {
                activeBitmap.recycle()
            }
        }
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxDimension: Int): Int {
        var sampleSize = 1
        while ((width / sampleSize) > maxDimension || (height / sampleSize) > maxDimension) {
            sampleSize *= 2
        }
        return sampleSize
    }

    private fun exifMatrix(bytes: ByteArray): Matrix {
        val orientation = runCatching {
            ExifInterface(ByteArrayInputStream(bytes))
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        return Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                    setRotate(180f)
                    postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    setRotate(90f)
                    postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    setRotate(-90f)
                    postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
            }
        }
    }

    private fun webpFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }

    private companion object {
        const val MAX_DIMENSION_PX = 4096
    }
}
