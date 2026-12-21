package com.c17.notify.workshop.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.c17.notify.workshop.R
import com.c17.notify.workshop.ui.component.PageBackdropBox
import com.c17.notify.workshop.ui.component.blur.BlurredBar
import com.c17.notify.workshop.ui.component.blur.rememberBlurBackdrop
import com.c17.notify.workshop.ui.component.captureBackdrop
import com.c17.notify.workshop.ui.component.glass.GlassIcons
import com.c17.notify.workshop.ui.liquid.IosLiquidGlassNavigationBar
import com.c17.notify.workshop.ui.theme.BottomBarMode
import com.c17.notify.workshop.ui.theme.FloatingBottomBarStyle
import com.c17.notify.workshop.ui.theme.ThemeConfig
import com.c17.notify.workshop.ui.theme.LocalMistColors
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarDisplayMode
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.NavigationItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text

enum class MainTab(
    val index: Int,
    val labelRes: Int,
) {
    Home(0, R.string.tab_home),
    Rules(1, R.string.tab_rules),
    Settings(2, R.string.tab_settings),
    ;

    /** Glass 图标集（与 Flyna 0.2.0 底部导航一致）。 */
    val icon: ImageVector
        get() = when (this) {
            Home -> GlassIcons.HomeFill
            Rules -> GlassIcons.ListView
            Settings -> GlassIcons.SettingsFill
        }

    companion object {
        val all = arrayOf(Home, Rules, Settings)
    }
}

class MainTabSlot(
    val content: @Composable (bottomPadding: Dp) -> Unit,
)

@Composable
fun MainShell(
    home: MainTabSlot,
    rules: MainTabSlot,
    about: MainTabSlot,
    snackbarHostState: SnackbarHostState,
    rulesIsRootNavigation: Boolean,
    settingsIsRootNavigation: Boolean,
    themeConfig: ThemeConfig,
) {
    val tabs = MainTab.all
    val pagerState = rememberPagerState(pageCount = { tabs.size })
    val mainPagerState = rememberMainPagerState(pagerState)
    val slots = arrayOf(home, rules, about)
    val bottomBarBackdrop = rememberBlurBackdrop()
    val navigationItems = tabs.map { tab ->
        NavigationItem(label = stringResource(tab.labelRes), icon = tab.icon)
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect {
            mainPagerState.syncPage()
        }
    }

    val bottomBarBlurActive = bottomBarBackdrop != null
    val barColor = if (bottomBarBlurActive) Color.Transparent else MiuixTheme.colorScheme.surface
    val bottomBarDisplayMode = when (themeConfig.bottomBarMode) {
        BottomBarMode.IconAndText -> NavigationBarDisplayMode.IconAndText
        BottomBarMode.IconOnly -> NavigationBarDisplayMode.IconOnly
    }
    val showBottomBarLabels = themeConfig.bottomBarMode == BottomBarMode.IconAndText
    val hideBottomBar by remember(mainPagerState, rulesIsRootNavigation, settingsIsRootNavigation) {
        derivedStateOf {
            when (mainPagerState.selectedPage) {
                MainTab.Rules.index -> !rulesIsRootNavigation
                MainTab.Settings.index -> !settingsIsRootNavigation
                else -> false
            }
        }
    }
    val currentTabIsRootNavigation by remember(mainPagerState, rulesIsRootNavigation, settingsIsRootNavigation) {
        derivedStateOf {
            when (mainPagerState.selectedPage) {
                MainTab.Rules.index -> rulesIsRootNavigation
                MainTab.Settings.index -> settingsIsRootNavigation
                else -> true
            }
        }
    }
    val navigationBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    MainScreenBackHandler(
        mainPagerState = mainPagerState,
        isRootNavigation = currentTabIsRootNavigation,
        predictiveBackToHomeEnabled = themeConfig.predictiveBackToHomeEnabled,
    )

    // 根 Scaffold 透明且位于 PageBackdropBox 之外，承担全屏弹层宿主并避免自采样。
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { _ ->
        PageBackdropBox(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                popupHost = {},
                containerColor = LocalMistColors.current.background,
                snackbarHost = { SnackbarHost(snackbarHostState) },
            ) { padding ->
                Box(modifier = Modifier.fillMaxSize()) {
                    val contentBottomPadding = if (hideBottomBar) {
                        padding.calculateBottomPadding()
                    } else {
                        maxOf(padding.calculateBottomPadding(), 86.dp + navigationBottomInset)
                    }
                    HorizontalPager(
                        modifier = Modifier
                            .fillMaxSize()
                            .captureBackdrop(bottomBarBackdrop),
                        state = pagerState,
                        userScrollEnabled = currentTabIsRootNavigation,
                        beyondViewportPageCount = 2,
                    ) { index ->
                        slots[index].content(contentBottomPadding)
                    }
                    if (!hideBottomBar) {
                        MistBottomNavigation(
                            selectedIndex = mainPagerState.selectedPage.coerceIn(0, tabs.lastIndex),
                            onSelect = mainPagerState::animateToPage,
                            showLabels = showBottomBarLabels,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MistBottomNavigation(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    showLabels: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LocalMistColors.current
    val shape = RoundedCornerShape(31.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 22.dp, end = 22.dp, top = 6.dp, bottom = 10.dp)
            .shadow(18.dp, shape, clip = false)
            .clip(shape)
            .background(colors.navBackground)
            .border(1.dp, colors.cardBorder, shape)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        MainTab.all.forEachIndexed { index, tab ->
            val selected = selectedIndex == index
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(23.dp))
                    .background(if (selected) colors.navSelected else Color.Transparent)
                    .clickable { onSelect(index) }
                    .padding(vertical = 11.dp),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = tab.icon,
                    contentDescription = stringResource(tab.labelRes),
                    tint = if (selected) colors.accent else colors.navIcon,
                    modifier = Modifier.size(22.dp),
                )
                if (showLabels) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(tab.labelRes),
                        color = if (selected) colors.accent else colors.navIcon,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun MainScreenBackHandler(
    mainPagerState: MainPagerState,
    isRootNavigation: Boolean,
    predictiveBackToHomeEnabled: Boolean,
) {
    val enabled by remember(mainPagerState, isRootNavigation, predictiveBackToHomeEnabled) {
        derivedStateOf {
            predictiveBackToHomeEnabled &&
                isRootNavigation &&
                mainPagerState.selectedPage != MainTab.Home.index
        }
    }
    val navigationEventState = rememberNavigationEventState(NavigationEventInfo.None)

    NavigationBackHandler(
        state = navigationEventState,
        isBackEnabled = enabled,
        onBackCompleted = { mainPagerState.animateToPage(MainTab.Home.index) },
    )
}
