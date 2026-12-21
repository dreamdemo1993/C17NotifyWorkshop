package com.c17.notify.workshop.framework

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.ArrayDeque
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

class SerialTaskQueueTest {
    private class ManualExecutor : Executor {
        val tasks = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) {
            tasks.addLast(command)
        }
        fun runAll() {
            while (tasks.isNotEmpty()) tasks.removeFirst().run()
        }
    }

    @Test fun writesAndCallbacksStayInSubmissionOrder() {
        val executor = ManualExecutor()
        val queue = SerialTaskQueue(executor)
        val events = mutableListOf<String>()
        queue.submit({ events += "write-1" }, { events += "saved-1" }, { events += "failed-1" })
        queue.submit({ events += "write-2" }, { events += "saved-2" }, { events += "failed-2" })
        assertEquals(emptyList<String>(), events)
        executor.runAll()
        assertEquals(listOf("write-1", "saved-1", "write-2", "saved-2"), events)
    }

    @Test fun failedWriteDoesNotAdvanceOrBlockNextWrite() {
        val executor = ManualExecutor()
        val queue = SerialTaskQueue(executor)
        val events = mutableListOf<String>()
        queue.submit({ events += "write-1"; error("disk full") }, { events += "saved-1" }, { events += "failed-1" })
        queue.submit({ events += "write-2" }, { events += "saved-2" }, { events += "failed-2" })
        executor.runAll()
        assertEquals(listOf("write-1", "failed-1", "write-2", "saved-2"), events)
    }

    @Test fun rejectedSubmissionIsReportedAsFailure() {
        val queue = SerialTaskQueue(Executor { throw RejectedExecutionException("closed") })
        var result = ""
        queue.submit({ result = "written" }, { result = "saved" }, { result = it.javaClass.simpleName })
        assertEquals("RejectedExecutionException", result)
    }
}
