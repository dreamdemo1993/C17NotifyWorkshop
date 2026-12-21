package com.c17.notify.workshop.hook.systemui

/** Shared lock-screen rows must be restored even when a later reflective write fails. */
internal class TemporaryIconChanges {
    private val restores = ArrayList<() -> Unit>()

    fun <T> replace(value: T, read: () -> T, write: (T) -> Unit) {
        // An unreadable value is not the same as a successfully read null icon.
        val original = try {
            read()
        } catch (_: Exception) {
            return
        }
        restores.add { write(original) }
        write(value)
    }

    private fun restore() {
        for (index in restores.indices.reversed()) runCatching { restores[index]() }
        restores.clear()
    }

    fun <T> dispatch(prepare: (TemporaryIconChanges) -> Unit, onFailure: (Exception) -> Unit, host: () -> T): T {
        try {
            try {
                prepare(this)
            } catch (exception: Exception) {
                restore()
                onFailure(exception)
            }
            return host()
        } finally {
            restore()
        }
    }
}
