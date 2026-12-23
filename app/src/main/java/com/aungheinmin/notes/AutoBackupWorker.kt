package com.aungheinmin.notes

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.aungheinmin.notes.data.AutoBackup
import com.aungheinmin.notes.data.AutoBackupInterval
import com.aungheinmin.notes.data.DriveToken
import com.aungheinmin.notes.ui.driveAuthorization
import com.google.android.gms.auth.api.identity.Identity
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as NotesApp
        return when (app.autoBackup.run()) {
            AutoBackup.Result.RETRY -> Result.retry()
            AutoBackup.Result.SKIPPED -> {
                // Left over from before a sign-out or turning it off while the app was closed.
                WorkManager.getInstance(app).cancelUniqueWork(NAME)
                Result.success()
            }
            else -> Result.success()
        }
    }

    companion object {
        private const val NAME = "drive-auto-backup"

        fun schedule(context: Context, interval: AutoBackupInterval) {
            val work = WorkManager.getInstance(context)
            if (interval == AutoBackupInterval.OFF) {
                work.cancelUniqueWork(NAME)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(interval.days.toLong(), TimeUnit.DAYS)
                .setConstraints(constraints)
                .build()
            // UPDATE keeps the next run's time when the app starts again, and only changes how often it runs.
            work.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        /** Google answers with a token straight away once the person has agreed in Settings. */
        suspend fun driveToken(context: Context, email: String): DriveToken = suspendCancellableCoroutine { cont ->
            Identity.getAuthorizationClient(context).authorize(driveAuthorization(email))
                .addOnSuccessListener { result ->
                    val token = result.accessToken
                    cont.resume(
                        when {
                            result.hasResolution() -> DriveToken.NeedsPerson
                            token != null -> DriveToken.Granted(token)
                            else -> DriveToken.Failed
                        },
                    )
                }
                .addOnFailureListener { cont.resume(DriveToken.Failed) }
        }
    }
}
