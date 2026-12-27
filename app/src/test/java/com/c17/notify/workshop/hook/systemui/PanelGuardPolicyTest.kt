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

    @Test
    fun newerPostTimeReleasesSameMessageHoldWhenAvatarArrives() {
        // WeChat re-posts the SAME message (identical title/body) when the sender photo loads.
        // The old rule vetoed signature == content forever; postTime advance releases ONLY
        // when text is unchanged, never for a genuinely new message inside the 6s window.
        val hold = ThemedHeaderHold(
            key = "row-a",
            settledAt = 10_000L,
            content = "same-title\u0000same-body",
            postTime = 1_000L,
        )
        var contentReads = 0
        var avatarChecks = 0
        fun shouldYield(
            now: Long,
            postTime: Long,
            text: String = "same-title\u0000same-body",
            avatar: Boolean = true,
        ) =
            hold.shouldYieldToHostAvatar(
                nowMillis = now,
                currentKey = "row-a",
                currentContent = { contentReads++; text },
                hasRenderableAvatar = { avatarChecks++; avatar },
                currentPostTime = postTime,
            )

        // Ordinary re-bind of the exact same post inside the 6s window still holds (no flip).
        assertFalse(shouldYield(now = 10_500L, postTime = 1_000L))
        assertEquals(0, contentReads)
        assertEquals(0, avatarChecks)

        // Re-post with a newer postTime inside the 6s window releases once, but only if a
        // renderable avatar is actually present now.
        assertTrue(shouldYield(now = 10_600L, postTime = 1_001L, avatar = true))
        assertEquals(1, contentReads)
        assertEquals(1, avatarChecks)

        // A genuinely NEW message (postTime advanced AND content changed) inside 6s must NOT
        // bypass the hold window: it keeps the theme icon and does not even probe pixels yet.
        assertFalse(
            shouldYield(
                now = 10_800L,
                postTime = 1_002L,
                text = "second-message\u0000new-body",
                avatar = true,
            )
        )
        assertEquals(2, contentReads)
        assertEquals(1, avatarChecks)

        // After the 6s window, a newer post carrying a photo may yield as usual.
        assertTrue(
            shouldYield(
                now = 16_000L,
                postTime = 1_002L,
                text = "second-message\u0000new-body",
                avatar = true,
            )
        )
        assertEquals(3, contentReads)
        assertEquals(2, avatarChecks)

        // A newer postTime that still has no renderable avatar does not yield.
        assertFalse(shouldYield(now = 10_900L, postTime = 1_003L, avatar = false))
        assertEquals(4, contentReads)
        assertEquals(3, avatarChecks)
    }
}
