package com.example.looma.core.note

import com.example.looma.core.index.buildIndexedNote
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NoteTextAndIndexedNoteTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun extractNoteTitleSkipsCodeBlocksAndFrontmatter() {
        val text = """
            ---
            title: Ignored Frontmatter
            ---
            ```md
            # Fake Heading In Code
            ```
            # Real Title
            Body line
        """.trimIndent()

        assertEquals("Real Title", extractNoteTitle(text, "Fallback"))
        assertEquals("Fallback", extractNoteTitle("```md\n# Code Only\n```", "Fallback"))
    }

    @Test
    fun checkboxAndWordCountsFollowDomainRules() {
        val text = """
            - [x] Done task
            - [ ] Todo task
            - [x]   
            你好 world 123
        """.trimIndent()

        assertEquals(CheckboxCounts(done = 1, total = 2), countCheckboxes(text))
        assertEquals(4, countNoteWords("你好 world 123"))
        assertEquals(10, countNoteCharacters("你好 world 123 \n\t"))
    }

    @Test
    fun buildIndexedNoteExtractsSnippetTagsLinksAndCover() {
        val root = tempFolder.newFolder("vault")
        val img = File(root, "assets/cover.png").apply {
            parentFile.mkdirs()
            writeBytes(byteArrayOf(1, 2, 3))
        }
        val noteFile = File(root, "dir/note.md").apply {
            parentFile.mkdirs()
            writeText("")
        }
        val content = """
            # My Note

            #tag-only-line

            Intro #work text with [[Target]] and [rel](../other.md#h1) and ![](../assets/cover.png).
        """.trimIndent()
        val vault = Vault(VaultId("v1"), root.absolutePath)
        val indexed = buildIndexedNote(
            vault = vault,
            path = NotePath("dir/note.md"),
            text = content,
            fingerprint = FileFingerprint(content.length.toLong(), 1_000L),
        )

        assertEquals("My Note", indexed.title)
        assertEquals(listOf("tag-only-line", "work"), indexed.tags)
        assertEquals(listOf("Target", "other.md"), indexed.links)
        assertEquals(img.canonicalPath, indexed.coverPath)
        assertFalse(indexed.snippet.contains("# My Note"))
        assertFalse(indexed.snippet.contains("#tag-only-line"))
        assertFalse(indexed.snippet.contains("#work"))
        assertTrue(indexed.snippet.startsWith("Intro text"))
    }

    @Test
    fun snippetClipsAt300Chars() {
        val root = tempFolder.newFolder("vault-clip")
        val body = (1..40).joinToString("\n") { "Line $it with enough content to exceed limit." }
        val vault = Vault(VaultId("v1"), root.absolutePath)
        val indexed = buildIndexedNote(
            vault = vault,
            path = NotePath("long.md"),
            text = body,
            fingerprint = FileFingerprint(body.length.toLong(), 1_000L),
        )

        assertTrue(indexed.snippet.length <= 300)
        assertTrue(indexed.snippet.isNotEmpty())
    }
}
