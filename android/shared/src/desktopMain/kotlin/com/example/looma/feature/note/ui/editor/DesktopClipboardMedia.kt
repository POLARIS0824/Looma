package com.example.looma.feature.note.ui.editor

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.asAwtTransferable
import com.example.looma.core.ui.picker.readBoundedFile
import com.example.looma.feature.imagebed.api.ImageInsertFailure
import com.example.looma.feature.imagebed.api.MAX_IMAGE_BYTES
import com.example.looma.feature.imagebed.api.PickedMedia
import java.awt.Image
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.Locale
import javax.imageio.ImageIO
import javax.swing.ImageIcon
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val SUPPORTED_CLIPBOARD_IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")

internal sealed interface DesktopClipboardPayload {
    data class MediaBatch(val items: List<EditorMediaPasteItem>) : DesktopClipboardPayload
    data class PlainText(val text: String) : DesktopClipboardPayload
    data object Empty : DesktopClipboardPayload
}

@OptIn(ExperimentalComposeUiApi::class)
internal suspend fun readClipboardPayload(
    clipboard: Clipboard,
    allowMedia: Boolean,
    maxImageBytes: Int = MAX_IMAGE_BYTES,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
): DesktopClipboardPayload {
    val entry = try {
        clipboard.getClipEntry()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        return DesktopClipboardPayload.Empty
    } ?: return DesktopClipboardPayload.Empty
    val transferable = runCatching { entry.asAwtTransferable }.getOrNull() ?: return DesktopClipboardPayload.Empty
    return extractClipboardPayload(
        transferable = transferable,
        allowMedia = allowMedia,
        maxImageBytes = maxImageBytes,
        ioDispatcher = ioDispatcher,
    )
}

internal suspend fun extractClipboardPayload(
    transferable: Transferable,
    allowMedia: Boolean,
    maxImageBytes: Int = MAX_IMAGE_BYTES,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
): DesktopClipboardPayload {
    if (allowMedia) {
        if (transferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
            val files = runCatching {
                val raw = transferable.getTransferData(DataFlavor.javaFileListFlavor)
                (raw as? List<*>)?.filterIsInstance<File>().orEmpty()
            }.getOrDefault(emptyList())
            if (files.isNotEmpty()) {
                val hasSupportedImage = files.any { file ->
                    file.isFile && file.extension.lowercase(Locale.ROOT) in SUPPORTED_CLIPBOARD_IMAGE_EXTENSIONS
                }
                val hasStringFallback = transferable.isDataFlavorSupported(DataFlavor.stringFlavor)
                if (hasSupportedImage || !hasStringFallback) {
                    val items = withContext(ioDispatcher) {
                        files.map { file -> readClipboardImageFile(file, maxImageBytes) }
                    }
                    return DesktopClipboardPayload.MediaBatch(items)
                }
            }
        }
        if (transferable.isDataFlavorSupported(DataFlavor.imageFlavor)) {
            val plainText = readPlainText(transferable)
            if (!plainText.isNullOrBlank()) {
                return DesktopClipboardPayload.PlainText(plainText)
            }
            val image = runCatching {
                transferable.getTransferData(DataFlavor.imageFlavor) as? Image
            }.getOrNull()
            if (image != null) {
                val item = withContext(ioDispatcher) {
                    encodeAwtImageToPasteItem(image, maxImageBytes)
                }
                return DesktopClipboardPayload.MediaBatch(listOf(item))
            }
        }
    }
    val text = readPlainText(transferable)
    if (!text.isNullOrEmpty()) {
        return DesktopClipboardPayload.PlainText(text)
    }
    return DesktopClipboardPayload.Empty
}

private fun readPlainText(transferable: Transferable): String? {
    if (!transferable.isDataFlavorSupported(DataFlavor.stringFlavor)) return null
    return runCatching {
        transferable.getTransferData(DataFlavor.stringFlavor) as? String
    }.getOrNull()
}

internal fun encodeAwtImageToPasteItem(
    image: Image,
    maxImageBytes: Int = MAX_IMAGE_BYTES,
): EditorMediaPasteItem {
    val buffered = toBufferedImage(image)
        ?: return EditorMediaPasteItem.Failed(ImageInsertFailure.Unsupported)
    val sink = ByteArrayOutputStream()
    val bounded = BoundedByteOutputStream(sink, maxImageBytes)
    val written = try {
        ImageIO.write(buffered, "png", bounded)
    } catch (_: BoundedPngExceededException) {
        return EditorMediaPasteItem.Failed(ImageInsertFailure.ImageTooLarge)
    } catch (_: OutOfMemoryError) {
        return EditorMediaPasteItem.Failed(ImageInsertFailure.ImageTooLarge)
    } catch (e: IOException) {
        if (bounded.exceeded) {
            return EditorMediaPasteItem.Failed(ImageInsertFailure.ImageTooLarge)
        }
        return EditorMediaPasteItem.Failed(ImageInsertFailure.Storage, e.message)
    } catch (e: Exception) {
        if (bounded.exceeded) {
            return EditorMediaPasteItem.Failed(ImageInsertFailure.ImageTooLarge)
        }
        return EditorMediaPasteItem.Failed(ImageInsertFailure.Unknown, e.message)
    }
    if (bounded.exceeded) {
        return EditorMediaPasteItem.Failed(ImageInsertFailure.ImageTooLarge)
    }
    if (!written) {
        return EditorMediaPasteItem.Failed(ImageInsertFailure.Unsupported)
    }
    val bytes = sink.toByteArray()
    if (bytes.isEmpty()) {
        return EditorMediaPasteItem.Failed(ImageInsertFailure.Unsupported)
    }
    return EditorMediaPasteItem.Media(
        PickedMedia(
            bytes = bytes,
            displayName = "clipboard.png",
            mimeType = "image/png",
        ),
    )
}

internal fun readClipboardImageFile(
    file: File,
    maxImageBytes: Int = MAX_IMAGE_BYTES,
): EditorMediaPasteItem {
    if (!file.isFile) {
        return EditorMediaPasteItem.Failed(ImageInsertFailure.Unsupported, file.name)
    }
    if (!file.canRead()) {
        return EditorMediaPasteItem.Failed(ImageInsertFailure.Storage, file.name)
    }
    val ext = file.extension.lowercase(Locale.ROOT)
    if (ext !in SUPPORTED_CLIPBOARD_IMAGE_EXTENSIONS) {
        return EditorMediaPasteItem.Failed(ImageInsertFailure.Unsupported, file.name)
    }
    return try {
        val content = readBoundedFile(file, maxImageBytes)
        if (content == null) {
            EditorMediaPasteItem.Failed(ImageInsertFailure.ImageTooLarge, file.name)
        } else {
            EditorMediaPasteItem.Media(
                PickedMedia(
                    bytes = content.bytes,
                    displayName = content.displayName,
                    mimeType = content.mimeType,
                ),
            )
        }
    } catch (e: IOException) {
        EditorMediaPasteItem.Failed(ImageInsertFailure.Storage, e.message)
    } catch (e: Exception) {
        EditorMediaPasteItem.Failed(ImageInsertFailure.Unknown, e.message)
    }
}

private fun toBufferedImage(image: Image): BufferedImage? {
    if (image is BufferedImage) {
        if (image.width <= 0 || image.height <= 0) return null
        return image
    }
    var width = image.getWidth(null)
    var height = image.getHeight(null)
    if (width <= 0 || height <= 0) {
        val icon = ImageIcon(image)
        width = icon.iconWidth
        height = icon.iconHeight
    }
    if (width <= 0 || height <= 0) return null
    val copy = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
    val graphics = copy.createGraphics()
    try {
        graphics.drawImage(image, 0, 0, null)
    } finally {
        graphics.dispose()
    }
    return copy
}

private class BoundedPngExceededException : IOException()

private class BoundedByteOutputStream(
    private val delegate: ByteArrayOutputStream,
    private val maxBytes: Int,
) : OutputStream() {
    private var written = 0
    var exceeded: Boolean = false
        private set

    override fun write(b: Int) {
        if (written + 1 > maxBytes) {
            exceeded = true
            throw BoundedPngExceededException()
        }
        delegate.write(b)
        written += 1
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (len <= 0) return
        if (written + len > maxBytes) {
            exceeded = true
            throw BoundedPngExceededException()
        }
        delegate.write(b, off, len)
        written += len
    }
}
