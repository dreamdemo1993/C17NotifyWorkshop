package com.c17.notify.workshop.hook.systemui

/**
 * Pure policy for ColorOS 17's `SharedIconManager.getSharedNotificationIcon` data-layer hook.
 *
 * Step 0 read-only probes run regardless of the switch. The C1 replacement of `z=false` return
 * values is strictly opt-in (default OFF) until real-device probe logs confirm public-view coverage.
 */
internal object SharedIconDataPolicy {
    /** `Settings.Global` key: `adb shell settings put global c17_data_layer_icon_enabled 1`. */
    const val SETTING_KEY = "c17_data_layer_icon_enabled"
    const val DEFAULT_RUNTIME_SWITCH_ENABLED = false

    enum class Caller(val logName: String) {
        HeaderPlain("header_plain"),
        HeaderBadge("header_badge"),
        GroupSummary("group_summary"),
        GroupColor("group_color"),
        Unknown("unknown"),
    }

    /**
     * Identifies the business caller from stack-frame class names. Colour extraction is matched
     * first because its coroutine frames can sit next to group icon helpers on the stack.
     */
    fun classifyCaller(classNames: List<String>): Caller {
        if (classNames.any { it.contains("AppIconGroupColorManager") }) return Caller.GroupColor
        if (classNames.any { it.contains("scheduleApplyIconWithBadge") }) return Caller.HeaderBadge
        if (classNames.any { it.contains("updateGroupSummaryIcon") }) return Caller.GroupSummary
        if (classNames.any { it.contains("updateSharedHeaderIcon") }) return Caller.HeaderPlain
        return Caller.Unknown
    }

    /**
     * C1 never replaces `z=true` (`AppIcon` key shared with group colour tasks / package cache),
     * never runs for colour or badge callers, and only serves a pre-cached theme [android.graphics.drawable.Bitmap]
     * (never a contact photo, never an ongoing/media/group-summary row).
     */
    @Suppress("LongParameterList")
    fun canReplaceWithTheme(
        runtimeSwitchEnabled: Boolean,
        useAppIconParam: Boolean,
        caller: Caller,
        panelIconReplacementEnabled: Boolean,
        panelThemeIconsEnabled: Boolean,
        hasCachedTheme: Boolean,
        isOngoing: Boolean,
        isMedia: Boolean,
        isGroupSummary: Boolean,
    ): Boolean =
        runtimeSwitchEnabled &&
            panelIconReplacementEnabled &&
            panelThemeIconsEnabled &&
            !useAppIconParam &&
            caller != Caller.GroupColor &&
            caller != Caller.HeaderBadge &&
            caller != Caller.GroupSummary &&
            hasCachedTheme &&
            !isOngoing &&
            !isMedia &&
            !isGroupSummary

    /** Pure revision check shared by both data-layer claim maps. */
    fun isCurrentClaim(claimRevision: Long?, currentRevision: Long): Boolean =
        claimRevision != null && claimRevision == currentRevision
}
