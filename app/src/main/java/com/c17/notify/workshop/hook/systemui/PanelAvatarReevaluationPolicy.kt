package com.c17.notify.workshop.hook.systemui

/**
 * Pure decisions for the unlock-time avatar re-evaluation path.
 *
 * Unlocking leaves the lock screen's hidden-content layout: the notification may now expose its
 * sender photo, while the slot still shows the themed icon written at bind time. The ordinary
 * "already applied" and themed-hold shortcuts must not suppress that one re-evaluation; they stay
 * in force everywhere else and after a host-composed avatar is on screen.
 */
internal object PanelAvatarReevaluationPolicy {
    /**
     * Whether `applyPanelIcon` may return early because the module already owns the shown icon.
     * A host-composed avatar claimed by the module (`DrawableWithBadge`) is never re-evaluated
     * again, so the post-unlock retry cannot overwrite a photo the host just produced.
     */
    fun shouldSkipAppliedIcon(
        skipIfAlreadyApplied: Boolean,
        forceReevaluate: Boolean,
        claimed: Boolean,
        hostComposed: Boolean,
    ): Boolean =
        skipIfAlreadyApplied && claimed && !(forceReevaluate && !hostComposed)

    /** The themed-icon hold protects same-message re-posts, not the lock -> unlock layout change. */
    fun shouldHonorThemedHold(forceReevaluate: Boolean, sameKeyHeld: Boolean): Boolean =
        !forceReevaluate && sameKeyHeld

    /**
     * The deferred unlock passes run 256 ms later. They may only touch the row if the snapshot is
     * still current, the row still exists on screen and is not back in the hidden-content layout,
     * and the row has not been rebound to another notification.
     */
    fun canReapplyAfterLeavingPublicForm(
        snapshotCurrent: Boolean,
        attached: Boolean,
        showingPublic: Boolean,
        initialKey: String?,
        currentKey: String?,
    ): Boolean = snapshotCurrent &&
        attached &&
        !showingPublic &&
        (initialKey == null || currentKey == initialKey)
}
