package com.c17.notify.workshop.rules

import org.junit.Assert.assertEquals
import org.junit.Test

class IconPreviewTest {
    @Test fun previewNeverDecodesBelowRequestedSize() {
        assertEquals(4, IconAsset.sampleFor(512, 128))
        assertEquals(2, IconAsset.sampleFor(512, 129))
        assertEquals(1, IconAsset.sampleFor(96, 128))
        assertEquals(1, IconAsset.sampleFor(0, 0))
    }
}
