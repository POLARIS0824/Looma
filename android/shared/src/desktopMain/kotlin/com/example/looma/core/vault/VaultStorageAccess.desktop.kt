package com.example.looma.core.vault

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.WString
import com.sun.jna.platform.win32.COM.COMUtils
import com.sun.jna.platform.win32.COM.Unknown
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.WTypes
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinError
import com.sun.jna.platform.win32.WinNT
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import java.awt.GraphicsEnvironment
import java.awt.KeyboardFocusManager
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
        if (isWindows()) {
            return pickWindowsFolder(initialDirectory, title, ownerWindow)
        }
        return runOnEdt {
            val resolvedOwner = ownerWindow ?: resolveActiveWindow()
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

    private fun isWindows(): Boolean =
        System.getProperty("os.name").orEmpty().lowercase().contains("win")

    private fun resolveActiveWindow(): Window? = runCatching {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
            ?: Window.getWindows().firstOrNull { it.isShowing && it.isDisplayable }
    }.getOrNull()

    private fun resolveOwnerHwnd(ownerWindow: Window?): WinDef.HWND? = runCatching {
        val target = ownerWindow ?: resolveActiveWindow()
        if (target != null && target.isDisplayable) {
            WinDef.HWND(Native.getComponentPointer(target))
        } else {
            null
        }
    }.getOrNull()

    private fun pickWindowsFolder(
        initialDirectory: File?,
        title: String,
        ownerWindow: Window?,
    ): File? = when (val result = pickWindowsFolderWithFileOpenDialog(initialDirectory, title, ownerWindow)) {
        is WindowsDialogResult.Picked -> result.file
        WindowsDialogResult.Cancelled -> null
        WindowsDialogResult.Unavailable -> pickWindowsFolderWithBrowseForFolder(title, ownerWindow)
    }

    private fun pickWindowsFolderWithFileOpenDialog(
        initialDirectory: File?,
        title: String,
        ownerWindow: Window?,
    ): WindowsDialogResult = runCatching {
        val comInit = Ole32.INSTANCE.CoInitializeEx(Pointer.NULL, Ole32.COINIT_APARTMENTTHREADED)
        val comInitCode = comInit.toInt()
        if (COMUtils.FAILED(comInit) && comInitCode != RPC_E_CHANGED_MODE) {
            return@runCatching WindowsDialogResult.Unavailable
        }
        val shouldUninit = comInitCode == WinError.S_OK.toInt() || comInitCode == WinError.S_FALSE.toInt()
        try {
            val dialogRef = PointerByReference()
            val createDialogHr = Ole32.INSTANCE.CoCreateInstance(
                CLSID_FILE_OPEN_DIALOG,
                null,
                WTypes.CLSCTX_INPROC_SERVER,
                IID_IFILE_OPEN_DIALOG,
                dialogRef,
            )
            val dialogPtr = dialogRef.value
            if (COMUtils.FAILED(createDialogHr) || dialogPtr == null) {
                return@runCatching WindowsDialogResult.Unavailable
            }
            val dialog = ComFileOpenDialog(dialogPtr)
            try {
                val optionsRef = IntByReference()
                val existingOptions = if (COMUtils.SUCCEEDED(dialog.getOptions(optionsRef))) optionsRef.value else 0
                val setOptionsHr = dialog.setOptions(
                    existingOptions or FOS_PICKFOLDERS or FOS_FORCEFILESYSTEM or FOS_PATHMUSTEXIST,
                )
                if (COMUtils.FAILED(setOptionsHr)) {
                    return@runCatching WindowsDialogResult.Unavailable
                }
                dialog.setTitle(WString(title))
                val existingDir = initialDirectory
                    ?.let { runCatching { it.canonicalFile }.getOrNull() }
                    ?.takeIf { it.exists() && it.isDirectory }
                if (existingDir != null) {
                    val folderItemRef = PointerByReference()
                    val folderHr = WinShell32.INSTANCE.SHCreateItemFromParsingName(
                        WString(existingDir.absolutePath),
                        null,
                        Guid.REFIID(IID_ISHELL_ITEM),
                        folderItemRef,
                    )
                    val folderItemPtr = folderItemRef.value
                    if (COMUtils.SUCCEEDED(folderHr) && folderItemPtr != null) {
                        val folderItem = ComShellItem(folderItemPtr)
                        try {
                            dialog.setFolder(folderItem.pointer)
                        } finally {
                            folderItem.Release()
                        }
                    }
                }
                val showHr = dialog.show(resolveOwnerHwnd(ownerWindow))
                if (isUserCancelledHResult(showHr.toInt())) {
                    return@runCatching WindowsDialogResult.Cancelled
                }
                if (COMUtils.FAILED(showHr)) {
                    return@runCatching WindowsDialogResult.Unavailable
                }
                val resultItemRef = PointerByReference()
                val resultHr = dialog.getResult(resultItemRef)
                val resultItemPtr = resultItemRef.value
                if (COMUtils.FAILED(resultHr) || resultItemPtr == null) {
                    return@runCatching WindowsDialogResult.Cancelled
                }
                val resultItem = ComShellItem(resultItemPtr)
                try {
                    val pathPtrRef = PointerByReference()
                    val displayNameHr = resultItem.getDisplayName(SIGDN_FILESYSPATH, pathPtrRef)
                    val pathPtr = pathPtrRef.value
                    if (COMUtils.FAILED(displayNameHr) || pathPtr == null) {
                        return@runCatching WindowsDialogResult.Cancelled
                    }
                    try {
                        val raw = pathPtr.getWideString(0).trim()
                        val selected = raw.takeIf { it.isNotEmpty() }?.let { File(it).canonicalFile }
                        if (selected != null) {
                            WindowsDialogResult.Picked(selected)
                        } else {
                            WindowsDialogResult.Cancelled
                        }
                    } finally {
                        Ole32.INSTANCE.CoTaskMemFree(pathPtr)
                    }
                } finally {
                    resultItem.Release()
                }
            } finally {
                dialog.Release()
            }
        } finally {
            if (shouldUninit) {
                Ole32.INSTANCE.CoUninitialize()
            }
        }
    }.getOrDefault(WindowsDialogResult.Unavailable)

    private fun pickWindowsFolderWithBrowseForFolder(title: String, ownerWindow: Window?): File? = runCatching {
        val comInit = Ole32.INSTANCE.CoInitializeEx(Pointer.NULL, Ole32.COINIT_APARTMENTTHREADED)
        val shouldUninit = comInit.toInt() == WinError.S_OK.toInt() || comInit.toInt() == WinError.S_FALSE.toInt()
        try {
            val displayNameBuffer = Memory(MAX_PATH_CHARS * 2L).apply { clear() }
            val browseInfo = BrowseInfoW().apply {
                hwndOwner = resolveOwnerHwnd(ownerWindow)
                pidlRoot = null
                pszDisplayName = displayNameBuffer
                lpszTitle = WString(title)
                ulFlags = BROWSE_INFO_FLAGS
                lpfn = null
                lParam = WinDef.LPARAM(0)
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

    private sealed interface WindowsDialogResult {
        data class Picked(val file: File) : WindowsDialogResult
        data object Cancelled : WindowsDialogResult
        data object Unavailable : WindowsDialogResult
    }

    private class ComFileOpenDialog(pvInstance: Pointer) : Unknown(pvInstance) {
        fun show(hwndOwner: WinDef.HWND?): WinNT.HRESULT =
            _invokeNativeObject(3, arrayOf(pointer, hwndOwner), WinNT.HRESULT::class.java) as WinNT.HRESULT

        fun setOptions(fos: Int): WinNT.HRESULT =
            _invokeNativeObject(9, arrayOf(pointer, fos), WinNT.HRESULT::class.java) as WinNT.HRESULT

        fun getOptions(pfos: IntByReference): WinNT.HRESULT =
            _invokeNativeObject(10, arrayOf(pointer, pfos), WinNT.HRESULT::class.java) as WinNT.HRESULT

        fun setFolder(psi: Pointer): WinNT.HRESULT =
            _invokeNativeObject(12, arrayOf(pointer, psi), WinNT.HRESULT::class.java) as WinNT.HRESULT

        fun setTitle(pszTitle: WString): WinNT.HRESULT =
            _invokeNativeObject(17, arrayOf(pointer, pszTitle), WinNT.HRESULT::class.java) as WinNT.HRESULT

        fun getResult(ppsi: PointerByReference): WinNT.HRESULT =
            _invokeNativeObject(20, arrayOf(pointer, ppsi), WinNT.HRESULT::class.java) as WinNT.HRESULT
    }

    private class ComShellItem(pvInstance: Pointer) : Unknown(pvInstance) {
        fun getDisplayName(sigdnName: Int, ppszName: PointerByReference): WinNT.HRESULT =
            _invokeNativeObject(5, arrayOf(pointer, sigdnName, ppszName), WinNT.HRESULT::class.java) as WinNT.HRESULT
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
        fun SHCreateItemFromParsingName(
            pszPath: WString,
            pbc: Pointer?,
            riid: Guid.REFIID,
            ppv: PointerByReference,
        ): WinNT.HRESULT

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
        const val FOS_PICKFOLDERS = 0x00000020
        const val FOS_FORCEFILESYSTEM = 0x00000040
        const val FOS_PATHMUSTEXIST = 0x00000800
        const val SIGDN_FILESYSPATH = 0x80058000.toInt()
        const val HRESULT_ERROR_CANCELLED = 0x800704C7.toInt()
        const val RPC_E_CHANGED_MODE = 0x80010106.toInt()
        const val MAX_PATH_CHARS = 260
        const val MAX_EXTENDED_PATH_CHARS = 32768

        val CLSID_FILE_OPEN_DIALOG = Guid.CLSID("{DC1C5A9C-E88A-4DDE-A5A1-60F82A20AEF7}")
        val IID_IFILE_OPEN_DIALOG = Guid.IID("{D57C7288-D4AD-4768-BE02-9D969532D960}")
        val IID_ISHELL_ITEM = Guid.IID("{43826D1E-E718-42EE-BC55-A1E261C37BFE}")

        fun isUserCancelledHResult(hresult: Int): Boolean = hresult == HRESULT_ERROR_CANCELLED
    }
}
