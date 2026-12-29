package com.example.looma.feature.agent.data.memory

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.google.adk.kt.memory.MemoryEntry
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.Part
import com.google.adk.kt.types.Role
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class SqliteMemoryServiceTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("looma-sqlite-memory-test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun fileBackedDatabaseConfiguresWalBusyTimeoutAndSynchronousNormal() = runBlocking {
        val dbFile = File(tempDir, "agent/memory.db")
        val driver = RecordingSQLiteDriver(BundledSQLiteDriver())
        val service = SqliteMemoryService(
            databasePath = dbFile.absolutePath,
            embeddingRuntime = null,
            maxResults = 10,
            ioDispatcher = Dispatchers.IO,
            driver = driver,
        )
        try {
            service.addMemory(
                appName = "looma",
                userId = "user-1",
                memories = listOf(sampleEntry("m1", "remember wal configuration")),
                customMetadata = null,
            )

            val connection = driver.lastConnection.get()!!
            assertTrue(driver.preparedSql.any { it.equals("PRAGMA journal_mode=WAL", ignoreCase = true) })
            assertTrue(driver.preparedSql.any { it.equals("PRAGMA busy_timeout=5000", ignoreCase = true) })
            assertTrue(driver.preparedSql.any { it.equals("PRAGMA synchronous=NORMAL", ignoreCase = true) })
            assertEquals("wal", queryTextPragma(connection, "PRAGMA journal_mode").lowercase())
            assertEquals(5_000L, queryLongPragma(connection, "PRAGMA busy_timeout"))
            assertEquals(1L, queryLongPragma(connection, "PRAGMA synchronous"))
        } finally {
            service.close()
        }
    }

    @Test
    fun inMemoryDatabaseSkipsWalAndConfiguresBusyTimeoutAndSynchronousNormal() = runBlocking {
        val driver = RecordingSQLiteDriver(BundledSQLiteDriver())
        val service = SqliteMemoryService(
            databasePath = ":memory:",
            embeddingRuntime = null,
            maxResults = 10,
            ioDispatcher = Dispatchers.IO,
            driver = driver,
        )
        try {
            service.addMemory(
                appName = "looma",
                userId = "user-1",
                memories = listOf(sampleEntry("m1", "in-memory pragma check")),
                customMetadata = null,
            )

            val connection = driver.lastConnection.get()!!
            assertFalse(driver.preparedSql.any { it.contains("journal_mode=WAL", ignoreCase = true) })
            assertTrue(driver.preparedSql.any { it.equals("PRAGMA busy_timeout=5000", ignoreCase = true) })
            assertTrue(driver.preparedSql.any { it.equals("PRAGMA synchronous=NORMAL", ignoreCase = true) })
            assertEquals("memory", queryTextPragma(connection, "PRAGMA journal_mode").lowercase())
            assertEquals(5_000L, queryLongPragma(connection, "PRAGMA busy_timeout"))
            assertEquals(1L, queryLongPragma(connection, "PRAGMA synchronous"))
        } finally {
            service.close()
        }
    }

    @Test
    fun closeWaitsForActiveOperationHoldingMutexBeforeClosingConnection() = runBlocking {
        val dbFile = File(tempDir, "agent/concurrent-close.db")
        val insideTransaction = CountDownLatch(1)
        val allowTransactionToFinish = CountDownLatch(1)
        val connectionClosed = AtomicBoolean(false)
        val closedWhileTransactionActive = AtomicBoolean(false)
        val transactionActive = AtomicBoolean(false)

        val driver = RecordingSQLiteDriver(
            delegate = BundledSQLiteDriver(),
            onPrepare = { sql ->
                if (sql.contains("INSERT OR REPLACE INTO memory_entries")) {
                    transactionActive.set(true)
                    insideTransaction.countDown()
                    allowTransactionToFinish.await(5, TimeUnit.SECONDS)
                    transactionActive.set(false)
                }
            },
            onClose = {
                if (transactionActive.get()) {
                    closedWhileTransactionActive.set(true)
                }
                connectionClosed.set(true)
            },
        )
        val service = SqliteMemoryService(
            databasePath = dbFile.absolutePath,
            embeddingRuntime = null,
            maxResults = 10,
            ioDispatcher = Dispatchers.IO,
            driver = driver,
        )

        val writeDeferred = async(Dispatchers.IO) {
            service.addMemory(
                appName = "looma",
                userId = "user-1",
                memories = listOf(sampleEntry("m1", "concurrent close safety")),
                customMetadata = null,
            )
        }

        assertTrue(insideTransaction.await(5, TimeUnit.SECONDS))

        val closeFinished = CountDownLatch(1)
        val closeThread = Thread {
            service.close()
            closeFinished.countDown()
        }.apply {
            isDaemon = true
            start()
        }

        assertFalse(closeFinished.await(150, TimeUnit.MILLISECONDS))
        assertFalse(connectionClosed.get())

        allowTransactionToFinish.countDown()
        writeDeferred.await()

        assertTrue(closeFinished.await(5, TimeUnit.SECONDS))
        closeThread.join(1_000L)
        assertTrue(connectionClosed.get())
        assertFalse(closedWhileTransactionActive.get())

        try {
            service.searchMemory(appName = "looma", userId = "user-1", query = "concurrent")
            fail("Expected IllegalStateException after SqliteMemoryService.close()")
        } catch (_: IllegalStateException) {
        }
    }

    private fun sampleEntry(id: String, text: String): MemoryEntry = MemoryEntry(
        content = Content(role = Role.USER, parts = listOf(Part(text = text))),
        id = id,
        author = "user",
        timestamp = "2026-01-01T00:00:00Z",
        customMetadata = emptyMap(),
    )

    private fun queryTextPragma(connection: SQLiteConnection, pragma: String): String =
        connection.prepare(pragma).use { stmt ->
            check(stmt.step())
            stmt.getText(0)
        }

    private fun queryLongPragma(connection: SQLiteConnection, pragma: String): Long =
        connection.prepare(pragma).use { stmt ->
            check(stmt.step())
            stmt.getLong(0)
        }

    private class RecordingSQLiteDriver(
        private val delegate: SQLiteDriver,
        private val onPrepare: ((String) -> Unit)? = null,
        private val onClose: (() -> Unit)? = null,
    ) : SQLiteDriver {
        val preparedSql = CopyOnWriteArrayList<String>()
        val lastConnection = AtomicReference<SQLiteConnection?>(null)

        override fun open(fileName: String): SQLiteConnection {
            val raw = delegate.open(fileName)
            lastConnection.set(raw)
            return object : SQLiteConnection {
                override fun prepare(sql: String): SQLiteStatement {
                    preparedSql.add(sql.trim())
                    onPrepare?.invoke(sql)
                    return raw.prepare(sql)
                }

                override fun close() {
                    onClose?.invoke()
                    raw.close()
                }
            }
        }
    }
}
