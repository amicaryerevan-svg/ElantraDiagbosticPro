package com.elantradiagnostic.pro

import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Runs MediaStore-backed library work away from the MediaLibraryService callback thread.
 * A single worker keeps queries ordered and avoids creating a thread for every browse request.
 */
internal class MediaLibraryTaskRunner(
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { task ->
        Thread(task, THREAD_NAME).apply { isDaemon = true }
    }
) {
    @Volatile
    private var closed = false

    fun <T> submit(fallback: () -> T, task: () -> T): ListenableFuture<T> {
        val future = SettableFuture.create<T>()
        if (closed) {
            future.set(fallback())
            return future
        }

        try {
            executor.execute {
                if (future.isCancelled) return@execute
                val result = try {
                    task()
                } catch (_: Exception) {
                    fallback()
                }
                future.set(result)
            }
        } catch (_: RejectedExecutionException) {
            future.set(fallback())
        }

        return future
    }

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        // Let already queued tasks complete their futures; reject any new work.
        executor.shutdown()
    }

    companion object {
        const val THREAD_NAME = "elantra-media-library"
    }
}
