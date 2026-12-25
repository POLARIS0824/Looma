package com.example.looma.core.index

import android.app.Application
import android.os.Environment
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.model.wiki.WikiGraph
import com.example.looma.core.note.ChangedNote
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.note.NoteChange
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.WrittenContent
import java.io.File
import java.lang.management.ManagementFactory
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.system.measureNanoTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class WikiContextConcurrencyBenchmarkTest {
    private lateinit var app: Application
    private lateinit var db: IndexDatabase
    private lateinit var vaultDir: File
    private lateinit var dbFile: File
    private val onSelectNoteLink = AtomicReference<(() -> Unit)?>(null)

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        vaultDir = File(Environment.getExternalStorageDirectory(), "looma-wiki-bench-${UUID.randomUUID()}").apply {
            mkdirs()
        }
        dbFile = File(vaultDir, "bench_index.db")
        db = Room.databaseBuilder(app, IndexDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries()
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .setQueryCallback(
                RoomDatabase.QueryCallback { sql, _ ->
                    if (sql.trimStart().startsWith("SELECT", ignoreCase = true) &&
                        sql.contains("note_link", ignoreCase = true)
                    ) {
                        onSelectNoteLink.getAndSet(null)?.invoke()
                    }
                },
                Runnable::run,
            )
            .build()
    }

    @After
    fun tearDown() {
        db.close()
        vaultDir.deleteRecursively()
    }

    @Test
    fun benchmarkThousandNotesFiveThousandLinks() = runBlocking {
        val files = NoteFiles()
        val vault = Vault(VaultId("bench-vault"), vaultDir.absolutePath)
        val noteCount = 1000
        val linksPerNote = 5

        val seedStore = IndexStore(db, files)
        val changed = ArrayList<ChangedNote>(noteCount)
        for (i in 0 until noteCount) {
            val fileName = "note_%04d.md".format(i)
            val targets = listOf(
                "note_%04d".format((i + 1) % noteCount),
                "note_%04d".format((i + 7) % noteCount),
                "note_%04d".format((i + 31) % noteCount),
                "note_%04d".format((i + 97) % noteCount),
                "note_%04d".format((i + 211) % noteCount),
            )
            val text = buildString {
                appendLine("# Note $i")
                appendLine("Body content for note $i with #tag${i % 20} #common")
                appendLine("Links: ${targets.joinToString(" ") { "[[$it]]" }}")
            }
            val file = File(vaultDir, fileName)
            file.writeText(text)
            changed += ChangedNote(
                path = NotePath(fileName),
                written = WrittenContent(
                    text = text,
                    fingerprint = FileFingerprint(file.length(), file.lastModified()),
                ),
            )
        }
        seedStore.apply(NoteChange(vault, changed = changed))

        val targetId = NoteId(vault.id, NotePath("note_0001.md"))
        val mainExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "bench-main") }
        val mainDispatcher = mainExecutor.asCoroutineDispatcher()
        val mainThreadId = AtomicLong(-1L)
        val initLatch = CountDownLatch(1)
        mainExecutor.execute {
            mainThreadId.set(Thread.currentThread().threadId())
            initLatch.countDown()
        }
        assertTrue(initLatch.await(5, TimeUnit.SECONDS))
        val threadBean = ManagementFactory.getThreadMXBean()

        try {
            val warmupStore = IndexStore(db, files)
            val warmupCtx = warmupStore.wikiContext(targetId)
            assertEquals(linksPerNote, warmupCtx.backlinks.size)

            val iterations = 5
            var totalWikiNanos = 0L
            var totalMainCpuNanos = 0L
            var totalMainBlockNanos = 0L
            var totalMainGraphBuildNanos = 0L
            var totalConcurrentCommitNanos = 0L
            val mainThreadGraphBuilds = AtomicLong(0L)

            for (iter in 0 until iterations) {
                val coldStore = IndexStore(
                    database = db,
                    files = files,
                    wikiGraphFactory = { notes, links ->
                        val onMain = Thread.currentThread().threadId() == mainThreadId.get()
                        val start = System.nanoTime()
                        val graph = WikiGraph(notes, links)
                        val elapsed = System.nanoTime() - start
                        if (onMain) {
                            mainThreadGraphBuilds.incrementAndGet()
                            totalMainGraphBuildNanos += elapsed
                        }
                        graph
                    },
                )

                val cpuBefore = threadBean.getThreadCpuTime(mainThreadId.get())
                val wikiNanos = measureNanoTime {
                    val ctx = async(mainDispatcher) { coldStore.wikiContext(targetId) }.await()
                    assertEquals(linksPerNote, ctx.backlinks.size)
                }
                val cpuAfter = threadBean.getThreadCpuTime(mainThreadId.get())
                totalWikiNanos += wikiNanos
                totalMainCpuNanos += (cpuAfter - cpuBefore).coerceAtLeast(0L)

                val blockStore = IndexStore(db, files)
                val running = AtomicBoolean(true)
                val maxMainStallNanos = AtomicLong(0L)
                val monitorThread = Thread {
                    while (running.get()) {
                        val probeLatch = CountDownLatch(1)
                        val start = System.nanoTime()
                        mainExecutor.execute { probeLatch.countDown() }
                        probeLatch.await(5, TimeUnit.SECONDS)
                        val stall = System.nanoTime() - start
                        var prev = maxMainStallNanos.get()
                        while (stall > prev && !maxMainStallNanos.compareAndSet(prev, stall)) {
                            prev = maxMainStallNanos.get()
                        }
                        Thread.sleep(1)
                    }
                }.apply { start() }
                val blockCtx = async(mainDispatcher) { blockStore.wikiContext(targetId) }.await()
                assertEquals(linksPerNote, blockCtx.backlinks.size)
                running.set(false)
                monitorThread.join(5_000)
                totalMainBlockNanos += maxMainStallNanos.get()

                val commitStore = IndexStore(db, files)
                val loadStarted = CompletableDeferred<Unit>()
                onSelectNoteLink.set { loadStarted.complete(Unit) }

                val wikiDeferred = async(Dispatchers.Default) {
                    commitStore.wikiContext(targetId)
                }
                loadStarted.await()

                val editPath = NotePath("note_0500.md")
                val editText = "# Note 500 Iter $iter\nBody #common\nLinks: [[note_0501]] [[note_0507]] [[note_0531]] [[note_0597]] [[note_0711]]"
                val editFile = File(vaultDir, editPath.relativePath)
                editFile.writeText(editText)
                val commitNanos = measureNanoTime {
                    commitStore.apply(
                        NoteChange(
                            vault = vault,
                            changed = listOf(
                                ChangedNote(
                                    path = editPath,
                                    written = WrittenContent(
                                        text = editText,
                                        fingerprint = FileFingerprint(editFile.length(), editFile.lastModified()),
                                    ),
                                ),
                            ),
                        ),
                    )
                }
                wikiDeferred.await()
                totalConcurrentCommitNanos += commitNanos
            }

            val avgWikiMs = totalWikiNanos / iterations.toDouble() / 1_000_000.0
            val avgMainCpuMs = totalMainCpuNanos / iterations.toDouble() / 1_000_000.0
            val avgMainBlockMs = totalMainBlockNanos / iterations.toDouble() / 1_000_000.0
            val avgMainGraphBuildMs = totalMainGraphBuildNanos / iterations.toDouble() / 1_000_000.0
            val avgCommitWaitMs = totalConcurrentCommitNanos / iterations.toDouble() / 1_000_000.0

            println("WIKI_BENCHMARK (1000 notes, 5000 links, avg over $iterations runs):")
            println("  mainThreadGraphBuildMs=${"%.2f".format(avgMainGraphBuildMs)}")
            println("  mainThreadCpuMs=${"%.2f".format(avgMainCpuMs)}")
            println("  mainThreadMaxBlockMs=${"%.2f".format(avgMainBlockMs)}")
            println("  concurrentCommitWaitMs=${"%.2f".format(avgCommitWaitMs)}")
            println("  totalWikiContextMs=${"%.2f".format(avgWikiMs)}")

            assertEquals(0L, mainThreadGraphBuilds.get())
        } finally {
            mainDispatcher.close()
            mainExecutor.shutdownNow()
        }
    }
}
