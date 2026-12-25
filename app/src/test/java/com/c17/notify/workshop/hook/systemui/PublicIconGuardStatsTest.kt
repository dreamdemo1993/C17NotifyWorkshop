package com.c17.notify.workshop.hook.systemui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicIconGuardStatsTest {
    @Test
    fun snapshotReturnsOneWindowAndResetsEveryCounter() {
        val stats = PublicIconGuardStats()
        assertFalse(stats.hasActivity())
        stats.callbacks = 5
        stats.bindings = 3
        stats.identicalSkips = 2
        stats.themeResolves = 1
        stats.themeWrites = 1
        stats.tintFixes = 2
        stats.cacheRestores = 0
        stats.hostOverwrites = 4
        stats.hostArtwork = 1
        stats.cooldownWaits = 2
        stats.cooldownTrips = 1
        stats.staleDrops = 1
        assertTrue(stats.hasActivity())

        val first = stats.snapshotAndReset()
        assertEquals(5L, first["callbacks"])
        assertEquals(3L, first["bindings"])
        assertEquals(2L, first["identical_skips"])
        assertEquals(2L, first["tint_fixes"])
        assertEquals(1L, first["cooldown_trips"])
        assertEquals(4L, first["host_overwrites"])
        assertEquals(1L, first["stale_drops"])
        assertFalse(stats.hasActivity())

        val second = stats.snapshotAndReset()
        assertTrue(second.values.all { it == 0L })
    }

    @Test
    fun cacheRestoreIsCountedAsAWriteAsWell() {
        val stats = PublicIconGuardStats()
        stats.bindings = 1
        stats.themeWrites = 3
        stats.cacheRestores = 2
        val snapshot = stats.snapshotAndReset()
        assertEquals(3L, snapshot["theme_writes"])
        assertEquals(2L, snapshot["cache_restores"])
    }
}
