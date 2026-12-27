package com.c17.notify.workshop.hook.systemui

/**
 * The row's decision to settle on a themed icon: which notification, when, and its text then.
 * This is the pure hold-window rule; view lookup and artwork evaluation stay with the caller.
 */
internal data class ThemedHeaderHold(
    val key: String,
    val settledAt: Long,
    val content: String?,
    /**
     * `StatusBarNotification.postTime` when the themed icon first settled. A later re-post advances
     * this even when title/body (and therefore [content]) stay identical — which is exactly how
     * WeChat delivers the sender photo for the first message after its cold process had not loaded it.
     */
    val postTime: Long = 0L,
) {
    fun shouldYieldToHostAvatar(
        nowMillis: Long,
        currentKey: String,
        currentContent: () -> String?,
        hasRenderableAvatar: () -> Boolean,
        currentPostTime: Long = 0L,
    ): Boolean {
        if (currentKey != key) return false
        val isNewerPost = postTime != 0L && currentPostTime > postTime
        val withinWindow = nowMillis - settledAt < HOLD_WINDOW_MILLIS
        if (withinWindow && !isNewerPost) return false
        val signature = currentContent()
        val sameContent = signature != null && content != null && signature == content
        // ONLY a same-message re-post that attaches the photo (identical text, newer postTime)
        // escapes the 6s window / same-content veto. A genuinely new message (content changed)
        // keeps the original 6s hold rule so rapid consecutive messages never flip theme↔avatar.
        if (isNewerPost && sameContent) return hasRenderableAvatar()
        if (withinWindow || sameContent) return false
        return hasRenderableAvatar()
    }

    companion object {
        const val HOLD_WINDOW_MILLIS = 6_000L
    }
}
