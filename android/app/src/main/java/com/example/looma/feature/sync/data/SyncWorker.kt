package com.example.looma.feature.sync.data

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
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.looma.LoomaApp
import com.example.looma.MainActivity
import com.example.looma.R
import com.example.looma.core.model.VaultId
import com.example.looma.core.s3.S3ErrorKind
import com.example.looma.core.s3.S3Exception
import com.example.looma.feature.sync.data.SyncWork.Companion.COMPLETED
import com.example.looma.feature.sync.data.SyncWork.Companion.PHASE
import com.example.looma.feature.sync.data.SyncWork.Companion.TOTAL
import com.example.looma.feature.sync.data.SyncWork.Companion.VAULT_CHANGED
import com.example.looma.feature.sync.data.SyncWork.Companion.VAULT_ID
import com.example.looma.feature.sync.data.SyncWork.Companion.VAULT_PATH
import com.example.looma.feature.sync.domain.SyncPhase
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.settings_sync_phase_indexing
import com.example.looma.shared.resources.settings_sync_phase_local
import com.example.looma.shared.resources.settings_sync_phase_remote
import com.example.looma.shared.resources.settings_sync_phase_syncing
import com.example.looma.shared.resources.sync_work_cancel
import com.example.looma.shared.resources.sync_work_channel
import com.example.looma.shared.resources.sync_work_title
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

class SyncWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {

    private val repository get() = (applicationContext as LoomaApp).sync.repository
    private var foreground = false
    private var lastUpdateAt: Long? = null
    private var lastPhase: SyncPhase? = null

    override suspend fun doWork(): Result {
        val vaultId = inputData.getString(VAULT_ID) ?: return Result.failure()
        val vaultPath = inputData.getString(VAULT_PATH) ?: return Result.failure()
        val target = SyncVaultTarget(VaultId(vaultId), vaultPath)
        return try {
            foreground = publishForeground(SyncPhase.SCANNING_LOCAL, 0, 0)
            repository.runSync(target, ::updateProgress)
            Result.success()
        } catch (error: CancellationException) {
            throw error
        } catch (_: SyncVaultChangedException) {
            Result.failure(workDataOf(VAULT_CHANGED to true))
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            Log.w("SyncWorker", "Vault sync failed", error)
            val transient = error is S3Exception && (
                error.kind == S3ErrorKind.Network ||
                    error.kind == S3ErrorKind.RateLimited ||
                    error.kind == S3ErrorKind.ServerError
                )
            if (transient && runAttemptCount < 2) {
                Result.retry()
            } else {
                Result.failure()
            }
        }
    }

    private suspend fun publishForeground(phase: SyncPhase, completed: Int, total: Int): Boolean = try {
        setForeground(foregroundInfo(phase, completed, total))
        true
    } catch (error: IllegalStateException) {
        currentCoroutineContext().ensureActive()
        Log.w("SyncWorker", "Foreground start unavailable, continuing as scheduled work", error)
        false
    }

    private suspend fun updateProgress(phase: SyncPhase, completed: Int, total: Int) {
        val now = SystemClock.elapsedRealtime()
        val previous = lastUpdateAt
        val phaseChanged = phase != lastPhase
        val finished = total > 0 && completed >= total
        if (!phaseChanged && !finished && previous != null && now - previous < PROGRESS_THROTTLE_MS) return
        setProgress(
            workDataOf(
                PHASE to phase.name,
                COMPLETED to completed,
                TOTAL to total,
            ),
        )
        if (foreground) foreground = publishForeground(phase, completed, total)
        lastUpdateAt = now
        lastPhase = phase
    }

    private suspend fun foregroundInfo(phase: SyncPhase, completed: Int, total: Int): ForegroundInfo {
        val context = applicationContext
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(Res.string.sync_work_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val cancel = WorkManager.getInstance(context).createCancelPendingIntent(id)
        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
            ),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val contentText = resolveSyncPhaseText(phase, completed, total)
        val indeterminate = phase != SyncPhase.SYNCING || total == 0
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_cloud_sync)
            .setContentTitle(getString(Res.string.sync_work_title))
            .setContentText(contentText)
            .setContentIntent(openApp)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(total, completed, indeterminate)
            .addAction(0, getString(Res.string.sync_work_cancel), cancel)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(id.hashCode(), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(id.hashCode(), notification)
        }
    }

    companion object {
        private const val CHANNEL_ID = "vault_sync_tasks"
        private const val PROGRESS_THROTTLE_MS = 400L
    }
}

internal fun syncPhaseStringResource(phase: SyncPhase, total: Int): StringResource = when (phase) {
    SyncPhase.SCANNING_LOCAL -> Res.string.settings_sync_phase_local
    SyncPhase.LISTING_REMOTE -> Res.string.settings_sync_phase_remote
    SyncPhase.SYNCING -> if (total > 0) Res.string.settings_sync_phase_syncing else Res.string.sync_work_title
    SyncPhase.UPDATING_INDEX -> Res.string.settings_sync_phase_indexing
}

internal suspend fun resolveSyncPhaseText(phase: SyncPhase, completed: Int, total: Int): String {
    val res = syncPhaseStringResource(phase, total)
    return if (phase == SyncPhase.SYNCING && total > 0) {
        getString(res, completed, total)
    } else {
        getString(res)
    }
}
