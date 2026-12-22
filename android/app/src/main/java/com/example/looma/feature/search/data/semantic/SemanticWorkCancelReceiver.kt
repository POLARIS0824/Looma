package com.example.looma.feature.search.data.semantic

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.looma.LoomaApp
import com.example.looma.core.model.VaultId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class SemanticWorkCancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? LoomaApp ?: return
        val pending = goAsync()
        app.appScope.launch {
            try {
                if (intent.getBooleanExtra(SemanticSearchWorker.EXTRA_IS_MODEL, false)) {
                    app.search.semantic.cancelModelDownload()
                } else {
                    val vaultId = intent.getStringExtra(SemanticSearchWorker.EXTRA_VAULT_ID)
                        ?.let(::VaultId)
                        ?: return@launch
                    app.search.semantic.cancelIndex(vaultId)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }
}
