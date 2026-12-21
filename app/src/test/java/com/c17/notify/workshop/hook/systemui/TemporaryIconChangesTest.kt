package com.c17.notify.workshop.hook.systemui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class TemporaryIconChangesTest {
    @Test
    fun failedSecondWriteRestoresBothItemsBeforeHostDispatch() {
        val rows = arrayOf("a", "b")
        var failures = 0
        var calls = 0
        TemporaryIconChanges().dispatch({ changes ->
            changes.replace("one", { rows[0] }) { rows[0] = it }
            changes.replace("two", { rows[1] }) {
                rows[1] = it
                if (it == "two") error("write failed after mutation")
            }
        }, { failures++ }) {
            calls++
            assertEquals(listOf("a", "b"), rows.toList())
        }
        assertEquals(1, failures)
        assertEquals(1, calls)
    }

    @Test
    fun unreadableItemIsSkippedWhileRealNullIsRestored() {
        var icon: String? = null
        val result = TemporaryIconChanges().dispatch({ changes ->
            changes.replace("ignored", { error("read failed") }) { error("must not write") }
            changes.replace<String?>("temporary", { icon }) { icon = it }
        }, { throw it }) { icon }
        assertEquals("temporary", result)
        assertNull(icon)
    }

    @Test
    fun hostExceptionIsPreservedAndDuplicateRowsUnwindInReverse() {
        var icon = "original"
        val failure = IllegalStateException("host failed")
        val thrown = runCatching {
            TemporaryIconChanges().dispatch({ changes ->
                changes.replace("one", { icon }) { icon = it }
                changes.replace("two", { icon }) { icon = it }
            }, { throw it }) { throw failure }
        }.exceptionOrNull()
        assertSame(failure, thrown)
        assertEquals("original", icon)
    }
}
