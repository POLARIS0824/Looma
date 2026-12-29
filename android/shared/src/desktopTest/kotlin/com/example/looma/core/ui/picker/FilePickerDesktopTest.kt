package com.example.looma.core.ui.picker

import com.example.looma.core.platform.ComDlgFilterSpec
import com.example.looma.core.platform.Win32ComConstants
import com.example.looma.core.platform.Win32DialogResult
import com.example.looma.core.platform.Win32FileFilterSpec
import com.example.looma.core.platform.buildFileFilterSpecs
import com.example.looma.core.platform.buildNativeFilterSpecs
import com.sun.jna.Native
import com.sun.jna.Pointer
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilePickerDesktopTest {

    @Test
    fun mimeTypesToAllowedExtensionsMapsSpecificAndMultipleTypes() {
        assertEquals(setOf("md", "markdown"), mimeTypesToAllowedExtensions(listOf("text/markdown")))
        assertEquals(setOf("png"), mimeTypesToAllowedExtensions(listOf("image/png")))
        assertEquals(setOf("jpg", "jpeg"), mimeTypesToAllowedExtensions(listOf("image/jpeg")))
        assertEquals(IMAGE_EXTENSIONS, mimeTypesToAllowedExtensions(listOf("image/*")))
        assertEquals(
            setOf("md", "markdown", "txt", "json"),
            mimeTypesToAllowedExtensions(listOf("text/markdown", "text/plain", "application/json")),
        )
        assertEquals(
            setOf("png", "pdf", "yaml", "yml"),
            mimeTypesToAllowedExtensions(listOf("image/png", "application/pdf", "application/x-yaml")),
        )
    }

    @Test
    fun mimeTypesToAllowedExtensionsHandlesCaseWhitespaceAndParameters() {
        assertEquals(
            setOf("md", "markdown"),
            mimeTypesToAllowedExtensions(listOf("  TEXT/MARKDOWN ; charset=utf-8  ")),
        )
        assertEquals(
            setOf("json", "csv"),
            mimeTypesToAllowedExtensions(listOf(" Application/JSON ", "Text/CSV; header=present")),
        )
    }

    @Test
    fun mimeTypesToAllowedExtensionsReturnsNullForWildcardsEmptyOrUnmapped() {
        assertNull(mimeTypesToAllowedExtensions(emptyList()))
        assertNull(mimeTypesToAllowedExtensions(listOf("*/*")))
        assertNull(mimeTypesToAllowedExtensions(listOf("*")))
        assertNull(mimeTypesToAllowedExtensions(listOf("text/markdown", "*/*")))
        assertNull(mimeTypesToAllowedExtensions(listOf("application/octet-stream")))
        assertNull(mimeTypesToAllowedExtensions(listOf("application/x-unmapped-type")))
        assertNull(mimeTypesToAllowedExtensions(listOf("image/png", "application/x-custom")))
        assertNull(mimeTypesToAllowedExtensions(listOf("   ")))
    }

    @Test
    fun runOnSwingEdtDispatchesFromBackgroundThread() {
        val future = CompletableFuture<Pair<Boolean, String>>()
        val worker = Thread {
            try {
                assertFalse(SwingUtilities.isEventDispatchThread())
                val result = runOnSwingEdt {
                    SwingUtilities.isEventDispatchThread() to "picked"
                }
                future.complete(result)
            } catch (t: Throwable) {
                future.completeExceptionally(t)
            }
        }
        worker.start()
        val (ranOnEdt, value) = future.get(10, TimeUnit.SECONDS)
        assertTrue(ranOnEdt)
        assertEquals("picked", value)
    }

    @Test
    fun runOnSwingEdtExecutesDirectlyWhenAlreadyOnEdt() {
        var ranOnEdt = false
        var value: String? = null
        SwingUtilities.invokeAndWait {
            assertTrue(SwingUtilities.isEventDispatchThread())
            value = runOnSwingEdt {
                ranOnEdt = SwingUtilities.isEventDispatchThread()
                "direct"
            }
        }
        assertTrue(ranOnEdt)
        assertEquals("direct", value)
    }

    @Test
    fun runOnSwingEdtPropagatesExceptions() {
        val future = CompletableFuture<Throwable?>()
        val worker = Thread {
            try {
                runOnSwingEdt<Unit> {
                    throw IllegalStateException("dialog failure")
                }
                future.complete(null)
            } catch (t: Throwable) {
                future.complete(t)
            }
        }
        worker.start()
        val thrown = future.get(10, TimeUnit.SECONDS)
        assertTrue(thrown is IllegalStateException)
        assertEquals("dialog failure", thrown?.message)
    }

    @Test
    fun comDlgFilterSpecMatchesWin32StructSizeAndContiguousArrayLayout() {
        val single = ComDlgFilterSpec()
        val expectedSize = 2 * Native.POINTER_SIZE
        assertEquals(expectedSize, single.size())

        val specs = listOf(
            Win32FileFilterSpec(name = "Markdown (*.md, *.markdown)", spec = "*.md;*.markdown"),
            Win32FileFilterSpec(name = "All Files (*.*)", spec = "*.*"),
        )
        val nativeSpecs = buildNativeFilterSpecs(specs)
        assertEquals(2, nativeSpecs.size)
        assertEquals(expectedSize, nativeSpecs[0].size())
        assertEquals(
            Pointer.nativeValue(nativeSpecs[0].pointer) + expectedSize.toLong(),
            Pointer.nativeValue(nativeSpecs[1].pointer),
        )

        val ptrSize = Native.POINTER_SIZE.toLong()
        assertEquals(
            "Markdown (*.md, *.markdown)",
            nativeSpecs[0].pointer.getPointer(0).getWideString(0),
        )
        assertEquals(
            "*.md;*.markdown",
            nativeSpecs[0].pointer.getPointer(ptrSize).getWideString(0),
        )
        assertEquals(
            "All Files (*.*)",
            nativeSpecs[1].pointer.getPointer(0).getWideString(0),
        )
        assertEquals(
            "*.*",
            nativeSpecs[1].pointer.getPointer(ptrSize).getWideString(0),
        )
    }

    @Test
    fun buildFileFilterSpecsFormatsImageMarkdownAndAllFilesEntries() {
        val markdownSpecs = buildFileFilterSpecs(mimeTypesToAllowedExtensions(listOf("text/markdown")))
        assertEquals(
            listOf(
                Win32FileFilterSpec(name = "Markdown (*.md, *.markdown)", spec = "*.md;*.markdown"),
                Win32FileFilterSpec(name = "All Files (*.*)", spec = "*.*"),
            ),
            markdownSpecs,
        )

        val imageSpecs = buildFileFilterSpecs(IMAGE_EXTENSIONS)
        assertEquals(2, imageSpecs.size)
        assertEquals("Images (*.png, *.jpg, *.jpeg, *.webp, *.gif, *.bmp)", imageSpecs[0].name)
        assertEquals("*.png;*.jpg;*.jpeg;*.webp;*.gif;*.bmp", imageSpecs[0].spec)
        assertEquals(Win32FileFilterSpec(name = "All Files (*.*)", spec = "*.*"), imageSpecs[1])

        val normalizedSpecs = buildFileFilterSpecs(setOf(" .PDF ", "txt", "PDF", ""), includeAllFiles = false)
        assertEquals(
            listOf(Win32FileFilterSpec(name = "Supported Files (*.pdf, *.txt)", spec = "*.pdf;*.txt")),
            normalizedSpecs,
        )

        assertEquals(
            listOf(Win32FileFilterSpec(name = "All Files (*.*)", spec = "*.*")),
            buildFileFilterSpecs(null),
        )
        assertEquals(
            listOf(Win32FileFilterSpec(name = "All Files (*.*)", spec = "*.*")),
            buildFileFilterSpecs(emptySet()),
        )
    }

    @Test
    fun resolveDefaultExtensionPicksPrimaryOrMatchingSuggestedExtension() {
        val markdownExts = mimeTypesToAllowedExtensions(listOf("text/markdown"))
        assertEquals("md", resolveDefaultExtension(markdownExts, "My Note (copy).md"))
        assertEquals("markdown", resolveDefaultExtension(markdownExts, "My Note.markdown"))
        assertEquals("md", resolveDefaultExtension(markdownExts, "My Note"))
        assertEquals("md", resolveDefaultExtension(markdownExts, "My Note.txt"))
        assertEquals("json", resolveDefaultExtension(mimeTypesToAllowedExtensions(listOf("application/json"))))
        assertNull(resolveDefaultExtension(null, "My Note.md"))
        assertNull(resolveDefaultExtension(emptySet(), "My Note.md"))
    }

    @Test
    fun enforceDefaultExtensionAppendsOnlyWhenExtensionMissing() {
        val parent = File("exports")
        assertEquals(
            File(parent, "draft.md"),
            enforceDefaultExtension(File(parent, "draft"), "md"),
        )
        assertEquals(
            File(parent, "draft.md"),
            enforceDefaultExtension(File(parent, "draft"), ".MD"),
        )
        assertEquals(
            File(parent, "draft.md"),
            enforceDefaultExtension(File(parent, "draft."), "md"),
        )
        assertEquals(
            File(parent, "draft.md"),
            enforceDefaultExtension(File(parent, "draft.md"), "md"),
        )
        assertEquals(
            File(parent, "draft.MD"),
            enforceDefaultExtension(File(parent, "draft.MD"), "md"),
        )
        assertEquals(
            File(parent, "draft.markdown"),
            enforceDefaultExtension(File(parent, "draft.markdown"), "md"),
        )
        assertEquals(
            File(parent, ".hidden.md"),
            enforceDefaultExtension(File(parent, ".hidden"), "md"),
        )
        assertEquals(
            File(parent, "draft"),
            enforceDefaultExtension(File(parent, "draft"), null),
        )
    }

    @Test
    fun win32CancellationHResultAndOptionsMatchWin32Constants() {
        assertTrue(Win32ComConstants.isUserCancelledHResult(0x800704C7.toInt()))
        assertTrue(Win32ComConstants.isUserCancelledHResult(Win32ComConstants.HRESULT_ERROR_CANCELLED))
        assertFalse(Win32ComConstants.isUserCancelledHResult(0))
        assertFalse(Win32ComConstants.isUserCancelledHResult(1))
        assertFalse(Win32ComConstants.isUserCancelledHResult(Win32ComConstants.RPC_E_CHANGED_MODE))
        assertFalse(Win32ComConstants.isUserCancelledHResult(0x80004005.toInt()))

        assertEquals(0x00000002, Win32ComConstants.FOS_OVERWRITEPROMPT)
        assertEquals(0x00000020, Win32ComConstants.FOS_PICKFOLDERS)
        assertEquals(0x00000040, Win32ComConstants.FOS_FORCEFILESYSTEM)
        assertEquals(0x00000800, Win32ComConstants.FOS_PATHMUSTEXIST)
        assertEquals(0x00001000, Win32ComConstants.FOS_FILEMUSTEXIST)
    }

    @Test
    fun selectFileDialogBackendAndFallbackDispatchRespectCancellation() {
        assertEquals(DesktopFileDialogBackend.WIN32_COM, selectFileDialogBackend("Windows 11"))
        assertEquals(DesktopFileDialogBackend.WIN32_COM, selectFileDialogBackend("Windows Server 2022"))
        assertEquals(DesktopFileDialogBackend.AWT_FILE_DIALOG, selectFileDialogBackend("Mac OS X"))
        assertEquals(DesktopFileDialogBackend.AWT_FILE_DIALOG, selectFileDialogBackend("Linux"))

        val pickedFile = File("picked.md")
        var fallbackCalls = 0
        assertEquals(
            pickedFile,
            resolveWin32OrFallback(Win32DialogResult.Picked(pickedFile)) {
                fallbackCalls++
                File("fallback.md")
            },
        )
        assertEquals(0, fallbackCalls)

        assertNull(
            resolveWin32OrFallback(Win32DialogResult.Cancelled) {
                fallbackCalls++
                File("fallback.md")
            },
        )
        assertEquals(0, fallbackCalls)

        val fallbackFile = File("fallback.md")
        assertEquals(
            fallbackFile,
            resolveWin32OrFallback(Win32DialogResult.Unavailable) {
                fallbackCalls++
                fallbackFile
            },
        )
        assertEquals(1, fallbackCalls)

        assertNull(
            resolveWin32OrFallback(Win32DialogResult.Unavailable) {
                fallbackCalls++
                null
            },
        )
        assertEquals(2, fallbackCalls)
    }
}
