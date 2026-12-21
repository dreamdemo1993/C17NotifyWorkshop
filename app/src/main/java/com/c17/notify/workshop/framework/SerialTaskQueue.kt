package com.c17.notify.workshop.framework

import java.util.concurrent.Executor

/** Runs local writes in submission order. A failed write never runs its success continuation. */
internal class SerialTaskQueue(private val executor: Executor) {
    fun submit(task: () -> Unit, onSuccess: () -> Unit, onFailure: (Exception) -> Unit) {
        try {
            executor.execute {
                val error = try {
                    task()
                    null
                } catch (exception: Exception) {
                    exception
                }
                if (error == null) {
                    onSuccess()
                } else {
                    onFailure(error)
                }
            }
        } catch (exception: Exception) {
            onFailure(exception)
        }
    }
}
