package com.example.looma.feature.sync.data

import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.StalledRelocation
import com.example.looma.core.s3.S3Client
import com.example.looma.core.s3.S3RequestSigner
import com.example.looma.feature.sync.domain.LocalFileSnapshot
import com.example.looma.feature.sync.domain.RemoteObjectSnapshot
import com.example.looma.feature.sync.domain.RemotePrefix
import com.example.looma.feature.sync.domain.S3SyncConfig
import com.example.looma.feature.sync.domain.SyncBaseline
import com.example.looma.feature.sync.domain.SyncPlanItem
import com.example.looma.feature.sync.domain.SyncPlanner
import com.example.looma.feature.sync.domain.SyncRelativePath
import com.example.looma.feature.sync.domain.SyncRunOutcome
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.URLDecoder
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SyncUploadDigestReuseTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var vaultRoot: File
    private lateinit var vault: Vault
    private lateinit var dao: InMemorySyncStateDao
    private lateinit var noteAccess: NoOpSyncNoteAccess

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
        vault = Vault(id = VaultId("vault-digest"), rootPath = vaultRoot.absolutePath)
        dao = InMemorySyncStateDao()
        noteAccess = NoOpSyncNoteAccess()
    }

    @After
    fun tearDown() {
        SyncLocalStore.hashFileObserver = null
    }

    @Test
    fun syncPlannerRetainsSha256AndModifiedAtMillisOnUploadNewAndUploadUpdate() {
        val newPath = SyncRelativePath("notes/new.md")
        val updatedPath = SyncRelativePath("notes/updated.md")
        val remoteDeletedLocalModifiedPath = SyncRelativePath("notes/recreate.md")

        val newLocal = LocalFileSnapshot(
            path = newPath,
            sizeBytes = 120L,
            modifiedAtMillis = 10_000L,
            sha256 = "sha-new",
            md5 = null,
        )
        val updatedLocal = LocalFileSnapshot(
            path = updatedPath,
            sizeBytes = 240L,
            modifiedAtMillis = 20_000L,
            sha256 = "sha-updated",
            md5 = null,
        )
        val recreateLocal = LocalFileSnapshot(
            path = remoteDeletedLocalModifiedPath,
            sizeBytes = 360L,
            modifiedAtMillis = 30_000L,
            sha256 = "sha-recreate",
            md5 = null,
        )
        val remoteUpdated = RemoteObjectSnapshot(
            path = updatedPath,
            objectKey = "vault/notes/updated.md",
            etag = "etag-v1",
            sizeBytes = 100L,
            lastModifiedMillis = 5_000L,
        )
        val updatedBaseline = SyncBaseline(
            path = updatedPath,
            localSha256 = "sha-v1",
            localSizeBytes = 100L,
            localModifiedAtMillis = 5_000L,
            remoteEtag = "etag-v1",
            remoteSizeBytes = 100L,
            remoteModifiedAtMillis = 5_000L,
            syncedAtMillis = 8_000L,
        )
        val recreateBaseline = SyncBaseline(
            path = remoteDeletedLocalModifiedPath,
            localSha256 = "sha-old",
            localSizeBytes = 100L,
            localModifiedAtMillis = 5_000L,
            remoteEtag = "etag-old",
            remoteSizeBytes = 100L,
            remoteModifiedAtMillis = 5_000L,
            syncedAtMillis = 8_000L,
        )

        val plan = SyncPlanner.plan(
            isInitialSync = false,
            localFiles = mapOf(
                newPath to newLocal,
                updatedPath to updatedLocal,
                remoteDeletedLocalModifiedPath to recreateLocal,
            ),
            remoteObjects = mapOf(updatedPath to remoteUpdated),
            baselines = mapOf(
                updatedPath to updatedBaseline,
                remoteDeletedLocalModifiedPath to recreateBaseline,
            ),
        )

        val newItem = plan.items.single { it.path == newPath } as SyncPlanItem.UploadNew
        assertEquals(120L, newItem.sizeBytes)
        assertEquals(10_000L, newItem.modifiedAtMillis)
        assertEquals("sha-new", newItem.sha256)

        val recreateItem = plan.items.single { it.path == remoteDeletedLocalModifiedPath } as SyncPlanItem.UploadNew
        assertEquals(360L, recreateItem.sizeBytes)
        assertEquals(30_000L, recreateItem.modifiedAtMillis)
        assertEquals("sha-recreate", recreateItem.sha256)

        val updateItem = plan.items.single { it.path == updatedPath } as SyncPlanItem.UploadUpdate
        assertEquals(240L, updateItem.sizeBytes)
        assertEquals("etag-v1", updateItem.expectedRemoteEtag)
        assertEquals(20_000L, updateItem.modifiedAtMillis)
        assertEquals("sha-updated", updateItem.sha256)
    }

    @Test
    fun computeFileSha256MatchesComputeFileDigestsWithoutMd5AndRejectsSymlink() {
        val payload = "hello-sha256-only".toByteArray(Charsets.UTF_8)
        val file = writeVaultFile("doc.md", payload)
        val events = mutableListOf<Pair<File, Boolean>>()
        SyncLocalStore.hashFileObserver = { f, includeMd5 -> events += f to includeMd5 }

        val shaOnly = SyncLocalStore.computeFileSha256(file) {}
        val full = SyncLocalStore.computeFileDigests(file) {}

        assertEquals(S3RequestSigner.sha256Hex(payload), shaOnly.sha256)
        assertEquals(full.sha256, shaOnly.sha256)
        assertEquals(full.sizeBytes, shaOnly.sizeBytes)
        assertEquals(full.modifiedAtMillis, shaOnly.modifiedAtMillis)
        assertEquals(listOf(file to false, file to true), events)

        val link = File(vaultRoot, "link.md").toPath()
        val createdLink = runCatching { Files.createSymbolicLink(link, file.toPath()) }.isSuccess
        if (createdLink) {
            try {
                SyncLocalStore.computeFileSha256(link.toFile()) {}
                fail("Expected IOException for symlink")
            } catch (_: IOException) {
            }
        }
    }

    @Test
    fun uploadUpdateReusesPlannedSha256WithZeroExecutionHashingAndSkipsUnusedMd5() = runTest {
        val oldSmall = "v1-small".toByteArray(Charsets.UTF_8)
        val newSmall = "v2-small-modified-content".toByteArray(Charsets.UTF_8)
        val oldLarge = ByteArray(300 * 1024) { 1 }
        val newLarge = ByteArray(350 * 1024) { (it % 239).toByte() }

        val smallFile = writeVaultFile("notes/small.md", newSmall)
        val largeFile = writeVaultFile("assets/large.bin", newLarge)
        val oldMtime = 1_600_000_000_000L
        val newMtime = 1_700_000_000_000L
        assertTrue(smallFile.setLastModified(newMtime))
        assertTrue(largeFile.setLastModified(newMtime))

        val remoteStore = FakeS3Store(syncConfig.bucket).apply {
            putObject("vault/notes/small.md", oldSmall, md5Hex(oldSmall))
            putObject("vault/assets/large.bin", oldLarge, "${md5Hex(oldLarge)}-2")
        }
        seedCompletedInitialSync()
        dao.upsertEntries(
            listOf(
                SyncEntryEntity(
                    vaultId = vault.id.value,
                    targetKey = targetKey,
                    path = "notes/small.md",
                    localSha256 = sha256Hex(oldSmall),
                    localSizeBytes = oldSmall.size.toLong(),
                    localModifiedAtMillis = oldMtime,
                    remoteEtag = md5Hex(oldSmall),
                    remoteSizeBytes = oldSmall.size.toLong(),
                    remoteModifiedAtMillis = oldMtime,
                    syncedAtMillis = oldMtime + 5_000L,
                ),
                SyncEntryEntity(
                    vaultId = vault.id.value,
                    targetKey = targetKey,
                    path = "assets/large.bin",
                    localSha256 = sha256Hex(oldLarge),
                    localSizeBytes = oldLarge.size.toLong(),
                    localModifiedAtMillis = oldMtime,
                    remoteEtag = "${md5Hex(oldLarge)}-2",
                    remoteSizeBytes = oldLarge.size.toLong(),
                    remoteModifiedAtMillis = oldMtime,
                    syncedAtMillis = oldMtime + 5_000L,
                ),
            ),
        )

        val hashCalls = Collections.synchronizedList(mutableListOf<Pair<String, Boolean>>())
        SyncLocalStore.hashFileObserver = { f, includeMd5 -> hashCalls += f.name to includeMd5 }
        val s3OpenCounts = ConcurrentHashMap<String, AtomicInteger>()
        val s3Client = remoteStore.toS3Client().apply {
            fileInputOpener = { f ->
                s3OpenCounts.computeIfAbsent(f.name) { AtomicInteger(0) }.incrementAndGet()
                FileInputStream(f)
            }
        }
        val engine = SyncEngine(s3Client, dao, noteAccess, transferConcurrency = 1)

        val summary = engine.sync(
            vault = vault,
            config = syncConfig,
            checkVaultStillActive = {},
            onProgress = { _, _, _ -> },
        )

        assertEquals(SyncRunOutcome.SUCCEEDED, summary.outcome)
        assertEquals(2, summary.uploaded)
        assertEquals(0, summary.failed)

        assertEquals(1, hashCalls.count { it.first == "small.md" })
        assertEquals(1, hashCalls.count { it.first == "large.bin" })
        assertTrue(hashCalls.none { it.second })

        assertEquals(1, s3OpenCounts.getValue("small.md").get())
        assertEquals(1, s3OpenCounts.getValue("large.bin").get())

        val smallPut = remoteStore.puts.single { it.key == "vault/notes/small.md" }
        assertEquals(sha256Hex(newSmall), smallPut.contentSha256)
        assertEquals("\"${md5Hex(oldSmall)}\"", smallPut.ifMatch)
        assertTrue(newSmall.contentEquals(smallPut.bytes))

        val largePut = remoteStore.puts.single { it.key == "vault/assets/large.bin" }
        assertEquals(sha256Hex(newLarge), largePut.contentSha256)
        assertEquals("\"${md5Hex(oldLarge)}-2\"", largePut.ifMatch)
        assertTrue(newLarge.contentEquals(largePut.bytes))
    }

    @Test
    fun uploadNewHashesOnceSha256OnlyAndPassesPrecomputedSha256() = runTest {
        val largeNewBytes = ByteArray(320 * 1024) { (it % 173).toByte() }
        writeVaultFile("assets/new-large.bin", largeNewBytes)

        val remoteStore = FakeS3Store(syncConfig.bucket)
        val hashCalls = Collections.synchronizedList(mutableListOf<Pair<String, Boolean>>())
        SyncLocalStore.hashFileObserver = { f, includeMd5 -> hashCalls += f.name to includeMd5 }
        val s3OpenCount = AtomicInteger(0)
        val s3Client = remoteStore.toS3Client().apply {
            fileInputOpener = { f ->
                s3OpenCount.incrementAndGet()
                FileInputStream(f)
            }
        }
        val engine = SyncEngine(s3Client, dao, noteAccess, transferConcurrency = 1)

        val summary = engine.sync(
            vault = vault,
            config = syncConfig,
            checkVaultStillActive = {},
            onProgress = { _, _, _ -> },
        )

        assertEquals(SyncRunOutcome.SUCCEEDED, summary.outcome)
        assertEquals(1, summary.uploaded)
        assertEquals(listOf("new-large.bin" to false), hashCalls)
        assertEquals(1, s3OpenCount.get())

        val put = remoteStore.puts.single()
        assertEquals("*", put.ifNoneMatch)
        assertEquals(sha256Hex(largeNewBytes), put.contentSha256)
        assertTrue(largeNewBytes.contentEquals(put.bytes))
    }

    @Test
    fun executePlanItemFallsBackToFreshSha256WhenFileStatsChangeAfterPlanning() = runTest {
        val oldBytes = "v1".toByteArray(Charsets.UTF_8)
        val plannedBytes = "v2-at-plan-time".toByteArray(Charsets.UTF_8)
        val mutatedBytes = "v3-mutated-before-upload-execution".toByteArray(Charsets.UTF_8)

        val file = writeVaultFile("notes/changing.md", plannedBytes)
        val oldMtime = 1_600_000_000_000L
        val planMtime = 1_700_000_000_000L
        assertTrue(file.setLastModified(planMtime))

        val remoteStore = FakeS3Store(syncConfig.bucket).apply {
            putObject("vault/notes/changing.md", oldBytes, md5Hex(oldBytes))
        }
        seedCompletedInitialSync()
        dao.upsertEntry(
            SyncEntryEntity(
                vaultId = vault.id.value,
                targetKey = targetKey,
                path = "notes/changing.md",
                localSha256 = sha256Hex(oldBytes),
                localSizeBytes = oldBytes.size.toLong(),
                localModifiedAtMillis = oldMtime,
                remoteEtag = md5Hex(oldBytes),
                remoteSizeBytes = oldBytes.size.toLong(),
                remoteModifiedAtMillis = oldMtime,
                syncedAtMillis = oldMtime + 5_000L,
            ),
        )

        val hashCalls = Collections.synchronizedList(mutableListOf<Pair<String, Boolean>>())
        SyncLocalStore.hashFileObserver = { f, includeMd5 -> hashCalls += f.name to includeMd5 }
        val s3OpenCount = AtomicInteger(0)
        val s3Client = remoteStore.toS3Client().apply {
            fileInputOpener = { f ->
                s3OpenCount.incrementAndGet()
                FileInputStream(f)
            }
        }
        val engine = SyncEngine(s3Client, dao, noteAccess, transferConcurrency = 1)

        var checkCount = 0
        val summary = engine.sync(
            vault = vault,
            config = syncConfig,
            checkVaultStillActive = {
                checkCount++
                if (checkCount == 5) {
                    file.writeBytes(mutatedBytes)
                    file.setLastModified(planMtime + 5_000L)
                }
            },
            onProgress = { _, _, _ -> },
        )

        assertEquals(SyncRunOutcome.SUCCEEDED, summary.outcome)
        assertEquals(1, summary.uploaded)
        assertEquals(2, hashCalls.size)
        assertTrue(hashCalls.none { it.second })
        assertEquals(1, s3OpenCount.get())

        val put = remoteStore.puts.single()
        assertEquals(sha256Hex(mutatedBytes), put.contentSha256)
        assertTrue(mutatedBytes.contentEquals(put.bytes))

        val saved = dao.entriesFor(vault.id.value, targetKey).single()
        assertEquals(sha256Hex(mutatedBytes), saved.localSha256)
        assertEquals(mutatedBytes.size.toLong(), saved.localSizeBytes)
    }

    @Test
    fun bestEffortUploadConflictCopyHashesOnceSha256OnlyAndPassesPrecomputedSha256() = runTest {
        val localBytes = ByteArray(300 * 1024) { ((it + 7) % 241).toByte() }
        val remoteBytes = ByteArray(280 * 1024) { ((it + 13) % 223).toByte() }
        writeVaultFile("notes/conflict.bin", localBytes)

        val remoteStore = FakeS3Store(syncConfig.bucket).apply {
            putObject("vault/notes/conflict.bin", remoteBytes, md5Hex(remoteBytes))
        }

        val hashCalls = Collections.synchronizedList(mutableListOf<Pair<String, Boolean>>())
        SyncLocalStore.hashFileObserver = { f, includeMd5 -> hashCalls += f.name to includeMd5 }
        val s3OpenCounts = ConcurrentHashMap<String, AtomicInteger>()
        val s3Client = remoteStore.toS3Client().apply {
            fileInputOpener = { f ->
                s3OpenCounts.computeIfAbsent(f.name) { AtomicInteger(0) }.incrementAndGet()
                FileInputStream(f)
            }
        }
        val engine = SyncEngine(s3Client, dao, noteAccess, transferConcurrency = 1)

        val summary = engine.sync(
            vault = vault,
            config = syncConfig,
            checkVaultStillActive = {},
            onProgress = { _, _, _ -> },
        )

        assertEquals(SyncRunOutcome.SUCCEEDED_WITH_CONFLICTS, summary.outcome)
        assertEquals(1, summary.conflicts)
        assertEquals(1, summary.uploaded)

        val conflictHashCalls = hashCalls.filter { it.first.contains("conflicted copy") }
        assertEquals(1, conflictHashCalls.size)
        assertFalse(conflictHashCalls.single().second)

        val conflictFileName = conflictHashCalls.single().first
        assertEquals(1, s3OpenCounts.getValue(conflictFileName).get())

        val conflictPut = remoteStore.puts.single()
        assertEquals("*", conflictPut.ifNoneMatch)
        assertEquals(sha256Hex(localBytes), conflictPut.contentSha256)
        assertTrue(localBytes.contentEquals(conflictPut.bytes))
    }

    @Test
    fun preparePlanComputesMd5WhenRemoteHasPlainMd5EtagAndMatchingSize() = runTest {
        val bytes = "identical-content-for-adopt".toByteArray(Charsets.UTF_8)
        writeVaultFile("same.md", bytes)
        val remoteStore = FakeS3Store(syncConfig.bucket).apply {
            putObject("vault/same.md", bytes, md5Hex(bytes))
        }
        val hashCalls = Collections.synchronizedList(mutableListOf<Pair<String, Boolean>>())
        SyncLocalStore.hashFileObserver = { f, includeMd5 -> hashCalls += f.name to includeMd5 }
        val engine = SyncEngine(remoteStore.toS3Client(), dao, noteAccess, transferConcurrency = 1)

        val summary = engine.sync(
            vault = vault,
            config = syncConfig,
            checkVaultStillActive = {},
            onProgress = { _, _, _ -> },
        )

        assertEquals(SyncRunOutcome.SUCCEEDED, summary.outcome)
        assertEquals(0, summary.uploaded)
        assertEquals(0, summary.downloaded)
        assertEquals(listOf("same.md" to true), hashCalls)
        assertEquals(1, dao.entriesFor(vault.id.value, targetKey).size)
    }

    @Test
    fun benchmarkSmallAndLargeUploadsReportReadCountsAndElapsedTime() = runTest {
        val smallBytes = ByteArray(64 * 1024) { (it % 251).toByte() }
        val largeBytes = ByteArray(4 * 1024 * 1024) { (it % 251).toByte() }
        val smallFile = tempFolder.newFile("bench-small.bin").apply { writeBytes(smallBytes) }
        val largeFile = tempFolder.newFile("bench-large.bin").apply { writeBytes(largeBytes) }
        val endpoint = syncConfig.toEndpointConfig()

        suspend fun measureUnoptimized(file: File, key: String): Pair<Int, Double> {
            val store = FakeS3Store(syncConfig.bucket)
            val s3Reads = AtomicInteger(0)
            val client = store.toS3Client().apply {
                fileInputOpener = { f ->
                    s3Reads.incrementAndGet()
                    FileInputStream(f)
                }
            }
            val start = System.nanoTime()
            SyncLocalStore.computeFileDigests(file) {}
            SyncLocalStore.computeFileDigests(file) {}
            client.uploadFile(
                config = endpoint,
                objectKey = key,
                file = file,
                contentType = "application/octet-stream",
                maxBytes = 100L * 1024 * 1024,
            )
            val elapsedMs = (System.nanoTime() - start) / 1_000_000.0
            return (2 + s3Reads.get()) to elapsedMs
        }

        suspend fun measureOptimized(file: File, key: String): Pair<Int, Double> {
            val store = FakeS3Store(syncConfig.bucket)
            val s3Reads = AtomicInteger(0)
            val client = store.toS3Client().apply {
                fileInputOpener = { f ->
                    s3Reads.incrementAndGet()
                    FileInputStream(f)
                }
            }
            val start = System.nanoTime()
            val planned = SyncLocalStore.computeFileSha256(file) {}
            client.uploadFile(
                config = endpoint,
                objectKey = key,
                file = file,
                contentType = "application/octet-stream",
                maxBytes = 100L * 1024 * 1024,
                precomputedSha256 = planned.sha256,
                expectedSizeBytes = planned.sizeBytes,
            )
            val elapsedMs = (System.nanoTime() - start) / 1_000_000.0
            return (1 + s3Reads.get()) to elapsedMs
        }

        val (smallBeforeReads, smallBeforeMs) = measureUnoptimized(smallFile, "vault/bench-small.bin")
        val (smallAfterReads, smallAfterMs) = measureOptimized(smallFile, "vault/bench-small.bin")
        val (largeBeforeReads, largeBeforeMs) = measureUnoptimized(largeFile, "vault/bench-large.bin")
        val (largeAfterReads, largeAfterMs) = measureOptimized(largeFile, "vault/bench-large.bin")

        assertEquals(3, smallBeforeReads)
        assertEquals(2, smallAfterReads)
        assertEquals(4, largeBeforeReads)
        assertEquals(2, largeAfterReads)

        println(
            "Upload benchmark small(64KiB): before=${smallBeforeReads} reads (${String.format(Locale.US, "%.2f", smallBeforeMs)} ms), " +
                "after=${smallAfterReads} reads (${String.format(Locale.US, "%.2f", smallAfterMs)} ms); " +
                "large(4MiB): before=${largeBeforeReads} reads (${String.format(Locale.US, "%.2f", largeBeforeMs)} ms), " +
                "after=${largeAfterReads} reads (${String.format(Locale.US, "%.2f", largeAfterMs)} ms)",
        )
    }

    private fun writeVaultFile(relativePath: String, bytes: ByteArray): File {
        val file = File(vaultRoot, relativePath)
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
        return file
    }

    private suspend fun seedCompletedInitialSync() {
        dao.upsertVaultState(
            SyncVaultStateEntity(
                vaultId = vault.id.value,
                targetKey = targetKey,
                hasCompletedInitialSync = true,
                lastSyncAtMillis = 1_600_000_005_000L,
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

    private fun sha256Hex(bytes: ByteArray): String = S3RequestSigner.sha256Hex(bytes)

    private fun md5Hex(bytes: ByteArray): String =
        S3RequestSigner.hex(MessageDigest.getInstance("MD5").digest(bytes))

    private data class StoredObject(
        val bytes: ByteArray,
        val etag: String,
    )

    private data class CapturedPut(
        val key: String,
        val bytes: ByteArray,
        val contentSha256: String?,
        val ifNoneMatch: String?,
        val ifMatch: String?,
    )

    private class FakeS3Store(private val bucket: String) {
        val objects = ConcurrentHashMap<String, StoredObject>()
        val puts = Collections.synchronizedList(mutableListOf<CapturedPut>())

        fun putObject(key: String, bytes: ByteArray, etag: String) {
            objects[key] = StoredObject(bytes = bytes, etag = etag)
        }

        fun toS3Client(): S3Client {
            val engine = MockEngine { request ->
                val rawPath = request.url.encodedPath
                val bucketPrefix = "/$bucket"
                val key = if (rawPath.startsWith("$bucketPrefix/")) {
                    URLDecoder.decode(rawPath.removePrefix("$bucketPrefix/"), "UTF-8")
                } else {
                    ""
                }
                when {
                    request.method == HttpMethod.Get && request.url.parameters["list-type"] == "2" -> {
                        val listPrefix = request.url.parameters["prefix"].orEmpty()
                        val matching = objects.entries
                            .filter { it.key.startsWith(listPrefix) }
                            .sortedBy { it.key }
                        val xml = buildString {
                            append("<ListBucketResult><IsTruncated>false</IsTruncated>")
                            for ((objKey, obj) in matching) {
                                append("<Contents>")
                                append("<Key>").append(objKey).append("</Key>")
                                append("<ETag>\"").append(obj.etag).append("\"</ETag>")
                                append("<Size>").append(obj.bytes.size).append("</Size>")
                                append("<LastModified>2026-05-10T00:00:00Z</LastModified>")
                                append("</Contents>")
                            }
                            append("</ListBucketResult>")
                        }
                        respond(content = xml, status = HttpStatusCode.OK)
                    }
                    request.method == HttpMethod.Get -> {
                        val obj = objects[key]
                        if (obj == null) {
                            respond(content = "", status = HttpStatusCode.NotFound)
                        } else {
                            respond(
                                content = obj.bytes,
                                status = HttpStatusCode.OK,
                                headers = headersOf(
                                    HttpHeaders.ETag to listOf("\"${obj.etag}\""),
                                    HttpHeaders.ContentLength to listOf(obj.bytes.size.toString()),
                                ),
                            )
                        }
                    }
                    request.method == HttpMethod.Put -> {
                        val bodyBytes = request.body.toByteArray()
                        val etag = S3RequestSigner.hex(MessageDigest.getInstance("MD5").digest(bodyBytes))
                        puts += CapturedPut(
                            key = key,
                            bytes = bodyBytes,
                            contentSha256 = request.headers["x-amz-content-sha256"],
                            ifNoneMatch = request.headers[HttpHeaders.IfNoneMatch],
                            ifMatch = request.headers[HttpHeaders.IfMatch],
                        )
                        objects[key] = StoredObject(bytes = bodyBytes, etag = etag)
                        respond(
                            content = "",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ETag to listOf("\"$etag\"")),
                        )
                    }
                    else -> respond(content = "", status = HttpStatusCode.NotFound)
                }
            }
            val http = HttpClient(engine) {
                expectSuccess = false
                followRedirects = false
            }
            return S3Client(http)
        }
    }

    private class InMemorySyncStateDao : SyncStateDao {
        private val entries = ConcurrentHashMap<Triple<String, String, String>, SyncEntryEntity>()
        private val vaultStates = MutableStateFlow<Map<Pair<String, String>, SyncVaultStateEntity>>(emptyMap())

        override suspend fun entriesFor(vaultId: String, targetKey: String): List<SyncEntryEntity> =
            entries.values.filter { it.vaultId == vaultId && it.targetKey == targetKey }.sortedBy { it.path }

        override suspend fun upsertEntry(entry: SyncEntryEntity) {
            entries[Triple(entry.vaultId, entry.targetKey, entry.path)] = entry
        }

        override suspend fun upsertEntries(entries: List<SyncEntryEntity>) {
            entries.forEach { upsertEntry(it) }
        }

        override suspend fun deleteEntry(vaultId: String, targetKey: String, path: String) {
            entries.remove(Triple(vaultId, targetKey, path))
        }

        override suspend fun deleteEntries(vaultId: String, targetKey: String, paths: List<String>) {
            paths.forEach { deleteEntry(vaultId, targetKey, it) }
        }

        override fun observeVaultState(vaultId: String, targetKey: String): Flow<SyncVaultStateEntity?> =
            vaultStates.map { it[vaultId to targetKey] }

        override suspend fun getVaultState(vaultId: String, targetKey: String): SyncVaultStateEntity? =
            vaultStates.value[vaultId to targetKey]

        override suspend fun upsertVaultState(state: SyncVaultStateEntity) {
            vaultStates.value = vaultStates.value + ((state.vaultId to state.targetKey) to state)
        }
    }

    private class NoOpSyncNoteAccess : SyncNoteAccess {
        override suspend fun prepareForSync(vault: Vault): StalledRelocation? = null

        override suspend fun trashNoteIfUnchanged(
            vault: Vault,
            path: NotePath,
            expectedLocalSha256: String,
        ): LocalDeleteResult = LocalDeleteResult.AlreadyDeleted

        override suspend fun applyExternalChanges(
            vault: Vault,
            changedNotes: List<NotePath>,
            removedNotes: List<NotePath>,
            attachmentsChanged: Boolean,
        ) {
        }
    }
}
