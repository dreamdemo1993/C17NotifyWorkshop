package com.c17.notify.workshop.hook.systemui

/**
 * The row's decision to settle on a themed icon: which notification, when, and its text then.
 * This is the pure hold-window rule; view lookup and artwork evaluation stay with the caller.
 */
internal data class ThemedHeaderHold(
    val key: String,
    val settledAt: Long,
    val content: String?,
) {
    fun shouldYieldToHostAvatar(
        nowMillis: Long,
        currentKey: String,
        currentContent: () -> String?,
        hasRenderableAvatar: () -> Boolean,
    ): Boolean {
        if (currentKey != key) return false
        if (nowMillis - settledAt < HOLD_WINDOW_MILLIS) return false
        val signature = currentContent()
        if (signature != null && content != null && signature == content) return false
        return hasRenderableAvatar()
    }

    companion object {
        const val HOLD_WINDOW_MILLIS = 6_000L
    }
}
