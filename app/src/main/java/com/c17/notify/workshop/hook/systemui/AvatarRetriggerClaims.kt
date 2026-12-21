package com.c17.notify.workshop.hook.systemui

/**
 * Bookkeeping for the host-avatar retry ladder, independent of Android views and scheduling.
 * Each key has at most one live ladder. A re-post may arm again only after its cooldown, while
 * stale or cancelled tokens can never release a newer ladder. The two maps are bounded because
 * a row detached mid-ladder may never reach its final beat.
 */
internal class AvatarRetriggerClaims(
    private val capacity: Int = 128,
    private val cooldownMillis: Long = 30_000L,
    private val maxPostEntries: Int = 256,
) {
    private val tokens = HashMap<String, Any>()
    private val armedAt = HashMap<String, Long>()

    /** Returns the token that owns the new ladder, or null when it must not be armed. */
    @Synchronized
    fun arm(key: String, postKey: String, now: Long): Any? {
        val previous = armedAt[postKey]
        if (previous != null && now - previous < cooldownMillis) return null
        if (armedAt.size > maxPostEntries) armedAt.clear()
        if (tokens.size >= capacity) {
            tokens.clear()
            armedAt.clear()
        }
        if (tokens.containsKey(key)) return null
        return Any().also { token ->
            tokens[key] = token
            armedAt[postKey] = now
        }
    }

    @Synchronized
    fun isCurrent(key: String, token: Any): Boolean = tokens[key] === token

    @Synchronized
    fun release(key: String, token: Any) {
        if (tokens[key] === token) tokens.remove(key)
    }

    @Synchronized
    fun cancel(key: String) {
        tokens.remove(key)
    }
}
