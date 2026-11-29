package com.elantradiagnostic.pro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.util.concurrent.TimeUnit

class MediaLibraryTaskRunnerTest {

    @Test
    fun taskRunsOnDedicatedWorkerThread() {
        val runner = MediaLibraryTaskRunner()
        try {
            val callerThread = Thread.currentThread().name
            val workerThread = runner.submit(
                fallback = { "fallback" },
                task = { Thread.currentThread().name }
            ).get(2, TimeUnit.SECONDS)

            assertEquals(MediaLibraryTaskRunner.THREAD_NAME, workerThread)
            assertNotEquals(callerThread, workerThread)
        } finally {
            runner.close()
        }
    }

    @Test
    fun successfulTaskReturnsItsValue() {
        val runner = MediaLibraryTaskRunner()
        try {
            val result = runner.submit(
                fallback = { "fallback" },
                task = { "library-loaded" }
            ).get(2, TimeUnit.SECONDS)

            assertEquals("library-loaded", result)
        } finally {
            runner.close()
        }
    }

    @Test
    fun failedTaskReturnsSafeFallback() {
        val runner = MediaLibraryTaskRunner()
        try {
            val result = runner.submit(
                fallback = { emptyList<String>() },
                task = { throw IllegalStateException("MediaStore unavailable") }
            ).get(2, TimeUnit.SECONDS)

            assertEquals(emptyList<String>(), result)
        } finally {
            runner.close()
        }
    }

    @Test
    fun closedRunnerDoesNotScheduleNewWork() {
        val runner = MediaLibraryTaskRunner()
        runner.close()

        val result = runner.submit(
            fallback = { "unavailable" },
            task = { "should-not-run" }
        ).get(2, TimeUnit.SECONDS)

        assertEquals("unavailable", result)
    }
}
