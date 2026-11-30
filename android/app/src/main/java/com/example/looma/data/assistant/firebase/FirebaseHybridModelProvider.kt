package com.example.looma.data.assistant.firebase

import com.example.looma.data.assistant.AnswerModel
import com.example.looma.data.assistant.GeneratorAvailability
import com.example.looma.data.assistant.HybridStrategy
import com.example.looma.data.assistant.LlmBackendProvider
import com.example.looma.data.assistant.ModelSource
import com.example.looma.data.assistant.ThinkingEffort
import com.example.looma.data.assistant.runtime.LlmRuntimeBackend
import com.google.firebase.Firebase
import com.google.firebase.ai.DownloadStatus
import com.google.firebase.ai.OnDeviceExtension
import com.google.firebase.ai.OnDeviceModelStatus
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.PublicPreviewAPI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal sealed interface NanoStatus {
    data object Unknown : NanoStatus
    data object Unavailable : NanoStatus
    data class Downloadable(val bytes: Long? = null) : NanoStatus
    data class Downloading(val progress: Float? = null) : NanoStatus
    data object Ready : NanoStatus
}

@OptIn(PublicPreviewAPI::class)
internal class FirebaseHybridModelProvider(
    private val firebaseConfigured: Boolean,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : LlmBackendProvider {
    private val mutex = Mutex()
    private val mutableStatus = MutableStateFlow<NanoStatus>(if (firebaseConfigured) NanoStatus.Unknown else NanoStatus.Unavailable)
    val nanoStatus: StateFlow<NanoStatus> = mutableStatus.asStateFlow()
    val cloud: FirebaseCloudBackend by lazy { FirebaseCloudBackend() }
    val nano: NanoBackend by lazy { NanoBackend() }

    @Volatile
    private var warmedUp = false

    private val extension: OnDeviceExtension? by lazy {
        if (!firebaseConfigured) return@lazy null
        runCatching {
            Firebase.ai(backend = GenerativeBackend.googleAI())
                .generativeModel(HybridRoutingPolicy.CLOUD_MODEL)
                .onDeviceExtension
        }.getOrNull()
    }

    override val models: StateFlow<List<AnswerModel>> = mutableStatus
        .map(::buildModels)
        .stateIn(scope, SharingStarted.Eagerly, buildModels(mutableStatus.value))

    override fun refresh() {
        scope.launch { checkStatus(warmUp = true) }
    }

    override fun backend(model: AnswerModel): LlmRuntimeBackend? =
        if (firebaseConfigured && model.id == MODEL_ID) cloud else null

    override suspend fun prepare(model: AnswerModel): Result<Unit> {
        if (model.id != MODEL_ID || !firebaseConfigured) {
            return Result.failure(IllegalArgumentException("Unknown model: ${model.id}"))
        }
        val ext = extension ?: return Result.success(Unit)
        return mutex.withLock {
            try {
                if (checkStatusLocked(ext, warmUp = true) is NanoStatus.Downloadable) {
                    var totalBytes = 0L
                    ext.download().collect { status ->
                        when (status) {
                            is DownloadStatus.DownloadStarted -> {
                                totalBytes = status.bytesToDownload
                                mutableStatus.value = NanoStatus.Downloading(0f)
                            }
                            is DownloadStatus.DownloadInProgress -> mutableStatus.value = NanoStatus.Downloading(
                                if (totalBytes > 0L) {
                                    (status.totalBytesDownloaded.toFloat() / totalBytes).coerceIn(0f, 1f)
                                } else {
                                    null
                                },
                            )
                            is DownloadStatus.DownloadCompleted -> {
                                mutableStatus.value = NanoStatus.Ready
                                warmUp(ext)
                            }
                            is DownloadStatus.DownloadFailed -> {
                                mutableStatus.value = NanoStatus.Downloadable()
                                throw status.exception
                            }
                        }
                    }
                }
                Result.success(Unit)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
    }

    suspend fun isNanoReady(): Boolean {
        if (mutableStatus.value == NanoStatus.Unknown) checkStatus(warmUp = false)
        return mutableStatus.value == NanoStatus.Ready
    }

    private suspend fun checkStatus(warmUp: Boolean) {
        val ext = extension ?: run {
            mutableStatus.value = NanoStatus.Unavailable
            return
        }
        mutex.withLock { checkStatusLocked(ext, warmUp) }
    }

    private suspend fun checkStatusLocked(ext: OnDeviceExtension, warmUp: Boolean): NanoStatus {
        val status = try {
            when (ext.checkStatus()) {
                OnDeviceModelStatus.AVAILABLE -> NanoStatus.Ready
                OnDeviceModelStatus.DOWNLOADABLE -> NanoStatus.Downloadable()
                OnDeviceModelStatus.DOWNLOADING -> NanoStatus.Downloading()
                else -> NanoStatus.Unavailable
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            NanoStatus.Unavailable
        }
        if (status !is NanoStatus.Downloading || mutableStatus.value !is NanoStatus.Downloading) {
            mutableStatus.value = status
        }
        if (status == NanoStatus.Ready && warmUp) warmUp(ext)
        return status
    }

    private suspend fun warmUp(ext: OnDeviceExtension) {
        if (warmedUp) return
        try {
            ext.warmUp()
            warmedUp = true
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
        }
    }

    private fun buildModels(status: NanoStatus): List<AnswerModel> {
        if (!firebaseConfigured) return emptyList()
        val strategies = if (status == NanoStatus.Unavailable) {
            listOf(HybridStrategy.Cloud)
        } else {
            HybridStrategy.entries
        }
        return listOf(
            AnswerModel(
                id = MODEL_ID,
                source = ModelSource.Hybrid,
                efforts = ThinkingEffort.entries,
                defaultEffort = ThinkingEffort.Off,
                availability = when (status) {
                    is NanoStatus.Downloadable -> GeneratorAvailability.Downloadable(status.bytes)
                    is NanoStatus.Downloading -> GeneratorAvailability.Downloading(status.progress)
                    else -> GeneratorAvailability.Ready
                },
                strategies = strategies,
                defaultStrategy = if (status == NanoStatus.Unavailable) HybridStrategy.Cloud else HybridStrategy.Auto,
            ),
        )
    }

    companion object {
        const val MODEL_ID = "firebase-hybrid"
    }
}
