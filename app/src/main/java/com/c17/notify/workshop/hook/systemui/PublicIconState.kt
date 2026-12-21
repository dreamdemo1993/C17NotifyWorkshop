package com.c17.notify.workshop.hook.systemui

/** A host photo may be remembered for the fast path but must never be treated as ours to tint. */
internal class PublicIconState<T : Any>(initial: T?) {
    enum class Action { Keep, Inspect, Repair }

    private var last = initial
    private var ours = true

    fun remember(value: T?, moduleArtwork: Boolean) {
        last = value
        ours = moduleArtwork
    }

    fun action(current: T?, tinted: Boolean): Action = when {
        current == null -> Action.Repair
        current !== last -> Action.Inspect
        ours && tinted -> Action.Repair
        else -> Action.Keep
    }
}
