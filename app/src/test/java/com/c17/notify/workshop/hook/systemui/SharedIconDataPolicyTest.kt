package com.c17.notify.workshop.hook.systemui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedIconDataPolicyTest {
    @Test
    fun c1ReplacementIsOffByDefaultEvenWithCachedTheme() {
        assertFalse(SharedIconDataPolicy.DEFAULT_RUNTIME_SWITCH_ENABLED)
        assertFalse(canReplace(runtimeSwitchEnabled = false))
        assertTrue(canReplace(runtimeSwitchEnabled = true))
    }

    @Test
    fun zTrueBadgeAndColorCallersAreNeverReplaced() {
        assertFalse(canReplace(runtimeSwitchEnabled = true, useAppIconParam = true))
        assertFalse(
            canReplace(
                runtimeSwitchEnabled = true,
                caller = SharedIconDataPolicy.Caller.GroupColor,
            )
        )
        assertFalse(
            canReplace(
                runtimeSwitchEnabled = true,
                caller = SharedIconDataPolicy.Caller.HeaderBadge,
            )
        )
        assertTrue(
            canReplace(
                runtimeSwitchEnabled = true,
                caller = SharedIconDataPolicy.Caller.Unknown,
            )
        )
        assertFalse(
            canReplace(
                runtimeSwitchEnabled = true,
                caller = SharedIconDataPolicy.Caller.GroupSummary,
            )
        )
    }

    @Test
    fun privacyMediaAndPolicyGatesBlockReplacement() {
        assertFalse(canReplace(runtimeSwitchEnabled = true, panelEnabled = false))
        assertFalse(canReplace(runtimeSwitchEnabled = true, themeEnabled = false))
        assertFalse(canReplace(runtimeSwitchEnabled = true, hasCachedTheme = false))
        assertFalse(canReplace(runtimeSwitchEnabled = true, isOngoing = true))
        assertFalse(canReplace(runtimeSwitchEnabled = true, isMedia = true))
        assertFalse(canReplace(runtimeSwitchEnabled = true, isGroupSummary = true))
    }

    @Test
    fun artworkClaimsRequireExactRevisionMatch() {
        assertFalse(SharedIconDataPolicy.isCurrentClaim(null, currentRevision = 5L))
        assertFalse(SharedIconDataPolicy.isCurrentClaim(claimRevision = 4L, currentRevision = 5L))
        assertFalse(SharedIconDataPolicy.isCurrentClaim(claimRevision = 6L, currentRevision = 5L))
        assertTrue(SharedIconDataPolicy.isCurrentClaim(claimRevision = 5L, currentRevision = 5L))
    }

    @Test
    fun callerClassificationMatchesDecompiledCoroutineClasses() {
        assertEquals(
            SharedIconDataPolicy.Caller.HeaderPlain,
            SharedIconDataPolicy.classifyCaller(
                listOf(
                    "com.oplus.systemui.notification.icon.SharedIconManagerImpl",
                    "com.oplus.systemui.statusbar.notification.row.wrapper.OplusNotificationHeaderViewWrapperExImp\$updateSharedHeaderIcon\$1\$1",
                )
            )
        )
        assertEquals(
            SharedIconDataPolicy.Caller.HeaderBadge,
            SharedIconDataPolicy.classifyCaller(
                listOf(
                    "com.oplus.systemui.statusbar.notification.row.wrapper.OplusNotificationHeaderViewWrapperExImp\$scheduleApplyIconWithBadge\$1\$drawableWithBadge\$1",
                )
            )
        )
        assertEquals(
            SharedIconDataPolicy.Caller.GroupSummary,
            SharedIconDataPolicy.classifyCaller(
                listOf("com.oplus.systemui.notification.row.oplusgroup.OplusNotificationGroupExtImpl\$updateGroupSummaryIcon\$1")
            )
        )
        // Colour manager must win even if a group helper appears in the same stack list.
        assertEquals(
            SharedIconDataPolicy.Caller.GroupColor,
            SharedIconDataPolicy.classifyCaller(
                listOf(
                    "com.oplus.systemui.notification.row.oplusgroup.OplusNotificationGroupExtImpl\$updateGroupSummaryIcon\$1",
                    "com.oplus.systemui.statusbar.notification.row.wrapper.AppIconGroupColorManager\$getOrCreateTask\$deferred\$1",
                )
            )
        )
        assertEquals(
            SharedIconDataPolicy.Caller.Unknown,
            SharedIconDataPolicy.classifyCaller(listOf("java.lang.Thread", "dalvik.system.VMStack")),
        )
    }

    private fun canReplace(
        runtimeSwitchEnabled: Boolean,
        useAppIconParam: Boolean = false,
        caller: SharedIconDataPolicy.Caller = SharedIconDataPolicy.Caller.HeaderPlain,
        panelEnabled: Boolean = true,
        themeEnabled: Boolean = true,
        hasCachedTheme: Boolean = true,
        isOngoing: Boolean = false,
        isMedia: Boolean = false,
        isGroupSummary: Boolean = false,
    ): Boolean = SharedIconDataPolicy.canReplaceWithTheme(
        runtimeSwitchEnabled = runtimeSwitchEnabled,
        useAppIconParam = useAppIconParam,
        caller = caller,
        panelIconReplacementEnabled = panelEnabled,
        panelThemeIconsEnabled = themeEnabled,
        hasCachedTheme = hasCachedTheme,
        isOngoing = isOngoing,
        isMedia = isMedia,
        isGroupSummary = isGroupSummary,
    )
}
