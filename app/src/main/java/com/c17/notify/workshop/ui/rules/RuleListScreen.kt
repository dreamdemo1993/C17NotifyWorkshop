package com.c17.notify.workshop.ui.rules

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.c17.notify.workshop.R
import com.c17.notify.workshop.rules.IconRule
import com.c17.notify.workshop.ui.component.AdaptiveTopAppBar
import com.c17.notify.workshop.ui.component.CardSegment
import com.c17.notify.workshop.ui.component.TopBarBackdropProvider
import com.c17.notify.workshop.ui.component.blur.rememberBlurBackdrop
import com.c17.notify.workshop.ui.component.captureBackdrop
import com.c17.notify.workshop.ui.component.overScrollVertical
import com.c17.notify.workshop.ui.component.glass.GlassIcons
import com.c17.notify.workshop.ui.theme.C17NotifyWorkshopTheme
import com.c17.notify.workshop.ui.theme.MistCard
import com.c17.notify.workshop.ui.theme.MistSectionTitle
import com.c17.notify.workshop.ui.theme.MistToggleRow
import com.c17.notify.workshop.ui.theme.mistColors
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SearchBar
import top.yukonga.miuix.kmp.basic.SearchBarDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavDisplayEffects
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.core.navBackStackOf
import top.yukonga.miuix.kmp.nav.core.rememberNavSystemCornerRadius
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/** Vertical gap between two grouped cards; rows inside one card have none. */
private val SECTION_SPACING = 12.dp

private sealed interface RuleListRoute : NavKey {
    data object List : RuleListRoute
    data class Detail(val packageName: String) : RuleListRoute
    data class IconPicker(val rule: IconRule) : RuleListRoute
    data class UnadaptedIconPicker(val app: InstalledAppChoice) : RuleListRoute
}

@Composable
internal fun RuleNavigationHost(
    state: RuleListState,
    onRuleIconSourceChange: (IconRule, String?, (String) -> Unit) -> Unit,
    onBindUnadaptedApp: (InstalledAppChoice, String, (String) -> Unit) -> Unit,
    onRuleEnabledChange: (IconRule, Boolean, (String) -> Unit) -> Unit,
    onRuleEnabledAllChange: (IconRule, Boolean, (String) -> Unit) -> Unit,
    onRuleAvatarPriorityChange: (IconRule, Boolean, (String) -> Unit) -> Unit,
    snackbarHostState: SnackbarHostState,
    onRootNavigationChange: (Boolean) -> Unit = {},
    content: @Composable (
        onOpenUnadaptedApp: (InstalledAppChoice) -> Unit,
        onOpenRule: (IconRule) -> Unit,
    ) -> Unit,
) {
    val backStack = remember { navBackStackOf(RuleListRoute.List) }
    val scope = rememberCoroutineScope()
    val isRootNavigation by remember {
        derivedStateOf { backStack.size <= 1 }
    }
    LaunchedEffect(isRootNavigation) {
        onRootNavigationChange(isRootNavigation)
    }

    fun showSnackbar(message: String) {
        scope.launch { snackbarHostState.showSnackbar(message) }
    }

    fun returnToList() {
        backStack.subList(1, backStack.size).clear()
    }

    fun navigate(route: RuleListRoute) {
        if (route !in backStack) backStack.add(route)
    }

    NavDisplay(
        backStack = backStack,
        modifier = Modifier.fillMaxSize(),
        onBack = { backStack.removeLastOrNull() },
        effects = NavDisplayEffects(
            cornerClipRadius = rememberNavSystemCornerRadius(),
        ),
    ) {
        entry<RuleListRoute.List> {
            content(
                { navigate(RuleListRoute.UnadaptedIconPicker(it)) },
                { navigate(RuleListRoute.Detail(it.packageName)) },
            )
        }
        entry<RuleListRoute.Detail> { route ->
            // Read the rule back out of the live state instead of the one captured at navigation
            // time: flipping a switch here republishes the state, and the screen must show the
            // value the store now holds.
            val rule = state.rules.firstOrNull { it.packageName == route.packageName }
            if (rule == null) {
                LaunchedEffect(route) { backStack.removeLastOrNull() }
            } else {
                RuleDetailScreen(
                    rule = rule,
                    rulesEnabled = state.config.rulesEnabled,
                    canEditConfig = state.canEditConfig,
                    avatarPriorityEnabled = state.config.hostAvatarPriorityEnabled,
                    avatarPriority = state.config.avatarPriorityPackages.contains(rule.packageName),
                    onEnabledChange = { onRuleEnabledChange(rule, it, ::showSnackbar) },
                    onEnabledAllChange = { onRuleEnabledAllChange(rule, it, ::showSnackbar) },
                    onAvatarPriorityChange = { onRuleAvatarPriorityChange(rule, it, ::showSnackbar) },
                    onChooseIcon = { navigate(RuleListRoute.IconPicker(rule)) },
                    onBack = { backStack.removeLastOrNull() },
                )
            }
        }
        entry<RuleListRoute.IconPicker> { route ->
            IconPickerScreen(
                targetAppName = route.rule.appName,
                targetPackageName = route.rule.packageName,
                currentSourcePackage = route.rule.iconSourcePackage,
                libraryRules = state.libraryRules,
                canClear = route.rule.hasManualIcon,
                onSelect = { source ->
                    returnToList()
                    onRuleIconSourceChange(route.rule, source.packageName, ::showSnackbar)
                },
                onClear = {
                    returnToList()
                    onRuleIconSourceChange(route.rule, null, ::showSnackbar)
                },
                onBack = { backStack.removeLastOrNull() },
            )
        }
        entry<RuleListRoute.UnadaptedIconPicker> { route ->
            IconPickerScreen(
                targetAppName = route.app.label,
                targetPackageName = route.app.packageName,
                currentSourcePackage = null,
                libraryRules = state.libraryRules,
                canClear = false,
                onSelect = { source ->
                    returnToList()
                    onBindUnadaptedApp(route.app, source.packageName, ::showSnackbar)
                },
                onClear = { backStack.removeLastOrNull() },
                onBack = { backStack.removeLastOrNull() },
            )
        }
    }
}

@Composable
fun RuleListScreen(
    state: RuleListState,
    onQueryChange: (String) -> Unit,
    onInstalledRulesEnabledAllChange: (Boolean, (String) -> Unit) -> Unit,
    bottomPadding: Dp,
    snackbarHostState: SnackbarHostState,
    onOpenUnadaptedApp: (InstalledAppChoice) -> Unit,
    onOpenRule: (IconRule) -> Unit = {},
) {
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    val scope = rememberCoroutineScope()

    fun showSnackbar(message: String) {
        scope.launch { snackbarHostState.showSnackbar(message) }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        popupHost = {},
        topBar = {
            TopBarBackdropProvider(backdrop) {
                AdaptiveTopAppBar(
                    title = stringResource(R.string.rules_title),
                    scrollBehavior = scrollBehavior,
                    mistRoot = true,
                )
            }
        },
    ) { innerPadding ->
        RuleListContent(
            state = state,
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding(),
                bottom = maxOf(bottomPadding, innerPadding.calculateBottomPadding()),
            ),
            scrollBehavior = scrollBehavior,
            backdrop = backdrop,
            onQueryChange = onQueryChange,
            onInstalledRulesEnabledAllChange = onInstalledRulesEnabledAllChange,
            onShowMessage = ::showSnackbar,
            onOpenUnadaptedApp = onOpenUnadaptedApp,
            onOpenRule = onOpenRule,
        )
    }
}

@Composable
private fun RuleListContent(
    state: RuleListState,
    contentPadding: PaddingValues,
    scrollBehavior: top.yukonga.miuix.kmp.basic.ScrollBehavior,
    backdrop: LayerBackdrop?,
    onQueryChange: (String) -> Unit,
    onInstalledRulesEnabledAllChange: (Boolean, (String) -> Unit) -> Unit,
    onShowMessage: (String) -> Unit,
    onOpenUnadaptedApp: (InstalledAppChoice) -> Unit,
    onOpenRule: (IconRule) -> Unit,
) {
    val colors = mistColors()
    var filter by remember { mutableStateOf(MistRuleFilter.Installed) }
    val canChooseIcon = state.canEditConfig && state.config.rulesEnabled
    val installedRules = remember(state.filteredRules, state.installedPackageNames) {
        state.filteredRules.filter { it.packageName in state.installedPackageNames }
    }
    val unadaptedApps = remember(state.unadaptedInstalledApps, state.query) {
        val keyword = state.query.trim().lowercase()
        if (keyword.isBlank()) state.unadaptedInstalledApps
        else state.unadaptedInstalledApps.filter {
            it.label.lowercase().contains(keyword) || it.packageName.lowercase().contains(keyword)
        }
    }
    val allRules = state.filteredRules
    val installedCount = remember(state.rules, state.installedPackageNames) {
        state.rules.count { it.packageName in state.installedPackageNames }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
        contentPadding = contentPadding,
        overscrollEffect = null,
    ) {
        item(key = "mist_search") {
            MistRuleSearchField(
                query = state.query,
                onQueryChange = onQueryChange,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
            )
        }
        item(key = "mist_filters") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MistFilterChip(
                    label = stringResource(R.string.rules_mist_filter_installed),
                    count = installedCount,
                    selected = filter == MistRuleFilter.Installed,
                    onClick = { filter = MistRuleFilter.Installed },
                    modifier = Modifier.weight(1f),
                )
                MistFilterChip(
                    label = stringResource(R.string.rules_mist_filter_unadapted),
                    count = state.unadaptedInstalledApps.size,
                    selected = filter == MistRuleFilter.Unadapted,
                    onClick = { filter = MistRuleFilter.Unadapted },
                    modifier = Modifier.weight(1f),
                )
                MistFilterChip(
                    label = stringResource(R.string.rules_mist_filter_all),
                    count = state.rules.size,
                    selected = filter == MistRuleFilter.All,
                    onClick = { filter = MistRuleFilter.All },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (state.isLoading || state.loadFailed || (state.rules.isEmpty() && state.query.isBlank())) {
            item(key = "mist_empty") {
                MistRulesEmptyCard(
                    query = state.query,
                    isLoading = state.isLoading,
                    loadFailed = state.loadFailed,
                )
            }
        } else {
            when (filter) {
                MistRuleFilter.Installed -> {
                    if (state.query.isBlank()) {
                        item(key = "mist_enabled_all") {
                            CardSegment(
                                isFirst = true,
                                isLast = true,
                                outerBottomPadding = 14.dp,
                            ) {
                                MistToggleRow(
                                    title = stringResource(R.string.label_installed_rules_enabled_all),
                                    checked = state.installedRulesEnabledAll,
                                    enabled = state.canEditConfig &&
                                        state.config.rulesEnabled &&
                                        state.installedEnabledRulePackageNames.isNotEmpty(),
                                    onCheckedChange = { onInstalledRulesEnabledAllChange(it, onShowMessage) },
                                )
                            }
                        }
                    }
                    item(key = "mist_installed_title") {
                        MistSectionTitle(
                            title = stringResource(R.string.rules_mist_filter_installed),
                            trailing = installedRules.size.toString(),
                        )
                    }
                    if (installedRules.isEmpty()) {
                        item(key = "mist_installed_empty") {
                            MistRulesEmptyCard(state.query, false, false)
                        }
                    } else {
                        itemsIndexed(installedRules, key = { _, rule -> "installed:${rule.packageName}" }) { index, rule ->
                            CardSegment(
                                isFirst = index == 0,
                                isLast = index == installedRules.lastIndex,
                                outerBottomPadding = if (index == installedRules.lastIndex) 14.dp else 0.dp,
                            ) {
                                MistRuleRow(rule = rule, onClick = { onOpenRule(rule) })
                            }
                        }
                    }
                }

                MistRuleFilter.Unadapted -> {
                    item(key = "mist_unadapted_title") {
                        MistSectionTitle(
                            title = stringResource(R.string.rules_mist_filter_unadapted),
                            trailing = unadaptedApps.size.toString(),
                        )
                    }
                    if (unadaptedApps.isEmpty()) {
                        item(key = "mist_unadapted_empty") {
                            MistRulesEmptyCard(query = state.query, isLoading = false, loadFailed = false)
                        }
                    } else {
                        itemsIndexed(unadaptedApps, key = { _, app -> "unadapted:${app.packageName}" }) { index, app ->
                            CardSegment(
                                isFirst = index == 0,
                                isLast = index == unadaptedApps.lastIndex,
                                outerBottomPadding = if (index == unadaptedApps.lastIndex) 14.dp else 0.dp,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = canChooseIcon) { onOpenUnadaptedApp(app) }
                                        .padding(horizontal = 18.dp, vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = app.label.ifBlank { app.packageName },
                                            color = colors.text,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            text = app.packageName,
                                            color = colors.subText,
                                            fontSize = 12.sp,
                                        )
                                    }
                                    Text(
                                        text = "指定图标",
                                        color = if (canChooseIcon) colors.accent else colors.subText,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }
                }

                MistRuleFilter.All -> {
                    item(key = "mist_all_title") {
                        MistSectionTitle(
                            title = stringResource(R.string.rules_mist_filter_all),
                            trailing = allRules.size.toString(),
                        )
                    }
                    if (allRules.isEmpty()) {
                        item(key = "mist_all_empty") {
                            MistRulesEmptyCard(query = state.query, isLoading = false, loadFailed = false)
                        }
                    } else {
                        itemsIndexed(allRules, key = { _, rule -> "all:${rule.packageName}" }) { index, rule ->
                            CardSegment(
                                isFirst = index == 0,
                                isLast = index == allRules.lastIndex,
                                outerBottomPadding = if (index == allRules.lastIndex) 14.dp else 0.dp,
                            ) {
                                MistRuleRow(rule = rule, onClick = { onOpenRule(rule) })
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

private enum class MistRuleFilter { Installed, Unadapted, All }

@Composable
private fun MistRuleSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = mistColors()
    MistCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = com.c17.notify.workshop.ui.component.glass.GlassIcons.Search,
                contentDescription = null,
                tint = colors.subText,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                textStyle = TextStyle(color = colors.text, fontSize = 15.sp),
                cursorBrush = SolidColor(colors.accent),
                decorationBox = { inner ->
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.rules_mist_search_hint),
                            color = colors.subText,
                            fontSize = 15.sp,
                        )
                    }
                    inner()
                },
            )
            if (query.isNotEmpty()) {
                Icon(
                    imageVector = com.c17.notify.workshop.ui.component.glass.GlassIcons.Clear,
                    contentDescription = null,
                    tint = colors.subText,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable { onQueryChange("") },
                )
            }
        }
    }
}

@Composable
private fun MistFilterChip(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = mistColors()
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) colors.accent else colors.chipBackground)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "$label $count",
            color = if (selected) Color.White else colors.subText,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun MistRuleRow(
    rule: IconRule,
    onClick: () -> Unit,
) {
    val colors = mistColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RuleIcon(rule)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = rule.appName.ifBlank { rule.packageName },
                color = colors.text,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = rule.packageName,
                color = colors.subText,
                fontSize = 12.sp,
                maxLines = 1,
            )
        }
        Text(
            text = stringResource(
                if (rule.isEnabled) R.string.rules_status_enabled else R.string.rules_status_disabled,
            ),
            color = if (rule.isEnabled) colors.accent else colors.subText,
            fontSize = 12.sp,
            maxLines = 1,
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = com.c17.notify.workshop.ui.component.glass.GlassIcons.ChevronForward,
            contentDescription = null,
            tint = colors.subText,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun MistRulesEmptyCard(
    query: String,
    isLoading: Boolean,
    loadFailed: Boolean,
) {
    val colors = mistColors()
    MistCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 28.dp, horizontal = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = when {
                    isLoading -> stringResource(R.string.rules_loading)
                    loadFailed -> stringResource(R.string.rules_load_failed)
                    query.isBlank() -> stringResource(R.string.rules_empty)
                    else -> stringResource(R.string.rules_search_empty)
                },
                color = colors.subText,
                fontSize = 14.sp,
            )
        }
    }
}

@Composable
private fun RuleSectionTitle(section: RuleSection) {
    val text = when (section.type) {
        RuleSectionType.All -> stringResource(R.string.section_rule_management)
        RuleSectionType.Installed -> stringResource(R.string.rules_group_installed, section.rules.size)
        RuleSectionType.NotInstalled -> stringResource(R.string.rules_group_not_installed, section.rules.size)
    }
    SmallTitle(text = text)
}

/**
 * A single app in the list.
 *
 * Deliberately one line of information plus one state label: the switches moved to
 * [RuleDetailScreen], because five rows per app had the list showing two apps per screen and none
 * of the controls were what a scan looks for. The status label is the only thing that has to be
 * visible from here — "is this app covered".
 */
@Composable
private fun RuleRow(
    rule: IconRule,
    onClick: () -> Unit,
) {
    BasicComponent(
        startAction = { RuleIcon(rule) },
        title = rule.appName.ifBlank { rule.packageName },
        summary = buildString {
            append(rule.packageName)
            if (rule.contributorName.isNotBlank()) {
                append(" · ")
                append(rule.contributorName)
            }
        },
        endActions = {
            Text(
                text = stringResource(
                    if (rule.isEnabled) R.string.rules_status_enabled else R.string.rules_status_disabled,
                ),
                style = MiuixTheme.textStyles.body2,
                color = if (rule.isEnabled) {
                    MiuixTheme.colorScheme.primary
                } else {
                    MiuixTheme.colorScheme.onSurfaceVariantSummary
                },
                maxLines = 1,
            )
        },
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        onClick = onClick,
    )
}

@Composable
internal fun iconSourceSummary(rule: IconRule): String = when {
    rule.iconSourcePackage == null -> stringResource(R.string.label_rule_choose_icon_default)
    rule.sourcedFrom != null -> stringResource(
        R.string.label_rule_choose_icon_using,
        rule.sourcedFrom.appName.ifBlank { rule.sourcedFrom.packageName },
    )
    else -> stringResource(R.string.label_rule_choose_icon_missing)
}

@Composable
private fun RuleIcon(rule: IconRule) {
    CatalogIcon(
        asset = rule.iconAsset,
        iconColor = rule.iconColor,
        packageName = rule.packageName,
    )
}

@Composable
private fun EmptyRulesCard(
    query: String,
    isLoading: Boolean,
    loadFailed: Boolean,
) {
    CardSegment(
        isFirst = true,
        isLast = true,
        outerBottomPadding = SECTION_SPACING,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = when {
                    isLoading -> stringResource(R.string.rules_loading)
                    loadFailed -> stringResource(R.string.rules_load_failed)
                    query.isBlank() -> stringResource(R.string.rules_empty)
                    else -> stringResource(R.string.rules_search_empty)
                },
                style = MiuixTheme.textStyles.body1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Composable
private fun RuleListScreenPreview() {
    C17NotifyWorkshopTheme {
        val snackbarHostState = remember { SnackbarHostState() }
        RuleListScreen(
            state = RuleListState(),
            onQueryChange = {},
            onInstalledRulesEnabledAllChange = { _, _ -> },
            bottomPadding = 0.dp,
            snackbarHostState = snackbarHostState,
            onOpenUnadaptedApp = {},
        )
    }
}
