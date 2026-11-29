package com.example.notifications

import android.app.job.JobParameters
import android.app.job.JobService
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Lightweight background JobService that periodically checks Firestore announcements
 * even when the user has closed the app, delivering update notifications to their phone.
 */
class AnnouncementSyncJobService : JobService() {

    private var jobScope: CoroutineScope? = null

    override fun onStartJob(params: JobParameters?): Boolean {
        if (!ZoyaNotificationHelper.isUpdateNotificationsEnabled(applicationContext)) {
            return false
        }
        val currentUser = Firebase.auth.currentUser
        if (currentUser == null || currentUser.uid.isBlank()) {
            return false
        }

        val scope = CoroutineScope(Dispatchers.IO + Job())
        jobScope = scope
        scope.launch {
            try {
                val repo = ZoyaNotificationRepository(applicationContext)
                val latest = repo.fetchLatestAnnouncementsOnce().firstOrNull()
                if (latest != null) {
                    ZoyaNotificationHelper.notifyIfNewAnnouncement(
                        context = applicationContext,
                        latest = latest,
                        skipIfMatchesAuthorUid = currentUser.uid
                    )
                }
            } catch (e: Exception) {
                Log.w("ZoyaNotifications", "Background sync failed: ${e.message}")
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        try {
            jobScope?.cancel()
        } catch (_: Exception) {}
        jobScope = null
        return true
    }
}
