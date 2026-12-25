package com.example.looma.feature.agent

import android.app.Application
import android.os.Environment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.looma.core.http.createLoomaHttpClient
import com.example.looma.core.index.IndexStore
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.localmodel.LocalModelSession
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.feature.agent.data.AdkAgentRuntime
import com.example.looma.feature.agent.data.ClasspathSkillSource
import com.example.looma.feature.agent.data.AgentProviderRepository
import com.example.looma.feature.agent.data.AgentProviderStore
import com.example.looma.feature.agent.data.local.LocalModelEngineManager
import com.example.looma.feature.agent.data.local.LocalModelRepository
import com.example.looma.feature.agent.data.provider.AgentModelFactory
import com.example.looma.feature.agent.data.provider.ProviderCatalogClient
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ProviderPreset
import com.example.looma.feature.agent.domain.ProviderProtocol
import com.example.looma.feature.agent.domain.ThinkingEffort
import com.example.looma.feature.agent.ui.AgentViewModel
import com.example.looma.feature.search.api.NoteSearch
import com.example.looma.feature.search.api.NoteSearchOutcome
import com.google.adk.kt.events.Event
import com.google.adk.kt.memory.InMemoryMemoryService
import com.google.adk.kt.memory.MemoryService
import com.google.adk.kt.sessions.InMemorySessionService
import com.google.adk.kt.sessions.SessionService
import io.ktor.client.HttpClient
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class AgentStartupPerformanceRegressionTest {
    private lateinit var app: Application
    private lateinit var db: IndexDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var vaultDir: File
    private lateinit var vaults: VaultRepository
    private lateinit var noteStore: NoteStore
    private lateinit var noteIndex: NoteIndex
    private lateinit var client: HttpClient
    private lateinit var localRepo: LocalModelRepository
    private lateinit var localEngine: LocalModelEngineManager

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        app = ApplicationProvider.getApplicationContext()
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        Shadows.shadowOf(app).grantPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
        db = Room.inMemoryDatabaseBuilder(app, IndexDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        vaultDir = File(Environment.getExternalStorageDirectory(), "looma-startup-${UUID.randomUUID()}").apply {
            mkdirs()
        }
        vaults = VaultRepository(app, VaultStorageAccess(app), scope)
        runBlocking {
            assertNull(vaults.connect(vaultDir))
        }
        val files = NoteFiles()
        val indexStore = IndexStore(db, files)
        noteStore = NoteStore(vaults, indexStore)
        noteIndex = NoteIndex(indexStore, files, vaults, noteStore, scope)
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        localRepo = LocalModelRepository(app, scope)
        localEngine = LocalModelEngineManager(app, LocalModelSession { false }, localRepo)
        client = createLoomaHttpClient()
    }

    @After
    fun tearDown() {
        if (::client.isInitialized) client.close()
        if (::scope.isInitialized) scope.cancel()
        if (::db.isInitialized) db.close()
        if (::vaultDir.isInitialized) vaultDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    @Test
    fun agentModuleCachesViewModelFactoriesAcrossRepeatedCalls() {
        val module = AgentModule(
            context = app,
            notes = noteStore,
            noteIndex = noteIndex,
            vaults = vaults,
            search = EmptyNoteSearch(),
            localModels = LocalModelSession { false },
            httpClient = client,
            appScope = scope,
        )

        val firstAgentFactory = module.agentViewModelFactory()
        val firstProvidersFactory = module.modelProvidersViewModelFactory()
        repeat(20) {
            assertSame(firstAgentFactory, module.agentViewModelFactory())
            assertSame(firstProvidersFactory, module.modelProvidersViewModelFactory())
        }
    }

    @Test
    fun agentViewModelFactoryConstructsRuntimeOnceAcross20SimulatedRecompositions() {
        val runtimeCreations = AtomicInteger(0)
        val repository = AgentProviderRepository(
            store = AgentProviderStore(app),
            client = ProviderCatalogClient(client),
        )
        val factory = AgentViewModel.factory(
            repository = repository,
            localModels = localRepo,
            localEngine = localEngine,
            runtimeFactory = {
                runtimeCreations.incrementAndGet()
                AdkAgentRuntime(
                    notes = noteStore,
                    noteIndex = noteIndex,
                    vaults = vaults,
                    search = EmptyNoteSearch(),
                    models = AgentModelFactory(client, localEngine),
                    localRuntime = localEngine,
                    builtInSkills = ClasspathSkillSource(),
                    disabledSkills = { emptySet() },
                    sessionService = InMemorySessionService(),
                    memoryService = InMemoryMemoryService(),
                )
            },
            vaults = vaults,
            notes = noteStore,
        )

        assertEquals(0, runtimeCreations.get())

        val store = ViewModelStore()
        try {
            var first: AgentViewModel? = null
            repeat(20) {
                val vm = ViewModelProvider(store, factory)[AgentViewModel::class.java]
                if (first == null) first = vm else assertSame(first, vm)
            }
            assertEquals(1, runtimeCreations.get())
        } finally {
            store.clear()
        }
    }

    @Test
    fun runtimeDoesNotCreateServicesOnConstructionOrUnusedClose() {
        val sessionCreations = AtomicInteger(0)
        val memoryCreations = AtomicInteger(0)
        val runtime = AdkAgentRuntime(
            notes = noteStore,
            noteIndex = noteIndex,
            vaults = vaults,
            search = EmptyNoteSearch(),
            models = AgentModelFactory(client, localEngine),
            localRuntime = localEngine,
            builtInSkills = ClasspathSkillSource(),
            disabledSkills = { emptySet() },
            sessionServiceFactory = {
                sessionCreations.incrementAndGet()
                CloseableSessionService()
            },
            memoryServiceFactory = {
                memoryCreations.incrementAndGet()
                CloseableMemoryService()
            },
        )

        assertEquals(0, sessionCreations.get())
        assertEquals(0, memoryCreations.get())

        runtime.close()

        assertEquals(0, sessionCreations.get())
        assertEquals(0, memoryCreations.get())
    }

    @Test
    fun runtimeInitializesSessionServiceLazilyOnIoAndClosesOnlyInitializedServices() = runBlocking {
        val ioExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "test-agent-io")
        }
        val ioDispatcher = ioExecutor.asCoroutineDispatcher()
        try {
            val sessionThread = AtomicReference<String?>(null)
            val createdSession = CloseableSessionService()
            val memoryCreations = AtomicInteger(0)
            val runtime = AdkAgentRuntime(
                notes = noteStore,
                noteIndex = noteIndex,
                vaults = vaults,
                search = EmptyNoteSearch(),
                models = AgentModelFactory(client, localEngine),
                localRuntime = localEngine,
                builtInSkills = ClasspathSkillSource(),
                disabledSkills = { emptySet() },
                sessionServiceFactory = {
                    sessionThread.set(Thread.currentThread().name)
                    createdSession
                },
                memoryServiceFactory = {
                    memoryCreations.incrementAndGet()
                    CloseableMemoryService()
                },
                ioDispatcher = ioDispatcher,
            )

            val vaultId = vaults.requireCurrentVault().id
            val sessions = runtime.listSessions(vaultId)
            assertEquals(emptyList<Any>(), sessions)
            assertTrue(sessionThread.get()?.startsWith("test-agent-io") == true)
            assertEquals(0, memoryCreations.get())
            assertEquals(0, createdSession.closeCount.get())

            runtime.close()

            assertEquals(1, createdSession.closeCount.get())
            assertEquals(0, memoryCreations.get())
        } finally {
            ioDispatcher.close()
            ioExecutor.shutdownNow()
        }
    }

    @Test
    fun runtimeCloseDuringConcurrentLazyInitClosesNewlyCreatedServiceWithoutLeaking() = runBlocking {
        val ioExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "test-agent-race-io")
        }
        val ioDispatcher = ioExecutor.asCoroutineDispatcher()
        try {
            val enteredFactory = CountDownLatch(1)
            val allowFinish = CountDownLatch(1)
            val createdSession = CloseableSessionService()
            val runtime = AdkAgentRuntime(
                notes = noteStore,
                noteIndex = noteIndex,
                vaults = vaults,
                search = EmptyNoteSearch(),
                models = AgentModelFactory(client, localEngine),
                localRuntime = localEngine,
                builtInSkills = ClasspathSkillSource(),
                disabledSkills = { emptySet() },
                sessionServiceFactory = {
                    enteredFactory.countDown()
                    allowFinish.await(5, TimeUnit.SECONDS)
                    createdSession
                },
                memoryServiceFactory = { CloseableMemoryService() },
                ioDispatcher = ioDispatcher,
            )

            val vaultId = vaults.requireCurrentVault().id
            val deferred = async(Dispatchers.Default) {
                runtime.listSessions(vaultId)
            }

            assertTrue(enteredFactory.await(5, TimeUnit.SECONDS))
            runtime.close()
            allowFinish.countDown()

            val result = runCatching { deferred.await() }
            assertTrue(result.exceptionOrNull() is CancellationException)
            assertEquals(1, createdSession.closeCount.get())
        } finally {
            ioDispatcher.close()
            ioExecutor.shutdownNow()
        }
    }

    @Test
    fun runtimeRunOffloadsSkillDiscoveryAndServiceInitializationOntoIoDispatcher() = runBlocking {
        val ioExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "test-agent-run-io")
        }
        val ioDispatcher = ioExecutor.asCoroutineDispatcher()
        try {
            val skillsThread = AtomicReference<String?>(null)
            val sessionThread = AtomicReference<String?>(null)
            val memoryThread = AtomicReference<String?>(null)
            val runtime = AdkAgentRuntime(
                notes = noteStore,
                noteIndex = noteIndex,
                vaults = vaults,
                search = EmptyNoteSearch(),
                models = AgentModelFactory(client, localEngine),
                localRuntime = localEngine,
                builtInSkills = ClasspathSkillSource(),
                disabledSkills = {
                    skillsThread.set(Thread.currentThread().name)
                    emptySet()
                },
                sessionServiceFactory = {
                    sessionThread.set(Thread.currentThread().name)
                    InMemorySessionService()
                },
                memoryServiceFactory = {
                    memoryThread.set(Thread.currentThread().name)
                    InMemoryMemoryService()
                },
                ioDispatcher = ioDispatcher,
            )
            try {
                val connection = ProviderConnection(
                    id = "unreachable",
                    name = "Unreachable",
                    preset = ProviderPreset.ANTHROPIC,
                    protocol = ProviderProtocol.ANTHROPIC_MESSAGES,
                    baseUrl = "http://127.0.0.1:1",
                    apiKey = "test-key",
                )
                runCatching {
                    runtime.run(
                        prompt = "hello",
                        connection = connection,
                        modelId = "gpt-4o-mini",
                        effort = ThinkingEffort.OFF,
                        onUpdate = {},
                    )
                }
                assertTrue(skillsThread.get()?.startsWith("test-agent-run-io") == true)
                assertTrue(sessionThread.get()?.startsWith("test-agent-run-io") == true)
                assertTrue(memoryThread.get()?.startsWith("test-agent-run-io") == true)
            } finally {
                runtime.close()
            }
        } finally {
            ioDispatcher.close()
            ioExecutor.shutdownNow()
        }
    }

    private class EmptyNoteSearch : NoteSearch {
        override suspend fun keyword(query: String, limit: Int): NoteSearchOutcome =
            NoteSearchOutcome.Found(emptyList())

        override suspend fun semantic(query: String, limit: Int): NoteSearchOutcome =
            NoteSearchOutcome.Found(emptyList())
    }

    private class CloseableSessionService(
        private val delegate: InMemorySessionService = InMemorySessionService(),
    ) : SessionService by delegate, AutoCloseable {
        val closeCount = AtomicInteger(0)

        override fun close() {
            closeCount.incrementAndGet()
        }
    }

    private class CloseableMemoryService(
        private val delegate: InMemoryMemoryService = InMemoryMemoryService(),
    ) : MemoryService by delegate, AutoCloseable {
        val closeCount = AtomicInteger(0)

        override fun close() {
            closeCount.incrementAndGet()
        }
    }
}
