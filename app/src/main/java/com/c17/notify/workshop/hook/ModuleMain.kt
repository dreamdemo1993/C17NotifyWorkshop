package com.c17.notify.workshop.hook

import android.content.SharedPreferences
import com.c17.notify.workshop.BuildConfig
import com.c17.notify.workshop.core.ModuleInfo
import com.c17.notify.workshop.core.SystemPackages
import com.c17.notify.workshop.diagnostics.DiagnosticEvent
import com.c17.notify.workshop.diagnostics.DiagnosticLevel
import com.c17.notify.workshop.diagnostics.Diagnostics
import com.c17.notify.workshop.diagnostics.OccurrencePolicy
import com.c17.notify.workshop.hook.games.GameAssistantRuntime
import com.c17.notify.workshop.hook.mcs.McsFluidCloudHooks
import com.c17.notify.workshop.hook.metis.TextIntentSeedlingHooks
import com.c17.notify.workshop.hook.systemserver.SystemServerHooks
import com.c17.notify.workshop.hook.systemui.SystemUiRuntime
import com.c17.notify.workshop.rules.RuleStore
import com.highcapable.yukihookapi.YukiHook
import com.highcapable.yukihookapi.annotation.xposed.YukiHookLibXposedEntry
import com.highcapable.yukihookapi.hook.param.PackageParam
import com.highcapable.yukihookapi.hook.xposed.YukiHookXposedModule
import com.highcapable.yukihookapi.hook.xposed.bridge.event.registerFrameworkEvents
import com.highcapable.yukihookapi.hook.xposed.bridge.event.v101.onModuleLoaded

@YukiHookLibXposedEntry(
    minApiVersion = 102,
    targetApiVersion = 102,
    scope = [
        "system",
        SystemPackages.SYSTEM_UI,
        SystemPackages.GAME_ASSISTANT,
        SystemPackages.METIS,
        SystemPackages.MCS,
    ],
    staticScope = true,
)
object ModuleMain : YukiHookXposedModule {

    private var target = ProcessTarget.Ignore
    private var installed = false
    private lateinit var processName: String
    private lateinit var diagnostics: Diagnostics
    private lateinit var openConfigPreferences: () -> SharedPreferences
    private var diagnosticsPreferences: SharedPreferences? = null

    /**
     * Read the Settings -> 日志 master switch. Default off. The cached SharedPreferences instance
     * reflects the service's published config; reading it here lets the switch take effect without
     * any module-side event log being produced while it is off.
     */
    private fun detailedDiagnosticsEnabled(): Boolean {
        if (!::openConfigPreferences.isInitialized) return false
        val preferences = diagnosticsPreferences
            ?: runCatching { openConfigPreferences() }.getOrNull()?.also {
                diagnosticsPreferences = it
            }
            ?: return false
        return runCatching {
            preferences.getBoolean(RuleStore.KEY_DETAILED_DIAGNOSTICS_ENABLED, false)
        }.getOrDefault(false)
    }

    override fun onInit() {
        YukiHook.configure {
            debug = BuildConfig.DEBUG
            dataChannel = false
            logging { tag = ModuleInfo.LOG_TAG }
        }
        registerFrameworkEvents {
            onModuleLoaded { param ->
                processName = param.processName
                target = resolveProcessTarget(param.isSystemServer, param.processName)
                // Native SharedPreferences keeps the revision listener our publish protocol relies
                // on, so the factory stays on the framework API instead of the generic wrapper.
                openConfigPreferences = { getRemotePreferences(RuleStore.GROUP_CONFIG) }
                diagnostics = Diagnostics(
                    YukiHookDiagnosticSink(processName),
                    isEnabled = ::detailedDiagnosticsEnabled,
                )

                diagnostics.report(
                    level = DiagnosticLevel.Info,
                    event = DiagnosticEvent.ModuleLoaded,
                    message = "模块入口已路由",
                    attributes = mapOf(
                        "api" to YukiHook.Status.Executor.apiVersion,
                        "framework" to YukiHook.Status.Executor.name,
                        "target" to target.diagnosticName,
                    ),
                    occurrence = OccurrencePolicy.Once(processName),
                )
                if (target == ProcessTarget.Ignore) {
                    diagnostics.debug(
                        event = DiagnosticEvent.ProcessIgnored,
                        message = "当前进程不承载任何模块功能",
                        attributes = emptyMap(),
                        occurrence = OccurrencePolicy.Once(processName),
                    )
                }
            }
        }
    }

    override fun onHook() = YukiHook.encase {
        loadSystem {
            if (target == ProcessTarget.SystemServer) installTarget()
        }
        loadApp(SystemPackages.SYSTEM_UI) {
            if (target == ProcessTarget.SystemUiMain && isFirstApplication) installTarget()
        }
        loadApp(SystemPackages.GAME_ASSISTANT) {
            if (target == ProcessTarget.GameAssistant && isFirstApplication) installTarget()
        }
        loadApp(SystemPackages.METIS) {
            if (target == ProcessTarget.Metis && isFirstApplication) installTarget()
        }
        loadApp(SystemPackages.MCS) {
            if (target == ProcessTarget.Mcs && isFirstApplication) installTarget()
        }
    }

    private fun PackageParam.installTarget() {
        if (installed) return
        installed = true
        try {
            val loader = requireNotNull(hostClassLoader) { "Host ClassLoader is unavailable" }
            val hooks = HookRegistrar(this, diagnostics, processName)
            when (target) {
                ProcessTarget.SystemServer -> SystemServerHooks(
                    hooks = hooks,
                    diagnostics = diagnostics,
                ).install(loader)

                ProcessTarget.SystemUiMain -> SystemUiRuntime(
                    openConfigPreferences = openConfigPreferences,
                    sharedFiles = sharedFiles,
                    hostApplication = appContext,
                    hooks = hooks,
                    diagnostics = diagnostics,
                    processName = processName,
                ).install(loader)

                ProcessTarget.GameAssistant -> GameAssistantRuntime(
                    hooks = hooks,
                    diagnostics = diagnostics,
                    processName = processName,
                ).install(loader)

                ProcessTarget.Metis -> TextIntentSeedlingHooks(
                    hooks = hooks,
                    diagnostics = diagnostics,
                    appContext = appContext,
                    openConfigPreferences = openConfigPreferences,
                    processName = processName,
                ).install(loader)

                ProcessTarget.Mcs -> McsFluidCloudHooks(
                    hooks = hooks,
                    diagnostics = diagnostics,
                    appContext = appContext,
                    openConfigPreferences = openConfigPreferences,
                    processName = processName,
                    applicationReady = { block -> withApplicationReady { block(it) } },
                ).install(loader)

                ProcessTarget.Ignore -> Unit
            }
        } catch (exception: Exception) {
            diagnostics.installationFailure(
                scope = "${target.diagnosticName}:initialize",
                message = "进程 Hook 初始化失败：${target.diagnosticName}",
                cause = exception,
            )
        }
        // The generated entry owns lifecycle dispatch. Hot reload stays disabled (the default):
        // our hooks, config listeners and delayed UI work have a process lifetime.
    }
}

internal enum class ProcessTarget(val diagnosticName: String) {
    SystemServer("system_server"),
    SystemUiMain("systemui_main"),
    GameAssistant("games_main"),
    Metis("metis_main"),
    Mcs("mcs_main"),
    Ignore("ignore"),
}

internal fun resolveProcessTarget(
    isSystemServer: Boolean,
    processName: String,
): ProcessTarget = when {
    isSystemServer -> ProcessTarget.SystemServer
    processName == SystemPackages.SYSTEM_UI -> ProcessTarget.SystemUiMain
    processName == SystemPackages.GAME_ASSISTANT -> ProcessTarget.GameAssistant
    processName == SystemPackages.METIS ||
        processName == SystemPackages.METIS_TEXT_INTENT -> ProcessTarget.Metis
    processName == SystemPackages.MCS ||
        processName.startsWith("${SystemPackages.MCS}:") -> ProcessTarget.Mcs
    else -> ProcessTarget.Ignore
}
