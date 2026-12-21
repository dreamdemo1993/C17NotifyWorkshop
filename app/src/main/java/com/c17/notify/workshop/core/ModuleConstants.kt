package com.c17.notify.workshop.core

object SystemPackages {
    const val SYSTEM_SCOPE = "system"
    const val SYSTEM_UI = "com.android.systemui"

    /** OPPO game assistant: draws its own dock, "弹幕" and message box over the running game. */
    const val GAME_ASSISTANT = "com.oplus.games"

    /**
     * ColorOS 智慧文本服务. It is the host of the text-intent Fluid Cloud cards, including the
     * "打开 App" card produced from a link opened in WeChat. It is not the app whose icon the
     * card is about; that target is read from its parsed [TextIntent] objects and shared with
     * SystemUI by the module's hook-side bridge.
     */
    const val METIS = "com.oplus.metis"

    /**
     * The actual text-intent worker. `SeedlingSender` / `Seedling.show()` run here rather than
     * in the `com.oplus.metis` main process (observed on 17.33.462 as `:text_intent`).
     */
    const val METIS_TEXT_INTENT = "$METIS:text_intent"

    /**
     * ColorOS 流体云媒体内容服务. It generates ordinary Fluid Cloud app-icon files that SystemUI
     * later consumes by URI; the module rewrites those files before they are opened.
     */
    const val MCS = "com.heytap.mcs"
}

object ModuleInfo {
    const val LOG_TAG = "C17NotifyWorkshop"

    /**
     * Self-use release line. The in-app update check follows this repository so it never offers the
     * upstream build, which would drop the ColorOS 17 adaptations and the personal-avatar feature.
     * Upstream attribution lives in the open-source list on the about page.
     */
    const val PROJECT_URL = "https://github.com/dreamdemo1993/C17NotifyWorkshop"
    const val RELEASES_PAGE = "$PROJECT_URL/releases"
    const val RELEASES_API = "https://api.github.com/repos/dreamdemo1993/C17NotifyWorkshop/releases/latest"
    const val ANIP_REPO = "BetterAndroid/android-notification-icon-project"
    const val ANIP_BRANCH = "main"
    const val ANIP_PROJECT_URL = "https://github.com/$ANIP_REPO"

    /**
     * Rule catalog URLs are not fixed here anymore: "更新规则" resolves them from the source picked in
     * the sync sheet (GitHub proxy, direct, or jsDelivr), see `rules/RuleSourceConfig.kt`.
     */
}
