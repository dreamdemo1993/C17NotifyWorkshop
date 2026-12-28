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

    /**
     * Whether a row may prefer the host's currently visible wrapper over the legacy
     * `getNotificationViewWrapper()` result.
     *
     * Only ordinary header rows qualify: the legacy wrapper must already be a usable header
     * wrapper and the host wrapper class must be known, so an unknown build or a group row never
     * switches containers. Public rows and aggregated notifications keep the legacy wrapper too.
     */
    fun shouldTryVisibleWrapper(
        targetIsHeader: Boolean,
        oplusGroupWrapperAvailable: Boolean,
        legacyWrapperIsHeader: Boolean,
        legacyWrapperSupportsHeaderIcon: Boolean,
        showingPublic: Boolean,
        sbnKnown: Boolean,
        groupSummary: Boolean,
        keyIsGroupChild: Boolean,
    ): Boolean = targetIsHeader &&
        oplusGroupWrapperAvailable &&
        legacyWrapperIsHeader &&
        legacyWrapperSupportsHeaderIcon &&
        !showingPublic &&
        sbnKnown &&
        !groupSummary &&
        !keyIsGroupChild

    /**
     * A visible-wrapper candidate may replace the legacy wrapper only when it is a usable header
     * wrapper belonging to this very row. The host can return a group container wrapper or another
     * row's wrapper from `getVisibleNotificationViewWrapper()`, so identity matters.
     */
    fun isUsableVisibleWrapper(
        candidateAvailable: Boolean,
        candidateIsHeader: Boolean,
        candidateSupportsHeaderIcon: Boolean,
        sameRow: Boolean,
    ): Boolean = candidateAvailable &&
        candidateIsHeader &&
        candidateSupportsHeaderIcon &&
        sameRow

    /**
     * The first verification observation is attributed to the written notification only while the
     * snapshot is current and the row still carries the same non-null key. A missing key is not
     * attributed, but it does not end the verification chain either.
     */
    fun shouldRecordHeaderVerification(
        snapshotCurrent: Boolean,
        currentKey: String?,
        expectedKey: String,
    ): Boolean = snapshotCurrent && currentKey != null && currentKey == expectedKey

    /** Only a different non-null key rebinds the row; an unbound entry must not end the chain. */
    fun endsHeaderVerificationChain(currentKey: String?, expectedKey: String): Boolean =
        currentKey != null && currentKey != expectedKey
}

/**
 * One-shot force right for the post-unlock re-evaluation.
 *
 * The right is tied to the header icon that was tracked before leaving the public layout. It is
 * spent only by the first callback that is attached, still on the same snapshot and notification,
 * not showing the public layout and still looking at that very icon. A replaced control loses the
 * old right; a detached, stale or public-layout callback leaves it available for a later one.
 */
internal class UnlockReevaluationForceGate(private val originalIcon: Any) {
    private var available = true

    fun shouldForce(
        attached: Boolean,
        snapshotCurrent: Boolean,
        sameNotification: Boolean,
        showingPublic: Boolean,
        currentIcon: Any?,
    ): Boolean {
        if (!available || currentIcon == null) return false
        if (currentIcon !== originalIcon) {
            available = false
            return false
        }
        if (!attached || !snapshotCurrent || !sameNotification || showingPublic) return false
        available = false
        return true
    }
}
