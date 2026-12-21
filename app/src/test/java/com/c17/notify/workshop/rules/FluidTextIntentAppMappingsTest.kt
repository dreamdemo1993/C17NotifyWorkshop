package com.c17.notify.workshop.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FluidTextIntentAppMappingsTest {

    @Test
    fun `parses and encodes newline separated package pairs`() {
        val mappings = mapOf(
            "tv.danmaku.bili" to "com.example.bilibili.hd",
            "com.ss.android.ugc.aweme" to "com.example.video",
        )
        val encoded = RuleStore.encodeFluidTextIntentAppMappings(mappings)
        assertEquals(mappings, RuleStore.parseFluidTextIntentAppMappings(encoded))
    }

    @Test
    fun `drops invalid, identity, duplicate and overly numerous mappings`() {
        val raw = buildString {
            appendLine("tv.danmaku.bili=com.example.hd")
            appendLine("tv.danmaku.bili=com.example.other")
            appendLine("bad package=com.example.hd")
            appendLine("com.example.same=com.example.same")
            appendLine("=com.example.hd")
            for (index in 0 until 80) appendLine("com.example.source$index=com.example.target$index")
        }
        val parsed = RuleStore.parseFluidTextIntentAppMappings(raw)
        assertEquals(64, parsed.size)
        assertEquals("com.example.other", parsed["tv.danmaku.bili"])
        assertTrue("bad package" !in parsed)
        assertTrue("com.example.same" !in parsed)
    }

    @Test
    fun `effective target follows mapping and falls back for unknown or invalid targets`() {
        val mappings = mapOf("tv.danmaku.bili" to "com.example.hd")
        assertEquals(
            "com.example.hd",
            RuleStore.effectiveFluidTextIntentTarget(mappings, "tv.danmaku.bili"),
        )
        assertEquals(
            "com.example.other",
            RuleStore.effectiveFluidTextIntentTarget(mappings, "com.example.other"),
        )
        assertEquals(
            "tv.danmaku.bili",
            RuleStore.effectiveFluidTextIntentTarget(
                mapOf("tv.danmaku.bili" to "not a package"),
                "tv.danmaku.bili",
            ),
        )
    }

    @Test
    fun `normalization keeps one target per source and is deterministic`() {
        val normalized = RuleStore.normalizeFluidTextIntentAppMappings(
            mapOf(
                "com.z.app" to "com.target.z",
                " com.a.app " to " com.target.a ",
            ),
        )
        assertEquals(
            listOf("com.a.app", "com.z.app"),
            normalized.keys.toList(),
        )
    }
}
