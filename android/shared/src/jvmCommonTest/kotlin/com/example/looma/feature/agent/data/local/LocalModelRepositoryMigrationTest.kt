package com.example.looma.feature.agent.data.local

import com.example.looma.core.localmodel.ModelDownloadWorkPort
import com.example.looma.core.localmodel.ModelDownloadWorkState
import java.io.File
import java.nio.file.AccessDeniedException
import java.nio.file.CopyOption
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalModelRepositoryMigrationTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val emptyWorkPort = object : ModelDownloadWorkPort {
        override fun observeDownload(modelId: String): Flow<ModelDownloadWorkState> =
            MutableStateFlow(ModelDownloadWorkState.Idle)

        override suspend fun enqueueDownload(modelId: String) = Unit

        override suspend fun cancelDownload(modelId: String) = Unit
    }

    private fun createRepository(
        generationDir: File,
        legacyFile: File,
        scope: CoroutineScope,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher,
    ): LocalModelRepository = LocalModelRepository(
        directoryProvider = { generationDir },
        legacyFileProvider = { legacyFile },
        scope = scope,
        catalog = GenerationModelCatalog(
            modelsProvider = { emptyList() },
            totalRamBytesProvider = { 8_000_000_000L },
        ),
        workPort = emptyWorkPort,
        ioDispatcher = dispatcher,
    )

    @Test
    fun ensureLegacyMigratedRetriesTransientAccessDeniedWithNoReplaceAndMarksMigrated() {
        val root = tempFolder.newFolder("legacy-retry")
        val generationDir = File(root, "generation")
        val legacyFile = File(root, LocalModelRepository.LEGACY_FILE_NAME).apply { writeText("legacy-bytes") }
        val dispatcher = StandardTestDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            val sleeps = mutableListOf<Long>()
            val seenOptions = mutableListOf<List<CopyOption>>()
            var attempts = 0
            val repository = createRepository(generationDir, legacyFile, scope, dispatcher).apply {
                retrySleeper = { sleeps += it }
                fileMover = { s, t, opts ->
                    seenOptions += opts.toList()
                    attempts++
                    if (attempts < 3) {
                        throw AccessDeniedException(s.toString(), t.toString(), "locked")
                    }
                    Files.move(s, t, *opts)
                }
            }

            repository.ensureLegacyMigrated()

            assertTrue(repository.legacyMigrated)
            assertEquals(3, attempts)
            assertEquals(listOf(20L, 40L), sleeps)
            assertTrue(seenOptions.all { it.isEmpty() })
            assertFalse(legacyFile.exists())
            assertTrue(repository.importedFile.isFile)
            assertEquals("legacy-bytes", repository.importedFile.readText())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun ensureLegacyMigratedKeepsFlagFalseWhenRetriesExhaustAndRetriesLater() {
        val root = tempFolder.newFolder("legacy-exhausted")
        val generationDir = File(root, "generation")
        val legacyFile = File(root, LocalModelRepository.LEGACY_FILE_NAME).apply { writeText("legacy-bytes") }
        val dispatcher = StandardTestDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            val sleeps = mutableListOf<Long>()
            var attempts = 0
            var lockActive = true
            val repository = createRepository(generationDir, legacyFile, scope, dispatcher).apply {
                retrySleeper = { sleeps += it }
                fileMover = { s, t, opts ->
                    attempts++
                    if (lockActive) {
                        throw AccessDeniedException(s.toString(), t.toString(), "still locked")
                    }
                    Files.move(s, t, *opts)
                }
            }

            repository.ensureLegacyMigrated()

            assertFalse(repository.legacyMigrated)
            assertEquals(5, attempts)
            assertEquals(listOf(20L, 40L, 80L, 160L), sleeps)
            assertTrue(legacyFile.exists())
            assertFalse(repository.importedFile.exists())

            lockActive = false
            repository.ensureLegacyMigrated()

            assertTrue(repository.legacyMigrated)
            assertEquals(6, attempts)
            assertFalse(legacyFile.exists())
            assertEquals("legacy-bytes", repository.importedFile.readText())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun ensureLegacyMigratedMarksTrueOnFileAlreadyExistsWithoutRetrying() {
        val root = tempFolder.newFolder("legacy-exists")
        val generationDir = File(root, "generation")
        val legacyFile = File(root, LocalModelRepository.LEGACY_FILE_NAME).apply { writeText("legacy-bytes") }
        val dispatcher = StandardTestDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            var attempts = 0
            val repository = createRepository(generationDir, legacyFile, scope, dispatcher).apply {
                retrySleeper = { fail("Unexpected sleep on FileAlreadyExistsException") }
                fileMover = { _, t, _ ->
                    attempts++
                    throw FileAlreadyExistsException(t.toString())
                }
            }

            repository.ensureLegacyMigrated()

            assertTrue(repository.legacyMigrated)
            assertEquals(1, attempts)
            assertTrue(legacyFile.exists())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun ensureLegacyMigratedMarksTrueWhenNoLegacyFileExists() {
        val root = tempFolder.newFolder("legacy-none")
        val generationDir = File(root, "generation")
        val legacyFile = File(root, LocalModelRepository.LEGACY_FILE_NAME)
        val dispatcher = StandardTestDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            var moverCalled = false
            val repository = createRepository(generationDir, legacyFile, scope, dispatcher).apply {
                fileMover = { s, t, opts ->
                    moverCalled = true
                    Files.move(s, t, *opts)
                }
            }

            repository.ensureLegacyMigrated()

            assertTrue(repository.legacyMigrated)
            assertFalse(moverCalled)
        } finally {
            scope.cancel()
        }
    }
}
