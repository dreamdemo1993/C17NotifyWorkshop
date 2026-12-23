package com.c17.notify.workshop.hook.systemui

/** A host photo may be remembered for the fast path but must never be treated as ours to tint. */
internal class PublicIconState<T : Any>(initial: T?) {
    enum class Action { Keep, Inspect, Repair }

    private var last = initial
    private var ours = true
    private var verified: T? = null

    fun remember(value: T?, moduleArtwork: Boolean) {
        last = value
        ours = moduleArtwork
    }

    /**
     * The themed artwork this guard last wrote successfully. It is separate from [last]: a host
     * photo may be remembered without throwing away the verified theme that would be needed to
     * recover the public-view slot a moment later.
     */
    val verifiedTheme: T? get() = verified

    fun rememberVerifiedTheme(value: T) {
        verified = value
        remember(value, moduleArtwork = true)
    }

    fun forgetVerifiedTheme() {
        verified = null
    }

    /** Cheap identity check used to avoid resolving or writing an icon that is already in place. */
    fun isVerifiedThemeShown(current: T?, tinted: Boolean): Boolean =
        current != null && current === verified && !tinted

    fun action(current: T?, tinted: Boolean): Action = when {
        current == null -> Action.Repair
        current !== last -> Action.Inspect
        ours && tinted -> Action.Repair
        else -> Action.Keep
    }
}
