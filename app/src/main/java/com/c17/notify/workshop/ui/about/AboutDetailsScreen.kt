package com.c17.notify.workshop.ui.about

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.c17.notify.workshop.BuildConfig
import com.c17.notify.workshop.R
import com.c17.notify.workshop.core.ModuleInfo
import com.c17.notify.workshop.ui.component.AdaptiveTopAppBar
import com.c17.notify.workshop.ui.component.BackNavigationIcon
import com.c17.notify.workshop.ui.theme.LocalMistColors
import com.c17.notify.workshop.ui.theme.MistArrowRow
import com.c17.notify.workshop.ui.theme.MistCard
import com.c17.notify.workshop.ui.theme.MistDialog
import com.c17.notify.workshop.ui.theme.MistDialogButton
import com.c17.notify.workshop.ui.theme.MistDivider
import com.c17.notify.workshop.ui.theme.MistSectionTitle
import com.c17.notify.workshop.ui.theme.mistColors
import com.c17.notify.workshop.update.UpdateChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text

@Composable
fun AboutDetailsScreen(
    onBack: () -> Unit = {},
    onOpenUrl: (String) -> Unit = {},
) {
    val colors = LocalMistColors.current
    val scrollBehavior = MiuixScrollBehavior()
    val scope = rememberCoroutineScope()
    var checkingUpdate by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var updateHasNew by remember { mutableStateOf(false) }
    var updateMessage by remember { mutableStateOf("") }
    var updateReleaseUrl by remember { mutableStateOf(ModuleInfo.RELEASES_PAGE) }

    fun checkUpdate() {
        if (checkingUpdate) return
        checkingUpdate = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { UpdateChecker.check() }
            checkingUpdate = false
            updateHasNew = result.hasUpdate
            updateMessage = result.message
            updateReleaseUrl = result.releaseUrl
            showUpdateDialog = true
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = colors.background,
        popupHost = {},
        topBar = {
            AdaptiveTopAppBar(
                title = stringResource(R.string.about_title),
                mistRoot = true,
                mistBack = true,
                scrollBehavior = scrollBehavior,
                navigationIcon = { BackNavigationIcon(onClick = onBack) },
            )
        },
    ) { innerPadding ->
        AboutContent(
            innerPadding = innerPadding,
            checkingUpdate = checkingUpdate,
            onCheckUpdate = ::checkUpdate,
            onOpenUrl = onOpenUrl,
        )
    }

    UpdateDialog(
        show = showUpdateDialog,
        updateHasNew = updateHasNew,
        updateMessage = updateMessage,
        updateReleaseUrl = updateReleaseUrl,
        onDismiss = { showUpdateDialog = false },
        onOpenUrl = onOpenUrl,
    )
}

@Composable
private fun AboutContent(
    innerPadding: PaddingValues,
    checkingUpdate: Boolean,
    onCheckUpdate: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    val colors = mistColors()
    val ossProjects = remember {
        listOf(
            "fankes/ColorOSNotifyIcon" to "https://github.com/fankes/ColorOSNotifyIcon",
            "Mangi-11/Glyph" to "https://github.com/Mangi-11/Glyph",
            "robojamu/Glyph" to "https://github.com/robojamu/Glyph",
            "miuix" to "https://github.com/compose-miuix-ui/miuix",
            "Android Notification Icon Project" to ModuleInfo.ANIP_PROJECT_URL,
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
        contentPadding = PaddingValues(
            top = innerPadding.calculateTopPadding() + 8.dp,
            bottom = innerPadding.calculateBottomPadding() + 28.dp,
        ),
    ) {
        item(key = "about_hero") {
            MistCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        color = colors.text,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        color = colors.subText,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.settings_mist_hero_summary),
                        color = colors.subText,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        item(key = "about_update_title") {
            MistSectionTitle(title = stringResource(R.string.settings_mist_section_about))
        }
        item(key = "about_update") {
            MistCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
            ) {
                MistArrowRow(
                    title = stringResource(R.string.about_check_update),
                    summary = stringResource(
                        if (checkingUpdate) {
                            R.string.about_check_update_checking
                        } else {
                            R.string.about_check_update_summary
                        },
                    ),
                    onClick = onCheckUpdate,
                    enabled = !checkingUpdate,
                )
            }
        }
        item(key = "about_oss_title") {
            MistSectionTitle(title = stringResource(R.string.about_open_source))
        }
        item(key = "about_oss") {
            MistCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
            ) {
                Column {
                    ossProjects.forEachIndexed { index, (name, url) ->
                        MistArrowRow(
                            title = name,
                            summary = url.removePrefix("https://"),
                            onClick = { onOpenUrl(url) },
                        )
                        if (index != ossProjects.lastIndex) MistDivider()
                    }
                }
            }
        }
        item(key = "about_thanks_title") {
            MistSectionTitle(title = stringResource(R.string.about_thanks))
        }
        item(key = "about_thanks") {
            MistCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
            ) {
                Text(
                    text = stringResource(R.string.about_thanks_body),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    color = colors.subText,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                )
            }
        }
        item(key = "about_bottom") { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun UpdateDialog(
    show: Boolean,
    updateHasNew: Boolean,
    updateMessage: String,
    updateReleaseUrl: String,
    onDismiss: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    val colors = mistColors()
    MistDialog(
        show = show,
        title = stringResource(R.string.about_update_dialog_title),
        onDismissRequest = onDismiss,
    ) {
        Text(
            text = updateMessage,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 220.dp)
                .verticalScroll(rememberScrollState()),
            color = colors.text,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        )
        Spacer(Modifier.height(16.dp))
        if (updateHasNew) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MistDialogButton(
                    text = stringResource(R.string.about_update_ok),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                MistDialogButton(
                    text = stringResource(R.string.about_update_open),
                    onClick = {
                        onDismiss()
                        onOpenUrl(updateReleaseUrl)
                    },
                    modifier = Modifier.weight(1f),
                    primary = true,
                )
            }
        } else {
            MistDialogButton(
                text = stringResource(R.string.about_update_ok),
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                primary = true,
            )
        }
    }
}
