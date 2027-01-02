package com.example.looma.desktop

import com.example.looma.core.http.createLoomaHttpClient
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.index.db.IndexedNoteEntity
import com.example.looma.core.localmodel.DesktopSystemMemoryMonitor
import com.example.looma.core.localmodel.EmbeddingRuntime
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.security.CredentialCipher
import com.example.looma.core.storage.AppPaths
import com.example.looma.feature.agent.data.ClasspathSkillSource
import com.example.looma.feature.agent.data.memory.SqliteMemoryService
import com.example.looma.feature.search.data.semantic.PassageVectorStore
import com.example.looma.feature.search.domain.SemanticChunk
import com.google.adk.kt.memory.MemoryEntry
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.Part
import com.google.adk.kt.types.Role
import java.io.File
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import javax.net.ssl.SSLContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking

internal data class SmokeTestOptions(
    val enabled: Boolean,
    val logFile: File? = null,
)

internal fun parseSmokeTestOptions(args: Array<String>): SmokeTestOptions {
    var enabled = false
    var logFile: File? = null
    var index = 0
    while (index < args.size) {
        val arg = args[index]
        when {
            arg == "--smoke-test" -> enabled = true
            arg.startsWith("--smoke-test-log=") -> {
                val path = arg.substringAfter("--smoke-test-log=").trim()
                if (path.isNotEmpty()) {
                    logFile = File(path)
                }
            }
            arg == "--smoke-test-log" && index + 1 < args.size -> {
                val path = args[++index].trim()
                if (path.isNotEmpty()) {
                    logFile = File(path)
                }
            }
        }
        index++
    }
    return SmokeTestOptions(enabled = enabled, logFile = logFile)
}

internal fun runDesktopSmokeTest(logFile: File? = null): Int {
    val lines = mutableListOf<String>()
    fun record(message: String, isError: Boolean = false) {
        lines.add(message)
        if (isError) {
            System.err.println(message)
        } else {
            println(message)
        }
    }

    val checks: List<Pair<String, () -> Unit>> = listOf(
        "tls-and-ec" to ::verifyTlsAndEllipticCurve,
        "system-memory-monitor" to ::verifySystemMemoryMonitor,
        "room-sqlite-index-db" to ::verifyBundledRoomSqlite,
        "credential-cipher" to ::verifyCredentialCipherRoundTrip,
        "locale-data" to ::verifyLocaleData,
        "bundled-skills" to ::verifyBundledSkills,
        "sqlite-memory-fts5" to ::verifySqliteMemoryFts5,
        "passage-vector-store" to ::verifyPassageVectorStore,
        "desktop-app-graph" to ::verifyDesktopAppGraph,
    )

    var allPassed = true
    for ((name, check) in checks) {
        try {
            check()
            record("[PASS] $name")
        } catch (t: Throwable) {
            allPassed = false
            record("[FAIL] $name: ${t::class.java.name}: ${t.message}", isError = true)
            t.printStackTrace(System.err)
        }
    }

    if (logFile != null) {
        runCatching {
            logFile.parentFile?.mkdirs()
            logFile.writeText(lines.joinToString(separator = "\n", postfix = "\n"))
        }
    }

    return if (allPassed) 0 else 1
}

private fun verifyTlsAndEllipticCurve() {
    val sslContext = SSLContext.getInstance("TLS")
    sslContext.init(null, null, null)
    val sslEngine = sslContext.createSSLEngine()
    val enabledCiphers = sslEngine.enabledCipherSuites
    check(enabledCiphers.isNotEmpty()) { "SSLContext enabledCipherSuites is empty" }
    val hasModernCipher = enabledCiphers.any { suite ->
        suite.contains("ECDHE", ignoreCase = true) || suite.startsWith("TLS_AES_")
    }
    check(hasModernCipher) { "No ECDHE or TLS 1.3 cipher suites available" }

    // Directly exercise jdk.crypto.ec (SunEC) offline via P-256 ECDSA sign/verify.
    val keyPairGenerator = KeyPairGenerator.getInstance("EC")
    keyPairGenerator.initialize(ECGenParameterSpec("secp256r1"))
    val keyPair = keyPairGenerator.generateKeyPair()
    val payload = "looma-tls-smoke-test".toByteArray(Charsets.UTF_8)
    val signature = Signature.getInstance("SHA256withECDSA").apply {
        initSign(keyPair.private)
        update(payload)
    }.sign()
    val verified = Signature.getInstance("SHA256withECDSA").apply {
        initVerify(keyPair.public)
        update(payload)
    }.verify(signature)
    check(verified) { "ECDSA SHA256withECDSA signature verification failed" }

    val useSystemProxies = System.getProperty("java.net.useSystemProxies")
    check(useSystemProxies.equals("true", ignoreCase = true)) {
        "Expected java.net.useSystemProxies=true, got: $useSystemProxies"
    }

    val isWindows = System.getProperty("os.name").orEmpty().lowercase().contains("win")
    if (isWindows) {
        val windowsRoot = KeyStore.getInstance("Windows-ROOT")
        windowsRoot.load(null, null)
    }

    // Ensure Ktor OkHttp client initializes its TLS stack cleanly in the packaged runtime.
    createLoomaHttpClient().use { client ->
        check(client.engine.toString().isNotBlank()) { "Ktor OkHttp client engine failed to initialize" }
    }
}

private fun verifySystemMemoryMonitor() {
    val totalOsBytes = DesktopSystemMemoryMonitor.readOsTotalRamBytes()
    check(totalOsBytes > 0L) { "Expected positive OS total RAM bytes, got $totalOsBytes" }
    DesktopSystemMemoryMonitor.readOsAvailableRamBytes()

    DesktopSystemMemoryMonitor(enableNativeWatcher = false).use { monitor ->
        val total = monitor.totalRamBytes()
        check(total > 0L) { "DesktopSystemMemoryMonitor.totalRamBytes() returned $total" }
        // Exercise isLowMemoryDevice() to confirm both total and available RAM paths work.
        monitor.isLowMemoryDevice()
    }
}

private fun verifyBundledRoomSqlite() {
    val tempDir = Files.createTempDirectory("looma-smoke-test-db").toFile()
    try {
        val db = IndexDatabase.build(AppPaths(baseDir = tempDir))
        try {
            val expected = IndexedNoteEntity(
                vaultId = "smoke-vault",
                path = "welcome.md",
                title = "Smoke Test",
                snippet = "Packaged SQLite verification",
                coverPath = null,
                modifiedAt = 1_700_000_000_000L,
                sizeBytes = 64L,
            )
            runBlocking {
                db.dao().upsertNotes(listOf(expected))
                val loaded = db.dao().notes("smoke-vault")
                check(loaded.size == 1 && loaded.single() == expected) {
                    "Room SQLite round-trip mismatch: expected [$expected], got $loaded"
                }
            }
        } finally {
            db.close()
        }
    } finally {
        tempDir.deleteRecursively()
    }
}

private fun verifyCredentialCipherRoundTrip() {
    val alias = "looma-smoke-test-alias"
    val plaintext = "looma-smoke-test-secret-payload"
    val encrypted = CredentialCipher.encrypt(plaintext, alias)
    check(encrypted.isNotBlank() && encrypted != plaintext) {
        "CredentialCipher.encrypt did not produce distinct ciphertext"
    }
    val decrypted = CredentialCipher.decrypt(encrypted, alias)
    check(decrypted == plaintext) {
        "CredentialCipher.decrypt round-trip mismatch"
    }
}

private fun verifyLocaleData() {
    val availableLocales = Locale.getAvailableLocales()
    check(availableLocales.size > 50) {
        "Expected full CLDR locale data (jdk.localedata), found only ${availableLocales.size} available locales"
    }
    val formatted = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withLocale(Locale.SIMPLIFIED_CHINESE)
        .format(Instant.ofEpochMilli(1_700_000_000_000L).atZone(ZoneOffset.UTC))
    check(formatted.contains('年') && formatted.contains('月') && formatted.contains('日')) {
        "Expected Simplified Chinese localized date formatting (jdk.localedata), got: $formatted"
    }
}

private fun verifyBundledSkills() {
    val source = ClasspathSkillSource()
    runBlocking {
        val frontmatters = source.listFrontmatters().getOrThrow()
        check(frontmatters.isNotEmpty()) {
            "Expected bundled skills from ClasspathSkillSource, found none"
        }
        val expectedNames = setOf("note-organizer", "vault-briefing", "wiki-linker")
        val loadedNames = frontmatters.map { it.name }.toSet()
        check(expectedNames.all { it in loadedNames }) {
            "Missing expected bundled skills: expected $expectedNames, got $loadedNames"
        }
        for (frontmatter in frontmatters) {
            check(frontmatter.description.isNotBlank()) {
                "Bundled skill '${frontmatter.name}' has blank description"
            }
            val instructions = source.loadInstructions(frontmatter.name).getOrThrow()
            check(instructions.isNotBlank()) {
                "Bundled skill '${frontmatter.name}' has blank instructions"
            }
        }
    }
}

private fun verifySqliteMemoryFts5() {
    val tempDir = Files.createTempDirectory("looma-smoke-test-memory").toFile()
    try {
        val dbFile = File(tempDir, SqliteMemoryService.DATABASE_NAME)
        val service = SqliteMemoryService(
            databasePath = dbFile.absolutePath,
            embeddingRuntime = null,
        )
        try {
            runBlocking {
                service.addMemory(
                    appName = "looma-smoke",
                    userId = "smoke-user",
                    memories = listOf(
                        MemoryEntry(
                            content = Content(
                                role = Role.USER,
                                parts = listOf(
                                    Part(text = "Looma desktop release smoke verification uses SQLite FTS5 indexing"),
                                ),
                            ),
                            id = "smoke-mem-1",
                            author = "user",
                        ),
                        MemoryEntry(
                            content = Content(
                                role = Role.USER,
                                parts = listOf(
                                    Part(text = "Unrelated archive note about gardening shears"),
                                ),
                            ),
                            id = "smoke-mem-2",
                            author = "user",
                        ),
                    ),
                    customMetadata = null,
                )
                val response = service.searchMemory(
                    appName = "looma-smoke",
                    userId = "smoke-user",
                    query = "FTS5 smoke",
                )
                check(response.memories.isNotEmpty()) {
                    "SqliteMemoryService FTS5 search returned no matches"
                }
                check(response.memories.first().id == "smoke-mem-1") {
                    "SqliteMemoryService FTS5 search top match mismatch: ${response.memories.map { it.id }}"
                }
                check(response.memories.none { it.id == "smoke-mem-2" }) {
                    "SqliteMemoryService FTS5 search unexpectedly matched unrelated entry"
                }
            }
        } finally {
            service.close()
        }
    } finally {
        tempDir.deleteRecursively()
    }
}

private fun verifyPassageVectorStore() {
    val tempDir = Files.createTempDirectory("looma-smoke-test-vectors").toFile()
    try {
        val store = PassageVectorStore(File(tempDir, "passages.db"))
        try {
            val vault = VaultId("smoke-vault")
            val matchId = NoteId(vault, NotePath("notes/match.md"))
            val otherId = NoteId(vault, NotePath("notes/other.md"))
            val dims = EmbeddingRuntime.DIMENSIONS
            val matchVector = FloatArray(dims).apply { this[0] = 1f }
            val otherVector = FloatArray(dims).apply { this[1] = 1f }
            runBlocking {
                store.replace(
                    id = matchId,
                    revision = NoteRevision.Known("rev-match"),
                    fingerprint = FileFingerprint(128L, 1_700_000_000_000L),
                    chunks = listOf(SemanticChunk(start = 0, end = 48, section = "Match Section")),
                    key = { "match-${it.start}" },
                    vector = { _, _ -> matchVector },
                    dimensions = dims,
                )
                store.replace(
                    id = otherId,
                    revision = NoteRevision.Known("rev-other"),
                    fingerprint = FileFingerprint(128L, 1_700_000_000_000L),
                    chunks = listOf(SemanticChunk(start = 0, end = 48, section = "Other Section")),
                    key = { "other-${it.start}" },
                    vector = { _, _ -> otherVector },
                    dimensions = dims,
                )
            }
            val ranked = store.rank(
                vaultId = vault,
                query = matchVector,
                limit = 2,
            )
            check(ranked.isNotEmpty()) {
                "PassageVectorStore.rank returned no results"
            }
            check(ranked.first().id == matchId) {
                "PassageVectorStore.rank top result mismatch: expected $matchId, got ${ranked.first().id}"
            }
            check(ranked.first().score > 0.99) {
                "PassageVectorStore.rank expected score > 0.99, got ${ranked.first().score}"
            }
            check(store.isCacheWarm(vault)) {
                "Expected PassageVectorStore cache to be warm after rank"
            }
        } finally {
            store.close()
        }
    } finally {
        tempDir.deleteRecursively()
    }
}

private fun verifyDesktopAppGraph() {
    val tempDir = Files.createTempDirectory("looma-smoke-test-graph").toFile()
    try {
        val vaultDir = File(tempDir, "vault").apply { mkdirs() }
        val appDataDir = File(tempDir, "appdata").apply { mkdirs() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val desktopApp = createDesktopGraph(
            vaultDirectory = vaultDir,
            defaultVaultDirectory = vaultDir,
            appScope = scope,
            appPaths = AppPaths(baseDir = appDataDir),
        )
        try {
            val graph = desktopApp.graph
            checkNotNull(graph.keywordFtsStore) { "Expected keywordFtsStore to be wired" }
            checkNotNull(graph.semanticSearch) { "Expected semanticSearch to be wired" }
            checkNotNull(graph.syncRepository) { "Expected syncRepository to be wired" }
            checkNotNull(graph.agentProviderRepository) { "Expected agentProviderRepository to be wired" }
            checkNotNull(graph.agentRuntime) { "Expected agentRuntime to be wired" }
            val skills = runBlocking { desktopApp.bindings.builtInSkills.listFrontmatters().getOrThrow() }
            check(skills.isNotEmpty()) { "Expected DesktopPlatformBindings.builtInSkills to load bundled skills" }
        } finally {
            scope.cancel()
            runBlocking { scope.coroutineContext[Job]?.join() }
            desktopApp.close()
        }
    } finally {
        tempDir.deleteRecursively()
    }
}
