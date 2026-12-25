package com.c17.notify.workshop.hook.systemui

import com.c17.notify.workshop.hook.systemui.PublicIconState.Action
import com.c17.notify.workshop.hook.systemui.PublicIconState.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicIconGuardMachineTest {
    @Test
    fun limitsMatchTheGuardSpecification() {
        assertEquals(8, PublicIconState.MAX_CONSECUTIVE_REPAIRS)
        assertEquals(500L, PublicIconState.REPAIR_COOLDOWN_MILLIS)
    }

    @Test
    fun stableVerifiedThemeDoesNotRepeatWritesOrPlaceholderInspection() {
        val theme = Any()
        val state = PublicIconState(theme)
        state.rememberVerifiedTheme(theme)
        var placeholderChecks = 0

        repeat(50) { pass ->
            val action = state.evaluate(
                current = theme,
                tinted = false,
                forceRefresh = false,
                now = pass * 16L,
                replaceUnverified = true,
            ) {
                placeholderChecks++
                true
            }
            assertEquals(Action.Keep, action)
            assertEquals(State.Stable, state.state)
            assertEquals(0, state.consecutiveRepairs)
        }
        assertEquals(0, placeholderChecks)
    }

    @Test
    fun verifiedTintRepairClearsTintOnlyWithoutImageWrite() {
        val theme = Any()
        val state = PublicIconState(theme)
        state.rememberVerifiedTheme(theme)
        var drawableTinted = true
        var imageWrites = 0
        var tintClears = 0

        // Simulate consecutive pre-draw callbacks where the tint write sticks.
        repeat(3) { pass ->
            assertTrue(state.isVerifiedThemeShown(theme, tinted = drawableTinted))
            val action = state.evaluate(
                current = theme,
                tinted = drawableTinted,
                forceRefresh = false,
                now = pass * 16L,
            ) { false }
            when (action) {
                Action.ClearTint -> {
                    tintClears++
                    // Simulate the host failing to re-apply drawable filter, view tint still on:
                    // next frame verifies again until tint is clean.
                }
                Action.RestoreCached, Action.ResolveTheme -> imageWrites++
                else -> Unit
            }
            assertEquals(Action.ClearTint, action)
        }
        assertEquals(3, tintClears)
        assertEquals(0, imageWrites)

        drawableTinted = false
        assertEquals(
            Action.Keep,
            state.evaluate(theme, tinted = drawableTinted, forceRefresh = false, now = 100L) { false },
        )
        assertEquals(0, state.consecutiveRepairs)
    }

    @Test
    fun hostOverwriteUsesCachedRestoreRatherThanDrawableRebindOfVerifiedInstance() {
        val theme = Any()
        val placeholder = Any()
        val state = PublicIconState(theme)
        state.rememberVerifiedTheme(theme)

        assertEquals(
            Action.RestoreCached,
            state.evaluate(placeholder, tinted = false, forceRefresh = false, now = 0L) { true },
        )
        // Binding refresh also restores the cache rather than re-resolving.
        assertEquals(
            Action.RestoreCached,
            state.evaluate(placeholder, tinted = true, forceRefresh = false, now = 1L, replaceUnverified = true) {
                false
            },
        )
        assertEquals(2, state.consecutiveRepairs)
    }

    @Test
    fun nonPlaceholderHostArtworkEntersHostOverrideAndYieldsWhileTinted() {
        val theme = Any()
        val hostPhoto = Any()
        val state = PublicIconState<Any>(null)
        state.rememberVerifiedTheme(theme)

        repeat(20) { pass ->
            assertEquals(
                Action.Keep,
                state.evaluate(hostPhoto, tinted = true, forceRefresh = false, now = pass * 16L) { false },
            )
            assertEquals(State.HostOverride, state.state)
            assertEquals(0, state.consecutiveRepairs)
        }
        assertEquals(theme, state.verifiedTheme)

        assertEquals(
            Action.RestoreCached,
            state.evaluate(Any(), tinted = false, forceRefresh = false, now = 400L) { true },
        )
        assertEquals(State.Stable, state.state)
    }

    @Test
    fun eightConsecutiveCacheRepairsEnterCooldownWithoutFurtherWrites() {
        val theme = Any()
        val state = PublicIconState(theme)
        state.rememberVerifiedTheme(theme)
        var cacheWrites = 0

        repeat(PublicIconState.MAX_CONSECUTIVE_REPAIRS) { index ->
            val action = state.evaluate(Any(), tinted = false, forceRefresh = false, now = index * 16L) { true }
            assertEquals(Action.RestoreCached, action)
            cacheWrites++
            assertEquals(State.Stable, state.state)
            assertEquals(index + 1, state.consecutiveRepairs)
        }
        assertEquals(8, cacheWrites)

        val tripNow = 8 * 16L
        assertEquals(
            Action.Observe,
            state.evaluate(Any(), tinted = false, forceRefresh = false, now = tripNow) { true },
        )
        assertEquals(State.Cooldown, state.state)
        assertEquals(tripNow + 500L, state.cooldownUntilMs)

        repeat(40) { frame ->
            val now = tripNow + frame * 16L
            if (now < state.cooldownUntilMs) {
                assertEquals(
                    Action.Observe,
                    state.evaluate(Any(), tinted = true, forceRefresh = false, now = now) { true },
                )
            }
        }
        assertEquals(8, cacheWrites)
    }

    @Test
    fun eightConsecutiveTintRepairsOnSameDrawableAlsoEnterCooldown() {
        val theme = Any()
        val state = PublicIconState(theme)
        state.rememberVerifiedTheme(theme)

        repeat(8) {
            assertEquals(
                Action.ClearTint,
                state.evaluate(theme, tinted = true, forceRefresh = false, now = it * 16L) { false },
            )
        }
        assertEquals(
            Action.Observe,
            state.evaluate(theme, tinted = true, forceRefresh = false, now = 200L) { false },
        )
        assertEquals(State.Cooldown, state.state)
    }

    @Test
    fun cleanVerifiedObservationResetsConsecutiveRepairStreak() {
        val theme = Any()
        val state = PublicIconState(theme)
        state.rememberVerifiedTheme(theme)

        repeat(7) { pass ->
            assertEquals(
                Action.ClearTint,
                state.evaluate(theme, tinted = true, forceRefresh = false, now = pass * 10L) { false },
            )
        }
        assertEquals(7, state.consecutiveRepairs)
        assertEquals(
            Action.Keep,
            state.evaluate(theme, tinted = false, forceRefresh = false, now = 80L) { false },
        )
        assertEquals(0, state.consecutiveRepairs)

        repeat(7) { pass ->
            assertEquals(
                Action.ClearTint,
                state.evaluate(theme, tinted = true, forceRefresh = false, now = 100L + pass * 10L) { false },
            )
        }
        assertEquals(State.Stable, state.state)
        assertEquals(7, state.consecutiveRepairs)
    }

    @Test
    fun cooldownEndsAtDeadlineResetsCounterAndResumesRepairs() {
        val theme = Any()
        val state = PublicIconState(theme)
        state.rememberVerifiedTheme(theme)
        repeat(8) { pass ->
            state.evaluate(Any(), tinted = false, forceRefresh = false, now = pass.toLong()) { true }
        }
        val tripNow = 100L
        state.evaluate(Any(), tinted = false, forceRefresh = false, now = tripNow) { true }
        val deadline = state.cooldownUntilMs
        assertEquals(tripNow + 500L, deadline)

        assertEquals(
            Action.Observe,
            state.evaluate(Any(), tinted = false, forceRefresh = false, now = deadline - 1L) { true },
        )
        assertEquals(State.Cooldown, state.state)

        // First pass at deadline is evaluated normally with a fresh repair budget.
        assertEquals(
            Action.RestoreCached,
            state.evaluate(Any(), tinted = false, forceRefresh = false, now = deadline) { true },
        )
        assertEquals(State.Stable, state.state)
        assertEquals(1, state.consecutiveRepairs)

        // And if the slot is already clean when cooldown expires, the streak is fully zeroed.
        assertEquals(
            Action.Keep,
            state.evaluate(theme, tinted = false, forceRefresh = false, now = deadline + 1L) { true },
        )
        assertEquals(0, state.consecutiveRepairs)
    }

    @Test
    fun replacingVerifiedDrawableResetsTargetSpecificRepairStreak() {
        val firstTheme = Any()
        val secondTheme = Any()
        val state = PublicIconState(firstTheme)
        state.rememberVerifiedTheme(firstTheme)

        repeat(6) {
            state.evaluate(firstTheme, tinted = true, forceRefresh = false, now = it.toLong()) { false }
        }
        assertEquals(6, state.consecutiveRepairs)

        state.rememberVerifiedTheme(secondTheme)
        assertEquals(
            Action.ClearTint,
            state.evaluate(secondTheme, tinted = true, forceRefresh = false, now = 10L) { false },
        )
        assertEquals(1, state.consecutiveRepairs)
    }

    @Test
    fun configurationReloadResetClearsCooldownCacheAndRetryBudget() {
        val oldTheme = Any()
        val state = PublicIconState(oldTheme)
        state.rememberVerifiedTheme(oldTheme)
        repeat(8) { state.evaluate(Any(), tinted = false, forceRefresh = false, now = it.toLong()) { true } }
        state.evaluate(Any(), tinted = false, forceRefresh = false, now = 100L) { true }
        assertEquals(State.Cooldown, state.state)
        assertTrue(state.cooldownUntilMs > 200L)

        state.reset()

        assertEquals(State.Stable, state.state)
        assertEquals(0L, state.cooldownUntilMs)
        assertEquals(0, state.consecutiveRepairs)
        assertEquals(null, state.verifiedTheme)
        assertFalse(state.isVerifiedThemeShown(oldTheme, tinted = false))

        // A new snapshot resolves immediately, even with forceRefresh and inside the old cooldown.
        val newTheme = Any()
        assertEquals(
            Action.ResolveTheme,
            state.evaluate(oldTheme, tinted = true, forceRefresh = true, now = 150L) { true },
        )
        state.rememberVerifiedTheme(newTheme)
        assertTrue(state.isVerifiedThemeShown(newTheme, tinted = false))
    }

    @Test
    fun failedThemeResolutionUsesShortBackoffWithoutBlockingCacheRestore() {
        val theme = Any()
        val state = PublicIconState<Any>(null)
        assertEquals(
            Action.ResolveTheme,
            state.evaluate(null, tinted = false, forceRefresh = false, now = 0L) { true },
        )
        assertEquals(
            Action.Observe,
            state.evaluate(null, tinted = false, forceRefresh = false, now = 199L) { true },
        )
        assertEquals(State.Stable, state.state)
        assertEquals(
            Action.ResolveTheme,
            state.evaluate(null, tinted = false, forceRefresh = false, now = 200L) { true },
        )

        state.rememberVerifiedTheme(theme)
        assertEquals(
            Action.RestoreCached,
            state.evaluate(Any(), tinted = false, forceRefresh = false, now = 201L) { true },
        )
    }
}
