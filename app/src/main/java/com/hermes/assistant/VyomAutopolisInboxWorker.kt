package com.hermes.assistant

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.util.concurrent.TimeUnit

internal object VyomAutopolisInboxSyncPolicy {
    fun draftsFromMission(mission: JSONObject): List<VyomInboxStore.Draft> {
        val drafts = mutableListOf<VyomInboxStore.Draft>()
        // Convert server-side prerequisites to metadata-only Inbox requests; never receive secret values.
        val requirements = mission.optJSONArray("configuration_requirements")
        if (requirements == null || requirements.length() == 0) {
            mission.optString("last_error").takeIf { it.isNotBlank() }?.let { errorKey ->
                VyomInboxRequirementPolicy.fromFailure("Autopolis mission", errorKey)?.let(drafts::add)
            }
        }
        if (requirements != null) {
            for (index in 0 until minOf(requirements.length(), 20)) {
                val item = requirements.optJSONObject(index) ?: continue
                VyomInboxRequirementPolicy.fromConfigurationRequirement(
                    "Hermes Autopolis mission",
                    item.optString("key").takeIf { it.isNotBlank() },
                    item.optString("title").takeIf { it.isNotBlank() },
                    item.optString("instructions").takeIf { it.isNotBlank() },
                    item.optString("destination").takeIf { it.isNotBlank() }
                )?.let(drafts::add)
            }
        }
        val unsupported = mission.optJSONArray("unsupported_tasks")
        if (unsupported != null) {
            for (index in 0 until minOf(unsupported.length(), 20)) {
                val item = unsupported.optJSONObject(index) ?: continue
                drafts += VyomInboxRequirementPolicy.unsupportedAutopolisTask(
                    item.optString("id"),
                    item.optString("title"),
                    item.optString("deliverable_type", "unknown"),
                    item.optString("reason"),
                    item.optString("company_id"),
                    item.optString("team_id")
                )
            }
        }
        return drafts.distinctBy { it.dedupeKey }
    }
}

internal class VyomAutopolisInboxWorker(
    context: Context,
    params: WorkerParameters
) : Worker(context, params) {
    override fun doWork(): Result {
        val payload = try {
            VyomApiClient(applicationContext).getAutopolisMissionStatus()
        } catch (_: VyomApiClient.SessionExpiredException) {
            return Result.success()
        } catch (_: VyomApiClient.TaskApiException) {
            // No paired task session yet; the immediate sync is enqueued after pairing.
            return Result.success()
        } catch (error: VyomApiClient.AutopolisBridgeException) {
            val draft = VyomInboxRequirementPolicy.fromFailure("Autopolis mission", error.message)
            if (draft != null) saveAndNotify(draft)
            return if (runAttemptCount < 3) Result.retry() else Result.success()
        } catch (error: Exception) {
            val draft = VyomInboxRequirementPolicy.fromFailure("Autopolis mission", error.message)
            if (draft != null) saveAndNotify(draft)
            return if (runAttemptCount < 3) Result.retry() else Result.success()
        }

        val mission = payload.optJSONObject("mission")
        if (mission == null) {
            saveAndNotify(
                VyomInboxStore.Draft(
                    category = VyomInboxStore.Category.CONFIGURATION,
                    title = "Hermes mission status response is incomplete",
                    details = "The Hermes mission status endpoint responded without a mission object. Vyom has not assumed that Autopolis execution is active.",
                    destination = "Hermes server → /api/v1/autopolis/mission",
                    source = "Autopolis mission",
                    dedupeKey = "autopolis-mission-status-response-incomplete"
                )
            )
            return Result.success()
        }

        VyomAutopolisInboxSyncPolicy.draftsFromMission(mission).forEach(::saveAndNotify)
        return Result.success()
    }

    private fun saveAndNotify(draft: VyomInboxStore.Draft) {
        try {
            val added = VyomInboxStore.from(applicationContext).add(draft)
            if (added.created) VyomInboxNotifier.notifyNew(applicationContext, added.request)
        } catch (error: Exception) {
            android.util.Log.e("VyomAutopolisInbox", "Could not save an Autopolis blocker to Inbox", error)
        }
    }
}

internal object VyomAutopolisInboxSync {
    private const val PERIODIC_WORK = "vyom-autopolis-inbox-periodic"
    private const val IMMEDIATE_WORK = "vyom-autopolis-inbox-immediate"

    fun ensureScheduled(context: Context) {
        val request = PeriodicWorkRequestBuilder<VyomAutopolisInboxWorker>(15, TimeUnit.MINUTES)
            .setConstraints(networkConstraint())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun syncNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<VyomAutopolisInboxWorker>()
            .setConstraints(networkConstraint())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            IMMEDIATE_WORK,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    private fun networkConstraint() = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()
}
