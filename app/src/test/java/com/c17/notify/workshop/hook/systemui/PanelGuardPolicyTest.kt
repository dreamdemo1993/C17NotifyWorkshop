package com.c17.notify.workshop.hook.systemui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelGuardPolicyTest {
    @Test
    fun retriggerClaimsRequireCooldownAndReleaseOnlyOwnToken() {
        val claims = AvatarRetriggerClaims(capacity = 8, cooldownMillis = 30_000L)
        val first = claims.arm("row-a", "row-a#100", now = 1_000L)!!
        assertTrue(claims.isCurrent("row-a", first))
        assertNull(claims.arm("row-a", "row-a#100", now = 20_000L))

        claims.release("row-a", first)
        assertNull(claims.arm("row-a", "row-a#100", now = 5_000L))
        val second = claims.arm("row-a", "row-a#100", now = 31_000L)!!
        claims.release("row-a", first)
        assertTrue(claims.isCurrent("row-a", second))
        claims.cancel("row-a")
        assertFalse(claims.isCurrent("row-a", second))
    }

    @Test
    fun newPostAndCapacityEvictionAllowFreshRetry() {
        val claims = AvatarRetriggerClaims(capacity = 3, cooldownMillis = 30_000L)
        val first = claims.arm("row-a", "row-a#100", now = 1_000L)!!
        val second = claims.arm("row-b", "row-b#100", now = 1_001L)!!
        assertTrue(claims.isCurrent("row-b", second))
        assertNull(claims.arm("row-a", "row-a#200", now = 1_100L))

        val third = claims.arm("row-c", "row-c#100", now = 1_200L)!!
        assertTrue(claims.isCurrent("row-c", third))
        val fourth = claims.arm("row-d", "row-d#100", now = 1_300L)!!
        assertFalse(claims.isCurrent("row-a", first))
        assertFalse(claims.isCurrent("row-b", second))
        assertFalse(claims.isCurrent("row-c", third))
        assertTrue(claims.isCurrent("row-d", fourth))
    }

    @Test
    fun themedHoldWaitsForWindowAndChecksOnlyThen() {
        val hold = ThemedHeaderHold("row-a", settledAt = 10_000L, content = "title\u0000body")
        var contentReads = 0
        var avatarChecks = 0
        fun shouldYield(now: Long, key: String = "row-a", content: String? = "title\u0000body") =
            hold.shouldYieldToHostAvatar(
                nowMillis = now,
                currentKey = key,
                currentContent = { contentReads++; content },
                hasRenderableAvatar = { avatarChecks++; true },
            )

        assertFalse(shouldYield(now = 15_999L))
        assertFalse(shouldYield(now = 16_000L, key = "row-b"))
        assertEquals(0, contentReads)
        assertEquals(0, avatarChecks)
        assertFalse(shouldYield(now = 16_000L))
        assertEquals(1, contentReads)
        assertEquals(0, avatarChecks)
    }

    @Test
    fun newContentOrUnavailableAvatarControlsThemedHold() {
        val hold = ThemedHeaderHold("row-a", settledAt = 10_000L, content = "old")
        var avatarAvailable = false
        fun shouldYield(content: String?) = hold.shouldYieldToHostAvatar(
            nowMillis = 16_000L,
            currentKey = "row-a",
            currentContent = { content },
            hasRenderableAvatar = { avatarAvailable },
        )

        assertFalse(shouldYield("new"))
        avatarAvailable = true
        assertTrue(shouldYield("new"))
        assertFalse(shouldYield("old"))
        assertTrue(shouldYield(null))
        assertTrue(ThemedHeaderHold("row-a", 10_000L, null).shouldYieldToHostAvatar(
            16_000L, "row-a", { "first photo" }, { true },
        ))
    }
}
