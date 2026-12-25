package com.example.looma.feature.search.data.semantic

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.looma.LoomaApp
import com.example.looma.MainActivity
import com.example.looma.R
import com.example.looma.core.model.VaultId
import com.example.looma.feature.search.data.semantic.SemanticSearchWork.Companion.COMPLETED
import com.example.looma.feature.search.data.semantic.SemanticSearchWork.Companion.INCREMENTAL
import com.example.looma.feature.search.data.semantic.SemanticSearchWork.Companion.TOTAL
import com.example.looma.feature.search.data.semantic.SemanticSearchWork.Companion.VAULT_CHANGED
import com.example.looma.feature.search.data.semantic.SemanticSearchWork.Companion.VAULT_ID
import com.example.looma.feature.search.data.semantic.SemanticSearchWork.Companion.VAULT_PATH
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.semantic_work_cancel
import com.example.looma.shared.resources.semantic_work_channel
import com.example.looma.shared.resources.semantic_work_download
import com.example.looma.shared.resources.semantic_work_index
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

class SemanticModelDownloadWorker(context: Context, parameters: WorkerParameters) :
    SemanticSearchWorker(context, parameters, Res.string.semantic_work_download) {

    override suspend fun performWork() {
        repository.downloadModel { completed -> updateProgress(completed, 100) }
    }
}

class SemanticVaultIndexWorker(context: Context, parameters: WorkerParameters) :
    SemanticSearchWorker(context, parameters, Res.string.semantic_work_index) {

    override suspend fun performWork() {
        val target = SemanticVaultTarget(
            VaultId(checkNotNull(inputData.getString(VAULT_ID))),
            checkNotNull(inputData.getString(VAULT_PATH)),
        )
        repository.rebuildIndex(target, inputData.getBoolean(INCREMENTAL, false), ::updateProgress)
    }
}

abstract class SemanticSearchWorker(
    context: Context,
    parameters: WorkerParameters,
    private val title: StringResource,
) : CoroutineWorker(context, parameters) {
    protected val repository: SemanticSearchRepository
        get() = (applicationContext as LoomaApp).search.semantic
    private var foreground = false
    private var lastUpdateAt: Long? = null

    final override suspend fun doWork(): Result = try {
        check(repository.supported)
        foreground = publishForeground(0, 0)
        performWork()
        Result.success()
    } catch (error: CancellationException) {
        throw error
    } catch (_: SemanticVaultChangedException) {
        Result.failure(workDataOf(VAULT_CHANGED to true))
    } catch (error: Exception) {
        currentCoroutineContext().ensureActive()
        Log.w("SemanticSearchWorker", "Semantic work failed", error)
        if (error is IOException && error !is SemanticModelMissingException && runAttemptCount < 2) {
            Result.retry()
        } else {
            Result.failure()
        }
    }

    protected abstract suspend fun performWork()

    private suspend fun publishForeground(completed: Int, total: Int): Boolean = try {
        setForeground(foregroundInfo(completed, total))
        true
    } catch (error: IllegalStateException) {
        currentCoroutineContext().ensureActive()
        Log.w("SemanticSearchWorker", "Foreground start unavailable, continuing as scheduled work", error)
        false
    }

    protected suspend fun updateProgress(completed: Int, total: Int) {
        val now = SystemClock.elapsedRealtime()
        val previous = lastUpdateAt
        if (previous != null && completed < total && now - previous < 400) return
        setProgress(workDataOf(COMPLETED to completed, TOTAL to total))
        if (foreground) foreground = publishForeground(completed, total)
        lastUpdateAt = now
    }

    private suspend fun foregroundInfo(completed: Int, total: Int): ForegroundInfo {
        val context = applicationContext
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(Res.string.semantic_work_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val cancel = cancelIntent(context)
        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
            ),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_search)
            .setContentTitle(getString(title))
            .setContentIntent(openApp)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(total, completed, total == 0)
            .addAction(0, getString(Res.string.semantic_work_cancel), cancel)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(id.hashCode(), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(id.hashCode(), notification)
        }
    }

    private fun cancelIntent(context: Context): PendingIntent {
        val intent = Intent(context, SemanticWorkCancelReceiver::class.java)
            .putExtra(EXTRA_IS_MODEL, this is SemanticModelDownloadWorker)
            .apply { inputData.getString(VAULT_ID)?.let { putExtra(EXTRA_VAULT_ID, it) } }
        return PendingIntent.getBroadcast(
            context,
            id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val CHANNEL_ID = "semantic_search_tasks"
        const val EXTRA_VAULT_ID = "cancel_vault_id"
        const val EXTRA_IS_MODEL = "cancel_is_model"
    }
}
