package com.example.looma.core.platform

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
import java.awt.KeyboardFocusManager
import java.awt.Window
import java.io.File
import java.lang.ref.Reference
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

internal sealed interface Win32DialogResult {
    data class Picked(val file: File) : Win32DialogResult
    data object Cancelled : Win32DialogResult
    data object Unavailable : Win32DialogResult
}

internal data class Win32FileFilterSpec(
    val name: String,
    val spec: String,
)

@Structure.FieldOrder("pszName", "pszSpec")
internal open class ComDlgFilterSpec : Structure {
    @JvmField var pszName: WString? = null
    @JvmField var pszSpec: WString? = null

    constructor() : super()
    constructor(pointer: Pointer) : super(pointer)
}

internal object Win32ComConstants {
    const val FOS_OVERWRITEPROMPT = 0x00000002
    const val FOS_PICKFOLDERS = 0x00000020
    const val FOS_FORCEFILESYSTEM = 0x00000040
    const val FOS_PATHMUSTEXIST = 0x00000800
    const val FOS_FILEMUSTEXIST = 0x00001000
    const val SIGDN_FILESYSPATH = 0x80058000.toInt()
    const val HRESULT_ERROR_CANCELLED = 0x800704C7.toInt()
    const val RPC_E_CHANGED_MODE = 0x80010106.toInt()

    val CLSID_FILE_OPEN_DIALOG = Guid.CLSID("{DC1C5A9C-E88A-4DDE-A5A1-60F82A20AEF7}")
    val IID_IFILE_OPEN_DIALOG = Guid.IID("{D57C7288-D4AD-4768-BE02-9D969532D960}")
    val CLSID_FILE_SAVE_DIALOG = Guid.CLSID("{C0B4E2F3-BA21-4773-8DBA-335EC946EB8B}")
    val IID_IFILE_SAVE_DIALOG = Guid.IID("{84BCCD23-5FDE-4CDB-AEA4-AF64B83D78AB}")
    val IID_ISHELL_ITEM = Guid.IID("{43826D1E-E718-42EE-BC55-A1E261C37BFE}")

    fun isUserCancelledHResult(hresult: Int): Boolean = hresult == HRESULT_ERROR_CANCELLED
}

internal fun isWindowsOs(osName: String = System.getProperty("os.name").orEmpty()): Boolean =
    osName.lowercase(Locale.ROOT).contains("win")

internal fun resolveActiveOwnerWindow(): Window? = runCatching {
    KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
        ?: Window.getWindows().firstOrNull { it.isShowing && it.isDisplayable }
}.getOrNull()

internal fun resolveOwnerHwnd(ownerWindow: Window? = null): WinDef.HWND? = runCatching {
    val target = ownerWindow ?: resolveActiveOwnerWindow()
    if (target != null && target.isDisplayable) {
        WinDef.HWND(Native.getComponentPointer(target))
    } else {
        null
    }
}.getOrNull()

internal fun normalizeExtensions(allowedExtensions: Set<String>?): List<String> {
    if (allowedExtensions.isNullOrEmpty()) return emptyList()
    val result = linkedSetOf<String>()
    for (raw in allowedExtensions) {
        val cleaned = raw.trim().trimStart('.').lowercase(Locale.ROOT)
        if (cleaned.isNotEmpty()) {
            result.add(cleaned)
        }
    }
    return result.toList()
}

internal fun buildFileFilterSpecs(
    allowedExtensions: Set<String>?,
    includeAllFiles: Boolean = true,
): List<Win32FileFilterSpec> {
    val normalized = normalizeExtensions(allowedExtensions)
    val allFiles = Win32FileFilterSpec(name = "All Files (*.*)", spec = "*.*")
    if (normalized.isEmpty()) {
        return listOf(allFiles)
    }
    val spec = normalized.joinToString(";") { "*.$it" }
    val displayPatterns = normalized.joinToString(", ") { "*.$it" }
    val label = when {
        normalized.toSet() == setOf("md", "markdown") -> "Markdown ($displayPatterns)"
        normalized.all { it in IMAGE_FILTER_EXTENSIONS } -> "Images ($displayPatterns)"
        else -> "Supported Files ($displayPatterns)"
    }
    val primary = Win32FileFilterSpec(name = label, spec = spec)
    return if (includeAllFiles) listOf(primary, allFiles) else listOf(primary)
}

internal fun buildNativeFilterSpecs(specs: List<Win32FileFilterSpec>): Array<ComDlgFilterSpec> {
    require(specs.isNotEmpty())
    @Suppress("UNCHECKED_CAST")
    val array = ComDlgFilterSpec().toArray(specs.size) as Array<ComDlgFilterSpec>
    for (i in specs.indices) {
        array[i].pszName = WString(specs[i].name)
        array[i].pszSpec = WString(specs[i].spec)
        array[i].write()
    }
    return array
}

internal fun <T> runOnComStaThread(
    unavailableValue: T,
    cancelledValue: T,
    block: () -> T,
): T {
    val resultRef = AtomicReference(unavailableValue)
    val worker = Thread({
        val outcome = runCatching {
            val comInit = Ole32.INSTANCE.CoInitializeEx(Pointer.NULL, Ole32.COINIT_APARTMENTTHREADED)
            val comInitCode = comInit.toInt()
            if (COMUtils.FAILED(comInit) && comInitCode != Win32ComConstants.RPC_E_CHANGED_MODE) {
                return@runCatching unavailableValue
            }
            val shouldUninit = comInitCode == WinError.S_OK.toInt() || comInitCode == WinError.S_FALSE.toInt()
            try {
                block()
            } finally {
                if (shouldUninit) {
                    Ole32.INSTANCE.CoUninitialize()
                }
            }
        }.getOrDefault(unavailableValue)
        resultRef.set(outcome)
    }, "looma-win32-com-dialog").apply {
        isDaemon = true
    }
    worker.start()
    return try {
        worker.join()
        resultRef.get()
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        cancelledValue
    }
}

internal fun showWin32FolderOpenDialog(
    initialDirectory: File?,
    title: String,
    ownerWindow: Window? = null,
): Win32DialogResult {
    val ownerHwnd = resolveOwnerHwnd(ownerWindow)
    return runOnComStaThread(
        unavailableValue = Win32DialogResult.Unavailable,
        cancelledValue = Win32DialogResult.Cancelled,
    ) {
        val dialog = createComFileOpenDialog() ?: return@runOnComStaThread Win32DialogResult.Unavailable
        try {
            val optionsRef = IntByReference()
            val existingOptions = if (COMUtils.SUCCEEDED(dialog.getOptions(optionsRef))) optionsRef.value else 0
            val setOptionsHr = dialog.setOptions(
                existingOptions or
                    Win32ComConstants.FOS_PICKFOLDERS or
                    Win32ComConstants.FOS_FORCEFILESYSTEM or
                    Win32ComConstants.FOS_PATHMUSTEXIST,
            )
            if (COMUtils.FAILED(setOptionsHr)) {
                return@runOnComStaThread Win32DialogResult.Unavailable
            }
            dialog.setTitle(WString(title))
            applyInitialFolder(dialog, initialDirectory)
            showAndReadResult(dialog, ownerHwnd, canonicalize = true)
        } finally {
            dialog.Release()
        }
    }
}

internal fun showWin32FileOpenDialog(
    title: String,
    allowedExtensions: Set<String>?,
    ownerWindow: Window? = null,
): Win32DialogResult {
    val ownerHwnd = resolveOwnerHwnd(ownerWindow)
    val filterSpecs = buildFileFilterSpecs(allowedExtensions)
    return runOnComStaThread(
        unavailableValue = Win32DialogResult.Unavailable,
        cancelledValue = Win32DialogResult.Cancelled,
    ) {
        val dialog = createComFileOpenDialog() ?: return@runOnComStaThread Win32DialogResult.Unavailable
        try {
            val optionsRef = IntByReference()
            val existingOptions = if (COMUtils.SUCCEEDED(dialog.getOptions(optionsRef))) optionsRef.value else 0
            val setOptionsHr = dialog.setOptions(
                existingOptions or
                    Win32ComConstants.FOS_FORCEFILESYSTEM or
                    Win32ComConstants.FOS_PATHMUSTEXIST or
                    Win32ComConstants.FOS_FILEMUSTEXIST,
            )
            if (COMUtils.FAILED(setOptionsHr)) {
                return@runOnComStaThread Win32DialogResult.Unavailable
            }
            dialog.setTitle(WString(title))
            val nativeSpecs = applyFilterSpecs(dialog, filterSpecs)
            try {
                showAndReadResult(dialog, ownerHwnd, canonicalize = false)
            } finally {
                Reference.reachabilityFence(nativeSpecs)
            }
        } finally {
            dialog.Release()
        }
    }
}

internal fun showWin32FileSaveDialog(
    title: String,
    suggestedFileName: String,
    allowedExtensions: Set<String>?,
    defaultExtension: String?,
    ownerWindow: Window? = null,
): Win32DialogResult {
    val ownerHwnd = resolveOwnerHwnd(ownerWindow)
    val filterSpecs = buildFileFilterSpecs(allowedExtensions)
    val cleanDefaultExt = defaultExtension?.trim()?.trimStart('.')?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
    return runOnComStaThread(
        unavailableValue = Win32DialogResult.Unavailable,
        cancelledValue = Win32DialogResult.Cancelled,
    ) {
        val dialog = createComFileSaveDialog() ?: return@runOnComStaThread Win32DialogResult.Unavailable
        try {
            val optionsRef = IntByReference()
            val existingOptions = if (COMUtils.SUCCEEDED(dialog.getOptions(optionsRef))) optionsRef.value else 0
            val setOptionsHr = dialog.setOptions(
                existingOptions or
                    Win32ComConstants.FOS_FORCEFILESYSTEM or
                    Win32ComConstants.FOS_PATHMUSTEXIST or
                    Win32ComConstants.FOS_OVERWRITEPROMPT,
            )
            if (COMUtils.FAILED(setOptionsHr)) {
                return@runOnComStaThread Win32DialogResult.Unavailable
            }
            dialog.setTitle(WString(title))
            val nativeSpecs = applyFilterSpecs(dialog, filterSpecs)
            try {
                if (suggestedFileName.isNotBlank()) {
                    dialog.setFileName(WString(suggestedFileName))
                }
                if (cleanDefaultExt != null) {
                    dialog.setDefaultExtension(WString(cleanDefaultExt))
                }
                showAndReadResult(dialog, ownerHwnd, canonicalize = false)
            } finally {
                Reference.reachabilityFence(nativeSpecs)
            }
        } finally {
            dialog.Release()
        }
    }
}

private fun createComFileOpenDialog(): ComFileOpenDialog? {
    val dialogRef = PointerByReference()
    val hr = Ole32.INSTANCE.CoCreateInstance(
        Win32ComConstants.CLSID_FILE_OPEN_DIALOG,
        null,
        WTypes.CLSCTX_INPROC_SERVER,
        Win32ComConstants.IID_IFILE_OPEN_DIALOG,
        dialogRef,
    )
    val ptr = dialogRef.value
    return if (COMUtils.SUCCEEDED(hr) && ptr != null) ComFileOpenDialog(ptr) else null
}

private fun createComFileSaveDialog(): ComFileSaveDialog? {
    val dialogRef = PointerByReference()
    val hr = Ole32.INSTANCE.CoCreateInstance(
        Win32ComConstants.CLSID_FILE_SAVE_DIALOG,
        null,
        WTypes.CLSCTX_INPROC_SERVER,
        Win32ComConstants.IID_IFILE_SAVE_DIALOG,
        dialogRef,
    )
    val ptr = dialogRef.value
    return if (COMUtils.SUCCEEDED(hr) && ptr != null) ComFileSaveDialog(ptr) else null
}

private fun applyInitialFolder(dialog: ComFileDialog, initialDirectory: File?) {
    val existingDir = initialDirectory
        ?.let { runCatching { it.canonicalFile }.getOrNull() }
        ?.takeIf { it.exists() && it.isDirectory }
        ?: return
    val folderItemRef = PointerByReference()
    val folderHr = Win32Shell32.INSTANCE.SHCreateItemFromParsingName(
        WString(existingDir.absolutePath),
        null,
        Guid.REFIID(Win32ComConstants.IID_ISHELL_ITEM),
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

private fun applyFilterSpecs(
    dialog: ComFileDialog,
    specs: List<Win32FileFilterSpec>,
): Array<ComDlgFilterSpec>? {
    if (specs.isEmpty()) return null
    val nativeSpecs = buildNativeFilterSpecs(specs)
    val hr = dialog.setFileTypes(specs.size, nativeSpecs[0].pointer)
    if (COMUtils.SUCCEEDED(hr)) {
        dialog.setFileTypeIndex(1)
    }
    return nativeSpecs
}

private fun showAndReadResult(
    dialog: ComFileDialog,
    ownerHwnd: WinDef.HWND?,
    canonicalize: Boolean,
): Win32DialogResult {
    val showHr = dialog.show(ownerHwnd)
    if (Win32ComConstants.isUserCancelledHResult(showHr.toInt())) {
        return Win32DialogResult.Cancelled
    }
    if (COMUtils.FAILED(showHr)) {
        return Win32DialogResult.Unavailable
    }
    val resultItemRef = PointerByReference()
    val resultHr = dialog.getResult(resultItemRef)
    val resultItemPtr = resultItemRef.value
    if (COMUtils.FAILED(resultHr) || resultItemPtr == null) {
        return Win32DialogResult.Cancelled
    }
    val resultItem = ComShellItem(resultItemPtr)
    try {
        val pathPtrRef = PointerByReference()
        val displayNameHr = resultItem.getDisplayName(Win32ComConstants.SIGDN_FILESYSPATH, pathPtrRef)
        val pathPtr = pathPtrRef.value
        if (COMUtils.FAILED(displayNameHr) || pathPtr == null) {
            return Win32DialogResult.Cancelled
        }
        try {
            val raw = pathPtr.getWideString(0).trim()
            val selected = raw.takeIf { it.isNotEmpty() }?.let {
                val file = File(it)
                if (canonicalize) file.canonicalFile else file
            }
            return if (selected != null) {
                Win32DialogResult.Picked(selected)
            } else {
                Win32DialogResult.Cancelled
            }
        } finally {
            Ole32.INSTANCE.CoTaskMemFree(pathPtr)
        }
    } finally {
        resultItem.Release()
    }
}

internal open class ComFileDialog(pvInstance: Pointer) : Unknown(pvInstance) {
    fun show(hwndOwner: WinDef.HWND?): WinNT.HRESULT =
        _invokeNativeObject(3, arrayOf(pointer, hwndOwner), WinNT.HRESULT::class.java) as WinNT.HRESULT

    fun setFileTypes(cFileTypes: Int, rgFilterSpec: Pointer): WinNT.HRESULT =
        _invokeNativeObject(4, arrayOf(pointer, cFileTypes, rgFilterSpec), WinNT.HRESULT::class.java) as WinNT.HRESULT

    fun setFileTypeIndex(iFileType: Int): WinNT.HRESULT =
        _invokeNativeObject(5, arrayOf(pointer, iFileType), WinNT.HRESULT::class.java) as WinNT.HRESULT

    fun setOptions(fos: Int): WinNT.HRESULT =
        _invokeNativeObject(9, arrayOf(pointer, fos), WinNT.HRESULT::class.java) as WinNT.HRESULT

    fun getOptions(pfos: IntByReference): WinNT.HRESULT =
        _invokeNativeObject(10, arrayOf(pointer, pfos), WinNT.HRESULT::class.java) as WinNT.HRESULT

    fun setFolder(psi: Pointer): WinNT.HRESULT =
        _invokeNativeObject(12, arrayOf(pointer, psi), WinNT.HRESULT::class.java) as WinNT.HRESULT

    fun setFileName(pszName: WString): WinNT.HRESULT =
        _invokeNativeObject(15, arrayOf(pointer, pszName), WinNT.HRESULT::class.java) as WinNT.HRESULT

    fun setTitle(pszTitle: WString): WinNT.HRESULT =
        _invokeNativeObject(17, arrayOf(pointer, pszTitle), WinNT.HRESULT::class.java) as WinNT.HRESULT

    fun getResult(ppsi: PointerByReference): WinNT.HRESULT =
        _invokeNativeObject(20, arrayOf(pointer, ppsi), WinNT.HRESULT::class.java) as WinNT.HRESULT

    fun setDefaultExtension(pszDefaultExtension: WString): WinNT.HRESULT =
        _invokeNativeObject(22, arrayOf(pointer, pszDefaultExtension), WinNT.HRESULT::class.java) as WinNT.HRESULT
}

internal class ComFileOpenDialog(pvInstance: Pointer) : ComFileDialog(pvInstance)

internal class ComFileSaveDialog(pvInstance: Pointer) : ComFileDialog(pvInstance)

internal class ComShellItem(pvInstance: Pointer) : Unknown(pvInstance) {
    fun getDisplayName(sigdnName: Int, ppszName: PointerByReference): WinNT.HRESULT =
        _invokeNativeObject(5, arrayOf(pointer, sigdnName, ppszName), WinNT.HRESULT::class.java) as WinNT.HRESULT
}

internal interface Win32Shell32 : StdCallLibrary {
    fun SHCreateItemFromParsingName(
        pszPath: WString,
        pbc: Pointer?,
        riid: Guid.REFIID,
        ppv: PointerByReference,
    ): WinNT.HRESULT

    companion object {
        val INSTANCE: Win32Shell32 by lazy {
            Native.load("shell32", Win32Shell32::class.java, W32APIOptions.UNICODE_OPTIONS)
        }
    }
}

private val IMAGE_FILTER_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "svg")
