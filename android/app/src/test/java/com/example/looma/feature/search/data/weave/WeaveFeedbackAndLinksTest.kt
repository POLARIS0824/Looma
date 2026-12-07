//package com.example.looma.feature.search.data.weave
//
//import android.content.Context
//import androidx.test.core.app.ApplicationProvider
//import com.example.looma.core.model.NoteId
//import com.example.looma.core.model.NotePath
//import com.example.looma.core.model.VaultId
//import com.example.looma.core.model.wiki.Backlink
//import com.example.looma.core.model.wiki.WikiContext
//import com.example.looma.core.model.wiki.WikiGraph
//import com.example.looma.core.model.wiki.WikiNote
//import com.example.looma.core.markdown.MarkdownNavigation
//import com.example.looma.feature.note.api.NoteInsertion
//import com.example.looma.feature.search.domain.WeaveLinks
//import java.io.File
//import java.util.UUID
//import org.junit.After
//import org.junit.Assert.assertEquals
//import org.junit.Assert.assertFalse
//import org.junit.Assert.assertNotNull
//import org.junit.Assert.assertTrue
//import org.junit.Before
//import org.junit.Test
//import org.junit.runner.RunWith
//import org.robolectric.RobolectricTestRunner
//import org.robolectric.annotation.Config
//
//@RunWith(RobolectricTestRunner::class)
//@Config(sdk = [29])
//class WeaveFeedbackAndLinksTest {
//    private lateinit var context: Context
//    private lateinit var dbFile: File
//    private lateinit var store: WeaveFeedbackStore
//
//    private val vaultA = VaultId("vault-a")
//    private val vaultB = VaultId("vault-b")
//    private val sourceA = NoteId(vaultA, NotePath("SourceA.md"))
//    private val sourceB = NoteId(vaultA, NotePath("SourceB.md"))
//    private val sourceOtherVault = NoteId(vaultB, NotePath("SourceA.md"))
//    private val targetOne = NotePath("TargetOne.md")
//    private val targetTwo = NotePath("TargetTwo.md")
//    private val targetThree = NotePath("TargetThree.md")
//
//    @Before
//    fun setUp() {
//        context = ApplicationProvider.getApplicationContext()
//        dbFile = File(context.cacheDir, "weave-feedback-test-${UUID.randomUUID()}.db")
//        store = WeaveFeedbackStore(context, dbFile)
//    }
//
//    @After
//    fun tearDown() {
//        store.close()
//        dbFile.delete()
//        File("${dbFile.absolutePath}-wal").delete()
//        File("${dbFile.absolutePath}-shm").delete()
//    }
//
//    @Test
//    fun feedbackForReturnsEmptyMapWhenNoFeedbackRecorded() {
//        assertTrue(store.feedbackFor(sourceA).isEmpty())
//    }
//
//    @Test
//    fun togglePinTogglesPinnedStateOnAndOff() {
//        assertTrue(store.togglePin(sourceA, targetOne))
//        assertEquals(mapOf(targetOne to WeaveFeedbackState.Pinned), store.feedbackFor(sourceA))
//
//        assertFalse(store.togglePin(sourceA, targetOne))
//        assertTrue(store.feedbackFor(sourceA).isEmpty())
//    }
//
//    @Test
//    fun hideOverridesPinAndTogglePinCanRePinHiddenTarget() {
//        assertTrue(store.togglePin(sourceA, targetOne))
//        assertEquals(WeaveFeedbackState.Pinned, store.feedbackFor(sourceA)[targetOne])
//
//        store.hide(sourceA, targetOne)
//        assertEquals(WeaveFeedbackState.Hidden, store.feedbackFor(sourceA)[targetOne])
//
//        assertTrue(store.togglePin(sourceA, targetOne))
//        assertEquals(WeaveFeedbackState.Pinned, store.feedbackFor(sourceA)[targetOne])
//    }
//
//    @Test
//    fun unhideAllClearsOnlyHiddenForSourceWithoutTouchingPinsOrOtherNotes() {
//        store.togglePin(sourceA, targetOne)
//        store.hide(sourceA, targetTwo)
//        store.hide(sourceA, targetThree)
//        store.hide(sourceB, targetTwo)
//        store.hide(sourceOtherVault, targetTwo)
//
//        val cleared = store.unhideAll(sourceA)
//
//        assertEquals(2, cleared)
//        assertEquals(mapOf(targetOne to WeaveFeedbackState.Pinned), store.feedbackFor(sourceA))
//        assertEquals(mapOf(targetTwo to WeaveFeedbackState.Hidden), store.feedbackFor(sourceB))
//        assertEquals(mapOf(targetTwo to WeaveFeedbackState.Hidden), store.feedbackFor(sourceOtherVault))
//    }
//
//    @Test
//    fun linkAdditionHandlesEmptyNoteAndTrailingNewlines() {
//        assertEquals("[[Target]]\n", WeaveLinks.linkAddition("", "Target"))
//        assertEquals("\n\n[[Target]]\n", WeaveLinks.linkAddition("# Title\nBody", "Target"))
//        assertEquals("\n[[Target]]\n", WeaveLinks.linkAddition("# Title\nBody\n", "Target"))
//        assertEquals("[[Target]]\n", WeaveLinks.linkAddition("# Title\nBody\n\n", "Target"))
//    }
//
//    @Test
//    fun linkAdditionPreservesCrlfNewlines() {
//        assertEquals("\r\n\r\n[[Target]]\r\n", WeaveLinks.linkAddition("# Title\r\nBody", "Target"))
//        assertEquals("\r\n[[Target]]\r\n", WeaveLinks.linkAddition("# Title\r\nBody\r\n", "Target"))
//        assertEquals("[[Target]]\r\n", WeaveLinks.linkAddition("# Title\r\nBody\r\n\r\n", "Target"))
//    }
//
//    @Test
//    fun linkAdditionHandlesFrontmatterOnlyNoteAndPassageOffset() {
//        val frontmatterOnly = "---\ntags: [work]\n---\n"
//        assertEquals("\n[[Target]]\n", WeaveLinks.linkAddition(frontmatterOnly, "Target"))
//
//        val body = "First paragraph.\n\nSecond paragraph."
//        val passage = MarkdownNavigation.scan(body).passage(body, 2, 2)
//        assertNotNull(passage)
//        assertEquals("\n\n[[Target]]\n", WeaveLinks.linkAddition(body, "Target", passage!!.insertAt))
//    }
//
//    @Test
//    fun linkStillValidAcceptsValidEndAndPassageInsertions() {
//        val targetId = NoteId(vaultA, NotePath("Target.md"))
//        val wiki = wikiContextFor(sourceA, targetId)
//
//        val endBuffer = "# Source\nBody"
//        val endInsertion = NoteInsertion(endBuffer.length, WeaveLinks.linkAddition(endBuffer, "Target"))
//        assertTrue(WeaveLinks.linkStillValid(endBuffer, endInsertion, targetId, wiki))
//
//        val multiPara = "First paragraph.\n\nSecond paragraph."
//        val passage = MarkdownNavigation.scan(multiPara).passage(multiPara, 0, 5)!!
//        val passageInsertion = NoteInsertion(passage.insertAt, WeaveLinks.linkAddition(multiPara, "Target", passage.insertAt))
//        assertTrue(WeaveLinks.linkStillValid(multiPara, passageInsertion, targetId, wiki))
//
//        val listBuffer = "- list item"
//        val listPassage = MarkdownNavigation.scan(listBuffer).passage(listBuffer, 2, 6)!!
//        assertTrue(listPassage.inline)
//        val inlineInsertion = NoteInsertion(listPassage.insertAt, " [[Target]]")
//        assertTrue(WeaveLinks.linkStillValid(listBuffer, inlineInsertion, targetId, wiki))
//    }
//
//    @Test
//    fun linkStillValidRejectsDuplicateOutgoingLinksAndBacklinks() {
//        val targetId = NoteId(vaultA, NotePath("Target.md"))
//        val wiki = wikiContextFor(sourceA, targetId)
//
//        val alreadyLinked = "# Source\nSee [[Target]] for details."
//        val dupInsertion = NoteInsertion(alreadyLinked.length, WeaveLinks.linkAddition(alreadyLinked, "Target"))
//        assertFalse(WeaveLinks.linkStillValid(alreadyLinked, dupInsertion, targetId, wiki))
//
//        val aliasedLink = "# Source\nSee [[Target|Custom]] for details."
//        val aliasDupInsertion = NoteInsertion(aliasedLink.length, WeaveLinks.linkAddition(aliasedLink, "Target"))
//        assertFalse(WeaveLinks.linkStillValid(aliasedLink, aliasDupInsertion, targetId, wiki))
//
//        val wikiWithBacklink = WikiContext(
//            targets = mapOf("target" to targetId),
//            backlinks = listOf(Backlink(targetId, "Target")),
//            sourcePath = sourceA.path,
//            notes = listOf(WikiNote(sourceA, "SourceA"), WikiNote(targetId, "Target")),
//        )
//        val cleanBuffer = "# Source\nBody"
//        val cleanInsertion = NoteInsertion(cleanBuffer.length, WeaveLinks.linkAddition(cleanBuffer, "Target"))
//        assertFalse(WeaveLinks.linkStillValid(cleanBuffer, cleanInsertion, targetId, wikiWithBacklink))
//    }
//
//    @Test
//    fun linkStillValidRejectsInvalidOffsetsUnresolvedTargetsAndCodeBlocks() {
//        val targetId = NoteId(vaultA, NotePath("Target.md"))
//        val wiki = wikiContextFor(sourceA, targetId)
//        val buffer = "# Source\nBody"
//
//        assertFalse(WeaveLinks.linkStillValid(buffer, NoteInsertion(-1, "[[Target]]"), targetId, wiki))
//        assertFalse(WeaveLinks.linkStillValid(buffer, NoteInsertion(buffer.length + 1, "[[Target]]"), targetId, wiki))
//
//        val missingTarget = NoteId(vaultA, NotePath("Unknown.md"))
//        val unresolvedInsertion = NoteInsertion(buffer.length, WeaveLinks.linkAddition(buffer, "Unknown"))
//        assertFalse(WeaveLinks.linkStillValid(buffer, unresolvedInsertion, missingTarget, wiki))
//
//        val fenced = "```kotlin\nval x = 1\n```"
//        val insideFenceAt = fenced.indexOf("val x")
//        val fencedInsertion = NoteInsertion(insideFenceAt, "[[Target]]")
//        assertFalse(WeaveLinks.linkStillValid(fenced, fencedInsertion, targetId, wiki))
//    }
//
//    private fun wikiContextFor(source: NoteId, target: NoteId): WikiContext {
//        val notes = listOf(
//            WikiNote(source, "SourceA"),
//            WikiNote(target, "Target"),
//        )
//        return WikiGraph(notes, emptyMap()).contextFor(source)
//    }
//}
