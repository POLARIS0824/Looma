package com.example.looma.feature.agent.data

import com.example.looma.core.storage.AppPaths
import com.google.adk.kt.skills.Frontmatter
import com.google.adk.kt.skills.SkillSource
import com.google.adk.kt.skills.SkillSourceException
import java.io.InputStream

expect fun createBundledSkillSource(appPaths: AppPaths): SkillSource

class ClasspathSkillSource(
    private val resourcePrefix: String = "skills",
    private val classLoader: ClassLoader? = ClasspathSkillSource::class.java.classLoader,
) : SkillSource {
    private val cachedSkills: Map<String, Pair<Frontmatter, String>> by lazy {
        loadAllSkills()
    }

    override suspend fun listFrontmatters(): Result<List<Frontmatter>> =
        Result.success(cachedSkills.values.map { it.first })

    override suspend fun loadFrontmatter(skillName: String): Result<Frontmatter> =
        cachedSkills[skillName]?.first?.let { Result.success(it) }
            ?: Result.failure(SkillSourceException("Skill '$skillName' not found"))

    override suspend fun loadInstructions(skillName: String): Result<String> =
        cachedSkills[skillName]?.second?.let { Result.success(it) }
            ?: Result.failure(SkillSourceException("Skill '$skillName' not found"))

    override suspend fun listResources(skillName: String, resourceDirectoryPath: String): Result<List<String>> {
        if (skillName !in cachedSkills) {
            return Result.failure(SkillSourceException("Skill '$skillName' not found"))
        }
        return Result.success(emptyList())
    }

    override suspend fun loadResource(skillName: String, resourcePath: String): Result<ByteArray> {
        if (skillName !in cachedSkills) {
            return Result.failure(SkillSourceException("Skill '$skillName' not found"))
        }
        if (resourcePath.isBlank() || resourcePath.startsWith('/') || ".." in resourcePath || '\\' in resourcePath) {
            return Result.failure(SkillSourceException("Resource '$resourcePath' is not allowed"))
        }
        val stream = openResource("$resourcePrefix/$skillName/$resourcePath")
            ?: return Result.failure(SkillSourceException("Resource '$resourcePath' not found"))
        return runCatching { stream.use { it.readBytes() } }
    }

    private fun loadAllSkills(): Map<String, Pair<Frontmatter, String>> {
        val indexStream = openResource("$resourcePrefix/index.txt") ?: return emptyMap()
        val names = indexStream.bufferedReader(Charsets.UTF_8).use { reader ->
            reader.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .distinct()
                .toList()
        }
        val result = linkedMapOf<String, Pair<Frontmatter, String>>()
        for (name in names) {
            val mdStream = openResource("$resourcePrefix/$name/SKILL.md") ?: continue
            val content = mdStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseSkillDocument(name, content)?.let { parsed ->
                result[parsed.first.name] = parsed
            }
        }
        return result
    }

    private fun parseSkillDocument(fallbackName: String, raw: String): Pair<Frontmatter, String>? {
        val normalized = raw.replace("\r\n", "\n")
        val lines = normalized.lines()
        if (lines.firstOrNull()?.trim() != "---") return null
        val endIndex = lines.drop(1).indexOfFirst { it.trim() == "---" }
        if (endIndex < 0) return null
        val frontmatterLines = lines.subList(1, endIndex + 1)
        val body = lines.drop(endIndex + 2).joinToString("\n").trim()
        val fields = linkedMapOf<String, String>()
        var currentKey: String? = null
        val currentValue = StringBuilder()

        fun commitField() {
            val key = currentKey ?: return
            fields[key] = currentValue.toString().trim().unquoteYaml()
            currentKey = null
            currentValue.clear()
        }

        for (line in frontmatterLines) {
            if (line.isBlank()) continue
            val isIndented = line.startsWith(" ") || line.startsWith("\t")
            if (isIndented && currentKey != null) {
                if (currentValue.isNotEmpty()) currentValue.append(' ')
                currentValue.append(line.trim())
            } else {
                val colon = line.indexOf(':')
                if (colon > 0) {
                    commitField()
                    currentKey = line.substring(0, colon).trim()
                    val value = line.substring(colon + 1).trim()
                    if (value != ">" && value != "|") {
                        currentValue.append(value)
                    }
                }
            }
        }
        commitField()

        val name = fields["name"]?.takeIf { it.isNotBlank() } ?: fallbackName
        val description = fields["description"]?.takeIf { it.isNotBlank() } ?: return null
        val frontmatter = Frontmatter(
            name = name,
            description = description,
            license = fields["license"]?.takeIf { it.isNotBlank() },
            compatibility = fields["compatibility"]?.takeIf { it.isNotBlank() },
            allowedTools = fields["allowed-tools"]?.takeIf { it.isNotBlank() },
        )
        return frontmatter to body
    }

    private fun String.unquoteYaml(): String {
        if (length >= 2 && ((startsWith('"') && endsWith('"')) || (startsWith('\'') && endsWith('\'')))) {
            return substring(1, length - 1)
        }
        return this
    }

    private fun openResource(path: String): InputStream? =
        classLoader?.getResourceAsStream(path)
            ?: Thread.currentThread().contextClassLoader?.getResourceAsStream(path)
}
