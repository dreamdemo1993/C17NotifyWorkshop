package com.c17.notify.workshop

import com.highcapable.yukihookapi.hook.xposed.application.ModuleApplication
import com.c17.notify.workshop.framework.RemoteConfigCoordinator
import com.c17.notify.workshop.framework.XposedServiceBridge
import com.c17.notify.workshop.rules.RuleStore
import com.c17.notify.workshop.ui.theme.applyPredictiveBackCallbackEnabled
import com.c17.notify.workshop.ui.theme.readThemeConfig
import io.github.libxposed.service.XposedService

class C17NotifyWorkshopApplication : ModuleApplication() {

    private val configPublisher = object : XposedServiceBridge.Listener {
        override fun onServiceChanged(service: XposedService?) {
            service?.let { RemoteConfigCoordinator.publish(it) }
        }
    }

    override fun onCreate() {
        super.onCreate()
        applyPredictiveBackCallbackEnabled(
            context = this,
            enabled = readThemeConfig(this).predictiveBackToHomeEnabled,
        )
        RuleStore.initialize(this)
        XposedServiceBridge.initialize()
        XposedServiceBridge.addListener(configPublisher)
    }
}
