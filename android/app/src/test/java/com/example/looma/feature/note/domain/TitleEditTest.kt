package com.example.looma.feature.note.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class TitleEditTest {

    @Test
    fun titleEditForRestoresFileNameWhenDraftIsEmptyOrWhitespace() {
        assertEquals(
            TitleEdit(renameTo = null, restoreFileName = true),
            titleEditFor(draft = "", fileName = "Daily"),
        )
        assertEquals(
            TitleEdit(renameTo = null, restoreFileName = true),
            titleEditFor(draft = "   \t\n  ", fileName = "Daily"),
        )
    }

    @Test
    fun titleEditForSkipsRenameWhenTrimmedMatchesFileName() {
        assertEquals(
            TitleEdit(renameTo = null, restoreFileName = false),
            titleEditFor(draft = "Daily", fileName = "Daily"),
        )
        assertEquals(
            TitleEdit(renameTo = null, restoreFileName = false),
            titleEditFor(draft = "  Daily  ", fileName = "Daily"),
        )
    }

    @Test
    fun titleEditForReturnsTrimmedRenameTargetWhenDistinct() {
        assertEquals(
            TitleEdit(renameTo = "Project Plan", restoreFileName = false),
            titleEditFor(draft = "  Project Plan  ", fileName = "Daily"),
        )
        assertEquals(
            TitleEdit(renameTo = "笔记标题", restoreFileName = false),
            titleEditFor(draft = " 笔记标题 ", fileName = "未命名"),
        )
        assertEquals(
            TitleEdit(renameTo = "daily", restoreFileName = false),
            titleEditFor(draft = "daily", fileName = "Daily"),
        )
    }
}
