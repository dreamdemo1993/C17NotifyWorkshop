package com.c17.notify.workshop.rules

import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Base64
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

internal object AnipRuleSource {

    /**
     * The three catalogs of the ANIP repository. [manifestSegment] is the index file, [resSegment]
     * the directory holding one PNG per package.
     */
    private enum class CatalogKind(
        val manifestSegment: String,
        val resSegment: String,
    ) {
        App("icons/app/manifest.json", "icons/app/res"),
        Game("icons/game/manifest.json", "icons/game/res"),
        ColorOs("icons/system/coloros/manifest.json", "icons/system/coloros/res"),
    }

    /** Result of one catalog sync: the serialized payload plus rules dropped for missing icons. */
    data class SyncOutput(
        val json: String,
        val skipped: Int,
    )

    fun sync(
        httpClient: OkHttpClient,
        plan: RuleSourcePlan,
        onProgress: (RuleRepository.SyncProgress) -> Unit = {},
    ): SyncOutput {
        val manifestTotal = 3
        onProgress(RuleRepository.SyncProgress(RuleRepository.SyncPhase.Manifests, 0, manifestTotal))
        val colorOsManifest = downloadManifest(
            httpClient = httpClient,
            plan = plan,
            path = CatalogKind.ColorOs.manifestSegment,
            source = "ColorOS",
        )
        onProgress(RuleRepository.SyncProgress(RuleRepository.SyncPhase.Manifests, 1, manifestTotal))
        val gameManifest = downloadManifest(
            httpClient = httpClient,
            plan = plan,
            path = CatalogKind.Game.manifestSegment,
            source = "games",
        )
        onProgress(RuleRepository.SyncProgress(RuleRepository.SyncPhase.Manifests, 2, manifestTotal))
        val appManifest = downloadManifest(
            httpClient = httpClient,
            plan = plan,
            path = CatalogKind.App.manifestSegment,
            source = "applications",
        )
        onProgress(RuleRepository.SyncProgress(RuleRepository.SyncPhase.Manifests, 3, manifestTotal))
        val entries = mergeManifests(colorOsManifest, gameManifest, appManifest)
        return downloadRules(httpClient, plan, entries, onProgress)
    }

    private fun downloadManifest(
        httpClient: OkHttpClient,
        plan: RuleSourcePlan,
        path: String,
        source: String,
    ): JSONObject = try {
        plan.fetch(path) { url ->
            val manifest = JSONObject(downloadText(httpClient, url, RulePayloadIO.MAX_PAYLOAD_BYTES))
            check(manifest.length() > 0) { "Empty manifest for $source at $url" }
            manifest
        }
    } catch (exception: Exception) {
        throw RuleRepository.SyncFailure.Download(source, exception)
    }

    private fun mergeManifests(
        colorOsManifest: JSONObject,
        gameManifest: JSONObject,
        appManifest: JSONObject,
    ): Map<String, CatalogEntry> {
        val merged = linkedMapOf<String, CatalogEntry>()
        fun putAll(manifest: JSONObject, kind: CatalogKind) {
            manifest.keys().forEach { packageName ->
                require(RuleCatalogParser.isValidPackageName(packageName)) { "Invalid ANIP package name" }
                merged[packageName] = CatalogEntry(
                    packageName = packageName,
                    kind = kind,
                    raw = manifest.getJSONObject(packageName),
                )
                require(merged.size <= RuleCatalogParser.MAX_RULE_COUNT) { "Too many ANIP entries" }
            }
        }
        // Later sources override earlier ones for the same package.
        putAll(colorOsManifest, CatalogKind.ColorOs)
        putAll(gameManifest, CatalogKind.Game)
        putAll(appManifest, CatalogKind.App)
        return merged
    }

    private fun downloadRules(
        httpClient: OkHttpClient,
        plan: RuleSourcePlan,
        entries: Map<String, CatalogEntry>,
        onProgress: (RuleRepository.SyncProgress) -> Unit,
    ): SyncOutput {
        val targets = entries.keys.associateWith { resolveIconPackage(entries, it) }
        // A private dispatcher lets us cancel this batch without touching unrelated HTTP calls.
        val client = httpClient.newBuilder()
            .dispatcher(Dispatcher())
            .callTimeout(ICON_ROUTE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
        return collectRules(
            targets = targets,
            fetch = { target ->
                val source = entries.getValue(target)
                downloadIconBytes(client, plan, source.kind, target)?.let { Base64.getEncoder().encodeToString(it) }
            },
            encode = { name, target, artwork ->
                encodeRule(entries.getValue(name), entries.getValue(target).raw, artwork)
            },
            cancelCalls = {
                plan.cancel()
                client.dispatcher.cancelAll()
            },
            onProgress = onProgress,
        )
    }

    /** Only this coordinating thread touches the manifest objects, progress and byte budget. */
    internal fun collectRules(
        targets: Map<String, String?>,
        fetch: (String) -> String?,
        encode: (String, String, String) -> String,
        cancelCalls: () -> Unit,
        onProgress: (RuleRepository.SyncProgress) -> Unit,
        timeoutNanos: Long = TimeUnit.SECONDS.toNanos(ICON_DOWNLOAD_TIMEOUT_SECONDS),
    ): SyncOutput {
        require(targets.size <= RuleCatalogParser.MAX_RULE_COUNT) { "Too many ANIP entries" }
        val groups = linkedMapOf<String, MutableList<String>>()
        var done = 0
        targets.forEach { (name, target) ->
            if (target == null) done++ else groups.getOrPut(target) { mutableListOf() }.add(name)
        }
        fun progress() = onProgress(RuleRepository.SyncProgress(RuleRepository.SyncPhase.Icons, done, targets.size))
        progress()
        val pending = groups.keys.iterator()
        val executor = Executors.newFixedThreadPool(DOWNLOAD_PARALLELISM)
        val completed = ExecutorCompletionService<Pair<String, String?>>(executor)
        val active = linkedSetOf<Future<Pair<String, String?>>>()
        val rows = sortedMapOf<String, String>()
        var remaining = RulePayloadIO.MAX_PAYLOAD_BYTES - 2 // brackets
        // A slow proxy can take several seconds per route. The old per-task deadline killed the
        // whole batch at 30s even while other icons were still landing. Only fail when no icon
        // has completed for the whole timeout window; progress resets the clock.
        var lastProgressAt = System.nanoTime()
        try {
            while (pending.hasNext() || active.isNotEmpty()) {
                while (pending.hasNext() && active.size < DOWNLOAD_PARALLELISM) {
                    val target = pending.next()
                    active.add(completed.submit { target to fetch(target) })
                }
                val wait = (lastProgressAt + timeoutNanos - System.nanoTime()).coerceAtLeast(0L)
                if (wait == 0L) throw TimeoutException("ANIP icon download timed out")
                val future = completed.poll(wait, TimeUnit.NANOSECONDS)
                    ?: throw TimeoutException("ANIP icon download timed out")
                active.remove(future)
                lastProgressAt = System.nanoTime()
                val (target, artwork) = future.get()
                val aliases = groups.getValue(target)
                if (artwork != null) {
                    for (name in aliases) {
                        val row = encode(name, target, artwork)
                        remaining -= row.toByteArray(Charsets.UTF_8).size + if (rows.isEmpty()) 0 else 1
                        require(remaining >= 0) { "ANIP catalog exceeds the UTF-8 payload budget" }
                        rows[name] = row
                    }
                }
                done += aliases.size
                progress()
            }
        } catch (exception: ExecutionException) {
            val cause = exception.cause
            if (cause is Error) throw cause
            throw RuleRepository.SyncFailure.Download("ANIP icons", cause as? Exception ?: exception)
        } catch (exception: TimeoutException) {
            throw RuleRepository.SyncFailure.Download("ANIP icons", exception)
        } catch (exception: InterruptedException) {
            Thread.currentThread().interrupt()
            throw RuleRepository.SyncFailure.Download("ANIP icons", exception)
        } finally {
            if (active.isNotEmpty()) cancelCalls()
            active.forEach { it.cancel(true) }
            executor.shutdownNow()
        }
        check(rows.isNotEmpty()) { "No rule entries could be downloaded from ANIP" }
        return SyncOutput(
            json = rows.values.joinToString(separator = ",", prefix = "[", postfix = "]"),
            skipped = targets.size - rows.size,
        )
    }

    private fun encodeRule(entry: CatalogEntry, sourceEntry: JSONObject, artwork: String): String {
        val label = readLabel(entry.raw).ifBlank { readLabel(sourceEntry) }.ifBlank { entry.packageName }
        val color = readColor(entry.raw).ifBlank { readColor(sourceEntry) }
        val contributors = entry.raw.optString("contributors")
            .ifBlank { sourceEntry.optString("contributors") }
        return JSONObject()
            .put("appName", label)
            .put("packageName", entry.packageName)
            .put("iconBitmap", artwork)
            .put("iconColor", normalizeColor(color))
            .put("contributorName", contributors)
            .put("isEnabled", true)
            .put("isEnabledAll", entry.raw.optBoolean("overlay", sourceEntry.optBoolean("overlay", false)))
            .toString()
    }

    private fun resolveIconPackage(
        entries: Map<String, CatalogEntry>,
        packageName: String,
    ): String? {
        val visited = linkedSetOf<String>()
        var current = packageName
        while (visited.add(current)) {
            val entry = entries[current] ?: return null
            val target = entry.raw.optString("target").trim()
            if (target.isEmpty()) return current
            if (!RuleCatalogParser.isValidPackageName(target)) return null
            current = target
        }
        return null
    }

    private fun downloadIconBytes(
        httpClient: OkHttpClient,
        plan: RuleSourcePlan,
        kind: CatalogKind,
        packageName: String,
    ): ByteArray? =
        plan.fetchIcon("${kind.resSegment}/$packageName.png") { url ->
            val bytes = downloadBytes(httpClient, url, IconAsset.MAX_ICON_BYTES)
            // Some proxies answer blocked requests with a 200 HTML page; treat that as a bad route
            // instead of storing the page as a PNG payload.
            check(looksLikeImage(bytes)) { "Response is not an image for $url" }
            bytes
        }

    private fun looksLikeImage(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val png = bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        val jpeg = bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
        val webp = bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        return png || jpeg || webp
    }

    private fun downloadText(
        httpClient: OkHttpClient,
        url: String,
        maxBytes: Int,
    ): String {
        val bytes = downloadBytes(httpClient, url, maxBytes)
        return bytes.toString(Charsets.UTF_8).trim()
    }

    private fun downloadBytes(
        httpClient: OkHttpClient,
        url: String,
        maxBytes: Int,
    ): ByteArray {
        val request = Request.Builder().url(url).get().build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw RuleHttpException(response.code, url)
            val contentLength = response.body.contentLength()
            require(contentLength < 0L || contentLength <= maxBytes) {
                "Response exceeds $maxBytes bytes for $url"
            }
            return response.body.byteStream().use { input ->
                RulePayloadIO.readBytes(input, maxBytes)
            }
        }
    }

    private fun readLabel(raw: JSONObject): String {
        when (val label = raw.opt("label")) {
            is String -> return label.trim()
            is JSONObject -> {
                label.optString("zh-CN").trim().takeIf(String::isNotEmpty)?.let { return it }
                label.optString("en").trim().takeIf(String::isNotEmpty)?.let { return it }
                val iterator = label.keys()
                while (iterator.hasNext()) {
                    val value = label.optString(iterator.next()).trim()
                    if (value.isNotEmpty()) return value
                }
            }
        }
        return ""
    }

    private fun readColor(raw: JSONObject): String = raw.optString("color").trim()

    private fun normalizeColor(raw: String): String {
        if (raw.isBlank()) return ""
        return if (raw.startsWith('#')) raw else "#$raw"
    }

    private data class CatalogEntry(
        val packageName: String,
        val kind: CatalogKind,
        val raw: JSONObject,
    )

    private const val DOWNLOAD_PARALLELISM = 8
    private const val ICON_DOWNLOAD_TIMEOUT_SECONDS = 60L
    private const val ICON_ROUTE_TIMEOUT_SECONDS = 10L
}
