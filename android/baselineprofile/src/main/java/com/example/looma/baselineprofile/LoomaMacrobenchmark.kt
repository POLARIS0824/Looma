package com.example.looma.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@LargeTest
class LoomaMacrobenchmark {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun startupNoCompilation() = benchmarkStartup(CompilationMode.None())

    @Test
    fun startupBaselineProfile() = benchmarkStartup(
        CompilationMode.Partial(BaselineProfileMode.Require),
    )

    @Test
    fun homeGridScroll() {
        benchmarkRule.measureRepeated(
            packageName = targetPackageName(),
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(BaselineProfileMode.Require),
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = {
                pressHome()
                startActivityAndWait()
                device.wait(Until.hasObject(By.res("home_files_grid")), TIMEOUT_MS)
            },
        ) {
            val grid = device.wait(Until.findObject(By.res("home_files_grid")), TIMEOUT_MS) ?: return@measureRepeated
            grid.setGestureMargin(device.displayWidth / 6)
            repeat(2) {
                grid.fling(Direction.DOWN)
                device.waitForIdle()
                grid.fling(Direction.UP)
                device.waitForIdle()
            }
        }
    }

    @Test
    fun searchAndNoteJourneys() {
        benchmarkRule.measureRepeated(
            packageName = targetPackageName(),
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(BaselineProfileMode.Require),
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = {
                pressHome()
                startActivityAndWait()
                device.wait(Until.hasObject(By.res("home_files_grid")), TIMEOUT_MS)
            },
        ) {
            val searchField = device.wait(Until.findObject(By.res("home_search_field")), TIMEOUT_MS)
            if (searchField != null) {
                searchField.click()
                val closeButton = device.wait(Until.findObject(By.res("home_search_close")), TIMEOUT_MS)
                device.waitForIdle()
                val focusedInput = device.findObject(By.focused(true))
                val typed = focusedInput != null && runCatching { focusedInput.text = "a" }.isSuccess
                if (!typed) {
                    device.executeShellCommand("input text a")
                }
                device.waitForIdle()
                val results = device.wait(Until.findObject(By.res("home_search_results")), SHORT_TIMEOUT_MS)
                if (results != null) {
                    results.setGestureMargin(device.displayWidth / 6)
                    results.fling(Direction.DOWN)
                    device.waitForIdle()
                }
                val closeToClick = device.findObject(By.res("home_search_close")) ?: closeButton
                if (closeToClick != null) {
                    runCatching { closeToClick.click() }.onFailure { device.pressBack() }
                } else {
                    device.pressBack()
                }
                device.waitForIdle()
            }

            val card = device.wait(Until.findObject(By.res("home_note_card")), TIMEOUT_MS) ?: return@measureRepeated
            card.click()
            device.waitForIdle()

            val readBody = device.wait(Until.findObject(By.res("note_read_body")), TIMEOUT_MS)
            if (readBody != null) {
                readBody.setGestureMargin(device.displayWidth / 6)
                readBody.fling(Direction.DOWN)
                device.waitForIdle()
                readBody.fling(Direction.UP)
                device.waitForIdle()
            }

            val toggleMode = device.wait(Until.findObject(By.res("note_toggle_mode_button")), SHORT_TIMEOUT_MS)
            if (toggleMode != null) {
                toggleMode.click()
                device.waitForIdle()
                val editor = device.wait(Until.findObject(By.res("note_editor_body")), TIMEOUT_MS)
                if (editor != null) {
                    editor.setGestureMargin(device.displayWidth / 6)
                    editor.fling(Direction.DOWN)
                    device.waitForIdle()
                }
            }

            val backButton = device.wait(Until.findObject(By.res("note_back_button")), SHORT_TIMEOUT_MS)
            if (backButton != null) {
                backButton.click()
            } else {
                device.pressBack()
            }
            device.wait(Until.hasObject(By.res("home_files_grid")), TIMEOUT_MS)
        }
    }

    private fun benchmarkStartup(compilationMode: CompilationMode) {
        benchmarkRule.measureRepeated(
            packageName = targetPackageName(),
            metrics = listOf(StartupTimingMetric()),
            compilationMode = compilationMode,
            startupMode = StartupMode.COLD,
            iterations = 5,
            setupBlock = {
                pressHome()
            },
        ) {
            startActivityAndWait()
            device.wait(Until.hasObject(By.res("home_files_grid")), TIMEOUT_MS)
        }
    }

    private fun targetPackageName(): String =
        InstrumentationRegistry.getArguments().getString("targetAppId")
            ?: DEFAULT_PACKAGE_NAME

    private companion object {
        const val DEFAULT_PACKAGE_NAME = "io.github.polaris0824.looma"
        const val TIMEOUT_MS = 5_000L
        const val SHORT_TIMEOUT_MS = 2_000L
    }
}
