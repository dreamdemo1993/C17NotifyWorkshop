package com.c17.notify.workshop.hook.games

import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Main-thread only. Each holder bind invalidates all retries for its previous message, even
 * when the package stays the same. A badge must not retain its parent row through this index. */
internal class MessageBadgeBindings<Row : Any, Badge : Any> {
    class Binding<Badge : Any> {
        internal var badge: WeakReference<Badge>? = null
    }

    private val current = WeakHashMap<Row, Binding<Badge>>()

    fun begin(row: Row, isMessage: Boolean, release: (Badge) -> Unit): Binding<Badge>? {
        val previous = current.remove(row)
        previous?.badge?.get()?.let(release)
        if (!isMessage) return null
        return Binding<Badge>().also { current[row] = it }
    }

    fun isCurrent(row: Row, binding: Binding<Badge>): Boolean = current[row] === binding

    fun claim(row: Row, binding: Binding<Badge>, badge: Badge): Boolean {
        if (!isCurrent(row, binding)) return false
        binding.badge = WeakReference(badge)
        return true
    }
}
