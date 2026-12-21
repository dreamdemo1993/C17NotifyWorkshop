package com.c17.notify.workshop.hook.systemui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelTimingTest {
    @Test
    fun retryLaddersArePositiveAndStrictlyOrdered() {
        val ladders = listOf(
            PanelTiming.HOST_AVATAR_GRACE_MILLIS,
            PanelTiming.SETTLED_AVATAR_LADDER_MILLIS,
            PanelTiming.HOST_AVATAR_RETRIGGER_MILLIS,
            PanelTiming.PLACEHOLDER_PROBE_MILLIS,
            PanelTiming.CHILD_ROW_REAPPLY_DELAYS,
            PanelTiming.GROUP_SUMMARY_REFILL_DELAYS_MILLIS,
        )
        for (ladder in ladders) {
            assertTrue(ladder.isNotEmpty())
            assertTrue(ladder.first() >= 0L)
            assertTrue(ladder.toList().zipWithNext().all { (left, right) -> left < right })
        }
        assertTrue(PanelTiming.TAKEOVER_QUIET_INTERVAL_MILLIS > 0L)
        assertTrue(PanelTiming.HOST_AVATAR_GRACE_MILLIS.isNotEmpty())
        assertTrue(PanelTiming.HOST_AVATAR_RETRIGGER_MILLIS.lastIndex > PanelTiming.HOST_AVATAR_FALLBACK_BEAT)
        assertTrue(PanelTiming.AVATAR_RETRIGGER_CAPACITY > 0)
    }

    @Test
    fun themedHoldSharesOneWindowConstant() {
        assertEquals(ThemedHeaderHold.HOLD_WINDOW_MILLIS, PanelTiming.THEMED_HOLD_WINDOW_MILLIS)
    }
}
