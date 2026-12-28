package com.example.looma.core.ui.picker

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
}
