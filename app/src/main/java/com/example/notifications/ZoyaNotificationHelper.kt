package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

object ZoyaNotificationHelper {

    const val UPDATES_CHANNEL_ID = "ZOYA_UPDATES_CHANNEL"
    const val EXTRA_OPEN_NOTIFICATIONS = "open_notifications"

    private const val PREFS_NAME = "ZoyaPrefs"
    private const val KEY_UPDATES_ENABLED = "updates_notifications_enabled"
    private const val KEY_LAST_NOTIFIED_ID = "last_notified_announcement_id"
    private const val KEY_LAST_SEEN_ID = "last_seen_announcement_id"
    private const val SYNC_JOB_ID = 4201

    fun isUpdateNotificationsEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_UPDATES_ENABLED, true)
    }

    fun setUpdateNotificationsEnabled(context: Context, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_UPDATES_ENABLED, enabled).apply()
        if (enabled) {
            scheduleBackgroundAnnouncementSync(context)
        } else {
            cancelBackgroundAnnouncementSync(context)
        }
    }

    fun getLastSeenAnnouncementId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_LAST_SEEN_ID, "")?.trim().orEmpty()
    }

    fun markAnnouncementSeen(context: Context, announcementId: String) {
        if (announcementId.isBlank()) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_LAST_SEEN_ID, announcementId).apply()
    }

    fun getLastNotifiedAnnouncementId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_LAST_NOTIFIED_ID, "")?.trim().orEmpty()
    }

    fun markAnnouncementNotified(context: Context, announcementId: String) {
        if (announcementId.isBlank()) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_LAST_NOTIFIED_ID, announcementId).apply()
    }

    fun canPostSystemNotifications(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun ensureUpdatesChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                UPDATES_CHANNEL_ID,
                "Zoya Updates & Notices",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "App updates, new features, and announcements from Jaber Sir"
                enableVibration(true)
            }
            manager.createNotificationChannel(channel)
        }
    }

    /**
     * Shows a high-priority heads-up notification for a newly published announcement,
     * if notifications are enabled and this announcement hasn't been notified yet.
     */
    fun notifyIfNewAnnouncement(
        context: Context,
        latest: ZoyaAnnouncement,
        skipIfMatchesAuthorUid: String? = null
    ) {
        if (latest.id.isBlank()) return
        val lastNotified = getLastNotifiedAnnouncementId(context)
        if (lastNotified == latest.id) return

        // Always record the latest ID on very first run so old historical notices don't spam new installs
        if (lastNotified.isEmpty()) {
            markAnnouncementNotified(context, latest.id)
            return
        }

        // Don't double-ping the admin's own device right after they just tapped Send
        if (!skipIfMatchesAuthorUid.isNullOrBlank() && latest.authorUid == skipIfMatchesAuthorUid) {
            markAnnouncementNotified(context, latest.id)
            return
        }

        markAnnouncementNotified(context, latest.id)

        if (!isUpdateNotificationsEnabled(context) || !canPostSystemNotifications(context)) {
            return
        }

        showAnnouncementNotification(context, latest)
    }

    fun showAnnouncementNotification(context: Context, announcement: ZoyaAnnouncement) {
        if (!canPostSystemNotifications(context)) return
        ensureUpdatesChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_NOTIFICATIONS, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            announcement.id.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val badgePrefix = when (announcement.resolvedCategory()) {
            AnnouncementCategory.UPDATE -> "Zoya Update"
            AnnouncementCategory.ANNOUNCEMENT -> "Zoya Notice"
            AnnouncementCategory.ALERT -> "Zoya Alert"
        }

        val notification = NotificationCompat.Builder(context, UPDATES_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle("$badgePrefix: ${announcement.title}")
            .setContentText(announcement.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(announcement.message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        try {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager?.notify(2000 + (announcement.id.hashCode() and 0x7FFF), notification)
        } catch (e: Exception) {
            Log.w("ZoyaNotifications", "Could not post announcement notification: ${e.message}")
        }
    }

    fun scheduleBackgroundAnnouncementSync(context: Context) {
        if (!isUpdateNotificationsEnabled(context)) return
        try {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            val component = ComponentName(context, AnnouncementSyncJobService::class.java)
            val jobInfo = JobInfo.Builder(SYNC_JOB_ID, component)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(15L * 60L * 1000L) // Every 15 minutes in background
                .setPersisted(false)
                .build()
            scheduler.schedule(jobInfo)
        } catch (e: Exception) {
            Log.w("ZoyaNotifications", "Could not schedule background announcement sync: ${e.message}")
        }
    }

    fun cancelBackgroundAnnouncementSync(context: Context) {
        try {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
            scheduler?.cancel(SYNC_JOB_ID)
        } catch (_: Exception) {}
    }
}
