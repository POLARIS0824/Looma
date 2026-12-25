package com.example.looma.core.vault

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import androidx.core.content.ContextCompat
import java.io.File

actual class VaultStorageAccess(context: Context) {
    private val appContext = context.applicationContext

    actual fun hasAccess(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        LEGACY_PERMISSIONS.all {
            ContextCompat.checkSelfPermission(appContext, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun resolveVaultDirectory(uri: Uri): File? {
        val documentId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
        val root = storageRoot()
        val candidate = when (uri.authority) {
            EXTERNAL_STORAGE_AUTHORITY -> externalStorageDirectory(documentId, root)
            DOWNLOADS_AUTHORITY -> downloadsDirectory(documentId, root)
            else -> null
        } ?: return null
        return runCatching { candidate.canonicalFile }.getOrNull()?.takeIf { it.isStrictlyInside(root) }
    }

    private fun externalStorageDirectory(documentId: String, root: File): File? {
        val volume = documentId.substringBefore(':')
        val relativePath = documentId.substringAfter(':', "")
        if (!volume.equals(PRIMARY_VOLUME, ignoreCase = true) || relativePath.isBlank()) return null
        return File(root, relativePath)
    }

    private fun downloadsDirectory(documentId: String, root: File): File? {
        if (documentId == DOWNLOADS_DOCUMENT_ID) return File(root, Environment.DIRECTORY_DOWNLOADS)
        if (!documentId.startsWith(RAW_PREFIX)) return null
        val rawPath = documentId.removePrefix(RAW_PREFIX)
        if (rawPath.isBlank()) return null
        return File(rawPath)
    }

    actual fun problemWith(directory: File): VaultProblem? {
        if (!hasAccess()) return VaultProblem.NoPermission
        if (!Environment.getExternalStorageDirectory().exists()) return VaultProblem.NotMounted
        val canonical = runCatching { directory.canonicalFile }.getOrNull() ?: return VaultProblem.Missing
        if (!canonical.isStrictlyInside(storageRoot())) return VaultProblem.OutsidePrimaryStorage
        if (!canonical.isDirectory) return VaultProblem.Missing
        if (!canonical.canRead() || !canonical.canWrite()) return VaultProblem.NotReadWritable
        return null
    }

    private fun storageRoot(): File = Environment.getExternalStorageDirectory().canonicalFile

    private fun File.isStrictlyInside(root: File): Boolean = this != root && toPath().startsWith(root.toPath())

    companion object {
        private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
        private const val DOWNLOADS_AUTHORITY = "com.android.providers.downloads.documents"
        private const val DOWNLOADS_DOCUMENT_ID = "downloads"
        private const val RAW_PREFIX = "raw:"
        private const val PRIMARY_VOLUME = "primary"

        val LEGACY_PERMISSIONS: Array<String> = arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        )
    }
}
