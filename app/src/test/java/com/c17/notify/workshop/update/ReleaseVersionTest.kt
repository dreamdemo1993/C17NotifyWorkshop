package com.c17.notify.workshop.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseVersionTest {
    @Test fun comparesDailyBuildsAndHistoricalTags() {
        assertEquals(1, compareReleaseVersions("re25", "re24.99"))
        assertEquals(-1, compareReleaseVersions("re24", "re24.1"))
        assertEquals(0, compareReleaseVersions("re.19", "re19.0"))
        assertEquals(0, compareReleaseVersions("v3.4.5-cn", "3.4.5"))
    }

    @Test fun malformedVersionsAreNotLatest() {
        for (bad in listOf("", "re25foo", "re..24", "re25.", "re25-beta", "test24", "re2147483648")) {
            assertNull(compareReleaseVersions(bad, "re24"))
            assertNull(compareReleaseVersions("re24", bad))
        }
    }
}
