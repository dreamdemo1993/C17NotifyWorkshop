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
            state.evaluate(icon, tinted = false, forceRefresh = false, now = 0L),
        )
        assertEquals(
            Action.RestoreCached,
            state.evaluate(null, tinted = false, forceRefresh = false, now = 1L),
        )
        assertEquals(
            Action.ClearTint,
            state.evaluate(icon, tinted = true, forceRefresh = false, now = 2L),
        )
    }

    @Test
    fun hostPhotoAndBadgeAreRestoredFromCacheForBothBindingAndPreDraw() {
        val theme = Any()
        val photo = Any()
        for (fromBinding in listOf(false, true)) {
            val state = PublicIconState<Any>(null)
            state.rememberVerifiedTheme(theme)
            assertEquals(
                Action.RestoreCached,
                state.evaluate(
                    photo,
                    tinted = true,
                    forceRefresh = false,
                    now = 0L,
                    replaceUnverified = fromBinding,
                ),
            )
            assertEquals(PublicIconState.State.Stable, state.state)
            assertEquals(1, state.consecutiveRepairs)
            assertSame(theme, state.verifiedTheme)
        }
    }

    @Test
    fun hostPhotoWithoutCacheResolvesThemeForBothBindingAndPreDraw() {
        val photo = Any()
        for (fromBinding in listOf(false, true)) {
            val state = PublicIconState<Any>(null)
            assertEquals(
                Action.ResolveTheme,
                state.evaluate(
                    photo,
                    tinted = false,
                    forceRefresh = false,
                    now = 0L,
                    replaceUnverified = fromBinding,
                ),
            )
            assertEquals(PublicIconState.State.Stable, state.state)
        }
    }

    @Test
    fun cooldownObservesThenRestoresCachedThemeAgainAtDeadline() {
        val theme = Any()
        val state = PublicIconState(theme)
        state.rememberVerifiedTheme(theme)
        repeat(PublicIconState.MAX_CONSECUTIVE_REPAIRS) { pass ->
            assertEquals(
                Action.RestoreCached,
                state.evaluate(Any(), tinted = false, forceRefresh = false, now = pass.toLong()),
            )
        }
        assertEquals(
            Action.Observe,
            state.evaluate(Any(), tinted = false, forceRefresh = false, now = 100L),
        )
        val deadline = state.cooldownUntilMs
        assertEquals(PublicIconState.State.Cooldown, state.state)
        for (fromBinding in listOf(false, true)) {
            assertEquals(
                Action.Observe,
                state.evaluate(
                    Any(),
                    tinted = false,
                    forceRefresh = false,
                    now = deadline - 1L,
                    replaceUnverified = fromBinding,
                ),
            )
        }
        assertEquals(
            Action.RestoreCached,
            state.evaluate(Any(), tinted = false, forceRefresh = false, now = deadline),
        )
        assertEquals(PublicIconState.State.Stable, state.state)
        assertEquals(1, state.consecutiveRepairs)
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
            Action.RestoreCached,
            state.evaluate(hostArtwork, tinted = false, forceRefresh = false, now = 0L),
        )
        assertTrue(state.isVerifiedThemeShown(theme, tinted = false))

        state.reset()
        assertNull(state.verifiedTheme)
        assertFalse(state.isVerifiedThemeShown(theme, tinted = false))
    }
}
