package com.c17.notify.workshop.hook.systemui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StatusBarIconReplacementCacheTest {
    private val cache = StatusBarIconReplacementCache<String>()

    @Test
    fun differentKeysAndProfilesNeverBorrowAnIconByPackage() {
        cache.put("0|pkg|1", "pkg", 1L, "first", true)
        assertNull(cache.lookup("0|pkg|2", "pkg", 1L))
        assertNull(cache.lookup("10|pkg|1", "pkg", null))
        assertNull(cache.lookup(null, "pkg", null))
        assertNull(cache.lookup("0|pkg|1", "other", null))
        assertEquals("first", cache.lookup("0|pkg|1", null, null)?.icon)
    }

    @Test
    fun rePostAndLateRemovalAreIsolated() {
        cache.put("key", "pkg", 1L, "first", true)
        assertNull(cache.lookup("key", "pkg", 2L))
        cache.put("key", "pkg", 2L, "second", false)
        cache.remove("key", 1L)
        assertEquals("second", cache.lookup("key", "pkg", 2L)?.icon)
        cache.remove("key", 2L)
        assertNull(cache.lookup("key", null, null))
    }

    @Test
    fun cacheIsBoundedAndIndependentPerSnapshot() {
        repeat(128) { cache.put("$it", "pkg", 1L, "$it", true) }
        assertEquals("0", cache.lookup("0", null, null)?.icon)
        cache.put("128", "pkg", 1L, "new", true)
        assertNull(cache.lookup("1", null, null))
        assertEquals("0", cache.lookup("0", null, null)?.icon)
        assertNull(StatusBarIconReplacementCache<String>().lookup("0", null, null))
        cache.clear()
        assertNull(cache.lookup("0", null, null))
    }
}
