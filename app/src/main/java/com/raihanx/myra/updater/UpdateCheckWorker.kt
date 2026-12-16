package com.raihanx.myra.updater

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

class UpdateCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        private const val WORK_NAME = "myra_periodic_github_update_check"

        fun schedulePeriodicChecks(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(12, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }

    override suspend fun doWork(): Result {
        val checker = GitHubUpdateChecker(applicationContext)
        return when (val outcome = checker.checkForUpdates(force = true)) {
            is GitHubUpdateChecker.CheckOutcome.UpdateAvailable -> {
                UpdateNotificationHelper(applicationContext).showUpdateAvailable(outcome.metadata)
                Result.success()
            }
            is GitHubUpdateChecker.CheckOutcome.UpToDate -> Result.success()
            is GitHubUpdateChecker.CheckOutcome.Failed -> {
                if (outcome.isRateLimit) Result.retry() else Result.success()
            }
        }
    }
}
