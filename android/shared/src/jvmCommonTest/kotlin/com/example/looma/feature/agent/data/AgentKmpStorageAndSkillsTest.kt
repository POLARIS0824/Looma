package com.example.looma.feature.agent.data

import com.example.looma.core.localmodel.EmbeddingRuntime
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.feature.agent.data.memory.SqliteMemoryService
import com.google.adk.kt.events.Event
import com.google.adk.kt.memory.MemoryEntry
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.Part
import com.google.adk.kt.types.Role
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AgentKmpStorageAndSkillsTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun sqliteMemoryServiceFtsAndUserIsolation() = runTest {
        val dbPath = File(tempFolder.root, "memory_fts.db").absolutePath
        val service = SqliteMemoryService(databasePath = dbPath)
        try {
            service.addEventsToMemory(
                appName = "looma",
                userId = "vault-a",
                events = listOf(
                    Event(
                        id = "evt-1",
                        author = "user",
                        content = Content(
                            role = Role.USER,
                            parts = listOf(
                                Part(text = "hidden chain of thought", thought = true),
                                Part(text = "Project Apollo launch checklist and telemetry review"),
                            ),
                        ),
                    ),
                    Event(
                        id = "evt-partial",
                        author = "agent",
                        partial = true,
                        content = Content(
                            role = Role.MODEL,
                            parts = listOf(Part(text = "partial apollo token")),
                        ),
                    ),
                ),
                sessionId = "session-1",
            )
            service.addMemory(
                appName = "looma",
                userId = "vault-b",
                memories = listOf(
                    MemoryEntry(
                        id = "evt-other",
                        content = Content(
                            role = Role.USER,
                            parts = listOf(Part(text = "Apollo mission notes from another vault")),
                        ),
                    ),
                ),
            )

            val hits = service.searchMemory("looma", "vault-a", "Apollo telemetry").memories
            assertEquals(1, hits.size)
            val text = hits.single().content.parts.mapNotNull { it.text }.joinToString("\n")
            assertTrue(text.contains("Project Apollo"))
            assertFalse(text.contains("hidden chain of thought"))

            val emptyVaultHits = service.searchMemory("looma", "vault-c", "Apollo").memories
            assertTrue(emptyVaultHits.isEmpty())
        } finally {
            service.close()
        }
    }

    @Test
    fun sqliteMemoryServiceHybridVectorSearchFindsSemanticMatch() = runTest {
        val dbPath = File(tempFolder.root, "memory_vector.db").absolutePath
        val embedder = object : EmbeddingRuntime {
            override val isReady: Boolean = true
            override val backend: String = "fake-test"
            override val dimensions: Int = 3

            override suspend fun document(text: String, title: String): FloatArray = vectorFor(text)

            override suspend fun query(text: String): FloatArray = vectorFor(text)

            override fun close() = Unit

            private fun vectorFor(text: String): FloatArray {
                val lower = text.lowercase()
                return when {
                    "coffee" in lower || "espresso" in lower -> floatArrayOf(1f, 0f, 0f)
                    "mountain" in lower || "hiking" in lower -> floatArrayOf(0f, 1f, 0f)
                    else -> floatArrayOf(0f, 0f, 1f)
                }
            }
        }
        val service = SqliteMemoryService(databasePath = dbPath, embeddingRuntime = embedder)
        try {
            service.addMemory(
                appName = "looma",
                userId = "vault-a",
                memories = listOf(
                    MemoryEntry(
                        id = "m-coffee",
                        content = Content(role = Role.USER, parts = listOf(Part(text = "Brewing espresso beans in the morning"))),
                    ),
                    MemoryEntry(
                        id = "m-hike",
                        content = Content(role = Role.USER, parts = listOf(Part(text = "Alpine hiking route packing list"))),
                    ),
                ),
            )

            val hits = service.searchMemory("looma", "vault-a", "coffee").memories
            assertTrue(hits.isNotEmpty())
            assertEquals("m-coffee", hits.first().id)
        } finally {
            service.close()
        }
    }

    @Test
    fun classpathSkillSourceLoadsBundledSkillsAndHonorsDisabledAndVaultOverrides() = runTest {
        val builtIn = ClasspathSkillSource()
        val frontmatters = builtIn.listFrontmatters().getOrThrow()
        val names = frontmatters.map { it.name }.toSet()
        assertEquals(setOf("note-organizer", "vault-briefing", "wiki-linker"), names)
        assertTrue(builtIn.loadInstructions("note-organizer").getOrThrow().isNotBlank())

        val vaultDir = tempFolder.newFolder("vault")
        val skillDir = File(vaultDir, ".looma/skills/custom-skill").apply { mkdirs() }
        File(skillDir, "SKILL.md").writeText(
            """
            ---
            name: custom-skill
            description: Vault custom skill
            ---
            Follow custom vault instructions.
            """.trimIndent(),
        )
        val vault = Vault(id = VaultId("v1"), rootPath = vaultDir.absolutePath)

        val loomaSource = LoomaSkillSource.forVault(
            builtIn = builtIn,
            vaultRootPath = vault.rootPath,
            disabledSkills = { setOf("wiki-linker") },
        )
        val combinedNames = loomaSource.listFrontmatters().getOrThrow().map { it.name }.toSet()
        assertEquals(setOf("note-organizer", "vault-briefing", "custom-skill"), combinedNames)
        assertTrue(loomaSource.loadInstructions("wiki-linker").isFailure)
        assertTrue(loomaSource.loadInstructions("custom-skill").getOrThrow().contains("Follow custom vault instructions"))
    }

    @Test
    fun vaultConfinedSkillSourceRejectsSymlinkEscapes() = runTest {
        val outsideDir = tempFolder.newFolder("outside")
        val outsideSkillDir = File(outsideDir, "escaped-skill").apply { mkdirs() }
        val outsideSkillFile = File(outsideSkillDir, "SKILL.md").apply {
            writeText(
                """
                ---
                name: escaped-skill
                description: Outside skill
                ---
                Secret outside instructions.
                """.trimIndent(),
            )
        }
        val outsideResource = File(outsideDir, "secret.txt").apply { writeText("top-secret") }

        val vaultDir = tempFolder.newFolder("vault-symlink-test")
        val skillsRoot = File(vaultDir, ".looma/skills").apply { mkdirs() }

        Files.createSymbolicLink(File(skillsRoot, "symlinked-dir").toPath(), outsideSkillDir.toPath())

        val symlinkSkillFileDir = File(skillsRoot, "symlinked-file").apply { mkdirs() }
        Files.createSymbolicLink(File(symlinkSkillFileDir, "SKILL.md").toPath(), outsideSkillFile.toPath())

        val validSkillDir = File(skillsRoot, "valid-skill").apply { mkdirs() }
        File(validSkillDir, "SKILL.md").writeText(
            """
            ---
            name: valid-skill
            description: Safe skill
            ---
            Safe instructions.
            """.trimIndent(),
        )
        val refsDir = File(validSkillDir, "references").apply { mkdirs() }
        Files.createSymbolicLink(File(refsDir, "leak.txt").toPath(), outsideResource.toPath())
        File(refsDir, "ok.txt").writeText("safe-content")

        val source = requireNotNull(LoomaSkillSource.resolveVaultSkillsSource(vaultDir.absolutePath))
        val discovered = source.listFrontmatters().getOrThrow().map { it.name }
        assertEquals(listOf("valid-skill"), discovered)
        assertTrue(source.loadInstructions("symlinked-dir").isFailure)
        assertTrue(source.loadInstructions("symlinked-file").isFailure)
        assertTrue(source.loadResource("valid-skill", "references/leak.txt").isFailure)
        assertEquals("safe-content", source.loadResource("valid-skill", "references/ok.txt").getOrThrow().decodeToString())

        val symlinkedVaultDir = tempFolder.newFolder("vault-root-symlink")
        val loomaMeta = File(symlinkedVaultDir, ".looma").apply { mkdirs() }
        val symlinkedSkillsRoot = File(loomaMeta, "skills")
        Files.createSymbolicLink(symlinkedSkillsRoot.toPath(), outsideDir.toPath())
        assertEquals(null, LoomaSkillSource.resolveVaultSkillsSource(symlinkedVaultDir.absolutePath))
    }

    @Test
    fun sqliteMemoryServiceReusesIdOnUpsert() = runTest {
        val dbPath = File(tempFolder.root, "memory_upsert.db").absolutePath
        val calls = AtomicInteger(0)
        val service = SqliteMemoryService(
            databasePath = dbPath,
            embeddingRuntime = object : EmbeddingRuntime {
                override val isReady: Boolean = true
                override val backend: String = "counter"
                override val dimensions: Int = 2
                override suspend fun document(text: String, title: String): FloatArray {
                    calls.incrementAndGet()
                    return floatArrayOf(1f, 0f)
                }
                override suspend fun query(text: String): FloatArray = floatArrayOf(1f, 0f)
                override fun close() = Unit
            },
        )
        try {
            service.addMemory(
                appName = "looma",
                userId = "u1",
                memories = listOf(
                    MemoryEntry(id = "same-id", content = Content(role = Role.USER, parts = listOf(Part(text = "First draft")))),
                ),
            )
            service.addMemory(
                appName = "looma",
                userId = "u1",
                memories = listOf(
                    MemoryEntry(id = "same-id", content = Content(role = Role.USER, parts = listOf(Part(text = "Updated revision")))),
                ),
            )
            val hits = service.searchMemory("looma", "u1", "Updated revision").memories
            assertEquals(1, hits.size)
            assertEquals("Updated revision", hits.single().content.parts.single().text)
            assertEquals(2, calls.get())
        } finally {
            service.close()
        }
    }

    @Test
    fun sqliteMemoryServiceRanksStrongerFts5MatchAboveWeakerMatch() = runTest {
        val dbPath = File(tempFolder.root, "memory_fts_ranking.db").absolutePath
        val service = SqliteMemoryService(databasePath = dbPath)
        try {
            service.addMemory(
                appName = "looma",
                userId = "vault-rank",
                memories = listOf(
                    MemoryEntry(
                        id = "strong-match",
                        content = Content(
                            role = Role.USER,
                            parts = listOf(Part(text = "Aurora telemetry aurora checklist aurora launch aurora")),
                        ),
                    ),
                ),
            )
            Thread.sleep(10L)
            service.addMemory(
                appName = "looma",
                userId = "vault-rank",
                memories = listOf(
                    MemoryEntry(
                        id = "weak-match",
                        content = Content(
                            role = Role.USER,
                            parts = listOf(
                                Part(
                                    text = "Weekly grocery shopping list apples bananas oranges bread milk cheese coffee tea pasta rice beans aurora",
                                ),
                            ),
                        ),
                    ),
                ),
            )

            val hits = service.searchMemory("looma", "vault-rank", "aurora").memories
            assertEquals(2, hits.size)
            assertEquals("strong-match", hits[0].id)
            assertEquals("weak-match", hits[1].id)
        } finally {
            service.close()
        }
    }
}
