package com.example.looma.feature.imagebed.data

import com.example.looma.core.model.NoteId
import com.example.looma.core.model.removeMarkdownSuffix
import com.example.looma.core.note.NoteStore
import com.example.looma.feature.imagebed.api.ImageInsertFailure
import com.example.looma.feature.imagebed.api.ImageInsertResult
import com.example.looma.feature.imagebed.api.ImageInserter
import com.example.looma.feature.imagebed.api.PickedMedia
import com.example.looma.feature.imagebed.domain.ImageFormatSniffer
import com.example.looma.feature.imagebed.domain.ImageUploadTarget
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class DefaultImageInserter(
    private val notes: NoteStore,
    private val preferences: ImageBedPreferences,
    private val s3Uploader: S3ImageBedUploader,
) : ImageInserter {
    override suspend fun insert(media: PickedMedia, note: NoteId): ImageInsertResult = withContext(Dispatchers.IO) {
        try {
            val bytes = media.bytes
            if (bytes.size > MAX_IMAGE_BYTES) {
                return@withContext ImageInsertResult.Failed(ImageInsertFailure.ImageTooLarge)
            }
            val detected = ImageFormatSniffer.detect(media.mimeType, bytes, media.displayName)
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
                        fileName = media.displayName,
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
