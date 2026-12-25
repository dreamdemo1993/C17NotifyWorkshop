package com.c17.notify.workshop.hook.systemui

/**
 * Per-public-icon-guard counters for the lock-screen flicker investigation. All mutation and
 * reporting stays on SystemUI's main thread; the counters contain no notification keys or text.
 */
internal class PublicIconGuardStats {
    var callbacks = 0L
    var bindings = 0L
    var identicalSkips = 0L
    var themeResolves = 0L
    var themeWrites = 0L
    var tintFixes = 0L
    var cacheRestores = 0L
    var hostOverwrites = 0L
    var hostArtwork = 0L
    var cooldownWaits = 0L
    var cooldownTrips = 0L
    var staleDrops = 0L

    fun hasActivity(): Boolean = callbacks > 0L || bindings > 0L

    /** Returns one summary map and starts a new counting window. */
    fun snapshotAndReset(): Map<String, Long> {
        val result = linkedMapOf(
            "callbacks" to callbacks,
            "bindings" to bindings,
            "identical_skips" to identicalSkips,
            "theme_resolves" to themeResolves,
            "theme_writes" to themeWrites,
            "tint_fixes" to tintFixes,
            "cache_restores" to cacheRestores,
            "host_overwrites" to hostOverwrites,
            "host_artwork" to hostArtwork,
            "cooldown_waits" to cooldownWaits,
            "cooldown_trips" to cooldownTrips,
            "stale_drops" to staleDrops,
        )
        callbacks = 0L
        bindings = 0L
        identicalSkips = 0L
        themeResolves = 0L
        themeWrites = 0L
        tintFixes = 0L
        cacheRestores = 0L
        hostOverwrites = 0L
        hostArtwork = 0L
        cooldownWaits = 0L
        cooldownTrips = 0L
        staleDrops = 0L
        return result
    }
}
