package com.c17.notify.workshop.hook.systemui

import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.StatusBarNotification
import android.util.LruCache
import androidx.core.graphics.drawable.toDrawable
import com.c17.notify.workshop.diagnostics.DiagnosticEvent
import com.c17.notify.workshop.diagnostics.DiagnosticLevel
import com.c17.notify.workshop.diagnostics.Diagnostics
import com.c17.notify.workshop.diagnostics.OccurrencePolicy
import com.c17.notify.workshop.hook.HookRegistrar
import com.c17.notify.workshop.hook.icon.ThemeIconProvider
import com.c17.notify.workshop.hook.runtimeFailure
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Data-layer hooks on `SharedIconManagerImpl.getSharedNotificationIcon`.
 *
 * Two parts, isolated by design:
 * 1. Step 0 read-only probe — always installed and always logs in Release (via
 *    `icon.shared_data_probe`, whitelisted in TRACED_EVENTS, self-throttled so we do not build
 *    diagnostic strings on skipped passes). Measures call coverage per caller / public-layout state.
 * 2. C1 return-value replacement — strictly opt-in via `Settings.Global.c17_data_layer_icon_enabled`
 *    (default 0 = OFF). Only `z=false`, only non-ongoing / non-media / non-summary rows, only cached
 *    theme bitmaps (never a main-thread UxIcon cold resolve), always a fresh [BitmapDrawable] per call.
 */
internal class SharedIconDataHooks(
    private val hooks: HookRegistrar,
    private val diagnostics: Diagnostics,
    private val configuration: SystemUiConfiguration,
    private val themeIcons: ThemeIconProvider,
    private val members: SharedIconDataMembers,
) {
    private class Served(val revision: Long, val drawable: Drawable)

    private val servedByKey = LruCache<String, Served>(64)
    private val servedInstanceRevisions: MutableMap<Drawable, Long> =
        Collections.synchronizedMap(WeakHashMap<Drawable, Long>())

    private val counts = ConcurrentHashMap<String, AtomicInteger>()
    private val detailedLogged: MutableSet<String> = ConcurrentHashMap.newKeySet()
    @Volatile private var lastSummaryAtMs = 0L

    @Volatile private var switchCached = SharedIconDataPolicy.DEFAULT_RUNTIME_SWITCH_ENABLED
    @Volatile private var switchCheckedAtMs = 0L
    @Volatile private var appContext: Context? = null

    fun install() {
        diagnostics.report(
            level = DiagnosticLevel.Info,
            event = DiagnosticEvent.SharedIconDataProbe,
            message = "共享图标数据层探针已安装；C1 替换默认关闭",
            attributes = mapOf(
                "method" to members.getSharedNotificationIcon.toString(),
                "replaceSwitch" to SharedIconDataPolicy.SETTING_KEY,
                "replaceDefault" to SharedIconDataPolicy.DEFAULT_RUNTIME_SWITCH_ENABLED,
            ),
            occurrence = OccurrencePolicy.Once("shared_icon_data:installed"),
        )
        hooks.install(
            members.getSharedNotificationIcon,
            "systemui.shared_icon.getSharedNotificationIcon",
        ) { chain ->
            // Master diagnostics switch: when off (and the opt-in C1 switch is also off) skip the
            // probe entirely before building a stack trace or touching Settings/reflection.
            val loggingEnabled = diagnostics.isLoggingEnabled()
            if (!loggingEnabled) {
                val context = appContext() ?: return@install chain.proceed()
                if (!isRuntimeSwitchEnabled(context)) return@install chain.proceed()
            }
            val entry = chain.args.getOrNull(0)
            val z = chain.args.getOrNull(1) as? Boolean ?: false
            val caller = classifyCallerSafe()
            val sbn = resolveSbn(entry)
            val publicLabel = resolvePublicLabel(entry)
            val context = appContext()

            val replacement = if (context != null && sbn != null) {
                tryResolveReplacement(context, entry, z, caller, sbn)
            } else {
                null
            }
            if (replacement != null) {
                if (loggingEnabled) {
                    recordProbe(entry, z, caller, publicLabel, sbn, "themed_data", replaced = true)
                }
                return@install replacement
            }

            val result = chain.proceed()
            if (loggingEnabled) {
                runCatching {
                    recordProbe(
                        entry = entry,
                        z = z,
                        caller = caller,
                        publicLabel = publicLabel,
                        sbn = sbn,
                        resultTag = result?.javaClass?.simpleName ?: "null",
                        replaced = false,
                    )
                }
            }
            result
        }
    }

    /**
     * True while [drawable] is the exact artwork (or bitmap-backed clone of it) that the data-layer
     * hook handed to the host for [key] under the current config revision. Panel View guards use this
     * to stay off a slot that the data layer already supplies.
     */
    fun isDataLayerArtwork(key: String, drawable: Drawable?): Boolean {
        if (drawable == null || !switchCached) return false
        val currentRevision = configuration.snapshot.revision
        val instanceRevision = synchronized(servedInstanceRevisions) {
            servedInstanceRevisions[drawable]
        }
        if (instanceRevision != null) {
            if (SharedIconDataPolicy.isCurrentClaim(instanceRevision, currentRevision)) return true
            synchronized(servedInstanceRevisions) { servedInstanceRevisions.remove(drawable) }
        }
        val served = synchronized(servedByKey) { servedByKey.get(key) } ?: return false
        if (!SharedIconDataPolicy.isCurrentClaim(served.revision, currentRevision)) {
            synchronized(servedByKey) { servedByKey.remove(key) }
            return false
        }
        if (served.drawable === drawable) return true
        val left = served.drawable as? BitmapDrawable
        val right = drawable as? BitmapDrawable
        return left != null && right != null && left.bitmap === right.bitmap
    }

    private fun tryResolveReplacement(
        context: Context,
        entry: Any?,
        z: Boolean,
        caller: SharedIconDataPolicy.Caller,
        sbn: StatusBarNotification,
    ): Drawable? {
        return try {
            tryResolveReplacementInner(context, entry, z, caller, sbn)
        } catch (cause: Throwable) {
            diagnostics.runtimeFailure(
                scope = "shared_icon:c1",
                message = "共享图标数据层 C1 替换异常，交回宿主",
                cause = cause,
                revision = configuration.snapshot.revision,
            )
            null
        }
    }

    private fun tryResolveReplacementInner(
        context: Context,
        entry: Any?,
        z: Boolean,
        caller: SharedIconDataPolicy.Caller,
        sbn: StatusBarNotification,
    ): Drawable? {
        val switchOn = isRuntimeSwitchEnabled(context)
        if (!switchOn) return null
        val snapshot = configuration.snapshot
        val panelEnabled = snapshot.config.panelIconReplacementEnabled
        val themeEnabled = snapshot.resolver.panelThemeIconsEnabled()
        if (!panelEnabled || !themeEnabled) return null
        // Cheap pre-filters before touching ThemeIconProvider: never z=true, colour or badge paths.
        if (z || caller == SharedIconDataPolicy.Caller.GroupColor ||
            caller == SharedIconDataPolicy.Caller.HeaderBadge
        ) return null

        val notification = sbn.notification ?: return null
        val flags = notification.flags
        val isOngoing = (flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE)) != 0
        val isMedia = notification.category == Notification.CATEGORY_TRANSPORT ||
            notification.extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true
        val isGroupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val cached = if (!isOngoing && !isMedia && !isGroupSummary) {
            themeIcons.peekCached(context, sbn)
        } else {
            null
        }
        if (!SharedIconDataPolicy.canReplaceWithTheme(
                runtimeSwitchEnabled = switchOn,
                useAppIconParam = z,
                caller = caller,
                panelIconReplacementEnabled = panelEnabled,
                panelThemeIconsEnabled = themeEnabled,
                hasCachedTheme = cached != null,
                isOngoing = isOngoing,
                isMedia = isMedia,
                isGroupSummary = isGroupSummary,
            )
        ) return null
        val bitmap = cached ?: return null
        val drawable = bitmap.toDrawable(context.resources)
        val key = entryKey(entry, sbn) ?: return null
        synchronized(servedByKey) {
            servedByKey.put(key, Served(snapshot.revision, drawable))
        }
        synchronized(servedInstanceRevisions) {
            servedInstanceRevisions[drawable] = snapshot.revision
        }
        return drawable
    }

    private fun recordProbe(
        entry: Any?,
        z: Boolean,
        caller: SharedIconDataPolicy.Caller,
        publicLabel: String,
        sbn: StatusBarNotification?,
        resultTag: String,
        replaced: Boolean,
    ) {
        val group = when (caller) {
            SharedIconDataPolicy.Caller.HeaderPlain -> "plain"
            SharedIconDataPolicy.Caller.HeaderBadge -> "badge"
            SharedIconDataPolicy.Caller.GroupSummary -> "summary"
            else -> "other"
        }
        val bucket = "$group|z=$z|pub=$publicLabel"
        counts.computeIfAbsent(bucket) { AtomicInteger() }.incrementAndGet()

        val pkg = sbn?.packageName ?: "unknown"
        val detailKey = "$group:$z:$publicLabel:$pkg"
        if (detailKey !in detailedLogged && detailedLogged.size < MAX_DETAILED_SCOPES) {
            detailedLogged.add(detailKey)
            val smallIconType = runCatching { sbn?.notification?.smallIcon?.type }.getOrNull()
            diagnostics.report(
                level = DiagnosticLevel.Info,
                event = DiagnosticEvent.SharedIconDataProbe,
                message = if (replaced) "共享图标数据层已供给主题图标" else "共享图标数据层命中记录",
                attributes = mapOf(
                    "package" to pkg,
                    "z" to z,
                    "caller" to caller.logName,
                    "public" to publicLabel,
                    "smallIconType" to (smallIconType?.toString() ?: "null"),
                    "result" to resultTag,
                    "replaced" to replaced,
                ),
                occurrence = OccurrencePolicy.Once("shared_icon_detail:$detailKey"),
            )
        }

        val now = SystemClock.uptimeMillis()
        if (now - lastSummaryAtMs >= SUMMARY_INTERVAL_MILLIS) {
            lastSummaryAtMs = now
            diagnostics.report(
                level = DiagnosticLevel.Info,
                event = DiagnosticEvent.SharedIconDataProbe,
                message = "共享图标数据层 60s 调用覆盖汇总（pub=1 为公开隐藏内容形态）",
                attributes = mapOf(
                    "plain" to formatGroup("plain"),
                    "badge" to formatGroup("badge"),
                    "summary" to formatGroup("summary"),
                    "other" to formatGroup("other"),
                    "replaceSwitch" to switchCached,
                ),
                occurrence = OccurrencePolicy.RateLimited("shared_icon_probe:summary", SUMMARY_INTERVAL_MILLIS),
            )
        }
    }

    private fun formatGroup(group: String): String {
        fun count(z: Boolean, pub: String): Int =
            counts["$group|z=$z|pub=$pub"]?.get() ?: 0
        val parts = listOf(
            "z0priv" to count(false, "0"),
            "z0pub" to count(false, "1"),
            "z0unk" to count(false, "u"),
            "z1priv" to count(true, "0"),
            "z1pub" to count(true, "1"),
            "z1unk" to count(true, "u"),
        ).filter { it.second > 0 }.map { "${it.first}=${it.second}" }
        return if (parts.isEmpty()) "none" else parts.joinToString(",")
    }

    private fun classifyCallerSafe(): SharedIconDataPolicy.Caller = runCatching {
        val trace = Throwable().stackTrace
        val limit = minOf(trace.size, MAX_STACK_FRAMES)
        val names = ArrayList<String>(limit)
        for (i in 0 until limit) names.add(trace[i].className)
        SharedIconDataPolicy.classifyCaller(names)
    }.getOrDefault(SharedIconDataPolicy.Caller.Unknown)

    private fun resolveSbn(entry: Any?): StatusBarNotification? {
        entry ?: return null
        return try {
            members.notificationEntryGetSbn.invoke(entry) as? StatusBarNotification
        } catch (_: Throwable) {
            null
        }
    }

    private fun entryKey(entry: Any?, sbn: StatusBarNotification): String? {
        val keyMethod = members.notificationEntryGetKey
        val fromMethod = if (entry != null && keyMethod != null) {
            runCatching { keyMethod.invoke(entry) as? String }.getOrNull()
        } else {
            null
        }
        return fromMethod ?: runCatching { sbn.key }.getOrNull()
    }

    private fun resolvePublicLabel(entry: Any?): String {
        if (entry == null) return "u"
        val rowMethod = members.entryGetRow ?: return "u"
        val publicMethod = members.rowShouldShowPublic ?: return "u"
        return try {
            val row = rowMethod.invoke(entry) ?: return "u"
            when (publicMethod.invoke(row) as? Boolean) {
                true -> "1"
                false -> "0"
                null -> "u"
            }
        } catch (_: Throwable) {
            "u"
        }
    }

    private fun isRuntimeSwitchEnabled(context: Context): Boolean {
        val now = SystemClock.uptimeMillis()
        if (now - switchCheckedAtMs < SWITCH_POLL_MILLIS) return switchCached
        switchCheckedAtMs = now
        val defaultValue = if (SharedIconDataPolicy.DEFAULT_RUNTIME_SWITCH_ENABLED) 1 else 0
        val next = try {
            Settings.Global.getInt(context.contentResolver, SharedIconDataPolicy.SETTING_KEY, defaultValue) != 0
        } catch (_: Throwable) {
            SharedIconDataPolicy.DEFAULT_RUNTIME_SWITCH_ENABLED
        }
        val previous = switchCached
        switchCached = next
        if (next != previous) {
            if (!next) {
                synchronized(servedByKey) { servedByKey.evictAll() }
                synchronized(servedInstanceRevisions) { servedInstanceRevisions.clear() }
            }
            diagnostics.report(
                level = DiagnosticLevel.Info,
                event = DiagnosticEvent.SharedIconDataProbe,
                message = "C1 数据层替换开关状态变化（建议重启 SystemUI 全量重绑后评估）",
                attributes = mapOf("enabled" to next, "setting" to SharedIconDataPolicy.SETTING_KEY),
                occurrence = OccurrencePolicy.Always,
            )
        }
        return next
    }

    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun appContext(): Context? {
        appContext?.let { return it }
        val resolved = runCatching {
            Class.forName("android.app.ActivityThread")
                .getDeclaredMethod("currentApplication")
                .apply { isAccessible = true }
                .invoke(null) as? Context
        }.getOrNull()
        appContext = resolved
        return resolved
    }

    private companion object {
        const val SWITCH_POLL_MILLIS = 2_000L
        const val SUMMARY_INTERVAL_MILLIS = 60_000L
        const val MAX_STACK_FRAMES = 48
        const val MAX_DETAILED_SCOPES = 512
    }
}
