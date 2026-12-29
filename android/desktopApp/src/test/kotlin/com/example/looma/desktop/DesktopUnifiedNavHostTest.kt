package com.example.looma.desktop

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import coil3.PlatformContext
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.VaultId
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.ui.image.createImageLoader
import com.example.looma.feature.agent.ui.providers.ModelProvidersViewModel
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopUnifiedNavHostTest {
    @Test
    fun desktopAppContainerProvidesAllSharedFeatureModulesAndFactories() {
        val tempDir = Files.createTempDirectory("looma-unified-nav-test").toFile()
        val vaultDir = File(tempDir, "vault").apply { mkdirs() }
        val dataDir = File(tempDir, "data").apply { mkdirs() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val appPaths = AppPaths(dataDir)
        val desktopApp = createDesktopGraph(
            vaultDirectory = vaultDir,
            appScope = scope,
            appPaths = appPaths,
        )
        try {
            val container = DesktopAppContainer(desktopApp)
            assertNotNull(container.vaults)
            assertNotNull(container.vaultStorage)
            assertNotNull(container.noteIndex)
            assertNotNull(container.home.homeViewModelFactory)
            assertNotNull(container.home.trashViewModelFactory)
            assertNotNull(container.note.editorSettingsViewModelFactory())
            assertNotNull(
                container.note.noteViewModelFactory(
                    id = NoteId(VaultId("v1"), NotePath("hello.md")),
                    isNew = false,
                    passage = null,
                    onMoved = { _, _ -> },
                ),
            )
            assertNotNull(container.settings.settingsViewModelFactory())
            assertNotNull(container.search.homeSearchViewModelFactory())
            assertNotNull(container.search.semanticSettingsViewModelFactory())
            assertNotNull(container.imageBed.settingsViewModelFactory())
            assertNotNull(container.sync.settingsViewModelFactory())
            assertNotNull(container.agent.agentViewModelFactory())
            assertNotNull(container.agent.modelProvidersViewModelFactory())
            assertNotNull(container.agent.modelProviderEditViewModelFactory(null))

            val providersFactory: ViewModelProvider.Factory = container.agent.modelProvidersViewModelFactory()
            val providersVm = providersFactory.create(ModelProvidersViewModel::class, CreationExtras.Empty)
            assertFalse(providersVm.uiState.value.localModelsSupported)
            assertTrue(providersVm.uiState.value.httpInferenceSupported)
        } finally {
            scope.cancel()
            desktopApp.close()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun desktopImageLoaderInitializesWithDiskCacheDirectory() {
        val cacheDir = Files.createTempDirectory("looma-coil-cache-test").toFile()
        try {
            val loader = createImageLoader(PlatformContext.INSTANCE, cacheDir)
            assertNotNull(loader)
            loader.shutdown()
        } finally {
            cacheDir.deleteRecursively()
        }
    }
}
