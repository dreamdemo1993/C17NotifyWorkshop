package com.c17.notify.workshop.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

class AnipRuleSourceTest {
    private val config = RuleSourceConfig()
    private val path = "icons/app/res/com.example.png"

    @Test
    fun staleProxyMissStillTriesOtherRoutesAndPromotesWinner() {
        val plan = RuleSourcePlan(config)
        val attempted = mutableListOf<String>()
        val result = plan.fetchIcon(path) { url ->
            attempted += url
            if (url != config.jsDelivrUrl(path)) throw RuleHttpException(404, url)
            "icon"
        }
        assertEquals("icon", result)
        assertEquals(config.resolve(config.type, path), attempted.first())
        assertEquals(4, attempted.size)
        assertEquals(config.jsDelivrUrl(path), plan.fetchIcon(path) { it })
    }

    @Test
    fun explicitOriginMissSurvivesBrokenProxiesButManifestRemainsRequired() {
        val plan = RuleSourcePlan(config)
        assertNull(plan.fetchIcon<String>(path) { url ->
            if (url == config.rawUrl(path)) throw RuleHttpException(410, url)
            throw IOException("proxy unavailable")
        })
        assertThrows(RuleHttpException::class.java) {
            plan.fetch<String>("manifest.json") { throw RuleHttpException(404, it) }
        }
    }

    @Test
    fun proxyMissWithUnreachableOriginIsNotEvidenceOfMissingArtwork() {
        assertThrows(IOException::class.java) {
            RuleSourcePlan(config).fetchIcon<String>(path) { url ->
                if (url == config.rawUrl(path)) throw IOException("network down")
                throw RuleHttpException(404, url)
            }
        }
    }

    @Test
    fun customSourceMayNotMirrorTheConfiguredGithubRepository() {
        val custom = config.copy(type = RuleSourceType.Custom, customBaseUrl = "https://example.org/main")
        val plan = RuleSourcePlan(custom)
        assertThrows(RuleHttpException::class.java) {
            plan.fetchIcon<String>(path) { url ->
                if (url.startsWith(custom.customBaseUrl)) throw RuleHttpException(503, url)
                throw RuleHttpException(404, url)
            }
        }
        assertNull(plan.fetchIcon<String>(path) { throw RuleHttpException(404, it) })
    }

    @Test
    fun cancellationPreventsRetryEvenIfNetworkLibraryClearedTheInterruptFlag() {
        val plan = RuleSourcePlan(config)
        var attempts = 0
        assertThrows(InterruptedException::class.java) {
            plan.fetchIcon<String>(path) {
                attempts++
                plan.cancel()
                throw IOException("cancelled")
            }
        }
        assertEquals(1, attempts)
    }

    @Test
    fun aliasesShareOneDownloadAndProgressCountsPackagesOnCoordinatorThread() {
        val coordinator = Thread.currentThread()
        val progress = mutableListOf<Int>()
        val requests = AtomicInteger()
        val output = AnipRuleSource.collectRules(
            targets = linkedMapOf("z" to "a", "a" to "a", "badAlias" to null, "missing" to "missing"),
            fetch = { if (it == "a") { requests.incrementAndGet(); "icon" } else null },
            encode = { name, _, icon -> "\"$name:$icon\"" },
            cancelCalls = { error("Successful batch should not cancel requests") },
            onProgress = {
                assertSame(coordinator, Thread.currentThread())
                assertEquals(4, it.total)
                progress += it.done
            },
        )
        assertEquals(1, requests.get())
        assertEquals("[\"a:icon\",\"z:icon\"]", output.json)
        assertEquals(2, output.skipped)
        assertEquals(4, progress.last())
        assertEquals(progress.sorted(), progress)
    }

    @Test
    fun partialDownloadCannotProduceACatalogAfterTransportFailure() {
        val encoded = CountDownLatch(1)
        val failure = assertThrows(RuleRepository.SyncFailure.Download::class.java) {
            AnipRuleSource.collectRules(
                targets = mapOf("first" to "first", "second" to "second"),
                fetch = {
                    if (it == "second") {
                        check(encoded.await(5, TimeUnit.SECONDS))
                        throw IOException("offline")
                    }
                    "ok"
                },
                encode = { _, _, _ -> encoded.countDown(); "{}" },
                cancelCalls = {},
                onProgress = {},
            )
        }
        assertTrue(failure.cause is IOException)
    }

    @Test
    fun timeoutCancelsBatchAndDoesNotPublishLateProgress() {
        val blocked = CountDownLatch(1)
        var cancelled = false
        val progress = mutableListOf<Int>()
        val failure = assertThrows(RuleRepository.SyncFailure.Download::class.java) {
            AnipRuleSource.collectRules(
                targets = mapOf("a" to "a"),
                fetch = { blocked.await(5, TimeUnit.SECONDS); "late" },
                encode = { _, _, _ -> "{}" },
                cancelCalls = { cancelled = true; blocked.countDown() },
                onProgress = { progress += it.done },
                timeoutNanos = TimeUnit.MILLISECONDS.toNanos(10),
            )
        }
        assertTrue(cancelled)
        assertTrue(failure.cause is TimeoutException)
        assertEquals(listOf(0), progress)
    }

    @Test
    fun progressResetsTimeoutWindowWhileOtherIconsAreStillLanding() {
        val result = AnipRuleSource.collectRules(
            targets = linkedMapOf("slow" to "slow", "fast" to "fast"),
            fetch = { target ->
                Thread.sleep(if (target == "slow") 140 else 60)
                target
            },
            encode = { name, _, icon -> "\"$name:$icon\"" },
            cancelCalls = { error("Progress should keep the batch alive") },
            onProgress = {},
            timeoutNanos = TimeUnit.MILLISECONDS.toNanos(100),
        )
        assertEquals("[\"fast:fast\",\"slow:slow\"]", result.json)
    }

    @Test
    fun excessiveCountFailsBeforeFetchingAndUtf8BudgetCountsEveryAlias() {
        var fetched = false
        assertThrows(IllegalArgumentException::class.java) {
            AnipRuleSource.collectRules(
                targets = (0..RuleCatalogParser.MAX_RULE_COUNT).associate { "p$it" to "p" },
                fetch = { fetched = true; "ok" },
                encode = { _, _, _ -> "{}" },
                cancelCalls = {},
                onProgress = {},
            )
        }
        assertFalse(fetched)
        val row = "图".repeat(1024 * 1024)
        assertThrows(IllegalArgumentException::class.java) {
            AnipRuleSource.collectRules(
                targets = mapOf("a" to "a", "b" to "a", "c" to "a"),
                fetch = { "ok" },
                encode = { _, _, _ -> row },
                cancelCalls = {},
                onProgress = {},
            )
        }
    }

    @Test
    fun paddedBase64LimitMatchesRawBytesEvenWhenLengthIsAmbiguous() {
        fun encoded(size: Int) = Base64.getEncoder().encodeToString(ByteArray(size))
        for (size in listOf(192 * 1024, 192 * 1024 + 1, IconAsset.MAX_ICON_BYTES)) {
            assertEquals(size, IconAsset.decodeBase64(encoded(size)).size)
        }
        assertThrows(IllegalArgumentException::class.java) {
            IconAsset.decodeBase64(encoded(IconAsset.MAX_ICON_BYTES + 1))
        }
    }

    @Test
    fun identicalAssetsDoNotMergePerPackageOverrides() {
        val input = RuleInput("A", "com.a", "shared", "", "", true, false)
        val catalog = RuleCatalogParser.fromInputs(listOf(input, input.copy(packageName = "com.b"))) {
            IconAsset.fromBytesForTest(byteArrayOf(1))
        }
        val rules = catalog.resolve(RuleOverrides(enabled = mapOf("com.a" to false))).rules
        assertSame(rules.first().iconAsset, rules.last().iconAsset)
        assertFalse(rules.first().isEnabled)
        assertTrue(rules.last().isEnabled)
    }
}
