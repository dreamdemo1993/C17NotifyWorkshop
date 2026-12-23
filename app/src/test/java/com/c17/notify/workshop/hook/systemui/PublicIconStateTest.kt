package com.c17.notify.workshop.hook.systemui

import com.c17.notify.workshop.hook.systemui.PublicIconState.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicIconStateTest {
    @Test
    fun emptyAndRetintedModuleArtworkNeedRepair() {
        val icon = Any()
        val state = PublicIconState(icon)
        assertEquals(Action.Keep, state.action(icon, false))
        assertEquals(Action.Repair, state.action(null, false))
        assertEquals(Action.Repair, state.action(icon, true))
    }

    @Test
    fun hostPhotoIsInspectedOnceAndNeverRepairedJustBecauseOfTint() {
        val state = PublicIconState(Any())
        val photo = Any()
        assertEquals(Action.Inspect, state.action(photo, true))
        state.remember(photo, moduleArtwork = false)
        assertEquals(Action.Keep, state.action(photo, true))
        val rebound = Any()
        state.remember(rebound, moduleArtwork = true)
        assertEquals(Action.Repair, state.action(rebound, true))
    }

    @Test
    fun verifiedThemeSurvivesHostArtworkAndIsClearedOnInvalidation() {
        val state = PublicIconState<Any>(null)
        val theme = Any()
        assertFalse(state.isVerifiedThemeShown(null, tinted = false))
        state.rememberVerifiedTheme(theme)
        assertSame(theme, state.verifiedTheme)
        assertTrue(state.isVerifiedThemeShown(theme, tinted = false))
        assertFalse(state.isVerifiedThemeShown(theme, tinted = true))

        val hostArtwork = Any()
        state.remember(hostArtwork, moduleArtwork = false)
        assertEquals(Action.Keep, state.action(hostArtwork, tinted = false))
        // Remembering a host picture must not throw away the verified theme needed for recovery.
        assertTrue(state.isVerifiedThemeShown(theme, tinted = false))

        state.forgetVerifiedTheme()
        assertNull(state.verifiedTheme)
        assertFalse(state.isVerifiedThemeShown(theme, tinted = false))
    }
}
