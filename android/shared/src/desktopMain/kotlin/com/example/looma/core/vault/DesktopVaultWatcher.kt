package com.example.looma.core.vault

import com.example.looma.core.model.Vault
import com.sun.nio.file.ExtendedWatchEventModifier
import java.io.File
import java.io.IOException
import java.nio.file.ClosedWatchServiceException
import java.nio.file.FileSystems
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.ProviderMismatchException
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardWatchEventKinds
import java.nio.file.WatchEvent
import java.nio.file.WatchKey
import java.nio.file.WatchService
import java.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

class DesktopVaultWatcher(
    private val scope: CoroutineScope,
    private val debounceMillis: Long = DEFAULT_DEBOUNCE_MILLIS,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val watchServiceFactory: () -> WatchService = { FileSystems.getDefault().newWatchService() },
    private val registerDirectoryFn: (Path, WatchService) -> WatchKey = { dir, service ->
        dir.register(
            service,
            StandardWatchEventKinds.ENTRY_CREATE,
            StandardWatchEventKinds.ENTRY_MODIFY,
            StandardWatchEventKinds.ENTRY_DELETE,
            StandardWatchEventKinds.OVERFLOW,
        )
    },
    private val registerFileTreeFn: ((Path, WatchService) -> WatchKey)? = defaultFileTreeRegisterFn(),
) : VaultWatcher {
    private val lock = Any()
    private val _events = MutableSharedFlow<VaultWatchEvent>(extraBufferCapacity = 64)
    private val _watching = MutableStateFlow<Vault?>(null)
    private var closed = false
    private var activeSession: WatchSession? = null

    override val events: Flow<VaultWatchEvent> = _events.asSharedFlow()
    override val watching: StateFlow<Vault?> = _watching.asStateFlow()

    override fun watch(vault: Vault?) {
        val previous: WatchSession?
        val next: WatchSession?
        synchronized(lock) {
            if (closed) return
            if (activeSession?.vault == vault) return
            previous = activeSession
            activeSession = null
            if (vault == null) {
                _watching.value = null
                next = null
            } else {
                val session = WatchSession(vault)
                activeSession = session
                next = session
            }
        }
        previous?.stop()
        if (next != null) {
            val job = scope.launch(ioDispatcher) {
                runSession(next)
            }
            next.attachWatchJob(job)
        }
    }

    override fun close() {
        val previous: WatchSession?
        synchronized(lock) {
            if (closed) return
            closed = true
            previous = activeSession
            activeSession = null
            _watching.value = null
        }
        previous?.stop()
    }

    private suspend fun runSession(session: WatchSession) {
        val root = try {
            File(session.vault.rootPath).canonicalFile.toPath()
        } catch (_: IOException) {
            return
        }
        if (!Files.isDirectory(root)) return
        val service = try {
            watchServiceFactory()
        } catch (_: IOException) {
            return
        }
        if (!session.attachService(service)) {
            runCatching { service.close() }
            return
        }
        try {
            if (!tryRegisterFileTree(session, service, root)) {
                registerTree(session, service, root, root)
            }
            synchronized(lock) {
                if (activeSession === session && !session.isStopped()) {
                    _watching.value = session.vault
                }
            }
            while (currentCoroutineContext().isActive && !session.isStopped()) {
                val key = try {
                    runInterruptible(ioDispatcher) { service.take() }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: ClosedWatchServiceException) {
                    break
                } catch (_: InterruptedException) {
                    break
                }
                val dir = session.pathFor(key)
                if (dir == null) {
                    runCatching { key.cancel() }
                    continue
                }
                var sawOverflow = false
                val changedPaths = mutableSetOf<String>()
                for (event in key.pollEvents()) {
                    val kind = event.kind()
                    if (kind == StandardWatchEventKinds.OVERFLOW) {
                        sawOverflow = true
                        continue
                    }
                    val contextPath = event.context() as? Path ?: continue
                    val child = dir.resolve(contextPath)
                    val relative = try {
                        root.relativize(child)
                    } catch (_: IllegalArgumentException) {
                        continue
                    }
                    if (hasHiddenSegment(relative)) {
                        continue
                    }
                    val invariantPath = toInvariantPath(relative)
                    when (kind) {
                        StandardWatchEventKinds.ENTRY_CREATE -> {
                            if (!session.isFileTreeMode() && Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) {
                                registerTree(session, service, root, child)
                            }
                            changedPaths += invariantPath
                        }
                        StandardWatchEventKinds.ENTRY_DELETE -> {
                            if (!session.isFileTreeMode()) {
                                session.cancelKeysUnder(child)
                            }
                            changedPaths += invariantPath
                        }
                        StandardWatchEventKinds.ENTRY_MODIFY -> {
                            changedPaths += invariantPath
                        }
                    }
                }
                if (sawOverflow) {
                    if (!session.isFileTreeMode()) {
                        registerTree(session, service, root, root)
                    }
                    scheduleEmit(session, emptySet(), overflow = true)
                } else if (changedPaths.isNotEmpty()) {
                    scheduleEmit(session, changedPaths, overflow = false)
                }
                val valid = runCatching { key.reset() }.getOrDefault(false)
                if (!valid) {
                    session.removeAndCancel(key)
                    if (dir == root) {
                        break
                    }
                }
            }
        } finally {
            session.stop()
            synchronized(lock) {
                if (activeSession === session) {
                    activeSession = null
                    _watching.value = null
                } else if (_watching.value == session.vault) {
                    _watching.value = activeSession?.takeUnless { it.isStopped() }?.vault
                }
            }
        }
    }

    private fun tryRegisterFileTree(
        session: WatchSession,
        service: WatchService,
        root: Path,
    ): Boolean {
        val register = registerFileTreeFn ?: return false
        if (session.isStopped()) return false
        val key = try {
            register(root, service)
        } catch (_: UnsupportedOperationException) {
            return false
        } catch (_: ProviderMismatchException) {
            return false
        } catch (_: ClosedWatchServiceException) {
            session.stop()
            return false
        } catch (_: IOException) {
            return false
        }
        session.putKey(key, root)
        session.setFileTreeMode(true)
        return true
    }

    private fun registerTree(
        session: WatchSession,
        service: WatchService,
        root: Path,
        start: Path,
    ) {
        if (session.isStopped() || !Files.isDirectory(start, LinkOption.NOFOLLOW_LINKS)) return
        try {
            Files.walkFileTree(
                start,
                object : SimpleFileVisitor<Path>() {
                    override fun preVisitDirectory(
                        dir: Path,
                        attrs: BasicFileAttributes,
                    ): FileVisitResult {
                        if (session.isStopped()) return FileVisitResult.TERMINATE
                        if (dir != root) {
                            if (attrs.isSymbolicLink) return FileVisitResult.SKIP_SUBTREE
                            val relative = try {
                                root.relativize(dir)
                            } catch (_: IllegalArgumentException) {
                                return FileVisitResult.SKIP_SUBTREE
                            }
                            if (hasHiddenSegment(relative)) {
                                return FileVisitResult.SKIP_SUBTREE
                            }
                        }
                        registerDirectory(session, service, dir)
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult =
                        FileVisitResult.CONTINUE
                },
            )
        } catch (_: IOException) {
        }
    }

    private fun registerDirectory(
        session: WatchSession,
        service: WatchService,
        dir: Path,
    ) {
        if (session.isStopped()) return
        val key = try {
            registerDirectoryFn(dir, service)
        } catch (_: ClosedWatchServiceException) {
            return
        } catch (_: IOException) {
            return
        }
        session.putKey(key, dir)
    }

    private fun scheduleEmit(
        session: WatchSession,
        paths: Set<String>,
        overflow: Boolean,
    ) {
        val scheduled = session.recordPending(paths, overflow)
        if (!scheduled) return
        val job = scope.launch(ioDispatcher) {
            if (debounceMillis > 0L) {
                delay(debounceMillis)
            }
            val event = session.drainPending() ?: return@launch
            _events.tryEmit(event)
        }
        session.replaceDebounceJob(job)
    }

    private fun hasHiddenSegment(relative: Path): Boolean {
        for (index in 0 until relative.nameCount) {
            if (relative.getName(index).toString().startsWith('.')) {
                return true
            }
        }
        return false
    }

    private fun toInvariantPath(relative: Path): String =
        (0 until relative.nameCount).joinToString("/") { relative.getName(it).toString() }

    private class WatchSession(val vault: Vault) {
        private val sessionLock = Any()
        private val keys = LinkedHashMap<WatchKey, Path>()
        private val pendingPaths = LinkedHashSet<String>()
        private var pendingOverflow = false
        private var watchService: WatchService? = null
        private var watchJob: Job? = null
        private var debounceJob: Job? = null
        private var stopped = false
        private var fileTreeMode = false

        fun isStopped(): Boolean = synchronized(sessionLock) { stopped }

        fun isFileTreeMode(): Boolean = synchronized(sessionLock) { fileTreeMode }

        fun setFileTreeMode(enabled: Boolean) {
            synchronized(sessionLock) {
                fileTreeMode = enabled
            }
        }

        fun attachWatchJob(job: Job) {
            val shouldCancel: Boolean
            synchronized(sessionLock) {
                watchJob = job
                shouldCancel = stopped
            }
            if (shouldCancel) {
                job.cancel()
            }
        }

        fun attachService(service: WatchService): Boolean = synchronized(sessionLock) {
            if (stopped) {
                false
            } else {
                watchService = service
                true
            }
        }

        fun putKey(key: WatchKey, dir: Path) {
            val shouldCancel: Boolean
            synchronized(sessionLock) {
                if (stopped) {
                    shouldCancel = true
                } else {
                    keys[key] = dir
                    shouldCancel = false
                }
            }
            if (shouldCancel) {
                runCatching { key.cancel() }
            }
        }

        fun pathFor(key: WatchKey): Path? = synchronized(sessionLock) { keys[key] }

        fun removeAndCancel(key: WatchKey) {
            synchronized(sessionLock) {
                keys.remove(key)
            }
            runCatching { key.cancel() }
        }

        fun cancelKeysUnder(deletedPath: Path) {
            val toCancel = synchronized(sessionLock) {
                val matched = keys.entries
                    .filter { (_, watchedDir) -> watchedDir == deletedPath || watchedDir.startsWith(deletedPath) }
                    .map { it.key }
                for (key in matched) {
                    keys.remove(key)
                }
                matched
            }
            for (key in toCancel) {
                runCatching { key.cancel() }
            }
        }

        fun recordPending(paths: Set<String>, overflow: Boolean): Boolean = synchronized(sessionLock) {
            if (stopped) {
                false
            } else {
                pendingPaths += paths
                if (overflow) {
                    pendingOverflow = true
                }
                true
            }
        }

        fun replaceDebounceJob(job: Job) {
            val previous: Job?
            val shouldCancelNew: Boolean
            synchronized(sessionLock) {
                previous = debounceJob
                if (stopped) {
                    debounceJob = null
                    shouldCancelNew = true
                } else {
                    debounceJob = job
                    shouldCancelNew = false
                }
            }
            previous?.cancel()
            if (shouldCancelNew) {
                job.cancel()
            }
        }

        fun drainPending(): VaultWatchEvent? = synchronized(sessionLock) {
            if (stopped) return null
            val overflow = pendingOverflow
            val paths = pendingPaths.toSet()
            pendingOverflow = false
            pendingPaths.clear()
            debounceJob = null
            when {
                overflow -> VaultWatchEvent.Overflow(vault)
                paths.isNotEmpty() -> VaultWatchEvent.Changed(vault, paths)
                else -> null
            }
        }

        fun stop() {
            val keysToCancel: List<WatchKey>
            val serviceToClose: WatchService?
            val jobToCancel: Job?
            val debounceToCancel: Job?
            synchronized(sessionLock) {
                stopped = true
                keysToCancel = keys.keys.toList()
                keys.clear()
                pendingPaths.clear()
                pendingOverflow = false
                serviceToClose = watchService
                watchService = null
                jobToCancel = watchJob
                watchJob = null
                debounceToCancel = debounceJob
                debounceJob = null
            }
            debounceToCancel?.cancel()
            for (key in keysToCancel) {
                runCatching { key.cancel() }
            }
            if (serviceToClose != null) {
                runCatching { serviceToClose.close() }
            }
            jobToCancel?.cancel()
        }
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MILLIS = 300L

        private val WATCH_EVENT_KINDS: Array<WatchEvent.Kind<*>> = arrayOf(
            StandardWatchEventKinds.ENTRY_CREATE,
            StandardWatchEventKinds.ENTRY_MODIFY,
            StandardWatchEventKinds.ENTRY_DELETE,
            StandardWatchEventKinds.OVERFLOW,
        )

        private fun defaultFileTreeRegisterFn(): ((Path, WatchService) -> WatchKey)? =
            if (System.getProperty("os.name").orEmpty().lowercase().contains("win")) {
                { dir, service ->
                    dir.register(
                        service,
                        WATCH_EVENT_KINDS,
                        ExtendedWatchEventModifier.FILE_TREE,
                    )
                }
            } else {
                null
            }
    }
}
