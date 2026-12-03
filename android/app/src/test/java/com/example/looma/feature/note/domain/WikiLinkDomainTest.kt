package com.example.looma.feature.note.domain

import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.VaultId
import com.example.looma.core.model.wiki.WikiNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WikiLinkDomainTest {

    private val vaultA = VaultId("vault-a")

    private fun note(path: String, title: String, vault: VaultId = vaultA) =
        WikiNote(NoteId(vault, NotePath(path)), title)

    @Test
    fun filterCandidatesCapsBlankQueryAtSixInOriginalOrder() {
        val candidates = (1..8).map { note("n$it.md", "Note $it") }

        assertEquals(candidates.take(6), WikiLinkMatcher.filterCandidates(candidates, ""))
        assertEquals(candidates.take(6), WikiLinkMatcher.filterCandidates(candidates, "   "))
    }

    @Test
    fun filterCandidatesRanksPrefixAheadOfMidWordWithAlphabeticalTieBreak() {
        val candidates = listOf(
            note("1.md", "My Note"),
            note("2.md", "notebook"),
            note("3.md", "Note Alpha"),
            note("4.md", "Another note"),
            note("5.md", "Unrelated"),
        )

        val result = WikiLinkMatcher.filterCandidates(candidates, "  NOTE ")

        assertEquals(
            listOf("Note Alpha", "notebook", "Another note", "My Note"),
            result.map { it.title },
        )
    }

    @Test
    fun filterCandidatesCapsMatchesAtSixAndReturnsEmptyWhenNoneMatch() {
        val candidates = (1..9).map { note("item$it.md", "Topic $it") }

        assertEquals(6, WikiLinkMatcher.filterCandidates(candidates, "topic").size)
        assertEquals(emptyList<WikiNote>(), WikiLinkMatcher.filterCandidates(candidates, "missing"))
    }

    @Test
    fun filterCandidatesReturnsEmptyForEmptyCandidateList() {
        assertEquals(emptyList<WikiNote>(), WikiLinkMatcher.filterCandidates(emptyList(), ""))
        assertEquals(emptyList<WikiNote>(), WikiLinkMatcher.filterCandidates(emptyList(), "note"))
    }

    @Test
    fun filterCandidatesMatchesPathAndRanksTitleMatchAheadOfPathOnlyMatch() {
        val pathOnlyMatchB = note("roadmap/beta.md", "Beta Plan")
        val pathOnlyMatchA = note("roadmap/alpha.md", "Alpha Plan")
        val titleMatch = note("notes/overview.md", "Roadmap Overview")
        val unrelated = note("archive/other.md", "Other")
        val candidates = listOf(pathOnlyMatchB, unrelated, titleMatch, pathOnlyMatchA)

        val result = WikiLinkMatcher.filterCandidates(candidates, "roadmap")

        assertEquals(
            listOf(titleMatch, pathOnlyMatchA, pathOnlyMatchB),
            result,
        )
    }

    @Test
    fun filterCandidatesHandlesCjkAndSpecialCharacterQueries() {
        val cjkNote = note("daily/日记.md", "2026 日记")
        val cppNote = note("dev/cpp.md", "C++ Notes [v1.0]")
        val other = note("misc/other.md", "Other")
        val candidates = listOf(cjkNote, cppNote, other)

        assertEquals(listOf(cjkNote), WikiLinkMatcher.filterCandidates(candidates, "日记"))
        assertEquals(listOf(cppNote), WikiLinkMatcher.filterCandidates(candidates, "c++"))
        assertEquals(listOf(cppNote), WikiLinkMatcher.filterCandidates(candidates, "[v1.0]"))
    }

    @Test
    fun referenceForUsesUniqueBasenameAndConditionalAlias() {
        val matchingTitle = note("docs/Guide.md", "guide")
        val customTitle = note("docs/Spec.md", "  API Spec  ")
        val blankTitle = note("docs/Blank.md", "   ")
        val all = listOf(matchingTitle, customTitle, blankTitle)

        assertEquals("Guide", WikiLinkMatcher.referenceFor(matchingTitle, all))
        assertEquals("Spec|API Spec", WikiLinkMatcher.referenceFor(customTitle, all))
        assertEquals("Blank", WikiLinkMatcher.referenceFor(blankTitle, all))
    }

    @Test
    fun referenceForDisambiguatesDuplicateBasenamesCaseInsensitively() {
        val first = note("work/Guide.md", "Guide")
        val second = note("personal/guide.md", "personal/GUIDE")
        val third = note("archive/GUIDE.md", "")
        val all = listOf(first, second, third)

        assertEquals("work/Guide|Guide", WikiLinkMatcher.referenceFor(first, all))
        assertEquals("personal/guide", WikiLinkMatcher.referenceFor(second, all))
        assertEquals("archive/GUIDE", WikiLinkMatcher.referenceFor(third, all))
    }

    @Test
    fun referenceForHandlesUppercaseMdNestedFoldersTrimmedTitleAndLinkDelimiters() {
        val upperMdSameTitle = note("docs/README.MD", "readme")
        val upperMdCustomTitle = note("docs/CHANGELOG.MD", "Release Notes")
        val nestedUnique = note("a/b/c/Deep.md", "Deep")
        val nestedDup1 = note("a/b/Item.md", "Item")
        val nestedDup2 = note("a/c/Item.md", "Custom")
        val trimmedMatching = note("docs/Trimmed.md", "  trimmed  ")
        val pipeAndCloseInTitle = note("docs/Delim.md", "Alpha|Beta]]Gamma")
        val all = listOf(
            upperMdSameTitle,
            upperMdCustomTitle,
            nestedUnique,
            nestedDup1,
            nestedDup2,
            trimmedMatching,
            pipeAndCloseInTitle,
        )

        assertEquals("README", WikiLinkMatcher.referenceFor(upperMdSameTitle, all))
        assertEquals("CHANGELOG|Release Notes", WikiLinkMatcher.referenceFor(upperMdCustomTitle, all))
        assertEquals("Deep", WikiLinkMatcher.referenceFor(nestedUnique, all))
        assertEquals("a/b/Item|Item", WikiLinkMatcher.referenceFor(nestedDup1, all))
        assertEquals("a/c/Item|Custom", WikiLinkMatcher.referenceFor(nestedDup2, all))
        assertEquals("Trimmed", WikiLinkMatcher.referenceFor(trimmedMatching, all))

        val sanitized = WikiLinkMatcher.referenceFor(pipeAndCloseInTitle, all)
        assertTrue(sanitized.startsWith("Delim|"))
        assertFalse(sanitized.contains("]]"))
        assertTrue(sanitized.count { it == '|' } == 1)
    }

    @Test
    fun referenceForSanitizesReservedCharactersAndNewlinesInAlias() {
        val reservedInTitle = note("docs/Syntax.md", "Alpha|Beta[1]]\nGamma\rDelta")
        val onlyReservedInTitle = note("docs/OnlyReserved.md", "|[]\n\r")
        val all = listOf(reservedInTitle, onlyReservedInTitle)

        val sanitized = WikiLinkMatcher.referenceFor(reservedInTitle, all)
        assertTrue(sanitized.startsWith("Syntax|"))
        val aliasPart = sanitized.substringAfter('|')
        assertFalse(aliasPart.contains('|'))
        assertFalse(aliasPart.contains('['))
        assertFalse(aliasPart.contains(']'))
        assertFalse(aliasPart.contains('\n'))
        assertFalse(aliasPart.contains('\r'))

        assertEquals("OnlyReserved", WikiLinkMatcher.referenceFor(onlyReservedInTitle, all))
    }

    @Test
    fun referenceForHandlesAnchorCharactersInTargetAndTitle() {
        val hashInTarget = note("docs/Section#1.md", "Section")
        val caretInTarget = note("docs/Block^1.md", "Block")
        val anchorInTitleOnly = note("docs/Anchors.md", "C# & ^caret")
        val all = listOf(hashInTarget, caretInTarget, anchorInTitleOnly)

        assertEquals("Anchors|C# & ^caret", WikiLinkMatcher.referenceFor(anchorInTitleOnly, all))

        for (anchorNote in listOf(hashInTarget, caretInTarget)) {
            val result = runCatching { WikiLinkMatcher.referenceFor(anchorNote, all) }
            if (result.isSuccess) {
                val ref = result.getOrThrow()
                if (ref.isNotEmpty()) {
                    val targetPart = ref.substringBefore('|')
                    assertFalse(
                        "Target must not contain unescaped # or ^: $ref",
                        containsUnescapedAnchor(targetPart),
                    )
                }
            }
        }
    }

    private fun containsUnescapedAnchor(target: String): Boolean {
        for (i in target.indices) {
            val c = target[i]
            if ((c == '#' || c == '^') && (i == 0 || target[i - 1] != '\\')) {
                return true
            }
        }
        return false
    }
}
