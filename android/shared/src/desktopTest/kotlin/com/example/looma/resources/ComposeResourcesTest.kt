package com.example.looma.resources

import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.app_name
import com.example.looma.shared.resources.editor_rename_links
import com.example.looma.shared.resources.home_folder_delete_message
import com.example.looma.shared.resources.home_folder_kept_trashed
import com.example.looma.shared.resources.home_folder_snackbar_deleted
import com.example.looma.shared.resources.ic_cloud_sync
import com.example.looma.shared.resources.ic_download
import com.example.looma.shared.resources.ic_note
import com.example.looma.shared.resources.ic_search
import com.example.looma.shared.resources.ic_settings
import com.example.looma.shared.resources.provider_model_count
import com.example.looma.shared.resources.settings_language
import com.example.looma.shared.resources.settings_title
import com.example.looma.shared.resources.trash_emptied_count
import com.example.looma.shared.resources.trash_empty_confirm_message
import com.example.looma.shared.resources.trash_restored_count
import java.util.Locale
import kotlinx.coroutines.test.runTest
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposeResourcesTest {

    @Test
    fun stringsResolveInEnglishAndChinese() = runTest {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.ENGLISH)
            assertEquals("Looma", getString(Res.string.app_name))
            assertEquals("Settings", getString(Res.string.settings_title))
            assertEquals("Language", getString(Res.string.settings_language))
            assertTrue(getString(Res.string.editor_rename_links, 3).contains("3"))

            Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
            assertEquals("Looma", getString(Res.string.app_name))
            assertEquals("设置", getString(Res.string.settings_title))
            assertEquals("语言", getString(Res.string.settings_language))
            assertNotEquals("Settings", getString(Res.string.settings_title))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun allPluralsResolveInEnglishAndChinese() = runTest {
        val previous = Locale.getDefault()
        val plurals = listOf(
            Res.plurals.trash_empty_confirm_message,
            Res.plurals.trash_restored_count,
            Res.plurals.trash_emptied_count,
            Res.plurals.home_folder_delete_message,
            Res.plurals.home_folder_snackbar_deleted,
            Res.plurals.home_folder_kept_trashed,
            Res.plurals.provider_model_count,
        )
        try {
            Locale.setDefault(Locale.ENGLISH)
            for (plural in plurals) {
                val one = getPluralString(plural, 1, 1)
                val many = getPluralString(plural, 3, 3)
                assertTrue(one.isNotBlank())
                assertTrue(many.isNotBlank())
                assertNotEquals(one, many)
            }

            Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
            for (plural in plurals) {
                val zhMany = getPluralString(plural, 3, 3)
                assertTrue(zhMany.isNotBlank())
                assertTrue(zhMany.contains("3"))
            }
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun drawablesAndVariableFontBytesArePackaged() = runTest {
        val drawables = listOf(
            Res.drawable.ic_note,
            Res.drawable.ic_settings,
            Res.drawable.ic_cloud_sync,
            Res.drawable.ic_search,
            Res.drawable.ic_download,
        )
        assertEquals(5, drawables.distinct().size)

        val fontBytes = Res.readBytes("font/google_sans_flex.ttf")
        assertTrue(fontBytes.size > 100_000)
        val isTrueType = fontBytes[0] == 0x00.toByte() &&
            fontBytes[1] == 0x01.toByte() &&
            fontBytes[2] == 0x00.toByte() &&
            fontBytes[3] == 0x00.toByte()
        assertTrue(isTrueType)
    }
}
