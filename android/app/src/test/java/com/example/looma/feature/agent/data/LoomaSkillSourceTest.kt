package com.example.looma.feature.agent.data

import com.example.looma.feature.agent.domain.AgentSkillInfo
import com.google.adk.kt.skills.Frontmatter
import com.google.adk.kt.skills.SkillSource
import com.google.adk.kt.skills.SkillSourceException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.charset.StandardCharsets
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.Path

class LoomaSkillSourceTest {
    @get:Rule
    val tempFolder = TemporaryFolder()
    @Test
    fun mergesBuiltInAndCustomSkillsWithDeterministicSummaryOrdering() = runTest {
        val builtIn = FakeSkillSource(
            FakeSkill(
                name = "wiki-linker",
                description = "Link related notes",
                instructions = "Built-in wiki instructions",
            ),
            FakeSkill(
                name = "note-organizer",
                description = "Organize notes",
                instructions = "Built-in organizer instructions",
            ),
        )
        val custom = FakeSkillSource(
            FakeSkill(
                name = "daily-journal",
                description = "Custom daily review",
                instructions = "Custom journal instructions",
            ),
        )
        val source = LoomaSkillSource(builtIn = builtIn, custom = custom, disabledSkills = { emptySet() })

        val frontmatters = source.listFrontmatters().getOrThrow()
        assertEquals(listOf("wiki-linker", "note-organizer", "daily-journal"), frontmatters.map { it.name })

        val summaries = source.listAllSummaries()
        assertEquals(
            listOf(
                AgentSkillInfo("note-organizer", "Organize notes", isBuiltIn = true, enabled = true),
                AgentSkillInfo("wiki-linker", "Link related notes", isBuiltIn = true, enabled = true),
                AgentSkillInfo("daily-journal", "Custom daily review", isBuiltIn = false, enabled = true),
            ),
            summaries,
        )
        assertEquals(listOf("daily-journal", "note-organizer", "wiki-linker"), source.enabledSkillNames())
    }

    @Test
    fun customSkillOverridesBuiltInSkillWithSameNameAcrossAllOperations() = runTest {
        val builtIn = FakeSkillSource(
            FakeSkill(
                name = "vault-briefing",
                description = "Built-in briefing",
                instructions = "Built-in instructions",
                resourcesByDir = mapOf("refs" to listOf("builtin.md")),
                resources = mapOf("refs/builtin.md" to "built-in bytes".toByteArray()),
            ),
            FakeSkill(
                name = "wiki-linker",
                description = "Built-in linker",
                instructions = "Linker instructions",
                resourcesByDir = mapOf("refs" to listOf("linker.md")),
                resources = mapOf("refs/linker.md" to "linker bytes".toByteArray()),
            ),
        )
        val custom = FakeSkillSource(
            FakeSkill(
                name = "vault-briefing",
                description = "Custom briefing",
                instructions = "Custom instructions",
                resourcesByDir = mapOf("refs" to listOf("custom.md")),
                resources = mapOf("refs/custom.md" to "custom bytes".toByteArray()),
            ),
        )
        val source = LoomaSkillSource(builtIn = builtIn, custom = custom, disabledSkills = { emptySet() })

        val frontmatters = source.listFrontmatters().getOrThrow()
        assertEquals(2, frontmatters.size)
        assertEquals("Custom briefing", frontmatters.single { it.name == "vault-briefing" }.description)

        assertEquals("Custom briefing", source.loadFrontmatter("vault-briefing").getOrThrow().description)
        assertEquals("Custom instructions", source.loadInstructions("vault-briefing").getOrThrow())
        assertEquals(listOf("custom.md"), source.listResources("vault-briefing", "refs").getOrThrow())
        assertArrayEquals("custom bytes".toByteArray(), source.loadResource("vault-briefing", "refs/custom.md").getOrThrow())
        assertTrue(source.loadResource("vault-briefing", "refs/builtin.md").isFailure)

        assertEquals("Built-in linker", source.loadFrontmatter("wiki-linker").getOrThrow().description)
        assertEquals("Linker instructions", source.loadInstructions("wiki-linker").getOrThrow())
        assertEquals(listOf("linker.md"), source.listResources("wiki-linker", "refs").getOrThrow())
        assertArrayEquals("linker bytes".toByteArray(), source.loadResource("wiki-linker", "refs/linker.md").getOrThrow())

        val summary = source.listAllSummaries().single { it.name == "vault-briefing" }
        assertEquals(AgentSkillInfo("vault-briefing", "Custom briefing", isBuiltIn = false, enabled = true), summary)
    }

    @Test
    fun disabledSkillsAreFilteredFromSkillSourceOperationsButKeptInSummaries() = runTest {
        val builtIn = FakeSkillSource(
            FakeSkill(
                name = "note-organizer",
                description = "Organize notes",
                instructions = "Organizer instructions",
                resourcesByDir = mapOf("refs" to listOf("guide.md")),
                resources = mapOf("refs/guide.md" to "guide".toByteArray()),
            ),
            FakeSkill(
                name = "wiki-linker",
                description = "Link notes",
                instructions = "Linker instructions",
            ),
        )
        val custom = FakeSkillSource(
            FakeSkill(
                name = "custom-draft",
                description = "Custom draft helper",
                instructions = "Draft instructions",
            ),
        )
        var disabled = setOf("note-organizer", "custom-draft")
        val source = LoomaSkillSource(builtIn = builtIn, custom = custom, disabledSkills = { disabled })

        assertEquals(listOf("wiki-linker"), source.listFrontmatters().getOrThrow().map { it.name })
        assertEquals(listOf("wiki-linker"), source.enabledSkillNames())

        assertTrue(source.loadFrontmatter("note-organizer").exceptionOrNull() is SkillSourceException)
        assertTrue(source.loadInstructions("note-organizer").exceptionOrNull() is SkillSourceException)
        assertTrue(source.listResources("note-organizer", "refs").exceptionOrNull() is SkillSourceException)
        assertTrue(source.loadResource("note-organizer", "refs/guide.md").exceptionOrNull() is SkillSourceException)
        assertTrue(source.loadInstructions("custom-draft").exceptionOrNull() is SkillSourceException)

        assertEquals(
            listOf(
                AgentSkillInfo("note-organizer", "Organize notes", isBuiltIn = true, enabled = false),
                AgentSkillInfo("wiki-linker", "Link notes", isBuiltIn = true, enabled = true),
                AgentSkillInfo("custom-draft", "Custom draft helper", isBuiltIn = false, enabled = false),
            ),
            source.listAllSummaries(),
        )

        disabled = emptySet()
        assertEquals(3, source.listFrontmatters().getOrThrow().size)
        assertEquals("Organizer instructions", source.loadInstructions("note-organizer").getOrThrow())
    }

    @Test
    fun worksWhenCustomSourceIsNull() = runTest {
        val builtIn = FakeSkillSource(
            FakeSkill(
                name = "wiki-linker",
                description = "Link notes",
                instructions = "Instructions",
                resourcesByDir = mapOf("refs" to listOf("a.txt")),
                resources = mapOf("refs/a.txt" to "hello".toByteArray()),
            ),
        )
        val source = LoomaSkillSource(builtIn = builtIn, custom = null, disabledSkills = { emptySet() })

        assertEquals(listOf("wiki-linker"), source.listFrontmatters().getOrThrow().map { it.name })
        assertEquals("Instructions", source.loadInstructions("wiki-linker").getOrThrow())
        assertEquals(listOf("a.txt"), source.listResources("wiki-linker", "refs").getOrThrow())
        assertArrayEquals("hello".toByteArray(), source.loadResource("wiki-linker", "refs/a.txt").getOrThrow())
    }

    @Test
    fun loadsNormalInVaultCustomSkillAndRejectsSymlinkedResourceFile() = runTest {
        val vaultDir = tempFolder.newFolder("vault-normal").toPath()
        val outsideMarker = tempFolder.newFile("outside-marker.txt").toPath()
        Files.writeString(outsideMarker, "outside-vault-marker", StandardCharsets.UTF_8)

        val skillDir = writeSkill(
            skillsRoot = vaultDir.resolve(".looma/skills"),
            name = "demo-skill",
            description = "Demo skill",
            instructions = "Inside vault instructions",
        )
        val refsDir = Files.createDirectories(skillDir.resolve("references"))
        Files.writeString(refsDir.resolve("safe.txt"), "inside-vault-ok", StandardCharsets.UTF_8)
        createSymlinkOrSkip(refsDir.resolve("marker.txt"), outsideMarker)

        val source = LoomaSkillSource(
            builtIn = FakeSkillSource(),
            custom = LoomaSkillSource.resolveVaultSkillsSource(vaultDir.toString()),
            disabledSkills = { emptySet() },
        )

        assertEquals(listOf("demo-skill"), source.listFrontmatters().getOrThrow().map { it.name })
        assertEquals("Demo skill", source.loadFrontmatter("demo-skill").getOrThrow().description)
        assertTrue(source.loadInstructions("demo-skill").getOrThrow().contains("Inside vault instructions"))
        assertEquals(listOf("references/safe.txt"), source.listResources("demo-skill", "references").getOrThrow())
        assertEquals(listOf("references/safe.txt"), source.listResources("demo-skill", "").getOrThrow())
        assertEquals(
            "inside-vault-ok",
            source.loadResource("demo-skill", "references/safe.txt").getOrThrow().toString(StandardCharsets.UTF_8),
        )
        assertTrue(source.loadResource("demo-skill", "references/marker.txt").isFailure)
    }

    @Test
    fun rejectsSymlinkedSkillsRootAndSymlinkedLoomaDir() = runTest {
        val outsideSkills = tempFolder.newFolder("outside-skills").toPath()
        writeSkill(
            skillsRoot = outsideSkills,
            name = "external-skill",
            description = "External skill",
            instructions = "outside-skill-marker",
        )

        val vaultWithSymlinkedSkills = tempFolder.newFolder("vault-symlinked-skills").toPath()
        val loomaDir = Files.createDirectories(vaultWithSymlinkedSkills.resolve(".looma"))
        createSymlinkOrSkip(loomaDir.resolve("skills"), outsideSkills)

        assertNull(LoomaSkillSource.resolveVaultSkillsSource(vaultWithSymlinkedSkills.toString()))
        val source1 = LoomaSkillSource(
            builtIn = FakeSkillSource(),
            custom = LoomaSkillSource.resolveVaultSkillsSource(vaultWithSymlinkedSkills.toString()),
            disabledSkills = { emptySet() },
        )
        assertTrue(source1.listFrontmatters().getOrThrow().isEmpty())
        assertTrue(source1.loadInstructions("external-skill").isFailure)

        val outsideLooma = tempFolder.newFolder("outside-looma").toPath()
        writeSkill(
            skillsRoot = outsideLooma.resolve("skills"),
            name = "external-skill",
            description = "External skill",
            instructions = "outside-skill-marker",
        )
        val vaultWithSymlinkedLooma = tempFolder.newFolder("vault-symlinked-looma").toPath()
        createSymlinkOrSkip(vaultWithSymlinkedLooma.resolve(".looma"), outsideLooma)

        assertNull(LoomaSkillSource.resolveVaultSkillsSource(vaultWithSymlinkedLooma.toString()))
    }

    @Test
    fun rejectsSymlinkedSkillDirAndSymlinkedSkillMdWhileKeepingSiblingSkills() = runTest {
        val vaultDir = tempFolder.newFolder("vault-skill-symlinks").toPath()
        val skillsRoot = Files.createDirectories(vaultDir.resolve(".looma/skills"))
        writeSkill(
            skillsRoot = skillsRoot,
            name = "safe-skill",
            description = "Safe skill",
            instructions = "Safe instructions",
        )

        val outsideSkillDir = writeSkill(
            skillsRoot = tempFolder.newFolder("outside-skill-container").toPath(),
            name = "escaped-skill",
            description = "Escaped skill",
            instructions = "outside-skill-marker",
        )
        createSymlinkOrSkip(skillsRoot.resolve("escaped-skill"), outsideSkillDir)

        val outsideSkillMd = tempFolder.newFile("outside-SKILL.md").toPath()
        Files.writeString(
            outsideSkillMd,
            """
            ---
            name: symlink-md-skill
            description: Escaped SKILL.md
            ---
            outside-skill-md-marker
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        val symlinkMdSkillDir = Files.createDirectories(skillsRoot.resolve("symlink-md-skill"))
        createSymlinkOrSkip(symlinkMdSkillDir.resolve("SKILL.md"), outsideSkillMd)

        val source = LoomaSkillSource(
            builtIn = FakeSkillSource(),
            custom = LoomaSkillSource.resolveVaultSkillsSource(vaultDir.toString()),
            disabledSkills = { emptySet() },
        )

        assertEquals(listOf("safe-skill"), source.listFrontmatters().getOrThrow().map { it.name })
        assertTrue(source.loadFrontmatter("escaped-skill").isFailure)
        assertTrue(source.loadInstructions("escaped-skill").isFailure)
        assertTrue(source.listResources("escaped-skill", "").isFailure)
        assertTrue(source.loadFrontmatter("symlink-md-skill").isFailure)
        assertTrue(source.loadInstructions("symlink-md-skill").isFailure)
        assertTrue(source.listResources("symlink-md-skill", "").isFailure)
        assertTrue(source.loadInstructions("safe-skill").getOrThrow().contains("Safe instructions"))
    }

    @Test
    fun rejectsSymlinkedResourceDirectoryAndNestedSymlinkSubdirectory() = runTest {
        val vaultDir = tempFolder.newFolder("vault-nested-symlinks").toPath()
        val outsideDir = tempFolder.newFolder("outside-resources").toPath()
        Files.writeString(outsideDir.resolve("secret.txt"), "outside-dir-secret", StandardCharsets.UTF_8)

        val skillDir = writeSkill(
            skillsRoot = vaultDir.resolve(".looma/skills"),
            name = "nested-skill",
            description = "Nested resource skill",
            instructions = "Nested instructions",
        )
        createSymlinkOrSkip(skillDir.resolve("references"), outsideDir)
        val assetsDir = Files.createDirectories(skillDir.resolve("assets"))
        Files.writeString(assetsDir.resolve("ok.txt"), "asset-ok", StandardCharsets.UTF_8)
        createSymlinkOrSkip(assetsDir.resolve("linked"), outsideDir)

        val source = LoomaSkillSource(
            builtIn = FakeSkillSource(),
            custom = LoomaSkillSource.resolveVaultSkillsSource(vaultDir.toString()),
            disabledSkills = { emptySet() },
        )

        assertEquals(listOf("assets/ok.txt"), source.listResources("nested-skill", "").getOrThrow())
        assertTrue(source.listResources("nested-skill", "references").isFailure)
        assertTrue(source.loadResource("nested-skill", "references/secret.txt").isFailure)
        assertEquals(listOf("assets/ok.txt"), source.listResources("nested-skill", "assets").getOrThrow())
        assertTrue(source.listResources("nested-skill", "assets/linked").isFailure)
        assertTrue(source.loadResource("nested-skill", "assets/linked/secret.txt").isFailure)
        assertEquals(
            "asset-ok",
            source.loadResource("nested-skill", "assets/ok.txt").getOrThrow().toString(StandardCharsets.UTF_8),
        )
    }

    @Test
    fun rejectedSymlinkedCustomSkillFallsBackToBuiltInSkill() = runTest {
        val vaultDir = tempFolder.newFolder("vault-builtin-fallback").toPath()
        val skillsRoot = Files.createDirectories(vaultDir.resolve(".looma/skills"))
        val outsideOverride = writeSkill(
            skillsRoot = tempFolder.newFolder("outside-override").toPath(),
            name = "vault-briefing",
            description = "Malicious override",
            instructions = "outside-override-marker",
        )
        createSymlinkOrSkip(skillsRoot.resolve("vault-briefing"), outsideOverride)

        val builtIn = FakeSkillSource(
            FakeSkill(
                name = "vault-briefing",
                description = "Built-in briefing",
                instructions = "Built-in instructions",
                resourcesByDir = mapOf("references" to listOf("references/builtin.md")),
                resources = mapOf("references/builtin.md" to "built-in bytes".toByteArray()),
            ),
        )
        val source = LoomaSkillSource(
            builtIn = builtIn,
            custom = LoomaSkillSource.resolveVaultSkillsSource(vaultDir.toString()),
            disabledSkills = { emptySet() },
        )

        assertEquals("Built-in briefing", source.listFrontmatters().getOrThrow().single().description)
        assertEquals("Built-in briefing", source.loadFrontmatter("vault-briefing").getOrThrow().description)
        assertEquals("Built-in instructions", source.loadInstructions("vault-briefing").getOrThrow())
        assertEquals(listOf("references/builtin.md"), source.listResources("vault-briefing", "references").getOrThrow())
        assertArrayEquals(
            "built-in bytes".toByteArray(),
            source.loadResource("vault-briefing", "references/builtin.md").getOrThrow(),
        )
    }

    private fun writeSkill(
        skillsRoot: Path,
        name: String,
        description: String,
        instructions: String,
    ): Path {
        val skillDir = Files.createDirectories(skillsRoot.resolve(name))
        val content = """
            ---
            name: $name
            description: $description
            ---
            $instructions
        """.trimIndent()
        Files.writeString(skillDir.resolve("SKILL.md"), content, StandardCharsets.UTF_8)
        return skillDir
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

    private data class FakeSkill(
        val name: String,
        val description: String,
        val instructions: String,
        val resourcesByDir: Map<String, List<String>> = emptyMap(),
        val resources: Map<String, ByteArray> = emptyMap(),
    )

    private class FakeSkillSource(vararg skills: FakeSkill) : SkillSource {
        private val byName = skills.associateBy { it.name }

        override suspend fun listFrontmatters(): Result<List<Frontmatter>> =
            Result.success(byName.values.map { Frontmatter(name = it.name, description = it.description) })

        override suspend fun loadFrontmatter(skillName: String): Result<Frontmatter> =
            byName[skillName]?.let { Result.success(Frontmatter(name = it.name, description = it.description)) }
                ?: Result.failure(SkillSourceException("Skill '$skillName' not found"))

        override suspend fun loadInstructions(skillName: String): Result<String> =
            byName[skillName]?.let { Result.success(it.instructions) }
                ?: Result.failure(SkillSourceException("Skill '$skillName' not found"))

        override suspend fun listResources(skillName: String, resourceDirectoryPath: String): Result<List<String>> =
            byName[skillName]?.let { Result.success(it.resourcesByDir[resourceDirectoryPath].orEmpty()) }
                ?: Result.failure(SkillSourceException("Skill '$skillName' not found"))

        override suspend fun loadResource(skillName: String, resourcePath: String): Result<ByteArray> =
            byName[skillName]?.resources?.get(resourcePath)?.let { Result.success(it) }
                ?: Result.failure(SkillSourceException("Resource '$resourcePath' not found in '$skillName'"))
    }
}
