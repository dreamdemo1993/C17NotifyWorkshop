package com.c17.notify.workshop.ui.home

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.c17.notify.workshop.R
import com.c17.notify.workshop.framework.RemoteConfigCoordinator
import com.c17.notify.workshop.framework.RemoteRuleMirror
import com.c17.notify.workshop.framework.XposedServiceBridge
import com.c17.notify.workshop.rules.RuleRepository
import com.c17.notify.workshop.rules.RuleSourceConfig

/** Mirrors the process-wide sync job. Main-thread callbacks never retain an Activity or its snackbar. */
internal object RuleSyncSession {
    var stage by mutableStateOf(RuleSyncStage.Idle)
        private set
    var progress by mutableStateOf<RuleRepository.SyncProgress?>(null)
        private set
    var savedGeneration by mutableLongStateOf(0L)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    private var request = 0L

    fun acknowledge(displayed: String) {
        if (message == displayed) message = null
    }

    fun start(context: Context, source: RuleSourceConfig) {
        if (stage != RuleSyncStage.Idle) return
        val app = context.applicationContext
        val id = ++request
        message = null
        stage = RuleSyncStage.SyncingRules
        RuleRepository.syncRules(
            source = source,
            onProgress = {
                if (id == request && stage == RuleSyncStage.SyncingRules) progress = it
            },
        ) { result ->
            if (id != request) return@syncRules
            val sync = result.getOrElse { error ->
                val reason = (error as? RuleRepository.SyncFailure)?.userMessage
                    ?: app.getString(R.string.message_unknown_error)
                finish(app.getString(R.string.message_rules_update_failed, reason))
                return@syncRules
            }
            // Local storage is authoritative even if the service disconnected during download.
            savedGeneration++
            val suffix = if (sync.skipped > 0) {
                app.getString(R.string.message_rules_update_skipped_suffix, sync.skipped)
            } else ""
            val service = XposedServiceBridge.getCurrentService()
            if (service == null) {
                finish(app.getString(R.string.message_rules_update_service_unavailable, sync.count) + suffix)
                return@syncRules
            }
            stage = RuleSyncStage.MirroringRemote
            progress = null
            RemoteConfigCoordinator.publish(service) { mirror ->
                if (id != request) return@publish
                val text = when (mirror) {
                    is RemoteRuleMirror.PublishResult.Published ->
                        app.getString(R.string.message_rules_update_success, sync.count)
                    is RemoteRuleMirror.PublishResult.Failed -> app.getString(
                        R.string.message_rules_update_not_applied, sync.count, mirror.failure.userMessage,
                    )
                }
                finish(text + suffix)
            }
        }
    }

    private fun finish(text: String) {
        progress = null
        stage = RuleSyncStage.Idle
        message = text
    }
}
