package com.c17.notify.workshop.framework

import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemUiRestarterTest {
    @Test
    fun successRequiresExplicitConfirmationAndDistinguishesIdleGames() {
        assertFalse(SystemUiRestarter.parseRestartResult(0, sequenceOf("su banner", "c17:systemui")))
        assertTrue(SystemUiRestarter.parseRestartResult(0, sequenceOf("c17:both", "")))
        assertThrows(Exception::class.java) { SystemUiRestarter.parseRestartResult(0, emptySequence()) }
        assertThrows(Exception::class.java) { SystemUiRestarter.parseRestartResult(0, sequenceOf("games:123")) }
    }

    @Test
    fun failuresOverrideMarkersAndDoNotExposeShellOutput() {
        for (status in listOf(1, 20, 21, 22)) {
            val error = assertThrows(Exception::class.java) {
                SystemUiRestarter.parseRestartResult(status, sequenceOf("sensitive detail", "c17:both"))
            }
            assertFalse(error.message.orEmpty().contains("sensitive detail"))
            assertTrue(error.message.orEmpty().contains("exit $status"))
        }
    }
}
