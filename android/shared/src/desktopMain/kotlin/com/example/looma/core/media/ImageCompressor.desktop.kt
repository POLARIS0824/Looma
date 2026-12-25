package com.example.looma.core.media

import kotlin.math.roundToInt
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface

actual class ImageCompressor actual constructor() {
    actual fun compress(
        bytes: ByteArray,
        extension: String,
        mimeType: String,
        quality: Int,
        convertToWebp: Boolean,
    ): CompressedImage {
        val original = CompressedImage(bytes, extension, mimeType)
        if (extension == "gif") return original
        if (extension == "webp" && ImageFormatUtils.isAnimatedWebp(bytes)) return original
        if (!convertToWebp && (extension == "bmp" || extension == "png")) return original

        val clampedQuality = quality.coerceIn(MIN_QUALITY, MAX_QUALITY)
        val target = if (convertToWebp) {
            Triple(EncodedImageFormat.WEBP, "webp", "image/webp")
        } else {
            when (extension) {
                "jpg", "jpeg" -> Triple(EncodedImageFormat.JPEG, "jpg", "image/jpeg")
                "webp" -> Triple(EncodedImageFormat.WEBP, "webp", "image/webp")
                else -> return original
            }
        }

        return try {
            val isAnimated = Data.makeFromBytes(bytes).use { data ->
                Codec.makeFromData(data).use { codec ->
                    codec.frameCount > 1
                }
            }
            if (isAnimated) return original

            Image.makeFromEncoded(bytes).use { decoded ->
                val width = decoded.width
                val height = decoded.height
                if (width <= 0 || height <= 0) return original

                val encoded = if (width > MAX_DIMENSION_PX || height > MAX_DIMENSION_PX) {
                    val scale = minOf(
                        MAX_DIMENSION_PX.toDouble() / width,
                        MAX_DIMENSION_PX.toDouble() / height,
                    )
                    val targetW = (width * scale).roundToInt().coerceAtLeast(1)
                    val targetH = (height * scale).roundToInt().coerceAtLeast(1)
                    Surface.makeRasterN32Premul(targetW, targetH).use { surface ->
                        surface.canvas.drawImageRect(
                            image = decoded,
                            src = Rect.makeWH(width.toFloat(), height.toFloat()),
                            dst = Rect.makeWH(targetW.toFloat(), targetH.toFloat()),
                            samplingMode = SamplingMode.MITCHELL,
                            paint = null,
                            strict = true,
                        )
                        surface.makeImageSnapshot().use { resized ->
                            resized.encodeToData(target.first, clampedQuality)?.use { it.bytes }
                        }
                    }
                } else {
                    decoded.encodeToData(target.first, clampedQuality)?.use { it.bytes }
                } ?: return original

                if (encoded.isEmpty()) return original
                if (!convertToWebp && encoded.size >= bytes.size) {
                    return original
                }
                CompressedImage(encoded, target.second, target.third)
            }
        } catch (_: OutOfMemoryError) {
            original
        } catch (_: Throwable) {
            original
        }
    }

    private companion object {
        const val MAX_DIMENSION_PX = 4096
        const val MIN_QUALITY = 50
        const val MAX_QUALITY = 95
    }
}
