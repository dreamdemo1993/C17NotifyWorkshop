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
        state.rememberVerifiedTheme(icon)
        assertEquals(
            Action.Keep,
            state.evaluate(icon, tinted = false, forceRefresh = false, now = 0L) { false },
        )
        assertEquals(
            Action.RestoreCached,
            state.evaluate(null, tinted = false, forceRefresh = false, now = 1L) { true },
        )
        assertEquals(
            Action.ClearTint,
            state.evaluate(icon, tinted = true, forceRefresh = false, now = 2L) { true },
        )
    }

    @Test
    fun hostPhotoIsInspectedOnceAndNeverRepairedJustBecauseOfTint() {
        val state = PublicIconState<Any>(null)
        val photo = Any()
        assertEquals(
            Action.Keep,
            state.evaluate(photo, tinted = true, forceRefresh = false, now = 0L) { false },
        )
        assertEquals(PublicIconState.State.HostOverride, state.state)
        assertEquals(
            Action.Keep,
            state.evaluate(photo, tinted = true, forceRefresh = false, now = 10L) { false },
        )
        assertFalse(state.isOwnedArtwork(photo))
    }

    @Test
    fun verifiedThemeSurvivesHostArtworkAndIsClearedOnInvalidation() {
        val state = PublicIconState<Any>(null)
        val theme = Any()
        assertFalse(state.isVerifiedThemeShown(null, tinted = false))
        state.rememberVerifiedTheme(theme)
        assertSame(theme, state.verifiedTheme)
        assertTrue(state.isVerifiedThemeShown(theme, tinted = false))
        assertTrue(state.isVerifiedThemeShown(theme, tinted = true))

        val hostArtwork = Any()
        state.remember(hostArtwork, moduleArtwork = false)
        assertEquals(
            Action.Keep,
            state.evaluate(hostArtwork, tinted = false, forceRefresh = false, now = 0L) { false },
        )
        // Remembering a host picture must not throw away the verified theme needed for recovery.
        assertTrue(state.isVerifiedThemeShown(theme, tinted = false))

        state.reset()
        assertNull(state.verifiedTheme)
        assertFalse(state.isVerifiedThemeShown(theme, tinted = false))
    }
}
