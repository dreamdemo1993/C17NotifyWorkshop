package com.c17.notify.workshop.hook.systemui

/**
 * Pure state machine behind the lock-screen public-view icon guard.
 *
 * Identity, tint repair, cached restoration and cooldown transitions all live here so the Android
 * adapter only executes the returned [Action]. A [State.Cooldown] pass never returns an action that
 * writes to the view or its drawable.
 */
internal class PublicIconState<T : Any>(
    initial: T?,
    private val maxConsecutiveRepairs: Int = MAX_CONSECUTIVE_REPAIRS,
    private val cooldownMillis: Long = REPAIR_COOLDOWN_MILLIS,
    private val resolveRetryMillis: Long = RESOLVE_RETRY_MILLIS,
) {
    enum class State { Stable, HostOverride, Cooldown }

    enum class Action { Keep, Observe, ClearTint, RestoreCached, ResolveTheme }

    private var last: T? = initial
    private var ours: Boolean = true

    var state: State = State.Stable
        private set
    var cooldownUntilMs: Long = 0L
        private set
    var consecutiveRepairs: Int = 0
        private set
    private var repairTarget: T? = null
    private var nextResolveAtMs: Long = 0L
    private var verified: T? = null

    init {
        require(maxConsecutiveRepairs > 0) { "maxConsecutiveRepairs must be positive" }
        require(cooldownMillis > 0L) { "cooldownMillis must be positive" }
        require(resolveRetryMillis >= 0L) { "resolveRetryMillis must not be negative" }
    }

    /**
     * The themed artwork this guard last wrote successfully. It is separate from [last]: a host
     * photo may be remembered without throwing away the verified theme that would be needed to
     * recover the public-view slot a moment later.
     */
    val verifiedTheme: T? get() = verified

    fun remember(value: T?, moduleArtwork: Boolean) {
        last = value
        ours = moduleArtwork
    }

    fun isOwnedArtwork(value: T?): Boolean = value != null && value === last && ours

    fun rememberVerifiedTheme(value: T) {
        verified = value
        remember(value, moduleArtwork = true)
    }

    fun forgetVerifiedTheme() {
        verified = null
    }

    /** Cheap identity check used to avoid resolving or writing an icon that is already in place. */
    @Suppress("UNUSED_PARAMETER")
    fun isVerifiedThemeShown(current: T?, tinted: Boolean): Boolean =
        current != null && current === verified

    /**
     * Evaluates one guard observation and performs the matching state transition in one place.
     *
     * [isPlaceholder] is only invoked when the current drawable is not the clean verified theme and
     * [replaceUnverified] is false, keeping the stable identity fast path free of artwork analysis.
     */
    fun evaluate(
        current: T?,
        tinted: Boolean,
        forceRefresh: Boolean,
        now: Long,
        replaceUnverified: Boolean = false,
        isPlaceholder: () -> Boolean,
    ): Action {
        if (state == State.Cooldown) {
            if (now < cooldownUntilMs) return Action.Observe
            state = State.Stable
            cooldownUntilMs = 0L
            resetRepairStreak()
            nextResolveAtMs = 0L
        }

        if (!forceRefresh && current != null && isVerifiedThemeShown(current, tinted)) {
            remember(current, moduleArtwork = true)
            if (tinted) {
                return budgetedRepair(target = current, now = now, repairAction = Action.ClearTint)
            }
            state = State.Stable
            resetRepairStreak()
            nextResolveAtMs = 0L
            return Action.Keep
        }

        val needsTheme = current == null || forceRefresh || replaceUnverified || isPlaceholder()
        if (!needsTheme) {
            remember(current, moduleArtwork = false)
            state = State.HostOverride
            resetRepairStreak()
            nextResolveAtMs = 0L
            return Action.Keep
        }

        state = State.Stable
        val cached = verified
        if (cached != null && !forceRefresh) {
            return budgetedRepair(target = cached, now = now, repairAction = Action.RestoreCached)
        }
        if (now < nextResolveAtMs) return Action.Observe
        nextResolveAtMs = now + resolveRetryMillis
        return Action.ResolveTheme
    }

    /**
     * Full reset used on configuration/theme invalidation. Cached artwork, cooldown and retry
     * bookkeeping are all dropped so the next pass may resolve immediately.
     */
    fun reset() {
        last = null
        ours = false
        verified = null
        state = State.Stable
        cooldownUntilMs = 0L
        nextResolveAtMs = 0L
        resetRepairStreak()
    }

    private fun budgetedRepair(target: T, now: Long, repairAction: Action): Action {
        if (repairTarget !== target) {
            repairTarget = target
            consecutiveRepairs = 0
        }
        if (consecutiveRepairs >= maxConsecutiveRepairs) {
            state = State.Cooldown
            cooldownUntilMs = now + cooldownMillis
            return Action.Observe
        }
        consecutiveRepairs++
        state = State.Stable
        return repairAction
    }

    private fun resetRepairStreak() {
        consecutiveRepairs = 0
        repairTarget = null
    }

    companion object {
        const val MAX_CONSECUTIVE_REPAIRS = 8
        const val REPAIR_COOLDOWN_MILLIS = 500L
        const val RESOLVE_RETRY_MILLIS = 200L
    }
}
