package com.c17.notify.workshop.hook.mcs

import android.content.ContentProvider
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import com.c17.notify.workshop.diagnostics.DiagnosticEvent
import com.c17.notify.workshop.diagnostics.DiagnosticLevel
import com.c17.notify.workshop.diagnostics.Diagnostics
import com.c17.notify.workshop.diagnostics.OccurrencePolicy
import com.c17.notify.workshop.hook.HookRegistrar
import com.c17.notify.workshop.hook.icon.OplusIconConfigurationReader
import com.c17.notify.workshop.hook.icon.ThemeIconProvider
import com.c17.notify.workshop.hook.memberMissing
import com.c17.notify.workshop.hook.runtimeFailure
import com.c17.notify.workshop.rules.RuleStore
import androidx.core.net.toUri
import java.io.File
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * ColorOS 流体云媒体内容服务 (MCS) creates ordinary Fluid Cloud app-icon PNG files in its
 * `files/cache_images/app_icon_<package>_v<version>.png` cache. SystemUI later consumes them
 * through MCS's FileProvider.
 *
 * The module rewrites only those generated app-icon files with the same desktop theme icon used
 * by the notification panel and the text-intent Fluid Cloud cards. This covers MCS-generated
 * Fluid Cloud cards; it does not change media artwork, avatars or share images.
 */
internal class McsFluidCloudHooks(
    private val hooks: HookRegistrar,
    private val diagnostics: Diagnostics,
    private val appContext: Context?,
    private val openConfigPreferences: () -> SharedPreferences,
    private val processName: String,
    private val applicationReady: ((Context) -> Unit) -> Unit,
) {
    private val iconConfiguration = OplusIconConfigurationReader(diagnostics)
    private val themeIcons = ThemeIconProvider(diagnostics, iconConfiguration)
    private val fileLock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var restarting = false

    @Volatile
    private var lastEffectiveEnabled: Boolean? = null

    @Volatile
    private var packageIndex: Map<String, String>? = null

    private var listenerRegistered = false

    @Volatile
    private var hostContext: Context? = appContext

    /**
     * Upstream McsHooker keeps every app-icon URI MCS has handed over so a later rule refresh can
     * re-apply the icon without waiting for a new card. Bounded: a bound is what keeps the set
     * from growing for the life of the MCS process.
     */
    private val seenIconUris = linkedSetOf<String>()

    private val configListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (key == null || key == RuleStore.KEY_CONFIG_REVISION) {
            val config = runCatching { RuleStore.readModuleConfig(prefs) }.getOrNull()
            if (config != null) {
                val enabled = effectiveEnabled(config)
                val previous = lastEffectiveEnabled
                lastEffectiveEnabled = enabled
                if (previous != null && previous != enabled) {
                    clearCacheAndRestart()
                } else if (previous != null && enabled) {
                    refreshSeenIconUris()
                }
            }
        }
    }

    fun install(classLoader: ClassLoader) {
        val fileProvider = try {
            Class.forName(FILE_PROVIDER_CLASS, false, classLoader)
        } catch (exception: Throwable) {
            diagnostics.memberMissing(
                scope = "mcs:fluid_cloud:file_provider_class",
                message = "未找到 MCS FileProvider，MCS 流体云图标无法替换",
                cause = exception,
            )
            null
        }
        if (fileProvider == null) {
            reportProbe(found = false, installed = 0)
            return
        }
        var installed = 0

        val openFile = fileProvider.declaredMethods.firstOrNull { method ->
            method.name == "openFile" &&
                method.parameterTypes.size == 2 &&
                method.parameterTypes[0] == Uri::class.java &&
                method.parameterTypes[1] == String::class.java
        }?.apply { isAccessible = true }
        if (openFile != null) {
            hooks.install(openFile, "mcs.fluid_cloud.file_provider_open") { chain ->
                val context = (chain.instanceOrNull as? ContentProvider)?.context ?: appContext
                val uri = chain.args.getOrNull(0) as? Uri
                if (context != null && uri != null) {
                    try {
                        rewriteUri(context, uri)
                    } catch (exception: Throwable) {
                        diagnostics.runtimeFailure(
                            scope = "mcs:fluid_cloud:open_file",
                            message = "改写 MCS 流体云应用图标失败，继续使用原图标",
                            cause = exception,
                        )
                    }
                }
                chain.proceed()
            }
            installed++
        } else {
            diagnostics.memberMissing(
                scope = "mcs:fluid_cloud:open_file",
                message = "未找到 MCS FileProvider.openFile(Uri, String)",
            )
        }

        val uriMethods = fileProvider.declaredMethods.filter { method ->
            method.name == "getUriForFile" &&
                Modifier.isStatic(method.modifiers) &&
                method.parameterTypes.size >= 3 &&
                method.parameterTypes[0] == Context::class.java &&
                method.parameterTypes[2] == File::class.java
        }.onEach { it.isAccessible = true }
        for (method in uriMethods) {
            hooks.install(
                method,
                "mcs.fluid_cloud.get_uri_for_file_${method.parameterCount}",
            ) { chain ->
                val result = chain.proceed()
                val context = chain.args.getOrNull(0) as? Context
                val file = chain.args.getOrNull(2) as? File
                if (context != null && file != null) {
                    try {
                        rewriteFile(context, file)
                    } catch (exception: Throwable) {
                        diagnostics.runtimeFailure(
                            scope = "mcs:fluid_cloud:get_uri_for_file",
                            message = "改写 MCS 流体云应用图标失败，继续使用原图标",
                            cause = exception,
                        )
                    }
                }
                result
            }
            installed++
        }
        if (uriMethods.isEmpty()) {
            diagnostics.memberMissing(
                scope = "mcs:fluid_cloud:get_uri_for_file",
                message = "未找到 MCS FileProvider.getUriForFile(Context, String, File)",
            )
        }

        // Upstream also hooks the download-card callback that saves the icon URI, so the rewrite
        // happens before that card stores the URI. Optional: the class exists on some MCS builds
        // only; the FileProvider hooks above remain the fallback.
        val downloadCard = try {
            Class.forName(DOWNLOAD_CARD_CLASS, false, classLoader)
        } catch (_: Throwable) {
            null
        }
        val downloadCardUriCallback = downloadCard?.declaredMethods?.firstOrNull { method ->
            method.name == "c" &&
                method.parameterCount == 1 &&
                method.parameterTypes[0] == Uri::class.java
        }?.apply { isAccessible = true }
        if (downloadCardUriCallback != null) {
            hooks.install(downloadCardUriCallback, "mcs.fluid_cloud.download_card_uri") { chain ->
                val context = hostContext ?: appContext
                val uri = chain.args.getOrNull(0) as? Uri
                if (context != null && uri != null) {
                    try {
                        rewriteUri(context, uri)
                    } catch (exception: Throwable) {
                        diagnostics.runtimeFailure(
                            scope = "mcs:fluid_cloud:download_card_uri",
                            message = "改写 MCS 下载卡片图标失败，继续使用原图标",
                            cause = exception,
                        )
                    }
                }
                chain.proceed()
            }
            installed++
        } else {
            diagnostics.report(
                level = DiagnosticLevel.Debug,
                event = DiagnosticEvent.McsFluidCloudProbe,
                message = "当前 MCS 版本没有 DownloadLiquidCardDisplayInfo.c(Uri)，继续使用 FileProvider 入口改写",
                attributes = mapOf("origin" to "download_card_probe", "found" to false),
                occurrence = OccurrencePolicy.Once("$processName:mcs:fluid_cloud:download_card_probe"),
            )
        }

        registerConfigListener()
        reportProbe(found = true, installed = installed)
        applicationReady { context ->
            hostContext = context
            clearLegacyFluidCloudCache(context)
        }
    }

    private fun reportProbe(found: Boolean, installed: Int) {
        diagnostics.report(
            level = DiagnosticLevel.Info,
            event = DiagnosticEvent.McsFluidCloudProbe,
            message = "MCS 流体云图标入口探测",
            attributes = mapOf(
                "origin" to "file_provider",
                "found" to found,
                "installed" to installed,
            ),
            occurrence = OccurrencePolicy.Once("$processName:mcs:fluid_cloud:probe"),
        )
    }

    private fun registerConfigListener() {
        if (listenerRegistered) return
        val preferences = try {
            openConfigPreferences()
        } catch (_: Throwable) {
            return
        }
        lastEffectiveEnabled = runCatching { RuleStore.readModuleConfig(preferences) }
            .getOrNull()
            ?.let(::effectiveEnabled)
        try {
            preferences.registerOnSharedPreferenceChangeListener(configListener)
            listenerRegistered = true
        } catch (exception: Throwable) {
            diagnostics.runtimeFailure(
                scope = "mcs:fluid_cloud:config_listener",
                message = "注册 MCS 配置监听失败，开关变更需重启 MCS 生效",
                cause = exception,
            )
        }
    }

    private fun effectiveEnabled(config: RuleStore.ModuleConfig): Boolean =
        config.rulesEnabled && config.panelIconReplacementEnabled && config.mcsFluidCloudIconEnabled

    private fun currentConfig(): RuleStore.ModuleConfig? = try {
        RuleStore.readModuleConfig(openConfigPreferences())
    } catch (_: Throwable) {
        null
    }

    private fun rewriteUri(context: Context, uri: Uri) {
        val name = uri.lastPathSegment ?: return
        if (!APP_ICON_FILE.matches(name)) return
        if (uri.pathSegments.any { it == "business_cache_images" }) return
        rememberSeenIconUri(uri)
        val packageName = packageNameOf(context, name) ?: return
        // Only the single-app cache is an ordinary app-icon slot. business_cache_images is
        // consumed by MCS's multi-app download/update Fluid Cloud (notification_multi_app_down),
        // where the same PNG is a status-card asset, not just a standalone app icon. Rewriting
        // those files globally made the large card black and removed its icons; leave them alone.
        val file = File(File(context.filesDir, "cache_images"), name)
            .takeIf { it.isFile } ?: return
        rewriteFile(context, file, packageName)
    }

    private fun rememberSeenIconUri(uri: Uri) {
        val value = uri.toString()
        synchronized(seenIconUris) {
            seenIconUris.remove(value)
            seenIconUris.add(value)
            while (seenIconUris.size > MAX_SEEN_ICON_URIS) {
                val iterator = seenIconUris.iterator()
                if (!iterator.hasNext()) break
                iterator.next()
                iterator.remove()
            }
        }
    }

    /**
     * A config change that keeps the icon feature enabled re-applies the theme icon to the URIs
     * MCS has already handed over. The theme provider cache is cleared first so the new theme or
     * rule is used; nothing is done for URIs whose file has since gone (rewriteUri checks).
     */
    private fun refreshSeenIconUris() {
        val context = hostContext ?: appContext ?: return
        val snapshot = synchronized(seenIconUris) { seenIconUris.toList() }
        if (snapshot.isEmpty()) return
        themeIcons.clearCache()
        for (raw in snapshot) {
            try {
                rewriteUri(context, raw.toUri())
            } catch (exception: Throwable) {
                diagnostics.runtimeFailure(
                    scope = "mcs:fluid_cloud:refresh_seen_uri",
                    message = "重新应用已见过的 MCS 流体云图标失败，保留原图",
                    cause = exception,
                )
            }
        }
        diagnostics.report(
            level = DiagnosticLevel.Debug,
            event = DiagnosticEvent.McsFluidCloudProbe,
            message = "按新配置重新应用已见过的 MCS 流体云图标",
            attributes = mapOf("origin" to "config_refresh", "count" to snapshot.size),
            occurrence = OccurrencePolicy.RateLimited("$processName:mcs:fluid_cloud:refresh", 1_000L),
        )
    }

    private fun rewriteFile(
        context: Context,
        file: File,
        knownPackageName: String? = null,
    ) {
        if (!file.isFile || !APP_ICON_FILE.matches(file.name)) return
        if (restarting) return
        if (file.parentFile?.name == "business_cache_images") {
            reportSkipped(file, knownPackageName, "business_cache_images")
            return
        }
        val packageName = knownPackageName ?: packageNameOf(context, file.name) ?: return
        val config = currentConfig() ?: return
        if (!effectiveEnabled(config)) return
        val bitmap = themeIcons.resolveByPackage(context, packageName)
        if (bitmap == null) {
            diagnostics.report(
                level = DiagnosticLevel.Info,
                event = DiagnosticEvent.McsFluidCloudSkipped,
                message = "MCS 流体云应用没有可用的桌面主题图标，保留原图",
                attributes = mapOf("reason" to "no_theme_icon", "package" to packageName),
                occurrence = OccurrencePolicy.RateLimited(
                    "$processName:mcs:fluid_cloud:no_theme:$packageName",
                    600_000L,
                ),
            )
            return
        }
        val sizePx = (context.resources.displayMetrics.density * 40f).toInt().coerceAtLeast(1)
        val output = if (bitmap.width == sizePx && bitmap.height == sizePx) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, sizePx, sizePx, true)
        }
        synchronized(fileLock) {
            if (restarting) return
            // Do not truncate the icon file in place. SystemUI can open the previous URI while a
            // large Fluid Cloud card is already drawing; a partial PNG made the whole card black
            // and its status text lose contrast. Write a complete sibling and atomically replace
            // the cache entry so readers see either the old complete image or the new complete one.
            val temp = File(file.parentFile, ".${file.name}.${System.nanoTime()}.tmp")
            try {
                temp.outputStream().use { stream ->
                    output.compress(Bitmap.CompressFormat.PNG, 100, stream)
                }
                Files.move(
                    temp.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } finally {
                if (temp.exists()) runCatching { temp.delete() }
            }
        }
        diagnostics.report(
            level = DiagnosticLevel.Info,
            event = DiagnosticEvent.McsFluidCloudApplied,
            message = "MCS 流体云应用图标文件已替换为主题图标",
            attributes = mapOf(
                "package" to packageName,
                "sizePx" to sizePx,
                "source" to "desktop_theme",
                "atomic" to true,
            ),
            occurrence = OccurrencePolicy.RateLimited(
                "$processName:mcs:fluid_cloud:applied:$packageName",
                1_000L,
            ),
        )
    }

    private fun packageNameOf(context: Context, fileName: String): String? {
        val match = APP_ICON_FILE.matchEntire(fileName) ?: return null
        val encodedPackageName = match.groupValues[1]
        val cached = packageIndex
        val cachedHit = cached?.get(encodedPackageName)
        if (cachedHit != null) return cachedHit
        val rebuilt = buildPackageIndex(context)
        packageIndex = rebuilt
        return rebuilt[encodedPackageName]
    }

    private fun buildPackageIndex(context: Context): Map<String, String> = try {
        @Suppress("QueryPermissionsNeeded")
        context.packageManager.getInstalledPackages(0)
            .associate { it.packageName.replace('.', '_') to it.packageName }
    } catch (_: Throwable) {
        emptyMap()
    }

    private fun clearCacheAndRestart() {
        val context = hostContext ?: appContext ?: return
        synchronized(fileLock) {
            if (restarting) return
            restarting = true
            for (directoryName in listOf("cache_images", "business_cache_images")) {
                val cacheDirectory = File(context.filesDir, directoryName)
                cacheDirectory.listFiles()?.forEach { file ->
                    if (file.isFile && APP_ICON_FILE.matches(file.name)) {
                        runCatching { file.delete() }
                    }
                }
            }
        }
        diagnostics.report(
            level = DiagnosticLevel.Info,
            event = DiagnosticEvent.McsFluidCloudProbe,
            message = "MCS 流体云图标开关变更，清理缓存并重启 MCS 进程",
            attributes = mapOf("origin" to "config_change"),
            occurrence = OccurrencePolicy.RateLimited("$processName:mcs:fluid_cloud:restart", 1_000L),
        )
        mainHandler.postDelayed({
            Process.killProcess(Process.myPid())
        }, 150L)
    }

    private fun reportSkipped(file: File, packageName: String?, reason: String) {
        diagnostics.report(
            level = DiagnosticLevel.Debug,
            event = DiagnosticEvent.McsFluidCloudSkipped,
            message = if (reason == "business_cache_images") {
                "保留 MCS 多应用大流体云原始资源"
            } else {
                "跳过 MCS 流体云图标改写：应用在保护名单"
            },
            attributes = mapOf(
                "reason" to reason,
                "package" to (packageName ?: ""),
                "file" to file.name,
            ),
            occurrence = OccurrencePolicy.RateLimited(
                "$processName:mcs:fluid_cloud:skip:$reason:${packageName.orEmpty()}:${file.name}",
                60_000L,
            ),
        )
    }

    /**
     * Older builds overwrote business_cache_images/app_icon_* with the full-color desktop icon.
     * They also wrote the software-store icon into cache_images, which the download card can keep
     * consuming. Both stale forms survive an app update, so remove them once per MCS process
     * start; MCS will regenerate the original card artwork on the next request.
     */
    private fun clearLegacyFluidCloudCache(context: Context) {
        var deleted = 0
        for (directoryName in listOf("cache_images", "business_cache_images")) {
            val directory = File(context.filesDir, directoryName)
            directory.listFiles()?.forEach { file ->
                if (!file.isFile) return@forEach
                if (!APP_ICON_FILE.matches(file.name)) return@forEach
                val shouldDelete = directoryName == "business_cache_images"
                if (shouldDelete && runCatching { file.delete() }.getOrDefault(false)) {
                    deleted++
                }
            }
        }
        diagnostics.report(
            level = DiagnosticLevel.Info,
            event = DiagnosticEvent.McsFluidCloudProbe,
            message = "已清理旧版 MCS 流体云大卡片图标缓存",
            attributes = mapOf("origin" to "legacy_cache_cleanup", "deleted" to deleted),
            occurrence = OccurrencePolicy.Once("$processName:mcs:fluid_cloud:legacy_cleanup"),
        )
    }

    private companion object {
        const val FILE_PROVIDER_CLASS = "com.heytap.mcs.liquid.image.FileProvider"
        const val DOWNLOAD_CARD_CLASS =
            "com.heytap.mcs.liquid.domain.download.cardinfo.DownloadLiquidCardDisplayInfo"
        const val MAX_SEEN_ICON_URIS = 128
        val APP_ICON_FILE = Regex("app_icon_(.+)_v[0-9]+\\.png")
    }
}
