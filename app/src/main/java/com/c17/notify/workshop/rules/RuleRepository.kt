package com.c17.notify.workshop.rules

import com.c17.notify.workshop.diagnostics.AppDiagnostics
import com.c17.notify.workshop.diagnostics.DiagnosticEvent
import com.c17.notify.workshop.diagnostics.DiagnosticLevel
import com.c17.notify.workshop.framework.MainThreadCallbacks
import okhttp3.OkHttpClient
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

object RuleRepository {

    enum class SyncPhase {
        Manifests,
        Icons,
        Saving,
    }

    data class SyncProgress(
        val phase: SyncPhase,
        val done: Int,
        val total: Int,
    )

    data class SyncResult(
        val count: Int,
        val updatedAt: Long,
        val skipped: Int = 0,
    )

    sealed class SyncFailure(
        val code: String,
        val userMessage: String,
        message: String,
        cause: Exception? = null,
    ) : Exception(message, cause) {
        class Download(source: String, cause: Exception) : SyncFailure(
            code = "download",
            userMessage = "规则下载失败",
            message = "Unable to download $source rule catalog",
            cause = cause,
        )

        class InvalidPayload(cause: Exception) : SyncFailure(
            code = "invalid_payload",
            userMessage = "下载的规则数据无效",
            message = "Downloaded rule catalog is invalid",
            cause = cause,
        )

        /** The repository slug is not `owner/repository`, so no URL can be built at all. */
        class InvalidSource(repository: String) : SyncFailure(
            code = "invalid_source",
            userMessage = "规则存储库格式无效，应为 owner/repository",
            message = "Rule source repository '$repository' is not a valid owner/repository slug",
        )

        class LocalSave(cause: Exception) : SyncFailure(
            code = "local_save",
            userMessage = "规则保存失败",
            message = "Unable to save downloaded rule catalog",
            cause = cause,
        )

        class Busy : SyncFailure(
            code = "busy",
            userMessage = "规则同步正在进行中，请稍后再试",
            message = "Rule synchronization already in progress",
        )

        class Scheduling(cause: Exception) : SyncFailure(
            code = "schedule",
            userMessage = "规则同步任务无法调度",
            message = "Unable to schedule rule synchronization",
            cause = cause,
        )
    }

    private val syncing = AtomicBoolean(false)
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "rule-downloader")
    }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS)
        .build()

    fun syncRules(
        source: RuleSourceConfig,
        onProgress: (SyncProgress) -> Unit = {},
        onResult: (Result<SyncResult>) -> Unit,
    ) {
        if (!syncing.compareAndSet(false, true)) {
            deliver(Result.failure(SyncFailure.Busy()), onResult)
            return
        }
        try {
            executor.execute {
                // Only the coordinator publishes progress, never individual download workers.
                var lastEmit = 0L
                var lastPhase: SyncPhase? = null
                val reportProgress: (SyncProgress) -> Unit = { progress ->
                    val now = TimeUnit.NANOSECONDS.toMillis(System.nanoTime())
                    if (progress.phase != lastPhase || progress.done <= 0 ||
                        progress.done >= progress.total || now - lastEmit >= PROGRESS_INTERVAL_MS
                    ) {
                        lastEmit = now
                        lastPhase = progress.phase
                        MainThreadCallbacks.dispatch("rules_sync_progress") { onProgress(progress) }
                    }
                }
                val result = try {
                    Result.success(syncBlocking(source, reportProgress))
                } catch (exception: Exception) {
                    logFailure(exception)
                    Result.failure(exception)
                } finally {
                    syncing.set(false)
                }
                deliver(result, onResult)
            }
        } catch (exception: Exception) {
            syncing.set(false)
            val failure = SyncFailure.Scheduling(exception)
            logFailure(failure)
            deliver(Result.failure(failure), onResult)
        }
    }

    private fun deliver(result: Result<SyncResult>, callback: (Result<SyncResult>) -> Unit) {
        MainThreadCallbacks.dispatch("rules_sync") { callback(result) }
    }

    private fun syncBlocking(
        source: RuleSourceConfig,
        onProgress: (SyncProgress) -> Unit,
    ): SyncResult {
        if (!source.isValidRepository) {
            throw SyncFailure.InvalidSource(source.repository)
        }
        val plan = RuleSourcePlan(source)
        val merged = try {
            AnipRuleSource.sync(httpClient, plan, onProgress)
        } catch (exception: RuleRepository.SyncFailure) {
            throw exception
        } catch (exception: Exception) {
            throw SyncFailure.InvalidPayload(exception)
        }
        onProgress(SyncProgress(SyncPhase.Saving, 0, 0))
        val updatedAt = System.currentTimeMillis()
        val catalog = try {
            RuleStore.updateRules(merged.json, updatedAt)
        } catch (exception: RuleParseException) {
            throw SyncFailure.InvalidPayload(exception)
        } catch (exception: IllegalArgumentException) {
            throw SyncFailure.InvalidPayload(exception)
        } catch (exception: Exception) {
            throw SyncFailure.LocalSave(exception)
        }
        AppDiagnostics.logger.report(
            level = DiagnosticLevel.Info,
            event = DiagnosticEvent.RulesDownloaded,
            message = "Rule catalogs downloaded and validated",
            attributes = mapOf(
                "rules" to catalog.size,
                "skipped" to merged.skipped,
                "repository" to plan.repository,
                "source" to plan.winningLabel,
            ),
        )
        return SyncResult(count = catalog.size, updatedAt = updatedAt, skipped = merged.skipped)
    }

    private fun logFailure(exception: Exception) {
        val event = when (exception) {
            is SyncFailure.InvalidPayload -> DiagnosticEvent.RulesParseFailed
            is SyncFailure.LocalSave -> DiagnosticEvent.RulesSaveFailed
            else -> DiagnosticEvent.RulesDownloadFailed
        }
        AppDiagnostics.logger.report(
            level = DiagnosticLevel.Error,
            event = event,
            message = (exception as? SyncFailure)?.userMessage ?: "规则同步失败",
            cause = exception,
            attributes = mapOf(
                "failure" to ((exception as? SyncFailure)?.code ?: "unexpected"),
                "detail" to (exception.message ?: exception.javaClass.simpleName),
            ),
        )
    }

    private const val PROGRESS_INTERVAL_MS = 120L

}
