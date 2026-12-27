package com.c17.notify.workshop.ui.home

import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.c17.notify.workshop.R
import com.c17.notify.workshop.core.LauncherIconController
import com.c17.notify.workshop.diagnostics.AppDiagnostics
import com.c17.notify.workshop.diagnostics.DiagnosticEvent
import com.c17.notify.workshop.diagnostics.DiagnosticLevel
import com.c17.notify.workshop.diagnostics.OccurrencePolicy
import com.c17.notify.workshop.framework.MainThreadCallbacks
import com.c17.notify.workshop.framework.RemoteConfigCoordinator
import com.c17.notify.workshop.framework.RemoteRuleMirror
import com.c17.notify.workshop.framework.SystemUiRestarter
import com.c17.notify.workshop.framework.XposedServiceBridge
import com.c17.notify.workshop.rules.IconRule
import com.c17.notify.workshop.rules.RuleSourceConfig
import com.c17.notify.workshop.rules.RuleStore
import com.c17.notify.workshop.ui.main.C17NotifyWorkshopRoot
import com.c17.notify.workshop.ui.rules.InstalledAppChoice
import com.c17.notify.workshop.ui.rules.InstalledPackageInventory
import com.c17.notify.workshop.ui.rules.InstalledPackageSnapshot
import com.c17.notify.workshop.ui.rules.RuleListState
import com.c17.notify.workshop.ui.theme.C17NotifyWorkshopAppTheme
import com.c17.notify.workshop.ui.theme.ThemeConfig
import com.c17.notify.workshop.ui.theme.readThemeConfig
import io.github.libxposed.service.XposedService
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

class HomeActivity : ComponentActivity() {

    private var uiState by mutableStateOf(HomeScreenState())
    private var themeConfig by mutableStateOf(ThemeConfig())
    private var ruleState by mutableStateOf(RuleListState())
    private var currentService: XposedService? = null
    private val loadRequest = AtomicLong()
    private var ruleEdits = 0L
    private var requestedGeneration = -1L
    private val ruleLoader = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "rule-list-loader")
    }

    private val frameworkListener = object : XposedServiceBridge.Listener {
        override fun onServiceChanged(service: XposedService?) {
            refreshLocalState(currentService = service)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        themeConfig = readThemeConfig(this)
        refreshLocalState(currentService = XposedServiceBridge.getCurrentService())

        enableEdgeToEdge()
        setContent {
            LaunchedEffect(RuleSyncSession.savedGeneration) {
                if (requestedGeneration != RuleSyncSession.savedGeneration) loadRules()
            }
            C17NotifyWorkshopAppTheme(themeConfig = themeConfig) {
                C17NotifyWorkshopRoot(
                    homeState = uiState.copy(
                        syncStage = RuleSyncSession.stage,
                        syncProgress = RuleSyncSession.progress,
                    ),
                    ruleState = ruleState,
                    themeConfig = themeConfig,
                    onThemeConfigChange = { themeConfig = it },
                    onSyncRules = ::syncRules,
                    onRestartSystemUi = ::performRestartSystemUi,
                    onRulesEnabledChange = ::setRulesEnabled,
                    onPanelIconReplacementEnabledChange = ::setPanelIconReplacementEnabled,
                    onLockScreenCapsuleIconReplacementEnabledChange =
                        ::setLockScreenCapsuleIconReplacementEnabled,
                    onMediaNotifyIconEnabledChange = ::setMediaNotifyIconEnabled,
                    onFluidTextIntentAppMappingsChange = ::setFluidTextIntentAppMappings,
                    onMcsFluidCloudIconEnabledChange = ::setMcsFluidCloudIconEnabled,
                    onOplusPushSpecialHandlingEnabledChange = ::setOplusPushSpecialHandlingEnabled,
                    onPlaceholderIconEnabledChange = ::setPlaceholderIconEnabled,
                    onHostAvatarPriorityEnabledChange = ::setHostAvatarPriorityEnabled,
                    onLauncherIconHiddenChange = ::setLauncherIconHidden,
                    onDetailedDiagnosticsEnabledChange = ::setDetailedDiagnosticsEnabled,
                    onQueryChange = ::updateQuery,
                    onRuleEnabledChange = ::setRuleEnabled,
                    onRuleEnabledAllChange = ::setRuleEnabledAll,
                    onRuleAvatarPriorityChange = ::setRuleAvatarPriority,
                    onInstalledRulesEnabledAllChange = ::setInstalledRulesEnabledAll,
                    onRuleIconSourceChange = ::setRuleIconSource,
                    onBindUnadaptedApp = ::bindUnadaptedApp,
                )
            }
        }
    }

    private fun refreshLocalState(currentService: XposedService? = this.currentService) {
        val serviceSnapshot = XposedServiceBridge.snapshot(currentService)
        this.currentService = currentService.takeIf { serviceSnapshot != null }
        uiState = uiState.copy(
            frameworkConnection = serviceSnapshot?.let {
                FrameworkConnection(
                    name = it.frameworkName,
                    version = it.frameworkVersion,
                    apiVersion = it.apiVersion,
                    grantedScopes = it.scopes,
                )
            },
            config = RuleStore.moduleConfig,
            launcherIconHidden = LauncherIconController.isHidden(this),
        )
        ruleState = ruleState.copy(
            config = uiState.config,
            canEditConfig = uiState.canEditConfig,
        )
    }

    private fun updateRuleCounts() {
        val rules = ruleState.rules
        uiState = uiState.copy(
            rulesCount = rules.count { it.isLibraryEntry },
            enabledRulesCount = rules.count { it.isLibraryEntry && it.isEnabled },
            rulesUpdatedAt = RuleStore.rulesUpdatedAt,
        )
    }

    private fun setLauncherIconHidden(hidden: Boolean, onShowMessage: (String) -> Unit) {
        if (hidden && requireFrameworkService(onShowMessage) == null) return
        runCatching { LauncherIconController.setHidden(this, hidden) }
            .onSuccess {
                val isHidden = LauncherIconController.isHidden(this)
                uiState = uiState.copy(
                    launcherIconHidden = isHidden,
                )
                if (isHidden) onShowMessage(getString(R.string.message_launcher_icon_hidden))
            }
            .onFailure { exception ->
                onShowMessage(
                    getString(
                        R.string.message_launcher_icon_update_failed,
                        exception.localizedMessage ?: getString(R.string.message_unknown_error),
                    )
                )
            }
    }

    private fun setDetailedDiagnosticsEnabled(enabled: Boolean, onShowMessage: (String) -> Unit) {
        val service = requireFrameworkService(onShowMessage) ?: return
        updateConfig(service, onShowMessage) { RuleStore.setDetailedDiagnosticsEnabled(enabled) }
    }

    private fun setRulesEnabled(enabled: Boolean, onShowMessage: (String) -> Unit) {
        val service = requireFrameworkService(onShowMessage) ?: return
        updateConfig(service, onShowMessage) { RuleStore.setRulesEnabled(enabled) }
    }

    private fun setPanelIconReplacementEnabled(enabled: Boolean, onShowMessage: (String) -> Unit) {
        val service = requireFrameworkService(onShowMessage) ?: return
        updateConfig(service, onShowMessage) { RuleStore.setPanelIconReplacementEnabled(enabled) }
    }

    private fun setLockScreenCapsuleIconReplacementEnabled(
        enabled: Boolean,
        onShowMessage: (String) -> Unit,
    ) {
        val service = requireFrameworkService(onShowMessage) ?: return
        updateConfig(service, onShowMessage) {
            RuleStore.setLockScreenCapsuleIconReplacementEnabled(enabled)
        }
    }

    private fun setOplusPushSpecialHandlingEnabled(enabled: Boolean, onShowMessage: (String) -> Unit) {
        val service = requireFrameworkService(onShowMessage) ?: return
        updateConfig(service, onShowMessage) { RuleStore.setOplusPushSpecialHandlingEnabled(enabled) }
    }

    private fun setMediaNotifyIconEnabled(enabled: Boolean, onShowMessage: (String) -> Unit) {
        val service = requireFrameworkService(onShowMessage) ?: return
        updateConfig(service, onShowMessage) { RuleStore.setMediaNotifyIconEnabled(enabled) }
    }

    private fun setFluidTextIntentAppMappings(
        mappings: Map<String, String>,
        onShowMessage: (String) -> Unit,
    ) {
        val service = requireFrameworkService(onShowMessage) ?: return
        updateConfig(service, onShowMessage) {
            RuleStore.setFluidTextIntentAppMappings(mappings)
        }
    }

    private fun setMcsFluidCloudIconEnabled(enabled: Boolean, onShowMessage: (String) -> Unit) {
        val service = requireFrameworkService(onShowMessage) ?: return
        updateConfig(service, onShowMessage) { RuleStore.setMcsFluidCloudIconEnabled(enabled) }
    }

    private fun setPlaceholderIconEnabled(enabled: Boolean, onShowMessage: (String) -> Unit) {
        val service = requireFrameworkService(onShowMessage) ?: return
        updateConfig(service, onShowMessage) { RuleStore.setPlaceholderIconEnabled(enabled) }
    }

    private fun setHostAvatarPriorityEnabled(enabled: Boolean, onShowMessage: (String) -> Unit) {
        val service = requireFrameworkService(onShowMessage) ?: return
        updateConfig(service, onShowMessage) { RuleStore.setHostAvatarPriorityEnabled(enabled) }
    }

    private fun updateConfig(
        service: XposedService,
        onShowMessage: (String) -> Unit,
        mutation: () -> Unit,
    ) {
        RemoteConfigCoordinator.update(
            service = service,
            mutation = mutation,
            onLocalSaved = {
                if (!isDestroyed) refreshLocalState()
            },
            onResult = { result ->
                if (!isDestroyed && result is RemoteRuleMirror.PublishResult.Failed) {
                    onShowMessage(
                        getString(R.string.message_settings_apply_failed, result.failure.userMessage)
                    )
                }
            },
        )
    }

    private fun updateRuleConfig(
        service: XposedService,
        onShowMessage: (String) -> Unit,
        mutation: () -> Unit,
        onResult: ((RemoteRuleMirror.PublishResult) -> Unit)? = null,
        onSaved: () -> Unit,
    ) {
        RemoteConfigCoordinator.update(
            service = service,
            mutation = mutation,
            onLocalSaved = localSaved@{
                if (isDestroyed) return@localSaved
                ruleEdits++
                onSaved()
                ruleState = ruleState.copy(config = RuleStore.moduleConfig)
            },
            onResult = { result ->
                if (!isDestroyed) {
                    if (onResult != null) onResult(result) else showRulePublishFailure(result, onShowMessage)
                }
            },
        )
    }

    private fun syncRules(source: RuleSourceConfig, onShowMessage: (String) -> Unit) {
        requireFrameworkService(onShowMessage) ?: return
        RuleSyncSession.start(applicationContext, source)
    }

    private fun performRestartSystemUi(onShowMessage: (String) -> Unit) {
        val service = currentService
        if (service == null) {
            onShowMessage(getString(R.string.message_service_unavailable))
            return
        }
        RemoteConfigCoordinator.publish(service) { mirrorResult ->
            when (mirrorResult) {
                is RemoteRuleMirror.PublishResult.Published -> restartSystemUiDirectly(onShowMessage)
                is RemoteRuleMirror.PublishResult.Failed -> onShowMessage(
                    getString(R.string.message_settings_not_applied, mirrorResult.failure.userMessage)
                )
            }
        }
    }

    private fun restartSystemUiDirectly(onShowMessage: (String) -> Unit) {
        SystemUiRestarter.restartSystemUi { result ->
            result.onSuccess { outcome ->
                onShowMessage(getString(restartRequestedMessageRes(outcome)))
            }.onFailure {
                val userMessage = (it as? SystemUiRestarter.RestartFailure)?.userMessage
                    ?: getString(R.string.message_restart_failed_generic)
                onShowMessage(
                    getString(R.string.message_restart_failed, userMessage)
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        XposedServiceBridge.addListener(frameworkListener)
        // Packages and accessible profiles may have changed while the activity was stopped.
        loadRules()
    }

    override fun onStop() {
        XposedServiceBridge.removeListener(frameworkListener)
        super.onStop()
    }

    private fun requireFrameworkService(onShowMessage: (String) -> Unit): XposedService? {
        val service = currentService
        if (service == null) {
            onShowMessage(getString(R.string.message_service_unavailable))
        }
        return service
    }

    private fun loadRules() {
        val request = loadRequest.incrementAndGet()
        val edits = ruleEdits
        requestedGeneration = RuleSyncSession.savedGeneration
        try {
            ruleLoader.execute {
                if (request != loadRequest.get()) return@execute
                val rules = try {
                    RuleStore.rules
                } catch (exception: Exception) {
                    reportRuleLoadFailure(exception)
                    MainThreadCallbacks.dispatch("rule_list_load") {
                        if (request == loadRequest.get() && !isDestroyed) {
                            ruleState = ruleState.copy(isLoading = false, loadFailed = true)
                        }
                    }
                    return@execute
                }
                val packages = rules.mapTo(linkedSetOf()) { it.packageName }
                val applications = readCurrentApplications()
                val installedPackages = if (applications != null) {
                    readInstalledPackages(packages, applications)
                } else InstalledPackageSnapshot(emptySet(), available = false)
                val unadaptedApps = readUnadaptedInstalledApps(packages, applications.orEmpty())
                MainThreadCallbacks.dispatch("rule_list_load") {
                    if (request == loadRequest.get() && !isDestroyed) {
                        if (edits != ruleEdits) {
                            // Never overwrite a switch changed while the package scan was running.
                            loadRules()
                            return@dispatch
                        }
                        ruleState = ruleState.copy(
                            rules = rules,
                            installedPackageNames = installedPackages.names,
                            installedPackagesKnown = installedPackages.available,
                            unadaptedInstalledApps = unadaptedApps,
                            config = RuleStore.moduleConfig,
                            isLoading = false,
                            loadFailed = false,
                        )
                        updateRuleCounts()
                    }
                }
            }
        } catch (exception: Exception) {
            reportRuleLoadFailure(exception)
            MainThreadCallbacks.dispatch("rule_list_load") {
                if (request == loadRequest.get() && !isDestroyed) {
                    ruleState = ruleState.copy(isLoading = false, loadFailed = true)
                }
            }
        }
    }

    private fun reportRuleLoadFailure(exception: Exception) {
        AppDiagnostics.logger.report(
            level = DiagnosticLevel.Error,
            event = DiagnosticEvent.RulesLoadFailed,
            message = "Unable to load rules for the management screen",
            cause = exception,
            attributes = mapOf("phase" to "rule_list"),
            occurrence = OccurrencePolicy.Once("rule-list"),
        )
    }

    @Suppress("DEPRECATION")
    private fun readCurrentApplications(): List<ApplicationInfo>? = try {
        packageManager.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS)
    } catch (exception: Exception) {
        AppDiagnostics.logger.report(
            level = DiagnosticLevel.Warning,
            event = DiagnosticEvent.InstalledPackagesReadFailed,
            message = "Unable to list current user applications",
            cause = exception,
            occurrence = OccurrencePolicy.Once("rule-list-current-user"),
        )
        null
    }

    private fun readInstalledPackages(
        rulePackageNames: Set<String>,
        applications: List<ApplicationInfo>,
    ): InstalledPackageSnapshot = try {
        val launcherApps by lazy(LazyThreadSafetyMode.NONE) {
            checkNotNull(getSystemService(LauncherApps::class.java)) {
                "LauncherApps service is unavailable"
            }
        }
        InstalledPackageInventory.collect(
            rulePackageNames = rulePackageNames,
            readCurrentUserPackages = { applications.mapTo(mutableSetOf()) { it.packageName } },
            readAccessibleProfiles = { launcherApps.profiles.filterNot { it == android.os.Process.myUserHandle() } },
            isInstalledForProfile = { packageName, profile ->
                try {
                    launcherApps.getApplicationInfo(
                        packageName,
                        PackageManager.MATCH_DISABLED_COMPONENTS,
                        profile,
                    ) != null
                } catch (_: PackageManager.NameNotFoundException) {
                    false
                }
            },
        )
    } catch (exception: Exception) {
        AppDiagnostics.logger.report(
            level = DiagnosticLevel.Warning,
            event = DiagnosticEvent.InstalledPackagesReadFailed,
            message = "Unable to group rules by installed packages",
            cause = exception,
            occurrence = OccurrencePolicy.Once("rule-list"),
        )
        InstalledPackageSnapshot(names = emptySet(), available = false)
    }

    private fun readUnadaptedInstalledApps(
        rulePackageNames: Set<String>,
        applications: List<ApplicationInfo>,
    ): List<InstalledAppChoice> = try {
        applications
            .asSequence()
            .filter { it.packageName !in rulePackageNames }
            .map { application ->
                val label = try {
                    packageManager.getApplicationLabel(application).toString()
                        .ifBlank { application.packageName }
                } catch (_: Exception) {
                    application.packageName
                }
                InstalledAppChoice(packageName = application.packageName, label = label)
            }
            .sortedBy { it.label.lowercase(Locale.getDefault()) }
            .toList()
    } catch (exception: Exception) {
        AppDiagnostics.logger.report(
            level = DiagnosticLevel.Warning,
            event = DiagnosticEvent.InstalledPackagesReadFailed,
            message = "Unable to list unadapted installed applications",
            cause = exception,
            occurrence = OccurrencePolicy.Once("rule-list-unadapted"),
        )
        emptyList()
    }

    private fun updateQuery(query: String) {
        ruleState = ruleState.copy(query = query)
    }

    private fun setRuleEnabled(rule: IconRule, enabled: Boolean, onShowMessage: (String) -> Unit) {
        val service = requireFrameworkService(onShowMessage) ?: return
        updateRuleConfig(
            service = service,
            onShowMessage = onShowMessage,
            mutation = { RuleStore.setRuleEnabled(rule.packageName, enabled) },
        ) {
            ruleState = ruleState.copy(
                rules = ruleState.rules.mapRule(rule.packageName) { it.copy(isEnabled = enabled) },
            )
            updateRuleCounts()
        }
    }

    private fun setRuleAvatarPriority(rule: IconRule, enabled: Boolean, onShowMessage: (String) -> Unit) {
        val service = requireFrameworkService(onShowMessage) ?: return
        updateRuleConfig(
            service = service,
            onShowMessage = onShowMessage,
            mutation = { RuleStore.setRuleAvatarPriority(rule.packageName, enabled) },
        ) {}
    }

    private fun setRuleEnabledAll(rule: IconRule, enabledAll: Boolean, onShowMessage: (String) -> Unit) {
        val service = requireFrameworkService(onShowMessage) ?: return
        updateRuleConfig(
            service = service,
            onShowMessage = onShowMessage,
            mutation = { RuleStore.setRuleEnabledAll(rule.packageName, enabledAll) },
        ) {
            ruleState = ruleState.copy(
                rules = ruleState.rules.mapRule(rule.packageName) { it.copy(isEnabledAll = enabledAll) },
            )
        }
    }

    private fun setInstalledRulesEnabledAll(enabledAll: Boolean, onShowMessage: (String) -> Unit) {
        val service = requireFrameworkService(onShowMessage) ?: return
        val packageNames = ruleState.installedEnabledRulePackageNames
        if (packageNames.isEmpty()) return
        updateRuleConfig(
            service = service,
            onShowMessage = onShowMessage,
            mutation = { RuleStore.setRulesEnabledAll(packageNames, enabledAll) },
            onSaved = {
                ruleState = ruleState.copy(
                    rules = ruleState.rules.map { rule ->
                        if (rule.packageName in packageNames) rule.copy(isEnabledAll = enabledAll) else rule
                    },
                )
            },
            onResult = { result ->
                when (result) {
                    is RemoteRuleMirror.PublishResult.Published -> onShowMessage(
                        getString(
                            if (enabledAll) {
                                R.string.message_installed_rules_enabled_all
                            } else {
                                R.string.message_installed_rules_disabled_all
                            },
                            packageNames.size,
                        )
                    )
                    is RemoteRuleMirror.PublishResult.Failed -> showRulePublishFailure(result, onShowMessage)
                }
            },
        )
    }

    private fun setRuleIconSource(
        rule: IconRule,
        sourcePackage: String?,
        onShowMessage: (String) -> Unit,
    ) {
        val service = requireFrameworkService(onShowMessage) ?: return
        updateRuleConfig(
            service = service,
            onShowMessage = onShowMessage,
            mutation = { RuleStore.setRuleIconSource(rule.packageName, sourcePackage) },
        ) {
            loadRules()
        }
    }

    private fun bindUnadaptedApp(
        app: InstalledAppChoice,
        sourcePackage: String,
        onShowMessage: (String) -> Unit,
    ) {
        val service = requireFrameworkService(onShowMessage) ?: return
        updateRuleConfig(
            service = service,
            onShowMessage = onShowMessage,
            mutation = {
                RuleStore.setRuleIconSource(
                    targetPackage = app.packageName,
                    sourcePackage = sourcePackage,
                    customName = app.label,
                )
            },
        ) {
            loadRules()
        }
    }

    private fun showRulePublishFailure(
        result: RemoteRuleMirror.PublishResult,
        onShowMessage: (String) -> Unit,
    ) {
        if (result is RemoteRuleMirror.PublishResult.Failed) {
            onShowMessage(
                getString(
                    R.string.message_settings_apply_failed,
                    result.failure.userMessage,
                )
            )
        }
    }

    private fun List<IconRule>.mapRule(
        packageName: String,
        transform: (IconRule) -> IconRule,
    ) = map { rule ->
        if (rule.packageName == packageName) transform(rule) else rule
    }

    override fun onDestroy() {
        loadRequest.incrementAndGet()
        ruleLoader.shutdownNow()
        super.onDestroy()
    }

}
