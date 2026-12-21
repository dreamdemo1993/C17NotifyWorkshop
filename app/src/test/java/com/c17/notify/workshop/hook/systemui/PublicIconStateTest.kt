package com.c17.notify.workshop.hook.systemui

import com.c17.notify.workshop.hook.systemui.PublicIconState.Action
import org.junit.Assert.assertEquals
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
}
