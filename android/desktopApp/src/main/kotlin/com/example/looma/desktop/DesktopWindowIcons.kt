package com.example.looma.desktop

import java.awt.GraphicsEnvironment
import java.awt.Image
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO

internal object DesktopWindowIcons {
    private const val ICO_HEADER_BYTES = 6
    private const val ICO_ENTRY_BYTES = 16
    private const val ICO_TYPE_ICON = 1
    private const val BUNDLED_ICO_RESOURCE_PATH = "windows/Looma.ico"
    private const val PACKAGED_ICO_FILE_NAME = "Looma.ico"
    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(),
        0x50,
        0x4E,
        0x47,
        0x0D,
        0x0A,
        0x1A,
        0x0A,
    )

    fun loadWindowIcons(
        isHeadless: Boolean = GraphicsEnvironment.isHeadless(),
        resourcesDir: String? = System.getProperty("compose.application.resources.dir"),
        readClasspathResource: (String) -> ByteArray? = ::readClasspathBytes,
    ): List<Image> {
        if (isHeadless) return emptyList()
        val bytes = readPackagedIconBytes(resourcesDir)
            ?: runCatching { readClasspathResource(BUNDLED_ICO_RESOURCE_PATH) }.getOrNull()
            ?: return emptyList()
        return decodeIcoImages(bytes)
    }

    fun decodeIcoImages(bytes: ByteArray): List<BufferedImage> {
        if (bytes.size < ICO_HEADER_BYTES) return emptyList()
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val reserved = buffer.getShort(0).toInt() and 0xFFFF
        val type = buffer.getShort(2).toInt() and 0xFFFF
        val count = buffer.getShort(4).toInt() and 0xFFFF
        if (reserved != 0 || type != ICO_TYPE_ICON || count <= 0) return emptyList()
        val directoryEnd = ICO_HEADER_BYTES + count.toLong() * ICO_ENTRY_BYTES
        if (directoryEnd > bytes.size) return emptyList()

        val images = ArrayList<BufferedImage>(count)
        for (index in 0 until count) {
            val entryOffset = ICO_HEADER_BYTES + index * ICO_ENTRY_BYTES
            val frameSize = buffer.getInt(entryOffset + 8).toLong() and 0xFFFFFFFFL
            val frameOffset = buffer.getInt(entryOffset + 12).toLong() and 0xFFFFFFFFL
            if (frameSize <= 0L || frameOffset < directoryEnd || frameOffset + frameSize > bytes.size) {
                continue
            }
            val start = frameOffset.toInt()
            val length = frameSize.toInt()
            if (!hasPngSignature(bytes, start, length)) {
                continue
            }
            val decoded = runCatching {
                ByteArrayInputStream(bytes, start, length).use { input ->
                    ImageIO.read(input)
                }
            }.getOrNull()
            if (decoded != null) {
                images.add(decoded)
            }
        }
        return images.sortedBy { it.width }
    }

    private fun readPackagedIconBytes(resourcesDir: String?): ByteArray? {
        if (resourcesDir.isNullOrBlank()) return null
        return runCatching {
            val file = File(resourcesDir, PACKAGED_ICO_FILE_NAME)
            if (file.isFile) file.readBytes() else null
        }.getOrNull()
    }

    private fun readClasspathBytes(path: String): ByteArray? = runCatching {
        DesktopWindowIcons::class.java.classLoader?.getResourceAsStream(path)?.use { it.readBytes() }
    }.getOrNull()

    private fun hasPngSignature(bytes: ByteArray, offset: Int, length: Int): Boolean {
        if (length < PNG_SIGNATURE.size) return false
        for (i in PNG_SIGNATURE.indices) {
            if (bytes[offset + i] != PNG_SIGNATURE[i]) return false
        }
        return true
    }
}
