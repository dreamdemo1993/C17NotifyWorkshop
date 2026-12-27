package com.c17.notify.workshop.diagnostics

import android.util.Log
import com.c17.notify.workshop.core.ModuleInfo
import com.c17.notify.workshop.rules.RuleStore

internal enum class DiagnosticLevel(val priority: Int) {
    Debug(Log.DEBUG),
    Info(Log.INFO),
    Warning(Log.WARN),
    Error(Log.ERROR),
}

internal enum class DiagnosticEvent(val id: String) {
    ModuleLoaded("module.loaded"),
    ProcessIgnored("module.process_ignored"),
    LifecycleDetached("module.lifecycle_detached"),
    MemberMissing("hook.member_missing"),
    HookInstalled("hook.installed"),
    HookInstallFailed("hook.install_failed"),
    HookRuntimeFailed("hook.runtime_failed"),
    IconRenderClamped("icon.render_clamped"),
    ThemeIconBlank("theme.icon_blank"),
    ThemeChanged("theme.changed"),
    IconReapplied("icon.reapplied"),
    PublicIconStability("icon.public_stability"),
    UnlockAvatarReevaluate("icon.unlock_avatar_reevaluate"),
    PanelRowSkipped("icon.row_skipped"),
    HostAvatarYield("icon.host_avatar_yield"),
    HostAvatarReplace("icon.host_avatar_replace"),
    HostAvatarProbe("icon.host_avatar_probe"),
    PackageIconResolved("icon.package_icon_resolved"),
    SharedIconDataProbe("icon.shared_data_probe"),
    FluidTextIntentTarget("fluid.text_intent_target"),
    FluidTextIntentProbe("fluid.text_intent_probe"),
    FluidTextIntentCard("fluid.text_intent_card"),
    FluidTextIntentImageSource("fluid.text_intent_image_source"),
    FluidTextIntentMatched("fluid.text_intent_matched"),
    FluidTextIntentApplied("fluid.text_intent_applied"),
    FluidTextIntentAppRedirect("fluid.text_intent_app_redirect"),
    FluidTextIntentCardTitle("fluid.text_intent_card_title"),
    FluidTextIntentSkipped("fluid.text_intent_skipped"),
    McsFluidCloudProbe("mcs.fluid_cloud_probe"),
    McsFluidCloudApplied("mcs.fluid_cloud_applied"),
    McsFluidCloudSkipped("mcs.fluid_cloud_skipped"),
    GameAssistantIconReplaced("games.icon_replaced"),
    GameAssistantIconSkipped("games.icon_skipped"),
    GameAssistantIconSelfCheck("games.icon_selfcheck"),
    GameAssistantHookResolved("games.hook_resolved"),
    GameAssistantCellBind("games.cell_bind"),
    GameAssistantWatchdog("games.watchdog"),
    GameAssistantSlotProbe("games.slot_probe"),
    ConfigLoaded("config.loaded"),
    ConfigLoadFailed("config.load_failed"),
    ConfigPublished("config.published"),
    ConfigPublishFailed("config.publish_failed"),
    AppCallbackFailed("app.callback_failed"),
    RulesDownloaded("rules.downloaded"),
    RulesDownloadFailed("rules.download_failed"),
    RulesParseFailed("rules.parse_failed"),
    RulesLoadFailed("rules.load_failed"),
    InstalledPackagesReadFailed("rules.installed_packages_read_failed"),
    IconDecodeFailed("rules.icon_decode_failed"),
    RulesSaveFailed("rules.save_failed"),
    ServiceConnected("service.connected"),
    ServiceDisconnected("service.disconnected"),
    ServiceQueryFailed("service.query_failed"),
    SystemInfoReadFailed("system_info.read_failed"),
    SystemUiRestarted("systemui.restarted"),
    SystemUiRestartFailed("systemui.restart_failed"),
    SystemUiHeapPressure("systemui.heap_pressure"),
}

internal sealed interface OccurrencePolicy {
    data object Always : OccurrencePolicy

    data class Once(val scope: String) : OccurrencePolicy

    data class RateLimited(
        val scope: String,
        val intervalMillis: Long,
    ) : OccurrencePolicy
}

internal data class DiagnosticRecord(
    val level: DiagnosticLevel,
    val event: DiagnosticEvent,
    val message: String,
    val cause: Throwable? = null,
    val attributes: Map<String, Any?> = emptyMap(),
) {
    fun render(): String = buildString {
        append("event=").append(event.id)
        attributes.toSortedMap().forEach { (key, value) ->
            val safeValue = when (key) {
                "key", "notificationKey", "notification_key", "sbnKey" -> "[redacted]"
                else -> value
            }
            append(' ').append(key).append('=').append(safeValue.toLogValue())
        }
        append(" message=").append(message.toLogValue())
    }

    private fun Any?.toLogValue(): String = when (this) {
        null -> "null"
        is Number, is Boolean -> toString()
        else -> '"' + (
            toString()
                .take(MAX_VALUE_LENGTH)
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", "\\r")
                .replace("\n", "\\n")
                .replace("\t", "\\t")
                .replace(CONTROL_CHARACTER) { match ->
                    "\\u" + match.value.single().code.toString(16).padStart(4, '0')
                }
            ) + '"'
    }

    private companion object {
        const val MAX_VALUE_LENGTH = 512
        val CONTROL_CHARACTER = Regex("[\\u0000-\\u001f\\u007f]")
    }
}

internal fun interface DiagnosticSink {
    fun write(record: DiagnosticRecord)
}

internal class Diagnostics(
    private val sink: DiagnosticSink,
    /** Master switch: when false, no DiagnosticRecord is emitted at all, including Error. */
    private val isEnabled: () -> Boolean = { true },
    private val elapsedRealtime: () -> Long = { System.nanoTime() / NANOS_PER_MILLISECOND },
) {
    // Notification keys churn for the lifetime of SystemUI. Evicted scopes can log again.
    private class ScopeCache<T> : LinkedHashMap<String, T>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, T>): Boolean =
            size > MAX_SCOPES
    }

    private val emittedOnce = ScopeCache<Unit>()
    private val lastEmission = ScopeCache<Long>()

    /**
     * Development-only diagnostics. R8 removes this entry point and its call sites from Release.
     */
    fun debug(
        event: DiagnosticEvent,
        message: String,
        attributes: Map<String, Any?>,
        occurrence: OccurrencePolicy,
    ) {
        report(
            level = DiagnosticLevel.Debug,
            event = event,
            message = message,
            attributes = attributes,
            occurrence = occurrence,
        )
    }

    fun report(
        level: DiagnosticLevel,
        event: DiagnosticEvent,
        message: String,
        cause: Throwable? = null,
        attributes: Map<String, Any?> = emptyMap(),
        occurrence: OccurrencePolicy = OccurrencePolicy.Always,
    ) {
        if (!isEnabled()) return
        if (!shouldEmit(event, occurrence)) return
        sink.write(
            DiagnosticRecord(
                level = level,
                event = event,
                message = message,
                cause = cause,
                attributes = attributes,
            )
        )
    }

    fun isLoggingEnabled(): Boolean = isEnabled()

    private fun shouldEmit(event: DiagnosticEvent, occurrence: OccurrencePolicy): Boolean = when (occurrence) {
        OccurrencePolicy.Always -> true
        is OccurrencePolicy.Once -> synchronized(emittedOnce) {
            emittedOnce.put("${event.id}:${occurrence.scope}", Unit) == null
        }
        is OccurrencePolicy.RateLimited -> {
            require(occurrence.intervalMillis >= 0L) { "intervalMillis must not be negative" }
            val key = "${event.id}:${occurrence.scope}"
            synchronized(lastEmission) {
                val now = elapsedRealtime()
                val previous = lastEmission[key]
                if (previous == null || now - previous >= occurrence.intervalMillis) {
                    lastEmission[key] = now
                    true
                } else {
                    false
                }
            }
        }
    }

    private companion object {
        const val MAX_SCOPES = 1_024
        const val NANOS_PER_MILLISECOND = 1_000_000L
    }
}

internal class AndroidLogSink(
    private val tag: String = ModuleInfo.LOG_TAG,
) : DiagnosticSink {
    override fun write(record: DiagnosticRecord) {
        val message = record.cause?.let {
            record.render() + '\n' + Log.getStackTraceString(it)
        } ?: record.render()
        Log.println(record.level.priority, tag, message)
    }
}

internal object AppDiagnostics {
    val logger = Diagnostics(
        AndroidLogSink(),
        isEnabled = { RuleStore.detailedDiagnosticsEnabled() },
    )
}
