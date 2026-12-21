package com.c17.notify.workshop.hook.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageBadgeBindingsTest {
    private val bindings = MessageBadgeBindings<Any, Any>()
    private val row = Any()
    private val released = mutableListOf<Any>()

    private fun bind(target: Any = row) = checkNotNull(bindings.begin(target, true) { released.add(it) })

    @Test
    fun unresolvedRebindReleasesPreviousBadgeBeforeReplacementIsAvailable() {
        val old = bind()
        val badge = Any()
        assertTrue(bindings.claim(row, old, badge))
        val next = bind()
        assertEquals(listOf(badge), released)
        assertTrue(bindings.isCurrent(row, next))
        assertFalse(bindings.claim(row, old, badge))
    }

    @Test
    fun nonMessageBindDropsClaimAndCancelsQueuedRetry() {
        val old = bind()
        val badge = Any()
        assertTrue(bindings.claim(row, old, badge))
        assertNull(bindings.begin(row, false) { released.add(it) })
        assertFalse(bindings.isCurrent(row, old))
        assertFalse(bindings.claim(row, old, badge))
        bind()
        assertEquals(listOf(badge), released)
    }

    @Test
    fun lateRetryCannotOverwriteNewClaimOrAffectAnotherHolder() {
        val pending = bind()
        val other = Any()
        val sibling = bind(other)
        val next = bind()
        val badge = Any()
        assertTrue(bindings.claim(row, next, badge))
        assertFalse(bindings.claim(row, pending, Any()))
        assertTrue(bindings.isCurrent(other, sibling))
        bind()
        assertEquals(listOf(badge), released)
    }
}
