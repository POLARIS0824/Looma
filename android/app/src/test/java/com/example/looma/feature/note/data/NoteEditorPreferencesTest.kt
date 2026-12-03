package com.example.looma.feature.note.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.looma.feature.note.domain.ToolbarItem
import com.example.looma.feature.note.ui.settings.NoteEditorSettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class NoteEditorPreferencesTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context

    private suspend fun resetPreferences(prefs: NoteEditorPreferences) {
        val defaults = NoteEditorPrefs()
        prefs.setShowInlineTitle(defaults.showInlineTitle)
        prefs.setKeepEmptyNotes(defaults.keepEmptyNotes)
        prefs.setToolbarOrder(defaults.toolbarOrder)
        prefs.prefs.first { it == defaults }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun preferencesExposeDefaults() = runTest(testDispatcher) {
        val prefs = NoteEditorPreferences(context)
        resetPreferences(prefs)

        val initial = prefs.prefs.first()
        assertTrue(initial.showInlineTitle)
        assertFalse(initial.keepEmptyNotes)
        assertEquals(ToolbarItem.DEFAULT_ORDER, initial.toolbarOrder)
    }

    @Test
    fun preferencesPersistUpdatesAcrossReads() = runTest(testDispatcher) {
        val prefs = NoteEditorPreferences(context)
        resetPreferences(prefs)
        try {
            val customOrder = listOf(ToolbarItem.Bold, ToolbarItem.Italic, ToolbarItem.Undo)

            prefs.setShowInlineTitle(false)
            prefs.setKeepEmptyNotes(true)
            prefs.setToolbarOrder(customOrder)

            val updated = prefs.prefs.first {
                !it.showInlineTitle && it.keepEmptyNotes && it.toolbarOrder.first() == ToolbarItem.Bold
            }
            assertFalse(updated.showInlineTitle)
            assertTrue(updated.keepEmptyNotes)
            assertEquals(customOrder, updated.toolbarOrder.take(customOrder.size))
            assertEquals(ToolbarItem.DEFAULT_ORDER.size, updated.toolbarOrder.size)
        } finally {
            resetPreferences(prefs)
        }
    }

    @Test
    fun settingsViewModelReflectsPreferenceUpdates() = runTest(testDispatcher) {
        val prefs = NoteEditorPreferences(context)
        resetPreferences(prefs)
        val viewModel = NoteEditorSettingsViewModel(prefs)
        backgroundScope.launch(testDispatcher) { viewModel.uiState.collect {} }
        try {
            assertEquals(NoteEditorPrefs(), viewModel.uiState.value)

            viewModel.setShowInlineTitle(false)
            val hiddenTitle = viewModel.uiState.first { !it.showInlineTitle }
            assertFalse(hiddenTitle.showInlineTitle)

            viewModel.setKeepEmptyNotes(true)
            val keptEmpty = viewModel.uiState.first { it.keepEmptyNotes }
            assertTrue(keptEmpty.keepEmptyNotes)

            val reordered = ToolbarItem.DEFAULT_ORDER.reversed()
            viewModel.setToolbarOrder(reordered)
            val updatedOrder = viewModel.uiState.first { it.toolbarOrder == reordered }
            assertEquals(reordered, updatedOrder.toolbarOrder)
        } finally {
            resetPreferences(prefs)
        }
    }

    @Test
    fun setToolbarOrderFallsBackToDefaultWhenEmpty() = runTest(testDispatcher) {
        val prefs = NoteEditorPreferences(context)
        resetPreferences(prefs)
        try {
            val reversed = ToolbarItem.DEFAULT_ORDER.reversed()

            prefs.setToolbarOrder(reversed)
            prefs.prefs.first { it.toolbarOrder == reversed }

            prefs.setToolbarOrder(emptyList())
            val restored = prefs.prefs.first { it.toolbarOrder == ToolbarItem.DEFAULT_ORDER }
            assertEquals(ToolbarItem.DEFAULT_ORDER, restored.toolbarOrder)
        } finally {
            resetPreferences(prefs)
        }
    }

    @Test
    fun setToolbarOrderDeduplicatesItemsAndAppendsMissing() = runTest(testDispatcher) {
        val prefs = NoteEditorPreferences(context)
        resetPreferences(prefs)
        try {
            val duplicates = listOf(
                ToolbarItem.Bold,
                ToolbarItem.Quote,
                ToolbarItem.Bold,
                ToolbarItem.Undo,
                ToolbarItem.Quote,
            )
            val expectedPrefix = listOf(ToolbarItem.Bold, ToolbarItem.Quote, ToolbarItem.Undo)
            val expected = expectedPrefix + ToolbarItem.DEFAULT_ORDER.filter { it !in expectedPrefix }

            prefs.setToolbarOrder(duplicates)
            val updated = prefs.prefs.first { it.toolbarOrder == expected }
            assertEquals(expected, updated.toolbarOrder)
            assertEquals(updated.toolbarOrder.size, updated.toolbarOrder.distinct().size)
        } finally {
            resetPreferences(prefs)
        }
    }
}
