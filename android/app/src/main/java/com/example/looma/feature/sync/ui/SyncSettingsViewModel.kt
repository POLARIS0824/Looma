package com.example.looma.feature.sync.ui

import org.jetbrains.compose.resources.StringResource

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.settings_sync_err_invalid_config
import com.example.looma.shared.resources.settings_sync_err_stalled_relocation
import com.example.looma.shared.resources.settings_sync_err_vault_unavailable
import com.example.looma.core.ui.s3.S3ConnectionTestState
import com.example.looma.core.ui.s3.s3ErrorDetailFor
import com.example.looma.core.ui.s3.s3ErrorMessageRes
import com.example.looma.feature.sync.data.SyncNotConfiguredException
import com.example.looma.feature.sync.data.SyncPreview
import com.example.looma.feature.sync.data.SyncRepository
import com.example.looma.feature.sync.data.SyncStalledRelocationException
import com.example.looma.feature.sync.data.SyncStatus
import com.example.looma.feature.sync.domain.S3SyncConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal sealed interface SyncPreviewState {
    data object Closed : SyncPreviewState
    data object Loading : SyncPreviewState
    data class Ready(val preview: SyncPreview) : SyncPreviewState
    data class Failed(val messageRes: StringResource, val detail: String? = null) : SyncPreviewState
}

internal enum class SyncActionState { Idle, Submitting, Failed }

internal data class SyncSettingsUiState(
    val vaultName: String,
    val status: SyncStatus?,
    val testState: S3ConnectionTestState,
    val previewState: SyncPreviewState,
    val actionState: SyncActionState,
)

class SyncSettingsViewModel internal constructor(
    private val syncRepository: SyncRepository,
) : ViewModel() {
    private val status = syncRepository.status.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
    )
    private val _testState = MutableStateFlow<S3ConnectionTestState>(S3ConnectionTestState.Idle)
    private val _previewState = MutableStateFlow<SyncPreviewState>(SyncPreviewState.Closed)
    private val _actionState = MutableStateFlow(SyncActionState.Idle)

    private var testJob: Job? = null
    private var previewJob: Job? = null

    internal val uiState: StateFlow<SyncSettingsUiState> = combine(
        status,
        _testState,
        _previewState,
        _actionState,
    ) { currentStatus, testState, previewState, actionState ->
        SyncSettingsUiState(
            vaultName = currentStatus?.vault?.name.orEmpty(),
            status = currentStatus,
            testState = testState,
            previewState = previewState,
            actionState = actionState,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SyncSettingsUiState(
            vaultName = "",
            status = null,
            testState = S3ConnectionTestState.Idle,
            previewState = SyncPreviewState.Closed,
            actionState = SyncActionState.Idle,
        ),
    )

    internal suspend fun saveConfig(config: S3SyncConfig) {
        syncRepository.saveConfig(config)
        testJob?.cancel()
        previewJob?.cancel()
        _testState.value = S3ConnectionTestState.Idle
        _previewState.value = SyncPreviewState.Closed
        _actionState.value = SyncActionState.Idle
    }

    internal fun testConnection(config: S3SyncConfig) {
        testJob?.cancel()
        _testState.value = S3ConnectionTestState.Testing
        testJob = viewModelScope.launch {
            val result = syncRepository.testConnection(config)
            _testState.value = result.fold(
                onSuccess = { S3ConnectionTestState.Succeeded },
                onFailure = { error ->
                    val messageRes = syncErrorMessageRes(error)
                    S3ConnectionTestState.Failed(
                        messageRes = messageRes,
                        detail = s3ErrorDetailFor(error, messageRes),
                    )
                },
            )
        }
    }

    internal fun resetTestState() {
        testJob?.cancel()
        _testState.value = S3ConnectionTestState.Idle
    }

    internal fun loadFirstSyncPreview() {
        previewJob?.cancel()
        _actionState.value = SyncActionState.Idle
        _previewState.value = SyncPreviewState.Loading
        previewJob = viewModelScope.launch {
            try {
                val preview = syncRepository.previewFirstSync()
                _previewState.value = SyncPreviewState.Ready(preview)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val messageRes = syncErrorMessageRes(e)
                _previewState.value = SyncPreviewState.Failed(
                    messageRes = messageRes,
                    detail = s3ErrorDetailFor(e, messageRes),
                )
            }
        }
    }

    internal fun dismissPreview() {
        previewJob?.cancel()
        _previewState.value = SyncPreviewState.Closed
        if (_actionState.value == SyncActionState.Failed) {
            _actionState.value = SyncActionState.Idle
        }
    }

    internal fun startSync() {
        if (_actionState.value == SyncActionState.Submitting) return
        _actionState.value = SyncActionState.Submitting
        viewModelScope.launch {
            try {
                syncRepository.enqueueSync()
                previewJob?.cancel()
                _previewState.value = SyncPreviewState.Closed
                _actionState.value = SyncActionState.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _actionState.value = SyncActionState.Failed
            }
        }
    }

    internal fun cancelSync() {
        if (_actionState.value == SyncActionState.Submitting) return
        _actionState.value = SyncActionState.Submitting
        viewModelScope.launch {
            try {
                syncRepository.cancelSync()
                _actionState.value = SyncActionState.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _actionState.value = SyncActionState.Failed
            }
        }
    }

    internal companion object {
        fun factory(syncRepository: SyncRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { SyncSettingsViewModel(syncRepository) }
        }
    }
}

internal fun syncErrorMessageRes(error: Throwable): StringResource = when (error) {
    is SyncStalledRelocationException -> Res.string.settings_sync_err_stalled_relocation
    is SyncNotConfiguredException -> Res.string.settings_sync_err_invalid_config
    is IllegalStateException, is IllegalArgumentException -> Res.string.settings_sync_err_vault_unavailable
    else -> s3ErrorMessageRes(error)
}
