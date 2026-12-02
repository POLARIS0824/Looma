package com.example.looma.feature.vault

import android.app.Application
import android.content.Context
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import com.example.looma.core.vault.VaultProblem
import com.example.looma.core.vault.VaultRepository
import com.example.looma.core.vault.VaultStatus
import com.example.looma.core.vault.VaultStorageAccess
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
class VaultSetupViewModelTest {
    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var scope: CoroutineScope
    private lateinit var vaultDir: File

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        app = ApplicationProvider.getApplicationContext()
        context = app
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        Shadows.shadowOf(app).grantPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        vaultDir = File(Environment.getExternalStorageDirectory(), "looma-vm-${UUID.randomUUID()}").apply {
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        scope.cancel()
        vaultDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    @Test
    fun connectSuccessUpdatesStatusAndUiState() = runBlocking {
        val storage = VaultStorageAccess(context)
        val vaults = VaultRepository(context, storage, scope)
        val viewModel = VaultSetupViewModel(vaults)
        val collector = launch { viewModel.uiState.collect {} }
        try {
            viewModel.onFolderPicked(vaultDir)
            viewModel.confirm()

            val connectedState = withTimeout(5_000) {
                viewModel.uiState.first { it.connected }
            }
            assertTrue(connectedState.connected)
            assertEquals(vaultDir.name, connectedState.currentFolderName)
            assertNull(connectedState.error)
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun connectFailureReportsGenericErrorAndUnlocksSelection() = runBlocking {
        val storage = VaultStorageAccess(context)
        val vaults = VaultRepository(context, storage, scope)
        val outside = File(context.cacheDir, "outside-${UUID.randomUUID()}").apply { mkdirs() }
        try {
            assertEquals(VaultProblem.OutsidePrimaryStorage, vaults.connect(outside))

            val viewModel = VaultSetupViewModel(vaults)
            val collector = launch { viewModel.uiState.collect {} }
            try {
                viewModel.onFolderPicked(outside)
                viewModel.confirm()

                val errored = withTimeout(5_000) {
                    viewModel.uiState.first { it.error == VaultSetupError.GENERIC && !it.isBusy }
                }
                assertFalse(errored.connected)
                assertFalse(errored.isBusy)

                viewModel.onFolderPicked(vaultDir)
                val repicked = withTimeout(5_000) {
                    viewModel.uiState.first { it.selectedFolderName == vaultDir.name }
                }
                assertNull(repicked.error)
            } finally {
                collector.cancel()
            }
        } finally {
            outside.deleteRecursively()
        }
    }

    @Test
    fun revokingPermissionAfterConnectDoesNotLeaveViewModelStuckBusy() = runBlocking {
        val storage = VaultStorageAccess(context)
        val vaults = VaultRepository(context, storage, scope)
        val viewModel = VaultSetupViewModel(vaults)
        val collector = launch { viewModel.uiState.collect {} }
        try {
            viewModel.onFolderPicked(vaultDir)
            viewModel.confirm()
            withTimeout(5_000) {
                viewModel.uiState.first { it.connected }
            }

            Shadows.shadowOf(app).denyPermissions(*VaultStorageAccess.LEGACY_PERMISSIONS)
            vaults.refresh()
            withTimeout(5_000) {
                vaults.status.first { it is VaultStatus.Unavailable }
            }

            val afterRevoke = viewModel.uiState.value
            assertFalse("UI should not stay busy after vault becomes unavailable", afterRevoke.isBusy)
        } finally {
            collector.cancel()
        }
    }
}
