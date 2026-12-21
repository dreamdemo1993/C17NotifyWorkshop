package com.c17.notify.workshop.framework

import io.github.libxposed.service.XposedService
import java.util.concurrent.Executors

/** Serializes durable local writes off the main thread, then publishes the saved snapshot. */
object RemoteConfigCoordinator {

    private val writes = SerialTaskQueue(
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "local-config-writer")
        },
    )

    fun update(
        service: XposedService,
        mutation: () -> Unit,
        onLocalSaved: (() -> Unit)? = null,
        onResult: ((RemoteRuleMirror.PublishResult) -> Unit)? = null,
    ) {
        writes.submit(
            task = mutation,
            onSuccess = {
                // UI state follows the durable write. Publication remains independent of that UI
                // callback and is already scheduled on its own serialized worker.
                onLocalSaved?.let { callback ->
                    MainThreadCallbacks.dispatch("config_local_saved") { callback() }
                }
                RemoteRuleMirror.syncAsync(service, onResult)
            },
            onFailure = { exception ->
                RemoteRuleMirror.deliverResultOnMain(
                    RemoteRuleMirror.localMutationFailed(exception),
                    onResult,
                )
            },
        )
    }

    fun publish(
        service: XposedService,
        onResult: ((RemoteRuleMirror.PublishResult) -> Unit)? = null,
    ) {
        RemoteRuleMirror.syncAsync(service, onResult)
    }
}
