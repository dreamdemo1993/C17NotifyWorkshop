package com.c17.notify.workshop.hook.systemui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.content.ContextCompat
import com.c17.notify.workshop.diagnostics.DiagnosticEvent
import com.c17.notify.workshop.diagnostics.DiagnosticLevel
import com.c17.notify.workshop.diagnostics.Diagnostics
import com.c17.notify.workshop.diagnostics.OccurrencePolicy
import com.c17.notify.workshop.hook.FluidTextIntentTargetRecord
import com.c17.notify.workshop.hook.FluidTextIntentTargetStore
import com.c17.notify.workshop.hook.HookRegistrar
import com.c17.notify.workshop.hook.memberMissing
import com.c17.notify.workshop.hook.reflect.Reflection
import com.c17.notify.workshop.hook.runtimeFailure
import com.c17.notify.workshop.rules.RuleStore
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Locale
import java.util.WeakHashMap
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy

/**
 * Replaces only the app icon of ColorOS 智慧文本服务 (Metis) Fluid Cloud cards, such as the
 * "打开 App" card produced from a link opened in WeChat.
 *
 * Metis sends the actual target package together with SHA-256 fingerprints of the exact icon
 * sources it gives Pantanal (see [TextIntentSeedlingHooks]). ULE Lite's image loader receives
 * those exact source strings for the `capsIcon` / `cardIcon` template fields. Matching the
 * source fingerprint therefore identifies the icon without looking at any display text, without
 * using the card host package, and without touching album art, avatars, share thumbnails or
 * decorative images.
 */
internal class FluidTextIntentHooks(
    private val hooks: HookRegistrar,
    private val diagnostics: Diagnostics,
    private val configuration: SystemUiConfiguration,
    private val hostApplication: Context?,
    private val processName: String,
    private val hostClassLoader: ClassLoader,
) {
    private class Assignment(
        val sourcePackage: String,
        val origin: String,
    ) {
        @Volatile
        var targetPackage: String = sourcePackage

        @Volatile
        var lastApplied: Drawable? = null

        @Volatile
        var lastRevision: Long = Long.MIN_VALUE
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val tracked = Collections.synchronizedMap(WeakHashMap<ImageView, Assignment>())
    private val installedImageLoaderClasses =
        Collections.synchronizedMap(IdentityHashMap<ClassLoader, Class<*>>())
    private val seenImageSources = Collections.synchronizedSet(HashSet<String>())
    private val seenMatchedSources = Collections.synchronizedSet(HashSet<String>())
    private val seenRoots = Collections.synchronizedMap(WeakHashMap<View, Boolean>())
    private val matchedDrawables = Collections.synchronizedMap(WeakHashMap<Drawable, Assignment>())
    @Volatile
    private var bridgeReceiver: BroadcastReceiver? = null
    private var bridgeReceiverAttempts = 0

    fun install() {
        ensureBridgeReceiver(hostApplication ?: appContext())
        scheduleBridgeReceiverRegistration()
        installImageViewDrawableHook()
        installPluginConnectedHook()
        installUleViewAddHook()

        // If the SDK happens to be reachable from SystemUI's own loader on this build, arm the
        // image-loader hook before the first card is ever constructed.
        tryInstallImageLoaderHook(hostClassLoader, "systemui_host")
    }

    /**
     * `ActivityThread.currentApplication()` and the YukiHook app context can both be null while
     * `onHook` runs. Retry on the main queue so the receiver exists before the first card can be
     * produced; the plugin-connection and first-ule-view paths are additional late fallbacks.
     */
    private fun scheduleBridgeReceiverRegistration() {
        if (bridgeReceiver != null) return
        if (bridgeReceiverAttempts >= MAX_BRIDGE_RECEIVER_ATTEMPTS) return
        bridgeReceiverAttempts++
        mainHandler.postDelayed({
            if (bridgeReceiver != null) return@postDelayed
            ensureBridgeReceiver(hostApplication ?: appContext())
            if (bridgeReceiver == null) scheduleBridgeReceiverRegistration()
        }, BRIDGE_RECEIVER_RETRY_MILLIS)
    }

    @Synchronized
    private fun ensureBridgeReceiver(context: Context?) {
        if (context == null || bridgeReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context, intent: Intent) {
                if (intent.action != FluidTextIntentTargetStore.BRIDGE_ACTION) return
                try {
                    if (!isTrustedBridgeSender(this, receiverContext)) {
                        reportBridgeSkip("untrusted_sender")
                        return
                    }
                    val targetPackage = intent.getStringExtra(
                        FluidTextIntentTargetStore.EXTRA_TARGET_PACKAGE,
                    )?.takeIf { it.isNotBlank() } ?: return reportBridgeSkip("no_target")
                    val createdAt = intent.getLongExtra(
                        FluidTextIntentTargetStore.EXTRA_CREATED_AT_MILLIS,
                        0L,
                    )
                    val fingerprints = intent.getStringArrayListExtra(
                        FluidTextIntentTargetStore.EXTRA_ICON_FINGERPRINTS,
                    ) ?: emptyList()
                    val accepted = FluidTextIntentTargetStore.ingest(
                        targetPackage = targetPackage,
                        iconFingerprints = fingerprints,
                        createdAtMillis = createdAt,
                    )
                    diagnostics.report(
                        level = DiagnosticLevel.Info,
                        event = DiagnosticEvent.FluidTextIntentTarget,
                        message = "收到智慧文本流体云目标应用映射",
                        attributes = mapOf(
                            "origin" to "bridge_broadcast",
                            "target" to targetPackage,
                            "fingerprints" to fingerprints.size,
                            "accepted" to accepted,
                        ),
                        occurrence = OccurrencePolicy.RateLimited(
                            "$processName:fluid_text_intent:bridge_target:$targetPackage",
                            1_000L,
                        ),
                    )
                } catch (exception: Throwable) {
                    diagnostics.runtimeFailure(
                        scope = "systemui:fluid_text_intent:bridge_receiver",
                        message = "接收智慧文本流体云目标应用失败，保留宿主原图标",
                        cause = exception,
                        revision = configuration.snapshot.revision,
                    )
                }
            }
        }
        try {
            val filter = IntentFilter(FluidTextIntentTargetStore.BRIDGE_ACTION)
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                FluidTextIntentTargetStore.BRIDGE_PERMISSION,
                mainHandler,
                ContextCompat.RECEIVER_EXPORTED,
            )
            bridgeReceiver = receiver
            diagnostics.report(
                level = DiagnosticLevel.Info,
                event = DiagnosticEvent.FluidTextIntentProbe,
                message = "智慧文本流体云进程间接收器已注册",
                attributes = mapOf("origin" to "bridge_receiver", "registered" to true),
                occurrence = OccurrencePolicy.Once("$processName:fluid_text_intent:bridge_receiver"),
            )
        } catch (exception: Throwable) {
            diagnostics.runtimeFailure(
                scope = "systemui:fluid_text_intent:register_bridge",
                message = "注册智慧文本流体云接收器失败，目标应用映射不可用",
                cause = exception,
                revision = configuration.snapshot.revision,
            )
        }
    }

    private fun isTrustedBridgeSender(receiver: BroadcastReceiver, context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 34) return true
        val expectedUid = runCatching {
            context.packageManager.getApplicationInfo(
                FluidTextIntentTargetStore.METIS_PACKAGE,
                0,
            ).uid
        }.getOrNull() ?: return false
        val sentUid = runCatching { receiver.sentFromUid }.getOrNull() ?: return false
        if (sentUid >= 0 && sentUid != expectedUid) return false
        val sentPackage = runCatching { receiver.sentFromPackage }.getOrNull()
        return sentPackage == null || sentPackage == FluidTextIntentTargetStore.METIS_PACKAGE
    }

    private fun reportBridgeSkip(reason: String) {
        diagnostics.report(
            level = DiagnosticLevel.Warning,
            event = DiagnosticEvent.FluidTextIntentSkipped,
            message = "忽略不受信任或无效的流体云目标广播",
            attributes = mapOf("reason" to reason, "origin" to "bridge_broadcast"),
            occurrence = OccurrencePolicy.RateLimited(
                "$processName:fluid_text_intent:bridge_skip:$reason",
                30_000L,
            ),
        )
    }

    private fun appContext(): Context? = try {
        Class.forName("android.app.ActivityThread")
            .getDeclaredMethod("currentApplication")
            .invoke(null) as? Context
    } catch (_: Throwable) {
        null
    }

    /** Called on SystemUI's main thread after a new configuration snapshot or a theme switch. */
    fun refresh() {
        val views = synchronized(tracked) { tracked.keys.toList() }
        if (views.isEmpty()) return
        val task = Runnable {
            for (view in views) {
                val assignment = tracked[view] ?: continue
                assignment.targetPackage = effectiveTarget(assignment.sourcePackage)
                assignment.lastApplied = null
                assignment.lastRevision = Long.MIN_VALUE
                runCatching { applyAssignment(view, assignment) }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) task.run() else mainHandler.post(task)
    }

    /**
     * ULE Lite (`i8.o`) is where every image source, including `capsIcon` and `cardIcon`, enters
     * an ImageView. Both the primary entry [i8.o.C] and its cache/fallback worker [i8.o.B] are
     * observed; the handler is armed as soon as the runtime class loader becomes reachable from
     * either the plugin connection or the first ULE Lite view added to the window.
     */
    private fun tryInstallImageLoaderHook(loader: ClassLoader?, origin: String): Boolean {
        if (loader == null) return false
        val clazz = try {
            Class.forName(IMAGE_LOADER_CLASS, false, loader)
        } catch (_: Throwable) {
            reportProbe(origin, found = false, installed = false)
            return false
        }
        synchronized(installedImageLoaderClasses) {
            if (installedImageLoaderClasses[loader] != null) return true
        }
        val methods = clazz.declaredMethods.filter { method ->
            (method.name == "B" || method.name == "C") &&
                method.parameterTypes.size >= 4 &&
                method.parameterTypes[0] == ImageView::class.java &&
                method.parameterTypes[1] == String::class.java &&
                method.parameterTypes[2] == Int::class.javaPrimitiveType &&
                method.parameterTypes[3] == Int::class.javaPrimitiveType
        }.onEach { it.isAccessible = true }
        if (methods.isEmpty()) {
            reportProbe(origin, found = true, installed = false)
            return false
        }
        synchronized(installedImageLoaderClasses) {
            if (installedImageLoaderClasses[loader] != null) return true
            installedImageLoaderClasses[loader] = clazz
        }
        for (method in methods) {
            hooks.install(method, "systemui.fluid_text_intent.image_loader_${method.name}") { chain ->
                val view = chain.args.getOrNull(0) as? ImageView
                val source = chain.args.getOrNull(1) as? String
                var replacementArgs: Array<Any?>? = null
                try {
                    if (!source.isNullOrBlank()) {
                        if (view != null) {
                            onIconSourceRequested(view, source, origin, method.name)
                        } else if (method.name == "B") {
                            // The status-bar capsule uses CapsulePictureView (k7.h0). It calls
                            // ImageLoader.G -> B(null, source, ...) to preload a Drawable, then
                            // asynchronously assigns it to a CircleImageView. There is no view to
                            // track at request time, so wrap the completion callback and match the
                            // Drawable instance when it reaches ImageView.setImageDrawable().
                            val wrapped = wrapDetachedIconCallback(
                                source = source,
                                origin = origin,
                                entry = method.name,
                                callback = chain.args.getOrNull(4),
                            )
                            if (wrapped != null) {
                                val args = chain.args.toTypedArray()
                                args[4] = wrapped
                                replacementArgs = args
                            } else {
                                logUnmatchedSource(null, source, origin, method.name)
                            }
                        }
                    }
                } catch (exception: Throwable) {
                    diagnostics.runtimeFailure(
                        scope = "systemui:fluid_text_intent:image_loader",
                        message = "读取流体云图标来源失败，保留宿主原图标",
                        cause = exception,
                        revision = configuration.snapshot.revision,
                    )
                }
                if (replacementArgs != null) {
                    chain.proceed(replacementArgs!!)
                } else {
                    chain.proceed()
                }
            }
        }
        reportProbe(origin, found = true, installed = true)
        return true
    }

    private fun reportProbe(origin: String, found: Boolean, installed: Boolean) {
        diagnostics.report(
            level = DiagnosticLevel.Info,
            event = DiagnosticEvent.FluidTextIntentProbe,
            message = "ULE Lite 图片加载入口探测",
            attributes = mapOf(
                "origin" to origin,
                "found" to found,
                "installed" to installed,
            ),
            occurrence = OccurrencePolicy.Once("$processName:fluid_text_intent:image_loader:$origin"),
        )
    }

    /**
     * Component binding can rebind the icon long before recycled views are detached, so observe
     * every image source that arrives. The loader callback is on the UI thread in practice; the
     * lookup reads only the in-memory target registry filled by Metis' permission-protected
     * broadcast and falls back to a slot + card-time match for the rare first frame that was
     * requested before this hook was armed.
     */
    private fun onIconSourceRequested(
        view: ImageView,
        source: String,
        origin: String,
        entry: String,
    ) {
        if (!configuration.snapshot.configLoaded) return
        val fingerprint = FluidTextIntentTargetStore.fingerprint(source)
        val record = FluidTextIntentTargetStore.findByIconFingerprint(fingerprint)
        if (record != null) {
            val assignment = Assignment(record.targetPackage, "image_loader").also {
                it.targetPackage = effectiveTarget(record.targetPackage)
            }
            tracked[view] = assignment
            reportMatchedSource(record, fingerprint, origin, entry, view.javaClass.name)
            val task = Runnable { applyAssignment(view, assignment) }
            if (Looper.myLooper() == Looper.getMainLooper()) task.run() else mainHandler.post(task)
            return
        }

        if (tracked.remove(view) != null) {
            // The same view was rebound to a different source; stop claiming the old icon.
        }
        logUnmatchedSource(view.javaClass.name, source, origin, entry)
    }

    private fun reportMatchedSource(
        record: FluidTextIntentTargetRecord,
        fingerprint: String,
        origin: String,
        entry: String,
        viewClass: String,
    ) {
        if (!seenMatchedSources.add(fingerprint)) return
        diagnostics.report(
            level = DiagnosticLevel.Info,
            event = DiagnosticEvent.FluidTextIntentMatched,
            message = "流体云应用图标来源已匹配目标应用",
            attributes = mapOf(
                "target" to record.targetPackage,
                "origin" to origin,
                "entry" to entry,
                "view" to viewClass,
                "fingerprintPrefix" to fingerprint.take(12),
            ),
            occurrence = OccurrencePolicy.RateLimited(
                "$processName:fluid_text_intent:matched:${record.targetPackage}",
                2_000L,
            ),
        )
    }

    private fun logUnmatchedSource(
        viewClass: String?,
        source: String,
        origin: String,
        entry: String,
    ) {
        if (!isCandidateSource(source) || seenImageSources.size >= MAX_LOGGED_IMAGE_SOURCES) return
        val fingerprint = FluidTextIntentTargetStore.fingerprint(source)
        if (!seenImageSources.add(fingerprint)) return
        diagnostics.report(
            level = DiagnosticLevel.Info,
            event = DiagnosticEvent.FluidTextIntentImageSource,
            message = "遇到尚未映射到目标应用的流体云图片源",
            attributes = mapOf(
                "origin" to origin,
                "entry" to entry,
                "view" to (viewClass ?: "detached_capsule_callback"),
                "sourceKind" to sourceKind(source),
                "fingerprintPrefix" to fingerprint.take(12),
            ),
            occurrence = OccurrencePolicy.Once(
                "$processName:fluid_text_intent:image_source:$fingerprint",
            ),
        )
    }

    /**
     * ULE's `ImageLoader.G` is used for the capsule's CircleImageView. It internally calls
     * `B(null, imageRes, ..., onRequestFinish, onRequestFailed)`. The Drawable returned by the
     * loader is not attached to a view yet, so remember it by identity and pick it up when the
     * capsule later calls ImageView.setImageDrawable(drawable).
     */
    private fun wrapDetachedIconCallback(
        source: String,
        origin: String,
        entry: String,
        callback: Any?,
    ): Any? {
        if (!configuration.snapshot.configLoaded) return null
        val fingerprint = FluidTextIntentTargetStore.fingerprint(source)
        val record = FluidTextIntentTargetStore.findByIconFingerprint(fingerprint) ?: return null
        if (callback == null) return null
        // SeedlingSdk is loaded by its own class loader and may bring its own copy of
        // kotlin.jvm.functions.Function2. Do not compare it with this module's Function2 class:
        // implement the exact interface class that this callback object implements instead.
        val callbackClass = callback.javaClass
        val callbackInterfaces = callbackClass.interfaces
        val functionInterface = callbackInterfaces.firstOrNull {
            it.name == "kotlin.jvm.functions.Function2"
        } ?: callbackInterfaces.firstOrNull { candidate ->
            candidate.declaredMethods.any { it.name == "invoke" && it.parameterCount == 2 }
        } ?: return null
        val assignment = Assignment(record.targetPackage, "image_loader_callback").also {
            it.targetPackage = effectiveTarget(record.targetPackage)
        }
        reportMatchedSource(record, fingerprint, origin, entry, "detached_capsule_callback")
        val handler = InvocationHandler { _, method, args ->
            if (method.name == "invoke" && args != null) {
                val drawable = args.getOrNull(1) as? Drawable
                if (drawable != null) {
                    matchedDrawables[drawable] = assignment
                }
            }
            method.invoke(callback, *(args ?: emptyArray<Any?>()))
        }
        return Proxy.newProxyInstance(
            callbackClass.classLoader,
            arrayOf(functionInterface),
            handler,
        )
    }

    private fun installImageViewDrawableHook() {
        val method = try {
            ImageView::class.java.getDeclaredMethod("setImageDrawable", Drawable::class.java)
        } catch (_: Throwable) {
            diagnostics.memberMissing(
                scope = "systemui:fluid_text_intent:image_view",
                message = "未找到 ImageView.setImageDrawable，流体云图标无法拦截宿主回填",
            )
            return
        }
        hooks.install(method, "systemui.fluid_text_intent.image_view_drawable") { chain ->
            val view = chain.instanceOrNull as? ImageView
            val incoming = chain.args.getOrNull(0) as? Drawable
            var assignment = view?.let { tracked[it] }
            if (view != null && assignment == null && incoming != null) {
                val byDrawable = matchedDrawables[incoming]
                if (byDrawable != null) {
                    tracked[view] = byDrawable
                    assignment = byDrawable
                }
            }
            if (view == null || assignment == null) {
                return@install chain.proceed()
            }
            val themed = try {
                themedDrawable(view, assignment)
            } catch (exception: Throwable) {
                diagnostics.runtimeFailure(
                    scope = "systemui:fluid_text_intent:image_view",
                    message = "拦截流体云图标回填失败，继续使用宿主原图",
                    cause = exception,
                    revision = configuration.snapshot.revision,
                )
                null
            }
            if (themed == null || incoming === themed) {
                chain.proceed()
            } else {
                assignment.lastApplied = themed
                reportApplied(view, assignment, assignment.origin)
                val newArgs = chain.args.toTypedArray()
                newArgs[0] = themed
                chain.proceed(newArgs)
            }
        }
    }

    /**
     * As soon as ULE Lite is attached, record its class loader so the image-loader hooks can be
     * armed for every later card, and schedule a bounded fallback for the first bind whose image
     * request may already have started during construction.
     */
    private fun installUleViewAddHook() {
        val addView = try {
            ViewGroup::class.java.getDeclaredMethod(
                "addView",
                View::class.java,
                Int::class.javaPrimitiveType,
                ViewGroup.LayoutParams::class.java,
            )
        } catch (_: Throwable) {
            null
        } ?: return
        hooks.install(addView, "systemui.fluid_text_intent.add_view") { chain ->
            val result = chain.proceed()
            val child = chain.args.getOrNull(0) as? View
            if (child != null) {
                try {
                    onViewAdded(child)
                } catch (exception: Throwable) {
                    diagnostics.runtimeFailure(
                        scope = "systemui:fluid_text_intent:on_view_added",
                        message = "检查流体云卡片视图失败，保留宿主原图标",
                        cause = exception,
                        revision = configuration.snapshot.revision,
                    )
                }
            }
            result
        }
    }

    private fun onViewAdded(child: View) {
        val className = child.javaClass.name
        if (!className.startsWith(ULE_VIEW_PREFIX)) return
        ensureBridgeReceiver(child.context.applicationContext)
        tryInstallImageLoaderHook(child.javaClass.classLoader, "ule_view")
        val parent = child.parent as? View ?: return
        if (parent.javaClass.name.startsWith(ULE_VIEW_PREFIX)) return
        handleTextIntentRoot(child)
    }

    private fun handleTextIntentRoot(root: View) {
        val key = fluidKeyOf(root) ?: return
        if (!key.startsWith("${FluidTextIntentTargetStore.SERVICE_ID}|")) return
        if (!seenRoots.containsKey(root)) {
            seenRoots[root] = true
            val keyTime = key.substringAfterLast('|').toLongOrNull()
            val record = keyTime?.let {
                FluidTextIntentTargetStore.findNearestByCardTime(it)
            }
            diagnostics.report(
                level = DiagnosticLevel.Info,
                event = DiagnosticEvent.FluidTextIntentCard,
                message = "检测到智慧文本流体云卡片",
                attributes = mapOf(
                    "service" to FluidTextIntentTargetStore.SERVICE_ID,
                    "root" to root.javaClass.name,
                    "hasTarget" to (record != null),
                    "target" to record?.targetPackage,
                    "keyTime" to keyTime,
                ),
                occurrence = OccurrencePolicy.Once(
                    "$processName:fluid_text_intent:card:${keyTime ?: key.take(24)}",
                ),
            )
        }
        // Covers the first frame if its image request won the race against hook installation.
        val record = key.substringAfterLast('|').toLongOrNull()?.let {
            FluidTextIntentTargetStore.findNearestByCardTime(it)
        } ?: return
        for (delay in FALLBACK_DELAYS_MILLIS) {
            mainHandler.postDelayed({
                runCatching { applySlots(root, record.targetPackage) }
            }, delay)
        }
    }

    private fun applySlots(root: View, targetPackage: String) {
        val views = collectAppIconViews(root)
        for (view in views) {
            val current = tracked[view]
            val assignment = if (current?.sourcePackage == targetPackage) {
                current
            } else {
                Assignment(targetPackage, "card_slot_fallback").also {
                    it.targetPackage = effectiveTarget(targetPackage)
                    tracked[view] = it
                }
            }
            applyAssignment(view, assignment)
        }
    }

    private fun collectAppIconViews(root: View): List<ImageView> {
        val result = ArrayList<ImageView>()
        fun visit(view: View, depth: Int) {
            if (result.size >= MAX_ICON_VIEWS || depth > MAX_VIEW_DEPTH) return
            if (view is ImageView && isTargetIconSlot(view, root)) {
                result += view
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) {
                    visit(view.getChildAt(index), depth + 1)
                }
            }
        }
        visit(root, 0)
        return result
    }

    private fun isTargetIconSlot(view: View, root: View): Boolean {
        var current: View? = view
        var depth = 0
        while (current != null && depth <= MAX_VIEW_DEPTH) {
            val id = current.id
            if (id != View.NO_ID) {
                val name = runCatching {
                    current.resources.getResourceEntryName(id)
                }.getOrNull()?.lowercase(Locale.ROOT)
                if (name != null && name in TARGET_ICON_SLOT_NAMES) return true
            }
            if (current === root) break
            current = current.parent as? View
            depth++
        }
        return false
    }

    private fun applyAssignment(view: ImageView, assignment: Assignment): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { runCatching { applyAssignment(view, assignment) } }
            return false
        }
        if (tracked[view] !== assignment) return false
        val themed = themedDrawable(view, assignment) ?: return false
        if (view.drawable === themed) return true
        assignment.lastApplied = themed
        view.setImageDrawable(themed)
        reportApplied(view, assignment, assignment.origin)
        return true
    }

    private fun themedDrawable(view: ImageView, assignment: Assignment): Drawable? {
        val snapshot = configuration.snapshot
        if (!snapshot.configLoaded) return null
        if (!snapshot.config.panelIconReplacementEnabled) return null
        if (!snapshot.resolver.panelThemeIconsEnabled()) return null
        if (assignment.lastRevision == snapshot.revision) {
            assignment.lastApplied?.let { return it }
        }
        val themed = snapshot.resolver.resolveThemeDrawableByPackage(
            context = view.context,
            packageName = assignment.targetPackage,
        ) ?: return null
        assignment.lastRevision = snapshot.revision
        assignment.lastApplied = themed
        return themed
    }

    private fun reportApplied(view: ImageView, assignment: Assignment, origin: String) {
        diagnostics.report(
            level = DiagnosticLevel.Info,
            event = DiagnosticEvent.FluidTextIntentApplied,
            message = "智慧文本流体云应用图标已替换",
            attributes = mapOf(
                "target" to assignment.targetPackage,
                "source" to assignment.sourcePackage,
                "origin" to origin,
                "view" to view.javaClass.name,
                "viewId" to resourceNameOf(view),
            ),
            occurrence = OccurrencePolicy.RateLimited(
                "$processName:fluid_text_intent:applied:${assignment.targetPackage}",
                1_000L,
            ),
        )
    }

    private fun effectiveTarget(sourcePackage: String): String = RuleStore.effectiveFluidTextIntentTarget(
        configuration.snapshot.config.fluidTextIntentAppMappings,
        sourcePackage,
    )

    private fun installPluginConnectedHook() {
        val manager = try {
            Class.forName(SEEDLING_PLUGIN_MANAGER, false, hostClassLoader)
        } catch (_: Throwable) {
            return
        }
        val connected = manager.declaredMethods.firstOrNull { method ->
            method.name == "onPluginConnectedImpl" && method.parameterCount == 2
        }?.apply { isAccessible = true } ?: return
        hooks.install(connected, "systemui.fluid_text_intent.plugin_connected") { chain ->
            val result = chain.proceed()
            val plugin = chain.args.getOrNull(0)
            val pluginContext = chain.args.getOrNull(1) as? Context
            // The seed plugin is connected early in SystemUI startup and its context is always
            // available here, unlike ActivityThread.currentApplication() during onHook().
            mainHandler.post {
                ensureBridgeReceiver(pluginContext?.applicationContext)
            }
            val loaders = linkedSetOf<ClassLoader>()
            plugin?.let { loaders += it.javaClass.classLoader }
            pluginContext?.let { loaders += it.classLoader }
            loaders += hostClassLoader
            loaders.forEach { tryInstallImageLoaderHook(it, "plugin_connected") }
            result
        }
    }

    /**
     * Key of the plugin view that owns [view]. CardView and CapsuleView both keep a view-item
     * holder with a public `a` key. The capsule container's + the card's key are enough to limit
     * the fallback to the text-intent service.
     */
    private fun fluidKeyOf(view: View): String? {
        var current: View? = view
        var depth = 0
        while (current != null && depth <= MAX_HOST_SEARCH_DEPTH) {
            val name = current.javaClass.name
            when {
                name.endsWith(".CardView") -> {
                    val item = Reflection.findField(current.javaClass, "i")?.get(current)
                    keyFromViewItem(item)?.let { return it }
                }
                name.endsWith(".CapsuleView") -> {
                    val item = Reflection.findAnyMethod(current.javaClass, "getViewItem")
                        ?.invoke(current)
                    keyFromViewItem(item)?.let { return it }
                }
                else -> {
                    val keys = Reflection.findAnyMethod(current.javaClass, "getShowingKeyList")
                        ?.invoke(current) as? List<*>
                    val first = keys?.firstOrNull() as? String
                    if (first != null && first.contains('|')) return first
                }
            }
            current = current.parent as? View
            depth++
        }
        return null
    }

    private fun keyFromViewItem(item: Any?): String? {
        if (item == null) return null
        val key = Reflection.findField(item.javaClass, "a")?.get(item) as? String
        return key?.takeIf { it.contains('|') }
    }

    private fun resourceNameOf(view: View): String? {
        val id = view.id
        if (id == View.NO_ID) return null
        return runCatching { view.resources.getResourceEntryName(id) }.getOrNull()
    }

    private fun isCandidateSource(source: String): Boolean =
        source.startsWith("http://", ignoreCase = true) ||
            source.startsWith("https://", ignoreCase = true) ||
            source.startsWith("content://", ignoreCase = true) ||
            source.startsWith("file://", ignoreCase = true)

    private fun sourceKind(source: String): String = when {
        source.startsWith("https://", ignoreCase = true) -> "https"
        source.startsWith("http://", ignoreCase = true) -> "http"
        source.startsWith("content://", ignoreCase = true) -> "content"
        source.startsWith("file://", ignoreCase = true) -> "file"
        else -> "other"
    }

    private companion object {
        const val IMAGE_LOADER_CLASS = "i8.o"
        const val ULE_VIEW_PREFIX = "com.oplus.ule.lite."
        const val SEEDLING_PLUGIN_MANAGER =
            "com.oplus.systemui.statusbar.seeding.SeedlingPluginManager"

        const val MAX_LOGGED_IMAGE_SOURCES = 32
        const val MAX_BRIDGE_RECEIVER_ATTEMPTS = 40
        const val BRIDGE_RECEIVER_RETRY_MILLIS = 500L
        const val MAX_ICON_VIEWS = 12
        const val MAX_VIEW_DEPTH = 24
        const val MAX_HOST_SEARCH_DEPTH = 7

        val FALLBACK_DELAYS_MILLIS = longArrayOf(80L, 260L, 700L)

        /**
         * ULE Lite template level mapping: `capsIcon` is authored as the capsule image (A*) and
         * `cardIcon` as center D1. These are the resource names of those slots in the SeedlingSdk
         * resources used by the 2.0.38 text-intent template. No other image is matched.
         */
        val TARGET_ICON_SLOT_NAMES = setOf(
            "d1_slot",
            "container_image_d1",
            "container_image_d1_s",
            "image_d1",
            "capsule_icon_start_container",
            "capsule_icon_start_image",
        )
    }
}
