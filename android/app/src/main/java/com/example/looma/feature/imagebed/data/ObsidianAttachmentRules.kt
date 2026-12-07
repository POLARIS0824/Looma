package com.example.looma.feature.imagebed.data

import com.example.looma.core.model.ImageSource
import com.example.looma.core.model.NotePath
import com.example.looma.core.note.encodeWikiImagePath
import com.example.looma.core.note.hasOtherAttachmentNamed
import com.example.looma.core.note.resolveImageSource
import com.example.looma.feature.imagebed.domain.ImageNaming
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal data class ObsidianAppSettings(
    val attachmentFolderPath: String? = null,
    val newLinkFormat: String? = null,
)

object ObsidianAttachmentRules {
    private const val MAX_OBSIDIAN_APP_JSON_BYTES = 256L * 1024L
    private const val COMPARE_BUFFER_SIZE = 16 * 1024
    private val json = Json { ignoreUnknownKeys = true }

    internal fun readAppSettings(root: File): ObsidianAppSettings {
        val canonicalRoot = runCatching { root.canonicalFile }.getOrElse { root }
        val config = File(canonicalRoot, ".obsidian/app.json")
        if (!config.isFile || Files.isSymbolicLink(config.toPath()) || config.length() > MAX_OBSIDIAN_APP_JSON_BYTES) {
            return ObsidianAppSettings()
        }
        val text = runCatching { config.readText(Charsets.UTF_8) }.getOrNull() ?: return ObsidianAppSettings()
        val obj = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: return ObsidianAppSettings()
        return ObsidianAppSettings(
            attachmentFolderPath = obj["attachmentFolderPath"]?.stringOrNull(),
            newLinkFormat = obj["newLinkFormat"]?.stringOrNull(),
        )
    }

    internal fun resolveAttachmentDirectory(
        root: File,
        notePath: NotePath?,
        appSettings: ObsidianAppSettings = readAppSettings(root),
    ): File {
        val canonicalRoot = runCatching { root.canonicalFile }.getOrElse { return root }
        val raw = appSettings.attachmentFolderPath?.trim()?.replace('\\', '/')
        if (raw.isNullOrEmpty() || raw == "/") return canonicalRoot

        val noteFolder = notePath?.relativePath
            ?.substringBeforeLast('/', missingDelimiterValue = "")
            ?.takeIf { it.isNotEmpty() }
            ?.let { File(canonicalRoot, it) }
            ?: canonicalRoot

        val baseDir: File
        val subpath: String
        when {
            raw == "." || raw == "./" -> {
                baseDir = noteFolder
                subpath = ""
            }
            raw.startsWith("./") -> {
                baseDir = noteFolder
                subpath = raw.removePrefix("./").trim('/')
            }
            else -> {
                baseDir = canonicalRoot
                subpath = raw.trim('/')
            }
        }

        val segments = if (subpath.isEmpty()) emptyList() else subpath.split('/')
        if (segments.any { !isValidFolderSegment(it) }) return canonicalRoot

        var current = baseDir
        if (Files.isSymbolicLink(current.toPath())) return canonicalRoot
        for (segment in segments) {
            current = File(current, segment)
            if (Files.isSymbolicLink(current.toPath())) return canonicalRoot
        }

        val canonicalTarget = runCatching { current.canonicalFile }.getOrElse { return canonicalRoot }
        val rootPath = canonicalRoot.toPath()
        val targetPath = canonicalTarget.toPath()
        if (!targetPath.startsWith(rootPath)) return canonicalRoot
        if (targetPath != rootPath) {
            val relative = rootPath.relativize(targetPath)
            if ((0 until relative.nameCount).any { relative.getName(it).toString().startsWith('.') }) {
                return canonicalRoot
            }
        }
        if (canonicalTarget.exists() && !canonicalTarget.isDirectory) return canonicalRoot
        return canonicalTarget
    }

    fun selectAttachmentFile(
        root: File,
        targetDir: File,
        stem: String,
        extension: String,
        bytes: ByteArray,
    ): Pair<File, Boolean> {
        val canonicalRoot = root.canonicalFile
        val rootPath = canonicalRoot.toPath()
        for (suffixIndex in 0..10_000) {
            val candidateName = if (suffixIndex == 0) "$stem.$extension" else "$stem $suffixIndex.$extension"
            val raw = File(targetDir, candidateName)
            if (Files.isSymbolicLink(raw.toPath())) continue
            val canonical = raw.canonicalFile
            if (!canonical.toPath().startsWith(rootPath)) {
                throw IOException("Attachment target escapes vault root")
            }
            if (!Files.exists(raw.toPath(), NOFOLLOW_LINKS)) {
                return canonical to true
            }
            if (fileEqualsBytes(raw, bytes)) {
                return canonical to false
            }
        }
        throw IOException("Could not allocate attachment file")
    }

    internal fun resolveAttachmentReference(
        root: File,
        notePath: NotePath?,
        attachmentFile: File,
        appSettings: ObsidianAppSettings = readAppSettings(root),
    ): String {
        val canonicalRoot = root.canonicalFile
        val canonicalFile = attachmentFile.canonicalFile
        val noteFile = notePath?.let { File(canonicalRoot, it.relativePath) }
        val probeNoteFile = noteFile ?: File(canonicalRoot, "__probe__.md")
        fun resolvesToTarget(ref: String): Boolean =
            (resolveImageSource(canonicalRoot.path, probeNoteFile.path, ref) as? ImageSource.Local)?.path == canonicalFile.path

        val bare = encodeWikiImagePath(canonicalFile.name)
        val vaultRel = encodeWikiImagePath(canonicalFile.relativeTo(canonicalRoot).invariantSeparatorsPath)
        val noteDir = noteFile?.parentFile?.canonicalFile
        val rawNoteRel = noteDir?.let { canonicalFile.relativeTo(it).invariantSeparatorsPath }
        val noteRel = rawNoteRel?.let(::encodeWikiImagePath)
        val explicitNoteRel = rawNoteRel?.let { encodeWikiImagePath(if ('/' !in it && !it.startsWith('.')) "./$it" else it) }
        return when (appSettings.newLinkFormat?.trim()?.lowercase()) {
            "relative" -> when {
                noteRel != null && resolvesToTarget(noteRel) -> noteRel
                explicitNoteRel != null && resolvesToTarget(explicitNoteRel) -> explicitNoteRel
                resolvesToTarget(vaultRel) -> vaultRel
                else -> bare
            }
            "absolute" -> when {
                resolvesToTarget(vaultRel) -> vaultRel
                explicitNoteRel != null && resolvesToTarget(explicitNoteRel) -> explicitNoteRel
                noteRel != null && resolvesToTarget(noteRel) -> noteRel
                else -> vaultRel
            }
            else -> when {
                !hasOtherAttachmentNamed(canonicalRoot, canonicalFile) && resolvesToTarget(bare) -> bare
                resolvesToTarget(vaultRel) -> vaultRel
                noteRel != null && resolvesToTarget(noteRel) -> noteRel
                explicitNoteRel != null && resolvesToTarget(explicitNoteRel) -> explicitNoteRel
                else -> vaultRel
            }
        }
    }

    private fun fileEqualsBytes(file: File, expected: ByteArray): Boolean {
        if (!file.isFile || file.length() != expected.size.toLong()) return false
        return runCatching {
            file.inputStream().use { input ->
                val buffer = ByteArray(COMPARE_BUFFER_SIZE)
                var offset = 0
                while (offset < expected.size) {
                    val read = input.read(buffer, 0, minOf(buffer.size, expected.size - offset))
                    if (read <= 0) return@use false
                    for (i in 0 until read) {
                        if (buffer[i] != expected[offset + i]) return@use false
                    }
                    offset += read
                }
                input.read() == -1
            }
        }.getOrDefault(false)
    }

    private fun isValidFolderSegment(segment: String): Boolean =
        segment.isNotEmpty() &&
            segment != "." &&
            segment != ".." &&
            !segment.startsWith('.') &&
            segment.length <= ImageNaming.MAX_SEGMENT_LENGTH &&
            segment.none { it in ImageNaming.FORBIDDEN_CHARS || it.isISOControl() }

    private fun JsonElement.stringOrNull(): String? =
        (this as? JsonPrimitive)?.takeIf { it.isString }?.content
}
