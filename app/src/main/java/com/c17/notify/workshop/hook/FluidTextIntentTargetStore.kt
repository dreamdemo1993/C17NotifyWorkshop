package com.c17.notify.workshop.hook

import java.security.MessageDigest
import java.util.Locale

/**
 * One text-intent Fluid Cloud card that was handed to Pantanal by 智慧文本服务 (Metis).
 *
 * [iconFingerprints] are SHA-256 digests, not the icon URLs themselves. The SystemUI side sees
 * the exact source string in ULE Lite's image loader and hashes it again; this avoids carrying
 * signed URLs or the card's content between processes while still identifying the icon precisely.
 */
internal data class FluidTextIntentTargetRecord(
    val targetPackage: String,
    val createdAtMillis: Long,
    val iconFingerprints: Set<String>,
)

/**
 * In-SystemUI registry of text-intent card targets received from the Metis hook.
 *
 * The card view tree does not expose the target application, and the card host (`com.oplus.metis`)
 * is not the app whose icon is shown. Metis already has the target in its parsed TextIntent
 * objects. It sends the target and fingerprints of the exact `capsIcon` / `cardIcon` sources to
 * SystemUI; matching the image source later avoids timing, view-tree and host-package guessing.
 */
internal object FluidTextIntentTargetStore {
    const val SERVICE_ID = "536879167"
    const val METIS_PACKAGE = "com.oplus.metis"
    const val SYSTEMUI_PACKAGE = "com.android.systemui"
    const val BRIDGE_ACTION = com.c17.notify.workshop.BuildConfig.APPLICATION_ID + ".action.FLUID_TEXT_INTENT_TARGET"

    /**
     * Both Metis and SystemUI hold this normal permission on ColorOS 17. It is only a transport
     * guard: the receiver additionally verifies the sender UID against the installed Metis package.
     *
     * Do not use WRITE_SETTINGS or SYSTEM_ALERT_WINDOW here: ColorOS gates both with an AppOp and
     * silently drops the broadcast at enqueue when the sender (Metis) lacks that AppOp.
     */
    const val BRIDGE_PERMISSION = "android.permission.ACCESS_NETWORK_STATE"
    const val EXTRA_TARGET_PACKAGE = "targetPackage"
    const val EXTRA_CREATED_AT_MILLIS = "createdAtMillis"
    const val EXTRA_ICON_FINGERPRINTS = "iconFingerprints"

    private const val MAX_RECORDS = 12
    private const val RECORD_TTL_MILLIS = 10 * 60 * 1000L
    private const val MAX_ICON_FINGERPRINTS = 2
    private const val TIME_MATCH_WINDOW_MILLIS = 15_000L

    private val lock = Any()

    @Volatile
    private var records: List<FluidTextIntentTargetRecord> = emptyList()

    fun fingerprint(iconSource: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(iconSource.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    fun ingest(
        targetPackage: String,
        iconFingerprints: Collection<String>,
        createdAtMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean {
        if (targetPackage.isBlank() || createdAtMillis <= 0L) return false
        if (nowMillis - createdAtMillis !in 0..RECORD_TTL_MILLIS) return false
        val fingerprints = iconFingerprints
            .filter { it.length == 64 }
            .take(MAX_ICON_FINGERPRINTS)
            .toSet()
        if (fingerprints.isEmpty()) return false
        val incoming = FluidTextIntentTargetRecord(
            targetPackage = targetPackage,
            createdAtMillis = createdAtMillis,
            iconFingerprints = fingerprints,
        )
        synchronized(lock) {
            records = (records.filterNot {
                it.targetPackage == targetPackage && it.iconFingerprints == fingerprints
            } + incoming)
                .filter { nowMillis - it.createdAtMillis in 0..RECORD_TTL_MILLIS }
                .takeLast(MAX_RECORDS)
        }
        return true
    }

    fun findByIconFingerprint(
        fingerprint: String,
        nowMillis: Long = System.currentTimeMillis(),
    ): FluidTextIntentTargetRecord? = records.lastOrNull {
        fingerprint in it.iconFingerprints && nowMillis - it.createdAtMillis in 0..RECORD_TTL_MILLIS
    }

    /**
     * Fallback for a card whose first icon load started before the image-loader hook was armed.
     * Card keys end in the timestamp assigned when Metis handed the card to Pantanal, which is
     * within a few hundred milliseconds of the target record. Only an unambiguous nearest record
     * inside [TIME_MATCH_WINDOW_MILLIS] is accepted.
     */
    fun findNearestByCardTime(
        cardTimeMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
    ): FluidTextIntentTargetRecord? = records
        .filter {
            nowMillis - it.createdAtMillis in 0..RECORD_TTL_MILLIS &&
                kotlin.math.abs(it.createdAtMillis - cardTimeMillis) <= TIME_MATCH_WINDOW_MILLIS
        }
        .minByOrNull { kotlin.math.abs(it.createdAtMillis - cardTimeMillis) }
}
