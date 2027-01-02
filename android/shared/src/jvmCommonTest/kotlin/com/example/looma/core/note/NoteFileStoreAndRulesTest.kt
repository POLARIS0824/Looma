package com.example.looma.core.note

import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.ImageSource
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.vault.VaultProvider
import java.io.File
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NoteFileStoreAndRulesTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newVault(): Pair<File, Vault> {
        val root = tempFolder.newFolder()
        return root to Vault(VaultId("v1"), root.absolutePath)
    }

    @Test
    fun createDeduplicatesAndSanitizesNames() = runTest {
        val (_, vault) = newVault()
        val store = NoteFileStore(vault)

        val first = store.create("a/b:c", FolderPath.Root, "one")
        val second = store.create("a/b:c", FolderPath.Root, "two")
        val untitled = store.create("   ...", FolderPath.Root, "")

        assertEquals(NotePath("a_b_c.md"), first.id.path)
        assertEquals(NotePath("a_b_c (1).md"), second.id.path)
        assertEquals(NotePath("Untitled.md"), untitled.id.path)
    }

    @Test
    fun pathRulesRejectTraversalInvalidNamesAndHiddenFiles() {
        val (root, _) = newVault()
        val rules = VaultPathRules(root)

        fun expectFailure(expected: VaultFileFailure, block: () -> Unit) {
            try {
                block()
                fail("Expected $expected")
            } catch (e: VaultFileException) {
                assertEquals(expected, e.failure)
            }
        }

        expectFailure(VaultFileFailure.INVALID_PATH) { rules.noteFile(NotePath("../escape.md")) }
        expectFailure(VaultFileFailure.INVALID_PATH) { rules.noteFile(NotePath("a/b.txt")) }
        expectFailure(VaultFileFailure.INVALID_NAME) { rules.createFolder(FolderPath.Root, "bad:name") }
        expectFailure(VaultFileFailure.INVALID_NAME) { rules.createFolder(FolderPath.Root, "a".repeat(73)) }
        expectFailure(VaultFileFailure.INVALID_NAME) { rules.createFolder(FolderPath.Root, ".hidden") }

        val hiddenTrash = File(root, ".looma/trash/sample.md").apply {
            parentFile.mkdirs()
            writeText("secret")
        }
        assertTrue(hiddenTrash.isFile)
        expectFailure(VaultFileFailure.INVALID_PATH) {
            rules.noteFile(NotePath(".looma/trash/sample.md"))
        }
    }

    @Test
    fun saveChecksOptimisticConcurrencyAndOverwriteBacksUp() = runTest {
        val (root, vault) = newVault()
        val store = NoteFileStore(vault)
        val created = store.create("Note", FolderPath.Root, "v1")
        val diskFile = File(root, created.id.path.relativePath)

        diskFile.writeText("external-v2")
        val externalRevision = NoteRevision.of("external-v2".toByteArray())

        try {
            store.save(created.id, "mine", NoteWriteMode.Checked(created.revision))
            fail("Expected NoteChangedExternallyException")
        } catch (e: NoteChangedExternallyException) {
            assertEquals(externalRevision, e.actualRevision)
        }

        val overwritten = store.save(created.id, "mine", NoteWriteMode.Overwrite(externalRevision))
        assertEquals("mine", overwritten.content)
        val backups = File(root, ".looma/conflicts").listFiles().orEmpty()
        assertEquals(1, backups.size)
        assertEquals("external-v2", backups.single().readText())
    }

    @Test
    fun invalidUtf8RejectedInStrictReadAndCheckedSaveButAllowedInOverwrite() = runTest {
        val (root, vault) = newVault()
        val store = NoteFileStore(vault)
        val badBytes = byteArrayOf(0xC3.toByte(), 0x28.toByte())
        val file = File(root, "broken.md").apply { writeBytes(badBytes) }
        val id = NoteId(vault.id, NotePath("broken.md"))
        val rev = NoteRevision.of(badBytes)

        try {
            store.read(id, requireUtf8 = true)
            fail("Expected UnsupportedNoteEncoding")
        } catch (_: UnsupportedNoteEncoding) {
        }

        try {
            store.save(id, "valid utf8", NoteWriteMode.Checked(rev))
            fail("Expected UnsupportedNoteEncoding in Checked mode")
        } catch (_: UnsupportedNoteEncoding) {
        }

        val saved = store.save(id, "valid utf8", NoteWriteMode.Overwrite(rev))
        assertEquals("valid utf8", saved.content)
        assertEquals("valid utf8", file.readText())
    }

    @Test
    fun conflictCopyReusesPreviousOrForksAndTruncatesMultibyteNameSafely() = runTest {
        val (root, vault) = newVault()
        val store = NoteFileStore(vault)
        val longChinese = "测".repeat(72)
        val created = store.create(longChinese, FolderPath.Root, "base")

        val copy1 = store.saveConflictCopy(created.id, "draft1", previous = null)
        assertTrue(File(root, copy1.id.path.relativePath).name.toByteArray(Charsets.UTF_8).size <= 255)

        val copy2 = store.saveConflictCopy(
            created.id,
            "draft2",
            previous = ConflictCopy(copy1.id, copy1.revision),
        )
        assertEquals(copy1.id, copy2.id)
        assertEquals("draft2", File(root, copy2.id.path.relativePath).readText())

        File(root, copy2.id.path.relativePath).writeText("external-edit")
        val copy3 = store.saveConflictCopy(
            created.id,
            "draft3",
            previous = ConflictCopy(copy2.id, copy2.revision),
        )
        assertFalse(copy3.id == copy2.id)

        assertFalse(store.discardConflictCopy(created.id, ConflictCopy(copy2.id, copy2.revision)))
        assertTrue(store.discardConflictCopy(created.id, ConflictCopy(copy3.id, copy3.revision)))
        assertFalse(File(root, copy3.id.path.relativePath).exists())
    }

    @Test
    fun trashRestoreFolderDeleteAndTrashIfWorkAsExpected() = runTest {
        val (root, vault) = newVault()
        val store = NoteFileStore(vault)
        val rules = VaultPathRules(root)

        val n1 = store.create("One", FolderPath("sub"), "body1")
        val n2 = store.create("Two", FolderPath("sub"), "body2")

        val trashed = store.trash(n1.id)
        assertEquals(n1.id.path, trashed.originalPath)
        assertEquals("One", trashed.title)
        assertEquals(1, store.trashed().size)

        File(root, n1.id.path.relativePath).writeText("occupying")
        val conflictRestore = store.restoreTrashed(listOf(trashed.trashId))
        assertEquals(0, conflictRestore.outcome.succeeded)
        assertEquals(1, conflictRestore.outcome.failed)

        File(root, n1.id.path.relativePath).delete()
        val okRestore = store.restoreTrashed(listOf(trashed.trashId))
        assertEquals(listOf(n1.id), okRestore.restored)
        assertEquals("body1", File(root, n1.id.path.relativePath).readText())

        try {
            rules.trashFolder(FolderPath("sub"), expected = listOf(n1.id.path))
            fail("Expected mismatch IO failure")
        } catch (e: VaultFileException) {
            assertEquals(VaultFileFailure.IO, e.failure)
        }

        val expectedPaths = rules.folderNotePaths(FolderPath("sub"))
        val folderDeleted = rules.trashFolder(FolderPath("sub"), expected = expectedPaths)
        assertEquals(2, folderDeleted.records.size)
        assertTrue(folderDeleted.directoryRemoved)

        assertEquals(ExternalTrashResult.Missing, store.trashIf(NotePath("none.md")) { true })
        val n3 = store.create("Three", FolderPath.Root, "body3")
        assertEquals(ExternalTrashResult.Skipped, store.trashIf(n3.id.path) { false })
        assertEquals(ExternalTrashResult.Trashed, store.trashIf(n3.id.path) { true })
        assertFalse(File(root, n3.id.path.relativePath).exists())
    }

    @Test
    fun trashListingAndRestoreRejectInvalidPathsAndSymlinks() {
        val (root, _) = newVault()
        val rules = VaultPathRules(root)
        val trashDir = File(root, ".looma/trash").apply { mkdirs() }

        fun seedTrash(trashId: String, originalPath: String, deletedAt: Long): Pair<File, File> {
            val mdFile = File(trashDir, "$trashId.md").apply { writeText("payload") }
            val metaFile = File(trashDir, "$trashId.properties").apply {
                writeText("originalPath=${originalPath.replace("\\", "\\\\")}\ndeletedAt=$deletedAt\n")
            }
            return mdFile to metaFile
        }

        fun expectInvalidPath(block: () -> Unit) {
            try {
                block()
                fail("Expected VaultFileFailure.INVALID_PATH")
            } catch (e: VaultFileException) {
                assertEquals(VaultFileFailure.INVALID_PATH, e.failure)
            }
        }

        val invalidTargets = listOf(
            "00000000-0000-0000-0000-000000000001" to ".looma/skills/test-marker/SKILL.md",
            "00000000-0000-0000-0000-000000000002" to ".obsidian/test-marker.json",
            "00000000-0000-0000-0000-000000000003" to "../escape.md",
            "00000000-0000-0000-0000-000000000004" to "nested\\backslash.md",
            "00000000-0000-0000-0000-000000000005" to "visible/note.txt",
        )

        val seededRecords = invalidTargets.mapIndexed { index, (id, target) ->
            val deletedAt = 1700000000000L + index
            val (mdFile, metaFile) = seedTrash(id, target, deletedAt)
            TrashRecord(id, NotePath(target), Instant.ofEpochMilli(deletedAt), mdFile, metaFile)
        }

        val realTarget = File(root, "real-source.md").apply { writeText("linked") }
        val symlinkMdId = "00000000-0000-0000-0000-000000000006"
        val symlinkMdFile = File(trashDir, "$symlinkMdId.md")
        createSymlinkOrSkip(symlinkMdFile.toPath(), realTarget.toPath())
        val symlinkMdMeta = File(trashDir, "$symlinkMdId.properties").apply {
            writeText("originalPath=restored-from-symlink.md\ndeletedAt=1700000000006\n")
        }

        val realMeta = File(root, "real-meta.properties").apply {
            writeText("originalPath=restored-from-meta-symlink.md\ndeletedAt=1700000000007\n")
        }
        val symlinkMetaId = "00000000-0000-0000-0000-000000000007"
        val symlinkMetaMd = File(trashDir, "$symlinkMetaId.md").apply { writeText("payload") }
        val symlinkMetaFile = File(trashDir, "$symlinkMetaId.properties")
        createSymlinkOrSkip(symlinkMetaFile.toPath(), realMeta.toPath())

        val validId = "00000000-0000-0000-0000-000000000008"
        seedTrash(validId, "deleted-folder/valid.md", 1700000000008L)

        val listed = rules.trashed()
        assertEquals(listOf(validId), listed.map { it.trashId })

        for (record in listed) {
            rules.restore(record)
        }

        assertFalse(File(root, ".looma/skills/test-marker/SKILL.md").exists())
        assertFalse(File(root, ".obsidian/test-marker.json").exists())
        assertFalse(File(root, "restored-from-symlink.md").exists())
        assertFalse(File(root, "restored-from-meta-symlink.md").exists())
        assertTrue(File(root, "deleted-folder/valid.md").isFile)
        assertEquals("payload", File(root, "deleted-folder/valid.md").readText())

        for (record in seededRecords) {
            expectInvalidPath { rules.restore(record) }
        }
        expectInvalidPath {
            rules.restore(
                TrashRecord(
                    symlinkMdId,
                    NotePath("restored-from-symlink.md"),
                    Instant.ofEpochMilli(1700000000006L),
                    symlinkMdFile,
                    symlinkMdMeta,
                ),
            )
        }
        expectInvalidPath {
            rules.restore(
                TrashRecord(
                    symlinkMetaId,
                    NotePath("restored-from-meta-symlink.md"),
                    Instant.ofEpochMilli(1700000000007L),
                    symlinkMetaMd,
                    symlinkMetaFile,
                ),
            )
        }
    }

    @Test
    fun noteFilesRespectsMaxSizeLimit() {
        val (root, _) = newVault()
        val huge = File(root, "huge.md").apply {
            writeBytes(ByteArray((MAX_MARKDOWN_BYTES + 1).toInt()))
        }
        try {
            readMarkdownBytes(huge)
            fail("Expected NoteTooLargeException")
        } catch (_: NoteTooLargeException) {
        }
    }

    @Test
    fun attachmentResolutionRespectsSecurityPriorityAndCacheInvalidation() {
        val (root, _) = newVault()
        val note = File(root, "dir/note.md").apply {
            parentFile.mkdirs()
            writeText("")
        }
        val nested = File(root, "assets/pic.png").apply {
            parentFile.mkdirs()
            writeBytes(byteArrayOf(1))
        }
        File(root, ".looma/hidden.png").apply {
            parentFile.mkdirs()
            writeBytes(byteArrayOf(1))
        }
        File(tempFolder.root, "outside.png").writeBytes(byteArrayOf(1))

        assertEquals(
            ImageSource.Remote("https://example.com/a.png", null),
            resolveImageSource(root.absolutePath, note.absolutePath, "https://example.com/a.png"),
        )
        assertNull(resolveImageSource(root.absolutePath, note.absolutePath, "http://example.com/a.png"))
        assertNull(resolveImageSource(root.absolutePath, note.absolutePath, ".looma/hidden.png"))
        assertNull(resolveImageSource(root.absolutePath, note.absolutePath, ".looma\\hidden.png"))
        assertNull(resolveImageSource(root.absolutePath, note.absolutePath, "../outside.png"))
        assertNull(resolveImageSource(root.absolutePath, note.absolutePath, "..\\..\\outside.png"))
        assertNull(resolveImageSource(root.absolutePath, note.absolutePath, "\\assets\\pic.png"))
        assertNull(resolveImageSource(root.absolutePath, note.absolutePath, "\\\\server\\share\\pic.png"))
        assertNull(resolveImageSource(root.absolutePath, note.absolutePath, "C:\\assets\\pic.png"))
        assertNull(resolveImageSource(root.absolutePath, note.absolutePath, "missing\\pic.png"))
        assertEquals(
            ImageSource.Local(nested.canonicalPath, null),
            resolveImageSource(root.absolutePath, note.absolutePath, "assets\\pic.png"),
        )
        assertEquals(
            ImageSource.Local(nested.canonicalPath, null),
            resolveImageSource(root.absolutePath, note.absolutePath, "..\\assets\\pic.png"),
        )
        assertEquals(
            ImageSource.Local(nested.canonicalPath, null),
            resolveImageSource(root.absolutePath, note.absolutePath, "pic.png"),
        )

        val newlyAdded = File(root, "assets/later.png").apply { writeBytes(byteArrayOf(2)) }
        assertNull(resolveImageSource(root.absolutePath, note.absolutePath, "later.png"))
        invalidateAttachmentIndex(root)
        assertEquals(
            ImageSource.Local(newlyAdded.canonicalPath, null),
            resolveImageSource(root.absolutePath, note.absolutePath, "later.png"),
        )
    }

    @Test
    fun recordAttachmentUpdatesWarmIndexAndIgnoresColdHiddenNonImageAndDuplicates() {
        val (root, _) = newVault()
        val note = File(root, "notes/demo.md").apply {
            parentFile?.mkdirs()
            writeText("")
        }
        val preexisting = File(root, "existing/pre.png").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(1))
        }
        val coldInserted = File(root, "assets/cold.png").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(2))
        }

        recordAttachment(root, coldInserted)
        assertEquals(
            ImageSource.Local(preexisting.canonicalPath, null),
            resolveImageSource(root.absolutePath, note.absolutePath, "pre.png"),
        )
        assertEquals(
            ImageSource.Local(coldInserted.canonicalPath, null),
            resolveImageSource(root.absolutePath, note.absolutePath, "cold.png"),
        )

        val warmAdded = File(root, "assets/warm.png").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(3))
        }
        recordAttachment(root, warmAdded)
        recordAttachment(root, warmAdded)
        assertEquals(
            ImageSource.Local(warmAdded.canonicalPath, null),
            resolveImageSource(root.absolutePath, note.absolutePath, "warm.png"),
        )
        assertFalse(hasOtherAttachmentNamed(root, warmAdded))

        val duplicateName = File(root, "other/warm.png").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(4))
        }
        recordAttachment(root, duplicateName)
        assertTrue(hasOtherAttachmentNamed(root, warmAdded))
        assertTrue(hasOtherAttachmentNamed(root, duplicateName))

        val hiddenTop = File(root, ".hidden/secret.png").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(5))
        }
        val hiddenNested = File(root, "assets/.dot/secret2.png").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(6))
        }
        val nonImage = File(root, "assets/readme.txt").apply {
            writeText("hello")
        }
        val outside = File(tempFolder.root, "outside-recorded.png").apply {
            writeBytes(byteArrayOf(7))
        }
        recordAttachment(root, hiddenTop)
        recordAttachment(root, hiddenNested)
        recordAttachment(root, nonImage)
        recordAttachment(root, outside)

        assertNull(resolveImageSource(root.absolutePath, note.absolutePath, "secret.png"))
        assertNull(resolveImageSource(root.absolutePath, note.absolutePath, "secret2.png"))
        assertNull(resolveImageSource(root.absolutePath, note.absolutePath, "readme.txt"))
        assertNull(resolveImageSource(root.absolutePath, note.absolutePath, "outside-recorded.png"))
        assertFalse(hasOtherAttachmentNamed(root, File(root, "assets/secret.png")))
        assertFalse(hasOtherAttachmentNamed(root, File(root, "assets/secret2.png")))
        assertFalse(hasOtherAttachmentNamed(root, File(root, "assets/outside-recorded.png")))
    }

    @Test
    fun writeAttachmentRunsFormatResultOutsideVaultWriteMutex() = runBlocking {
        val (root, vault) = newVault()
        val store = newNoteStore(vault)
        val enteredFormatResult = CountDownLatch(1)
        val releaseFormatResult = CountDownLatch(1)

        val attachmentJob = async(Dispatchers.IO) {
            store.writeAttachment(
                vaultId = vault.id,
                bytes = byteArrayOf(1, 2, 3),
                selectTarget = { vaultRoot -> File(vaultRoot, "assets/locked.png") to true },
                formatResult = { _, file ->
                    enteredFormatResult.countDown()
                    assertTrue(releaseFormatResult.await(5, TimeUnit.SECONDS))
                    file.name
                },
            )
        }

        try {
            assertTrue(enteredFormatResult.await(5, TimeUnit.SECONDS))
            val concurrentNote = store.create("Concurrent", FolderPath.Root, "body")
            assertEquals(NotePath("Concurrent.md"), concurrentNote.id.path)
        } finally {
            releaseFormatResult.countDown()
        }

        assertEquals("locked.png", attachmentJob.await())
        assertTrue(File(root, "assets/locked.png").isFile)
    }

    @Test
    fun batchAttachmentWritesKeepIndexWarmWithoutRepeatedVaultScans() = runTest {
        val (root, vault) = newVault()
        val store = newNoteStore(vault)
        val note = File(root, "notes/batch.md").apply {
            parentFile?.mkdirs()
            writeText("")
        }
        for (i in 0 until 250) {
            val dir = File(root, "folder-${i % 10}").apply { mkdirs() }
            File(dir, "note-$i.md").writeText("# Note $i")
        }
        File(root, "existing/shared.png").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(9))
        }

        val firstFile = store.writeAttachment(
            vaultId = vault.id,
            bytes = byteArrayOf(10),
            selectTarget = { vaultRoot -> File(vaultRoot, "assets/img-0.png") to true },
            formatResult = { vaultRoot, file ->
                assertFalse(hasOtherAttachmentNamed(vaultRoot, file))
                file
            },
        )
        assertEquals(
            ImageSource.Local(firstFile.canonicalPath, null),
            resolveImageSource(root.absolutePath, note.absolutePath, "img-0.png"),
        )

        val unindexedSentinel = File(root, "external/sentinel.png").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(99))
        }

        for (i in 1..25) {
            val name = "img-$i.png"
            val written = store.writeAttachment(
                vaultId = vault.id,
                bytes = byteArrayOf(i.toByte()),
                selectTarget = { vaultRoot -> File(vaultRoot, "assets/$name") to true },
                formatResult = { vaultRoot, file ->
                    assertFalse(hasOtherAttachmentNamed(vaultRoot, file))
                    file
                },
            )
            assertEquals(
                ImageSource.Local(written.canonicalPath, null),
                resolveImageSource(root.absolutePath, note.absolutePath, name),
            )
        }

        val deduplicated = store.writeAttachment(
            vaultId = vault.id,
            bytes = byteArrayOf(1),
            selectTarget = { vaultRoot -> File(vaultRoot, "assets/img-1.png") to false },
            formatResult = { vaultRoot, file ->
                assertFalse(hasOtherAttachmentNamed(vaultRoot, file))
                file
            },
        )
        assertEquals(File(root, "assets/img-1.png").canonicalFile, deduplicated.canonicalFile)

        val duplicateInAssets = store.writeAttachment(
            vaultId = vault.id,
            bytes = byteArrayOf(11),
            selectTarget = { vaultRoot -> File(vaultRoot, "assets/shared.png") to true },
            formatResult = { vaultRoot, file ->
                assertTrue(hasOtherAttachmentNamed(vaultRoot, file))
                file
            },
        )
        assertTrue(duplicateInAssets.isFile)

        assertNull(resolveImageSource(root.absolutePath, note.absolutePath, "sentinel.png"))

        store.applyExternalChanges(
            vault = vault,
            changed = emptyList(),
            removed = emptyList(),
            attachmentsChanged = true,
        )
        assertEquals(
            ImageSource.Local(unindexedSentinel.canonicalPath, null),
            resolveImageSource(root.absolutePath, note.absolutePath, "sentinel.png"),
        )
    }

    private fun newNoteStore(vault: Vault): NoteStore = NoteStore(
        vaults = object : VaultProvider {
            override suspend fun requireCurrentVault(): Vault = vault
        },
        index = object : NoteIndexPort {
            override suspend fun apply(change: NoteChange) = Unit
            override suspend fun linkHints(vaultId: VaultId): Map<NotePath, LinkHint> = emptyMap()
        },
    )

    @Test
    fun crlfReadNormalizesToLfCheckedNoOpSkipsRewriteAndEditedSaveRestoresCrlf() = runTest {
        val (root, vault) = newVault()
        val store = NoteFileStore(vault)
        val rawCrlf = "# Title\r\n\r\nLine 1\r\nLine 2\r\n"
        val rawBytes = rawCrlf.toByteArray(Charsets.UTF_8)
        val file = File(root, "windows.md").apply { writeBytes(rawBytes) }
        val id = NoteId(vault.id, NotePath("windows.md"))

        val loaded = store.read(id, requireUtf8 = true)
        assertEquals("# Title\n\nLine 1\nLine 2\n", loaded.content)
        assertFalse('\r' in loaded.content)
        assertEquals(LineEnding.CRLF, loaded.lineEnding)
        assertEquals(NoteRevision.of(rawBytes), loaded.revision)
        assertEquals(rawBytes.size.toLong(), loaded.sizeBytes)

        val noOp = store.save(id, loaded.content, NoteWriteMode.Checked(loaded.revision), loaded.lineEnding)
        assertEquals(loaded.revision, noOp.revision)
        assertEquals(LineEnding.CRLF, noOp.lineEnding)
        assertEquals(rawCrlf, file.readBytes().toString(Charsets.UTF_8))

        val edited = store.save(
            id,
            "# Title\n\nLine 1\nLine 2 edited\nLine 3\n",
            NoteWriteMode.Checked(noOp.revision),
            noOp.lineEnding,
        )
        val expectedDisk = "# Title\r\n\r\nLine 1\r\nLine 2 edited\r\nLine 3\r\n"
        val diskBytes = file.readBytes()
        assertEquals(expectedDisk, diskBytes.toString(Charsets.UTF_8))
        assertEquals(NoteRevision.of(diskBytes), edited.revision)
        assertEquals("# Title\n\nLine 1\nLine 2 edited\nLine 3\n", edited.content)
        assertEquals(LineEnding.CRLF, edited.lineEnding)
    }

    @Test
    fun createDefaultsToLfSupportsExplicitCrlfAndReadNormalizesLoneCr() = runTest {
        val (root, vault) = newVault()
        val store = NoteFileStore(vault)

        val defaultNote = store.create("DefaultLf", FolderPath.Root, "a\r\nb\rc")
        assertEquals(LineEnding.LF, defaultNote.lineEnding)
        assertEquals("a\nb\nc", defaultNote.content)
        assertEquals("a\nb\nc", File(root, defaultNote.id.path.relativePath).readBytes().toString(Charsets.UTF_8))

        val crlfNote = store.create("ExplicitCrlf", FolderPath.Root, "a\nb", LineEnding.CRLF)
        assertEquals(LineEnding.CRLF, crlfNote.lineEnding)
        assertEquals("a\nb", crlfNote.content)
        assertEquals("a\r\nb", File(root, crlfNote.id.path.relativePath).readBytes().toString(Charsets.UTF_8))

        val loneCrFile = File(root, "legacy-mac.md").apply { writeBytes("one\rtwo\rthree".toByteArray(Charsets.UTF_8)) }
        val loneCr = store.read(NoteId(vault.id, NotePath(loneCrFile.name)), requireUtf8 = true)
        assertEquals("one\ntwo\nthree", loneCr.content)
        assertEquals(LineEnding.LF, loneCr.lineEnding)
    }

    private fun createSymlinkOrSkip(link: Path, target: Path) {
        try {
            Files.createSymbolicLink(link, target)
        } catch (e: Exception) {
            val isWindows = System.getProperty("os.name")?.contains("Windows", ignoreCase = true) == true
            if (isWindows && (e is UnsupportedOperationException || e is FileSystemException)) {
                assumeTrue("Symlinks unavailable on Windows: ${e.message}", false)
            }
            throw e
        }
    }
}
