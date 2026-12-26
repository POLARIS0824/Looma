package com.example.looma.feature.agent.data.local

import android.content.Context
import com.example.looma.core.localmodel.AndroidSystemMemoryMonitor
import com.example.looma.core.localmodel.ModelDownloadWorkPort
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

fun LocalModelRepository(
    context: Context,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    catalog: GenerationModelCatalog = GenerationModelCatalog(AndroidSystemMemoryMonitor(context)),
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    workPort: ModelDownloadWorkPort = AndroidModelDownloadWork(context),
): LocalModelRepository = LocalModelRepository(
    directoryProvider = { File(context.noBackupFilesDir, "generation") },
    legacyFileProvider = { File(context.noBackupFilesDir, LocalModelRepository.LEGACY_FILE_NAME) },
    scope = scope,
    catalog = catalog,
    workPort = workPort,
    ioDispatcher = ioDispatcher,
)
