package com.c17.notify.workshop.ui.settings

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.c17.notify.workshop.R
import com.c17.notify.workshop.ui.component.AdaptiveTopAppBar
import com.c17.notify.workshop.ui.component.BackNavigationIcon
import com.c17.notify.workshop.ui.component.TopBarBackdropProvider
import com.c17.notify.workshop.ui.component.blur.rememberBlurBackdrop
import com.c17.notify.workshop.ui.component.captureBackdrop
import com.c17.notify.workshop.ui.component.overScrollVertical
import com.c17.notify.workshop.ui.theme.LocalMistColors
import com.c17.notify.workshop.ui.rules.InstalledAppChoice
import com.c17.notify.workshop.ui.rules.InstalledAppPickerScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.util.Locale

private sealed interface MappingPickerStage {
    data object Source : MappingPickerStage
    data class Target(val sourcePackage: String) : MappingPickerStage
}

/**
 * Generic "original text-intent target app -> replacement app" list. A replacement changes both
 * the themed Fluid Cloud icon (SystemUI) and the app opened by the card button (Metis).
 */
@Composable
internal fun FluidTextIntentAppMappingsScreen(
    mappings: Map<String, String>,
    canEdit: Boolean,
    onMappingsChange: (Map<String, String>) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<InstalledAppChoice>>(emptyList()) }
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) { loadLaunchableApps(context) }
    }
    var localMappings by remember { mutableStateOf(mappings) }
    LaunchedEffect(mappings) {
        localMappings = mappings
    }
    var pickerStage by remember { mutableStateOf<MappingPickerStage?>(null) }

    fun applyMappings(updated: Map<String, String>) {
        localMappings = updated
        onMappingsChange(updated)
    }

    val stage = pickerStage
    if (stage != null) {
        val title = when (stage) {
            MappingPickerStage.Source -> stringResource(R.string.fluid_text_intent_mappings_pick_source_title)
            is MappingPickerStage.Target -> stringResource(R.string.fluid_text_intent_mappings_pick_target_title)
        }
        InstalledAppPickerScreen(
            apps = apps,
            title = title,
            searchHint = stringResource(R.string.fluid_text_intent_mappings_search_hint),
            emptyText = stringResource(R.string.fluid_text_intent_mappings_pick_empty),
            onBack = { pickerStage = null },
            onSelect = { app ->
                when (stage) {
                    MappingPickerStage.Source -> {
                        pickerStage = MappingPickerStage.Target(app.packageName)
                    }
                    is MappingPickerStage.Target -> {
                        val source = stage.sourcePackage
                        val updated = if (app.packageName == source) {
                            localMappings - source
                        } else {
                            localMappings + (source to app.packageName)
                        }
                        applyMappings(updated)
                        pickerStage = null
                    }
                }
            },
        )
        return
    }

    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    val sortedMappings = remember(localMappings, apps) {
        localMappings.entries.sortedWith(
            compareBy(
                { labelOf(apps, it.key).lowercase(Locale.getDefault()) },
                { it.key },
            ),
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = LocalMistColors.current.background,
        popupHost = {},
        topBar = {
            TopBarBackdropProvider(backdrop) {
                AdaptiveTopAppBar(
                    title = stringResource(R.string.fluid_text_intent_mappings_title),
                    mistRoot = true,
                    mistBack = true,
                    subtitle = stringResource(R.string.fluid_text_intent_mappings_subtitle),
                    scrollBehavior = scrollBehavior,
                    navigationIcon = { BackNavigationIcon(onClick = onBack) },
                )
            }
        },
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = paddingValues.calculateTopPadding(),
                bottom = paddingValues.calculateBottomPadding() + 24.dp,
            ),
            overscrollEffect = null,
        ) {
            item {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(top = 12.dp, bottom = 10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.fluid_text_intent_mappings_intro),
                        modifier = Modifier.padding(16.dp),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
            if (!canEdit) {
                item {
                    Card(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.fluid_text_intent_mappings_requires_service),
                            modifier = Modifier.padding(16.dp),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.error,
                        )
                    }
                }
            }
            if (canEdit) {
                item {
                    Card(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 10.dp),
                        insideMargin = PaddingValues(0.dp),
                    ) {
                        BasicComponent(
                            title = stringResource(R.string.fluid_text_intent_mappings_add),
                            summary = stringResource(R.string.fluid_text_intent_mappings_add_summary),
                            onClick = { pickerStage = MappingPickerStage.Source },
                        )
                    }
                }
            }
            if (sortedMappings.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.fluid_text_intent_mappings_empty),
                            modifier = Modifier.padding(16.dp),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            } else {
                items(
                    items = sortedMappings,
                    key = { it.key },
                ) { entry ->
                    val sourceLabel = labelOf(apps, entry.key)
                    val targetLabel = labelOf(apps, entry.value)
                    Card(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 10.dp),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Text(
                                text = sourceLabel,
                                style = MiuixTheme.textStyles.body1,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = entry.key,
                                modifier = Modifier.padding(top = 2.dp),
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            Text(
                                text = stringResource(
                                    R.string.fluid_text_intent_mappings_row_arrow,
                                    sourceLabel,
                                    targetLabel,
                                ),
                                modifier = Modifier.padding(top = 10.dp),
                                style = MiuixTheme.textStyles.body1,
                                color = MiuixTheme.colorScheme.primary,
                            )
                            Text(
                                text = entry.value,
                                modifier = Modifier.padding(top = 2.dp),
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            if (canEdit) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TextButton(
                                        text = stringResource(R.string.fluid_text_intent_mappings_edit),
                                        onClick = {
                                            pickerStage = MappingPickerStage.Target(entry.key)
                                        },
                                    )
                                    TextButton(
                                        text = stringResource(R.string.fluid_text_intent_mappings_delete),
                                        onClick = { applyMappings(localMappings - entry.key) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun labelOf(apps: List<InstalledAppChoice>, packageName: String): String =
    apps.firstOrNull { it.packageName == packageName }?.label ?: packageName

private fun loadLaunchableApps(context: Context): List<InstalledAppChoice> = try {
    val packageManager = context.packageManager
    val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val launchablePackages = packageManager.queryIntentActivities(launcherIntent, 0)
        .mapTo(HashSet()) { it.activityInfo.packageName }
    @Suppress("DEPRECATION")
    packageManager.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS)
        .asSequence()
        .filter { it.packageName != context.packageName && it.packageName in launchablePackages }
        .map { application ->
            val label = runCatching {
                packageManager.getApplicationLabel(application).toString()
            }.getOrNull()?.takeIf(String::isNotBlank) ?: application.packageName
            InstalledAppChoice(packageName = application.packageName, label = label)
        }
        .sortedWith(
            compareBy(
                { it.label.lowercase(Locale.getDefault()) },
                { it.packageName },
            ),
        )
        .toList()
} catch (_: Exception) {
    emptyList()
}
