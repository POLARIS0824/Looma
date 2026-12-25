package com.example.looma.core.vault

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.WString
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import java.awt.GraphicsEnvironment
import java.io.File
import java.nio.file.Files
import javax.swing.JFileChooser

actual class VaultStorageAccess() {
    actual fun hasAccess(): Boolean = true

    actual fun problemWith(directory: File): VaultProblem? {
        val canonical = runCatching { directory.canonicalFile }.getOrNull() ?: return VaultProblem.Missing
        if (!canonical.exists() || !canonical.isDirectory) return VaultProblem.Missing
        val path = canonical.toPath()
        if (!canonical.canRead() || !canonical.canWrite() || !Files.isReadable(path) || !Files.isWritable(path)) {
            return VaultProblem.NotReadWritable
        }
        return null
    }

    fun pickVaultDirectory(
        initialDirectory: File? = null,
        title: String = "Select Vault Directory",
    ): File? {
        if (isWindows()) {
            return pickWindowsFolder(title)
        }
        if (GraphicsEnvironment.isHeadless()) return null
        val chooser = JFileChooser(initialDirectory?.takeIf { it.isDirectory }).apply {
            dialogTitle = title
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            isAcceptAllFileFilterUsed = false
        }
        return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
            chooser.selectedFile?.canonicalFile
        } else {
            null
        }
    }

    private fun isWindows(): Boolean =
        System.getProperty("os.name").orEmpty().lowercase().contains("win")

    private fun pickWindowsFolder(title: String): File? = runCatching {
        val comInit = Ole32.INSTANCE.CoInitializeEx(Pointer.NULL, Ole32.COINIT_APARTMENTTHREADED)
        val shouldUninit = comInit.toInt() == 0 || comInit.toInt() == 1
        try {
            val browseInfo = BrowseInfoW().apply {
                hwndOwner = null
                pidlRoot = null
                pszDisplayName = CharArray(MAX_PATH_CHARS)
                lpszTitle = WString(title)
                ulFlags = BIF_RETURNONLYFSDIRS or BIF_NEWDIALOGSTYLE
                lpfn = null
                lParam = 0
                iImage = 0
            }
            val pidl = WinShell32.INSTANCE.SHBrowseForFolderW(browseInfo) ?: return@runCatching null
            try {
                val pathBuffer = CharArray(MAX_EXTENDED_PATH_CHARS)
                val ok = WinShell32.INSTANCE.SHGetPathFromIDListW(pidl, pathBuffer)
                if (!ok) return@runCatching null
                val raw = Native.toString(pathBuffer).trim()
                raw.takeIf { it.isNotEmpty() }?.let { File(it).canonicalFile }
            } finally {
                Ole32.INSTANCE.CoTaskMemFree(pidl)
            }
        } finally {
            if (shouldUninit) {
                Ole32.INSTANCE.CoUninitialize()
            }
        }
    }.getOrNull()

    @Structure.FieldOrder(
        "hwndOwner",
        "pidlRoot",
        "pszDisplayName",
        "lpszTitle",
        "ulFlags",
        "lpfn",
        "lParam",
        "iImage",
    )
    internal open class BrowseInfoW : Structure() {
        @JvmField var hwndOwner: WinDef.HWND? = null
        @JvmField var pidlRoot: Pointer? = null
        @JvmField var pszDisplayName: CharArray = CharArray(MAX_PATH_CHARS)
        @JvmField var lpszTitle: WString? = null
        @JvmField var ulFlags: Int = 0
        @JvmField var lpfn: Pointer? = null
        @JvmField var lParam: Long = 0
        @JvmField var iImage: Int = 0
    }

    internal interface WinShell32 : StdCallLibrary {
        fun SHBrowseForFolderW(lpbi: BrowseInfoW): Pointer?
        fun SHGetPathFromIDListW(pidl: Pointer, pszPath: CharArray): Boolean

        companion object {
            val INSTANCE: WinShell32 by lazy {
                Native.load("shell32", WinShell32::class.java, W32APIOptions.UNICODE_OPTIONS)
            }
        }
    }

    private companion object {
        const val BIF_RETURNONLYFSDIRS = 0x00000001
        const val BIF_NEWDIALOGSTYLE = 0x00000040
        const val MAX_PATH_CHARS = 260
        const val MAX_EXTENDED_PATH_CHARS = 32768
    }
}
