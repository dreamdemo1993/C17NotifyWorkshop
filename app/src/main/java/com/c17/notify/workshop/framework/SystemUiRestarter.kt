package com.c17.notify.workshop.framework

import com.c17.notify.workshop.diagnostics.AppDiagnostics
import com.c17.notify.workshop.diagnostics.DiagnosticEvent
import com.c17.notify.workshop.diagnostics.DiagnosticLevel
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

object SystemUiRestarter {

    class RestartFailure internal constructor(cause: Exception, message: String) :
        Exception("Unable to restart SystemUI", cause) {
        val userMessage: String = message
    }

    /**
     * The helper processes have their own Xposed hook copies. [gameAssistantRestarted] and
     * [mcsRestarted] record which of them were running and were killed alongside SystemUI so
     * they reload the new module code too.
     */
    class RestartOutcome internal constructor(
        val gameAssistantRestarted: Boolean,
        val mcsRestarted: Boolean,
    )

    internal data class RestartFlags(
        val gameAssistantRestarted: Boolean,
        val mcsRestarted: Boolean,
    )

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "systemui-restarter")
    }

    /**
     * The game assistant runs its own copy of the hooks, so restarting SystemUI alone leaves it on
     * stale code (the theme icons it draws keep the old behaviour until it is killed by the system).
     * Killing it here is enough: the assistant is started again by the game launcher on demand.
     */
    private val restartCommand = """
        pid=$(/system/bin/pidof com.android.systemui 2>/dev/null) || exit 20
        [ -n "${'$'}pid" ] || exit 20
        for target in ${'$'}pid; do
          /system/bin/kill -9 "${'$'}target" >/dev/null 2>&1 || exit 21
        done
        games=$(/system/bin/pidof com.oplus.games 2>/dev/null)
        if [ -n "${'$'}games" ]; then
          for target in ${'$'}games; do
            /system/bin/kill -9 "${'$'}target" >/dev/null 2>&1 || exit 22
          done
          echo c17:games
        fi
        mcs=$(/system/bin/pidof com.heytap.mcs 2>/dev/null)
        if [ -n "${'$'}mcs" ]; then
          for target in ${'$'}mcs; do
            /system/bin/kill -9 "${'$'}target" >/dev/null 2>&1 || exit 23
          done
          echo c17:mcs
          i=0
          while /system/bin/pidof com.heytap.mcs >/dev/null 2>&1; do
            i=$((i + 1))
            [ "${'$'}i" -ge 30 ] && exit 24
            sleep 0.1
          done
          echo c17:mcs_stopped
        fi
        echo c17:systemui
    """.trimIndent()

    fun restartSystemUi(onResult: (Result<RestartOutcome>) -> Unit) {
        try {
            executor.execute {
                deliver(restartResult(), onResult)
            }
        } catch (exception: Exception) {
            deliver(failureResult(exception), onResult)
        }
    }

    private fun restartResult(): Result<RestartOutcome> = try {
        val flags = restartBlocking()
        val outcome = RestartOutcome(
            gameAssistantRestarted = flags.gameAssistantRestarted,
            mcsRestarted = flags.mcsRestarted,
        )
        AppDiagnostics.logger.report(
            level = DiagnosticLevel.Info,
            event = DiagnosticEvent.SystemUiRestarted,
            message = "SystemUI restart requested",
            attributes = mapOf(
                "game_assistant" to if (outcome.gameAssistantRestarted) "restarted" else "idle",
                "mcs" to if (outcome.mcsRestarted) "restarted" else "idle",
            ),
        )
        Result.success(outcome)
    } catch (exception: Exception) {
        failureResult(exception)
    }

    private fun failureResult(cause: Exception): Result<RestartOutcome> {
        if (cause is InterruptedException) Thread.currentThread().interrupt()
        val failure = RestartFailure(cause, userMessageFor(cause))
        AppDiagnostics.logger.report(
            level = DiagnosticLevel.Error,
            event = DiagnosticEvent.SystemUiRestartFailed,
            message = failure.message.orEmpty(),
            attributes = mapOf("failure" to cause.javaClass.simpleName, "detail" to failure.userMessage),
        )
        return Result.failure(failure)
    }

    private fun deliver(result: Result<RestartOutcome>, callback: (Result<RestartOutcome>) -> Unit) {
        MainThreadCallbacks.dispatch("systemui_restart") { callback(result) }
    }

    /** Runs the kill script and reports which helper processes were terminated with SystemUI. */
    private fun restartBlocking(): RestartFlags {
        val suCommand = resolveSuCommand()
        val process = ProcessBuilder(suCommand, "-c", restartCommand)
            .redirectErrorStream(true)
            .start()
        try {
            if (!process.waitFor(RESTART_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw TimeoutException("SystemUI restart command timed out")
            }
            // Drain the merged stream without exposing shell output to UI or diagnostics.
            return process.inputStream.bufferedReader().useLines { lines ->
                parseRestartResult(process.exitValue(), lines)
            }
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }

    private class CommandFailure(val status: Int) : Exception("Restart command failed (exit $status)")

    internal fun parseRestartResult(status: Int, lines: Sequence<String>): RestartFlags {
        if (status != 0) throw CommandFailure(status)
        val markers = lines.filter { it.isNotBlank() }.toSet()
        if ("c17:systemui" !in markers) throw CommandFailure(status)
        return RestartFlags(
            gameAssistantRestarted = "c17:games" in markers,
            mcsRestarted = "c17:mcs" in markers,
        )
    }

    private fun resolveSuCommand(): String {
        val candidates = listOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/system_ext/bin/su",
            "/product/bin/su",
            "/sbin/su",
            "/su/bin/su",
            "su",
        )
        return candidates.firstOrNull { candidate ->
            candidate == "su" || File(candidate).exists()
        } ?: "su"
    }

    private fun userMessageFor(cause: Exception): String {
        val detail = cause.message.orEmpty()
        return when {
            cause is CommandFailure -> when (cause.status) {
                20 -> "未找到 SystemUI 进程，请检查 Root 权限"
                21 -> "未能终止 SystemUI 进程，请检查 Root 权限"
                22 -> "已请求重启 SystemUI，但未能终止游戏助手"
                23 -> "已请求重启 SystemUI，但未能终止 MCS 流体云服务"
                24 -> "已重启 SystemUI，但 MCS 流体云进程 3 秒内未退出，请重试或手动停止 MCS"
                else -> "无法确认 SystemUI 重启请求，请检查 Root 授权（退出码 ${cause.status}）"
            }
            cause is TimeoutException -> "SystemUI 重启命令超时，请检查 Root 弹窗是否已授权"
            detail.contains("Cannot run program", ignoreCase = true) ||
                detail.contains("error=2", ignoreCase = true) ->
                "未找到 su 命令，请确认 Root 环境已正确加载"
            detail.contains("Permission denied", ignoreCase = true) ||
                detail.contains("denied", ignoreCase = true) ->
            "Root 权限被拒绝，请在 Root 管理器中允许 C17通知工坊"
            else -> "无法执行 SystemUI 重启命令"
        }
    }

    private const val RESTART_TIMEOUT_SECONDS = 10L

}
