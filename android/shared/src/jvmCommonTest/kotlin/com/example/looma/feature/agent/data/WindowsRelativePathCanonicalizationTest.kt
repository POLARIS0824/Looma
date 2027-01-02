package com.example.looma.feature.agent.data

import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.LinkHint
import com.example.looma.core.note.NoteChange
import com.example.looma.core.note.NoteIndexPort
import com.example.looma.core.note.NoteStore
import com.example.looma.core.vault.VaultProvider
import com.example.looma.feature.agent.domain.AgentToolNames
import com.example.looma.feature.search.api.NoteSearch
import com.example.looma.feature.search.api.NoteSearchOutcome
import com.example.looma.feature.search.api.NoteSearchUnavailable
import com.google.adk.kt.agents.BaseAgent
import com.google.adk.kt.agents.InvocationContext
import com.google.adk.kt.agents.RunConfig
import com.google.adk.kt.events.Event
import com.google.adk.kt.sessions.Session
import com.google.adk.kt.sessions.SessionKey
import com.google.adk.kt.skills.Frontmatter
import com.google.adk.kt.skills.SkillSource
import com.google.adk.kt.skills.SkillSourceException
import com.google.adk.kt.tools.ToolContext
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WindowsRelativePathCanonicalizationTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun vaultConfinedSkillSourceAcceptsWindowsRelativePathsAndRejectsUnsafePaths() = runTest {
        val vaultDir = tempFolder.newFolder("vault-skill-win-paths").toPath()
        val skillDir = writeSkill(vaultDir.resolve(".looma/skills"), "demo-skill")
        val refsDir = Files.createDirectories(skillDir.resolve("references"))
        Files.writeString(refsDir.resolve("guide.md"), "guide-content", StandardCharsets.UTF_8)

        val source = requireNotNull(LoomaSkillSource.resolveVaultSkillsSource(vaultDir.toString()))

        assertEquals(
            "guide-content",
            source.loadResource("demo-skill", "references\\guide.md")
                .getOrThrow()
                .toString(StandardCharsets.UTF_8),
        )
        assertEquals(
            listOf("references/guide.md"),
            source.listResources("demo-skill", "references\\").getOrThrow(),
        )

        val rejectedPaths = listOf(
            "..\\secret.md",
            "references\\..\\secret.md",
            "C:\\secret.md",
            "C:secret.md",
            "\\\\server\\share\\a.md",
            "\\references\\guide.md",
            "/references/guide.md",
            "references\\\\guide.md",
            "references\\.\\guide.md",
            "references\\guide.md\u0000",
        )
        for (badPath in rejectedPaths) {
            assertTrue("Expected loadResource to reject $badPath", source.loadResource("demo-skill", badPath).isFailure)
        }
    }

    @Test
    fun vaultConfinedSkillSourceCanonicalizesWindowsPathsFromDelegate() = runTest {
        val vaultDir = tempFolder.newFolder("vault-skill-delegate").toPath().toRealPath()
        val skillsRoot = Files.createDirectories(vaultDir.resolve(".looma/skills")).toRealPath()
        val skillDir = writeSkill(skillsRoot, "demo-skill")
        val refsDir = Files.createDirectories(skillDir.resolve("references"))
        Files.writeString(refsDir.resolve("guide.md"), "windows-delegate-guide", StandardCharsets.UTF_8)

        val requestedDirs = mutableListOf<String>()
        val requestedResources = mutableListOf<String>()
        val delegate = object : SkillSource {
            override suspend fun listFrontmatters(): Result<List<Frontmatter>> =
                Result.success(listOf(Frontmatter(name = "demo-skill", description = "Demo")))

            override suspend fun loadFrontmatter(skillName: String): Result<Frontmatter> =
                Result.success(Frontmatter(name = skillName, description = "Demo"))

            override suspend fun loadInstructions(skillName: String): Result<String> =
                Result.success("Instructions")

            override suspend fun listResources(skillName: String, resourceDirectoryPath: String): Result<List<String>> {
                requestedDirs += resourceDirectoryPath
                return Result.success(
                    listOf(
                        "references\\guide.md",
                        "..\\secret.md",
                        "C:\\secret.md",
                        "\\\\server\\share\\a.md",
                    ),
                )
            }

            override suspend fun loadResource(skillName: String, resourcePath: String): Result<ByteArray> {
                requestedResources += resourcePath
                if (resourcePath == "references/guide.md") {
                    return Result.success("windows-delegate-guide".toByteArray(StandardCharsets.UTF_8))
                }
                return Result.failure(SkillSourceException("Unexpected path: $resourcePath"))
            }
        }

        val confined = LoomaSkillSource.VaultConfinedSkillSource(
            vaultRoot = vaultDir,
            skillsRoot = skillsRoot,
            delegate = delegate,
        )

        assertEquals(
            listOf("references/guide.md"),
            confined.listResources("demo-skill", "references\\").getOrThrow(),
        )
        assertEquals(listOf("references"), requestedDirs)
        assertEquals(
            listOf("references/guide.md"),
            confined.listResources("demo-skill", "").getOrThrow(),
        )
        assertEquals(
            "windows-delegate-guide",
            confined.loadResource("demo-skill", "references\\guide.md")
                .getOrThrow()
                .toString(StandardCharsets.UTF_8),
        )
        assertEquals(listOf("references/guide.md"), requestedResources)
    }

    @Test
    fun vaultConfinedSkillSourceRejectsSymlinkedTargetWithWindowsSeparators() = runTest {
        val vaultDir = tempFolder.newFolder("vault-skill-win-symlink").toPath()
        val outsideSecret = tempFolder.newFile("outside-secret.md").toPath()
        Files.writeString(outsideSecret, "outside-secret", StandardCharsets.UTF_8)

        val skillDir = writeSkill(vaultDir.resolve(".looma/skills"), "demo-skill")
        val refsDir = Files.createDirectories(skillDir.resolve("references"))
        Files.writeString(refsDir.resolve("guide.md"), "safe-guide", StandardCharsets.UTF_8)
        createSymlinkOrSkip(refsDir.resolve("linked.md"), outsideSecret)

        val source = requireNotNull(LoomaSkillSource.resolveVaultSkillsSource(vaultDir.toString()))

        assertEquals(listOf("references/guide.md"), source.listResources("demo-skill", "").getOrThrow())
        assertTrue(source.loadResource("demo-skill", "references\\linked.md").isFailure)
        assertEquals(
            "safe-guide",
            source.loadResource("demo-skill", "references\\guide.md")
                .getOrThrow()
                .toString(StandardCharsets.UTF_8),
        )
    }

    @Test
    fun readNoteToolNormalizesWindowsRelativePathAndRejectsUnsafePaths() = runTest {
        val vaultDir = tempFolder.newFolder("vault-read-note-win")
        val folder = File(vaultDir, "folder").apply { mkdirs() }
        File(folder, "note.md").writeText("# Folder Note\nBody with #desktop tag.")

        val vault = Vault(id = VaultId("vault-1"), rootPath = vaultDir.absolutePath)
        val vaults = object : VaultProvider {
            override suspend fun requireCurrentVault(): Vault = vault
        }
        val notes = NoteStore(
            vaults = vaults,
            index = object : NoteIndexPort {
                override suspend fun apply(change: NoteChange) = Unit
                override suspend fun linkHints(vaultId: VaultId): Map<NotePath, LinkHint> = emptyMap()
            },
        )
        val search = object : NoteSearch {
            override suspend fun keyword(query: String, limit: Int): NoteSearchOutcome =
                NoteSearchOutcome.Unavailable(NoteSearchUnavailable.INDEX_MISSING)

            override suspend fun semantic(query: String, limit: Int): NoteSearchOutcome =
                NoteSearchOutcome.Unavailable(NoteSearchUnavailable.INDEX_MISSING)
        }
        val readTool = loomaAgentTools(
            vaultId = vault.id,
            notes = notes,
            vaults = vaults,
            search = search,
        ).first { it.name == AgentToolNames.READ_NOTE }
        val toolContext = dummyToolContext(vault)

        val valid = readTool.run(toolContext, mapOf("path" to "folder\\note.md")) as Map<*, *>
        assertEquals("folder/note.md", valid["path"])
        assertEquals("Folder Note", valid["title"])
        assertEquals(listOf("desktop"), valid["tags"])
        assertTrue((valid["content"] as String).contains("Body with #desktop tag."))
        assertEquals(false, valid["truncated"])

        val rejectedPaths = listOf(
            "..\\secret.md",
            "folder\\..\\secret.md",
            "C:\\secret.md",
            "C:secret.md",
            "\\\\server\\share\\note.md",
            "\\folder\\note.md",
            "/folder/note.md",
            "folder\\\\note.md",
            "folder\\.\\note.md",
            "folder\\note.md\u0000",
            "folder\\note.md\\",
        )
        for (badPath in rejectedPaths) {
            val result = readTool.run(toolContext, mapOf("path" to badPath)) as Map<*, *>
            assertEquals("Expected invalid_path for $badPath", "invalid_path", result["error"])
        }
    }

    private fun writeSkill(skillsRoot: Path, name: String): Path {
        val skillDir = Files.createDirectories(skillsRoot.resolve(name))
        val content = """
            ---
            name: $name
            description: Demo skill
            ---
            Demo instructions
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

    private fun dummyToolContext(vault: Vault): ToolContext = ToolContext(
        InvocationContext(
            session = Session(SessionKey("looma_test", vault.id.value, "test-turn")),
            runConfig = RunConfig(),
            agent = object : BaseAgent("test_agent", "test") {
                override fun runAsyncImpl(context: InvocationContext): Flow<Event> = emptyFlow()
            },
        ),
    )
}
