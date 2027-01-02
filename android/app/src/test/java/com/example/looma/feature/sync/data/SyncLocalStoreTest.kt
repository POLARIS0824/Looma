package com.example.looma.feature.sync.data

import com.example.looma.core.s3.S3RequestSigner
import com.example.looma.feature.sync.domain.SyncFileFilter
import com.example.looma.feature.sync.domain.SyncRelativePath
import com.example.looma.feature.sync.domain.SyncSkipReason
import com.example.looma.feature.sync.domain.SyncSkippedItem
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.Path
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SyncLocalStoreTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var root: File

    @Before
    fun setUp() {
        root = temporaryFolder.newFolder("vault")
    }

    @Test
    fun `scanLocalFiles skips hidden dirs, flags junk as InvalidPath, and marks FileTooLarge`() {
        writeVaultFile(".looma/trash/deleted.md", "trashed")
        writeVaultFile(".obsidian/workspace.json", "{}")
        writeVaultFile(".hidden-note.md", "secret")
        writeVaultFile("draft.tmp", "temp")
        writeVaultFile("~\$doc.md", "lock")
        writeVaultFile("sub/Thumbs.db", "thumb")
        val valid = writeVaultFile("notes/hello.md", "# Hello\n")

        val huge = File(root, "huge.bin")
        RandomAccessFile(huge, "rw").use { it.setLength(SyncFileFilter.MAX_SYNC_FILE_BYTES + 1L) }

        val result = SyncLocalStore.scanLocalFiles(root) {}

        assertTrue(result.complete)
        assertEquals(setOf(SyncRelativePath("notes/hello.md")), result.files.keys)
        assertEquals(valid.length(), result.files.getValue(SyncRelativePath("notes/hello.md")).sizeBytes)
        assertTrue(result.skipped.contains(SyncSkippedItem("draft.tmp", SyncSkipReason.InvalidPath)))
        assertTrue(result.skipped.contains(SyncSkippedItem("~\$doc.md", SyncSkipReason.InvalidPath)))
        assertTrue(result.skipped.contains(SyncSkippedItem("sub/Thumbs.db", SyncSkipReason.InvalidPath)))
        assertTrue(result.skipped.contains(SyncSkippedItem("huge.bin", SyncSkipReason.FileTooLarge)))
    }

    @Test
    fun `scanLocalFiles sets complete false when directory depth reaches MAX_SYNC_DEPTH`() {
        var dir = root
        for (i in 1..SyncFileFilter.MAX_SYNC_DEPTH) {
            dir = File(dir, "d$i")
        }
        assertTrue(dir.mkdirs())
        File(dir.parentFile, "at-limit.md").writeText("ok")
        File(dir, "too-deep.md").writeText("deep")

        val result = SyncLocalStore.scanLocalFiles(root) {}

        assertFalse(result.complete)
        val expectedPath = SyncRelativePath((1 until SyncFileFilter.MAX_SYNC_DEPTH).joinToString("/") { "d$it" } + "/at-limit.md")
        assertEquals(setOf(expectedPath), result.files.keys)
    }

    @Test
    fun `scanLocalFiles skips file symlinks, directory symlinks, dangling symlinks, and hidden entries`() {
        val outside = temporaryFolder.newFolder("outside")
        val outsideFile = File(outside, "secret.md").apply { writeText("outside") }
        val outsideDir = File(outside, "linked-dir").apply {
            mkdirs()
            File(this, "leak.md").writeText("leak")
        }

        val alpha = writeVaultFile("notes/alpha.md", "alpha")
        writeVaultFile("notes/beta.md", "beta")
        writeVaultFile("notes/draft.tmp", "temp")
        writeVaultFile("a/b/c/note.md", "nested")
        writeVaultFile(".looma/trash/deleted.md", "trashed")
        writeVaultFile(".hidden-file.md", "hidden")
        writeVaultFile(".hidden-dir/nested.md", "hidden-nested")

        createSymlinkOrSkip(File(root, "notes/link-to-inside.md").toPath(), alpha.toPath())
        createSymlinkOrSkip(File(root, "notes/link-to-outside.md").toPath(), outsideFile.toPath())
        createSymlinkOrSkip(File(root, "link-to-notes-dir").toPath(), File(root, "notes").toPath())
        createSymlinkOrSkip(File(root, "link-to-outside-dir").toPath(), outsideDir.toPath())
        createSymlinkOrSkip(File(root, "notes/dangling-link.md").toPath(), File(outside, "missing.md").toPath())
        createSymlinkOrSkip(File(root, ".hidden-link.md").toPath(), outsideFile.toPath())

        val result = SyncLocalStore.scanLocalFiles(root) {}

        assertTrue(result.complete)
        assertEquals(
            listOf(
                SyncRelativePath("notes/alpha.md"),
                SyncRelativePath("notes/beta.md"),
                SyncRelativePath("a/b/c/note.md"),
            ),
            result.files.keys.toList(),
        )
        assertEquals(
            listOf(SyncSkippedItem("notes/draft.tmp", SyncSkipReason.InvalidPath)),
            result.skipped,
        )
    }

    @Test
    fun `scanLocalFiles scans deeply nested vault of 1000 files accurately`() {
        val branchCount = 20
        val depthLevels = 15
        val filesPerBranch = 50
        val expectedOrder = mutableListOf<SyncRelativePath>()

        writeVaultFile(".looma/state/cache.json", "{}")
        for (b in 0 until branchCount) {
            val branchPrefix = "branch-${b.toString().padStart(2, '0')}"
            val nestedDirs = (1..depthLevels).joinToString("/") { "l${it.toString().padStart(2, '0')}" }
            val dirPath = "$branchPrefix/$nestedDirs"
            val leafDir = File(root, dirPath)
            assertTrue(leafDir.mkdirs())
            for (f in 0 until filesPerBranch) {
                val fileName = "note-${f.toString().padStart(2, '0')}.md"
                File(leafDir, fileName).writeText("# Note $b-$f\n")
                expectedOrder += SyncRelativePath("$dirPath/$fileName")
            }
        }

        val warmup = SyncLocalStore.scanLocalFiles(root) {}
        assertTrue(warmup.complete)
        assertEquals(branchCount * filesPerBranch, warmup.files.size)

        val iterations = 5
        val startNanos = System.nanoTime()
        var lastResult = warmup
        repeat(iterations) {
            lastResult = SyncLocalStore.scanLocalFiles(root) {}
        }
        val avgMillis = (System.nanoTime() - startNanos) / iterations / 1_000_000.0
        println("scanLocalFiles(1000 files, depth=${depthLevels + 2}) avg=${"%.2f".format(avgMillis)} ms")

        assertTrue(lastResult.complete)
        assertTrue(lastResult.skipped.isEmpty())
        assertEquals(expectedOrder, lastResult.files.keys.toList())
    }

    @Test
    fun `commitDownloadedNew creates nested file and handles AlreadyIdentical`() {
        val path = SyncRelativePath("folder/sub/note.md")
        val content = "remote body"
        val staged1 = stageText(content)
        val sha = sha256Of(content)

        val first = SyncLocalStore.commitDownloadedNew(root, path, staged1, sha)
        assertTrue(first is LocalCommitResult.Committed)
        assertEquals(content, File(root, path.value).readText())
        assertFalse(staged1.exists())

        val staged2 = stageText(content)
        val second = SyncLocalStore.commitDownloadedNew(root, path, staged2, sha)
        assertTrue(second is LocalCommitResult.AlreadyIdentical)
        assertFalse(staged2.exists())
    }

    @Test
    fun `commitDownloadedUpdate overwrites when sha matches and creates conflict copy when modified`() {
        val path = SyncRelativePath("note.md")
        val target = writeVaultFile(path.value, "v1")
        val shaV1 = sha256Of("v1")

        val stagedV2 = stageText("v2")
        val overwritten = SyncLocalStore.commitDownloadedUpdate(root, path, stagedV2, sha256Of("v2"), shaV1)
        assertTrue(overwritten is LocalCommitResult.Committed)
        assertEquals("v2", target.readText())

        target.writeText("local-edit")
        val stagedV3 = stageText("remote-v3")
        val conflicted = SyncLocalStore.commitDownloadedUpdate(root, path, stagedV3, sha256Of("remote-v3"), sha256Of("v2"))
        assertTrue(conflicted is LocalCommitResult.CommittedWithConflictCopy)
        conflicted as LocalCommitResult.CommittedWithConflictCopy
        assertEquals("remote-v3", target.readText())
        assertEquals("local-edit", conflicted.conflictFile.readText())
    }

    @Test
    fun `commitConflictResolution truncates CJK conflict filenames to 255 UTF-8 bytes and increments suffix`() {
        val longCjkStem = "笔".repeat(83)
        val path = SyncRelativePath("$longCjkStem.md")
        writeVaultFile(path.value, "local-1")

        val first = SyncLocalStore.commitConflictResolution(
            root = root,
            path = path,
            stagedRemoteFile = stageText("remote-1"),
            downloadedSha256 = sha256Of("remote-1"),
        )
        assertTrue(first is LocalCommitResult.CommittedWithConflictCopy)
        first as LocalCommitResult.CommittedWithConflictCopy
        assertTrue(first.conflictFile.name.toByteArray(Charsets.UTF_8).size <= 255)
        assertTrue(first.conflictFile.name.endsWith(".md"))
        assertEquals("local-1", first.conflictFile.readText())
        assertEquals("remote-1", first.file.readText())

        first.file.writeText("local-2")
        val second = SyncLocalStore.commitConflictResolution(
            root = root,
            path = path,
            stagedRemoteFile = stageText("remote-2"),
            downloadedSha256 = sha256Of("remote-2"),
        )
        assertTrue(second is LocalCommitResult.CommittedWithConflictCopy)
        second as LocalCommitResult.CommittedWithConflictCopy
        assertTrue(second.conflictFile.name.toByteArray(Charsets.UTF_8).size <= 255)
        assertTrue(first.conflictFile.exists())
        assertTrue(second.conflictFile.exists())
        assertTrue(first.conflictFile != second.conflictFile)
        assertEquals("local-2", second.conflictFile.readText())
    }

    @Test
    fun `deleteNonMarkdownIfUnchanged checks sha, deletes file, handles missing or directory, and prunes empty parents`() {
        val loomaKeep = writeVaultFile(".looma/keep.txt", "keep")
        val imgPath = SyncRelativePath("assets/nested/pic.png")
        val imgFile = writeVaultFile(imgPath.value, "png-bytes")

        assertEquals(
            LocalDeleteResult.LocalModifiedAbort,
            SyncLocalStore.deleteNonMarkdownIfUnchanged(root, imgPath, "0".repeat(64)),
        )
        assertTrue(imgFile.exists())

        assertEquals(
            LocalDeleteResult.Deleted,
            SyncLocalStore.deleteNonMarkdownIfUnchanged(root, imgPath, sha256Of("png-bytes")),
        )
        assertFalse(imgFile.exists())
        assertFalse(File(root, "assets").exists())
        assertTrue(root.isDirectory)
        assertTrue(loomaKeep.exists())

        assertEquals(
            LocalDeleteResult.AlreadyDeleted,
            SyncLocalStore.deleteNonMarkdownIfUnchanged(root, imgPath, sha256Of("png-bytes")),
        )

        val dirAsTarget = SyncRelativePath("assets/folder")
        assertTrue(File(root, dirAsTarget.value).mkdirs())
        assertEquals(
            LocalDeleteResult.LocalModifiedAbort,
            SyncLocalStore.deleteNonMarkdownIfUnchanged(root, dirAsTarget, sha256Of("ignored")),
        )
        assertTrue(File(root, dirAsTarget.value).isDirectory)
    }

    @Test
    fun `pruneEmptyParentsForPath removes empty ancestor folders without touching non-empty siblings or root`() {
        val emptyLeaf = File(root, "a/b/c")
        assertTrue(emptyLeaf.mkdirs())

        SyncLocalStore.pruneEmptyParentsForPath(root, SyncRelativePath("a/b/c/note.md"))

        assertFalse(File(root, "a").exists())
        assertTrue(root.isDirectory)

        val sibling = writeVaultFile("keep/sibling.md", "stay")
        val nestedEmpty = File(root, "keep/sub/deep")
        assertTrue(nestedEmpty.mkdirs())

        SyncLocalStore.pruneEmptyParentsForPath(root, SyncRelativePath("keep/sub/deep/note.md"))

        assertFalse(File(root, "keep/sub").exists())
        assertTrue(File(root, "keep").isDirectory)
        assertTrue(sibling.exists())
    }

    @Test
    fun `cleanStaleTempFiles removes staging entries without touching trash`() {
        val staged = SyncLocalStore.createStagingFile(root)
        val nestedDir = File(staged.parentFile, "nested").apply { mkdirs() }
        val nestedFile = File(nestedDir, "leftover.tmp").apply { writeText("x") }
        val trashKeep = writeVaultFile(".looma/trash/keep.md", "keep")

        SyncLocalStore.cleanStaleTempFiles(root)

        assertFalse(staged.exists())
        assertFalse(nestedFile.exists())
        assertFalse(nestedDir.exists())
        assertTrue(trashKeep.exists())
    }

    @Test
    fun `resolveSafeTarget rejects dot segments and hidden paths`() {
        val valid = SyncLocalStore.resolveSafeTarget(root, SyncRelativePath("dir/note.md"))
        assertEquals(File(root.canonicalFile, "dir/note.md"), valid)

        val unsafe = listOf(
            SyncRelativePath(".."),
            SyncRelativePath("."),
            SyncRelativePath("dir/../escape.md"),
            SyncRelativePath(".looma/secret.md"),
            SyncRelativePath("dir/.hidden/note.md"),
            SyncRelativePath(""),
        )
        for (path in unsafe) {
            assertThrows(IOException::class.java) {
                SyncLocalStore.resolveSafeTarget(root, path)
            }
        }
    }

    private fun writeVaultFile(relativePath: String, content: String): File {
        val file = File(root, relativePath)
        file.parentFile?.mkdirs()
        file.writeText(content)
        return file
    }

    private fun stageText(content: String): File =
        SyncLocalStore.createStagingFile(root).apply { writeText(content) }

    private fun sha256Of(content: String): String =
        S3RequestSigner.sha256Hex(content.toByteArray(Charsets.UTF_8))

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
