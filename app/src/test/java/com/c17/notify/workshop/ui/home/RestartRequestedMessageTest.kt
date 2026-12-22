package com.c17.notify.workshop.ui.home

import com.c17.notify.workshop.R
import com.c17.notify.workshop.framework.SystemUiRestarter
import org.junit.Assert.assertEquals
import org.junit.Test

class RestartRequestedMessageTest {
    private fun messageRes(mcsRestarted: Boolean, gameAssistantRestarted: Boolean): Int =
        restartRequestedMessageRes(
            SystemUiRestarter.RestartOutcome(
                gameAssistantRestarted = gameAssistantRestarted,
                mcsRestarted = mcsRestarted,
            )
        )

    @Test
    fun successMessageListsOnlyTheProcessesThatWereRestarted() {
        assertEquals(
            R.string.message_restart_requested,
            messageRes(mcsRestarted = false, gameAssistantRestarted = false),
        )
        assertEquals(
            R.string.message_restart_requested_with_mcs,
            messageRes(mcsRestarted = true, gameAssistantRestarted = false),
        )
        assertEquals(
            R.string.message_restart_requested_with_games,
            messageRes(mcsRestarted = false, gameAssistantRestarted = true),
        )
        assertEquals(
            R.string.message_restart_requested_with_mcs_and_games,
            messageRes(mcsRestarted = true, gameAssistantRestarted = true),
        )
    }
}
