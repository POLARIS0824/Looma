package com.example.looma.desktop

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.awt.Dimension
import java.beans.PropertyChangeSupport
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopWindowPreferencesTest {

    @Test
    fun persistsBoundsEnforcesMinimumSizeAndPreservesFloatingBoundsWhenMaximized() = runTest {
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
            assertFalse(initial.maximized)
            assertEquals(DefaultZoomScale, initial.zoomScale)

            prefs.saveBounds(
                widthDp = 400f,
                heightDp = 300f,
                xDp = 120f,
                yDp = 80f,
                maximized = false,
            )
            val floating = prefs.readInitial()
            assertEquals(MinWindowWidthDp, floating.widthDp)
            assertEquals(MinWindowHeightDp, floating.heightDp)
            assertEquals(120f, floating.xDp)
            assertEquals(80f, floating.yDp)
            assertFalse(floating.maximized)

            prefs.saveBounds(
                widthDp = 2560f,
                heightDp = 1440f,
                xDp = 0f,
                yDp = 0f,
                maximized = true,
            )
            val maximized = prefs.readInitial()
            assertEquals(MinWindowWidthDp, maximized.widthDp)
            assertEquals(MinWindowHeightDp, maximized.heightDp)
            assertEquals(120f, maximized.xDp)
            assertEquals(80f, maximized.yDp)
            assertTrue(maximized.maximized)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun clampsRestoredWindowBoundsAcrossMonitorsAndHeadless() {
        val primary = ScreenBounds(x = 0f, y = 0f, width = 1920f, height = 1040f)
        val secondary = ScreenBounds(x = 1920f, y = 0f, width = 1600f, height = 900f)

        val offScreen = clampWindowState(
            data = DesktopWindowStateData(widthDp = 1200f, heightDp = 800f, xDp = -3000f, yDp = 2000f),
            screens = listOf(primary),
        )
        assertNull(offScreen.xDp)
        assertNull(offScreen.yDp)
        assertEquals(1200f, offScreen.widthDp)
        assertEquals(800f, offScreen.heightDp)

        val partiallyOffScreen = clampWindowState(
            data = DesktopWindowStateData(widthDp = 2400f, heightDp = 1200f, xDp = 1500f, yDp = 800f),
            screens = listOf(primary),
        )
        assertEquals(1920f, partiallyOffScreen.widthDp)
        assertEquals(1040f, partiallyOffScreen.heightDp)
        assertEquals(0f, partiallyOffScreen.xDp)
        assertEquals(0f, partiallyOffScreen.yDp)

        val onSecondary = clampWindowState(
            data = DesktopWindowStateData(widthDp = 1000f, heightDp = 700f, xDp = 2600f, yDp = 300f),
            screens = listOf(primary, secondary),
        )
        assertEquals(1000f, onSecondary.widthDp)
        assertEquals(700f, onSecondary.heightDp)
        assertEquals(2520f, onSecondary.xDp)
        assertEquals(200f, onSecondary.yDp)

        val headless = clampWindowState(
            data = DesktopWindowStateData(widthDp = 400f, heightDp = 300f, xDp = -500f, yDp = -200f),
            screens = emptyList(),
        )
        assertEquals(MinWindowWidthDp, headless.widthDp)
        assertEquals(MinWindowHeightDp, headless.heightDp)
        assertEquals(-500f, headless.xDp)
        assertEquals(-200f, headless.yDp)
    }

    @Test
    fun minimumWindowSizeScalesWithZoomAndCapsAtWorkArea() {
        val defaultMin = computeMinimumWindowSize(zoomScale = 1.0f, workArea = null)
        assertEquals(720, defaultMin.width)
        assertEquals(520, defaultMin.height)

        val zoomed = computeMinimumWindowSize(
            zoomScale = 1.5f,
            workArea = ScreenBounds(0f, 0f, 1920f, 1080f),
        )
        assertEquals(1080, zoomed.width)
        assertEquals(780, zoomed.height)

        val capped = computeMinimumWindowSize(
            zoomScale = 2.0f,
            workArea = ScreenBounds(0f, 0f, 1280f, 720f),
        )
        assertEquals(1280, capped.width)
        assertEquals(720, capped.height)
    }

    @Test
    fun graphicsConfigurationListenerRecomputesMinimumSizeAndCleansUpOnDispose() {
        val support = PropertyChangeSupport(this)
        var zoomScale = 1.5f
        var workArea: ScreenBounds? = ScreenBounds(0f, 0f, 1920f, 1080f)
        val appliedSizes = mutableListOf<Dimension>()

        val dispose = registerGraphicsConfigurationMinimumSizeListener(
            addListener = support::addPropertyChangeListener,
            removeListener = support::removePropertyChangeListener,
            zoomScaleProvider = { zoomScale },
            workAreaProvider = { workArea },
            applyMinimumSize = { appliedSizes.add(it) },
        )

        support.firePropertyChange(WindowGraphicsConfigurationProperty, "display-1", "display-2")
        assertEquals(listOf(Dimension(1080, 780)), appliedSizes)

        workArea = ScreenBounds(0f, 0f, 1000f, 640f)
        support.firePropertyChange(WindowGraphicsConfigurationProperty, "display-2", "display-3")
        assertEquals(listOf(Dimension(1080, 780), Dimension(1000, 640)), appliedSizes)

        zoomScale = 1.0f
        support.firePropertyChange(WindowGraphicsConfigurationProperty, "display-3", "display-4")
        assertEquals(
            listOf(Dimension(1080, 780), Dimension(1000, 640), Dimension(720, 520)),
            appliedSizes,
        )

        dispose()
        workArea = ScreenBounds(0f, 0f, 800f, 600f)
        support.firePropertyChange(WindowGraphicsConfigurationProperty, "display-4", "display-5")
        assertEquals(3, appliedSizes.size)
        assertFalse(support.hasListeners(WindowGraphicsConfigurationProperty))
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
