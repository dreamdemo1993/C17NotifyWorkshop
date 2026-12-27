package com.c17.notify.workshop.ui.about

import androidx.compose.foundation.background
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.c17.notify.workshop.BuildConfig
import com.c17.notify.workshop.R
import com.c17.notify.workshop.ui.component.AdaptiveTopAppBar
import com.c17.notify.workshop.ui.component.CardItem
import com.c17.notify.workshop.ui.component.GlassDialogTextButton
import com.c17.notify.workshop.ui.component.LocalPageBackdrop
import com.c17.notify.workshop.ui.component.TopBarBackdropProvider
import com.c17.notify.workshop.ui.component.blur.rememberBlurBackdrop
import com.c17.notify.workshop.ui.component.captureBackdrop
import com.c17.notify.workshop.ui.component.groupedCardItems
import com.c17.notify.workshop.ui.component.overScrollVertical
import com.c17.notify.workshop.ui.home.HomeScreenState
import com.c17.notify.workshop.ui.settings.HostAvatarSection
import com.c17.notify.workshop.ui.settings.ModuleSettingsSection
import com.c17.notify.workshop.ui.settings.FluidTextIntentAppMappingsScreen
import com.c17.notify.workshop.ui.theme.ThemeConfig
import com.c17.notify.workshop.ui.theme.LocalMistColors
import com.c17.notify.workshop.ui.theme.MistArrowRow
import com.c17.notify.workshop.ui.theme.MistCard
import com.c17.notify.workshop.ui.theme.MistDivider
import com.c17.notify.workshop.ui.theme.MistSectionTitle
import com.c17.notify.workshop.ui.theme.MistToggleRow
import com.c17.notify.workshop.ui.theme.mistColors
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavDisplayEffects
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.core.navBackStackOf
import top.yukonga.miuix.kmp.nav.core.rememberNavSystemCornerRadius
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

private sealed interface SettingsRoute : NavKey {
    data object Main : SettingsRoute
    data object ThemeSettings : SettingsRoute
    data object AboutDetails : SettingsRoute
    data object FluidTextIntentMappings : SettingsRoute
}

@Composable
fun AboutScreen(
    bottomPadding: Dp,
    homeState: HomeScreenState,
    themeConfig: ThemeConfig,
    onThemeConfigChange: (ThemeConfig) -> Unit,
    onPredictiveBackChange: (Boolean) -> Unit,
    onRulesEnabledChange: (Boolean) -> Unit,
    onPanelIconReplacementEnabledChange: (Boolean) -> Unit,
    onLockScreenCapsuleIconReplacementEnabledChange: (Boolean) -> Unit,
    onMediaNotifyIconEnabledChange: (Boolean) -> Unit,
    onFluidTextIntentAppMappingsChange: (Map<String, String>) -> Unit,
    onMcsFluidCloudIconEnabledChange: (Boolean) -> Unit,
    onOplusPushSpecialHandlingEnabledChange: (Boolean) -> Unit,
    onPlaceholderIconEnabledChange: (Boolean) -> Unit,
    onHostAvatarPriorityEnabledChange: (Boolean) -> Unit,
    onLauncherIconHiddenChange: (Boolean) -> Unit,
    onDetailedDiagnosticsEnabledChange: (Boolean) -> Unit,
    onRootNavigationChange: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val backStack = remember { navBackStackOf(SettingsRoute.Main) }
    val isRootNavigation by remember {
        derivedStateOf { backStack.size <= 1 }
    }
    LaunchedEffect(isRootNavigation) {
        onRootNavigationChange(isRootNavigation)
    }
    NavDisplay(
        backStack = backStack,
        modifier = Modifier.fillMaxSize(),
        onBack = { backStack.removeLastOrNull() },
        effects = NavDisplayEffects(
            cornerClipRadius = rememberNavSystemCornerRadius(),
            backdropColor = MiuixTheme.colorScheme.surface,
        ),
    ) {
        entry<SettingsRoute.Main> {
            SettingsMainScreen(
                bottomPadding = bottomPadding,
                homeState = homeState,
                onRulesEnabledChange = onRulesEnabledChange,
                onPanelIconReplacementEnabledChange = onPanelIconReplacementEnabledChange,
                onLockScreenCapsuleIconReplacementEnabledChange =
                    onLockScreenCapsuleIconReplacementEnabledChange,
                onMediaNotifyIconEnabledChange = onMediaNotifyIconEnabledChange,
                onMcsFluidCloudIconEnabledChange = onMcsFluidCloudIconEnabledChange,
                onOplusPushSpecialHandlingEnabledChange = onOplusPushSpecialHandlingEnabledChange,
                onPlaceholderIconEnabledChange = onPlaceholderIconEnabledChange,
                onHostAvatarPriorityEnabledChange = onHostAvatarPriorityEnabledChange,
                onLauncherIconHiddenChange = onLauncherIconHiddenChange,
                onDetailedDiagnosticsEnabledChange = onDetailedDiagnosticsEnabledChange,
                onOpenThemeSettings = { backStack.add(SettingsRoute.ThemeSettings) },
                onOpenAboutDetails = { backStack.add(SettingsRoute.AboutDetails) },
                onOpenFluidTextIntentMappings = { backStack.add(SettingsRoute.FluidTextIntentMappings) },
            )
        }
        entry<SettingsRoute.ThemeSettings> {
            ThemeSettingsScreen(
                context = context,
                themeConfig = themeConfig,
                onThemeConfigChange = onThemeConfigChange,
                onPredictiveBackChange = onPredictiveBackChange,
                onBack = { backStack.removeLastOrNull() },
            )
        }
        entry<SettingsRoute.AboutDetails> {
            AboutDetailsScreen(
                onBack = { backStack.removeLastOrNull() },
                onOpenUrl = { url -> context.openUrl(url) },
            )
        }
        entry<SettingsRoute.FluidTextIntentMappings> {
            FluidTextIntentAppMappingsScreen(
                mappings = homeState.config.fluidTextIntentAppMappings,
                canEdit = homeState.canEditConfig,
                onMappingsChange = onFluidTextIntentAppMappingsChange,
                onBack = { backStack.removeLastOrNull() },
            )
        }
    }
}

@Composable
private fun SettingsMainScreen(
    bottomPadding: Dp,
    homeState: HomeScreenState,
    onRulesEnabledChange: (Boolean) -> Unit,
    onPanelIconReplacementEnabledChange: (Boolean) -> Unit,
    onLockScreenCapsuleIconReplacementEnabledChange: (Boolean) -> Unit,
    onMediaNotifyIconEnabledChange: (Boolean) -> Unit,
    onMcsFluidCloudIconEnabledChange: (Boolean) -> Unit,
    onOplusPushSpecialHandlingEnabledChange: (Boolean) -> Unit,
    onPlaceholderIconEnabledChange: (Boolean) -> Unit,
    onHostAvatarPriorityEnabledChange: (Boolean) -> Unit,
    onLauncherIconHiddenChange: (Boolean) -> Unit,
    onDetailedDiagnosticsEnabledChange: (Boolean) -> Unit,
    onOpenThemeSettings: () -> Unit,
    onOpenAboutDetails: () -> Unit,
    onOpenFluidTextIntentMappings: () -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    var confirmHide by remember { mutableStateOf(false) }
    val mappingCount = homeState.config.fluidTextIntentAppMappings.size
    GlassDialog(
        show = confirmHide,
        backdrop = LocalPageBackdrop.current,
        title = stringResource(R.string.label_hide_launcher_icon),
        summary = stringResource(R.string.dialog_hide_launcher_message),
        onDismissRequest = { confirmHide = false },
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassDialogTextButton(
                text = stringResource(R.string.common_cancel),
                onClick = { confirmHide = false },
                modifier = Modifier.weight(1f),
            )
            GlassDialogTextButton(
                text = stringResource(R.string.common_confirm),
                onClick = {
                    confirmHide = false
                    onLauncherIconHiddenChange(true)
                },
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Primary,
            )
        }
    }

    val colors = mistColors()
    val mappingSummary = if (mappingCount == 0) {
        stringResource(R.string.settings_mist_mapping_summary_none)
    } else {
        stringResource(R.string.settings_mist_mapping_summary_count, mappingCount)
    }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = colors.background,
        popupHost = {},
        topBar = {
            TopBarBackdropProvider(backdrop) {
                AdaptiveTopAppBar(
                    title = stringResource(R.string.tab_settings),
                    scrollBehavior = scrollBehavior,
                    mistRoot = true,
                )
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.background),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding(),
                bottom = maxOf(bottomPadding, innerPadding.calculateBottomPadding()) + 8.dp,
            ),
            overscrollEffect = null,
        ) {
            item(key = "mist_settings_enable") {
                Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)) {
                    MistCard(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = colors.accentSoft,
                        borderColor = colors.accentSoft,
                    ) {
                        MistToggleRow(
                            title = stringResource(R.string.label_icon_enhancement_enabled),
                            summary = stringResource(R.string.settings_mist_hero_summary),
                            checked = homeState.config.rulesEnabled,
                            enabled = homeState.canEditConfig,
                            onCheckedChange = onRulesEnabledChange,
                        )
                    }
                }
            }

            item { MistSectionTitle(title = stringResource(R.string.settings_mist_section_icons)) }
            item {
                Column(modifier = Modifier.padding(horizontal = 18.dp)) {
                    MistCard(modifier = Modifier.fillMaxWidth()) {
                        Column {
                            MistToggleRow(
                                title = stringResource(R.string.label_panel_icon_replacement_enabled),
                                checked = homeState.config.panelIconReplacementEnabled,
                                enabled = homeState.canEditConfig,
                                onCheckedChange = onPanelIconReplacementEnabledChange,
                            )
                            MistDivider()
                            MistToggleRow(
                                title = stringResource(R.string.label_lock_screen_capsule_icon_replacement_enabled),
                                checked = homeState.config.lockScreenCapsuleIconReplacementEnabled,
                                enabled = homeState.canEditConfig,
                                onCheckedChange = onLockScreenCapsuleIconReplacementEnabledChange,
                            )
                            MistDivider()
                            MistToggleRow(
                                title = stringResource(R.string.label_host_avatar_priority),
                                checked = homeState.config.hostAvatarPriorityEnabled,
                                enabled = homeState.canEditConfig,
                                onCheckedChange = onHostAvatarPriorityEnabledChange,
                            )
                        }
                    }
                }
            }

            item { MistSectionTitle(title = stringResource(R.string.section_feature_settings)) }
            item {
                Column(modifier = Modifier.padding(horizontal = 18.dp)) {
                    MistCard(modifier = Modifier.fillMaxWidth()) {
                        Column {
                            MistToggleRow(
                                title = stringResource(R.string.label_oplus_push_special_handling_enabled),
                                checked = homeState.config.oplusPushSpecialHandlingEnabled,
                                enabled = homeState.canEditConfig && homeState.config.rulesEnabled,
                                onCheckedChange = onOplusPushSpecialHandlingEnabledChange,
                            )
                            MistDivider()
                            MistToggleRow(
                                title = stringResource(R.string.label_placeholder_icon_enabled),
                                checked = homeState.config.placeholderIconEnabled,
                                enabled = homeState.canEditConfig && homeState.config.rulesEnabled,
                                onCheckedChange = onPlaceholderIconEnabledChange,
                            )
                        }
                    }
                }
            }

            item { MistSectionTitle(title = stringResource(R.string.settings_mist_section_fluid)) }
            item {
                Column(modifier = Modifier.padding(horizontal = 18.dp)) {
                    MistCard(modifier = Modifier.fillMaxWidth()) {
                        Column {
                            MistToggleRow(
                                title = stringResource(R.string.label_media_notify_icon_enabled),
                                checked = homeState.config.mediaNotifyIconEnabled,
                                enabled = homeState.canEditConfig && homeState.config.panelIconReplacementEnabled,
                                onCheckedChange = onMediaNotifyIconEnabledChange,
                            )
                            MistDivider()
                            MistToggleRow(
                                title = stringResource(R.string.settings_mist_fluid_title),
                                checked = homeState.config.mcsFluidCloudIconEnabled,
                                enabled = homeState.canEditConfig && homeState.config.panelIconReplacementEnabled,
                                onCheckedChange = onMcsFluidCloudIconEnabledChange,
                            )
                            MistDivider()
                            MistArrowRow(
                                title = stringResource(R.string.settings_mist_mapping_title),
                                value = if (mappingCount == 0) "" else mappingCount.toString(),
                                summary = mappingSummary,
                                onClick = onOpenFluidTextIntentMappings,
                            )
                        }
                    }
                }
            }

            item { MistSectionTitle(title = stringResource(R.string.settings_mist_section_appearance)) }
            item {
                Column(modifier = Modifier.padding(horizontal = 18.dp)) {
                    MistCard(modifier = Modifier.fillMaxWidth()) {
                        Column {
                            MistArrowRow(
                                title = stringResource(R.string.settings_theme_title),
                                summary = stringResource(R.string.settings_mist_theme_summary),
                                onClick = onOpenThemeSettings,
                            )
                            MistDivider()
                            MistToggleRow(
                                title = stringResource(R.string.label_hide_launcher_icon),
                                checked = homeState.launcherIconHidden,
                                enabled = homeState.launcherIconHidden || homeState.isModuleActive,
                                onCheckedChange = { hide ->
                                    if (hide) confirmHide = true else onLauncherIconHiddenChange(false)
                                },
                            )
                        }
                    }
                }
            }

            item { MistSectionTitle(title = stringResource(R.string.settings_mist_section_logs)) }
            item {
                Column(modifier = Modifier.padding(horizontal = 18.dp)) {
                    MistCard(modifier = Modifier.fillMaxWidth()) {
                        MistToggleRow(
                            title = stringResource(R.string.settings_mist_detailed_diagnostics_title),
                            summary = stringResource(R.string.settings_mist_detailed_diagnostics_summary),
                            checked = homeState.config.detailedDiagnosticsEnabled,
                            enabled = homeState.canEditConfig,
                            onCheckedChange = onDetailedDiagnosticsEnabledChange,
                        )
                    }
                }
            }

            item { MistSectionTitle(title = stringResource(R.string.settings_mist_section_about)) }
            item {
                Column(modifier = Modifier.padding(horizontal = 18.dp)) {
                    MistCard(modifier = Modifier.fillMaxWidth()) {
                        MistArrowRow(
                            title = stringResource(R.string.about_title),
                            value = BuildConfig.VERSION_NAME,
                            summary = stringResource(R.string.app_name),
                            onClick = onOpenAboutDetails,
                        )
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}

private fun Context.openUrl(url: String) {
    runCatching {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
