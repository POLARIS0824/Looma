package com.example.looma.feature.agent.data

import com.example.looma.core.storage.AppPaths
import com.example.looma.feature.agent.domain.AgentSkillInfo
import com.google.adk.kt.skills.Frontmatter
import com.google.adk.kt.skills.NewFileSystemSource
import com.google.adk.kt.skills.SkillSource
import com.google.adk.kt.skills.SkillSourceException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.Paths

class LoomaSkillSource(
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
        private const val VAULT_METADATA_DIR = ".looma"
        private const val VAULT_SKILLS_DIR = "skills"
        private const val SKILL_FILE_NAME = "SKILL.md"

        fun forVault(
            builtIn: SkillSource,
            vaultRootPath: String?,
            disabledSkills: () -> Set<String>,
        ): LoomaSkillSource {
            val custom = resolveVaultSkillsSource(vaultRootPath)
            return LoomaSkillSource(builtIn = builtIn, custom = custom, disabledSkills = disabledSkills)
        }

        fun forVault(
            appPaths: AppPaths,
            vaultRootPath: String?,
            disabledSkills: () -> Set<String>,
        ): LoomaSkillSource = forVault(
            builtIn = createBundledSkillSource(appPaths),
            vaultRootPath = vaultRootPath,
            disabledSkills = disabledSkills,
        )

        fun resolveVaultSkillsSource(vaultRootPath: String?): SkillSource? {
            if (vaultRootPath.isNullOrBlank()) return null
            val vaultRoot = runCatching { Paths.get(vaultRootPath).toRealPath() }.getOrNull() ?: return null
            val skillsRoot = resolveConfinedSkillsRoot(vaultRoot) ?: return null
            return VaultConfinedSkillSource(
                vaultRoot = vaultRoot,
                skillsRoot = skillsRoot,
                delegate = NewFileSystemSource(skillsRoot.toString()),
            )
        }

        private fun resolveConfinedSkillsRoot(vaultRoot: Path): Path? = runCatching {
            if (!Files.isDirectory(vaultRoot, NOFOLLOW_LINKS)) return@runCatching null
            val loomaDir = vaultRoot.resolve(VAULT_METADATA_DIR)
            if (Files.isSymbolicLink(loomaDir) || !Files.isDirectory(loomaDir, NOFOLLOW_LINKS)) {
                return@runCatching null
            }
            val loomaReal = loomaDir.toRealPath()
            if (!loomaReal.startsWith(vaultRoot)) return@runCatching null

            val skillsDir = loomaReal.resolve(VAULT_SKILLS_DIR)
            if (Files.isSymbolicLink(skillsDir) || !Files.isDirectory(skillsDir, NOFOLLOW_LINKS)) {
                return@runCatching null
            }
            val skillsReal = skillsDir.toRealPath()
            if (!skillsReal.startsWith(vaultRoot)) return@runCatching null
            skillsReal
        }.getOrNull()
    }

    internal class VaultConfinedSkillSource(
        private val vaultRoot: Path,
        private val skillsRoot: Path,
        private val delegate: SkillSource,
    ) : SkillSource {
        override suspend fun listFrontmatters(): Result<List<Frontmatter>> {
            val validatedRoot = validateRoot()
                ?: return Result.failure(SkillSourceException("Vault skills directory is unavailable"))
            val skillNames = runCatching {
                Files.newDirectoryStream(validatedRoot).use { entries ->
                    entries.mapNotNull { it.fileName?.toString() }
                        .sorted()
                        .filter { validateSkillDir(validatedRoot, it) != null }
                }
            }.getOrElse { error ->
                return Result.failure(SkillSourceException("Failed to list vault skills", error))
            }
            val frontmatters = skillNames.mapNotNull { name ->
                delegate.loadFrontmatter(name).getOrNull()
            }
            return Result.success(frontmatters)
        }

        override suspend fun loadFrontmatter(skillName: String): Result<Frontmatter> {
            val validatedRoot = validateRoot()
                ?: return Result.failure(SkillSourceException("Vault skills directory is unavailable"))
            if (validateSkillDir(validatedRoot, skillName) == null) {
                return Result.failure(SkillSourceException("Skill '$skillName' is not available in vault"))
            }
            return delegate.loadFrontmatter(skillName)
        }

        override suspend fun loadInstructions(skillName: String): Result<String> {
            val validatedRoot = validateRoot()
                ?: return Result.failure(SkillSourceException("Vault skills directory is unavailable"))
            if (validateSkillDir(validatedRoot, skillName) == null) {
                return Result.failure(SkillSourceException("Skill '$skillName' is not available in vault"))
            }
            return delegate.loadInstructions(skillName)
        }

        override suspend fun listResources(skillName: String, resourceDirectoryPath: String): Result<List<String>> {
            val validatedRoot = validateRoot()
                ?: return Result.failure(SkillSourceException("Vault skills directory is unavailable"))
            val skillDir = validateSkillDir(validatedRoot, skillName)
                ?: return Result.failure(SkillSourceException("Skill '$skillName' is not available in vault"))

            if (resourceDirectoryPath.isEmpty()) {
                val resources = mutableListOf<String>()
                for (dir in SkillSource.VALID_RESOURCE_DIRS) {
                    val candidateDir = validateRelativePath(skillDir, dir, expectDirectory = true) ?: continue
                    if (!candidateDir.realPath.startsWith(skillDir)) continue
                    val listed = delegate.listResources(skillName, candidateDir.canonicalPath).getOrElse { continue }
                    listed.mapNotNullTo(resources) { validatedResourcePath(skillDir, it) }
                }
                return Result.success(resources)
            }

            val validatedDir = validateRelativePath(skillDir, resourceDirectoryPath, expectDirectory = true)
                ?: return Result.failure(
                    SkillSourceException("Resource directory '$resourceDirectoryPath' is not allowed"),
                )
            return delegate.listResources(skillName, validatedDir.canonicalPath).map { paths ->
                paths.mapNotNull { validatedResourcePath(skillDir, it) }
            }
        }

        override suspend fun loadResource(skillName: String, resourcePath: String): Result<ByteArray> {
            val validatedRoot = validateRoot()
                ?: return Result.failure(SkillSourceException("Vault skills directory is unavailable"))
            val skillDir = validateSkillDir(validatedRoot, skillName)
                ?: return Result.failure(SkillSourceException("Skill '$skillName' is not available in vault"))
            val canonicalPath = validatedResourcePath(skillDir, resourcePath)
                ?: return Result.failure(SkillSourceException("Resource '$resourcePath' is not allowed"))
            return delegate.loadResource(skillName, canonicalPath)
        }

        private fun validateRoot(): Path? {
            val currentRoot = resolveConfinedSkillsRoot(vaultRoot) ?: return null
            return currentRoot.takeIf { it == skillsRoot }
        }

        private fun validateSkillDir(validatedRoot: Path, skillName: String): Path? {
            if (!isSafeSegment(skillName)) return null
            return runCatching {
                val skillDir = validatedRoot.resolve(skillName)
                if (Files.isSymbolicLink(skillDir) || !Files.isDirectory(skillDir, NOFOLLOW_LINKS)) {
                    return@runCatching null
                }
                val skillReal = skillDir.toRealPath()
                if (skillReal.parent != validatedRoot || !skillReal.startsWith(validatedRoot)) {
                    return@runCatching null
                }
                val skillMd = skillReal.resolve(SKILL_FILE_NAME)
                if (Files.isSymbolicLink(skillMd) || !Files.isRegularFile(skillMd, NOFOLLOW_LINKS)) {
                    return@runCatching null
                }
                val skillMdReal = skillMd.toRealPath()
                if (!skillMdReal.startsWith(skillReal)) return@runCatching null
                skillReal
            }.getOrNull()
        }

        private fun validatedResourcePath(skillDir: Path, resourcePath: String): String? =
            validateRelativePath(skillDir, resourcePath, expectDirectory = false)?.canonicalPath

        private fun normalizeRelativePath(
            relativePath: String,
            expectDirectory: Boolean,
        ): String? {
            if (relativePath.isEmpty() || '\u0000' in relativePath) return null
            if (relativePath.startsWith('/') || relativePath.startsWith('\\')) return null
            if (hasWindowsDrivePrefix(relativePath)) return null
            val unified = relativePath.replace('\\', '/')
            val normalizedInput = if (expectDirectory && unified.endsWith('/')) {
                unified.dropLast(1)
            } else {
                unified
            }
            if (normalizedInput.isEmpty() || normalizedInput.endsWith('/')) return null
            val segments = normalizedInput.split('/')
            if (segments.any { !isSafeSegment(it) }) return null
            return normalizedInput
        }

        private fun hasWindowsDrivePrefix(path: String): Boolean =
            path.length >= 2 && path[0].isLetter() && path[1] == ':'

        private fun validateRelativePath(
            baseDir: Path,
            relativePath: String,
            expectDirectory: Boolean,
        ): ValidatedRelativePath? {
            val canonicalPath = normalizeRelativePath(relativePath, expectDirectory) ?: return null
            val segments = canonicalPath.split('/')

            val realPath = runCatching {
                var current = baseDir
                for (segment in segments) {
                    current = current.resolve(segment)
                    if (Files.isSymbolicLink(current)) return@runCatching null
                }
                val validType = if (expectDirectory) {
                    Files.isDirectory(current, NOFOLLOW_LINKS)
                } else {
                    Files.isRegularFile(current, NOFOLLOW_LINKS)
                }
                if (!validType) return@runCatching null
                val real = current.toRealPath()
                if (!real.startsWith(baseDir) || real == baseDir) return@runCatching null
                real
            }.getOrNull() ?: return null
            return ValidatedRelativePath(canonicalPath = canonicalPath, realPath = realPath)
        }

        private fun isSafeSegment(segment: String): Boolean =
            segment.isNotBlank() &&
                segment != "." &&
                segment != ".." &&
                '/' !in segment &&
                '\\' !in segment &&
                '\u0000' !in segment

        private data class ValidatedRelativePath(
            val canonicalPath: String,
            val realPath: Path,
        )
    }
}
