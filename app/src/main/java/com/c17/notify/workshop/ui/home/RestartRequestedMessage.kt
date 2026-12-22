package com.c17.notify.workshop.ui.home

import com.c17.notify.workshop.R
import com.c17.notify.workshop.framework.SystemUiRestarter

/**
 * Success message for the SystemUI restart, listing only the processes that were actually
 * running and were restarted with it. MCS and the game assistant may be idle, so neither may be
 * claimed unconditionally.
 */
internal fun restartRequestedMessageRes(outcome: SystemUiRestarter.RestartOutcome): Int = when {
    outcome.mcsRestarted && outcome.gameAssistantRestarted ->
        R.string.message_restart_requested_with_mcs_and_games
    outcome.mcsRestarted -> R.string.message_restart_requested_with_mcs
    outcome.gameAssistantRestarted -> R.string.message_restart_requested_with_games
    else -> R.string.message_restart_requested
}
