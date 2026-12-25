package com.example.looma.feature.agent.data.local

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
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.models_work_channel
import com.example.looma.shared.resources.models_work_download
import com.example.looma.shared.resources.semantic_work_cancel
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.jetbrains.compose.resources.getString

class GenerationModelDownloadWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    private var foreground = false
    private var lastUpdateAt: Long? = null

    override suspend fun doWork(): Result {
        val id = inputData.getString(MODEL_ID) ?: return Result.failure()
        val repository = (applicationContext as LoomaApp).agent.localModelRepository
        val name = repository.catalog.spec(id)?.name ?: return Result.failure()
        return try {
            foreground = publishForeground(name, 0)
            repository.runDownload(id) { progress -> updateProgress(name, progress) }
            Result.success()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Model download failed", error)
            if (error is IOException && runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }

    private suspend fun updateProgress(name: String, progress: Int) {
        val now = SystemClock.elapsedRealtime()
        val previous = lastUpdateAt
        if (previous != null && progress < 100 && now - previous < 400) return
        setProgress(workDataOf(PROGRESS to progress))
        if (foreground) foreground = publishForeground(name, progress)
        lastUpdateAt = now
    }

    private suspend fun publishForeground(name: String, progress: Int): Boolean = try {
        setForeground(foregroundInfo(name, progress))
        true
    } catch (error: IllegalStateException) {
        currentCoroutineContext().ensureActive()
        Log.w(TAG, "Foreground start unavailable", error)
        false
    }

    private suspend fun foregroundInfo(name: String, progress: Int): ForegroundInfo {
        val context = applicationContext
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(Res.string.models_work_channel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
            ),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(getString(Res.string.models_work_download, name))
            .setContentIntent(openApp)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, progress, progress == 0)
            .addAction(
                0,
                getString(Res.string.semantic_work_cancel),
                WorkManager.getInstance(context).createCancelPendingIntent(id),
            )
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(id.hashCode(), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(id.hashCode(), notification)
        }
    }

    companion object {
        const val MODEL_ID = "model_id"
        const val PROGRESS = "progress"
        private const val CHANNEL_ID = "model_downloads"
        private const val TAG = "GenerationModelWorker"
    }
}
