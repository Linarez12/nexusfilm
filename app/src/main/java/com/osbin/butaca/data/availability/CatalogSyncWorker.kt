package com.osbin.butaca.data.availability

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.osbin.butaca.ButacaApp
import java.util.concurrent.TimeUnit

/**
 * Worker periódico en segundo plano para mantener actualizado el índice de disponibilidad real
 * sin bloquear la interfaz ni consumir batería excesiva.
 */
class CatalogSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!ButacaApp.isInitialized()) return Result.retry()
        val summary = ButacaApp.instance.syncEngine.syncOnce(force = false)
        return if (summary.errors.isNotEmpty() && summary.indexedAvailable == 0 && summary.providersChecked > 0) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    companion object {
        private const val WORK_NAME = "butaca_catalog_availability_sync"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()
            val req = PeriodicWorkRequestBuilder<CatalogSyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req,
            )
        }
    }
}
