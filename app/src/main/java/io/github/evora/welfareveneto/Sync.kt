package io.github.evora.welfareveneto

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

object Sync {
    private const val PERIODIC = "balance_periodic"
    private const val NOW = "balance_now"

    private val network = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    /** Controllo automatico ogni 6 ore circa. */
    fun schedulePeriodic(c: Context) {
        val req = PeriodicWorkRequestBuilder<BalanceWorker>(6, TimeUnit.HOURS)
            .setConstraints(network)
            .build()
        WorkManager.getInstance(c).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** Aggiornamento rapido (al massimo ogni 10 minuti) quando si usa l'app. */
    fun refreshSoon(c: Context) {
        val now = System.currentTimeMillis()
        if (now - Store.lastAttempt(c) < 10 * 60_000L) return
        Store.setLastAttempt(c, now)
        val req = OneTimeWorkRequestBuilder<BalanceWorker>()
            .setInputData(workDataOf(BalanceWorker.KEY_SILENT_AUTH to true))
            .setConstraints(network)
            .build()
        WorkManager.getInstance(c).enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, req)
    }
}

class BalanceWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        val silent = inputData.getBoolean(KEY_SILENT_AUTH, false)
        val cookie = withContext(Dispatchers.Main) { Api.cookies() }
        val summary = try {
            withContext(Dispatchers.IO) { Api.fetchBalances(c, cookie) }
        } catch (e: Api.AuthException) {
            // Avvisa una sola volta, e solo se l'utente aveva già fatto accesso in passato.
            if (!silent && Store.hasSnapshot(c) && !Store.sessionNotified(c)) {
                Notifier.sessionExpired(c)
                Store.setSessionNotified(c, true)
            }
            return Result.success()
        } catch (e: Exception) {
            return if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
        Store.setSessionNotified(c, false)
        withContext(Dispatchers.IO) { Checker.process(c, summary) }
        BalanceWidget.updateAll(c)
        return Result.success()
    }

    companion object {
        const val KEY_SILENT_AUTH = "silent_auth"
    }
}
