package com.example.looma.core.model

import com.example.looma.core.model.wiki.LocalNoteLink
import com.example.looma.core.model.wiki.WikiContext
import com.example.looma.core.model.wiki.WikiGraph
import com.example.looma.core.model.wiki.WikiNote
import com.example.looma.core.model.wiki.wikiNameOf
import com.example.looma.core.model.wiki.wikiPathOf
import java.io.ByteArrayInputStream
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun wikiGraphResolvesPartialPathSuffixesWithSameFolderPrecedenceAndBrokenSlashLinks() {
        val alphaGuide = WikiNote(id("a/sub/Guide.md"), "Alpha Guide")
        val zetaGuide = WikiNote(id("z/sub/Guide.md"), "Zeta Guide")
        val deeperGuide = WikiNote(id("xx/sub/Guide.md"), "Deeper Guide")
        val deepThree = WikiNote(id("root/mid/leaf/Spec.md"), "Deep Spec")
        val zetaSibling = WikiNote(id("z/sub/Index.md"), "Zeta Index")
        val outside = WikiNote(id("other/Home.md"), "Home")

        val graph = WikiGraph(
            notes = listOf(deeperGuide, zetaGuide, deepThree, alphaGuide, zetaSibling, outside),
            linksByNote = mapOf(
                zetaSibling.id to listOf("sub/Guide", "missing/Guide"),
                outside.id to listOf("sub/Guide.md", "mid/leaf/Spec", "root/missing/Spec"),
            ),
        )

        assertEquals(zetaGuide.id, graph.resolve("sub/Guide", zetaSibling.id.path))
        assertEquals(zetaGuide.id, graph.resolve("SUB\\guide.md", zetaSibling.id.path))
        assertEquals(alphaGuide.id, graph.resolve("sub/Guide", outside.id.path))
        assertEquals(deepThree.id, graph.resolve("leaf/Spec", outside.id.path))
        assertEquals(deepThree.id, graph.resolve("mid/leaf/Spec", outside.id.path))
        assertNull(graph.resolve("missing/Guide", outside.id.path))
        assertNull(graph.resolve("root/missing/Spec", outside.id.path))
        assertNull(graph.resolve("a/b/c/Guide", outside.id.path))

        assertEquals(listOf(zetaSibling.id), graph.backlinksOf(zetaGuide.id).map { it.id })
        assertEquals(listOf(outside.id), graph.backlinksOf(alphaGuide.id).map { it.id })
        assertEquals(listOf(outside.id), graph.backlinksOf(deepThree.id).map { it.id })

        val outsideContext = graph.context(outside.id)
        assertEquals(alphaGuide.id, outsideContext.resolve("sub/Guide"))
        assertEquals(deepThree.id, outsideContext.resolve("leaf/Spec"))
        assertNull(outsideContext.resolve("missing/Guide"))
    }

    @Test
    fun wikiContextLocalNotePreservesExactCaseAndFallbackWithoutIndexes() {
        val upper = WikiNote(id("docs/Guide.md"), "Upper Guide")
        val lower = WikiNote(id("docs/guide.md"), "Lower Guide")
        val nested = WikiNote(id("a/b/Target.md"), "Nested Target")
        val source = WikiNote(id("docs/Index.md"), "Index")

        val graph = WikiGraph(
            notes = listOf(upper, lower, nested, source),
            linksByNote = emptyMap(),
        )
        val indexedContext = graph.context(source.id)

        assertEquals(upper.id, indexedContext.localNote("Guide.md"))
        assertEquals(lower.id, indexedContext.localNote("guide.md"))
        assertNull(indexedContext.localNote("GUIDE.md"))
        assertEquals(nested.id, indexedContext.localNote("../a/b/Target.md#section"))
        assertNull(indexedContext.localNote("../a/b/target.md"))

        val fallbackContext = WikiContext(
            sourcePath = source.id.path,
            notes = listOf(upper, lower, nested, source),
        )
        assertEquals(upper.id, fallbackContext.localNote("Guide.md"))
        assertEquals(lower.id, fallbackContext.localNote("guide.md"))
        assertNull(fallbackContext.localNote("GUIDE.md"))
        assertEquals(nested.id, fallbackContext.resolve("b/Target"))
        assertNull(fallbackContext.resolve("missing/Target"))
    }

    @Test
    fun wikiGraphRebuildsAndResolvesLargeVaultWithSlashLinksQuickly() {
        val noteCount = 2000
        val notes = List(noteCount) { index ->
            val group = index / 100
            val sub = index % 20
            WikiNote(
                id = id("g$group/s$sub/Note$index.md"),
                title = "Note $index",
            )
        }
        val linksByNote = buildMap(noteCount) {
            for (index in 0 until noteCount) {
                val targetIndex = (index + 1) % noteCount
                val targetSub = targetIndex % 20
                put(
                    notes[index].id,
                    listOf(
                        "s$targetSub/Note$targetIndex",
                        "missing$index/Note$index",
                    ),
                )
            }
        }

        val startNanos = System.nanoTime()
        val graph = WikiGraph(notes = notes, linksByNote = linksByNote)
        val context = graph.context(notes[0].id)
        for (index in 0 until noteCount) {
            val sub = index % 20
            assertEquals(notes[index].id, graph.resolve("s$sub/Note$index", notes[0].id.path))
            assertNull(graph.resolve("missing$index/Note$index", notes[0].id.path))
            assertEquals(notes[index].id, context.localNote("../../g${index / 100}/s$sub/Note$index.md"))
        }
        val elapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L

        assertEquals(listOf(notes[noteCount - 1].id), context.backlinks.map { it.id })
        assertTrue("Expected large vault rebuild and lookups under 5000ms, took ${elapsedMillis}ms", elapsedMillis < 5_000L)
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
