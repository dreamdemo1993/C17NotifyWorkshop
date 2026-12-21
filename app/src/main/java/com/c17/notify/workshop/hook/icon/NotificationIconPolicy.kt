package com.c17.notify.workshop.hook.icon

internal enum class PolicyIconSource {
    RuleLibrary,
    DesktopTheme,
}

/**
 * The SystemUI surface an icon is rendered on.
 *
 * The status bar uses the rule-library policy; shade rows, summaries and avatar badges use the
 * desktop theme. AOD follows the status-bar plan after its avatar check. The lock-screen capsule
 * prefers desktop artwork and falls back to the status-bar plan. These are not global switches.
 */
internal enum class IconSurface(val source: PolicyIconSource) {
    StatusBar(PolicyIconSource.RuleLibrary),
    Panel(PolicyIconSource.DesktopTheme),
}

internal data class IconPolicyConfig(
    val rulesEnabled: Boolean,
    val panelEnabled: Boolean,
    val handleOplusPush: Boolean,
    val placeholderEnabled: Boolean,
    val hostAvatarPriorityEnabled: Boolean,
    val avatarPriorityPackages: Set<String>,
    /** When enabled, media notifications / media panels are themed like ordinary rows. */
    val mediaNotifyEnabled: Boolean = true,
)

internal enum class RuleReplacement {
    Rule,
    Placeholder,
    None,
}

internal enum class OriginalIconCompatibility {
    Unchecked,
    Compatible,
    Incompatible,
}

internal object NotificationIconPolicy {

    /** The icon source that owns [surface], independent of any user setting. */
    fun policySource(surface: IconSurface): PolicyIconSource = surface.source

    fun shouldKeepHostDefault(
        config: IconPolicyConfig,
        surface: IconSurface,
        isOplusPush: Boolean,
    ): Boolean =
        shouldKeepHostAppIconBehavior(config, surface) && isOplusPush

    fun shouldKeepHostAppIconBehavior(
        config: IconPolicyConfig,
        surface: IconSurface,
    ): Boolean =
        policySource(surface) == PolicyIconSource.RuleLibrary && !config.handleOplusPush

    fun shouldProcessPanel(
        config: IconPolicyConfig,
        isMediaNotification: Boolean,
        isOplusPush: Boolean,
    ): Boolean =
        config.panelEnabled &&
            (!isMediaNotification || config.mediaNotifyEnabled) &&
            !shouldKeepHostDefault(config, IconSurface.Panel, isOplusPush)

    fun shouldResolveTheme(
        config: IconPolicyConfig,
        surface: IconSurface,
    ): Boolean =
        config.rulesEnabled && policySource(surface) == PolicyIconSource.DesktopTheme

    /**
     * True only when the host is actually going to compose a contact avatar for this notification:
     * the package was picked *and* the notification carries something to build an avatar from.
     *
     * The package check on its own is too coarse. ColorOS composes "personal avatar + app-icon
     * badge" only when there is an avatar; a picked package's ongoing / foreground-service
     * notification has none, so yielding there hands the row to the host, which falls back to the
     * bare `smallIcon` — the themed icon is lost and nothing is preserved. Those notifications must
     * be replaced as usual, which is why [hostAvatarAvailable] is part of the decision.
     *
     * The status bar is not part of this decision — it only shows an avatar for important
     * conversations, which `StatusBarHooks` already guards through `StatusBarIcon.Type.PeopleAvatar`.
     */
    fun shouldYieldToHostAvatar(
        config: IconPolicyConfig,
        packageName: String?,
        hostAvatarAvailable: Boolean,
    ): Boolean = isAvatarPriorityPackage(config, packageName) && hostAvatarAvailable

    /**
     * Upstream's notification-panel rule: a colored icon supplied by the app itself is not a
     * monochrome notification mask, so leave it alone unless this row has an explicit icon rule,
     * is an OPlus push, or is a confirmed launcher-icon placeholder. Grayscale masks still need
     * the module because SystemUI would otherwise draw them as a flat silhouette.
     */
    fun shouldPreserveCustomPanelIcon(
        hasEnabledRule: Boolean,
        isOplusPush: Boolean,
        isLauncherSmallIcon: Boolean,
        isGrayscaleIcon: Boolean,
    ): Boolean = !hasEnabledRule &&
        !isOplusPush &&
        !isLauncherSmallIcon &&
        !isGrayscaleIcon

    /**
     * Whether the user picked this package for the personal avatar. Surfaces that cannot tell
     * whether a given notification has an avatar (AOD reuses a drawable cached by notification key)
     * use this alone and keep the conservative, package-wide behaviour.
     */
    fun isAvatarPriorityPackage(
        config: IconPolicyConfig,
        packageName: String?,
    ): Boolean =
        config.hostAvatarPriorityEnabled &&
            !packageName.isNullOrEmpty() &&
            packageName in config.avatarPriorityPackages

    fun selectRuleReplacement(
        config: IconPolicyConfig,
        surface: IconSurface,
        ruleEnabled: Boolean,
        ruleEnabledAll: Boolean,
        isOplusPush: Boolean,
        originalCompatibility: OriginalIconCompatibility,
    ): RuleReplacement {
        if (!config.rulesEnabled || policySource(surface) != PolicyIconSource.RuleLibrary) {
            return RuleReplacement.None
        }
        if (isOplusPush && !config.handleOplusPush) return RuleReplacement.None

        // These choices are explicit and do not depend on whether the original Icon can be loaded.
        if (ruleEnabled && (ruleEnabledAll || isOplusPush)) {
            return RuleReplacement.Rule
        }

        return when (originalCompatibility) {
            OriginalIconCompatibility.Unchecked,
            OriginalIconCompatibility.Compatible -> RuleReplacement.None

            OriginalIconCompatibility.Incompatible -> when {
                ruleEnabled -> RuleReplacement.Rule
                config.placeholderEnabled -> RuleReplacement.Placeholder
                else -> RuleReplacement.None
            }
        }
    }
}
