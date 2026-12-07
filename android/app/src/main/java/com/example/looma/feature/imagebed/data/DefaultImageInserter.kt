package com.example.looma.feature.imagebed.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.removeMarkdownSuffix
import com.example.looma.core.note.NoteStore
import com.example.looma.feature.imagebed.api.ImageInsertFailure
import com.example.looma.feature.imagebed.api.ImageInsertResult
import com.example.looma.feature.imagebed.api.ImageInserter
import com.example.looma.feature.imagebed.domain.ImageFormatSniffer
import com.example.looma.feature.imagebed.domain.ImageUploadTarget
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class DefaultImageInserter(
    private val context: Context,
    private val notes: NoteStore,
    private val preferences: ImageBedPreferences,
    private val s3Uploader: S3ImageBedUploader,
) : ImageInserter {
    override suspend fun insert(image: Uri, note: NoteId): ImageInsertResult = withContext(Dispatchers.IO) {
        try {
            val mimeType = context.contentResolver.getType(image)
            val displayName = queryDisplayName(image)
            val bytes = readBytes(image)
            val detected = ImageFormatSniffer.detect(mimeType, bytes, displayName)
                ?: return@withContext ImageInsertResult.Failed(ImageInsertFailure.Unsupported)
            val settings = preferences.settings.first()
            when (settings.target) {
                ImageUploadTarget.LocalAttachment -> {
                    val stem = sha256Hex(bytes).take(16)
                    saveAttachment(stem, detected.extension, bytes, note)
                }
                ImageUploadTarget.ImageBed -> {
                    val noteTitle = note.path.relativePath.substringAfterLast('/').removeMarkdownSuffix()
                    val snippet = s3Uploader.uploadDetectedBytes(
                        bytes = bytes,
                        detected = detected,
                        config = settings.s3,
                        fileName = displayName,
                        noteTitle = noteTitle,
                    )
                    ImageInsertResult.Inserted(snippet)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ImageBedUploadException) {
            ImageInsertResult.Failed(e.failure, e.detail)
        } catch (e: IOException) {
            ImageInsertResult.Failed(ImageInsertFailure.Storage, e.message)
        } catch (e: Exception) {
            ImageInsertResult.Failed(ImageInsertFailure.Unknown, e.message)
        }
    }

    private suspend fun saveAttachment(
        stem: String,
        extension: String,
        bytes: ByteArray,
        note: NoteId,
    ): ImageInsertResult = try {
        var cachedAppSettings: ObsidianAppSettings? = null
        val reference = notes.writeAttachment(
            vaultId = note.vaultId,
            bytes = bytes,
            selectTarget = { root ->
                val appSettings = ObsidianAttachmentRules.readAppSettings(root)
                cachedAppSettings = appSettings
                val targetDir = ObsidianAttachmentRules.resolveAttachmentDirectory(root, note.path, appSettings)
                if (!targetDir.isDirectory && !targetDir.mkdirs()) {
                    throw ImageBedUploadException(ImageInsertFailure.Storage)
                }
                ObsidianAttachmentRules.selectAttachmentFile(
                    root = root,
                    targetDir = targetDir,
                    stem = stem,
                    extension = extension,
                    bytes = bytes,
                )
            },
            formatResult = { root, file ->
                val appSettings = cachedAppSettings ?: ObsidianAttachmentRules.readAppSettings(root)
                ObsidianAttachmentRules.resolveAttachmentReference(root, note.path, file, appSettings)
            },
        )
        ImageInsertResult.Inserted("![[$reference]]")
    } catch (e: CancellationException) {
        throw e
    } catch (e: ImageBedUploadException) {
        throw e
    } catch (e: Exception) {
        ImageInsertResult.Failed(ImageInsertFailure.Storage, e.message)
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index)?.takeIf { it.isNotBlank() } else null
            } else {
                null
            }
        }
    }.getOrNull()

    private fun readBytes(uri: Uri): ByteArray {
        val stream = try {
            context.contentResolver.openInputStream(uri)
        } catch (e: Exception) {
            throw ImageBedUploadException(ImageInsertFailure.Storage, e.message, e)
        } ?: throw ImageBedUploadException(ImageInsertFailure.Storage)
        return stream.use { input ->
            val buffer = ByteArray(16 * 1024)
            val output = ByteArrayOutputStream()
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > MAX_IMAGE_BYTES) {
                    throw ImageBedUploadException(ImageInsertFailure.ImageTooLarge)
                }
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val hexChars = "0123456789abcdef"
        return buildString(digest.size * 2) {
            for (byte in digest) {
                val value = byte.toInt() and 0xFF
                append(hexChars[value ushr 4])
                append(hexChars[value and 0x0F])
            }
        }
    }
}
