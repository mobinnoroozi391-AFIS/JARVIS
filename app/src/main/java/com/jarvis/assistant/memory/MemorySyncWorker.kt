package com.jarvis.assistant.memory

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class MemorySyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val cloud = CloudMemoryClient(applicationContext)
        if (!cloud.isPaired()) return Result.success()
        val repository = MemoryRepository(applicationContext)
        return MemorySyncCoordinator(applicationContext, repository, cloud).sync().fold(
            onSuccess = {
                repository.pruneOldShortTerm(14)
                Result.success()
            },
            onFailure = {
                if (runAttemptCount < 5) Result.retry() else Result.failure()
            }
        )
    }
}
