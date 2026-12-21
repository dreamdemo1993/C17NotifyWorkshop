package com.c17.notify.workshop.hook.systemui

/**
 * One LRU per runtime snapshot. The status bar may have chosen a notification-specific small
 * icon, so a package name alone is never a safe cache key. The capsule's separate package-only
 * desktop theme lookup is unaffected. AOD sometimes only has a key, not the original post time.
 */
internal class StatusBarIconReplacementCache<T> {
    data class Entry<T>(
        val packageName: String,
        val postTime: Long,
        val icon: T,
        val isColorable: Boolean,
    )

    private val byKey = LinkedHashMap<String, Entry<T>>(128, 0.75f, true)

    @Synchronized
    fun put(notificationKey: String, packageName: String, postTime: Long, icon: T, isColorable: Boolean) {
        if (notificationKey.isBlank()) return
        byKey[notificationKey] = Entry(packageName, postTime, icon, isColorable)
        if (byKey.size > 128) byKey.remove(byKey.keys.first())
    }

    @Synchronized
    fun lookup(notificationKey: String?, packageName: String?, postTime: Long?): Entry<T>? {
        val entry = byKey[notificationKey ?: return null] ?: return null
        if (!packageName.isNullOrBlank() && packageName != entry.packageName) return null
        if (postTime != null && postTime != entry.postTime) return null
        return entry
    }

    @Synchronized
    fun remove(notificationKey: String, postTime: Long? = null) {
        if (postTime == null || byKey[notificationKey]?.postTime == postTime) byKey.remove(notificationKey)
    }

    @Synchronized
    fun clear() = byKey.clear()
}
