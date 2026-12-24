package com.example.looma.feature.sync.data

import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.StalledRelocation
import com.example.looma.core.s3.S3Client
import com.example.looma.core.s3.S3ErrorKind
import com.example.looma.core.s3.S3Exception
import com.example.looma.core.s3.S3RequestSigner
import com.example.looma.feature.sync.domain.RemotePrefix
import com.example.looma.feature.sync.domain.S3SyncConfig
import com.example.looma.feature.sync.domain.SyncPhase
import com.example.looma.feature.sync.domain.SyncPlanItem
import com.example.looma.feature.sync.domain.SyncRelativePath
import com.example.looma.feature.sync.domain.SyncRunOutcome
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SyncEngineMockTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var vaultRoot: File
    private lateinit var vault: Vault
    private lateinit var dao: FakeSyncStateDao
    private lateinit var noteAccess: FakeSyncNoteAccess

    private val syncConfig = S3SyncConfig(
        endpoint = "https://s3.example.com",
        region = "us-east-1",
        bucket = "looma-bucket",
        accessKey = "AKIAEXAMPLE",
        secretKey = "secret-key",
        remotePrefix = "vault/",
        pathStyle = true,
    )

    private val prefix = RemotePrefix.normalizeOrNull(syncConfig.remotePrefix)!!
    private val targetKey = syncConfig.toEndpointConfig().targetKey(prefix)

    @Before
    fun setUp() {
        vaultRoot = tempFolder.newFolder("vault")
        vault = Vault(id = VaultId("vault-1"), rootPath = vaultRoot.absolutePath)
        dao = FakeSyncStateDao()
        noteAccess = FakeSyncNoteAccess(vaultRoot)
    }

    @Test
    fun `first sync preview reports initial sync and full sync uploads with If-None-Match and mtime and downloads remote`() = runTest {
        val localFile = writeVaultFile("local/note.md", "# Local Note\n")
        val mtimeMillis = 1_700_000_123_456L
        assertTrue(localFile.setLastModified(mtimeMillis))
        val actualMtime = localFile.lastModified()
        val expectedMtimeHeader = String.format(Locale.US, "%.3f", actualMtime / 1000.0)

        val remoteBytes = "# Remote Note\n".toByteArray(Charsets.UTF_8)
        val remoteEtag = md5Hex(remoteBytes)
        val remoteStore = FakeS3Server(bucket = syncConfig.bucket).apply {
            putObject(
                key = "vault/remote/welcome.md",
                bytes = remoteBytes,
                etag = remoteEtag,
            )
        }
        val engine = SyncEngine(remoteStore.toS3Client(), dao, noteAccess)

        val preview = engine.preview(vault, syncConfig) {}
        assertTrue(preview.plan.isInitialSync)
        assertEquals(1, preview.plan.uploadCount)
        assertEquals(1, preview.plan.downloadCount)
        assertFalse(File(vaultRoot, "remote/welcome.md").exists())
        assertNull(dao.getVaultState(vault.id.value, targetKey))

        var localMutatedCalled = false
        val summary = engine.sync(
            vault = vault,
            config = syncConfig,
            checkVaultStillActive = {},
            onProgress = { _, _, _ -> },
            onLocalMutated = { localMutatedCalled = true },
        )

        assertEquals(SyncRunOutcome.SUCCEEDED, summary.outcome)
        assertEquals(1, summary.uploaded)
        assertEquals(1, summary.downloaded)
        assertEquals(0, summary.conflicts)
        assertEquals(0, summary.failed)
        assertTrue(summary.mutatedLocal)
        assertTrue(localMutatedCalled)

        val putReq = remoteStore.requests.single { it.method == HttpMethod.Put }
        assertEquals("/looma-bucket/vault/local/note.md", putReq.encodedPath)
        assertEquals("*", putReq.headers[HttpHeaders.IfNoneMatch])
        assertEquals(expectedMtimeHeader, putReq.headers["x-amz-meta-mtime"])
        assertEquals("text/markdown; charset=utf-8", putReq.headers[HttpHeaders.ContentType])
        assertEquals("# Local Note\n", remoteStore.objects.getValue("vault/local/note.md").bytes.toString(Charsets.UTF_8))

        val getReq = remoteStore.requests.single { it.method == HttpMethod.Get && !it.isList }
        assertEquals("\"$remoteEtag\"", getReq.headers[HttpHeaders.IfMatch])
        assertEquals("# Remote Note\n", File(vaultRoot, "remote/welcome.md").readText())

        val state = dao.getVaultState(vault.id.value, targetKey)
        assertNotNull(state)
        assertTrue(state!!.hasCompletedInitialSync)
        assertEquals(setOf("local/note.md", "remote/welcome.md"), dao.entriesFor(vault.id.value, targetKey).map { it.path }.toSet())

        val secondPreview = engine.preview(vault, syncConfig) {}
        assertFalse(secondPreview.plan.isInitialSync)
        assertTrue(secondPreview.plan.items.isEmpty())
        assertEquals(2, secondPreview.plan.unchangedCount)
    }

    @Test
    fun `identical local and remote content adopts matched baseline without redundant transfer`() = runTest {
        val content = "# Same Content\n"
        val bytes = content.toByteArray(Charsets.UTF_8)
        writeVaultFile("same.md", content)

        val remoteStore = FakeS3Server(bucket = syncConfig.bucket).apply {
            putObject(key = "vault/same.md", bytes = bytes, etag = md5Hex(bytes))
        }
        val engine = SyncEngine(remoteStore.toS3Client(), dao, noteAccess)

        val preview = engine.preview(vault, syncConfig) {}
        assertEquals(1, preview.plan.matchedCount)
        assertEquals(0, preview.plan.uploadCount)
        assertEquals(0, preview.plan.downloadCount)
        assertTrue(preview.plan.items.single() is SyncPlanItem.AdoptMatched)

        remoteStore.requests.clear()
        var localMutated = false
        val summary = engine.sync(
            vault = vault,
            config = syncConfig,
            checkVaultStillActive = {},
            onProgress = { _, _, _ -> },
            onLocalMutated = { localMutated = true },
        )

        assertEquals(SyncRunOutcome.SUCCEEDED, summary.outcome)
        assertEquals(0, summary.uploaded)
        assertEquals(0, summary.downloaded)
        assertEquals(0, summary.conflicts)
        assertFalse(summary.mutatedLocal)
        assertFalse(localMutated)
        assertTrue(noteAccess.externalChangesCalls.isEmpty())
        assertTrue(remoteStore.requests.all { it.method == HttpMethod.Get && it.isList })

        val baseline = dao.entriesFor(vault.id.value, targetKey).single()
        assertEquals("same.md", baseline.path)
        assertEquals(sha256Hex(bytes), baseline.localSha256)
        assertEquals(md5Hex(bytes), baseline.remoteEtag)
    }

    @Test
    fun `conflict overwrites target with remote, preserves local conflict copy, and uploads conflict copy with If-None-Match`() = runTest {
        writeVaultFile("notes/conflict.md", "local diverged content")
        val remoteBytes = "remote diverged content".toByteArray(Charsets.UTF_8)
        val remoteStore = FakeS3Server(bucket = syncConfig.bucket).apply {
            putObject(key = "vault/notes/conflict.md", bytes = remoteBytes, etag = md5Hex(remoteBytes))
        }
        val engine = SyncEngine(remoteStore.toS3Client(), dao, noteAccess)

        val summary = engine.sync(
            vault = vault,
            config = syncConfig,
            checkVaultStillActive = {},
            onProgress = { _, _, _ -> },
        )

        assertEquals(SyncRunOutcome.SUCCEEDED_WITH_CONFLICTS, summary.outcome)
        assertEquals(1, summary.conflicts)
        assertEquals(1, summary.downloaded)
        assertEquals(1, summary.uploaded)
        assertEquals(0, summary.failed)
        assertTrue(summary.mutatedLocal)

        val targetFile = File(vaultRoot, "notes/conflict.md")
        assertEquals("remote diverged content", targetFile.readText())

        val siblings = File(vaultRoot, "notes").listFiles().orEmpty()
        val conflictFile = siblings.single { it.name != "conflict.md" }
        assertTrue("Expected conflict marker in ${conflictFile.name}", conflictFile.name.contains(" (conflicted copy "))
        assertTrue(conflictFile.name.endsWith(".md"))
        assertEquals("local diverged content", conflictFile.readText())

        val conflictRelPath = "notes/${conflictFile.name}"
        val conflictPut = remoteStore.requests.single { it.method == HttpMethod.Put }
        assertEquals("*", conflictPut.headers[HttpHeaders.IfNoneMatch])
        assertNotNull(conflictPut.headers["x-amz-meta-mtime"])
        assertEquals(
            "local diverged content",
            remoteStore.objects.getValue("vault/$conflictRelPath").bytes.toString(Charsets.UTF_8),
        )

        val entriesByPath = dao.entriesFor(vault.id.value, targetKey).associateBy { it.path }
        assertTrue("notes/conflict.md" in entriesByPath)
        assertTrue(conflictRelPath in entriesByPath)

        val extCall = noteAccess.externalChangesCalls.single()
        assertEquals(
            setOf(NotePath("notes/conflict.md"), NotePath(conflictRelPath)),
            extCall.changedNotes.toSet(),
        )
        assertTrue(extCall.removedNotes.isEmpty())
        assertFalse(extCall.attachmentsChanged)
    }

    @Test
    fun `DeleteLocal trashes markdown via SyncNoteAccess, deletes non-markdown via SyncLocalStore, prunes parents, and aborts on local modification`() = runTest {
        val mdFile = writeVaultFile("folder/sub/removed.md", "old markdown")
        val pngFile = writeVaultFile("assets/nested/pic.png", "png-data")
        val modifiedMd = writeVaultFile("keep/modified.md", "edited locally")
        val modifiedBin = writeVaultFile("assets/edited.png", "edited-png")

        val oldMdSha = sha256Hex("old markdown".toByteArray())
        val pngSha = sha256Hex("png-data".toByteArray())
        val originalModifiedMdSha = sha256Hex("before-edit".toByteArray())
        val originalModifiedBinSha = sha256Hex("before-edit-png".toByteArray())

        seedCompletedInitialSync()
        val oldMtime = 1_600_000_000_000L
        assertTrue(mdFile.setLastModified(oldMtime))
        assertTrue(pngFile.setLastModified(oldMtime))
        assertTrue(modifiedMd.setLastModified(oldMtime))
        assertTrue(modifiedBin.setLastModified(oldMtime))

        dao.upsertEntries(
            listOf(
                entry("folder/sub/removed.md", oldMdSha, mdFile.length(), mdFile.lastModified(), "etag-md"),
                entry("assets/nested/pic.png", pngSha, pngFile.length(), pngFile.lastModified(), "etag-png"),
                entry("keep/modified.md", originalModifiedMdSha, modifiedMd.length(), modifiedMd.lastModified(), "etag-mod-md"),
                entry("assets/edited.png", originalModifiedBinSha, modifiedBin.length(), modifiedBin.lastModified(), "etag-mod-bin"),
            ),
        )
        // Simulate local modification occurring after planning would see unchanged stats:
        // set baseline size/mtime to current file stats with old sha, and leave file content modified on disk
        // while keeping syncedAtMillis far enough past mtime so planner does not hash and emits DeleteLocal.
        // For modifiedMd and modifiedBin, planner sees size/mtime matching baseline and emits DeleteLocal(expectedSha=original).
        val remoteStore = FakeS3Server(bucket = syncConfig.bucket)
        val engine = SyncEngine(remoteStore.toS3Client(), dao, noteAccess)

        var localMutatedCalled = false
        val summary = engine.sync(
            vault = vault,
            config = syncConfig,
            checkVaultStillActive = {},
            onProgress = { _, _, _ -> },
            onLocalMutated = { localMutatedCalled = true },
        )

        assertEquals(SyncRunOutcome.PARTIAL, summary.outcome)
        assertEquals(2, summary.deletedLocal)
        assertEquals(2, summary.failed)
        assertTrue(summary.mutatedLocal)
        assertTrue(localMutatedCalled)

        // Markdown file was trashed via SyncNoteAccess and empty parent dirs pruned
        assertEquals(
            setOf(NotePath("folder/sub/removed.md"), NotePath("keep/modified.md")),
            noteAccess.trashCalls.map { it.first }.toSet(),
        )
        assertFalse(mdFile.exists())
        assertFalse(File(vaultRoot, "folder").exists())

        // Non-markdown file was deleted via SyncLocalStore and empty parent dirs pruned
        assertFalse(pngFile.exists())
        assertFalse(File(vaultRoot, "assets/nested").exists())

        // Modified files aborted deletion and remained on disk
        assertTrue(modifiedMd.exists())
        assertEquals("edited locally", modifiedMd.readText())
        assertTrue(modifiedBin.exists())
        assertEquals("edited-png", modifiedBin.readText())

        // Baselines cleared only for deleted entries; aborted entries keep baselines
        val remainingPaths = dao.entriesFor(vault.id.value, targetKey).map { it.path }.toSet()
        assertEquals(setOf("keep/modified.md", "assets/edited.png"), remainingPaths)

        // Both trashed markdown and deleted non-markdown flush in one applyExternalChanges call
        val extCall = noteAccess.externalChangesCalls.single()
        assertTrue(extCall.changedNotes.isEmpty())
        assertEquals(listOf(NotePath("folder/sub/removed.md")), extCall.removedNotes)
        assertTrue(extCall.attachmentsChanged)
    }

    @Test
    fun `DeleteRemote verifies ETag with HEAD, deletes remote object, and clears baseline`() = runTest {
        val remoteBytes = "deleted locally".toByteArray(Charsets.UTF_8)
        val remoteEtag = md5Hex(remoteBytes)
        val remoteStore = FakeS3Server(bucket = syncConfig.bucket).apply {
            putObject(key = "vault/gone.md", bytes = remoteBytes, etag = remoteEtag)
        }
        seedCompletedInitialSync()
        dao.upsertEntry(
            entry(
                path = "gone.md",
                localSha256 = sha256Hex(remoteBytes),
                localSize = remoteBytes.size.toLong(),
                localModified = 1_600_000_000_000L,
                remoteEtag = remoteEtag,
                remoteSize = remoteBytes.size.toLong(),
            ),
        )
        val engine = SyncEngine(remoteStore.toS3Client(), dao, noteAccess)

        val summary = engine.sync(
            vault = vault,
            config = syncConfig,
            checkVaultStillActive = {},
            onProgress = { _, _, _ -> },
        )

        assertEquals(SyncRunOutcome.SUCCEEDED, summary.outcome)
        assertEquals(1, summary.deletedRemote)
        assertEquals(0, summary.failed)
        assertFalse(summary.mutatedLocal)
        assertFalse("vault/gone.md" in remoteStore.objects)
        assertTrue(dao.entriesFor(vault.id.value, targetKey).isEmpty())

        val nonListMethods = remoteStore.requests.filterNot { it.isList }.map { it.method }
        assertEquals(listOf(HttpMethod.Head, HttpMethod.Delete), nonListMethods)
    }

    @Test
    fun `DeleteRemote aborts when remote ETag changed before delete`() = runTest {
        val initialBytes = "v1".toByteArray(Charsets.UTF_8)
        val initialEtag = md5Hex(initialBytes)
        val remoteStore = FakeS3Server(bucket = syncConfig.bucket).apply {
            putObject(key = "vault/race.md", bytes = initialBytes, etag = initialEtag)
            // After listing returns initialEtag, HEAD observes a newer ETag from another device
            headEtagOverride["vault/race.md"] = "changed-etag-on-server"
        }
        seedCompletedInitialSync()
        dao.upsertEntry(
            entry(
                path = "race.md",
                localSha256 = sha256Hex(initialBytes),
                localSize = initialBytes.size.toLong(),
                localModified = 1_600_000_000_000L,
                remoteEtag = initialEtag,
                remoteSize = initialBytes.size.toLong(),
            ),
        )
        val engine = SyncEngine(remoteStore.toS3Client(), dao, noteAccess)

        val summary = engine.sync(
            vault = vault,
            config = syncConfig,
            checkVaultStillActive = {},
            onProgress = { _, _, _ -> },
        )

        assertEquals(SyncRunOutcome.FAILED, summary.outcome)
        assertEquals(0, summary.deletedRemote)
        assertEquals(1, summary.failed)
        assertTrue("vault/race.md" in remoteStore.objects)
        assertEquals(1, dao.entriesFor(vault.id.value, targetKey).size)
        assertTrue(remoteStore.requests.none { it.method == HttpMethod.Delete })
    }

    @Test
    fun `stalled relocation blocks preview and sync with SyncStalledRelocationException`() = runTest {
        val stalled = StalledRelocation(
            journalId = "op-stalled-1",
            sourcePath = "old.md",
            destinationPath = "new.md",
        )
        noteAccess.stalledRelocation = stalled
        val remoteStore = FakeS3Server(bucket = syncConfig.bucket)
        val engine = SyncEngine(remoteStore.toS3Client(), dao, noteAccess)

        try {
            engine.preview(vault, syncConfig) {}
            fail("Expected SyncStalledRelocationException from preview")
        } catch (e: SyncStalledRelocationException) {
            assertEquals(stalled, e.stalled)
        }

        try {
            engine.sync(
                vault = vault,
                config = syncConfig,
                checkVaultStillActive = {},
                onProgress = { _, _, _ -> },
            )
            fail("Expected SyncStalledRelocationException from sync")
        } catch (e: SyncStalledRelocationException) {
            assertEquals(stalled, e.stalled)
        }

        assertTrue(remoteStore.requests.isEmpty())
    }

    @Test
    fun `applyExternalChanges receives exact markdown changedNotes and attachmentsChanged flag`() = runTest {
        val noteA = "# Note A".toByteArray(Charsets.UTF_8)
        val noteB = "# Note B".toByteArray(Charsets.UTF_8)
        val imageBytes = byteArrayOf(1, 2, 3, 4)

        // Scenario 1: downloading markdown files only -> attachmentsChanged = false
        val remoteOnlyMd = FakeS3Server(bucket = syncConfig.bucket).apply {
            putObject("vault/a.md", noteA, md5Hex(noteA))
            putObject("vault/dir/b.md", noteB, md5Hex(noteB))
        }
        val engine1 = SyncEngine(remoteOnlyMd.toS3Client(), dao, noteAccess)
        engine1.sync(vault, syncConfig, checkVaultStillActive = {}, onProgress = { _, _, _ -> })

        val call1 = noteAccess.externalChangesCalls.single()
        assertEquals(listOf(NotePath("a.md"), NotePath("dir/b.md")), call1.changedNotes)
        assertTrue(call1.removedNotes.isEmpty())
        assertFalse(call1.attachmentsChanged)

        // Scenario 2: downloading an attachment + another markdown note -> attachmentsChanged = true
        noteAccess.externalChangesCalls.clear()
        val noteC = "# Note C".toByteArray(Charsets.UTF_8)
        remoteOnlyMd.putObject("vault/c.md", noteC, md5Hex(noteC))
        remoteOnlyMd.putObject("vault/attachments/pic.png", imageBytes, md5Hex(imageBytes))

        engine1.sync(vault, syncConfig, checkVaultStillActive = {}, onProgress = { _, _, _ -> })

        val call2 = noteAccess.externalChangesCalls.single()
        assertEquals(listOf(NotePath("c.md")), call2.changedNotes)
        assertTrue(call2.removedNotes.isEmpty())
        assertTrue(call2.attachmentsChanged)

        // Scenario 3: deleting only a markdown note defers indexing to a single applyExternalChanges call
        noteAccess.externalChangesCalls.clear()
        remoteOnlyMd.objects.remove("vault/a.md")
        var localMutatedOnDelete = false
        val summary3 = engine1.sync(
            vault = vault,
            config = syncConfig,
            checkVaultStillActive = {},
            onProgress = { _, _, _ -> },
            onLocalMutated = { localMutatedOnDelete = true },
        )
        assertEquals(1, summary3.deletedLocal)
        assertTrue(summary3.mutatedLocal)
        assertTrue(localMutatedOnDelete)
        val call3 = noteAccess.externalChangesCalls.single()
        assertTrue(call3.changedNotes.isEmpty())
        assertEquals(listOf(NotePath("a.md")), call3.removedNotes)
        assertFalse(call3.attachmentsChanged)
        assertTrue(noteAccess.trashCalls.any { it.first == NotePath("a.md") })
    }

    @Test
    fun `S3Client testListAccess issues ListObjectsV2 with max-keys 1 and handles success and auth or bucket errors`() = runTest {
        val capturedQueries = mutableListOf<Map<String, String?>>()
        val capturedMethods = mutableListOf<HttpMethod>()
        val okClient = mockS3Client { request ->
            capturedMethods += request.method
            capturedQueries += mapOf(
                "list-type" to request.url.parameters["list-type"],
                "max-keys" to request.url.parameters["max-keys"],
                "prefix" to request.url.parameters["prefix"],
            )
            respond(
                content = """
                    <ListBucketResult>
                      <IsTruncated>false</IsTruncated>
                    </ListBucketResult>
                """.trimIndent(),
                status = HttpStatusCode.OK,
            )
        }

        val endpointConfig = syncConfig.toEndpointConfig()
        okClient.testListAccess(endpointConfig, prefix = "vault/")
        assertEquals(listOf(HttpMethod.Get), capturedMethods)
        assertEquals(
            mapOf("list-type" to "2", "max-keys" to "1", "prefix" to "vault/"),
            capturedQueries.single(),
        )

        val authFailClient = mockS3Client {
            respond(
                content = "<Error><Code>AccessDenied</Code><Message>Access Denied</Message></Error>",
                status = HttpStatusCode.Forbidden,
            )
        }
        try {
            authFailClient.testListAccess(endpointConfig, prefix = "vault/")
            fail("Expected AuthFailed")
        } catch (e: S3Exception) {
            assertEquals(S3ErrorKind.AuthFailed, e.kind)
            assertEquals(403, e.statusCode)
        }

        val noBucketClient = mockS3Client {
            respond(
                content = "<Error><Code>NoSuchBucket</Code><Message>The specified bucket does not exist</Message></Error>",
                status = HttpStatusCode.NotFound,
            )
        }
        try {
            noBucketClient.testListAccess(endpointConfig, prefix = "vault/")
            fail("Expected BucketNotFound")
        } catch (e: S3Exception) {
            assertEquals(S3ErrorKind.BucketNotFound, e.kind)
            assertEquals(404, e.statusCode)
        }
    }

    @Test
    fun `applyBaselineDelta chunks deletes to at most 500 paths per SQLite statement`() = runTest {
        val total = 1_205
        val entries = (1..total).map { i ->
            entry(
                path = "notes/n$i.md",
                localSha256 = "sha-$i",
                localSize = 10L,
                localModified = 1_600_000_000_000L,
                remoteEtag = "etag-$i",
            )
        }
        dao.upsertEntries(entries)
        dao.resetMetrics()

        dao.applyBaselineDelta(
            vaultId = vault.id.value,
            targetKey = targetKey,
            upserts = emptyList(),
            deletes = entries.map { it.path },
        )

        assertEquals(1, dao.applyBaselineDeltaCalls)
        assertEquals(0, dao.deleteEntryCalls)
        assertEquals(3, dao.deleteEntriesCalls)
        assertEquals(listOf(500, 500, 205), dao.deleteChunkSizes)
        assertTrue(dao.deleteChunkSizes.all { it <= SyncStateDao.MAX_SQL_DELETE_PATHS })
        assertTrue(dao.entriesFor(vault.id.value, targetKey).isEmpty())
    }

    @Test
    fun `sync aborts and cancellations flush buffered baselines under NonCancellable and run deferred index updates`() = runTest {
        val adoptCount = 35
        val remoteStore = FakeS3Server(bucket = syncConfig.bucket)
        for (i in 1..adoptCount) {
            val content = "# Adopted $i\n"
            val bytes = content.toByteArray(Charsets.UTF_8)
            writeVaultFile("adopt/note-$i.md", content)
            remoteStore.putObject("vault/adopt/note-$i.md", bytes, md5Hex(bytes))
        }
        val engine = SyncEngine(
            s3Client = remoteStore.toS3Client(),
            syncStateDao = dao,
            noteAccess = noteAccess,
            transferConcurrency = 1,
        )

        var checks = 0
        try {
            engine.sync(
                vault = vault,
                config = syncConfig,
                checkVaultStillActive = {
                    checks++
                    // 4 checks happen during preparePlan; cancel after 20 items execute in the loop
                    if (checks == 25) throw CancellationException("User cancelled sync")
                },
                onProgress = { _, _, _ -> },
            )
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
            // expected
        }

        val persistedAfterCancel = dao.entriesFor(vault.id.value, targetKey)
        assertEquals(20, persistedAfterCancel.size)
        assertEquals(0, dao.upsertEntryCalls)
        assertEquals(1, dao.applyBaselineDeltaCalls)
        assertNull(dao.getVaultState(vault.id.value, targetKey))

        // Verify NonCancellable flush for DeleteLocal baselines and deferred applyExternalChanges when aborted mid-run
        dao.resetMetrics()
        noteAccess.externalChangesCalls.clear()
        val deleteVaultRoot = tempFolder.newFolder("vault-cancel-delete")
        val deleteVault = Vault(id = VaultId("vault-cancel-delete"), rootPath = deleteVaultRoot.absolutePath)
        val deleteNoteAccess = FakeSyncNoteAccess(deleteVaultRoot)
        val deleteDao = FakeSyncStateDao()
        val oldMtime = 1_600_000_000_000L
        val deleteEntries = (1..15).map { i ->
            val rel = "del/note-${i.toString().padStart(2, '0')}.md"
            val content = "delete me $i"
            val file = File(deleteVaultRoot, rel).apply {
                parentFile?.mkdirs()
                writeText(content)
                setLastModified(oldMtime)
            }
            SyncEntryEntity(
                vaultId = deleteVault.id.value,
                targetKey = targetKey,
                path = rel,
                localSha256 = sha256Hex(content.toByteArray(Charsets.UTF_8)),
                localSizeBytes = file.length(),
                localModifiedAtMillis = file.lastModified(),
                remoteEtag = "etag-$i",
                remoteSizeBytes = file.length(),
                remoteModifiedAtMillis = file.lastModified(),
                syncedAtMillis = oldMtime + 10_000L,
            )
        }
        deleteDao.upsertVaultState(
            SyncVaultStateEntity(
                vaultId = deleteVault.id.value,
                targetKey = targetKey,
                hasCompletedInitialSync = true,
                lastSyncAtMillis = oldMtime + 10_000L,
                lastOutcome = SyncRunOutcome.SUCCEEDED.name,
                lastUploaded = 0,
                lastDownloaded = 0,
                lastDeletedLocal = 0,
                lastDeletedRemote = 0,
                lastConflicts = 0,
                lastFailed = 0,
                lastSkipped = 0,
                lastErrorMessage = null,
            ),
        )
        deleteDao.upsertEntries(deleteEntries)
        deleteDao.resetMetrics()

        val deleteEngine = SyncEngine(
            s3Client = FakeS3Server(bucket = syncConfig.bucket).toS3Client(),
            syncStateDao = deleteDao,
            noteAccess = deleteNoteAccess,
            transferConcurrency = 1,
        )
        var loopChecks = 0
        var abortedOnItem = false
        try {
            deleteEngine.sync(
                vault = deleteVault,
                config = syncConfig,
                checkVaultStillActive = {
                    loopChecks++
                    if (!abortedOnItem && loopChecks == 12) {
                        abortedOnItem = true
                        throw CancellationException("Cancelled after 7 deletions")
                    }
                },
                onProgress = { _, _, _ -> },
            )
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
            // expected
        }

        // 7 items completed before the 8th check threw
        assertEquals(8, deleteDao.entriesFor(deleteVault.id.value, targetKey).size)
        assertEquals(0, deleteDao.deleteEntryCalls)
        assertEquals(1, deleteDao.applyBaselineDeltaCalls)
        assertEquals(1, deleteDao.deleteEntriesCalls)
        val extCall = deleteNoteAccess.externalChangesCalls.single()
        assertEquals(7, extCall.removedNotes.size)
        assertTrue(extCall.changedNotes.isEmpty())
    }

    @Test
    fun `benchmark 500 AdoptMatched and 200 DeleteLocal markdown items confirms O(N over B) DAO commits and O(1) index writes`() = runTest {
        val adoptCount = 500
        val deleteCount = 200
        val oldMtime = 1_600_000_000_000L
        val remoteStore = FakeS3Server(bucket = syncConfig.bucket)

        for (i in 1..adoptCount) {
            val rel = "bench/note-${i.toString().padStart(3, '0')}.md"
            val content = "# Benchmark Note $i\nBody content $i\n"
            val bytes = content.toByteArray(Charsets.UTF_8)
            val file = writeVaultFile(rel, content)
            assertTrue(file.setLastModified(oldMtime))
            remoteStore.putObject("vault/$rel", bytes, md5Hex(bytes))
        }

        val engine = SyncEngine(remoteStore.toS3Client(), dao, noteAccess)
        dao.resetMetrics()
        noteAccess.externalChangesCalls.clear()

        val adoptStartNanos = System.nanoTime()
        val adoptSummary = engine.sync(
            vault = vault,
            config = syncConfig,
            checkVaultStillActive = {},
            onProgress = { _, _, _ -> },
        )
        val adoptElapsedMs = (System.nanoTime() - adoptStartNanos) / 1_000_000.0

        val expectedAdoptBatches = (adoptCount + SyncEngine.BASELINE_FLUSH_THRESHOLD - 1) / SyncEngine.BASELINE_FLUSH_THRESHOLD
        val adoptBatches = dao.applyBaselineDeltaCalls
        assertEquals(SyncRunOutcome.SUCCEEDED, adoptSummary.outcome)
        assertEquals(0, adoptSummary.failed)
        assertEquals(adoptCount, dao.entriesFor(vault.id.value, targetKey).size)
        assertEquals(adoptCount, dao.entriesCountAtVaultStateUpsert)
        assertEquals(0, dao.upsertEntryCalls)
        assertEquals(0, dao.deleteEntryCalls)
        assertEquals(expectedAdoptBatches, adoptBatches)
        assertEquals(expectedAdoptBatches, dao.upsertEntriesCalls)
        assertTrue(noteAccess.externalChangesCalls.isEmpty())

        // Remove 200 markdown objects from remote to trigger 200 DeleteLocal items
        val removedPaths = (1..deleteCount).map { i ->
            "bench/note-${i.toString().padStart(3, '0')}.md"
        }
        for (rel in removedPaths) {
            remoteStore.objects.remove("vault/$rel")
        }

        dao.resetMetrics()
        noteAccess.trashCalls.clear()
        noteAccess.externalChangesCalls.clear()

        val deleteStartNanos = System.nanoTime()
        val deleteSummary = engine.sync(
            vault = vault,
            config = syncConfig,
            checkVaultStillActive = {},
            onProgress = { _, _, _ -> },
        )
        val deleteElapsedMs = (System.nanoTime() - deleteStartNanos) / 1_000_000.0

        val expectedDeleteBatches = (deleteCount + SyncEngine.BASELINE_FLUSH_THRESHOLD - 1) / SyncEngine.BASELINE_FLUSH_THRESHOLD
        assertEquals(SyncRunOutcome.SUCCEEDED, deleteSummary.outcome)
        assertEquals(deleteCount, deleteSummary.deletedLocal)
        assertEquals(0, deleteSummary.failed)
        assertEquals(adoptCount - deleteCount, dao.entriesFor(vault.id.value, targetKey).size)
        assertEquals(adoptCount - deleteCount, dao.entriesCountAtVaultStateUpsert)
        assertEquals(0, dao.upsertEntryCalls)
        assertEquals(0, dao.deleteEntryCalls)
        assertEquals(expectedDeleteBatches, dao.applyBaselineDeltaCalls)
        assertEquals(expectedDeleteBatches, dao.deleteEntriesCalls)
        assertEquals(deleteCount, noteAccess.trashCalls.size)

        // O(1) NoteIndex apply pass via applyExternalChanges
        val extCall = noteAccess.externalChangesCalls.single()
        assertTrue(extCall.changedNotes.isEmpty())
        assertEquals(removedPaths.map(::NotePath).toSet(), extCall.removedNotes.toSet())
        assertFalse(extCall.attachmentsChanged)

        println(
            "SyncEngine benchmark: adopt($adoptCount) -> $adoptBatches batches (${String.format(Locale.US, "%.1f", adoptElapsedMs)} ms), " +
                "deleteLocal($deleteCount) -> ${dao.applyBaselineDeltaCalls} DAO batches, ${noteAccess.externalChangesCalls.size} index apply (${String.format(Locale.US, "%.1f", deleteElapsedMs)} ms)",
        )
    }

    @Test
    fun `benchmark 40 mixed uploads downloads and remote deletes achieves at least 3x speedup with bounded concurrency`() = runTest {
        val uploadCount = 16
        val downloadCount = 16
        val deleteRemoteCount = 8
        val delayMs = 100L
        val oldMtime = 1_600_000_000_000L

        suspend fun runScenario(label: String, concurrency: Int): Triple<Double, Int, SyncRunSummary> {
            val scenarioRoot = tempFolder.newFolder("bench-$label")
            val scenarioVault = Vault(id = VaultId("vault-bench-$label"), rootPath = scenarioRoot.absolutePath)
            val scenarioDao = FakeSyncStateDao()
            val scenarioNoteAccess = FakeSyncNoteAccess(scenarioRoot)
            val remoteStore = FakeS3Server(bucket = syncConfig.bucket, requestDelayMillis = delayMs)

            scenarioDao.upsertVaultState(
                SyncVaultStateEntity(
                    vaultId = scenarioVault.id.value,
                    targetKey = targetKey,
                    hasCompletedInitialSync = true,
                    lastSyncAtMillis = oldMtime + 10_000L,
                    lastOutcome = SyncRunOutcome.SUCCEEDED.name,
                    lastUploaded = 0,
                    lastDownloaded = 0,
                    lastDeletedLocal = 0,
                    lastDeletedRemote = 0,
                    lastConflicts = 0,
                    lastFailed = 0,
                    lastSkipped = 0,
                    lastErrorMessage = null,
                ),
            )

            for (i in 1..uploadCount) {
                val rel = "up/note-${i.toString().padStart(2, '0')}.md"
                File(scenarioRoot, rel).apply {
                    parentFile?.mkdirs()
                    writeText("# Upload $i\n")
                }
            }
            for (i in 1..downloadCount) {
                val rel = "down/note-${i.toString().padStart(2, '0')}.md"
                val bytes = "# Download $i\n".toByteArray(Charsets.UTF_8)
                remoteStore.putObject("vault/$rel", bytes, md5Hex(bytes))
            }
            val deleteBaselines = (1..deleteRemoteCount).map { i ->
                val rel = "del/note-${i.toString().padStart(2, '0')}.md"
                val bytes = "# Delete Remote $i\n".toByteArray(Charsets.UTF_8)
                val etag = md5Hex(bytes)
                remoteStore.putObject("vault/$rel", bytes, etag)
                SyncEntryEntity(
                    vaultId = scenarioVault.id.value,
                    targetKey = targetKey,
                    path = rel,
                    localSha256 = sha256Hex(bytes),
                    localSizeBytes = bytes.size.toLong(),
                    localModifiedAtMillis = oldMtime,
                    remoteEtag = etag,
                    remoteSizeBytes = bytes.size.toLong(),
                    remoteModifiedAtMillis = oldMtime,
                    syncedAtMillis = oldMtime + 10_000L,
                )
            }
            scenarioDao.upsertEntries(deleteBaselines)

            val engine = SyncEngine(
                s3Client = remoteStore.toS3Client(),
                syncStateDao = scenarioDao,
                noteAccess = scenarioNoteAccess,
                transferConcurrency = concurrency,
            )
            val startNanos = System.nanoTime()
            val summary = engine.sync(
                vault = scenarioVault,
                config = syncConfig,
                checkVaultStillActive = {},
                onProgress = { _, _, _ -> },
            )
            val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000.0

            assertEquals(SyncRunOutcome.SUCCEEDED, summary.outcome)
            assertEquals(uploadCount, summary.uploaded)
            assertEquals(downloadCount, summary.downloaded)
            assertEquals(deleteRemoteCount, summary.deletedRemote)
            assertEquals(0, summary.failed)
            assertEquals(uploadCount + downloadCount, scenarioDao.entriesFor(scenarioVault.id.value, targetKey).size)
            for (i in 1..downloadCount) {
                val rel = "down/note-${i.toString().padStart(2, '0')}.md"
                assertEquals("# Download $i\n", File(scenarioRoot, rel).readText())
            }
            for (i in 1..deleteRemoteCount) {
                val rel = "del/note-${i.toString().padStart(2, '0')}.md"
                assertFalse("vault/$rel" in remoteStore.objects)
            }

            return Triple(elapsedMs, remoteStore.maxInFlight.get(), summary)
        }

        val (serialMs, serialMaxInFlight, _) = runScenario("serial", 1)
        val (parallelMs, parallelMaxInFlight, _) = runScenario("parallel", SyncEngine.DEFAULT_TRANSFER_CONCURRENCY)
        val speedup = serialMs / parallelMs

        println(
            "SyncEngine transfer pool benchmark (40 mixed items, ${delayMs}ms/req): " +
                "serial=${String.format(Locale.US, "%.1f", serialMs)}ms (maxInFlight=$serialMaxInFlight), " +
                "parallel=${String.format(Locale.US, "%.1f", parallelMs)}ms (maxInFlight=$parallelMaxInFlight), " +
                "speedup=${String.format(Locale.US, "%.2f", speedup)}x",
        )

        assertEquals(1, serialMaxInFlight)
        assertTrue("Expected parallel peak concurrency > 1, got $parallelMaxInFlight", parallelMaxInFlight > 1)
        assertTrue(
            "Expected parallel peak concurrency <= ${SyncEngine.DEFAULT_TRANSFER_CONCURRENCY}, got $parallelMaxInFlight",
            parallelMaxInFlight <= SyncEngine.DEFAULT_TRANSFER_CONCURRENCY,
        )
        assertTrue(
            "Expected >= 3.0x speedup, got ${String.format(Locale.US, "%.2f", speedup)}x (serial=${serialMs}ms, parallel=${parallelMs}ms)",
            speedup >= 3.0,
        )
    }

    @Test
    fun `regression test asserts peak in-flight concurrency is at least 2 and bounded by configured limit`() = runTest {
        val remoteStore = FakeS3Server(bucket = syncConfig.bucket, requestDelayMillis = 40L)
        for (i in 1..12) {
            writeVaultFile("par/note-${i.toString().padStart(2, '0')}.md", "# Parallel $i\n")
        }
        val engine = SyncEngine(remoteStore.toS3Client(), dao, noteAccess)

        val summary = engine.sync(
            vault = vault,
            config = syncConfig,
            checkVaultStillActive = {},
            onProgress = { _, _, _ -> },
        )

        assertEquals(SyncRunOutcome.SUCCEEDED, summary.outcome)
        assertEquals(12, summary.uploaded)
        val peak = remoteStore.maxInFlight.get()
        assertTrue("Expected peak in-flight concurrency >= 2, got $peak", peak >= 2)
        assertTrue(
            "Expected peak in-flight concurrency <= ${SyncEngine.DEFAULT_TRANSFER_CONCURRENCY}, got $peak",
            peak <= SyncEngine.DEFAULT_TRANSFER_CONCURRENCY,
        )
    }

    @Test
    fun `concurrent downloads commit unique staging files cleanly and pass sorted changedNotes and removedNotes to applyExternalChanges`() = runTest {
        val downloadPaths = listOf("a.md", "b.md", "c.md", "d.md", "e.md", "f.md", "g.md", "h.md")
        val remoteStore = FakeS3Server(
            bucket = syncConfig.bucket,
            onBeforeNonListRequest = { _, key ->
                val idx = downloadPaths.indexOfFirst { "vault/$it" == key }
                if (idx >= 0) {
                    delay((downloadPaths.size - idx) * 20L)
                }
                null
            },
        )
        for (path in downloadPaths) {
            val bytes = "# Content for $path\n".toByteArray(Charsets.UTF_8)
            remoteStore.putObject("vault/$path", bytes, md5Hex(bytes))
        }

        val engine = SyncEngine(remoteStore.toS3Client(), dao, noteAccess)
        val summary = engine.sync(
            vault = vault,
            config = syncConfig,
            checkVaultStillActive = {},
            onProgress = { _, _, _ -> },
        )

        assertEquals(SyncRunOutcome.SUCCEEDED, summary.outcome)
        assertEquals(downloadPaths.size, summary.downloaded)
        assertTrue(remoteStore.maxInFlight.get() >= 2)
        for (path in downloadPaths) {
            assertEquals("# Content for $path\n", File(vaultRoot, path).readText())
        }
        val stagingDir = File(vaultRoot, ".looma/sync-tmp")
        assertTrue(stagingDir.listFiles().orEmpty().isEmpty())

        val extCall = noteAccess.externalChangesCalls.single()
        assertEquals(downloadPaths.map(::NotePath), extCall.changedNotes)
        assertTrue(extCall.removedNotes.isEmpty())

        noteAccess.externalChangesCalls.clear()
        val removedOrder = listOf("a.md", "c.md", "e.md", "g.md")
        for (path in removedOrder) {
            remoteStore.objects.remove("vault/$path")
        }
        val deleteSummary = engine.sync(
            vault = vault,
            config = syncConfig,
            checkVaultStillActive = {},
            onProgress = { _, _, _ -> },
        )

        assertEquals(SyncRunOutcome.SUCCEEDED, deleteSummary.outcome)
        assertEquals(removedOrder.size, deleteSummary.deletedLocal)
        val deleteExtCall = noteAccess.externalChangesCalls.single()
        assertTrue(deleteExtCall.changedNotes.isEmpty())
        assertEquals(removedOrder.map(::NotePath), deleteExtCall.removedNotes)
    }

    @Test
    fun `concurrent sync reports monotonically increasing progress without overlapping onProgress calls`() = runTest {
        val total = 16
        val remoteStore = FakeS3Server(bucket = syncConfig.bucket, requestDelayMillis = 20L)
        for (i in 1..total) {
            val rel = "prog/note-${i.toString().padStart(2, '0')}.md"
            val bytes = "# Progress $i\n".toByteArray(Charsets.UTF_8)
            remoteStore.putObject("vault/$rel", bytes, md5Hex(bytes))
        }
        val engine = SyncEngine(remoteStore.toS3Client(), dao, noteAccess)

        val syncingProgress = mutableListOf<Pair<Int, Int>>()
        val inProgressCallback = AtomicBoolean(false)
        var overlapDetected = false

        val summary = engine.sync(
            vault = vault,
            config = syncConfig,
            checkVaultStillActive = {},
            onProgress = { phase, completed, totalItems ->
                if (!inProgressCallback.compareAndSet(false, true)) {
                    overlapDetected = true
                }
                try {
                    if (phase == SyncPhase.SYNCING) {
                        delay(5L)
                        syncingProgress += completed to totalItems
                    }
                } finally {
                    inProgressCallback.set(false)
                }
            },
        )

        assertEquals(SyncRunOutcome.SUCCEEDED, summary.outcome)
        assertFalse("onProgress must be serialized without concurrent overlap", overlapDetected)
        assertEquals((0..total).map { it to total }, syncingProgress)
    }

    @Test
    fun `fatal error cancels remaining queued work and flushes already committed baselines and local changes`() = runTest {
        val total = 20
        val remoteStore = FakeS3Server(
            bucket = syncConfig.bucket,
            onBeforeNonListRequest = { _, key ->
                if (key == "vault/fatal/note-01.md" || key == "vault/fatal/note-02.md") {
                    delay(10L)
                    null
                } else if (key == "vault/fatal/note-03.md") {
                    delay(80L)
                    respond(
                        content = "<Error><Code>AccessDenied</Code><Message>Access Denied</Message></Error>",
                        status = HttpStatusCode.Forbidden,
                    )
                } else {
                    delay(200L)
                    null
                }
            },
        )
        for (i in 1..total) {
            val rel = "fatal/note-${i.toString().padStart(2, '0')}.md"
            val bytes = "# Fatal test $i\n".toByteArray(Charsets.UTF_8)
            remoteStore.putObject("vault/$rel", bytes, md5Hex(bytes))
        }

        val engine = SyncEngine(remoteStore.toS3Client(), dao, noteAccess)
        try {
            engine.sync(
                vault = vault,
                config = syncConfig,
                checkVaultStillActive = {},
                onProgress = { _, _, _ -> },
            )
            fail("Expected S3Exception(AuthFailed)")
        } catch (e: S3Exception) {
            assertEquals(S3ErrorKind.AuthFailed, e.kind)
        }

        val nonListRequests = remoteStore.requests.count { !it.isList }
        assertTrue("Expected queued work to be cancelled early, saw $nonListRequests/$total requests", nonListRequests < total)
        val persisted = dao.entriesFor(vault.id.value, targetKey)
        assertTrue("Expected already-committed baselines to flush under NonCancellable", persisted.size >= 2)
        val extCall = noteAccess.externalChangesCalls.single()
        assertTrue("Expected already-committed local files to flush to applyExternalChanges", extCall.changedNotes.size >= 2)
        assertEquals(extCall.changedNotes.sortedBy { it.relativePath }, extCall.changedNotes)
    }

    @Test
    fun `three consecutive transient errors cancel remaining queued work and flush already committed baselines and local changes`() = runTest {
        val total = 20
        val remoteStore = FakeS3Server(
            bucket = syncConfig.bucket,
            onBeforeNonListRequest = { _, key ->
                if (key == "vault/trans/note-01.md" || key == "vault/trans/note-02.md") {
                    delay(10L)
                    null
                } else {
                    delay(60L)
                    respond(
                        content = "<Error><Code>InternalError</Code><Message>Temporary server failure</Message></Error>",
                        status = HttpStatusCode.InternalServerError,
                    )
                }
            },
        )
        for (i in 1..total) {
            val rel = "trans/note-${i.toString().padStart(2, '0')}.md"
            val bytes = "# Transient test $i\n".toByteArray(Charsets.UTF_8)
            remoteStore.putObject("vault/$rel", bytes, md5Hex(bytes))
        }

        val engine = SyncEngine(remoteStore.toS3Client(), dao, noteAccess)
        try {
            engine.sync(
                vault = vault,
                config = syncConfig,
                checkVaultStillActive = {},
                onProgress = { _, _, _ -> },
            )
            fail("Expected S3Exception(ServerError) after 3 consecutive transient errors")
        } catch (e: S3Exception) {
            assertEquals(S3ErrorKind.ServerError, e.kind)
        }

        val nonListRequests = remoteStore.requests.count { !it.isList }
        assertTrue("Expected queued work to be cancelled early, saw $nonListRequests/$total requests", nonListRequests < total)
        val persisted = dao.entriesFor(vault.id.value, targetKey)
        assertTrue("Expected already-committed baselines to flush under NonCancellable", persisted.size >= 2)
        val extCall = noteAccess.externalChangesCalls.single()
        assertTrue("Expected already-committed local files to flush to applyExternalChanges", extCall.changedNotes.size >= 2)
        assertEquals(extCall.changedNotes.sortedBy { it.relativePath }, extCall.changedNotes)
    }

    private suspend fun seedCompletedInitialSync() {
        dao.upsertVaultState(
            SyncVaultStateEntity(
                vaultId = vault.id.value,
                targetKey = targetKey,
                hasCompletedInitialSync = true,
                lastSyncAtMillis = 1_700_000_000_000L,
                lastOutcome = SyncRunOutcome.SUCCEEDED.name,
                lastUploaded = 0,
                lastDownloaded = 0,
                lastDeletedLocal = 0,
                lastDeletedRemote = 0,
                lastConflicts = 0,
                lastFailed = 0,
                lastSkipped = 0,
                lastErrorMessage = null,
            ),
        )
    }

    private fun entry(
        path: String,
        localSha256: String,
        localSize: Long,
        localModified: Long,
        remoteEtag: String,
        remoteSize: Long = localSize,
        syncedAtMillis: Long = localModified + 10_000L,
    ) = SyncEntryEntity(
        vaultId = vault.id.value,
        targetKey = targetKey,
        path = path,
        localSha256 = localSha256,
        localSizeBytes = localSize,
        localModifiedAtMillis = localModified,
        remoteEtag = remoteEtag,
        remoteSizeBytes = remoteSize,
        remoteModifiedAtMillis = localModified,
        syncedAtMillis = syncedAtMillis,
    )

    private fun writeVaultFile(relativePath: String, content: String): File {
        val file = File(vaultRoot, relativePath)
        file.parentFile?.mkdirs()
        file.writeText(content)
        return file
    }

    private fun sha256Hex(bytes: ByteArray): String = S3RequestSigner.sha256Hex(bytes)

    private fun md5Hex(bytes: ByteArray): String =
        S3RequestSigner.hex(MessageDigest.getInstance("MD5").digest(bytes))

    private fun mockS3Client(
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): S3Client {
        val http = HttpClient(MockEngine { request -> handler(request) }) {
            expectSuccess = false
            followRedirects = false
        }
        return S3Client(http)
    }

    private data class ExternalChangesCall(
        val vault: Vault,
        val changedNotes: List<NotePath>,
        val removedNotes: List<NotePath>,
        val attachmentsChanged: Boolean,
    )

    private class FakeSyncNoteAccess(
        private val root: File,
    ) : SyncNoteAccess {
        var stalledRelocation: StalledRelocation? = null
        val trashCalls = Collections.synchronizedList(mutableListOf<Pair<NotePath, String>>())
        val externalChangesCalls = Collections.synchronizedList(mutableListOf<ExternalChangesCall>())

        override suspend fun prepareForSync(vault: Vault): StalledRelocation? = stalledRelocation

        override suspend fun trashNoteIfUnchanged(
            vault: Vault,
            path: NotePath,
            expectedLocalSha256: String,
        ): LocalDeleteResult {
            trashCalls += path to expectedLocalSha256
            val file = File(root, path.relativePath)
            if (!file.exists()) return LocalDeleteResult.AlreadyDeleted
            val digests = SyncLocalStore.computeFileDigests(file) {}
            if (!digests.sha256.equals(expectedLocalSha256, ignoreCase = true)) {
                return LocalDeleteResult.LocalModifiedAbort
            }
            assertTrue(file.delete())
            return LocalDeleteResult.Deleted
        }

        override suspend fun applyExternalChanges(
            vault: Vault,
            changedNotes: List<NotePath>,
            removedNotes: List<NotePath>,
            attachmentsChanged: Boolean,
        ) {
            externalChangesCalls += ExternalChangesCall(
                vault = vault,
                changedNotes = changedNotes,
                removedNotes = removedNotes,
                attachmentsChanged = attachmentsChanged,
            )
        }
    }

    private class FakeSyncStateDao : SyncStateDao {
        private val entries = LinkedHashMap<Triple<String, String, String>, SyncEntryEntity>()
        private val vaultStates = MutableStateFlow<Map<Pair<String, String>, SyncVaultStateEntity>>(emptyMap())

        var upsertEntryCalls = 0
        var upsertEntriesCalls = 0
        var deleteEntryCalls = 0
        var deleteEntriesCalls = 0
        var applyBaselineDeltaCalls = 0
        val deleteChunkSizes = mutableListOf<Int>()
        var entriesCountAtVaultStateUpsert: Int? = null

        fun resetMetrics() {
            upsertEntryCalls = 0
            upsertEntriesCalls = 0
            deleteEntryCalls = 0
            deleteEntriesCalls = 0
            applyBaselineDeltaCalls = 0
            deleteChunkSizes.clear()
            entriesCountAtVaultStateUpsert = null
        }

        override suspend fun entriesFor(vaultId: String, targetKey: String): List<SyncEntryEntity> =
            entries.values.filter { it.vaultId == vaultId && it.targetKey == targetKey }

        override suspend fun upsertEntry(entry: SyncEntryEntity) {
            upsertEntryCalls++
            entries[Triple(entry.vaultId, entry.targetKey, entry.path)] = entry
        }

        override suspend fun upsertEntries(entries: List<SyncEntryEntity>) {
            upsertEntriesCalls++
            for (entry in entries) {
                this.entries[Triple(entry.vaultId, entry.targetKey, entry.path)] = entry
            }
        }

        override suspend fun deleteEntry(vaultId: String, targetKey: String, path: String) {
            deleteEntryCalls++
            entries.remove(Triple(vaultId, targetKey, path))
        }

        override suspend fun deleteEntries(vaultId: String, targetKey: String, paths: List<String>) {
            deleteEntriesCalls++
            deleteChunkSizes += paths.size
            for (path in paths) {
                entries.remove(Triple(vaultId, targetKey, path))
            }
        }

        override suspend fun applyBaselineDelta(
            vaultId: String,
            targetKey: String,
            upserts: List<SyncEntryEntity>,
            deletes: List<String>,
        ) {
            applyBaselineDeltaCalls++
            super.applyBaselineDelta(vaultId, targetKey, upserts, deletes)
        }

        override fun observeVaultState(vaultId: String, targetKey: String): Flow<SyncVaultStateEntity?> =
            vaultStates.map { it[vaultId to targetKey] }

        override suspend fun getVaultState(vaultId: String, targetKey: String): SyncVaultStateEntity? =
            vaultStates.value[vaultId to targetKey]

        override suspend fun upsertVaultState(state: SyncVaultStateEntity) {
            entriesCountAtVaultStateUpsert = entries.values.count {
                it.vaultId == state.vaultId && it.targetKey == state.targetKey
            }
            vaultStates.value = vaultStates.value + ((state.vaultId to state.targetKey) to state)
        }
    }

    private data class RecordedRequest(
        val method: HttpMethod,
        val encodedPath: String,
        val isList: Boolean,
        val headers: Map<String, String>,
    )

    private data class StoredObject(
        val bytes: ByteArray,
        val etag: String,
        val lastModifiedIso: String = "2026-05-10T08:00:00Z",
    )

    private class FakeS3Server(
        private val bucket: String,
        private val requestDelayMillis: Long = 0L,
        private val onBeforeNonListRequest: (suspend MockRequestHandleScope.(HttpRequestData, String) -> HttpResponseData?)? = null,
    ) {
        val objects: MutableMap<String, StoredObject> = ConcurrentHashMap()
        val requests: MutableList<RecordedRequest> = Collections.synchronizedList(mutableListOf())
        val headEtagOverride: MutableMap<String, String> = ConcurrentHashMap()
        val inFlight = AtomicInteger(0)
        val maxInFlight = AtomicInteger(0)

        fun putObject(key: String, bytes: ByteArray, etag: String) {
            objects[key] = StoredObject(bytes = bytes, etag = etag)
        }

        fun toS3Client(): S3Client {
            val engine = MockEngine { request -> handle(request) }
            val http = HttpClient(engine) {
                expectSuccess = false
                followRedirects = false
            }
            return S3Client(http)
        }

        private suspend fun MockRequestHandleScope.handle(request: HttpRequestData): HttpResponseData {
            val isList = request.method == HttpMethod.Get && request.url.parameters["list-type"] == "2"
            val headerMap = LinkedHashMap<String, String>()
            request.headers.forEach { name, values ->
                headerMap[name] = values.joinToString(",")
            }
            request.body.contentType?.let { ct ->
                headerMap.putIfAbsent(HttpHeaders.ContentType, ct.toString())
            }
            requests += RecordedRequest(
                method = request.method,
                encodedPath = request.url.encodedPath,
                isList = isList,
                headers = headerMap,
            )

            if (isList) {
                val prefix = request.url.parameters["prefix"].orEmpty()
                val matching = objects.entries
                    .filter { it.key.startsWith(prefix) }
                    .sortedBy { it.key }
                val xml = buildString {
                    append("<ListBucketResult><IsTruncated>false</IsTruncated>")
                    for ((key, obj) in matching) {
                        append("<Contents>")
                        append("<Key>").append(escapeXml(key)).append("</Key>")
                        append("<ETag>\"").append(escapeXml(obj.etag)).append("\"</ETag>")
                        append("<Size>").append(obj.bytes.size).append("</Size>")
                        append("<LastModified>").append(obj.lastModifiedIso).append("</LastModified>")
                        append("</Contents>")
                    }
                    append("</ListBucketResult>")
                }
                return respond(content = xml, status = HttpStatusCode.OK)
            }

            val key = extractObjectKey(request.url.encodedPath)
            val current = inFlight.incrementAndGet()
            maxInFlight.accumulateAndGet(current, Math::max)
            try {
                if (requestDelayMillis > 0L) {
                    delay(requestDelayMillis)
                }
                onBeforeNonListRequest?.invoke(this, request, key)?.let { return it }
                return when (request.method) {
                    HttpMethod.Put -> {
                        val ifNoneMatch = request.headers[HttpHeaders.IfNoneMatch]
                        val ifMatch = request.headers[HttpHeaders.IfMatch]?.trim()?.trim('"')
                        val existing = objects[key]
                        if (ifNoneMatch == "*" && existing != null) {
                            return respond(
                                content = "<Error><Code>PreconditionFailed</Code></Error>",
                                status = HttpStatusCode.PreconditionFailed,
                            )
                        }
                        if (ifMatch != null && (existing == null || !existing.etag.equals(ifMatch, ignoreCase = true))) {
                            return respond(
                                content = "<Error><Code>PreconditionFailed</Code></Error>",
                                status = HttpStatusCode.PreconditionFailed,
                            )
                        }
                        val bytes = request.body.toByteArray()
                        val etag = S3RequestSigner.hex(MessageDigest.getInstance("MD5").digest(bytes))
                        objects[key] = StoredObject(bytes = bytes, etag = etag)
                        respond(
                            content = "",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ETag to listOf("\"$etag\"")),
                        )
                    }
                    HttpMethod.Get -> {
                        val obj = objects[key] ?: return respond(
                            content = "<Error><Code>NoSuchKey</Code></Error>",
                            status = HttpStatusCode.NotFound,
                        )
                        val ifMatch = request.headers[HttpHeaders.IfMatch]?.trim()?.trim('"')
                        if (ifMatch != null && !obj.etag.equals(ifMatch, ignoreCase = true)) {
                            return respond(
                                content = "<Error><Code>PreconditionFailed</Code></Error>",
                                status = HttpStatusCode.PreconditionFailed,
                            )
                        }
                        respond(
                            content = obj.bytes,
                            status = HttpStatusCode.OK,
                            headers = headersOf(
                                HttpHeaders.ETag to listOf("\"${obj.etag}\""),
                                HttpHeaders.ContentLength to listOf(obj.bytes.size.toString()),
                                HttpHeaders.LastModified to listOf("Sun, 10 May 2026 08:00:00 GMT"),
                            ),
                        )
                    }
                    HttpMethod.Head -> {
                        val obj = objects[key] ?: return respond(content = "", status = HttpStatusCode.NotFound)
                        val etag = headEtagOverride[key] ?: obj.etag
                        respond(
                            content = "",
                            status = HttpStatusCode.OK,
                            headers = headersOf(
                                HttpHeaders.ETag to listOf("\"$etag\""),
                                HttpHeaders.ContentLength to listOf(obj.bytes.size.toString()),
                                HttpHeaders.LastModified to listOf("Sun, 10 May 2026 08:00:00 GMT"),
                            ),
                        )
                    }
                    HttpMethod.Delete -> {
                        objects.remove(key)
                        respond(content = "", status = HttpStatusCode.NoContent)
                    }
                    else -> respond(content = "", status = HttpStatusCode.MethodNotAllowed)
                }
            } finally {
                inFlight.decrementAndGet()
            }
        }

        private fun extractObjectKey(encodedPath: String): String {
            val bucketPrefix = "/$bucket/"
            require(encodedPath.startsWith(bucketPrefix)) { "Unexpected path: $encodedPath" }
            val encodedKey = encodedPath.removePrefix(bucketPrefix)
            return encodedKey.split('/').joinToString("/") { segment ->
                URLDecoder.decode(segment, "UTF-8")
            }
        }

        private fun escapeXml(raw: String): String = raw
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
    }
}
