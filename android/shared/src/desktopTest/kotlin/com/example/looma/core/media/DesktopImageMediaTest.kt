package com.example.looma.core.media

import java.io.ByteArrayOutputStream
import java.io.File
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopImageMediaTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createSolidPng(width: Int, height: Int): ByteArray {
        return Surface.makeRasterN32Premul(width, height).use { surface ->
            Paint().use { paint ->
                paint.color = Color.makeRGB(40, 120, 210)
                surface.canvas.drawRect(Rect.makeWH(width.toFloat(), height.toFloat()), paint)
            }
            surface.makeImageSnapshot().use { image ->
                image.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes }
            }
        }
    }

    private fun createAnimatedWebpStub(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(30, 0, 0, 0))
        out.write("WEBP".toByteArray(Charsets.US_ASCII))
        out.write("VP8X".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(10, 0, 0, 0))
        out.write(byteArrayOf(0x02, 0, 0, 0, 0, 0, 0, 0, 0, 0))
        out.write("ANIM".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(6, 0, 0, 0))
        out.write(byteArrayOf(0, 0, 0, 0, 0, 0))
        return out.toByteArray()
    }

    @Test
    fun skikoImageCompressorConvertsPngToWebpAndBypassesAnimatedGifAndWebp() {
        val compressor = ImageCompressor()

        val pngBytes = createSolidPng(64, 32)
        val converted = compressor.compress(
            bytes = pngBytes,
            extension = "png",
            mimeType = "image/png",
            quality = 80,
            convertToWebp = true,
        )
        assertEquals("webp", converted.extension)
        assertEquals("image/webp", converted.mimeType)
        assertTrue(ImageFormatUtils.isWebpHeader(converted.bytes))

        val gifBytes = "GIF89a\u0001\u0000\u0001\u0000\u0080\u0000\u0000\u0000\u0000\u0000\u00ff\u00ff\u00ff!".toByteArray(Charsets.ISO_8859_1)
        val gifResult = compressor.compress(
            bytes = gifBytes,
            extension = "gif",
            mimeType = "image/gif",
            quality = 75,
            convertToWebp = true,
        )
        assertEquals("gif", gifResult.extension)
        assertEquals("image/gif", gifResult.mimeType)
        assertArrayEquals(gifBytes, gifResult.bytes)

        val animatedWebpBytes = createAnimatedWebpStub()
        assertTrue(ImageFormatUtils.isAnimatedWebp(animatedWebpBytes))
        val webpResult = compressor.compress(
            bytes = animatedWebpBytes,
            extension = "webp",
            mimeType = "image/webp",
            quality = 75,
            convertToWebp = true,
        )
        assertEquals("webp", webpResult.extension)
        assertEquals("image/webp", webpResult.mimeType)
        assertArrayEquals(animatedWebpBytes, webpResult.bytes)
    }

    @Test
    fun skikoImageDimensionsReadsFromBytesAndLocalFile() {
        val pngBytes = createSolidPng(120, 80)
        val fromBytes = ImageDimensions.readBytes(pngBytes)
        assertNotNull(fromBytes)
        assertEquals(120, fromBytes!!.width)
        assertEquals(80, fromBytes.height)
        assertEquals(1.5f, fromBytes.aspectRatio, 0.001f)

        val file = File(tempFolder.newFolder(), "sample.png").apply { writeBytes(pngBytes) }
        val fromFile = ImageDimensions.readLocalFile(file.absolutePath)
        assertEquals(ImageSizePx(120, 80), fromFile)

        assertNull(ImageDimensions.readBytes(byteArrayOf(1, 2, 3, 4)))
        assertNull(ImageDimensions.readLocalFile(File(tempFolder.root, "missing.png").absolutePath))
    }
}
