package com.imad.planner

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Fetches the chosen adhan when it could not be fetched before: Android runs this once the phone has working
 * internet, also with the app closed, and again later if it fails. Nothing is scheduled when all is on the phone.
 */
class AdhanJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = Alarms.scope.launch {
            val ok = runCatching { Adhans.ensure(applicationContext, wanted(applicationContext)) }.getOrDefault(false)
            android.util.Log.i("Adhans", "job fetched=$ok")
            jobFinished(params, !ok)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean { work?.cancel(); return true }

    companion object {
        private const val ID = 71

        private fun wanted(context: Context) = listOf(Alarms.adhanKey(context), Alarms.fajrKey(context)).filter { it.startsWith("net:") }

        /** Asks for the missing recordings of the chosen adhans ([on] = some prayer rings its adhan). */
        fun plan(context: Context, on: Boolean) {
            val js = context.getSystemService(JobScheduler::class.java) ?: return
            val missing = on && Adhans.supported && wanted(context).any { Adhans.uri(context, it) == null }
            if (!missing) { js.cancel(ID); return }
            if (js.getPendingJob(ID) != null) return
            js.schedule(JobInfo.Builder(ID, ComponentName(context, AdhanJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(15 * 60_000L, JobInfo.BACKOFF_POLICY_LINEAR)
                .setPersisted(true)
                .build())
        }
    }
}
