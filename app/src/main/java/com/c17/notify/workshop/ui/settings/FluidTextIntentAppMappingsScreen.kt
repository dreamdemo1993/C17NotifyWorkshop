package com.c17.notify.workshop.ui.settings

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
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
    data class Target(
        val sourcePackage: String,
        val editing: Boolean = false,
    ) : MappingPickerStage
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
        val sourceStep = stage is MappingPickerStage.Source
        val editing = stage is MappingPickerStage.Target && stage.editing
        val sourcePackage = (stage as? MappingPickerStage.Target)?.sourcePackage
        val sourceLabel = sourcePackage?.let { labelOf(apps, it) }
        val currentTargetPackage = sourcePackage?.let { localMappings[it] }
        val currentTargetLabel = currentTargetPackage?.let { labelOf(apps, it) }
        // Each step gets its own picker state: a search typed while choosing the source app must
        // not filter the replacement list (which also no longer contains the source app).
        key(stage) {
            InstalledAppPickerScreen(
                apps = if (sourceStep) apps else apps.filter { it.packageName != sourcePackage },
                title = stringResource(
                    if (sourceStep) {
                        R.string.fluid_text_intent_mappings_pick_source_title
                    } else {
                        R.string.fluid_text_intent_mappings_pick_target_title
                    }
                ),
                subtitle = stringResource(
                    if (sourceStep) {
                        R.string.fluid_text_intent_mappings_pick_source_subtitle
                    } else {
                        R.string.fluid_text_intent_mappings_pick_target_subtitle
                    }
                ),
                searchHint = stringResource(
                    if (sourceStep) {
                        R.string.fluid_text_intent_mappings_search_source_hint
                    } else {
                        R.string.fluid_text_intent_mappings_search_target_hint
                    }
                ),
                emptyText = stringResource(R.string.fluid_text_intent_mappings_pick_empty),
                selectedPackage = if (sourceStep) null else currentTargetPackage,
                selectedBadge = stringResource(R.string.fluid_text_intent_mappings_current),
                headerContent = {
                    Column {
                        MappingStepBar(activeStep = if (sourceStep) 1 else 2)
                        if (!sourceStep && sourceLabel != null) {
                            MappingTargetContextCard(
                                sourceLabel = sourceLabel,
                                editing = editing,
                                currentTargetLabel = currentTargetLabel,
                            )
                        }
                    }
                },
                onBack = {
                    pickerStage = when (stage) {
                        MappingPickerStage.Source -> null
                        is MappingPickerStage.Target -> {
                            if (stage.editing) null else MappingPickerStage.Source
                        }
                    }
                },
                onSelect = { app ->
                    when (stage) {
                        MappingPickerStage.Source -> {
                            pickerStage = MappingPickerStage.Target(sourcePackage = app.packageName)
                        }
                        is MappingPickerStage.Target -> {
                            // The source app itself is filtered out of this list; selecting the same
                            // package used to remove the mapping silently and is no longer offered.
                            if (app.packageName != stage.sourcePackage) {
                                applyMappings(localMappings + (stage.sourcePackage to app.packageName))
                            }
                            pickerStage = null
                        }
                    }
                },
            )
        }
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
                                            pickerStage = MappingPickerStage.Target(
                                                sourcePackage = entry.key,
                                                editing = true,
                                            )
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

@Composable
private fun MappingStepBar(activeStep: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 12.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MappingStepPill(
            step = "1",
            text = stringResource(R.string.fluid_text_intent_mappings_step_source),
            active = activeStep == 1,
            modifier = Modifier.weight(1f),
        )
        MappingStepPill(
            step = "2",
            text = stringResource(R.string.fluid_text_intent_mappings_step_target),
            active = activeStep == 2,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun MappingStepPill(
    step: String,
    text: String,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LocalMistColors.current
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(if (active) colors.accentSoft else colors.chipBackground)
            .border(1.dp, if (active) colors.accent else colors.cardBorder, shape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = step,
            style = MiuixTheme.textStyles.body2,
            color = if (active) colors.accent else colors.subText,
        )
        Text(
            text = text,
            modifier = Modifier.padding(start = 6.dp),
            style = MiuixTheme.textStyles.body2,
            color = if (active) colors.accent else colors.subText,
            maxLines = 1,
        )
    }
}

@Composable
private fun MappingTargetContextCard(
    sourceLabel: String,
    editing: Boolean,
    currentTargetLabel: String?,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 10.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            if (editing) {
                Text(
                    text = stringResource(R.string.fluid_text_intent_mappings_context_editing),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.primary,
                )
            }
            Text(
                text = stringResource(R.string.fluid_text_intent_mappings_context_picked_source),
                modifier = Modifier.padding(top = if (editing) 6.dp else 0.dp),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Text(
                text = sourceLabel,
                modifier = Modifier.padding(top = 2.dp),
                style = MiuixTheme.textStyles.body1,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (currentTargetLabel != null) {
                Text(
                    text = stringResource(
                        R.string.fluid_text_intent_mappings_context_current_target,
                        currentTargetLabel,
                    ),
                    modifier = Modifier.padding(top = 8.dp),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            Text(
                text = stringResource(
                    if (editing) {
                        R.string.fluid_text_intent_mappings_context_reselect
                    } else {
                        R.string.fluid_text_intent_mappings_context_will_replace
                    }
                ),
                modifier = Modifier.padding(top = 10.dp),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.primary,
            )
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
