package com.example.looma.feature.imagebed.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.looma.core.ui.s3.S3ConnectionTestState
import com.example.looma.core.ui.s3.s3ErrorDetailFor
import com.example.looma.core.ui.s3.s3ErrorMessageRes
import com.example.looma.feature.imagebed.data.ImageBedPreferences
import com.example.looma.feature.imagebed.data.S3ImageBedUploader
import com.example.looma.feature.imagebed.domain.ImageBedSettings
import com.example.looma.feature.imagebed.domain.ImageLinkFormat
import com.example.looma.feature.imagebed.domain.ImageUploadTarget
import com.example.looma.feature.imagebed.domain.S3ConnectionConfig
import com.example.looma.feature.imagebed.domain.S3UploadOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ImageBedSettingsUiState(
    val settings: ImageBedSettings = ImageBedSettings(),
    val testState: S3ConnectionTestState = S3ConnectionTestState.Idle,
    val isLoaded: Boolean = false,
)

class ImageBedSettingsViewModel(
    private val preferences: ImageBedPreferences,
    private val uploader: S3ImageBedUploader,
) : ViewModel() {
    private val _testState = MutableStateFlow<S3ConnectionTestState>(S3ConnectionTestState.Idle)
    private var testJob: Job? = null

    val uiState: StateFlow<ImageBedSettingsUiState> = combine(
        preferences.settings,
        _testState,
    ) { settings, testState ->
        ImageBedSettingsUiState(
            settings = settings,
            testState = testState,
            isLoaded = true,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ImageBedSettingsUiState(),
    )

    fun setUploadTarget(target: ImageUploadTarget) {
        viewModelScope.launch {
            preferences.saveTarget(target)
        }
    }

    suspend fun saveConnection(connection: S3ConnectionConfig) {
        preferences.saveS3Connection(connection)
        testJob?.cancel()
        _testState.value = S3ConnectionTestState.Idle
    }

    fun testConnection(connection: S3ConnectionConfig) {
        testJob?.cancel()
        _testState.value = S3ConnectionTestState.Testing
        testJob = viewModelScope.launch {
            _testState.value = try {
                uploader.testConnection(connection)
                S3ConnectionTestState.Succeeded
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val messageRes = s3ErrorMessageRes(e)
                S3ConnectionTestState.Failed(
                    messageRes = messageRes,
                    detail = s3ErrorDetailFor(e, messageRes),
                )
            }
        }
    }

    fun resetTestState() {
        testJob?.cancel()
        _testState.value = S3ConnectionTestState.Idle
    }

    fun setNamingTemplate(template: String) {
        updateS3Options {
            it.copy(namingTemplate = template.trim().ifBlank { S3UploadOptions.DEFAULT_NAMING_TEMPLATE })
        }
    }

    fun setLinkFormat(format: ImageLinkFormat, customTemplate: String? = null) {
        updateS3Options { current ->
            if (customTemplate != null) {
                current.copy(
                    linkFormat = format,
                    customLinkTemplate = customTemplate.ifBlank { S3UploadOptions.DEFAULT_CUSTOM_LINK_TEMPLATE },
                )
            } else {
                current.copy(linkFormat = format)
            }
        }
    }

    fun setUrlSuffix(suffix: String) {
        updateS3Options { it.copy(urlSuffix = suffix.trim()) }
    }

    fun setEncodeUrl(enabled: Boolean) {
        updateS3Options { it.copy(encodeUrl = enabled) }
    }

    fun setOverwriteExisting(enabled: Boolean) {
        updateS3Options { it.copy(overwriteExisting = enabled) }
    }

    fun setCompressEnabled(enabled: Boolean) {
        updateS3Options { it.copy(compressEnabled = enabled) }
    }

    fun setCompressQuality(quality: Int) {
        updateS3Options { it.copy(compressQuality = quality.coerceIn(S3UploadOptions.COMPRESS_QUALITY_RANGE)) }
    }

    fun setConvertToWebp(enabled: Boolean) {
        updateS3Options { it.copy(convertToWebp = enabled) }
    }

    private fun updateS3Options(transform: (S3UploadOptions) -> S3UploadOptions) {
        viewModelScope.launch {
            preferences.updateS3Options(transform)
        }
    }

    companion object {
        fun factory(
            preferences: ImageBedPreferences,
            uploader: S3ImageBedUploader,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { ImageBedSettingsViewModel(preferences, uploader) }
        }
    }
}
