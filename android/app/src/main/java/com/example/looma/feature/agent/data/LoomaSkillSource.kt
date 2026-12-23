package com.example.looma.feature.agent.data

import android.content.Context
import com.example.looma.feature.agent.domain.AgentSkillInfo
import com.google.adk.kt.skills.AssetSkillSource
import com.google.adk.kt.skills.Frontmatter
import com.google.adk.kt.skills.NewFileSystemSource
import com.google.adk.kt.skills.SkillSource
import com.google.adk.kt.skills.SkillSourceException
import java.io.File

internal class LoomaSkillSource(
    private val builtIn: SkillSource,
    private val custom: SkillSource?,
    private val disabledSkills: () -> Set<String>,
) : SkillSource {
    suspend fun listAllSummaries(): List<AgentSkillInfo> {
        val disabled = disabledSkills()
        val builtInList = builtIn.listFrontmatters().getOrDefault(emptyList())
        val customList = custom?.listFrontmatters()?.getOrDefault(emptyList()).orEmpty()
        val merged = linkedMapOf<String, AgentSkillInfo>()
        builtInList.forEach { fm ->
            merged[fm.name] = AgentSkillInfo(
                name = fm.name,
                description = fm.description,
                isBuiltIn = true,
                enabled = fm.name !in disabled,
            )
        }
        customList.forEach { fm ->
            merged[fm.name] = AgentSkillInfo(
                name = fm.name,
                description = fm.description,
                isBuiltIn = false,
                enabled = fm.name !in disabled,
            )
        }
        return merged.values.sortedWith(compareBy<AgentSkillInfo>({ !it.isBuiltIn }, { it.name }))
    }

    suspend fun enabledSkillNames(): List<String> =
        listAllSummaries().filter { it.enabled }.map { it.name }.sorted()

    override suspend fun listFrontmatters(): Result<List<Frontmatter>> {
        val disabled = disabledSkills()
        val merged = linkedMapOf<String, Frontmatter>()
        builtIn.listFrontmatters().getOrDefault(emptyList()).forEach { fm ->
            if (fm.name !in disabled) merged[fm.name] = fm
        }
        custom?.listFrontmatters()?.getOrDefault(emptyList()).orEmpty().forEach { fm ->
            if (fm.name !in disabled) merged[fm.name] = fm
        }
        return Result.success(merged.values.toList())
    }

    override suspend fun loadFrontmatter(skillName: String): Result<Frontmatter> {
        if (skillName in disabledSkills()) return Result.failure(SkillSourceException("Skill '$skillName' is disabled"))
        custom?.loadFrontmatter(skillName)?.takeIf { it.isSuccess }?.let { return it }
        return builtIn.loadFrontmatter(skillName)
    }

    override suspend fun loadInstructions(skillName: String): Result<String> {
        if (skillName in disabledSkills()) return Result.failure(SkillSourceException("Skill '$skillName' is disabled"))
        custom?.loadInstructions(skillName)?.takeIf { it.isSuccess }?.let { return it }
        return builtIn.loadInstructions(skillName)
    }

    override suspend fun listResources(skillName: String, resourceDirectoryPath: String): Result<List<String>> {
        if (skillName in disabledSkills()) return Result.failure(SkillSourceException("Skill '$skillName' is disabled"))
        if (custom?.loadFrontmatter(skillName)?.isSuccess == true) {
            return custom.listResources(skillName, resourceDirectoryPath)
        }
        return builtIn.listResources(skillName, resourceDirectoryPath)
    }

    override suspend fun loadResource(skillName: String, resourcePath: String): Result<ByteArray> {
        if (skillName in disabledSkills()) return Result.failure(SkillSourceException("Skill '$skillName' is disabled"))
        if (custom?.loadFrontmatter(skillName)?.isSuccess == true) {
            return custom.loadResource(skillName, resourcePath)
        }
        return builtIn.loadResource(skillName, resourcePath)
    }

    companion object {
        private const val BUILT_IN_ASSETS_DIR = "skills"
        private const val VAULT_SKILLS_RELATIVE_DIR = ".looma/skills"

        fun forVault(
            context: Context,
            vaultRootPath: String?,
            disabledSkills: () -> Set<String>,
        ): LoomaSkillSource {
            val builtIn = AssetSkillSource.fromContext(context.applicationContext, BUILT_IN_ASSETS_DIR)
            val customDir = vaultRootPath?.let { File(it, VAULT_SKILLS_RELATIVE_DIR) }
            val custom = customDir?.takeIf { it.isDirectory }?.let { NewFileSystemSource(it.absolutePath) }
            return LoomaSkillSource(builtIn = builtIn, custom = custom, disabledSkills = disabledSkills)
        }
    }
}
