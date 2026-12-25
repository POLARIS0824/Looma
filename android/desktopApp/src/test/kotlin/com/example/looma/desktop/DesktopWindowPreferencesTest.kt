package com.example.looma.desktop

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopWindowPreferencesTest {

    @Test
    fun persistsBoundsAndEnforcesMinimumWindowSize() = runTest {
        val tempDir = Files.createTempDirectory("looma-window-prefs").toFile()
        try {
            val store = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { tempDir.resolve("window.preferences_pb") },
            )
            val prefs = DesktopWindowPreferences(store)

            val initial = prefs.readInitial()
            assertEquals(DefaultWindowWidthDp, initial.widthDp)
            assertEquals(DefaultWindowHeightDp, initial.heightDp)
            assertNull(initial.xDp)
            assertNull(initial.yDp)
            assertEquals(DefaultZoomScale, initial.zoomScale)

            prefs.saveBounds(
                widthDp = 400f,
                heightDp = 300f,
                xDp = 120f,
                yDp = 80f,
                maximized = true,
            )
            val restored = prefs.readInitial()
            assertEquals(MinWindowWidthDp, restored.widthDp)
            assertEquals(MinWindowHeightDp, restored.heightDp)
            assertEquals(120f, restored.xDp)
            assertEquals(80f, restored.yDp)
            assertTrue(restored.maximized)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun zoomScaleCoercesAndStepsWithinBounds() = runTest {
        assertEquals(MinZoomScale, coerceZoomScale(0.1f))
        assertEquals(MaxZoomScale, coerceZoomScale(5.0f))
        assertEquals(1.1f, zoomInScale(1.0f))
        assertEquals(0.9f, zoomOutScale(1.0f))

        val tempDir = Files.createTempDirectory("looma-zoom-prefs").toFile()
        try {
            val store = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { tempDir.resolve("zoom.preferences_pb") },
            )
            val prefs = DesktopWindowPreferences(store)
            prefs.saveZoomScale(1.3f)
            assertEquals(1.3f, prefs.readInitial().zoomScale)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
