package com.c17.notify.workshop.hook.metis

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import com.c17.notify.workshop.diagnostics.DiagnosticEvent
import com.c17.notify.workshop.diagnostics.DiagnosticLevel
import com.c17.notify.workshop.diagnostics.Diagnostics
import com.c17.notify.workshop.diagnostics.OccurrencePolicy
import com.c17.notify.workshop.hook.FluidTextIntentTargetStore
import com.c17.notify.workshop.hook.HookRegistrar
import com.c17.notify.workshop.hook.memberMissing
import com.c17.notify.workshop.hook.reflect.Reflection
import com.c17.notify.workshop.hook.runtimeFailure
import com.c17.notify.workshop.rules.RuleStore

/**
 * Reads the target application of ColorOS 智慧文本服务 (Metis) Fluid Cloud cards at the point
 * where Metis hands a [CardInfo] to the Pantanal SDK.
 *
 * The card itself only renders generic image fields (`capsIcon`, `cardIcon`). The target package
 * is not the card host (`com.oplus.metis`) and is not exposed by the card view tree. Metis already
 * has it in its parsed text intents. Recording the target here and matching the exact image
 * source in SystemUI is deliberately narrow: only these text-intent app icons are touched, and
 * only when the parsed card has exactly one installed target application.
 */
internal class TextIntentSeedlingHooks(
    private val hooks: HookRegistrar,
    private val diagnostics: Diagnostics,
    private val appContext: Context?,
    private val openConfigPreferences: () -> SharedPreferences,
    private val processName: String,
) {
    fun install(classLoader: ClassLoader) {
        val seedlingClass = Class.forName(
            "com.oplus.textintent.pantanal.Seedling",
            false,
            classLoader,
        )
        val show = seedlingClass.getDeclaredMethod("show").apply { isAccessible = true }

        hooks.install(show, "metis.text_intent.seedling_show") { chain ->
            try {
                rewriteCardTitles(chain.instanceOrNull)
            } catch (exception: Throwable) {
                diagnostics.runtimeFailure(
                    scope = "metis:text_intent:rewrite_card_titles",
                    message = "改写智慧文本流体云显示名失败，继续使用宿主标题",
                    cause = exception,
                )
            }
            val result = chain.proceed()
            try {
                recordTarget(chain.instanceOrNull)
            } catch (exception: Throwable) {
                diagnostics.runtimeFailure(
                    scope = "metis:text_intent:record_target",
                    message = "读取智慧文本流体云目标应用失败，保留宿主原图标",
                    cause = exception,
                )
            }
            result
        }

        val redirectInvoke = try {
            Class.forName(TEXT_INTENT_CLASS, false, classLoader)
                .getDeclaredMethod("invoke", Context::class.java)
                .apply { isAccessible = true }
        } catch (_: Throwable) {
            null
        }
        if (redirectInvoke == null) {
            diagnostics.memberMissing(
                scope = "metis:text_intent:redirect_invoke",
                message = "未找到 TextIntent.invoke，映射应用只能替换图标、不能改写点击目标",
            )
        } else {
            hooks.install(redirectInvoke, "metis.text_intent.redirect_invoke") { chain ->
                val textIntent = chain.instanceOrNull
                val context = chain.args.getOrNull(0) as? Context
                if (textIntent != null && context != null) {
                    try {
                        redirectInvocation(textIntent, context)
                    } catch (exception: Throwable) {
                        diagnostics.runtimeFailure(
                            scope = "metis:text_intent:redirect_invoke",
                            message = "改写智慧文本流体云点击目标失败，继续打开原应用",
                            cause = exception,
                        )
                    }
                }
                chain.proceed()
            }
        }

        diagnostics.report(
            level = DiagnosticLevel.Info,
            event = DiagnosticEvent.FluidTextIntentProbe,
            message = "智慧文本卡片目标采集已安装",
            attributes = mapOf(
                "origin" to "metis_show",
            ),
            occurrence = OccurrencePolicy.Once("$processName:fluid_text_intent:metis_install"),
        )
    }

    private fun recordTarget(seedling: Any?) {
        if (seedling == null) return
        val cardInfo = callNoArg(seedling, "getCardInfo") ?: return
        val actionData = callNoArg(seedling, "getData") ?: return
        val context = (Reflection.findField(seedling.javaClass, "context", Context::class.java)
            ?.get(seedling) as? Context ?: appContext) ?: return

        val intents = parseIntents(actionData, context) ?: return
        val installedTargets = intents.mapNotNull { intent ->
            val item = intent ?: return@mapNotNull null
            if (callNoArg(item, "isInstalled") == true) {
                (callNoArg(item, "getPackageName") as? String)?.takeIf { it.isNotBlank() }
            } else {
                null
            }
        }.distinct()
        val capsIcon = callNoArg(cardInfo, "getCapsIcon") as? String ?: ""
        val cardIcon = callNoArg(cardInfo, "getCardIcon") as? String ?: ""
        val iconSources = listOf(capsIcon, cardIcon)
            .filter { it.isNotBlank() && isAppIconSource(it) }
            .distinct()
        val fingerprints = iconSources.map(FluidTextIntentTargetStore::fingerprint).toSet()
        val textType = (callNoArg(cardInfo, "getTextType") as? Number)?.toInt()

        if (installedTargets.size != 1) {
            reportSkip(
                reason = if (installedTargets.isEmpty()) "no_installed_target" else "ambiguous_targets",
                targetCount = installedTargets.size,
                textType = textType,
                capsKind = iconKind(capsIcon),
                cardKind = iconKind(cardIcon),
            )
            return
        }
        if (fingerprints.isEmpty()) {
            reportSkip(
                reason = "no_remote_icon_source",
                targetCount = 1,
                textType = textType,
                capsKind = iconKind(capsIcon),
                cardKind = iconKind(cardIcon),
            )
            return
        }

        val targetPackage = installedTargets.single()
        val now = System.currentTimeMillis()
        val sent = sendTargetBroadcast(context, targetPackage, fingerprints, now)
        diagnostics.report(
            level = DiagnosticLevel.Info,
            event = DiagnosticEvent.FluidTextIntentTarget,
            message = "智慧文本流体云目标应用已记录",
            attributes = mapOf(
                "target" to targetPackage,
                "textType" to textType,
                "capsKind" to iconKind(capsIcon),
                "cardKind" to iconKind(cardIcon),
                "fingerprints" to fingerprints.size,
                "fingerprintPrefix" to fingerprints.firstOrNull()?.take(12),
                "sent" to sent,
            ),
            occurrence = OccurrencePolicy.RateLimited(
                "$processName:fluid_text_intent:target:$targetPackage",
                1_000L,
            ),
        )
    }

    /**
     * The card title and capsule title are built from the original app name. When the user mapped
     * that app, replace only those title fields with the chosen app's label; the content subtitle
     * (the link/video title) is deliberately left untouched.
     */
    private fun rewriteCardTitles(seedling: Any?) {
        if (seedling == null) return
        val cardInfo = callNoArg(seedling, "getCardInfo") ?: return
        val actionData = callNoArg(seedling, "getData") ?: return
        val context = seedlingContext(seedling) ?: return
        val intents = parseIntents(actionData, context) ?: return
        val installedTargets = intents.mapNotNull { intent ->
            val item = intent ?: return@mapNotNull null
            if (callNoArg(item, "isInstalled") == true) {
                (callNoArg(item, "getPackageName") as? String)?.takeIf { it.isNotBlank() }
            } else {
                null
            }
        }.distinct()
        if (installedTargets.size != 1) return
        val sourcePackage = installedTargets.single()
        val targetPackage = RuleStore.effectiveFluidTextIntentTarget(
            readAppMappings(),
            sourcePackage,
        )
        if (targetPackage == sourcePackage) return
        val packageManager = context.packageManager
        val sourceLabel = applicationLabel(packageManager, sourcePackage)
        val targetLabel = applicationLabel(packageManager, targetPackage) ?: return
        if (sourceLabel.isNullOrBlank() || targetLabel.isBlank() || sourceLabel == targetLabel) return

        var cardTitleChanged = false
        var capsTitleChanged = false
        val cardTitle = callNoArg(cardInfo, "getCardTitle") as? String
        if (cardTitle != null && cardTitle.contains(sourceLabel)) {
            val updated = cardTitle.replace(sourceLabel, targetLabel)
            if (updated != cardTitle && callOneArg(cardInfo, "setCardTitle", updated)) {
                cardTitleChanged = true
            }
        }
        val capsTitle = callNoArg(cardInfo, "getCapsTitle") as? String
        if (capsTitle != null && capsTitle.contains(sourceLabel)) {
            val updated = capsTitle.replace(sourceLabel, targetLabel)
            if (updated != capsTitle && callOneArg(cardInfo, "setCapsTitle", updated)) {
                capsTitleChanged = true
            }
        }
        val leadingTitle = callNoArg(cardInfo, "getLeadingTitle") as? String
        if (leadingTitle != null && leadingTitle.contains(sourceLabel)) {
            callOneArg(cardInfo, "setLeadingTitle", leadingTitle.replace(sourceLabel, targetLabel))
        }
        diagnostics.report(
            level = if (cardTitleChanged || capsTitleChanged) DiagnosticLevel.Info else DiagnosticLevel.Warning,
            event = DiagnosticEvent.FluidTextIntentCardTitle,
            message = "智慧文本流体云显示名已按映射改写",
            attributes = mapOf(
                "source" to sourcePackage,
                "target" to targetPackage,
                "cardTitleChanged" to cardTitleChanged,
                "capsTitleChanged" to capsTitleChanged,
                "cardTitleLength" to (cardTitle?.length ?: 0),
                "capsTitleLength" to (capsTitle?.length ?: 0),
            ),
            occurrence = OccurrencePolicy.RateLimited(
                "$processName:fluid_text_intent:title:$sourcePackage:$targetPackage",
                1_000L,
            ),
        )
    }

    private fun seedlingContext(seedling: Any): Context? =
        Reflection.findField(seedling.javaClass, "context", Context::class.java)
            ?.get(seedling) as? Context ?: appContext

    private fun applicationLabel(
        packageManager: android.content.pm.PackageManager,
        packageName: String,
    ): String? = try {
        val info = packageManager.getApplicationInfo(packageName, 0)
        packageManager.getApplicationLabel(info).toString().takeIf(String::isNotBlank)
    } catch (_: Throwable) {
        null
    }

    private fun sendTargetBroadcast(
        context: Context,
        targetPackage: String,
        fingerprints: Set<String>,
        nowMillis: Long,
    ): Boolean = try {
        val intent = Intent(FluidTextIntentTargetStore.BRIDGE_ACTION)
            .setPackage(FluidTextIntentTargetStore.SYSTEMUI_PACKAGE)
            .putExtra(FluidTextIntentTargetStore.EXTRA_TARGET_PACKAGE, targetPackage)
            .putExtra(FluidTextIntentTargetStore.EXTRA_CREATED_AT_MILLIS, nowMillis)
            .putStringArrayListExtra(
                FluidTextIntentTargetStore.EXTRA_ICON_FINGERPRINTS,
                ArrayList(fingerprints),
            )
        context.sendBroadcast(intent)
        true
    } catch (exception: Throwable) {
        diagnostics.runtimeFailure(
            scope = "metis:text_intent:send_target",
            message = "向 SystemUI 发送流体云目标应用失败，保留宿主原图标",
            cause = exception,
        )
        false
    }

    /**
     * The card button reaches `TextIntent.invoke(context)` after Metis' click provider parses the
     * original link. When the user has mapped this original target package, point both the
     * TextIntent package and its launch Intent at the chosen installed app. Prefer forwarding the
     * original deep link if the chosen app handles it; otherwise fall back to its launcher intent.
     */
    private fun redirectInvocation(textIntent: Any, context: Context) {
        val source = callNoArg(textIntent, "getPackageName") as? String ?: return
        if (source.isBlank()) return
        val mappings = readAppMappings()
        if (mappings.isEmpty()) return
        val target = RuleStore.effectiveFluidTextIntentTarget(mappings, source)
        if (target == source) return
        val replacement = buildReplacementIntent(context, textIntent, target)
        if (replacement == null) {
            reportRedirect(source, target, success = false, detail = "no_launch_intent")
            return
        }
        val label = runCatching {
            val info = context.packageManager.getApplicationInfo(target, 0)
            context.packageManager.getApplicationLabel(info).toString()
        }.getOrNull()
        val intentSet = callOneArg(textIntent, "setIntent", replacement)
        val packageSet = callOneArg(textIntent, "setPackageName", target)
        if (!intentSet || !packageSet) {
            reportRedirect(source, target, success = false, detail = "setter_missing")
            return
        }
        callOneArg(textIntent, "setAppName", label ?: target)
        callOneArg(textIntent, "setInstalled", true)
        callOneArg(textIntent, "setIntentType", 1)
        callOneArg(textIntent, "setMiniFloat", false)
        callOneArg(textIntent, "setSimilarItemData", null)
        reportRedirect(source, target, success = true, detail = "text_intent_invoke")
    }

    private fun buildReplacementIntent(
        context: Context,
        textIntent: Any,
        targetPackage: String,
    ): Intent? {
        val packageManager = context.packageManager
        val launcher = packageManager.getLaunchIntentForPackage(targetPackage) ?: return null
        val original = callNoArg(textIntent, "getIntent") as? Intent
        if (original != null) {
            val candidate = Intent(original)
            candidate.component = null
            candidate.setPackage(targetPackage)
            if (candidate.resolveActivity(packageManager) != null) return candidate
        }
        return launcher
    }

    private fun readAppMappings(): Map<String, String> = try {
        RuleStore.parseFluidTextIntentAppMappings(
            openConfigPreferences().getString(RuleStore.KEY_FLUID_TEXT_INTENT_APP_MAPPINGS, null),
        )
    } catch (exception: Throwable) {
        diagnostics.runtimeFailure(
            scope = "metis:text_intent:read_app_mappings",
            message = "读取流体云应用映射失败，继续打开原应用",
            cause = exception,
        )
        emptyMap()
    }

    private fun reportRedirect(
        source: String,
        target: String,
        success: Boolean,
        detail: String,
    ) {
        diagnostics.report(
            level = if (success) DiagnosticLevel.Info else DiagnosticLevel.Warning,
            event = DiagnosticEvent.FluidTextIntentAppRedirect,
            message = if (success) "智慧文本流体云点击目标已按映射改写" else "智慧文本流体云点击目标改写失败，保留原应用",
            attributes = mapOf(
                "source" to source,
                "target" to target,
                "success" to success,
                "detail" to detail,
            ),
            occurrence = OccurrencePolicy.RateLimited(
                "$processName:fluid_text_intent:redirect:$source:$target",
                1_000L,
            ),
        )
    }

    private fun callOneArg(target: Any, name: String, value: Any?): Boolean {
        val method = target.javaClass.methods.firstOrNull {
            it.name == name && it.parameterCount == 1
        } ?: return false
        return try {
            method.isAccessible = true
            method.invoke(target, value)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun parseIntents(actionData: Any, context: Context): List<*>? {
        val parse = actionData.javaClass.methods.firstOrNull { method ->
            method.name == "parse" &&
                method.parameterCount == 1 &&
                Context::class.java.isAssignableFrom(method.parameterTypes[0])
        } ?: return null
        return try {
            parse.isAccessible = true
            parse.invoke(actionData, context) as? List<*>
        } catch (_: Throwable) {
            null
        }
    }

    private fun reportSkip(
        reason: String,
        targetCount: Int,
        textType: Int?,
        capsKind: String,
        cardKind: String,
    ) {
        diagnostics.report(
            level = DiagnosticLevel.Info,
            event = DiagnosticEvent.FluidTextIntentSkipped,
            message = "智慧文本卡片未映射目标应用，保留宿主原图标",
            attributes = mapOf(
                "reason" to reason,
                "targetCount" to targetCount,
                "textType" to textType,
                "capsKind" to capsKind,
                "cardKind" to cardKind,
            ),
            occurrence = OccurrencePolicy.RateLimited(
                "$processName:fluid_text_intent:skip:$reason:$textType",
                30_000L,
            ),
        )
    }

    private fun isAppIconSource(value: String): Boolean {
        val normalized = value.trim()
        if (normalized.isEmpty()) return false
        if (normalized.startsWith("@drawable/") || normalized.startsWith("assets/")) return false
        return normalized.startsWith("http://", ignoreCase = true) ||
            normalized.startsWith("https://", ignoreCase = true) ||
            normalized.startsWith("content://", ignoreCase = true) ||
            normalized.startsWith("file://", ignoreCase = true)
    }

    private fun iconKind(value: String): String {
        val normalized = value.trim()
        return when {
            normalized.isEmpty() -> "empty"
            normalized.startsWith("https://", ignoreCase = true) -> "https"
            normalized.startsWith("http://", ignoreCase = true) -> "http"
            normalized.startsWith("content://", ignoreCase = true) -> "content"
            normalized.startsWith("file://", ignoreCase = true) -> "file"
            normalized.startsWith("@") -> "android_resource"
            normalized.startsWith("assets/") -> "upk_asset"
            else -> "other"
        }
    }

    private fun callNoArg(target: Any, name: String): Any? {
        val method = target.javaClass.methods.firstOrNull {
            it.name == name && it.parameterCount == 0
        } ?: return null
        return try {
            method.isAccessible = true
            method.invoke(target)
        } catch (_: Throwable) {
            null
        }
    }

    private companion object {
        const val TEXT_INTENT_CLASS =
            "com.oplus.textintent.distribution.bean.TextIntent"
    }
}
