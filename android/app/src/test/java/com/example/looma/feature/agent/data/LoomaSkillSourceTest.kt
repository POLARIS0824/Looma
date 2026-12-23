package com.example.looma.feature.agent.data

import com.example.looma.feature.agent.domain.AgentSkillInfo
import com.google.adk.kt.skills.Frontmatter
import com.google.adk.kt.skills.SkillSource
import com.google.adk.kt.skills.SkillSourceException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LoomaSkillSourceTest {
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
