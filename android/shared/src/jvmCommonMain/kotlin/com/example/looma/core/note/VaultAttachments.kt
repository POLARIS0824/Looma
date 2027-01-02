package com.example.looma.core.note

import com.example.looma.core.model.ImageSource
import com.example.looma.core.model.splitImageSize
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.TreeMap
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private val LOCAL_IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")
private val ATTACHMENT_INDEX_TTL = 30.seconds

fun resolveImageSource(
    vaultRoot: String,
    noteFile: String,
    reference: String?,
    refreshAttachments: Boolean = false,
): ImageSource? {
    val (target, size) = splitImageSize(reference ?: return null)
    val raw = target.trim().removeSurrounding("<", ">").takeIf { it.isNotBlank() } ?: return null
    if (raw.startsWith("https://", ignoreCase = true)) return ImageSource.Remote(raw, size)
    if (raw.startsWith("http://", ignoreCase = true)) return null
    val src = runCatching {
        URLDecoder.decode(raw.substringBefore('#').replace("+", "%2B"), "UTF-8")
    }.getOrNull()?.replace('\\', '/')?.takeIf { it.isNotBlank() } ?: return null
    if (src.startsWith('/') || ':' in src || '\u0000' in src) return null

    return runCatching {
        val root = File(vaultRoot).canonicalFile
        val rootPath = root.toPath()
        fun local(candidate: File): ImageSource.Local? = runCatching {
            val canonical = candidate.canonicalFile
            val path = canonical.toPath()
            if (!path.startsWith(rootPath) || path == rootPath || !canonical.isFile) return@runCatching null
            if (canonical.extension.lowercase() !in LOCAL_IMAGE_EXTENSIONS) return@runCatching null
            val relative = rootPath.relativize(path)
            if (relative.nameCount > 1) {
                val topSegment = relative.getName(0).toString()
                if (topSegment.equals(".looma", ignoreCase = true) || topSegment.equals(".trash", ignoreCase = true)) {
                    return@runCatching null
                }
            }
            ImageSource.Local(canonical.absolutePath, size)
        }.getOrNull()
        val direct = listOf(File(File(noteFile).parentFile, src), File(root, src))
            .firstNotNullOfOrNull(::local)
        if (direct != null || '/' in src || File(src).extension.lowercase() !in LOCAL_IMAGE_EXTENSIONS) {
            return@runCatching direct
        }
        attachmentIndex(root).find(src, refreshAttachments)
            .sortedWith(compareBy({ it.name != src }, { it.relativeTo(root).invariantSeparatorsPath }))
            .firstNotNullOfOrNull(::local)
    }.getOrNull()
}

fun resolveCover(root: File, noteFile: File, references: List<String>): String? =
    references.firstNotNullOfOrNull { reference ->
        (resolveImageSource(root.absolutePath, noteFile.absolutePath, reference) as? ImageSource.Local)?.path
    }

internal fun invalidateAttachmentIndex(vaultRoot: File) {
    val root = runCatching { vaultRoot.canonicalFile }.getOrElse { vaultRoot }
    synchronized(attachmentIndexes) {
        attachmentIndexes.remove(root)
    }
}

internal fun recordAttachment(vaultRoot: File, file: File) {
    val root = runCatching { vaultRoot.canonicalFile }.getOrElse { return }
    val index = synchronized(attachmentIndexes) {
        attachmentIndexes[root]
    } ?: return
    val canonicalFile = runCatching { file.canonicalFile }.getOrElse { return }
    index.record(canonicalFile)
}

fun encodeWikiImagePath(path: String): String = path.replace("%", "%25")
    .replace("#", "%23").replace("|", "%7C").replace("[", "%5B").replace("]", "%5D")
    .replace("\r", "%0D").replace("\n", "%0A")

fun hasOtherAttachmentNamed(vaultRoot: File, targetFile: File, refresh: Boolean = false): Boolean {
    val root = runCatching { vaultRoot.canonicalFile }.getOrElse { return false }
    val canonicalTarget = runCatching { targetFile.canonicalFile }.getOrElse { return false }
    return attachmentIndex(root).find(canonicalTarget.name, refresh).any { candidate ->
        runCatching { candidate.canonicalFile }.getOrNull() != canonicalTarget
    }
}

private val attachmentIndexes = LinkedHashMap<File, AttachmentIndex>(4, 0.75f, true)

private fun attachmentIndex(root: File): AttachmentIndex = synchronized(attachmentIndexes) {
    attachmentIndexes.getOrPut(root) { AttachmentIndex(root) }.also {
        if (attachmentIndexes.size > 4) attachmentIndexes.remove(attachmentIndexes.keys.first())
    }
}

private class AttachmentIndex(private val root: File) {
    private var filesByName: MutableMap<String, List<File>> = TreeMap(String.CASE_INSENSITIVE_ORDER)
    private var scannedAt: TimeMark? = null

    @Synchronized
    fun find(name: String, refresh: Boolean): List<File> {
        if (refresh || scannedAt?.elapsedNow()?.let { it < ATTACHMENT_INDEX_TTL } != true) {
            filesByName = scan()
            scannedAt = TimeSource.Monotonic.markNow()
        }
        return filesByName[name].orEmpty()
    }

    @Synchronized
    fun record(canonicalFile: File) {
        val mark = scannedAt ?: return
        if (mark.elapsedNow() >= ATTACHMENT_INDEX_TTL) return
        if (!canonicalFile.isFile) return
        if (canonicalFile.extension.lowercase() !in LOCAL_IMAGE_EXTENSIONS) return
        val rootPath = root.toPath()
        val filePath = canonicalFile.toPath()
        if (!filePath.startsWith(rootPath) || filePath == rootPath) return
        val relative = rootPath.relativize(filePath)
        for (i in 0 until relative.nameCount - 1) {
            if (relative.getName(i).toString().startsWith('.')) return
        }
        val key = canonicalFile.name
        val existing = filesByName[key].orEmpty()
        if (existing.any { runCatching { it.canonicalFile }.getOrNull() == canonicalFile }) return
        filesByName[key] = existing + canonicalFile
    }

    private fun scan(): MutableMap<String, List<File>> {
        val collected = TreeMap<String, MutableList<File>>(String.CASE_INSENSITIVE_ORDER)
        val rootPath = root.toPath()
        Files.walkFileTree(rootPath, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult =
                if (dir != rootPath && dir.fileName.toString().startsWith('.')) {
                    FileVisitResult.SKIP_SUBTREE
                } else {
                    FileVisitResult.CONTINUE
                }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                val candidate = file.toFile()
                if (candidate.extension.lowercase() in LOCAL_IMAGE_EXTENSIONS) {
                    collected.getOrPut(candidate.name) { mutableListOf() }.add(candidate)
                }
                return FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult =
                FileVisitResult.CONTINUE
        })
        val snapshot = TreeMap<String, List<File>>(String.CASE_INSENSITIVE_ORDER)
        collected.forEach { (name, files) -> snapshot[name] = files.toList() }
        return snapshot
    }
}
