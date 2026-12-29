package com.example.looma.core.vault

import com.example.looma.core.platform.Win32ComConstants
import com.example.looma.core.platform.Win32DialogResult
import com.example.looma.core.platform.isWindowsOs
import com.example.looma.core.platform.resolveActiveOwnerWindow
import com.example.looma.core.platform.resolveOwnerHwnd
import com.example.looma.core.platform.runOnComStaThread
import com.example.looma.core.platform.showWin32FolderOpenDialog
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.WString
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import java.awt.GraphicsEnvironment
import java.awt.Window
import java.io.File
import java.nio.file.Files
import javax.swing.JFileChooser
import javax.swing.SwingUtilities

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
        ownerWindow: Window? = null,
    ): File? {
        if (GraphicsEnvironment.isHeadless()) return null
        if (isWindowsOs()) {
            return pickWindowsFolder(initialDirectory, title, ownerWindow)
        }
        return runOnEdt {
            val resolvedOwner = ownerWindow ?: resolveActiveOwnerWindow()
            val chooser = JFileChooser(initialDirectory?.takeIf { it.isDirectory }).apply {
                dialogTitle = title
                fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                isAcceptAllFileFilterUsed = false
            }
            if (chooser.showOpenDialog(resolvedOwner) == JFileChooser.APPROVE_OPTION) {
                chooser.selectedFile?.canonicalFile
            } else {
                null
            }
        }
    }

    private fun <T> runOnEdt(block: () -> T): T {
        if (SwingUtilities.isEventDispatchThread()) {
            return block()
        }
        var result: T? = null
        var failure: Throwable? = null
        SwingUtilities.invokeAndWait {
            try {
                result = block()
            } catch (t: Throwable) {
                failure = t
            }
        }
        failure?.let { throw it }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun pickWindowsFolder(
        initialDirectory: File?,
        title: String,
        ownerWindow: Window?,
    ): File? = when (val result = showWin32FolderOpenDialog(initialDirectory, title, ownerWindow)) {
        is Win32DialogResult.Picked -> result.file
        Win32DialogResult.Cancelled -> null
        Win32DialogResult.Unavailable -> pickWindowsFolderWithBrowseForFolder(title, ownerWindow)
    }

    private fun pickWindowsFolderWithBrowseForFolder(title: String, ownerWindow: Window?): File? {
        val ownerHwnd = resolveOwnerHwnd(ownerWindow)
        return runOnComStaThread<File?>(unavailableValue = null, cancelledValue = null) {
            val displayNameBuffer = Memory(MAX_PATH_CHARS * 2L).apply { clear() }
            val browseInfo = BrowseInfoW().apply {
                hwndOwner = ownerHwnd
                pidlRoot = null
                pszDisplayName = displayNameBuffer
                lpszTitle = WString(title)
                ulFlags = BROWSE_INFO_FLAGS
                lpfn = null
                lParam = WinDef.LPARAM(0)
                iImage = 0
            }
            val pidl = WinShell32.INSTANCE.SHBrowseForFolderW(browseInfo) ?: return@runOnComStaThread null
            try {
                val pathBuffer = CharArray(MAX_EXTENDED_PATH_CHARS)
                val ok = WinShell32.INSTANCE.SHGetPathFromIDListW(pidl, pathBuffer)
                if (!ok) return@runOnComStaThread null
                val raw = Native.toString(pathBuffer).trim()
                raw.takeIf { it.isNotEmpty() }?.let { File(it).canonicalFile }
            } finally {
                Ole32.INSTANCE.CoTaskMemFree(pidl)
            }
        }
    }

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
        @JvmField var pszDisplayName: Pointer? = null
        @JvmField var lpszTitle: WString? = null
        @JvmField var ulFlags: Int = 0
        @JvmField var lpfn: Pointer? = null
        @JvmField var lParam: WinDef.LPARAM = WinDef.LPARAM(0)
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

    internal companion object {
        const val BIF_RETURNONLYFSDIRS = 0x00000001
        const val BIF_EDITBOX = 0x00000010
        const val BIF_NEWDIALOGSTYLE = 0x00000040
        const val BROWSE_INFO_FLAGS = BIF_RETURNONLYFSDIRS or BIF_NEWDIALOGSTYLE or BIF_EDITBOX
        const val HRESULT_ERROR_CANCELLED = Win32ComConstants.HRESULT_ERROR_CANCELLED
        const val MAX_PATH_CHARS = 260
        const val MAX_EXTENDED_PATH_CHARS = 32768

        fun isUserCancelledHResult(hresult: Int): Boolean = Win32ComConstants.isUserCancelledHResult(hresult)
    }
}
