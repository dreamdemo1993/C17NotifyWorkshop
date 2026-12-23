package com.c17.notify.workshop.hook.systemui

/** Timing, retry and capacity tuning for notification-panel guards. Values are unchanged from re24. */
internal object PanelTiming {
    const val PANEL_RETRY_DELAY_MILLIS = 256L

    /**
     * How many times a written icon is re-checked while the host may still repaint it. Delays
     * double every pass (256 / 512 / 1024 / 2048 ms), so this covers roughly four seconds — the
     * window `CachingIconView` and the avatar coroutine were observed to land in.
     */
    const val MAX_ICON_VERIFY_PASSES = 4

    /**
     * How long to let ColorOS finish composing "avatar + badge" before deciding it never will.
     *
     * The composition runs in a coroutine on `Dispatchers.Default`; on a warm SystemUI the
     * landings are well inside a second, so checking earlier would race it and flash the theme
     * icon on every avatar row. A cold SystemUI is a different story: the first message after a
     * reboot has to start the app's process (or read its contacts cache), and the host repaints
     * the slot with the bare glyph in between. Three seconds was not enough — the passes ran out
     * while the row was between two of the host's own compositions, and the fallback pinned the
     * theme icon on a notification that did have a photo.
     *
     * Seven passes over eighteen seconds: the early ones only observe (and remember whatever
     * the host composed), and the very last one is the only place allowed to give up.
     *
     * Ten seconds used to be the whole window, on the theory that WeChat re-posts a message
     * about nine seconds after the sender photo is written. It is a *typical* delay, not a
     * bound: a 服务号 push had its `largeIcon` one second after the post, while a 微信小店/
     * 客服 message sat at `no-large-icon` for the full ten seconds and was demoted to the theme
     * icon while its photo was still loading (report: 「护理官这个通知从原生跳成主题图标
     * 没加载出来个人头像」). The extra passes cost nothing when the host answers early — the
     * ladder returns on the first pass that finds a composition — so the window only matters
     * for rows that really have nothing.
     */
    val HOST_AVATAR_GRACE_MILLIS = longArrayOf(
        700L,
        1600L,
        3000L,
        6000L,
        10_000L,
        14_000L,
        18_000L,
    )

    /**
     * The same ladder for a notification the host has already had its chance at.
     *
     * Ten seconds exist for the sequence right after a post: WeChat writes the message first
     * and the sender photo up to nine seconds later, and a cold SystemUI still has to start the
     * app's process. None of that is pending for a row that was posted minutes ago — if ColorOS
     * were going to compose an avatar for it, it did so the first time the row was shown. Waiting
     * the full window there is what made a notification centre pulled down at 07:50 still show
     * the bare app icons of notifications from 07:00 (report: 「又有原生图标出现了」, three rows,
     * all posted while the phone was locked).
     *
     * Six seconds, not the 2.5 s this used to be: the row being *visible* is itself the trigger
     * for the host's composition, and the first time the shade is pulled down the row may only
     * now enter the window. Giving up at 2.5 s demoted a row whose avatar the host was still
     * working on — the failure users see as 「从原生跳成主题图标 没加载出来个人头像」.
     */
    val SETTLED_AVATAR_LADDER_MILLIS = longArrayOf(400L, 1200L, 2500L, 4000L, 6000L)

    /**
     * When to ask the host to run its own avatar pass again on a row it left on the raw icon.
     *
     * `NotificationIconBadgePackages` — the gate `updateIconRoundness` opens with — is an
     * observer over `Settings.Global systemui_icon_badge_packages`, registered asynchronously.
     * Right after a reboot it is still empty, so the first message of every conversation gets
     * no composition at all, while the second one (tens of seconds later) composes fine. The
     * measured landings: post at +45 s drew nothing, post at +64 s composed.
     *
     * The beats therefore straddle that window instead of guessing one moment: 2 s, 5 s, 10 s,
     * 20 s and 40 s after the row yielded. Each is a single reflection call into the host's own
     * method — cheap, idempotent, and powerless if the host still refuses. The first beats were
     * moved earlier (were 4/12/25/40) so that a row the host can already compose stops showing
     * the stock icon sooner.
     */
    val HOST_AVATAR_RETRIGGER_MILLIS = longArrayOf(2_000L, 5_000L, 10_000L, 20_000L, 40_000L)

    /**
     * Beats of [HOST_AVATAR_RETRIGGER_MILLIS] allowed to re-run the host's composition pass.
     *
     * Two passes (2 s, 5 s) cover the cold-start case the ladder exists for; the remaining
     * beats only watch the slot for a composition that lands late. The earlier code re-ran
     * `resolveHeaderViewsPlus` on every beat, and because each pass repaints the raw glyph
     * first, the next beat saw "raw" again and asked once more — the loop that kept SystemUI
     * busy for the whole ladder after every WeChat message (2026-12-17 14:23–14:24).
     */
    const val HOST_AVATAR_RETRIGGER_LAST_ASK_BEAT = 1

    /**
     * How long one post (`key#postTime`) may arm a retrigger ladder after the previous one.
     * A re-post with the sender photo attached carries a new `postTime` and is not affected.
     */
    const val AVATAR_RETRIGGER_COOLDOWN_MILLIS = 30_000L

    /** Minimum gap between two [requestHostAvatarPass] calls for the same post. */
    const val HOST_PASS_REQUEST_GAP_MILLIS = 3_000L

    /**
     * Rows that may hold a claim in [avatarRetriggerClaims] at once.
     *
     * The claim is released by the last beat or by an answer, but a row detached mid-ladder
     * never gets there. SystemUI lives for days, so the map needs a ceiling; a live claim that
     * gets dropped with the rest only means one extra idempotent call into the host.
     */
    const val AVATAR_RETRIGGER_CAPACITY = 128

    /**
     * How long a guard may stay installed on a detached view before it is stopped.
     *
     * Shade re-layouts re-attach rows within milliseconds; a view still detached after this
     * window was destroyed without a rebind, and its guard would otherwise leak (the guard
     * maps' values hold their keys strongly, so WeakHashMap cannot expunge them).
     */
    const val DETACHED_GUARD_STOP_MILLIS = 60_000L

    /**
     * First beat of [HOST_AVATAR_RETRIGGER_MILLIS] that also composes the picture itself.
     *
     * The first beat is reserved for the host: on the platform these rows exist for, the
     * host's own asynchronous pass is usually in flight by then and wins legitimately. From the
     * second beat on (5 s) a row that still shows the bare glyph is not "waiting for the
     * observer any more" — the host has answered twice and produced nothing (2026-11-09
     * 07:24: four beats, five and a half minutes of the raw WeChat icon), so the host's own
     * composer is used with the notification's photo and the themed app icon.
     */
    const val HOST_AVATAR_COMPOSE_BEAT = 1

    /**
     * Beat from which a row with no artwork of its own stops waiting and takes the themed icon.
     *
     * A yielded row had two ways out: the host paints a photo, or nothing does — and nothing
     * was the case for [provisional] rows that never got one. Two beats in (10 s) the host has
     * answered three times and the notification still carries no artwork, so the themed icon
     * goes in and the guard takes over. Late enough that a host composing from its own contact
     * store is never pre-empted, early enough to stay short of the 15 s "why is it still the
     * raw icon" complaint (2026-11-11 09:32: the bare WeChat glyph was still on screen when the
     * screenshot was taken, 5 s in, and never changed afterwards).
     */
    const val HOST_AVATAR_FALLBACK_BEAT = 2

    /**
     * Header icon box used when neither the host's own resolver nor the layout has an answer —
     * 40dp is the size the ColorOS 17 headers compose their avatars into at every density.
     */
    const val FALLBACK_CONTENT_SIZE_DP = 40f

    /**
     * How recently a notification must have arrived — or this process must have started — for
     * the full grace window to apply. Covers WeChat's re-post (about 9 s) plus slack.
     */
    const val HOST_FRESH_POST_MILLIS = 12_000L

    /**
     * When a row whose notification carries **no** photo may stop waiting for the host.
     *
     * Such a row has nothing to compose from: no `largeIcon`, no `Person`, no messaging style.
     * The host answers it with the bare glyph and keeps answering that until the app re-posts
     * with the sender picture — and a re-post rebinds the row anyway. Holding the full
     * eighteen-second window on that guess is what put the raw icon on screen after every
     * reboot and every SystemUI restart (report: 「重启后 原生图标 锁屏解锁后主题图标 重启
     * systemui 后 原生图标」, all three screenshots were this one WeChat aggregate waiting out
     * the ladder).
     *
     * 1600 ms is the second pass. Since a provisional row is now themed at bind (the ladder was
     * what showed the host's native icon for 1.6 s before the 「原生图标转成主题图标」), this
     * gate only applies to the cold-engine fallback where the themed plan could not be resolved
     * yet and to a row that turned photo-less mid-window.
     */
    const val PROVISIONAL_DEMOTE_AFTER_MILLIS = 1_600L

    /**
     * Extra wait after a notification was updated inside the observation window.
     *
     * A second message from the same sender re-posts the same key and may bring the sender
     * photo; the pass gate gives that update a few more passes to show the photo instead of
     * settling on the themed icon mid-conversation. Bounded by the ladder's last pass, and it
     * only extends the wait — it never flips a row that already took the themed icon.
     */
    const val PROVISIONAL_UPDATE_GRACE_MILLIS = 3_000L

    /**
     * How long a row that settled on the themed icon keeps it against updates of the same
     * notification.
     *
     * Two messages a contact sends almost together re-post the same key inside this window and
     * the two pops are effectively one: flipping the icon from the themed one to the host's
     * 「头像 + 角标」 while the first is still on screen is the 「主题图标短暂切换到原生」 glitch.
     * Inside the window the themed icon stays; a later update — a separate pop — that carries
     * the sender photo hands the slot back to the host's avatar instead (see
     * [themedHoldWindowPassedForAvatar]).
     */
    const val THEMED_HOLD_WINDOW_MILLIS = ThemedHeaderHold.HOLD_WINDOW_MILLIS

    /**
     * How late a pass may arrive and still count as evidence about the slot.
     *
     * The ladder is a chain of `View#postDelayed` callbacks, and the platform is free to hold
     * them: screen off, doze, a frozen SystemUI. The last pass of a cold-start reboot run was
     * observed firing **two minutes** after it was armed, against a slot that had been rebound
     * in the meantime, and it forced the themed icon over a row that had just shown an avatar.
     * Beyond this overdue margin the pass is dropped instead of acted on.
     */
    const val LADDER_OVERRUN_MILLIS = 5_000L

    /**
     * How long a *provisional* "no avatar" verdict may sit on the slot before the row is
     * demoted to the themed icon.
     *
     * The verdict comes from artwork that looks like the app's own icon, from an icon that
     * would not decode, or from a missing one — all three are what a cold-started app ships
     * before the sender photo exists, and ColorOS can still paint a real photo for that row
     * from its own store (the first WeChat message after a reboot is exactly that case, and the
     * original report was "每个联系人的第一条消息都是主题图标，没有头像"). Unlike the ten-second
     * ladder this one cannot linger: if the guess was right, the row is sitting on the raw app
     * icon the whole time, which is the "why did my icon stop being themed" complaint.
     */
    val PLACEHOLDER_PROBE_MILLIS = longArrayOf(700L, 1600L, 3000L)

    /**
     * When a child row joins an aggregated group. The first pass runs on the next loop so the
     * host's own inflation has finished, the later ones cover the host painting its small icon
     * and the entry being bound late. Delays are absolute, not cumulative.
     */
    val CHILD_ROW_REAPPLY_DELAYS = longArrayOf(0L, 320L, 1000L)

    /**
     * Draw-time retries for a row the host inflated while the shade was closed. The row only
     * becomes bound and measurable once it is on screen, and the host may still be finishing
     * its own bind on the first frames, so a handful of spaced attempts is enough.
     */
    const val MAX_ROW_DRAW_ATTEMPTS = 8
    const val ROW_DRAW_RETRY_INTERVAL_MILLIS = 300L

    /** `onLayout` fires on every expand/collapse; one sweep per half second is plenty. */
    const val STACK_SWEEP_INTERVAL_MILLIS = 500L

    /** The list → row → children container chain, nothing deeper. */
    const val MAX_SWEEP_DEPTH = 3
    const val MAX_SWEEP_VIEWS = 240

    /**
     * How many repair passes the draw-time guard logs before it goes quiet. It never stops
     * guarding: the host repaints a collapsed group from its own coroutine, and whichever
     * write lands last is what the user sees, so bailing out leaves the row on the host's
     * blank composition until SystemUI restarts.
     */
    const val MAX_GROUP_ICON_TAKEOVERS = 12

    /** Repair interval once the guard is past its logged burst, to keep repaints bounded. */
    const val TAKEOVER_QUIET_INTERVAL_MILLIS = 200L

    /** A public-icon guard reports one aggregate line per active window, never per frame. */
    const val PUBLIC_ICON_STATS_INTERVAL_MILLIS = 10_000L

    /**
     * Retry ladder for a group summary that bound before its theme icon was ready. The engine returns
     * a blank sheet for a second or two after the shade opens, so the first resolve finds nothing;
     * these steps span roughly four seconds, after which the icon is either ready and held by the
     * IconTakeover, or genuinely absent and the host keeps its own artwork.
     */
    val GROUP_SUMMARY_REFILL_DELAYS_MILLIS = longArrayOf(256L, 512L, 1024L, 2048L)
}
