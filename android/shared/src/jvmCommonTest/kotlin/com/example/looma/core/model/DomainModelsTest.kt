package com.example.looma.core.model

import com.example.looma.core.model.wiki.LocalNoteLink
import com.example.looma.core.model.wiki.WikiGraph
import com.example.looma.core.model.wiki.WikiNote
import com.example.looma.core.model.wiki.wikiNameOf
import com.example.looma.core.model.wiki.wikiPathOf
import java.io.ByteArrayInputStream
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DomainModelsTest {
    private val vaultId = VaultId("vault-1")

    private fun id(path: String) = NoteId(vaultId, NotePath(path))

    @Test
    fun wikiGraphResolvesExactPathSameFolderAndShortestPath() {
        val root = WikiNote(id("Guide.md"), "Root Guide")
        val sub = WikiNote(id("docs/Guide.md"), "")
        val deep = WikiNote(id("a/b/Guide.md"), "Deep Guide")
        val sibling = WikiNote(id("docs/Index.md"), "Index")
        val other = WikiNote(id("other/Note.md"), "Other")

        val graph = WikiGraph(
            notes = listOf(deep, sub, root, sibling, other),
            linksByNote = mapOf(
                sibling.id to listOf("Guide", "Index"),
                other.id to listOf("docs/Guide.md", "Guide"),
            ),
        )

        assertEquals(sub.id, graph.resolve("Guide", sibling.id.path))
        assertEquals(root.id, graph.resolve("Guide", other.id.path))
        assertEquals(sub.id, graph.resolve("docs/Guide.md", other.id.path))
        assertEquals(deep.id, graph.resolve("b/Guide", other.id.path))
        assertNull(graph.resolve("   ", other.id.path))

        val subContext = graph.context(sub.id)
        assertEquals(listOf(sibling.id, other.id), subContext.backlinks.map { it.id })
        assertEquals(listOf("Index", "Other"), subContext.backlinks.map { it.title })

        val siblingContext = graph.context(sibling.id)
        assertEquals(emptyList<NoteId>(), siblingContext.backlinks.map { it.id })
        assertEquals("Guide", wikiNameOf(sub.id.path))
        assertEquals("docs/Guide", wikiPathOf(sub.id.path))
        assertEquals("Guide", graph.context(other.id).linkables.first { it.id == sub.id }.title)
    }

    @Test
    fun localNoteLinkResolvesAndRoundTrips() {
        val source = NotePath("dir/sub/current.md")

        assertEquals(
            NotePath("dir/Target Note+1.md"),
            LocalNoteLink.resolve(source, "../Target%20Note+1.md#section"),
        )
        assertEquals(
            "../Target%20Note%2B1.md",
            LocalNoteLink.relativeLink(source, NotePath("dir/Target Note+1.md")),
        )
        assertEquals(
            NotePath("dir/sub/a/b.md"),
            LocalNoteLink.resolve(source, "a\\b.md"),
        )
        assertEquals(
            NotePath("dir/sibling.md"),
            LocalNoteLink.resolve(source, "..\\sibling.md"),
        )
        assertNull(LocalNoteLink.resolve(source, "../../../outside.md"))
        assertNull(LocalNoteLink.resolve(source, "..\\..\\..\\outside.md"))
        assertNull(LocalNoteLink.resolve(source, "/abs.md"))
        assertNull(LocalNoteLink.resolve(source, "\\abs.md"))
        assertNull(LocalNoteLink.resolve(source, "\\\\server\\share\\a.md"))
        assertNull(LocalNoteLink.resolve(source, "C:\\a.md"))
        assertNull(LocalNoteLink.resolve(source, "https://example.com/a.md"))
        assertNull(LocalNoteLink.resolve(source, "bad%ZZ.md"))
        assertNull(LocalNoteLink.resolve(source, "bad\u0000.md"))
        assertNull(LocalNoteLink.resolve(NotePath("dir\u0000/current.md"), "target.md"))
        assertNull(LocalNoteLink.resolve(NotePath("/abs/current.md"), "target.md"))
        assertNull(LocalNoteLink.resolve(NotePath("\\abs\\current.md"), "target.md"))
        assertNull(LocalNoteLink.resolve(NotePath("C:\\abs\\current.md"), "target.md"))
        for (candidate in listOf("bad?.md", "bad*.md", "bad<name>.md", "bad|name.md")) {
            if (runCatching { Paths.get(candidate) }.isFailure) {
                assertNull(LocalNoteLink.resolve(source, candidate))
            }
        }
        assertNull(LocalNoteLink.resolve(source, "note.txt"))
    }

    @Test
    fun imageSizeAndSplitParseExpectedFormats() {
        assertEquals(ImageSize(300, null), ImageSize.parse("300"))
        assertEquals(ImageSize(null, 200), ImageSize.parse("x200"))
        assertEquals(ImageSize(300, 200), ImageSize.parse("300x200"))
        assertNull(ImageSize.parse("0"))
        assertNull(ImageSize.parse("300x"))
        assertNull(ImageSize.parse("-10x20"))

        assertEquals("pic.png" to ImageSize(300, 200), splitImageSize("pic.png|300x200"))
        assertEquals("pic.png|caption" to null, splitImageSize("pic.png|caption"))
        assertEquals("|300" to null, splitImageSize("|300"))
    }

    @Test
    fun noteRevisionMatchesForBytesAndStream() {
        val bytes = "hello loom".toByteArray(Charsets.UTF_8)
        assertEquals(NoteRevision.of(bytes), NoteRevision.of(ByteArrayInputStream(bytes)))
    }
}
