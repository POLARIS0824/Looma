package com.example.looma.feature.note.domain

import com.example.looma.feature.note.data.ToolbarOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolbarOrderTest {

    @Test
    fun toolbarItemFromIdResolvesAllDefaultItemsAndRejectsInvalidIds() {
        assertTrue(ToolbarItem.InsertFile in ToolbarItem.entries)
        assertEquals(ToolbarItem.entries.toList(), ToolbarItem.DEFAULT_ORDER)
        for (item in ToolbarItem.DEFAULT_ORDER) {
            assertEquals(item, ToolbarItem.fromId(item.id))
        }
        assertNull(ToolbarItem.fromId("unknown_item"))
        assertNull(ToolbarItem.fromId(""))
        assertNull(ToolbarItem.fromId(" ${ToolbarItem.Bold.id} "))
        assertNull(ToolbarItem.fromId(ToolbarItem.Bold.id.uppercase()))
    }

    @Test
    fun toolbarOrderEncodeAndRestoreRoundTripCustomOrder() {
        val reversed = ToolbarItem.DEFAULT_ORDER.reversed()
        val encoded = ToolbarOrder.encode(reversed)
        assertEquals(reversed, ToolbarOrder.restore(encoded))

        assertEquals("", ToolbarOrder.encode(emptyList()))
        assertEquals(ToolbarItem.DEFAULT_ORDER, ToolbarOrder.restore(ToolbarOrder.encode(emptyList())))

        val duplicated = listOf(ToolbarItem.Bold, ToolbarItem.Bold, ToolbarItem.Italic)
        val encodedDup = ToolbarOrder.encode(duplicated)
        val expectedDup = listOf(ToolbarItem.Bold, ToolbarItem.Italic) +
            ToolbarItem.DEFAULT_ORDER.filter { it != ToolbarItem.Bold && it != ToolbarItem.Italic }
        assertEquals(expectedDup, ToolbarOrder.restore(encodedDup))
    }

    @Test
    fun toolbarOrderRestoreReturnsDefaultForNullBlankOrAllUnknown() {
        assertEquals(ToolbarItem.DEFAULT_ORDER, ToolbarOrder.restore(null))
        assertEquals(ToolbarItem.DEFAULT_ORDER, ToolbarOrder.restore(""))
        assertEquals(ToolbarItem.DEFAULT_ORDER, ToolbarOrder.restore("   "))
        assertEquals(ToolbarItem.DEFAULT_ORDER, ToolbarOrder.restore(",,,"))
        assertEquals(ToolbarItem.DEFAULT_ORDER, ToolbarOrder.restore("foo,bar,baz"))
        assertEquals(ToolbarItem.DEFAULT_ORDER, ToolbarOrder.restore(",,,unknown,bad!id,123"))
    }

    @Test
    fun toolbarOrderRestoreDeduplicatesIgnoresUnknownAndAppendsMissingInDefaultOrder() {
        val raw = " ${ToolbarItem.Bold.id}, unknown, ${ToolbarItem.Quote.id}, ${ToolbarItem.Bold.id}, , ${ToolbarItem.Divider.id} "
        val restored = ToolbarOrder.restore(raw)
        val expectedPrefix = listOf(ToolbarItem.Bold, ToolbarItem.Quote, ToolbarItem.Divider)
        val expectedSuffix = ToolbarItem.DEFAULT_ORDER.filter { it !in expectedPrefix }

        assertEquals(expectedPrefix + expectedSuffix, restored)
        assertEquals(ToolbarItem.DEFAULT_ORDER.size, restored.size)

        val mixedMalformed = " , , unknown_id, ${ToolbarItem.Italic.id}, BOLD, bad!id, ${ToolbarItem.Undo.id}, ${ToolbarItem.Italic.id} "
        val expectedMalformedPrefix = listOf(ToolbarItem.Italic, ToolbarItem.Undo)
        val expectedMalformed = expectedMalformedPrefix + ToolbarItem.DEFAULT_ORDER.filter { it !in expectedMalformedPrefix }

        assertEquals(expectedMalformed, ToolbarOrder.restore(mixedMalformed))
    }
}
