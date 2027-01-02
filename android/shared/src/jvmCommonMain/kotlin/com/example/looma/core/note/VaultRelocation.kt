package com.example.looma.core.note

import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.ImageSource
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.Vault
import com.example.looma.core.model.removeMarkdownSuffix
import com.example.looma.core.model.wiki.LocalNoteLink
import com.example.looma.core.model.wiki.WikiGraph
import com.example.looma.core.model.wiki.WikiNote
import com.example.looma.core.markdown.MarkdownIndex
import com.example.looma.core.markdown.WikiLinks
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardOpenOption.READ
import java.nio.file.attribute.BasicFileAttributes
import java.util.Properties
import java.util.UUID
import org.intellij.markdown.html.entities.EntityConverter

internal data class RelocationChanges(
    val removedNotes: List<NotePath> = emptyList(),
    val changedNotes: List<NotePath> = emptyList(),
) {
    operator fun plus(other: RelocationChanges): RelocationChanges = RelocationChanges(
        removedNotes = removedNotes + other.removedNotes,
        changedNotes = changedNotes + other.changedNotes,
    )
}

internal data class RecoveryReport(
    val changes: RelocationChanges,
    val stalled: StalledRelocation?,
)

internal data class RelocationResult<P>(
    val path: P,
    val linksUpdated: Int,
    val linksFailed: Int,
    val changes: RelocationChanges,
)

internal class VaultRelocation(
    private val vault: Vault,
    private val linkHints: Map<NotePath, LinkHint> = emptyMap(),
    private val recoverBeforeRelocate: Boolean = true,
) {
    private val rules = VaultPathRules(File(vault.rootPath))
    private val root = rules.rootDir
    private val verifiedDirs = HashSet<String>()
    private val verifiedExactDirs = HashSet<String>()

    internal var afterIo: (String) -> Unit = {}
    internal var onFileHash: (String) -> Unit = {}

    fun recoverPending(): RecoveryReport {
        onRecoverPending?.invoke()
        clearPathCaches()
        val directory = safeFile(OPERATIONS)
        if (!exists(directory)) return RecoveryReport(RelocationChanges(), null)
        val entries = children(directory).filter { Files.isDirectory(it.toPath(), NOFOLLOW_LINKS) }
        entries.filter(::isUnpublished).forEach(::sweep)
        val journals = entries
            .filter { JOURNAL_NAME.matches(it.name) && exists(File(it, "intent.properties")) }
            .sortedBy { it.name }
        var changes = RelocationChanges()
        for (journal in journals) {
            try {
                changes += recoverJournal(journal)
            } catch (_: IOException) {
                return RecoveryReport(changes, stalledOf(journal))
            } catch (_: IllegalArgumentException) {
                return RecoveryReport(changes, stalledOf(journal))
            }
        }
        return RecoveryReport(changes, null)
    }

    fun abandon(journalId: String) {
        clearPathCaches()
        if (!JOURNAL_NAME.matches(journalId)) throw VaultFileException(VaultFileFailure.INVALID_PATH)
        val journal = safeFile("$OPERATIONS/$journalId")
        if (!exists(journal)) throw VaultFileException(VaultFileFailure.NOT_FOUND)
        val abandoned = safeFile(ABANDONED_OPERATIONS)
        createDirectories(abandoned)
        val target = File(abandoned, journalId)
        if (exists(target)) conflict(target)
        archiveCaseHop(journal)
        moveAtomicallyWithRetry(journal.toPath(), target.toPath(), replaceExisting = false)
        clearPathCaches()
        journal.parentFile?.let(::syncDirectory)
        syncDirectory(abandoned)
    }

    fun renameNote(id: NoteId, name: String): RelocationResult<NotePath> {
        clearPathCaches()
        val recovered = recoverOrThrow()
        val source = noteFile(id)
        return relocate(source, rules.renameDestination(source, name), recovered, ::NotePath)
    }

    fun moveNote(id: NoteId, target: FolderPath): RelocationResult<NotePath> {
        clearPathCaches()
        val recovered = recoverOrThrow()
        val source = noteFile(id)
        safeFile(target.relativePath, allowRoot = true)
        return relocate(source, rules.moveDestination(source, target), recovered, ::NotePath)
    }

    fun renameFolder(path: FolderPath, name: String): RelocationResult<FolderPath> {
        clearPathCaches()
        val recovered = recoverOrThrow()
        val source = safeFile(path.relativePath)
        return relocate(source, rules.renameFolderDestination(path, name), recovered, ::FolderPath)
    }

    fun moveFolder(path: FolderPath, target: FolderPath): RelocationResult<FolderPath> {
        clearPathCaches()
        val recovered = recoverOrThrow()
        val source = safeFile(path.relativePath)
        safeFile(target.relativePath, allowRoot = true)
        return relocate(source, rules.moveFolderDestination(path, target), recovered, ::FolderPath)
    }

    fun moveNotes(ids: List<NoteId>, target: FolderPath): RelocationResult<Map<NoteId, NotePath>> {
        clearPathCaches()
        val recovered = recoverOrThrow()
        safeFile(target.relativePath, allowRoot = true)
        val reserved = mutableSetOf<String>()
        val files = linkedMapOf<File, File>()
        val moved = linkedMapOf<NoteId, NotePath>()
        for (id in ids.distinct()) {
            val source = try {
                noteFile(id)
            } catch (error: VaultFileException) {
                if (error.failure == VaultFileFailure.NOT_FOUND) continue else throw error
            }
            val destination = rules.moveDestination(source, target, reserved)
            reserved += destination.name.lowercase()
            files[source] = destination
            moved[id] = NotePath(relative(destination))
        }
        val result = relocateFiles(files, recovered)
        return RelocationResult(moved, result.linksUpdated, result.linksFailed, result.changes)
    }

    fun restoreLocations(originals: Map<NoteId, NotePath>): RelocationResult<Int> {
        clearPathCaches()
        val recovered = recoverOrThrow()
        val files = linkedMapOf<File, File>()
        for ((id, original) in originals) {
            validateNotePath(original.relativePath)
            val destination = safeFile(original.relativePath)
            val source = try {
                noteFile(id)
            } catch (error: VaultFileException) {
                if (error.failure == VaultFileFailure.NOT_FOUND) continue else throw error
            }
            if (source != destination && exists(destination)) continue
            files[source] = destination
        }
        val result = relocateFiles(files, recovered)
        return RelocationResult(files.size, result.linksUpdated, result.linksFailed, result.changes)
    }

    private fun archiveCaseHop(journal: File) {
        val journalId = journal.name
        val paths = try {
            val plan = decode(readBytes(File(journal, "intent.properties"), MAX_MANIFEST_BYTES))
            val move = plan.moves.singleOrNull()?.takeIf(::isCaseFoldEquivalent) ?: return
            if (move.members.firstOrNull()?.hash == null) {
                validateVisiblePath(move.source)
            } else {
                validateNotePath(move.source)
            }
            val components = move.source.split('/')
            val destComponents = move.destination.split('/')
            if (components.size > MAX_DEPTH ||
                components.any { it.isBlank() || it == "." || it == ".." } ||
                move.source.any { it == '\\' || it == ':' || it.isISOControl() } ||
                destComponents.size != components.size
            ) {
                return
            }
            val destName = destComponents.last()
            if (destName.isBlank() ||
                destName == "." ||
                destName == ".." ||
                move.destination.any { it == '\\' || it == ':' || it.isISOControl() }
            ) {
                return
            }
            val parent = safeFile(components.dropLast(1).joinToString("/"), allowRoot = true)
            val source = File(parent, components.last())
            val destination = if (sharesParent(move)) File(parent, destName) else null
            val hop = safeFile(relative(caseHopFile(source, journalId)))
            val recovered = File(journal, RECOVERED)
            val original = safeFile(relative(File(recovered, source.name)))
            CaseHopPaths(parent, source, destination, hop, recovered, original)
        } catch (_: IOException) {
            return
        } catch (_: IllegalArgumentException) {
            return
        }
        if (exactExists(paths.hop)) {
            val canRestoreSource = paths.destination != null &&
                !exists(paths.source) &&
                !exists(paths.destination) &&
                !Files.isSymbolicLink(paths.source.toPath()) &&
                !Files.isSymbolicLink(paths.destination.toPath())
            if (canRestoreSource) {
                moveAtomicallyWithRetry(paths.hop.toPath(), paths.source.toPath(), replaceExisting = false)
                paths.parent.takeIf { Files.isDirectory(it.toPath(), NOFOLLOW_LINKS) }?.let(::syncDirectory)
                afterIo("archive-case-hop")
            } else {
                createDirectories(paths.recovered)
                if (exists(paths.original)) conflict(paths.original)
                moveAtomicallyWithRetry(paths.hop.toPath(), paths.original.toPath(), replaceExisting = false)
            }
        }
        if (exists(paths.recovered)) {
            syncDirectory(safeFile(relative(paths.recovered)))
            paths.parent.takeIf { Files.isDirectory(it.toPath(), NOFOLLOW_LINKS) }?.let(::syncDirectory)
            afterIo("archive-case-hop")
        }
    }

    private fun recoverOrThrow(): RelocationChanges {
        if (!recoverBeforeRelocate) return RelocationChanges()
        val report = recoverPending()
        report.stalled?.let { throw RelocationStalledException(it) }
        return report.changes
    }

    private fun isUnpublished(directory: File): Boolean =
        STAGING_NAME.matches(directory.name) ||
            (JOURNAL_NAME.matches(directory.name) && !exists(File(directory, "intent.properties")))

    private fun sweep(directory: File) {
        val files = directory.listFiles() ?: return
        files.filter { SWEEPABLE_FILE.matches(it.name) && Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS) }
            .forEach { it.delete() }
        if (directory.listFiles()?.isEmpty() == true) directory.delete()
    }

    private fun recoverJournal(journal: File): RelocationChanges {
        safeFile(relative(journal))
        val recovered = File(journal, RECOVERED)
        if (exists(recovered)) conflict(recovered)
        val manifest = readBytes(File(journal, "intent.properties"), MAX_MANIFEST_BYTES)
        val plan = decode(manifest).also(::validate)
        val completed = File(journal, "completed")
        if (exists(completed)) {
            if (!readBytes(completed, 64).contentEquals(hash(manifest).toByteArray())) conflict(completed)
            cleanJournal(journal, plan, manifest)
        } else {
            replay(journal, plan, manifest)
        }
        return changesOf(plan)
    }

    private fun stalledOf(journal: File): StalledRelocation {
        val namespace = try {
            decode(readBytes(File(journal, "intent.properties"), MAX_MANIFEST_BYTES)).also(::validate).moves.first()
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
        return StalledRelocation(
            journalId = journal.name,
            sourcePath = namespace?.source.orEmpty(),
            destinationPath = namespace?.destination.orEmpty(),
        )
    }

    private fun changesOf(plan: Plan): RelocationChanges {
        val movedNotes = plan.moves.flatMap { move ->
            move.members.mapNotNull { member ->
                val before = join(move.source, member.path)
                if (member.hash == null || !before.endsWith(".md", true) || member.path.split('/').any { it.startsWith('.') }) {
                    null
                } else {
                    NotePath(before) to NotePath(join(move.destination, member.path))
                }
            }
        }
        return RelocationChanges(
            removedNotes = movedNotes.map { it.first },
            changedNotes = (movedNotes.map { it.second } + plan.writes.map { NotePath(it.path) }).distinct(),
        )
    }

    private fun noteFile(id: NoteId): File {
        if (id.vaultId != vault.id) throw VaultFileException(VaultFileFailure.INVALID_PATH)
        validateNotePath(id.path.relativePath)
        safeFile(id.path.relativePath)
        return rules.noteFile(id.path)
    }

    private fun <P> relocate(
        source: File,
        destination: File,
        recovered: RelocationChanges,
        pathOf: (String) -> P,
    ): RelocationResult<P> {
        val result = relocateFiles(mapOf(source to destination), recovered)
        return RelocationResult(pathOf(relative(destination)), result.linksUpdated, result.linksFailed, result.changes)
    }

    private fun relocateFiles(files: Map<File, File>, recovered: RelocationChanges): RelocationResult<Unit> {
        val moving = files.filter { relative(it.key) != relative(it.value) }
        if (moving.isEmpty()) return RelocationResult(Unit, 0, 0, recovered)
        val destinations = moving.mapKeys { relative(it.key) }.mapValues { relative(it.value) }
        val folder = moving.keys.singleOrNull()?.takeIf { it.isDirectory }?.let(::relative)
        val scannedNotes = scanNotes()
        val notePaths = scannedNotes.map { it.path }
        val paths = notePaths.associateWith { path ->
            destinations[path] ?: if (folder != null && path.startsWith("$folder/")) {
                destinations.getValue(folder) + path.removePrefix(folder)
            } else {
                path
            }
        }
        val staging = createStaging()
        try {
            return stageAndMove(moving, scannedNotes, paths, folder, staging, recovered)
        } finally {
            sweep(staging)
        }
    }

    private fun stageAndMove(
        moving: Map<File, File>,
        scannedNotes: List<ScannedNote>,
        paths: Map<String, String>,
        folder: String?,
        staging: File,
        recovered: RelocationChanges,
    ): RelocationResult<Unit> {
        val folderMove = if (folder == null) null else moving.entries.single()
        val notePaths = paths.keys.toList()
        val scannedByPath = scannedNotes.associateBy { it.path }
        val movedPaths = paths.filter { it.key != it.value }.keys
        val before = graph(notePaths)
        val after = graph(paths.values.toList())
        val writes = mutableListOf<WriteRecord>()
        val stagedAfterBytes = mutableListOf<ByteArray>()
        val precomputedHashes = HashMap<String, String>()
        var linksUpdated = 0
        var linksFailed = 0
        for (path in notePaths) {
            val newPath = paths.getValue(path)
            if (canSkipReferrer(path, newPath, folderMove, scannedByPath, paths, movedPaths, before, after)) {
                continue
            }
            val referrer = readReferrer(path) ?: continue
            val content = referrer.content
            val movedNote = folder == null && path.substringBeforeLast('/', "") != newPath.substringBeforeLast('/', "")
            if ("[[" !in content && "](" !in content && !((movedNote || folderMove != null) && "![" in content)) continue
            val relinked = relink(content, path, newPath, paths, before, after, movedNote, folderMove)
            linksFailed += relinked.failed
            val rewrittenContent = relinked.content ?: continue
            val afterBytes = markdownBytes(rewrittenContent)
            val index = writes.size
            writeDurably(File(staging, "$index.before"), referrer.bytes)
            writeDurably(File(staging, "$index.after"), afterBytes)
            val beforeHash = hash(referrer.bytes)
            writes += WriteRecord(newPath, beforeHash, hash(afterBytes))
            stagedAfterBytes += afterBytes
            precomputedHashes[path] = beforeHash
            linksUpdated += relinked.updated
        }
        val moves = moving.map { (source, dest) -> Move(relative(source), relative(dest), inventory(source, precomputedHashes)) }
        val directories = moving.values.flatMap(::missingParents).distinct()
        val plan = Plan(moves, writes, directories, linksUpdated, linksFailed)
        validate(plan)
        for (move in plan.moves) {
            val source = safeFile(move.source)
            val destination = safeFile(move.destination)
            if (!exactExists(source) || exactExists(destination)) conflict(source)
        }
        val (journal, manifest) = publish(plan, staging)
        try {
            journal.parentFile?.let(::syncDirectory)
            afterIo("intent")
            executeInProcess(journal, plan, manifest, stagedAfterBytes)
        } catch (error: IOException) {
            throw RelocationStalledException(stalledOf(journal), error)
        }
        return RelocationResult(Unit, linksUpdated, linksFailed, recovered + changesOf(plan))
    }

    private fun canSkipReferrer(
        path: String,
        newPath: String,
        folderMove: Map.Entry<File, File>?,
        scannedByPath: Map<String, ScannedNote>,
        paths: Map<String, String>,
        movedPaths: Set<String>,
        before: WikiGraph,
        after: WikiGraph,
    ): Boolean {
        if (path != newPath) return false
        val hint = linkHints[NotePath(path)] ?: return false
        if (hint.fingerprint != scannedByPath[path]?.fingerprint) return false
        if (folderMove != null && hint.hasCover) return false
        for (target in hint.links) {
            if (target in movedPaths) return false
            val original = before.resolve(target, NotePath(path))
            if (original != null) {
                val intended = NoteId(vault.id, NotePath(paths.getValue(original.path.relativePath)))
                if (after.resolve(target, NotePath(newPath)) != intended) return false
            }
        }
        return true
    }

    private fun graph(paths: List<String>) = WikiGraph(
        paths.map { WikiNote(NoteId(vault.id, NotePath(it)), it) },
        emptyMap(),
    )

    private fun relink(
        content: String,
        oldPath: String,
        newPath: String,
        paths: Map<String, String>,
        before: WikiGraph,
        after: WikiGraph,
        movedNote: Boolean,
        folderMove: Map.Entry<File, File>?,
    ): Relinked {
        val bom = if (content.startsWith('\uFEFF')) "\uFEFF" else ""
        val body = content.removePrefix(bom)
        val checkImages = movedNote || folderMove != null
        val extracted = MarkdownIndex.extractLinks(body, includeImages = checkImages)
        val wikiLinks = extracted.wikiLinks
        val images = extracted.wikiImages
        val standardImages = extracted.markdownImages
        val noteLinks = extracted.markdownLinks
        val localDestinations = noteLinks.associateBy { it.range.first }
        val standardOffsets = standardImages.mapTo(hashSetOf()) { it.range.first }
        val imageOffsets = images.mapTo(hashSetOf()) { it.range.first }
        var imageIndex = 0
        val spans = wikiLinks.filter { link ->
            while (imageIndex < images.size && images[imageIndex].range.last < link.range.first) imageIndex++
            imageIndex == images.size || images[imageIndex].range.first > link.range.last
        } + images + standardImages + noteLinks
        var updated = 0
        var failed = 0
        val rewritten = WikiLinks.retarget(body, spans) { span ->
            val target = span.target
            if (localDestinations[span.range.first] === span) {
                val original = LocalNoteLink.resolve(NotePath(oldPath), target)
                    ?: return@retarget null
                val destination = paths[original.relativePath] ?: return@retarget null
                if (LocalNoteLink.resolve(NotePath(newPath), target)?.relativePath == destination) {
                    return@retarget null
                }
                updated++
                val fragment = target.indexOf('#').let { if (it < 0) "" else target.substring(it) }
                return@retarget LocalNoteLink.relativeLink(NotePath(newPath), NotePath(destination)) + fragment
            }
            val standard = span.range.first in standardOffsets
            if (standard || span.range.first in imageOffsets) {
                val imageTarget = if (standard) {
                    target
                } else {
                    EntityConverter.replaceEntities(target, processEntities = false, processEscapes = true)
                }
                val original = resolveImageSource(root.path, File(root, oldPath).path, imageTarget) as? ImageSource.Local
                if (original != null) {
                    val oldImage = File(original.path)
                    val newImage = if (folderMove != null && oldImage.toPath().startsWith(folderMove.key.toPath())) {
                        folderMove.value.resolve(oldImage.relativeTo(folderMove.key))
                    } else {
                        oldImage
                    }
                    if (newPath == oldPath && newImage == oldImage) return@retarget null
                    val newNote = File(root, newPath)
                    val parent = newNote.parentFile ?: root
                    if (folderMove == null && !standard) {
                        val current = resolveImageSource(root.path, newNote.path, imageTarget) as? ImageSource.Local
                        if (current?.path == newImage.path) return@retarget null
                    } else {
                        val raw = imageTarget.substringBefore('#').replace("+", "%2B")
                        val direct = runCatching { File(parent, URLDecoder.decode(raw, "UTF-8")).canonicalFile }.getOrNull()
                        if (direct == newImage) return@retarget null
                    }
                    val path = relativePathBetween(relative(parent), relative(newImage))
                    val replacement = if (standard) {
                        path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") } +
                            imageTarget.substringAfter('#', "").let { if (it.isEmpty()) "" else "#$it" }
                    } else {
                        encodeWikiImagePath(if (path.startsWith("../")) path else "./$path")
                    }
                    if (replacement == span.target) return@retarget null
                    updated++
                    return@retarget replacement
                }
                if (standard) return@retarget null
            }
            val original = before.resolve(target, NotePath(oldPath)) ?: return@retarget null
            val intended = NoteId(vault.id, NotePath(paths.getValue(original.path.relativePath)))
            if (after.resolve(target, NotePath(newPath)) == intended) return@retarget null
            val full = intended.path.relativePath.removeMarkdownSuffix()
            if (WikiLinks.occurrences("[[$full]]").singleOrNull()?.target != full || after.resolve(full, NotePath(newPath)) != intended) {
                failed++
                return@retarget null
            }
            updated++
            full
        }
        return Relinked(rewritten?.let { bom + it }, updated, failed)
    }

    private fun scanNotes(): List<ScannedNote> {
        val notes = mutableListOf<ScannedNote>()
        fun visit(directory: File, depth: Int) {
            val entries = directory.listFiles() ?: return
            for (child in entries.sortedBy { it.name }) {
                val path = child.toPath()
                val attrs = try {
                    Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                } catch (_: IOException) {
                    continue
                }
                if (attrs.isSymbolicLink) continue
                if (attrs.isDirectory) {
                    if (!child.name.startsWith('.') && depth + 1 < MAX_DEPTH) visit(child, depth + 1)
                } else if (attrs.isRegularFile && child.extension.equals("md", ignoreCase = true)) {
                    notes += ScannedNote(relative(child), attrs.fingerprint())
                }
            }
        }
        visit(root, 0)
        return notes
    }

    private fun readReferrer(path: String): LoadedReferrer? = try {
        val file = safeFile(path)
        if (!Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) || file.length() > MAX_MARKDOWN_BYTES) {
            null
        } else {
            val bytes = readBytesBounded(file, MAX_MARKDOWN_BYTES)
            LoadedReferrer(bytes, text(bytes))
        }
    } catch (_: IOException) {
        null
    }

    private fun inventory(source: File, precomputedHashes: Map<String, String> = emptyMap()): List<Member> {
        val result = mutableListOf<Member>()
        val budget = Budget()
        fun visit(file: File, path: String, depth: Int) {
            budget.node(depth)
            val rel = relative(file)
            safeFile(rel)
            if (file.isDirectory) {
                result += Member(path, null)
                children(file).sortedBy { it.name }.forEach { child ->
                    visit(child, if (path.isEmpty()) child.name else "$path/${child.name}", depth + 1)
                }
            } else {
                result += Member(path, precomputedHashes[rel] ?: fileHash(file, verifyPath = false))
            }
        }
        visit(source, "", 0)
        return result
    }

    private fun checkState(plan: Plan, journalId: String? = null): List<Boolean> {
        val writesByPath = HashMap<String, WriteRecord>(plan.writes.size * 2)
        for (write in plan.writes) {
            writesByPath[write.path] = write
        }
        val moveIndexByDest = HashMap<String, Int>(plan.moves.size * 2)
        plan.moves.forEachIndexed { index, move ->
            moveIndexByDest[move.destination] = index
        }
        val unmovedBases = ArrayList<String>(plan.moves.size)
        val moved = plan.moves.map { move ->
            val source = safeFile(move.source)
            val destination = safeFile(move.destination)
            val hop = if (journalId != null && isCaseFoldEquivalent(move)) caseHopFile(source, journalId) else null
            val sourceExists = exactExists(source)
            val destinationExists = exactExists(destination)
            val hopExists = hop != null && exactExists(hop)
            val currentRoot = when {
                sourceExists && !destinationExists && !hopExists -> source
                hop != null && !sourceExists && !destinationExists && hopExists -> hop
                !sourceExists && destinationExists && !hopExists -> destination
                else -> conflict(source)
            }
            val applied = currentRoot === destination
            unmovedBases += if (hop != null && hopExists) relative(hop) else move.source
            val current = inventory(currentRoot)
            if (current.map { it.path } != move.members.map { it.path }) conflict(currentRoot)
            current.zip(move.members).forEach { (actual, expected) ->
                val path = join(move.destination, expected.path)
                val replacement = writesByPath[path]
                if (actual.hash != expected.hash && !(applied && replacement != null && actual.hash == replacement.afterHash)) {
                    conflict(safeFile(join(relative(currentRoot), expected.path)))
                }
            }
            applied
        }
        for (write in plan.writes) {
            var index = moveIndexByDest[write.path] ?: -1
            if (index < 0) {
                var slash = write.path.lastIndexOf('/')
                while (slash > 0 && index < 0) {
                    index = moveIndexByDest[write.path.substring(0, slash)] ?: -1
                    slash = write.path.lastIndexOf('/', slash - 1)
                }
            }
            val currentPath = if (index >= 0 && !moved[index]) {
                unmovedBases[index] + write.path.removePrefix(plan.moves[index].destination)
            } else {
                write.path
            }
            val file = safeFile(currentPath)
            val hash = fileHash(file, verifyPath = false)
            if (hash != write.beforeHash && hash != write.afterHash) conflict(file)
        }
        return moved
    }

    private fun executeInProcess(
        journal: File,
        plan: Plan,
        manifest: ByteArray,
        stagedAfterBytes: List<ByteArray>,
    ) {
        var progress = 0
        for (path in plan.directories) {
            val directory = safeFile(path)
            if (!exists(directory)) {
                if (!directory.mkdir()) throw IOException("Cannot create relocation directory: $path")
                clearPathCaches()
                directory.parentFile?.let(::syncDirectory)
                afterIo("mkdir")
            } else if (!directory.isDirectory) {
                conflict(directory)
            }
        }
        for (move in plan.moves) {
            val source = safeFile(move.source)
            val destination = safeFile(move.destination)
            val hop = caseHopFile(source, journal.name)
            if (isCaseFoldEquivalent(move) && sharesParent(move)) {
                if (exactExists(destination) || exactExists(hop)) conflict(destination)
                moveAtomicallyWithRetry(source.toPath(), hop.toPath(), replaceExisting = false)
                clearPathCaches()
                source.parentFile?.let(::syncDirectory)
                afterIo("move")
                if (exactExists(destination)) conflict(destination)
                moveAtomicallyWithRetry(hop.toPath(), destination.toPath(), replaceExisting = false)
                clearPathCaches()
                destination.parentFile?.let(::syncDirectory)
                afterIo("move")
            } else {
                if (exactExists(destination)) conflict(destination)
                moveAtomicallyWithRetry(source.toPath(), destination.toPath(), replaceExisting = false)
                clearPathCaches()
                source.parentFile?.let(::syncDirectory)
                if (source.parentFile != destination.parentFile) destination.parentFile?.let(::syncDirectory)
                afterIo("move")
            }
            writeDurably(File(journal, "progress"), (++progress).toString().toByteArray())
            afterIo("progress")
        }
        plan.writes.forEachIndexed { index, write ->
            val file = safeFile(write.path)
            val bytes = stagedAfterBytes[index]
            writeBytesAtomically(file, bytes) {
                safeFile(write.path)
                if (fileHash(file, verifyPath = false) != write.beforeHash) conflict(file)
            }
            file.parentFile?.let(::syncDirectory)
            afterIo("replace")
            writeDurably(File(journal, "progress"), (++progress).toString().toByteArray())
            afterIo("progress")
        }
        writeDurably(File(journal, "completed"), hash(manifest).toByteArray())
        afterIo("complete")
        cleanJournal(journal, plan, manifest, verifyHashes = false)
    }

    private fun replay(journal: File, plan: Plan, manifest: ByteArray) {
        plan.writes.forEachIndexed { index, write ->
            val before = readBytes(File(journal, "$index.before"), MAX_MARKDOWN_BYTES)
            if (hash(before) != write.beforeHash) conflict(journal)
            val after = readBytes(File(journal, "$index.after"), MAX_MARKDOWN_BYTES)
            if (hash(after) != write.afterHash) conflict(journal)
        }
        checkState(plan, journal.name)
        var progress = 0
        for (path in plan.directories) {
            val directory = safeFile(path)
            if (!exists(directory)) {
                if (!directory.mkdir()) throw IOException("Cannot create relocation directory: $path")
                clearPathCaches()
                directory.parentFile?.let(::syncDirectory)
                afterIo("mkdir")
            } else if (!directory.isDirectory) {
                conflict(directory)
            }
        }
        for (move in plan.moves) {
            val source = safeFile(move.source)
            val destination = safeFile(move.destination)
            val hop = caseHopFile(source, journal.name)
            if (isCaseFoldEquivalent(move) && (sharesParent(move) || exactExists(hop))) {
                if (exactExists(source)) {
                    checkState(plan, journal.name)
                    if (exactExists(destination) || exactExists(hop)) conflict(destination)
                    moveAtomicallyWithRetry(source.toPath(), hop.toPath(), replaceExisting = false)
                    clearPathCaches()
                    source.parentFile?.let(::syncDirectory)
                    afterIo("move")
                }
                if (exactExists(hop)) {
                    checkState(plan, journal.name)
                    if (exactExists(destination)) conflict(destination)
                    moveAtomicallyWithRetry(hop.toPath(), destination.toPath(), replaceExisting = false)
                    clearPathCaches()
                    destination.parentFile?.let(::syncDirectory)
                    if (!sharesParent(move)) source.parentFile?.let(::syncDirectory)
                    afterIo("move")
                }
            } else if (exactExists(source)) {
                val guarded = if (plan.moves.size == 1) {
                    plan
                } else {
                    plan.copy(
                        moves = listOf(move),
                        writes = plan.writes.filter { it.path == move.destination },
                    )
                }
                checkState(guarded, journal.name)
                if (exactExists(destination)) conflict(destination)
                moveAtomicallyWithRetry(source.toPath(), destination.toPath(), replaceExisting = false)
                clearPathCaches()
                source.parentFile?.let(::syncDirectory)
                if (source.parentFile != destination.parentFile) destination.parentFile?.let(::syncDirectory)
                afterIo("move")
            }
            writeDurably(File(journal, "progress"), (++progress).toString().toByteArray())
            afterIo("progress")
        }
        plan.writes.forEachIndexed { index, write ->
            val file = safeFile(write.path)
            when (fileHash(file, verifyPath = false)) {
                write.afterHash -> Unit
                write.beforeHash -> {
                    val bytes = readBytes(File(journal, "$index.after"), MAX_MARKDOWN_BYTES)
                    if (hash(bytes) != write.afterHash) conflict(journal)
                    writeBytesAtomically(file, bytes) {
                        safeFile(write.path)
                        if (fileHash(file, verifyPath = false) != write.beforeHash) conflict(file)
                    }
                    file.parentFile?.let(::syncDirectory)
                    afterIo("replace")
                }
                else -> conflict(file)
            }
            writeDurably(File(journal, "progress"), (++progress).toString().toByteArray())
            afterIo("progress")
        }
        checkState(plan, journal.name)
        writeDurably(File(journal, "completed"), hash(manifest).toByteArray())
        afterIo("complete")
        cleanJournal(journal, plan, manifest)
    }

    private fun createStaging(): File {
        val directory = safeFile(OPERATIONS)
        createDirectories(directory)
        val staging = File(directory, "staging-${UUID.randomUUID()}")
        if (!staging.mkdir()) throw IOException("Cannot create relocation journal")
        clearPathCaches()
        syncDirectory(directory)
        return staging
    }

    private fun publish(plan: Plan, staging: File): Pair<File, ByteArray> {
        val bytes = encode(plan)
        if (bytes.size > MAX_MANIFEST_BYTES) throw IOException("Relocation journal is too large")
        val directory = staging.parentFile
        val id = staging.name.removePrefix("staging-")
        writeDurably(File(staging, "intent.properties"), bytes)
        val journal = File(directory, "op-$id")
        moveAtomicallyWithRetry(staging.toPath(), journal.toPath(), replaceExisting = false)
        clearPathCaches()
        return journal to bytes
    }

    private fun cleanJournal(journal: File, plan: Plan, manifest: ByteArray, verifyHashes: Boolean = true) {
        fun deleteKnown(name: String, expected: () -> String) {
            val file = File(journal, name)
            if (exists(file) && (!verifyHashes || fileHash(file) == expected()) && !file.delete()) {
                throw IOException("Cannot clean relocation journal")
            }
        }
        plan.writes.forEachIndexed { index, write ->
            deleteKnown("$index.before") { write.beforeHash }
            deleteKnown("$index.after") { write.afterHash }
        }
        deleteKnown("progress") { hash((plan.moves.size + plan.writes.size).toString().toByteArray()) }
        deleteKnown("intent.properties") { hash(manifest) }
        syncDirectory(journal)
        deleteKnown("completed") { hash(hash(manifest).toByteArray()) }
        if (children(journal).isEmpty() && !journal.delete()) throw IOException("Cannot clean relocation journal")
        clearPathCaches()
        journal.parentFile?.let(::syncDirectory)
    }

    private fun encode(plan: Plan): ByteArray = encodeProperties(
        Properties().apply {
            setProperty("version", "1")
            setProperty("linksUpdated", plan.linksUpdated.toString())
            setProperty("linksFailed", plan.linksFailed.toString())
            setProperty("moves", plan.moves.size.toString())
            plan.moves.forEachIndexed { index, move ->
                val prefix = "move.$index"
                setProperty("$prefix.source", move.source)
                setProperty("$prefix.destination", move.destination)
                setProperty("$prefix.members", move.members.size.toString())
                move.members.forEachIndexed { memberIndex, member ->
                    setProperty("$prefix.$memberIndex.path", member.path)
                    setProperty("$prefix.$memberIndex.hash", member.hash ?: "directory")
                }
            }
            setProperty("writes", plan.writes.size.toString())
            plan.writes.forEachIndexed { index, write ->
                setProperty("write.$index.path", write.path)
                setProperty("write.$index.before", write.beforeHash)
                setProperty("write.$index.after", write.afterHash)
            }
            setProperty("directories", plan.directories.size.toString())
            plan.directories.forEachIndexed { index, path -> setProperty("directory.$index", path) }
        },
    )

    private fun decode(bytes: ByteArray): Plan {
        val data = properties(bytes)
        fun value(key: String) = data.getProperty(key) ?: throw IOException("Missing journal field: $key")
        fun count(key: String): Int = value(key).toIntOrNull()?.takeIf { it in 0..MAX_ENTRIES }
            ?: throw IOException("Invalid journal count: $key")
        fun linkCount(key: String, fallback: String?): Int = (data.getProperty(key) ?: fallback)
            ?.toIntOrNull()?.takeIf { it >= 0 } ?: throw IOException("Invalid link count")
        if (value("version") != "1") throw IOException("Unknown relocation journal version")
        return Plan(
            moves = List(count("moves")) { index ->
                val prefix = "move.$index"
                Move(
                    value("$prefix.source"),
                    value("$prefix.destination"),
                    List(count("$prefix.members")) { member ->
                        Member(
                            value("$prefix.$member.path"),
                            value("$prefix.$member.hash").takeUnless { it == "directory" },
                        )
                    },
                )
            },
            writes = List(count("writes")) {
                WriteRecord(value("write.$it.path"), value("write.$it.before"), value("write.$it.after"))
            },
            directories = List(count("directories")) { value("directory.$it") },
            linksUpdated = linkCount("linksUpdated", fallback = null),
            linksFailed = linkCount("linksFailed", fallback = "0"),
        )
    }

    private fun validate(plan: Plan) {
        if (plan.moves.isEmpty() || plan.moves.size > MAX_ENTRIES || plan.writes.size > MAX_ENTRIES ||
            plan.moves.sumOf { it.members.size.toLong() } > MAX_ENTRIES || plan.directories.size > MAX_DEPTH
        ) {
            throw IOException("Invalid relocation journal size")
        }
        for (move in plan.moves) {
            if (plan.moves.size > 1 && (move.members.size != 1 || move.members.first().hash == null || isCaseFoldEquivalent(move))) {
                throw IOException("Invalid batch relocation member")
            }
            safeFile(move.source)
            safeFile(move.destination)
            if (move.source == move.destination || move.destination.startsWith("${move.source}/") || move.source.startsWith("${move.destination}/")) {
                throw IOException("Invalid relocation move")
            }
            if (move.members.firstOrNull()?.hash == null) {
                validateVisiblePath(move.source)
                validateVisiblePath(move.destination)
            } else {
                validateNotePath(move.source)
                validateNotePath(move.destination)
            }
            if (move.members.isEmpty() || move.members.first().path != "" || move.members.map { it.path }.distinct().size != move.members.size) {
                throw IOException("Invalid relocation inventory")
            }
            move.members.forEach { member ->
                safeFile(join(move.source, member.path))
                safeFile(join(move.destination, member.path))
                if (member.hash != null && !HASH.matches(member.hash)) throw IOException("Invalid inventory hash")
            }
        }
        if ((plan.moves.map { it.source } + plan.moves.map { it.destination }).distinct().size != plan.moves.size * 2) {
            throw IOException("Overlapping relocation moves")
        }
        if (plan.writes.map { it.path }.distinct().size != plan.writes.size) throw IOException("Duplicate relocation writes")
        plan.writes.forEach { write ->
            safeFile(write.path)
            validateNotePath(write.path)
            if (!HASH.matches(write.beforeHash) || !HASH.matches(write.afterHash)) throw IOException("Invalid write hash")
        }
        plan.directories.forEach { path ->
            validateVisiblePath(path)
            safeFile(path)
            if (plan.moves.none { it.destination.startsWith("$path/") }) throw IOException("Invalid relocation directory")
        }
    }

    private fun validateNotePath(path: String) {
        if (path.split('/').dropLast(1).any { it.startsWith('.') } || !path.endsWith(".md", ignoreCase = true)) {
            throw VaultFileException(VaultFileFailure.INVALID_PATH)
        }
    }

    private fun validateVisiblePath(path: String) {
        if (path.split('/').any { it.startsWith('.') }) throw VaultFileException(VaultFileFailure.INVALID_PATH)
    }

    private fun safeFile(path: String, allowRoot: Boolean = false): File {
        if (path.isEmpty() && allowRoot) return root
        val components = path.split('/')
        if (components.size > MAX_DEPTH ||
            components.any { it.isBlank() || it == "." || it == ".." } ||
            path.any { it == '\\' || it == ':' || it.isISOControl() }
        ) {
            throw VaultFileException(VaultFileFailure.INVALID_PATH)
        }
        val parentPath = if (components.size > 1) path.substringBeforeLast('/') else ""
        var file: File
        val startIndex: Int
        if (parentPath.isNotEmpty() && parentPath in verifiedDirs) {
            file = File(root, parentPath)
            startIndex = components.size - 1
        } else {
            file = root
            startIndex = 0
        }
        var prefix = if (startIndex > 0) parentPath else ""
        var canonical = file
        for (index in startIndex until components.size) {
            val component = components[index]
            prefix = if (prefix.isEmpty()) component else "$prefix/$component"
            file = File(file, component)
            val isLast = index == components.size - 1
            if (!isLast && prefix in verifiedDirs) continue
            val filePath = file.toPath()
            if (Files.isSymbolicLink(filePath)) {
                throw VaultFileException(VaultFileFailure.INVALID_PATH)
            }
            canonical = file.canonicalFile
            if (!canonical.path.equals(file.absoluteFile.path, ignoreCase = true)) {
                throw VaultFileException(VaultFileFailure.INVALID_PATH)
            }
            if (!isLast && Files.isDirectory(filePath, NOFOLLOW_LINKS)) {
                verifiedDirs += prefix
            }
        }
        if (!canonical.toPath().startsWith(root.toPath()) || canonical == root) {
            throw VaultFileException(VaultFileFailure.INVALID_PATH)
        }
        return file
    }

    private fun relativePathBetween(fromDir: String, toPath: String): String {
        val fromParts = if (fromDir.isEmpty()) emptyList() else fromDir.split('/')
        val toParts = if (toPath.isEmpty()) emptyList() else toPath.split('/')
        var common = 0
        while (common < fromParts.size && common < toParts.size && fromParts[common] == toParts[common]) {
            common++
        }
        val up = List(fromParts.size - common) { ".." }
        return (up + toParts.drop(common)).joinToString("/")
    }

    private fun isCaseFoldEquivalent(move: Move): Boolean =
        move.source != move.destination && move.source.equals(move.destination, ignoreCase = true)

    private fun sharesParent(move: Move): Boolean =
        move.source.substringBeforeLast('/', "") == move.destination.substringBeforeLast('/', "")

    private fun caseHopFile(source: File, journalId: String): File =
        File(source.parentFile, ".looma-case-$journalId")

    private fun exactExists(file: File): Boolean {
        val rel = relative(file)
        if (rel.isEmpty()) return false
        val components = rel.split('/')
        val parentPath = if (components.size > 1) rel.substringBeforeLast('/') else ""
        var current: File
        val startIndex: Int
        if (parentPath.isNotEmpty() && parentPath in verifiedExactDirs) {
            current = File(root, parentPath)
            startIndex = components.size - 1
        } else {
            current = root
            startIndex = 0
        }
        var prefix = if (startIndex > 0) parentPath else ""
        for (index in startIndex until components.size) {
            val component = components[index]
            prefix = if (prefix.isEmpty()) component else "$prefix/$component"
            val isLast = index == components.size - 1
            if (!isLast && prefix in verifiedExactDirs) {
                current = File(current, component)
                continue
            }
            val entries = current.list() ?: return false
            if (component !in entries) return false
            current = File(current, component)
            val currentPath = current.toPath()
            if (Files.isSymbolicLink(currentPath)) return false
            if (!isLast && Files.isDirectory(currentPath, NOFOLLOW_LINKS)) {
                verifiedExactDirs += prefix
            }
        }
        return Files.exists(current.toPath(), NOFOLLOW_LINKS)
    }

    private fun clearPathCaches() {
        verifiedDirs.clear()
        verifiedExactDirs.clear()
    }

    private fun missingParents(file: File): List<String> {
        val missing = mutableListOf<String>()
        var parent: File? = file.parentFile
        while (parent != null && parent != root && !exists(parent)) {
            missing += relative(parent)
            parent = parent.parentFile
        }
        if (parent == null || !parent.isDirectory) conflict(parent ?: root)
        return missing.asReversed()
    }

    private fun createDirectories(directory: File) {
        val paths = missingParents(File(directory, "placeholder"))
        for (path in paths) {
            val file = safeFile(path)
            if (!file.mkdir()) throw IOException("Cannot create journal directory")
            clearPathCaches()
            file.parentFile?.let(::syncDirectory)
        }
    }

    private fun writeDurably(file: File, bytes: ByteArray) {
        safeFile(relative(file))
        writeBytesAtomically(file, bytes)
        file.parentFile?.let(::syncDirectory)
    }

    private fun syncDirectory(directory: File) {
        if (System.getProperty("os.name")?.startsWith("Windows", ignoreCase = true) == true) return
        FileChannel.open(directory.toPath(), READ).use { it.force(true) }
    }

    private fun children(directory: File): Array<File> = directory.listFiles()
        ?: throw IOException("Cannot enumerate vault directory: ${directory.name}")

    private fun readBytes(file: File, limit: Long): ByteArray {
        safeFile(relative(file))
        if (!file.isFile || file.length() > limit) throw IOException("Unreadable or oversized relocation file: ${file.name}")
        return readBytesBounded(file, limit)
    }

    private fun fileHash(file: File, verifyPath: Boolean = true): String {
        val rel = relative(file)
        if (verifyPath) safeFile(rel)
        if (!file.isFile) conflict(file)
        onFileHash(rel)
        return file.inputStream().use { (NoteRevision.of(it) as NoteRevision.Known).sha256 }
    }

    private fun text(bytes: ByteArray): String = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    private fun hash(bytes: ByteArray): String = (NoteRevision.of(bytes) as NoteRevision.Known).sha256
    private fun relative(file: File): String = file.relativeTo(root).invariantSeparatorsPath
    private fun exists(file: File): Boolean = Files.exists(file.toPath(), NOFOLLOW_LINKS)
    private fun join(parent: String, child: String): String = if (child.isEmpty()) parent else "$parent/$child"
    private fun conflict(file: File): Nothing = throw IOException("Unfamiliar relocation state: ${relative(file)}")
    private fun properties(bytes: ByteArray): Properties = try {
        Properties().apply { bytes.inputStream().use { load(it) } }
    } catch (error: IllegalArgumentException) {
        throw IOException("Invalid relocation properties", error)
    }

    private fun encodeProperties(data: Properties): ByteArray =
        ByteArrayOutputStream().use { output -> data.store(output, null); output.toByteArray() }

    private data class ScannedNote(val path: String, val fingerprint: FileFingerprint)
    private data class LoadedReferrer(val bytes: ByteArray, val content: String)
    private data class CaseHopPaths(
        val parent: File,
        val source: File,
        val destination: File?,
        val hop: File,
        val recovered: File,
        val original: File,
    )
    private data class Relinked(val content: String?, val updated: Int, val failed: Int)
    private data class Member(val path: String, val hash: String?)
    private data class Move(val source: String, val destination: String, val members: List<Member>)
    private data class WriteRecord(val path: String, val beforeHash: String, val afterHash: String)
    private data class Plan(
        val moves: List<Move>,
        val writes: List<WriteRecord>,
        val directories: List<String>,
        val linksUpdated: Int,
        val linksFailed: Int,
    )

    private class Budget {
        private var entries = 0
        fun node(depth: Int) {
            if (++entries > MAX_ENTRIES || depth > MAX_DEPTH) throw IOException("Vault traversal limit exceeded")
        }
    }

    internal companion object {
        internal var onRecoverPending: (() -> Unit)? = null
        private const val OPERATIONS = ".looma/operations"
        private const val ABANDONED_OPERATIONS = ".looma/abandoned-operations"
        private const val RECOVERED = "recovered"
        private const val MAX_ENTRIES = 20000
        private const val MAX_DEPTH = 64
        private const val MAX_MANIFEST_BYTES = 8L * 1024 * 1024
        private val HASH = Regex("[0-9a-f]{64}")
        private val JOURNAL_NAME = Regex("op-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        private val STAGING_NAME = Regex("staging-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        private val SWEEPABLE_FILE = Regex("[0-9]+\\.(before|after)|intent\\.properties|progress|completed|\\.looma-[^/]*\\.tmp")
    }
}
